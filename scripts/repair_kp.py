"""Чистит заведомо неподтверждённые данные Кинопоиска.

Без API:
- у фильмов без kp_id данные КП могли прийти из чужой карточки
  (одноимённый фильм, другой год, некорректный матч): удаляем рейтинг,
  кадр, факты, постер КП и описание, пока матч не подтверждён;
- у невышедших фильмов без kp_id рейтинг КП — тем более ложный.

Данные с подтверждённым kp_id не трогаем.

Запуск из корня репозитория: python scripts/repair_kp.py
"""

import datetime
import json
import os
from urllib.parse import urlparse

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PATH = os.path.join(ROOT, "data", "movies.json")

KP_FIELDS = ("kp_rating", "facts", "frame", "poster_fallback")
SUSPICIOUS_FIELDS = ("kp_rating",)
SUSPICIOUS_CLEAR = ("kp_rating", "frame", "facts")
KNOWN_BAD_IDS = {1492198}  # «Искусственный интеллект» 2026 + A.I. 2025

# Запасной постер с доменов Кинопоиска — тоже след чужого матча.
KP_POSTER_HOSTS = {"kinopoiskapiunofficial.tech"}
KP_POSTER_SUFFIXES = (".yandex.net",)


def is_kp_poster(url):
    host = urlparse(str(url or "")).netloc.lower().split(":")[0]
    return host in KP_POSTER_HOSTS or host.endswith(KP_POSTER_SUFFIXES)


def main():
    today = datetime.date.today().isoformat()
    with open(PATH, encoding="utf-8") as f:
        movies = json.load(f)

    changed = []
    for movie in movies:
        mid = movie.get("id")
        release = (movie.get("release_date") or "")[:10]
        future = bool(release) and release > today
        known_bad = mid in KNOWN_BAD_IDS
        suspicious_future = (
            future
            and not movie.get("kp_id")
            and any(movie.get(field) for field in SUSPICIOUS_FIELDS)
        )
        unverified = (
            not movie.get("kp_id")
            and any(movie.get(field) for field in ("kp_rating", "facts", "frame"))
        )
        if not (known_bad or suspicious_future or unverified):
            continue

        removed = []
        if known_bad:
            fields = KP_FIELDS
        elif unverified:
            fields = ("kp_rating", "facts", "frame")
        else:
            fields = SUSPICIOUS_CLEAR
        for field in fields:
            if movie.pop(field, None) is not None:
                removed.append(field)
        if unverified and is_kp_poster(movie.get("poster_fallback")):
            movie.pop("poster_fallback", None)
            removed.append("poster_fallback")
        if known_bad or movie.get("description_source") == "kp":
            if movie.pop("description", None) is not None:
                removed.append("description")
            movie.pop("description_source", None)
            movie.pop("description_kp_id", None)
        if removed:
            changed.append((mid, movie.get("title"), removed))

    if changed:
        tmp = PATH + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(movies, f, ensure_ascii=False)
        os.replace(tmp, PATH)

    for mid, title, removed in changed:
        print(f"{mid} {title}: убрано {', '.join(removed)}")
    print(f"исправлено карточек: {len(changed)}")


if __name__ == "__main__":
    main()