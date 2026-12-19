"""Добор рейтингов Кинопоиска: kp_id и kp_rating.

Работает отдельно от ежедневного пайплайна и закрывает две дыры:
- у фильма есть kp_id, но нет kp_rating — берём рейтинг по карточке КП;
- у фильма нет kp_id — ищем подтверждённый матч (сверяем название, год,
  оригинал, IMDb и режиссёра) и сохраняем kp_id вместе с рейтингом.

Без подтверждённого kp_id рейтинг не пишем: доверяем только матчам,
которые прошли kp_match_score. Для карточек с imdb_id сначала используем
точный поиск KPU по imdbId — один запрос вместо поиска с проверкой деталей.

Состояние попыток хранится в data/kp_state.json (в Actions — через cache).

Запуск:
    KP_BACKFILL_LIMIT=300 python scripts/backfill_kp.py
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
LIMIT = int(os.environ.get("KP_BACKFILL_LIMIT", "300"))
NEED_RATING_LIMIT = int(os.environ.get("KP_BACKFILL_NEED_RATING_LIMIT", "60"))
COOLDOWN_DAYS = int(os.environ.get("KP_BACKFILL_COOLDOWN_DAYS", "14"))
ERROR_COOLDOWN_DAYS = int(os.environ.get("KP_BACKFILL_ERROR_COOLDOWN_DAYS", "1"))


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
    """Ищет подтверждённый матч КП: точный IMDb, затем kinopoisk.dev/KPU."""
    title = movie.get("title") or ""
    year = movie.get("year") or ""
    original = movie.get("original_title") or ""
    director = movie.get("director") or ""
    imdb_id = str(movie.get("imdb_id") or "").strip()

    if imdb_id:
        if fm.KPU_POOL.available():
            status, kp = fm.get_kp_by_imdb(imdb_id)
            if status == "ok":
                return kp
            if status == "empty":
                # Точный поиск по IMDb не нашёл фильм в КП.
                return None
        # Точный поиск не выполнился (лимит/сеть) — пробуем резервные
        # источники, но при неудаче не помечаем карточку как not_found.
        if fm.DEV_POOL.available():
            kp = fm.get_kp_data(title, year, original, imdb_id, director)
            if kp and not kp.get("error") and (kp.get("kp_id") or kp.get("film_id")):
                return kp
        return {"error": True}

    saw_error = False
    saw_response = False
    if fm.DEV_POOL.available():
        kp = fm.get_kp_data(title, year, original, imdb_id, director)
        if kp and kp.get("error"):
            saw_error = True
        elif kp and (kp.get("kp_id") or kp.get("film_id")):
            return kp
        else:
            saw_response = True
    if fm.KPU_POOL.available():
        kp = fm.get_kp_unofficial(title, year, original, director, imdb_id)
        if kp and kp.get("error"):
            saw_error = True
        elif kp and kp.get("film_id"):
            return kp
        else:
            saw_response = True
    if saw_response:
        return None
    return {"error": True} if saw_error else None


def apply_match(movie, kp):
    """Переносит подтверждённый kp_id и рейтинг в карточку фильма."""
    film_id = kp.get("film_id") or kp.get("kp_id")
    if not film_id:
        return False
    try:
        movie["kp_id"] = int(film_id)
    except (TypeError, ValueError):
        return False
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
    days = ERROR_COOLDOWN_DAYS if status == "error" else COOLDOWN_DAYS
    return (datetime.date.today() - last).days < days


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
    quota_stopped = False

    # 1) Есть kp_id, но нет рейтинга — добираем по карточке КП.
    # Отдельный небольшой лимит, чтобы не съедать весь прогон: у многих
    # новинок рейтинга КП ещё просто нет, а искать kp_id у тысяч других важнее.
    need_rating = [
        m for m in movies
        if m.get("kp_id") and not m.get("kp_rating")
        and not should_skip(state, m, "no_rating")
        and not should_skip(state, m, "error")
    ]
    need_rating.sort(key=lambda m: (-(m.get("popularity") or 0), m["id"]))
    rating_checked = 0
    for movie in need_rating:
        if processed >= LIMIT or rating_checked >= NEED_RATING_LIMIT:
            break
        if not fm.KPU_POOL.available():
            print("Backfill: квота KP-Unofficial исчерпана, остальное отложено")
            quota_stopped = True
            break
        processed += 1
        rating_checked += 1
        details = fm.get_kp_details(movie["kp_id"])
        if details is None:
            if not fm.KPU_POOL.available():
                processed -= 1
                print("Backfill: квота KP-Unofficial исчерпана, остальное отложено")
                quota_stopped = True
                break
            mark(state, movie, "error")
            failed += 1
            continue
        rating = details.get("ratingKinopoisk")
        if rating:
            try:
                movie["kp_rating"] = round(float(rating), 1)
                clear(state, movie, "no_rating")
                clear(state, movie, "error")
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
    # Сначала карточки с imdb_id: точный поиск KPU по imdbId — один запрос,
    # сверка по IMDb почти безошибочна; потом остальные по популярности.
    need_id.sort(key=lambda m: (0 if m.get("imdb_id") else 1, -(m.get("popularity") or 0), m["id"]))
    consecutive_errors = 0
    for movie in need_id:
        if processed >= LIMIT:
            break
        if not quota_stopped and not fm.KPU_POOL.available() and not fm.DEV_POOL.available():
            print("Backfill: квота API исчерпана, остальное отложено")
            quota_stopped = True
        if quota_stopped:
            break
        kp = find_match(movie)
        if kp and kp.get("error"):
            if not fm.KPU_POOL.available() and not fm.DEV_POOL.available():
                print("Backfill: квота API исчерпана, остальное отложено")
                quota_stopped = True
                break
            mark(state, movie, "error")
            failed += 1
            consecutive_errors += 1
            if consecutive_errors >= 5:
                print("Backfill: 5 ошибок API подряд, остальное отложено")
                break
            continue
        processed += 1
        consecutive_errors = 0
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
    fm.prune_kp_state(state, movies)
    fm.save_kp_state(state)

    left_id = sum(1 for m in movies if not m.get("kp_id"))
    left_rating = sum(1 for m in movies if not m.get("kp_rating"))
    print(f"Backfill КП: обработано {processed}, найдено {found}, не найдено {failed}. Осталось без kp_id: {left_id}, без kp_rating: {left_rating}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
