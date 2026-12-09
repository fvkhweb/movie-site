"""Статические страницы фильмов, подборок и sitemap.xml.

Нужны поисковикам: hash-маршрут #movie/123 не индексируется как отдельная
страница. Для каждого фильма создаётся film/<id>/index.html с title,
description, canonical, OG и JSON-LD, а также ссылка в SPA.

Подборки из data/collections.json получают collections/index.html со списком
и collections/<id>/index.html с фильмами: те же метаданные, хлебные крошки
и ссылки на постоянные страницы фильмов.

Запуск из корня репозитория: python scripts/generate_pages.py
"""

import html
import json
import os
import re
import shutil

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DATA = os.path.join(ROOT, "data")
FILM_DIR = os.path.join(ROOT, "film")
COLLECTIONS_DIR = os.path.join(ROOT, "collections")
BASE = "https://xn----7sbmqbckshk.xn--p1ai"
COLLECTIONS_URL = f"{BASE}/collections/"

STYLE = """
    :root{color-scheme:dark}
    *{box-sizing:border-box}
    body{margin:0;background:#090b0f;color:#dce2eb;font-family:Manrope,Arial,sans-serif;line-height:1.6}
    main{max-width:980px;margin:0 auto;padding:34px 20px 70px}
    .back{color:#8a8f9a;text-decoration:none;font-size:13px;font-weight:700}
    .back:hover{color:#7fa0ff}
    article{display:grid;grid-template-columns:220px 1fr;gap:28px;margin-top:26px}
    img{width:100%;aspect-ratio:2/3;object-fit:cover;border-radius:12px;border:1px solid #ffffff14;background:#17181c}
    h1{font-size:clamp(24px,4vw,38px);line-height:1.15;margin:0 0 6px}
    .year{color:#8a8f9a;font-weight:400}
    .meta{color:#9aa3b1;margin:0 0 12px}
    .ratings{display:flex;gap:10px;flex-wrap:wrap;margin-bottom:16px;font-size:13px;color:#cdd5e0}
    .ratings span{border:1px solid #384252;border-radius:6px;padding:5px 9px}
    .desc{color:#a2adbb;font-size:14px}
    .cta{display:inline-block;margin-top:22px;padding:12px 18px;border-radius:8px;background:#2f6bff;color:#fff;text-decoration:none;font-weight:800}
    .similar,.collections{margin-top:30px}
    .similar h2,.collections h2{font-size:15px;margin:0 0 10px}
    .similar ul,.collections ul{list-style:none;padding:0;margin:0;display:flex;flex-wrap:wrap;gap:8px}
    .similar a,.collections a{display:inline-block;border:1px solid #384252;border-radius:6px;padding:6px 10px;color:#c6d0de;text-decoration:none;font-size:12px}
    .similar a:hover,.collections a:hover{border-color:#2f6bff;color:#fff}
    .series{margin-top:30px}
    .series h2{font-size:15px;margin:0 0 10px}
    .series ol{list-style:none;padding:0;margin:0;display:flex;flex-wrap:wrap;gap:8px;counter-reset:part}
    .series li{counter-increment:part}
    .series a{display:inline-block;border:1px solid #384252;border-radius:6px;padding:6px 10px;color:#c6d0de;text-decoration:none;font-size:12px}
    .series a:before{content:counter(part) ". ";color:#7fa0ff;font-weight:700}
    .series a:hover{border-color:#2f6bff;color:#fff}
    .series a.current{border-color:#2f6bff;background:#2f6bff1a;color:#fff}
    .note{margin-top:26px;color:#6f7783;font-size:11px}
    @media(max-width:640px){article{grid-template-columns:120px 1fr;gap:16px}main{padding-top:20px}}
"""

