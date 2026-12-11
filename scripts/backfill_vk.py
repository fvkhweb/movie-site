"""Постепенное заполнение trailer_vk через поиск VK Видео.

VK-плеер легче Rutube и показывает меньше рекламы, поэтому на сайте
он в приоритете. Поиск идёт через публичный анонимный токен VK Видео:
пользовательский токен и приложение не нужны. Скрипт проверяет
название, год и длительность, пишет только уверенные совпадения.
Состояние — в data/vk_state.json.

Запуск из корня репозитория:
    VK_LIMIT=200 python scripts/backfill_vk.py
    DRY_RUN=false VK_LIMIT=200 python scripts/backfill_vk.py
    DRY_RUN=false VK_LIMIT=200 VK_WORKERS=6 python scripts/backfill_vk.py

VK и Rutube делят базу пополам (чётные/нечётные id): каждый скрипт сначала
проходит свою половину, затем чужую. Внутри себя оба ищут в несколько
потоков (VK_WORKERS), поэтому за прогон успевают проверить гораздо
больше фильмов.
"""

import datetime
import io
import json
import os
import re
import sys
import threading
import time
from concurrent.futures import ThreadPoolExecutor, as_completed

import requests

# Windows-консоль по умолчанию cp1251 и падает на «ı» в названиях — пишем UTF-8.
try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    sys.stderr.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DATA_DIR = os.environ.get("MOVIE_DATA_DIR", os.path.join(ROOT, "data"))
MOVIES_PATH = os.path.join(DATA_DIR, "movies.json")
STATE_PATH = os.environ.get("VK_STATE", os.path.join(DATA_DIR, "vk_state.json"))

TOKEN_URL = "https://api.vkvideo.ru/method/auth.getAnonymToken"
SEARCH_URL = "https://api.vkvideo.ru/method/catalog.getVideoSearchWeb2"
CLIENT_ID = "52461373"
LIMIT = int(os.environ.get("VK_LIMIT", "0"))
DELAY = float(os.environ.get("VK_DELAY", "0.5"))
# Сколько фильмов проверяем одновременно. VK отдаёт поиск быстро, 6 потоков
# не упираются в лимиты и в разы ускоряют заполнение.
WORKERS = max(1, int(os.environ.get("VK_WORKERS", "6")))
# Половина базы достаётся VK, половина Rutube (см. backfill_rutube.py).
# 0 — чётные id, 1 — нечётные. Когда своя половина кончилась, скрипт
# продолжает по чужой: та платформа уже закрыла всё, что смогла.
SHARD = int(os.environ.get("VK_SHARD", "0")) & 1
MIN_SCORE = int(os.environ.get("VK_MIN_SCORE", "6"))
# Второй порог: если строго ничего не нашлось, берём кандидата послабее
# (год совпал, слово «трейлер» есть в описании). Это добирает хвост базы
# без единого лишнего запроса к VK — результаты уже скачаны.
RELAX_SCORE = int(os.environ.get("VK_RELAX_SCORE", "5"))
MAX_DURATION = int(os.environ.get("VK_MAX_DURATION", "900"))
COOLDOWN_DAYS = {
    "not_found": int(os.environ.get("VK_COOLDOWN_NOT_FOUND_DAYS", "30")),
    "error": int(os.environ.get("VK_COOLDOWN_ERROR_DAYS", "3")),
}
DRY_RUN = os.environ.get("DRY_RUN", "true").strip().lower() not in ("0", "false", "no")
# Только вернуть в movies.json id из state-файла, без поиска в VK.
RESTORE_ONLY = os.environ.get("RESTORE_ONLY", "").strip().lower() in ("1", "true", "yes")

HEADERS = {
    "User-Agent": (
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
        "(KHTML, like Gecko) Chrome/131.0 Safari/537.36"
    ),
    "Referer": "https://vkvideo.ru/",
    "Origin": "https://vkvideo.ru",
    "Accept": "application/json",
}

