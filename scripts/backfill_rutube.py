"""Постепенное заполнение trailer_rutube через поиск Rutube.

Rutube доступен в РФ без VPN, поэтому для сайта он приоритетнее YouTube.
Скрипт ищет трейлер по названию и году, проверяет кандидата и пишет
только уверенные совпадения. Состояние хранится в data/rutube_state.json,
чтобы повторные запуски не дёргали API для уже проверенных фильмов.

Запуск из корня репозитория:
    RUTUBE_LIMIT=200 python scripts/backfill_rutube.py
    DRY_RUN=false RUTUBE_LIMIT=200 python scripts/backfill_rutube.py
    DRY_RUN=false RUTUBE_LIMIT=200 RUTUBE_SHARD=1 python scripts/backfill_rutube.py

VK и Rutube делят базу пополам (чётные/нечётные id): каждый скрипт сначала
проходит свою половину, затем чужую. Внутри себя оба ищут в несколько
потоков (RUTUBE_WORKERS), поэтому за прогон успевают проверить гораздо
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

# Windows-консоль по умолчанию cp1251 и падает на не-русских буквах — пишем UTF-8.
try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    sys.stderr.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DATA_DIR = os.environ.get("MOVIE_DATA_DIR", os.path.join(ROOT, "data"))
MOVIES_PATH = os.path.join(DATA_DIR, "movies.json")
STATE_PATH = os.environ.get("RUTUBE_STATE", os.path.join(DATA_DIR, "rutube_state.json"))

API = "https://rutube.ru/api/search/video/"
LIMIT = int(os.environ.get("RUTUBE_LIMIT", "0"))
DELAY = float(os.environ.get("RUTUBE_DELAY", "0.5"))
# Сколько фильмов проверяем одновременно.
WORKERS = max(1, int(os.environ.get("RUTUBE_WORKERS", "6")))
# 0 — чётные id, 1 — нечётные. VK забирает чётные, Rutube — нечётные.
SHARD = int(os.environ.get("RUTUBE_SHARD", "1")) & 1
MIN_SCORE = int(os.environ.get("RUTUBE_MIN_SCORE", "6"))
# Второй порог на случай, когда строгих совпадений нет: год совпал и слово
# «трейлер» есть в описании. Дополнительных запросов не требует.
RELAX_SCORE = int(os.environ.get("RUTUBE_RELAX_SCORE", "5"))
MAX_DURATION = int(os.environ.get("RUTUBE_MAX_DURATION", "900"))
COOLDOWN_DAYS = {
    "not_found": int(os.environ.get("RUTUBE_COOLDOWN_NOT_FOUND_DAYS", "30")),
    "error": int(os.environ.get("RUTUBE_COOLDOWN_ERROR_DAYS", "3")),
}
DRY_RUN = os.environ.get("DRY_RUN", "true").strip().lower() not in ("0", "false", "no")
# Только вернуть в movies.json id из state-файла, без поиска в Rutube.
RESTORE_ONLY = os.environ.get("RESTORE_ONLY", "").strip().lower() in ("1", "true", "yes")

HEADERS = {
    "User-Agent": (
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
        "(KHTML, like Gecko) Chrome/131.0 Safari/537.36"
    ),
    "Referer": "https://rutube.ru/",
    "Accept": "application/json",
}

TRAILER_RE = re.compile(r"трейлер|trailer|тизер|teaser", re.I)
BAD_RE = re.compile(
    r"обзор|реакц|разбор|реценз|смотреть онлайн|полный фильм|фильм целиком|прохожд",
    re.I,
)
YEAR_RE = re.compile(r"\b(19\d{2}|20\d{2})\b")
OFFICIAL_AUTHORS = (
    "melor film",
    "все трейлеры",
    "кино трейлеры",
    "твой кинотеатр",
    "movie time cinema",
    "кинопоиск",
    "kinopoisk",
    "кинопересказы",
)

# Потоки не должны делить один requests.Session — у каждого свой.
_local = threading.local()


def get_session():
    if not getattr(_local, "session", None):
        session = requests.Session()
        session.headers.update(HEADERS)
        _local.session = session
    return _local.session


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


def candidate_score(movie, candidate):
    title = str(candidate.get("title") or "")
    description = str(candidate.get("description") or "")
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
        duration = int(candidate.get("duration") or 0)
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

    author = norm((candidate.get("author") or {}).get("name"))
    if any(marker in author for marker in OFFICIAL_AUTHORS):
        score += 2
    return score, "ok"


def search(query):
    try:
        response = get_session().get(API, params={"query": query}, timeout=20)
    except Exception as exc:
        print(f"  Rutube поиск '{query}': {exc}")
        return None
    if response.status_code != 200:
        print(f"  Rutube поиск '{query}': HTTP {response.status_code}")
        return None
    try:
        return response.json().get("results") or []
    except ValueError:
        print(f"  Rutube поиск '{query}': не JSON")
        return None


def should_skip(state, movie):
    # Если VK-трейлер уже найден, Rutube нужен только как резерв.
    if movie.get("trailer_rutube") or movie.get("trailer_vk"):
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


def mark(state, movie, status, rutube_id="", query=""):
    state.setdefault("films", {})[str(movie.get("id"))] = {
        "status": status,
        "checked": datetime.date.today().isoformat(),
        **({"rutube_id": rutube_id} if rutube_id else {}),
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
        rutube_id = entry.get("rutube_id") or ""
        movie = by_id.get(str(movie_id))
        if not rutube_id or not movie or movie.get("trailer_rutube"):
            continue
        movie["trailer_rutube"] = rutube_id
        restored += 1
    return restored


def process_movie(movie):
    """Ищет трейлер одного фильма в Rutube.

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
    # Последняя попытка — без года: в базе он бывает неточным.
    queries.append(f"{title} трейлер".strip())
    queries = list(dict.fromkeys(q for q in queries if q))

    matches = []
    errored = False
    for query in queries:
        results = search(query)
        if results is None:
            errored = True
            break
        for candidate in results:
            candidate_id = str(candidate.get("id") or "")
            if not candidate_id:
                continue
            score, reason = candidate_score(movie, candidate)
            if score >= RELAX_SCORE:
                matches.append((score, candidate, query))
        if any(score >= MIN_SCORE for score, _cand, _query in matches):
            break
        time.sleep(DELAY)
    matches.sort(key=lambda item: item[0], reverse=True)
    return matches, errored