COLLECTION_STYLE = """
    .lead{color:#a2adbb;font-size:15px;max-width:720px;margin:0 0 26px}
    .crumbs{font-size:13px;color:#8a8f9a;margin-bottom:14px}
    .crumbs a{color:#8a8f9a;text-decoration:none}
    .crumbs a:hover{color:#7fa0ff}
    .crumbs span{color:#dce2eb}
    .count{display:inline-block;border:1px solid #384252;border-radius:6px;padding:3px 8px;font-size:11px;color:#c6d0de}
    .cards{list-style:none;padding:0;margin:0;display:grid;grid-template-columns:repeat(auto-fill,minmax(260px,1fr));gap:18px}
    .card{display:block;border:1px solid #ffffff14;border-radius:14px;overflow:hidden;background:#11141a;color:inherit;text-decoration:none}
    .card:hover{border-color:#3d5fd6}
    .card img{width:100%;aspect-ratio:16/9;object-fit:cover;border:0;border-radius:0;background:#17181c}
    .card-body{padding:14px 16px 16px}
    .card h2{font-size:16px;line-height:1.3;margin:0 0 6px}
    .card p{margin:0 0 10px;color:#8f99a8;font-size:13px}
    .films{list-style:none;padding:0;margin:8px 0 0;display:grid;grid-template-columns:repeat(auto-fill,minmax(150px,1fr));gap:16px}
    .films a{display:block;color:inherit;text-decoration:none}
    .films img{aspect-ratio:2/3;border-radius:10px}
    .films a:hover img{border-color:#3d5fd6}
    .film-name{display:block;font-size:13px;line-height:1.35;margin-top:8px;color:#dce2eb}
    .film-year{display:block;font-size:12px;color:#8a8f9a}
    .toolbar{margin:22px 0 26px;display:flex;align-items:center;gap:12px;flex-wrap:wrap}
    .toolbar .cta{margin-top:0}
"""


def text(value):
    return html.escape(str(value or ""), quote=True)


def short(text_value, limit=160):
    value = re.sub(r"\s+", " ", str(text_value or "")).strip()
    if len(value) <= limit:
        return value
    cut = value[:limit].rsplit(" ", 1)[0].rstrip(",.;:")
    return cut + "…"


def poster_url(movie):
    poster = movie.get("poster") or ""
    if poster.startswith(("http://", "https://")):
        return poster
    return f"{BASE}/{poster.lstrip('/')}"


def relative_poster(movie):
    """Путь к постеру относительно страницы collections/<id>/."""
    poster = movie.get("poster") or ""
    if poster.startswith(("http://", "https://")):
        return poster
    return f"../../{poster.lstrip('/')}"



def films_count(number):
    tail = number % 10
    hundred = number % 100
    if tail == 1 and hundred != 11:
        word = "фильм"
    elif 2 <= tail <= 4 and not 12 <= hundred <= 14:
        word = "фильма"
    else:
        word = "фильмов"
    return f"{number} {word}"


def collection_cover(collection):
    """Локальная обложка подборки: снимок кадра с TMDB, скачанный в репозиторий.

    Ссылаться на image.tmdb.org нельзя: из России он недоступен, и картинка
    не открывается ни у людей, ни у робота.
    """
    path = f"posters/collections/{collection['id']}.webp"
    if os.path.exists(os.path.join(ROOT, path)):
        return path
    return ""


def collection_image(collection, items):
    """OG-картинка: обложка подборки, иначе постер первого фильма."""
    cover = collection_cover(collection)
    if cover:
        return f"{BASE}/{cover}"
    if items:
        return poster_url(items[0])
    return f"{BASE}/favicon.png"


def collection_schema(collection, items):
    cid = collection["id"]
    schema = {
        "@context": "https://schema.org",
        "@type": "CollectionPage",
        "name": collection.get("title") or "Подборка",
        "url": f"{BASE}/collections/{cid}/",
        "description": collection.get("description") or "",
        "inLanguage": "ru",
        "isPartOf": {"@type": "WebSite", "name": "Что посмотреть?", "url": f"{BASE}/"},
        "mainEntity": {
            "@type": "ItemList",
            "numberOfItems": len(items),
            "itemListElement": [
                {
                    "@type": "ListItem",
                    "position": position,
                    "url": f"{BASE}/film/{movie['id']}/",
                    "name": movie.get("title") or "Фильм",
                }
                for position, movie in enumerate(items, 1)
            ],
        },
    }
    image = collection_image(collection, items)
    if image:
        schema["image"] = image
    return json.dumps(schema, ensure_ascii=False).replace("</", "<\\/")