TRAILER_RE = re.compile(r"трейлер|trailer|тизер|teaser", re.I)
BAD_RE = re.compile(
    r"обзор|реакц|разбор|реценз|смотреть онлайн|полный фильм|фильм целиком|прохожд",
    re.I,
)
YEAR_RE = re.compile(r"\b(19\d{2}|20\d{2})\b")

# Потоки не должны делить один requests.Session — у каждого свой.
_local = threading.local()
_token = ""
_token_expires = 0.0
_token_lock = threading.Lock()


def get_session():
    if not getattr(_local, "session", None):
        session = requests.Session()
        session.headers.update(HEADERS)
        _local.session = session
    return _local.session


def get_token(force=False):
    global _token, _token_expires
    now = time.time()
    if not force and _token and now < _token_expires - 60:
        return _token
    with _token_lock:
        # Пока ждали очередь, другой поток уже обновил токен.
        if not force and _token and time.time() < _token_expires - 60:
            return _token
        response = get_session().post(
            TOKEN_URL,
            params={"v": "5.291", "client_id": CLIENT_ID, "vk_platform": "vkvideo"},
            timeout=15,
        )
        if response.status_code != 200:
            print(f"  VK токен: HTTP {response.status_code}")
            return ""
        data = response.json().get("response") or {}
        _token = data.get("token") or ""
        _token_expires = float(data.get("expired_at") or (time.time() + 3600))
        return _token


