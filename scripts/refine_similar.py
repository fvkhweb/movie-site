"""Разово пересчитывает «Похожее» в data/movies.json по новым правилам.

В ежедневном прогоне то же самое делает repair_similar() внутри
fetch_movies.py — этот скрипт нужен, чтобы поправить данные сразу, не
дожидаясь Actions и не тратя запросы TMDB.

Запуск: python scripts/refine_similar.py [--dry]
"""

import io
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from similar import repair_similar

PATH = os.path.join("data", "movies.json")
CAST_PATH = os.path.join("data", "cast.json")


def load_cast():
    if not os.path.exists(CAST_PATH):
        return {}
    with io.open(CAST_PATH, encoding="utf-8") as f:
        raw = json.load(f)
    return {int(mid): cast for mid, cast in raw.items()}


def stats(movies, by_id, label):
    filled = [m for m in movies if m.get("similar")]
    animated = 0
    overlaps = []
    for movie in filled:
        base = set(movie.get("genres") or [])
        for sid in movie.get("similar") or []:
            candidate = by_id.get(sid)
            if not candidate:
                continue
            genres = set(candidate.get("genres") or [])
            overlaps.append(len(base & genres))
            if (16 in base) != (16 in genres):
                animated += 1
    avg = round(sum(overlaps) / max(1, len(overlaps)), 2)
    print(
        f"{label}: с «Похожим» {len(filled)} из {len(movies)}, "
        f"ссылок {len(overlaps)}, среднее общих жанров {avg}, "
        f"мультфильм↔игровое {animated}"
    )
    return len(filled), avg, animated


def main():
    dry = "--dry" in sys.argv
    with io.open(PATH, encoding="utf-8") as f:
        movies = json.load(f)
    by_id = {movie["id"]: movie for movie in movies}
    cast = load_cast()

    stats(movies, by_id, "до")
    repair_similar(movies, cast_map=cast)
    stats(movies, by_id, "после")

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