def render_collections_index(collections):
    """Страница списка подборок: collections/index.html."""
    url = COLLECTIONS_URL
    page_title = "Подборки фильмов — Что посмотреть?"
    description = (
        "Тематические подборки фильмов: новогодние и рождественские истории, фэнтези, "
        "триллеры с неожиданным финалом, боевики, фантастика и многое другое. "
        "Выбирайте подборку и смотрите фильмы в каталоге."
    )
    image = ""
    if collections:
        first_collection, first_items = collections[0]
        image = collection_image(first_collection, first_items)

    cards = []
    for collection, items in collections:
        cid = collection["id"]
        # Путь от страницы /collections/, а не абсолютный: так сайт
        # открывается и на локальном сервере, и после смены домена.
        cover = collection_cover(collection)
        if cover:
            card_image = f"../{cover}"
        elif items and (items[0].get("poster") or "").startswith(("http://", "https://")):
            card_image = items[0]["poster"]
        elif items:
            card_image = f"../{(items[0].get('poster') or 'favicon.png').lstrip('/')}"
        else:
            card_image = "../favicon.png"
        cards.append(
            f'<li><a class="card" href="{text(cid)}/">'
            f'<img src="{text(card_image)}" alt="{text(collection.get("title") or "Подборка")}" loading="lazy">'
            f'<div class="card-body"><h2>{text(collection.get("title") or "Подборка")}</h2>'
            f'<p>{text(short(collection.get("description") or "", 140))}</p>'
            f'<span class="count">{text(films_count(len(items)))}</span></div></a></li>'
        )

    schema = {
        "@context": "https://schema.org",
        "@type": "CollectionPage",
        "name": "Подборки фильмов",
        "url": url,
        "description": description,
        "inLanguage": "ru",
        "isPartOf": {"@type": "WebSite", "name": "Что посмотреть?", "url": f"{BASE}/"},
        "mainEntity": {
            "@type": "ItemList",
            "numberOfItems": len(collections),
            "itemListElement": [
                {
                    "@type": "ListItem",
                    "position": position,
                    "url": f"{BASE}/collections/{collection['id']}/",
                    "name": collection.get("title") or "Подборка",
                }
                for position, (collection, _items) in enumerate(collections, 1)
            ],
        },
    }
    if image:
        schema["image"] = image
    schema_json = json.dumps(schema, ensure_ascii=False).replace("</", "<\\/")
    image_meta = f'  <meta property="og:image" content="{text(image)}">\n' if image else ""

    return f"""<!DOCTYPE html>
<html lang="ru">
<head>
  <meta charset="UTF-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src 'self' https: data:; style-src 'unsafe-inline'; script-src 'self' https://mc.yandex.ru; connect-src https://mc.yandex.ru https://yandex.ru; frame-src https://mc.yandex.ru; base-uri 'self'">
  <meta name="referrer" content="strict-origin-when-cross-origin">
  <meta name="robots" content="max-image-preview:large">
  <title>{text(page_title)}</title>
  <meta name="description" content="{text(description)}">
  <link rel="canonical" href="{text(url)}">
  <meta property="og:type" content="website">
  <meta property="og:title" content="{text(page_title)}">
  <meta property="og:description" content="{text(description)}">
{image_meta}  <meta property="og:url" content="{text(url)}">
  <meta name="twitter:card" content="summary_large_image">
  <script type="application/ld+json">{schema_json}</script>
  <style>{STYLE}{COLLECTION_STYLE}</style>
</head>
<body>
  <main>
    <a class="back" href="../">← Что посмотреть?</a>
    <h1>Подборки фильмов</h1>
    <p class="lead">{text(description)}</p>
    <ul class="cards">{"".join(cards)}</ul>
    <p class="note">Данные и постеры принадлежат их правообладателям. Этот продукт использует TMDB API, но не одобрен и не сертифицирован TMDB.</p>
  </main>
  <script src="../analytics.js" defer></script>
</body>
</html>
"""