def load_json(path, default):
    try:
        with io.open(path, encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return default


def save_json_atomic(path, data):
    tmp = path + ".tmp"
    with io.open(tmp, "w", encoding="utf-8", newline="") as f:
        json.dump(data, f, ensure_ascii=False)
    os.replace(tmp, path)


def norm(value):
    value = (value or "").lower().replace("ё", "е")
    value = re.sub(r"[^0-9a-zа-я]+", " ", value)
    return " ".join(value.split())


def norm_year(value):
    try:
        return int(str(value)[:4])
    except (TypeError, ValueError):
        return None


def name_match(name, candidate):
    if not name or not candidate:
        return False
    if len(name) <= 3:
        # Короткие названия («Тор», «Оно», «Кит») ищем только целым словом.
        return re.search(rf"(?<!\w){re.escape(name)}(?!\w)", candidate) is not None
    return name in candidate


def search(query):
    token = get_token()
    if not token:
        return None
    response = get_session().post(
        SEARCH_URL,
        params={"v": "5.291", "client_id": CLIENT_ID, "vk_platform": "vkvideo"},
        data={
            "screen_ref": "search_video_service",
            "input_method": "preset_from_link",
            "q": query,
            "access_token": token,
        },
        timeout=25,
    )
    if response.status_code in (401, 403):
        # Анонимный токен мог истечь — пробуем один раз обновить.
        token = get_token(force=True)
        if not token:
            return None
        response = get_session().post(
            SEARCH_URL,
            params={"v": "5.291", "client_id": CLIENT_ID, "vk_platform": "vkvideo"},
            data={
                "screen_ref": "search_video_service",
                "input_method": "preset_from_link",
                "q": query,
                "access_token": token,
            },
            timeout=25,
        )
    if response.status_code != 200:
        print(f"  VK поиск '{query}': HTTP {response.status_code}")
        return None
    try:
        data = response.json().get("response") or {}
    except ValueError:
        print(f"  VK поиск '{query}': не JSON")
        return None

    videos = []
    for item in data.get("catalog_videos") or []:
        video = item.get("video") if isinstance(item, dict) else None
        if video:
            videos.append(video)
    for video in data.get("videos") or []:
        if isinstance(video, dict):
            videos.append(video)

    seen = set()
    result = []
    for video in videos:
        key = (video.get("owner_id"), video.get("id"))
        if key in seen or not key[0] or not key[1]:
            continue
        seen.add(key)
        result.append(video)
    return result


def candidate_score(movie, video):
    title = str(video.get("title") or "")
    description = str(video.get("description") or "")
    text = f"{title} {description}"
    title_norm = norm(title)

    names = [norm(movie.get("title")), norm(movie.get("original_title"))]
    if not any(name_match(name, title_norm) for name in names if name):
        return -1, "название"
    if not TRAILER_RE.search(text):
        return -1, "не трейлер"
    if BAD_RE.search(text):
        return -1, "обзор/фильм целиком"

    try:
        duration = int(video.get("duration") or 0)
    except (TypeError, ValueError):
        duration = 0
    if not (15 <= duration <= MAX_DURATION):
        return -1, "длительность"

    years = {int(year) for year in YEAR_RE.findall(text)}
    movie_year = norm_year(movie.get("year"))
    if years and movie_year and movie_year not in years:
        return -1, "год"

    score = 4
    if years and movie_year in years:
        score += 3
    if TRAILER_RE.search(title_norm):
        score += 2
    if "официальн" in title_norm:
        score += 1
    if "русск" in title_norm or "дубляж" in title_norm:
        score += 1
    if 45 <= duration <= 360:
        score += 1
    try:
        views = int(video.get("views") or 0)
    except (TypeError, ValueError):
        views = 0
    if views >= 1000:
        score += 1
    return score, "ok"


def should_skip(state, movie):
    # Если трейлер уже нашла другая площадка (Rutube), искать заново не нужно.
    if movie.get("trailer_vk") or movie.get("trailer_rutube"):
        return True
    entry = (state.get("films") or {}).get(str(movie.get("id")))
    if not entry:
        return False
    status = entry.get("status")
    if status == "ok":
        return True
    days = COOLDOWN_DAYS.get(status)
    if not days:
        return False
    try:
        checked = datetime.date.fromisoformat(str(entry.get("checked"))[:10])
    except (TypeError, ValueError):
        return False
    return (datetime.date.today() - checked).days < days


def mark(state, movie, status, vk_id="", query=""):
    state.setdefault("films", {})[str(movie.get("id"))] = {
        "status": status,
        "checked": datetime.date.today().isoformat(),
        **({"vk_id": vk_id} if vk_id else {}),
        **({"query": query} if query else {}),
    }


def restore_from_state(movies, state):
    """Возвращает в movies.json найденные ранее id.

    Дневной fetch_movies.py собирает базу заново из TMDB (там только YouTube),
    поэтому поля VK/Rutube надо восстанавливать из state: иначе status=ok
    навсегда исключает фильм из поиска, а трейлер пропадает из карточки.
    """
    by_id = {str(movie.get("id")): movie for movie in movies}
    restored = 0
    for movie_id, entry in (state.get("films") or {}).items():
        if entry.get("status") != "ok":
            continue
        vk_id = entry.get("vk_id") or ""
        movie = by_id.get(str(movie_id))
        if not vk_id or not movie or movie.get("trailer_vk"):
            continue
        movie["trailer_vk"] = vk_id
        restored += 1
    return restored


def process_movie(movie):
    """Ищет трейлер одного фильма в VK.

    Работает в потоках, поэтому ничего не пишет в movies.json и state:
    результат применяет главный поток, чтобы не ловить гонки на общем JSON.
    Возвращает (варианты по убыванию счёта, была_ли_ошибка_поиска).
    """
    title = movie.get("title") or ""
    year = movie.get("year") or ""
    original = movie.get("original_title") or ""
    queries = [f"{title} {year} трейлер".strip()]
    if original and norm(original) != norm(title):
        queries.append(f"{original} {year} trailer".strip())
    # Последняя попытка — без года: в базе он бывает неточным, а год в
    # названии видео мешает строгой проверке.
    queries.append(f"{title} трейлер".strip())
    queries = list(dict.fromkeys(q for q in queries if q))

    matches = []
    errored = False
    for query in queries:
        results = search(query)
        if results is None:
            errored = True
            break
        for video in results:
            score, reason = candidate_score(movie, video)
            if score >= RELAX_SCORE:
                matches.append((score, video, query))
        if any(score >= MIN_SCORE for score, _video, _query in matches):
            break
        time.sleep(DELAY)
    matches.sort(key=lambda item: item[0], reverse=True)
    return matches, errored


def main():
    if LIMIT <= 0 and not RESTORE_ONLY:
        print("VK-бэкфилл выключен: VK_LIMIT=0")
        return 0

    movies = load_json(MOVIES_PATH, [])
    if not isinstance(movies, list) or not movies:
        print("Нет movies.json")
        return 1
    state = load_json(STATE_PATH, {"version": 1, "films": {}})
    state.setdefault("films", {})

    restored = restore_from_state(movies, state)
    if restored:
        print(f"VK: восстановлено из state {restored}")
    if RESTORE_ONLY:
        if DRY_RUN:
            print("Dry-run: movies.json не изменён")
            return 0
        save_json_atomic(MOVIES_PATH, movies)
        print(f"Сохранено: {MOVIES_PATH}")
        return 0

    used_ids = {
        str(movie.get("trailer_vk"))
        for movie in movies
        if movie.get("trailer_vk")
    }
    candidates = [
        movie for movie in movies
        if not movie.get("trailer_vk")
        and not movie.get("trailer_rutube")
        and movie.get("title")
    ]
    candidates.sort(
        key=lambda movie: (
            -(movie.get("popularity") or 0),
            -(movie.get("vote_count") or 0),
            movie.get("id") or 0,
        )
    )
    # Половина базы (чётные id) — VK, половина (нечётные) — Rutube. Сначала
    # добираем свою половину; когда она кончилась (или лимит прогнал её всю) —
    # переходим на чужую: та площадка уже закрыла всё, что смогла.
    own = [m for m in candidates if (int(m.get("id") or 0) & 1) == SHARD]
    rest = [m for m in candidates if (int(m.get("id") or 0) & 1) != SHARD]

    queue = []
    for movie in own + rest:
        if should_skip(state, movie):
            continue
        queue.append(movie)
        if len(queue) >= LIMIT:
            break
    print(
        f"VK: кандидатов {len(candidates)}, в очереди {len(queue)}, "
        f"лимит {LIMIT}, потоков {WORKERS}, shard {SHARD}, dry-run={DRY_RUN}"
    )

    processed = found = not_found = errors = 0
    batch_size = WORKERS * 2
    with ThreadPoolExecutor(max_workers=WORKERS) as pool:
        for start in range(0, len(queue), batch_size):
            batch = queue[start:start + batch_size]
            futures = {pool.submit(process_movie, movie): movie for movie in batch}
            for future in as_completed(futures):
                movie = futures[future]
                try:
                    matches, errored = future.result()
                except Exception as exc:
                    print(f"  ! {movie.get('title')}: {exc}")
                    matches, errored = [], True
                processed += 1

                match = None
                used_query = ""
                # Сначала кандидаты, прошедшие строгий порог; только если
                # таких нет — берём из ослабленного списка.
                ranked = [m for m in matches if m[0] >= MIN_SCORE] or matches
                for score, video, query in ranked:
                    vk_id = f"{video.get('owner_id')}_{video.get('id')}"
                    if vk_id in used_ids:
                        continue
                    match = video
                    used_query = query
                    break

                title = movie.get("title") or ""
                year = movie.get("year") or ""
                if match:
                    vk_id = f"{match['owner_id']}_{match['id']}"
                    movie["trailer_vk"] = vk_id
                    used_ids.add(vk_id)
                    mark(state, movie, "ok", vk_id, used_query)
                    found += 1
                    print(f"  + {title} ({year}) -> {vk_id} | {match.get('title')}")
                elif errored:
                    mark(state, movie, "error")
                    errors += 1
                else:
                    mark(state, movie, "not_found")
                    not_found += 1
                    print(f"  - {title} ({year}): не найдено")

    print(
        f"VK: обработано {processed}, найдено {found}, "
        f"не найдено {not_found}, ошибок {errors}"
    )
    if DRY_RUN:
        print("Dry-run: movies.json и состояние не изменены")
        return 0
    save_json_atomic(MOVIES_PATH, movies)
    save_json_atomic(STATE_PATH, state)
    print(f"Сохранено: {MOVIES_PATH}, {STATE_PATH}")
    if queue and processed == 0:
        # Иначе поломка (сеть, лимиты, блокировка раннера) выглядит как
        # успешный прогон и тихо не пополняет базу.
        print("VK: очередь была, но обработано 0 — прогон считаем провальным")
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
