"""Добор рейтингов Кинопоиска: kp_id и kp_rating.

Работает отдельно от ежедневного пайплайна и закрывает две дыры:
- у фильма есть kp_id, но нет kp_rating — берём рейтинг по карточке КП;
- у фильма нет kp_id — ищем подтверждённый матч (сверяем название, год,
  оригинал, IMDb и режиссёра) и сохраняем kp_id вместе с рейтингом.

Без подтверждённого kp_id рейтинг не пишем: доверяем только матчам,
которые прошли kp_match_score.

Запуск:
    KP_BACKFILL_LIMIT=120 python scripts/backfill_kp.py
"""

import datetime
import json
import os
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import fetch_movies as fm  # noqa: E402

DATA_DIR = os.environ.get("MOVIE_DATA_DIR", "data")
MOVIES_PATH = os.path.join(DATA_DIR, "movies.json")
LIMIT = int(os.environ.get("KP_BACKFILL_LIMIT", "120"))
COOLDOWN_DAYS = int(os.environ.get("KP_BACKFILL_COOLDOWN_DAYS", "14"))


def load_json(path, default):
    try:
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return default


def save_json_atomic(path, data):
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False)
    os.replace(tmp, path)


def find_match(movie):
    """Ищет подтверждённый матч КП через kinopoisk.dev, затем KPU."""
    title = movie.get("title") or ""
    year = movie.get("year") or ""
    original = movie.get("original_title") or ""
    director = movie.get("director") or ""
    imdb_id = movie.get("imdb_id") or ""

    error = False
    if fm.DEV_POOL.available():
        kp = fm.get_kp_data(title, year, original, imdb_id, director)
        if kp and kp.get("error"):
            error = True
        elif kp and kp.get("kp_id"):
            return kp

    if fm.KPU_POOL.available():
        kp = fm.get_kp_unofficial(title, year, original, director, imdb_id)
        if kp and kp.get("error"):
            return {"error": True}
        if kp and kp.get("film_id"):
            return kp

    return {"error": True} if error else None


def apply_match(movie, kp):
    """Переносит подтверждённый kp_id и рейтинг в карточку фильма."""
    film_id = kp.get("film_id") or kp.get("kp_id")
    if not film_id:
        return False
    movie["kp_id"] = int(film_id)
    rating = kp.get("kp_rating")
    if rating:
        try:
            movie["kp_rating"] = round(float(rating), 1)
        except (TypeError, ValueError):
            pass
    poster = kp.get("poster") or ""
    if poster and not movie.get("poster_fallback"):
        movie["poster_fallback"] = poster
    return True


def should_skip(state, movie, status):
    entry = state.get("films", {}).get(f"{movie.get('id')}:{status}")
    if not entry:
        return False
    try:
        last = datetime.date.fromisoformat(str(entry.get("last_try"))[:10])
    except Exception:
        return False
    return (datetime.date.today() - last).days < COOLDOWN_DAYS


def mark(state, movie, status):
    state.setdefault("films", {})[f"{movie.get('id')}:{status}"] = {
        "last_try": datetime.date.today().isoformat(),
    }


def clear(state, movie, status):
    state.setdefault("films", {}).pop(f"{movie.get('id')}:{status}", None)


def main():
    if not fm.KP_DEV_KEYS and not fm.KPU_API_KEYS:
        print("Нет ключей Кинопоиска — backfill выключен")
        return 1
    if LIMIT <= 0:
        print("Backfill выключен: KP_BACKFILL_LIMIT=0")
        return 0

    movies = load_json(MOVIES_PATH, [])
    if not isinstance(movies, list) or not movies:
        print("movies.json пуст — нечего делать")
        return 1
    state = fm.load_kp_state()

    processed = 0
    found = 0
    failed = 0

    # 1) Есть kp_id, но нет рейтинга — добираем по карточке КП.
    need_rating = [
        m for m in movies
        if m.get("kp_id") and not m.get("kp_rating")
        and not should_skip(state, m, "no_rating")
    ]
    need_rating.sort(key=lambda m: (-(m.get("popularity") or 0), m["id"]))
    for movie in need_rating:
        if processed >= LIMIT or not fm.KPU_POOL.available():
            break
        processed += 1
        details = fm.get_kp_details(movie["kp_id"])
        if details is None:
            mark(state, movie, "error")
            failed += 1
            continue
        rating = details.get("ratingKinopoisk")
        if rating:
            try:
                movie["kp_rating"] = round(float(rating), 1)
                clear(state, movie, "no_rating")
                found += 1
            except (TypeError, ValueError):
                mark(state, movie, "no_rating")
        else:
            mark(state, movie, "no_rating")
        time.sleep(0.1)

    # 2) Нет kp_id — ищем подтверждённый матч.
    need_id = [
        m for m in movies
        if not m.get("kp_id")
        and not should_skip(state, m, "not_found")
        and not should_skip(state, m, "error")
    ]
    # Сначала карточки с imdb_id: сверка по IMDb почти безошибочна,
    # потом остальные по популярности.
    need_id.sort(key=lambda m: (0 if m.get("imdb_id") else 1, -(m.get("popularity") or 0), m["id"]))
    for movie in need_id:
        if processed >= LIMIT:
            break
        if not fm.KPU_POOL.available() and not fm.DEV_POOL.available():
            print("Backfill: квота API исчерпана, остальное отложено")
            break
        processed += 1
        kp = find_match(movie)
        if kp and kp.get("error"):
            mark(state, movie, "error")
            failed += 1
            continue
        if kp and apply_match(movie, kp):
            clear(state, movie, "not_found")
            clear(state, movie, "error")
            found += 1
            print(f"  КП: {movie.get('id')} {movie.get('title')} ({movie.get('year')}) -> kp_id {movie.get('kp_id')}, рейтинг {movie.get('kp_rating')}")
        else:
            mark(state, movie, "not_found")
            failed += 1
        time.sleep(0.2)

    if found:
        save_json_atomic(MOVIES_PATH, movies)
    fm.save_kp_state(state)

    left_id = sum(1 for m in movies if not m.get("kp_id"))
    left_rating = sum(1 for m in movies if not m.get("kp_rating"))
    print(f"Backfill КП: обработано {processed}, найдено {found}, не найдено {failed}. Осталось без kp_id: {left_id}, без kp_rating: {left_rating}")
    return 0


if __name__ == "__main__":
    sys.exit(main())