def render_collection(collection, items):
    """Страница одной подборки: collections/<id>/index.html."""
    cid = collection["id"]
    title = collection.get("title") or "Подборка"
    description = collection.get("description") or ""
    url = f"{BASE}/collections/{cid}/"
    page_title = f"{title} — Что посмотреть?"
    meta_description = short(description) or f"Подборка фильмов «{title}»."
    image = collection_image(collection, items)
    image_meta = f'  <meta property="og:image" content="{text(image)}">\n' if image else ""

    films = []
    for movie in items:
        mid = movie["id"]
        movie_title = movie.get("title") or "Фильм"
        year = movie.get("year") or ""
        year_html = f'<span class="film-year">{text(year)}</span>' if year else ""
        films.append(
            f'<li><a href="../../film/{mid}/">'
            f'<img src="{text(relative_poster(movie))}" alt="{text(movie_title)}" loading="lazy">'
            f'<span class="film-name">{text(movie_title)}</span>{year_html}</a></li>'
        )

    return f"""<!DOCTYPE html>
<html lang="ru">
<head>
  <meta charset="UTF-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src 'self' https: data:; style-src 'unsafe-inline'; script-src 'self' https://mc.yandex.ru; connect-src https://mc.yandex.ru https://yandex.ru; frame-src https://mc.yandex.ru; base-uri 'self'">
  <meta name="referrer" content="strict-origin-when-cross-origin">
  <meta name="robots" content="max-image-preview:large">
  <title>{text(page_title)}</title>
  <meta name="description" content="{text(meta_description)}">
  <link rel="canonical" href="{text(url)}">
  <meta property="og:type" content="website">
  <meta property="og:title" content="{text(page_title)}">
  <meta property="og:description" content="{text(meta_description)}">
{image_meta}  <meta property="og:url" content="{text(url)}">
  <meta name="twitter:card" content="summary_large_image">
  <script type="application/ld+json">{collection_schema(collection, items)}</script>
  <style>{STYLE}{COLLECTION_STYLE}</style>
</head>
<body>
  <main>
    <nav class="crumbs"><a href="../../">Главная</a> → <a href="../">Подборки</a> → <span>{text(title)}</span></nav>
    <h1>{text(title)}</h1>
    <p class="lead">{text(description) or "Описание подборки отсутствует."}</p>
    <div class="toolbar">
      <a class="cta" href="../../#collections/{text(cid)}">Смотреть в каталоге</a>
      <span class="count">{text(films_count(len(items)))}</span>
    </div>
    <ul class="films">{"".join(films)}</ul>
    <p class="note">Данные и постеры принадлежат их правообладателям. Этот продукт использует TMDB API, но не одобрен и не сертифицирован TMDB.</p>
  </main>
  <script src="../../analytics.js" defer></script>
</body>
</html>
"""


