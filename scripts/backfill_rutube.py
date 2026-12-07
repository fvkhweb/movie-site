"""Постепенное заполнение trailer_rutube через поиск Rutube.

Rutube доступен в РФ без VPN, поэтому для сайта он приоритетнее YouTube.
Скрипт ищет трейлер по названию и году, проверяет кандидата и пишет
только уверенные совпадения. Состояние хранится в data/rutube_state.json,
чтобы повторные запуски не дёргали API для уже проверенных фильмов.

Запуск из корня репозитория:
    RUTUBE_LIMIT=200 python scripts/backfill_rutube.py
    DRY_RUN=false RUTUBE_LIMIT=200 python scripts/backfill_rutube.py
"""

import datetime
import io
import json
import os
import re
import sys
import time

import requests

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DATA_DIR = os.environ.get("MOVIE_DATA_DIR", os.path.join(ROOT, "data"))
MOVIES_PATH = os.path.join(DATA_DIR, "movies.json")
STATE_PATH = os.environ.get("RUTUBE_STATE", os.path.join(DATA_DIR, "rutube_state.json"))

API = "https://rutube.ru/api/search/video/"
LIMIT = int(os.environ.get("RUTUBE_LIMIT", "0"))
DELAY = float(os.environ.get("RUTUBE_DELAY", "0.5"))
MIN_SCORE = int(os.environ.get("RUTUBE_MIN_SCORE", "6"))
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

session = requests.Session()
session.headers.update(HEADERS)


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
        response = session.get(API, params={"query": query}, timeout=20)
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
    print(f"Rutube: кандидатов {len(candidates)}, лимит {LIMIT}, dry-run={DRY_RUN}")

    processed = found = not_found = errors = 0
    for movie in candidates:
        if processed >= LIMIT:
            break
        if should_skip(state, movie):
            continue
        processed += 1

        title = movie.get("title") or ""
        year = movie.get("year") or ""
        original = movie.get("original_title") or ""
        queries = [f"{title} {year} трейлер".strip()]
        if original and norm(original) != norm(title):
            queries.append(f"{original} {year} trailer".strip())

        match = None
        used_query = ""
        for query in queries:
            results = search(query)
            if results is None:
                errors += 1
                break
            ranked = []
            for candidate in results:
                candidate_id = str(candidate.get("id") or "")
                if not candidate_id or candidate_id in used_ids:
                    continue
                score, reason = candidate_score(movie, candidate)
                if score >= MIN_SCORE:
                    ranked.append((score, candidate))
            if ranked:
                ranked.sort(key=lambda item: item[0], reverse=True)
                match = ranked[0][1]
                used_query = query
                break
            time.sleep(DELAY)

        if match:
            rutube_id = str(match["id"])
            movie["trailer_rutube"] = rutube_id
            used_ids.add(rutube_id)
            mark(state, movie, "ok", rutube_id, used_query)
            found += 1
            print(f"  + {title} ({year}) -> {rutube_id} | {match.get('title')}")
        elif errors:
            mark(state, movie, "error")
        else:
            mark(state, movie, "not_found")
            not_found += 1
            print(f"  - {title} ({year}): не найдено")
        time.sleep(DELAY)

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
    return 0


if __name__ == "__main__":
    sys.exit(main())