def main():
    if LIMIT <= 0 and not RESTORE_ONLY:
        print("Rutube-бэкфилл выключен: RUTUBE_LIMIT=0")
        return 0

    movies = load_json(MOVIES_PATH, [])
    if not isinstance(movies, list) or not movies:
        print("Нет movies.json")
        return 1
    state = load_json(STATE_PATH, {"version": 1, "films": {}})
    state.setdefault("films", {})

    restored = restore_from_state(movies, state)
    if restored:
        print(f"Rutube: восстановлено из state {restored}")
    if RESTORE_ONLY:
        if DRY_RUN:
            print("Dry-run: movies.json не изменён")
            return 0
        save_json_atomic(MOVIES_PATH, movies)
        print(f"Сохранено: {MOVIES_PATH}")
        return 0

    used_ids = {
        str(movie.get("trailer_rutube"))
        for movie in movies
        if movie.get("trailer_rutube")
    }
    candidates = [
        movie for movie in movies
        if not movie.get("trailer_rutube") and movie.get("title")
    ]
    candidates.sort(
        key=lambda movie: (
            -(movie.get("popularity") or 0),
            -(movie.get("vote_count") or 0),
            movie.get("id") or 0,
        )
    )
    # Сначала своя половина id, затем чужая (VK уже закрыл всё, что смог).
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
        f"Rutube: кандидатов {len(candidates)}, в очереди {len(queue)}, "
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
                ranked = [m for m in matches if m[0] >= MIN_SCORE] or matches
                for score, candidate, query in ranked:
                    candidate_id = str(candidate.get("id") or "")
                    if not candidate_id or candidate_id in used_ids:
                        continue
                    match = candidate
                    used_query = query
                    break

                title = movie.get("title") or ""
                year = movie.get("year") or ""
                if match:
                    rutube_id = str(match["id"])
                    movie["trailer_rutube"] = rutube_id
                    used_ids.add(rutube_id)
                    mark(state, movie, "ok", rutube_id, used_query)
                    found += 1
                    print(f"  + {title} ({year}) -> {rutube_id} | {match.get('title')}")
                elif errored:
                    mark(state, movie, "error")
                    errors += 1
                else:
                    mark(state, movie, "not_found")
                    not_found += 1
                    print(f"  - {title} ({year}): не найдено")

    print(
        f"Rutube: обработано {processed}, найдено {found}, "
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
        print("Rutube: очередь была, но обработано 0 — прогон считаем провальным")
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
