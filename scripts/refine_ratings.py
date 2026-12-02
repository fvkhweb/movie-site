"""Разово гасит недостоверные оценки в data/movies.json.

В ежедневном прогоне то же самое делает sanitize_ratings() внутри
fetch_movies.py — этот скрипт нужен, чтобы поправить данные сразу, не
дожидаясь Actions и не тратя запросы TMDB.

Запуск: python scripts/refine_ratings.py [--dry]
"""

import io
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from ratings import MIN_VOTES, sanitize_ratings

PATH = os.path.join("data", "movies.json")


def describe(movie):
    return (
        f"{movie.get('id')} {movie.get('title')} ({movie.get('year')}), "
        f"голосов: {movie.get('vote_count')}"
    )


def main():
    dry = "--dry" in sys.argv
    with io.open(PATH, encoding="utf-8") as f:
        movies = json.load(f)

    before = [m for m in movies if m.get("rating")]
    hidden_ids = set(sanitize_ratings(movies))
    print(
        f"оценок до: {len(before)}, скрыто: {len(hidden_ids)} "
        f"(порог {MIN_VOTES} голосов)"
    )
    shown = 0
    for movie in before:
        if movie.get("id") in hidden_ids and shown < 10:
            print("  ", describe(movie))
            shown += 1

    top = sorted(
        (m for m in movies if m.get("rating")), key=lambda m: -m["rating"]
    )[:5]
    for movie in top:
        print(
            f"   {movie['rating']:.1f}  {movie.get('title')} — "
            f"голосов: {movie.get('vote_count')}"
        )

    if dry:
        print("режим --dry: файл не изменён")
        return

    tmp = PATH + ".tmp"
    with io.open(tmp, "w", encoding="utf-8") as f:
        json.dump(movies, f, ensure_ascii=False)
    os.replace(tmp, PATH)
    print("готово:", PATH)


if __name__ == "__main__":
    main()
