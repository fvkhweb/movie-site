"""Достоверность оценок: сырому vote_average TMDB без голосов не верим.

Сайт и приложение скрывают оценку при rating <= 0, поэтому недостоверную
оценку достаточно погасить нулём — формат данных не меняется. Оценки
Кинопоиска и IMDb проверяются своими правилами и не пересчитываются.
"""

from datetime import date

# Меньше 50 голосов — это пара случайных оценок, а не рейтинг
MIN_VOTES = 50

# Источники, которые не трогаем: у них своя шкала и свои проверки
PROTECTED_SOURCES = ("kp",)
PROTECTED_RATING_SOURCES = ("imdb",)


def movie_year(movie):
    year = str(movie.get("year") or "")
    if year.isdigit() and 1880 <= int(year) <= 2100:
        return int(year)
    release = str(movie.get("release_date") or "")
    if len(release) >= 4 and release[:4].isdigit():
        return int(release[:4])
    return 0


def rating_trusted(movie, current_year=None):
    """Можно ли показывать оценку фильма.

    Архивным карточкам vote_count не писался вовсе — их оценки считаем
    достоверными, кроме фильмов текущего года: у новинки без числа голосов
    верить нечему.
    """
    if not movie.get("rating"):
        return True
    if movie.get("source") in PROTECTED_SOURCES:
        return True
    if movie.get("rating_source") in PROTECTED_RATING_SOURCES:
        return True
    votes = movie.get("vote_count")
    if votes is None:
        if current_year is None:
            current_year = date.today().year
        return movie_year(movie) != current_year
    return int(votes) >= MIN_VOTES


def sanitize_ratings(movies, current_year=None):
    """Гасит недостоверные оценки. Возвращает id скрытых фильмов."""
    if current_year is None:
        current_year = date.today().year
    hidden = []
    for movie in movies:
        if rating_trusted(movie, current_year):
            continue
        movie["rating"] = 0
        hidden.append(movie.get("id"))
    return hidden