def render(movie, genre_names, movies_by_id, series_items, movie_collections=()):
    mid = movie["id"]
    title = movie.get("title") or "Без названия"
    year = movie.get("year") or ""
    original = movie.get("original_title") or ""
    description = movie.get("description") or movie.get("description_en") or ""
    url = f"{BASE}/film/{mid}/"
    image = poster_url(movie)
    poster = movie.get("poster") or ""
    img_src = poster if poster.startswith(("http://", "https://")) else f"../../{poster.lstrip('/')}"

    genre_list = [genre_names.get(g, "") for g in movie.get("genres") or []]
    genre_list = [g for g in genre_list if g]
    director = movie.get("director") or ""

    ratings = []
    if movie.get("rating"):
        ratings.append(f"TMDB ★ {float(movie['rating']):.1f}")
    if movie.get("kp_rating"):
        ratings.append(f"Кинопоиск ★ {float(movie['kp_rating']):.1f}")
    if movie.get("runtime"):
        ratings.append(f"{int(movie['runtime'])} мин")

    meta_parts = [original, director, ", ".join(genre_list)]
    meta_line = " · ".join(part for part in meta_parts if part)

    schema = {
        "@context": "https://schema.org",
        "@type": "Movie",
        "name": title,
        "url": url,
        "image": image,
        "description": description,
    }
    if original:
        schema["alternateName"] = original
    if year:
        schema["datePublished"] = movie.get("release_date") or year
    if genre_list:
        schema["genre"] = genre_list
    if director:
        # У фильма может быть несколько режиссёров — schema.org ждёт массив Person.
        schema["director"] = [
            {"@type": "Person", "name": name.strip()}
            for name in director.split(",")
            if name.strip()
        ]
    # aggregateRating без ratingCount Google помечает как неполный,
    # поэтому рейтинг в разметку не отдаём: карточку и так видно на странице.
    schema_json = json.dumps(schema, ensure_ascii=False).replace("</", "<\\/")

    title_year = f"{title} ({year})" if year else title
    year_span = f' <span class="year">{text(year)}</span>' if year else ""
    meta_description = short(description) or f"Описание фильма {title}."
    ratings_html = "".join(f"<span>{text(r)}</span>" for r in ratings)
    ratings_block = f'<div class="ratings">{ratings_html}</div>' if ratings else ""
    meta_block = f'<p class="meta">{text(meta_line)}</p>' if meta_line else ""

    # Внутренние ссылки на похожие фильмы: поисковики обходят статичные
    # страницы не только по sitemap, но и по ссылкам между ними.
    similar_items = [
        movies_by_id[sid]
        for sid in (movie.get("similar") or [])
        if sid != mid and sid in movies_by_id
    ][:6]
    # Подборки, в которые входит фильм, — со ссылками на них.
    collections_block = ""
    if movie_collections:
        collection_links = "".join(
            f'<li><a href="../../collections/{text(cid)}/">{text(title)}</a></li>'
            for cid, title in movie_collections
        )
        collections_block = (
            '<section class="collections"><h2>В подборках</h2>'
            f"<ul>{collection_links}</ul></section>"
        )

    similar_block = ""
    if similar_items:
        links = "".join(
            f'<li><a href="../{m["id"]}/">{text(m.get("title") or "Фильм")}</a></li>'
            for m in similar_items
        )
        similar_block = f'<section class="similar"><h2>Похожие фильмы</h2><ul>{links}</ul></section>'

    # Части той же серии, которые есть в каталоге, — по порядку выхода.
    series_block = ""
    if len(series_items) > 1:
        series_name = (movie.get("series") or {}).get("name") or "Серия"
        series_links = []
        for part in series_items:
            part_title = text(part.get("title") or "Фильм")
            part_year = f" ({text(part['year'])})" if part.get("year") else ""
            current = ' class="current"' if part["id"] == mid else ""
            series_links.append(
                f'<li><a{current} href="../{part["id"]}/">{part_title}{part_year}</a></li>'
            )
        series_block = (
            f'<section class="series"><h2>Серия «{text(series_name)}»</h2>'
            f'<ol>{"".join(series_links)}</ol></section>'
        )

    return f"""<!DOCTYPE html>
<html lang="ru">
<head>
  <meta charset="UTF-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src 'self' https: data:; style-src 'unsafe-inline'; script-src 'self' https://mc.yandex.ru; connect-src https://mc.yandex.ru https://yandex.ru; frame-src https://mc.yandex.ru; base-uri 'self'">
  <meta name="referrer" content="strict-origin-when-cross-origin">
  <meta name="robots" content="max-image-preview:large">
  <title>{text(title_year)} — Что посмотреть?</title>
  <meta name="description" content="{text(meta_description)}">
  <link rel="canonical" href="{text(url)}">
  <meta property="og:type" content="video.movie">
  <meta property="og:title" content="{text(title_year)}">
  <meta property="og:description" content="{text(short(description))}">
  <meta property="og:image" content="{text(image)}">
  <meta property="og:url" content="{text(url)}">
  <meta name="twitter:card" content="summary_large_image">
  <script type="application/ld+json">{schema_json}</script>
  <style>{STYLE}</style>
</head>
<body>
  <main>
    <a class="back" href="../../">← Что посмотреть?</a>
    <article>
      <img src="{text(img_src)}" alt="{text(title)}" loading="eager">
      <div>
        <h1>{text(title)}{year_span}</h1>
        {meta_block}
        {ratings_block}
        <p class="desc">{text(description) or "Описание отсутствует."}</p>
        <a class="cta" href="../../#movie/{mid}">Открыть в каталоге</a>
        <p class="note">Данные и постеры принадлежат их правообладателям. Этот продукт использует TMDB API, но не одобрен и не сертифицирован TMDB.</p>
      </div>
    </article>
    {collections_block}
    {series_block}
    {similar_block}
  </main>
  <script src="../../analytics.js" defer></script>
</body>
</html>
"""


def write_atomic(path, content):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8", newline="\n") as f:
        f.write(content)
    os.replace(tmp, path)


SHELL_ROUTES = ("catalog", "nowplaying", "saved", "trending", "soon", "actor")


def write_shells():
    """Разделы живут по своим адресам: /catalog/, /nowplaying/, /saved/ и т.д.

    GitHub Pages не переписывает пути, поэтому в каждом каталоге лежит копия
    оболочки приложения. Адрес открывается с кодом 200, а нужный экран
    рисует роутер по пути. Для поисковика это дубль главной — закрываем
    его noindex, чтобы не плодить одинаковые страницы.
    """
    index_path = os.path.join(ROOT, "index.html")
    with open(index_path, "rb") as f:
        source = f.read().decode("utf-8")
    shell = source.replace(
        '<meta name="robots" content="max-image-preview:large">',
        '<meta name="robots" content="noindex, follow">',
    )
    for name in SHELL_ROUTES:
        write_atomic(os.path.join(ROOT, name, "index.html"), shell)
    return len(SHELL_ROUTES)


