"""Ранжирование фильмов для блока «Похожее».

Раньше список почти целиком собирался из TMDB /recommendations: для новинок
он приносит «что сейчас популярно», а не похожее, и спокойно ставит рядом
мультфильм и игровое кино. Здесь кандидаты оцениваются по общим жанрам,
режиссёру, актёрам, близости года и рейтингу; мультфильмы и документалки
не смешиваются с игровым кино.

Файл используется ежедневным fetch_movies.py и разовым refine_similar.py —
правила должны совпадать в генераторе и клиентах (app.js, приложение).
"""

ANIMATION = 16
DOCUMENTARY = 99
MIN_VOTES = 100
MIN_RATING = 5.5
LIMIT = 6

# Веса слагаемых. Жанры важнее всего, рейтинг — только чтобы выбрать из
# равных: иначе в топ пролезает популярный блокбастер с одним общим жанром.
GENRE_WEIGHT = 2.5
RATING_WEIGHT = 0.25
YEAR_PENALTY = 0.04
DIRECTOR_BONUS = 1.5
ACTOR_BONUS = 0.8
ACTOR_BONUS_CAP = 2.4


def movie_year(movie):
    value = str(movie.get("year") or movie.get("release_date") or "")
    try:
        return int(value[:4])
    except ValueError:
        return 0


def cast_ids(value):
    """id актёров из карточки фильма: список словарей или готовый список id."""
    result = set()
    for person in value or []:
        pid = person.get("id") if isinstance(person, dict) else person
        if pid:
            result.add(pid)
    return result


def score(base, candidate, base_cast=frozenset(), candidate_cast=frozenset()):
    """Оценка кандидата или None, если он не подходит по жёстким правилам."""
    if not candidate or candidate.get("id") == base.get("id"):
        return None
    base_genres = set(base.get("genres") or [])
    candidate_genres = set(candidate.get("genres") or [])
    overlap = base_genres & candidate_genres
    same_director = bool(
        base.get("director") and base.get("director") == candidate.get("director")
    )
    shared_actors = base_cast & candidate_cast
    # Общий жанр — самое слабое доказательство похожести, но и совсем без него
    # фильм в блок не пускаем. Исключение — тот же режиссёр или общий актёр:
    # «Одиссея» и «Оппенгеймер» могут не совпасть по жанрам и всё равно быть
    # соседями по автору.
    if not overlap and not same_director and not shared_actors:
        return None
    # Мультфильм рядом с игровым фильмом и документалка рядом с художественным
    # выглядят как ошибка подборки, даже если жанр формально общий.
    for special in (ANIMATION, DOCUMENTARY):
        if (special in base_genres) != (special in candidate_genres):
            return None
    # vote_count есть не у всех архивных карточек: неизвестное число голосов
    # не повод выкидывать фильм, но и бонуса за рейтинг он не получает.
    votes = candidate.get("vote_count")
    rating = candidate.get("rating")
    if votes is not None and votes < MIN_VOTES:
        return None
    if rating is not None and rating < MIN_RATING:
        return None

    value = len(overlap) * GENRE_WEIGHT + min(rating or 0, 10.0) * RATING_WEIGHT

    base_year = movie_year(base)
    candidate_year = movie_year(candidate)
    if base_year and candidate_year:
        value -= min(abs(candidate_year - base_year), 40) * YEAR_PENALTY

    if same_director:
        value += DIRECTOR_BONUS

    if shared_actors:
        value += min(len(shared_actors) * ACTOR_BONUS, ACTOR_BONUS_CAP)
    return value


def rank(base, candidates, series_id=None, limit=LIMIT, bonus_ids=(), casts=None):
    """Лучшие кандидаты: сначала по оценке, потом по популярности и id."""
    bonus = set(bonus_ids)
    casts = casts or {}
    seen = {base.get("id")}
    base_cast = casts.get(base.get("id")) or set()
    ranked = []
    for candidate in candidates:
        cid = candidate.get("id")
        if cid in seen:
            continue
        seen.add(cid)
        if series_id and (candidate.get("series") or {}).get("id") == series_id:
            continue
        value = score(base, candidate, base_cast, casts.get(cid) or set())
        if value is None:
            continue
        if cid in bonus:
            # Рекомендация TMDB — небольшой плюс, но не пропуск мимо правил.
            value += 0.5
        ranked.append((value, candidate))
    ranked.sort(
        key=lambda item: (
            -item[0],
            -(item[1].get("popularity") or 0),
            item[1].get("id") or 0,
        )
    )
    return [candidate for _, candidate in ranked[:limit]]


def cast_sets(cast_map):
    """{id фильма: набор id актёров} — считается один раз на весь прогон."""
    return {mid: cast_ids(value) for mid, value in (cast_map or {}).items()}


def similar_map(movies, cast_map=None):
    """Новые списки «Похожего»: {id фильма: [id, ...]} без записи в movies."""
    by_id = {movie["id"]: movie for movie in movies}
    by_genre = {}
    for movie in movies:
        for genre in movie.get("genres") or []:
            by_genre.setdefault(genre, []).append(movie)
    casts = cast_sets(cast_map)

    result = {}
    for movie in movies:
        series_id = (movie.get("series") or {}).get("id")
        rec_ids = [sid for sid in (movie.get("similar") or []) if sid in by_id]
        candidates = [by_id[sid] for sid in rec_ids]
        for genre in movie.get("genres") or []:
            candidates.extend(by_genre.get(genre, []))
        picked = rank(
            movie, candidates, series_id=series_id, bonus_ids=rec_ids, casts=casts
        )
        if picked:
            result[movie["id"]] = [candidate["id"] for candidate in picked]
    return result


def repair_similar(movies, cast_map=None):
    """Пересобирает similar у всего каталога: ссылки только на свои фильмы,
    без частей той же серии, с жанровым минимумом и внятным рейтингом."""
    new = similar_map(movies, cast_map=cast_map)
    for movie in movies:
        ids = new.get(movie["id"])
        if ids:
            movie["similar"] = ids
        else:
            movie.pop("similar", None)
    return new