def main():
    with open(os.path.join(DATA, "movies.json"), encoding="utf-8") as f:
        movies = json.load(f)
    with open(os.path.join(DATA, "genres.json"), encoding="utf-8") as f:
        genres = json.load(f)
    genre_names = {g["id"]: g["name"] for g in genres if isinstance(g, dict)}

    os.makedirs(FILM_DIR, exist_ok=True)
    movies_by_id = {m["id"]: m for m in movies if isinstance(m.get("id"), int)}
    series_groups = {}
    for movie in movies_by_id.values():
        series_id = (movie.get("series") or {}).get("id")
        if series_id:
            series_groups.setdefault(series_id, []).append(movie)
    series_by_movie = {}
    for group in series_groups.values():
        if len(group) < 2:
            continue
        group.sort(key=lambda m: (
            m.get("release_date") or (f"{m['year']}-01-01" if m.get("year") else "9999-99-99"),
            m["id"],
        ))
        for movie in group:
            series_by_movie[movie["id"]] = group
    with open(os.path.join(DATA, "collections.json"), encoding="utf-8") as f:
        collections_data = json.load(f)
    collections = [
        collection
        for collection in (collections_data.get("collections") or [])
        if isinstance(collection, dict)
        and isinstance(collection.get("id"), str)
        and collection["id"]
    ]
    # Фильм → подборки, в которые он входит: блок «В подборках» на его странице.
    collections_by_movie = {}
    for collection in collections:
        collection_title = collection.get("title") or "Подборка"
        for item_id in collection.get("items") or []:
            collections_by_movie.setdefault(item_id, []).append((collection["id"], collection_title))

    ids = set()
    for movie in movies:
        mid = movie.get("id")
        if not isinstance(mid, int):
            continue
        ids.add(mid)
        write_atomic(
            os.path.join(FILM_DIR, str(mid), "index.html"),
            render(
                movie,
                genre_names,
                movies_by_id,
                series_by_movie.get(mid, []),
                collections_by_movie.get(mid, []),
            ),
        )

    removed = 0
    for name in os.listdir(FILM_DIR):
        path = os.path.join(FILM_DIR, name)
        if os.path.isdir(path) and name.isdigit() and int(name) not in ids:
            shutil.rmtree(path)
            removed += 1

    os.makedirs(COLLECTIONS_DIR, exist_ok=True)
    collection_pages = []
    skipped = {}
    for collection in collections:
        cid = collection["id"]
        raw_items = collection.get("items") or []
        missing = [item for item in raw_items if item not in movies_by_id]
        if missing:
            skipped[cid] = missing
        items = [movies_by_id[item] for item in raw_items if item in movies_by_id]
        collection_pages.append((collection, items))
        write_atomic(
            os.path.join(COLLECTIONS_DIR, cid, "index.html"),
            render_collection(collection, items),
        )

    write_atomic(
        os.path.join(COLLECTIONS_DIR, "index.html"),
        render_collections_index(collection_pages),
    )

    removed_collections = 0
    collection_ids = {collection["id"] for collection, _items in collection_pages}
    for name in os.listdir(COLLECTIONS_DIR):
        path = os.path.join(COLLECTIONS_DIR, name)
        if os.path.isdir(path) and name not in collection_ids:
            shutil.rmtree(path)
            removed_collections += 1

    urls = (
        [f"{BASE}/", f"{BASE}/privacy.html", f"{BASE}/terms.html", f"{BASE}/contacts.html", COLLECTIONS_URL]
        + [f"{BASE}/collections/{collection['id']}/" for collection, _items in collection_pages]
        + [f"{BASE}/film/{mid}/" for mid in sorted(ids)]
    )
    sitemap = (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n'
        + "".join(f"  <url><loc>{url}</loc></url>\n" for url in urls)
        + "</urlset>\n"
    )
    write_atomic(os.path.join(ROOT, "sitemap.xml"), sitemap)
    shells = write_shells()

    print(
        f"страниц: {len(ids)}, подборок: {len(collection_pages)}, разделов: {shells}, "
        f"удалено устаревших: {removed + removed_collections}, url в sitemap: {len(urls)}"
    )
    for cid, missing in skipped.items():
        print(f"подборка {cid}: пропущено id вне каталога: {', '.join(map(str, missing))}")


if __name__ == "__main__":
    main()
