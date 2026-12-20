"""Статические страницы фильмов и sitemap.xml, оболочки активных подборок.

Нужны поисковикам: hash-маршрут #movie/123 не индексируется как отдельная
страница. Для каждого фильма создаётся film/<id>/index.html с title,
description, canonical, OG и JSON-LD, а также ссылка в SPA.

Подборки из data/collections.json остаются активными SPA-страницами:
collections/index.html и collections/<id>/index.html — оболочки с app.js,
уникальными метаданными и скрытым для глаз описанием подборки из старых
статических страниц.

Запуск из корня репозитория: python scripts/generate_pages.py
"""

import datetime
import hashlib
import html
import json
import os
import re
import shutil
from urllib.parse import quote

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DATA = os.path.join(ROOT, "data")
FILM_DIR = os.path.join(ROOT, "film")
COLLECTIONS_DIR = os.path.join(ROOT, "collections")
GENRE_DIR = os.path.join(ROOT, "genre")
GENRE_SLUGS = {
    "боевик": "action",
    "приключения": "adventure",
    "мультфильм": "animation",
    "комедия": "comedy",
    "криминал": "crime",
    "документальный": "documentary",
    "драма": "drama",
    "семейный": "family",
    "фэнтези": "fantasy",
    "история": "history",
    "ужасы": "horror",
    "музыка": "music",
    "детектив": "detective",
    "мелодрама": "romance",
    "фантастика": "sci-fi",
    "телевизионный фильм": "tv-movie",
    "триллер": "thriller",
    "военный": "war",
    "вестерн": "western",
}
BASE = "https://xn----7sbmqbckshk.xn--p1ai"
# Для кнопки «Поделиться»: человеку нужен читаемый адрес, а не punycode.
READABLE_BASE = "https://\u043d\u0430\u0439\u0434\u0438-\u043a\u0438\u043d\u043e.\u0440\u0444"
COLLECTIONS_URL = f"{BASE}/collections/"

SEARCH_ICON = (
    '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" '
    'stroke-width="1.8"><circle cx="10.8" cy="10.8" r="6.8"/><path d="m16 16 5 5"/></svg>'
)
HEART_SVG = (
    '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" '
    'aria-hidden="true"><path d="M20.8 4.6a5.5 5.5 0 0 0-7.8 0L12 5.6l-1-1a5.5 5.5 0 0 0-7.8 '
    '7.8l1 1L12 21l7.8-7.6 1-1a5.5 5.5 0 0 0 0-7.8z"/></svg>'
)

FAVICON_LINKS = (
    '<link rel="icon" href="/favicon.ico" sizes="any">\n'
    '  <link rel="icon" type="image/png" sizes="96x96" href="/icons/icon-96.png">\n'
    '  <link rel="icon" type="image/png" sizes="192x192" href="/icons/icon-192.png">\n'
    '  <link rel="apple-touch-icon" sizes="180x180" href="/icons/apple-touch-icon.png">'
)


def nav_link(label, href, key, active):
    cls = ' class="active"' if key == active else ""
    return f'<a href="{href}"{cls}>{label}</a>'


def site_header(active=""):
    """Шапка как на главной: меню по центру, избранное и поиск справа.

    Статические страницы не грузят app.js, поэтому поиск ведёт на /catalog/
    с якорем #search — там app.js поставит курсор в поле поиска. Якорь
    Google не считает отдельной страницей и не путает с редиректом.
    """
    links = (
        ("Главная", "/", "home"),
        ("Каталог", "/catalog/", "catalog"),
        ("Подборки", "/collections/", "collections"),
        ("Избранное", "/saved/", "saved"),
    )
    nav = "".join(nav_link(label, href, key, active) for label, href, key in links)
    return f"""<header>
    <div class="wrap nav">
      <a class="brand" href="/">ЧТО ПОСМОТРЕТЬ<span>?</span></a>
      <nav class="navlinks">{nav}</nav>
      <div class="navright">
        <span class="favcount" id="favCount">0 В ИЗБРАННОМ</span>
        <a class="iconbtn" href="/catalog/#search" aria-label="Поиск" title="Поиск">{SEARCH_ICON}</a>
      </div>
    </div>
  </header>"""


def hero_sources(movie):
    """Картинка-шапка: широкий кадр TMDB через прокси, затем кадр Кинопоиска."""
    chain = []
    backdrop = movie.get("backdrop") or ""
    if backdrop:
        p = f"image.tmdb.org/t/p/original{backdrop}"
        chain.extend(
            [
                f"https://wsrv.nl/?url={p}&w=1280&output=webp&q=80",
                f"https://images.weserv.nl/?url={p}&w=1280&output=webp&q=80",
                f"https://imagetmdb.com/t/p/w1280{backdrop}",
                f"https://cdn.statically.io/img/image.tmdb.org/t/p/w1280{backdrop}",
                f"https://image.tmdb.org/t/p/w1280{backdrop}",
            ]
        )
    frame = (movie.get("frame") or "").strip()
    if frame:
        small = frame[:-5] + "960x540" if frame.endswith("/orig") else frame
        chain.extend([small, frame])
    return chain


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


def poster_rel(movie, prefix="../../"):
    """Путь к постеру от текущей страницы; если файла нет — заглушка."""
    poster = movie.get("poster") or ""
    if poster.startswith(("http://", "https://")):
        return poster
    if not poster or not os.path.exists(os.path.join(ROOT, poster)):
        return f"{prefix}icons/no-poster.svg"
    return f"{prefix}{poster.lstrip('/')}"


def poster_url(movie):
    """Абсолютный адрес постера для og:image и разметки."""
    poster = movie.get("poster") or ""
    if poster.startswith(("http://", "https://")):
        return poster
    if not poster or not os.path.exists(os.path.join(ROOT, poster)):
        return f"{BASE}/posters/placeholder.webp"
    return f"{BASE}/{poster.lstrip('/')}"


def relative_poster(movie):
    """Путь к постеру относительно страницы collections/<id>/ или film/<id>/."""
    return poster_rel(movie, "../../")



def films_count(number):
    try:
        number = int(number)
    except (TypeError, ValueError):
        return str(number)
    tail = number % 10
    hundred = number % 100
    if tail == 1 and hundred != 11:
        word = "фильм"
    elif 2 <= tail <= 4 and not 12 <= hundred <= 14:
        word = "фильма"
    else:
        word = "фильмов"
    return f"{number:,}".replace(",", " ") + " " + word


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


def page_shell(page_title, description, url, body, assets=None, analytics_src="/analytics.js",
               schema="", image="", og_type="website"):
    """Общая обёртка статической страницы: шапка, меню, подвал, нижнее меню на телефоне."""
    assets = assets or {}
    style_v = assets.get("style", "")
    fonts_v = assets.get("fonts", "")
    effects_css_v = assets.get("effects_css", "")
    newyear_css_v = assets.get("newyear_css", "")
    effects_js_v = assets.get("effects_js", "")
    newyear_js_v = assets.get("newyear_js", "")
    navfx_js_v = assets.get("navfx_js", "")
    header_html = site_header("collections" if url.startswith(COLLECTIONS_URL) else "")
    image_meta = f'  <meta property="og:image" content="{text(image)}">\n' if image else ""
    schema_tag = f'  <script type="application/ld+json">{schema}</script>\n' if schema else ""
    return f"""<!DOCTYPE html>
<html lang="ru">
<head>
  <meta charset="UTF-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src 'self' https: data:; style-src 'self' 'unsafe-inline'; script-src 'self' https://mc.yandex.ru; connect-src https://mc.yandex.ru https://yandex.ru; font-src 'self'; base-uri 'self'">
  <meta name="referrer" content="strict-origin-when-cross-origin">
  <meta name="robots" content="max-image-preview:large">
  <title>{text(page_title)}</title>
  <meta name="description" content="{text(description)}">
  <link rel="canonical" href="{text(url)}">
  {FAVICON_LINKS}
  <link rel="stylesheet" href="/fonts/fonts.css?v={fonts_v}">
  <link rel="stylesheet" href="/style.css?v={style_v}">
  <link rel="stylesheet" href="/effects.css?v={effects_css_v}">
  <link rel="stylesheet" href="/newyear.css?v={newyear_css_v}">
  <meta property="og:type" content="{og_type}">
  <meta property="og:title" content="{text(page_title)}">
  <meta property="og:description" content="{text(description)}">
{image_meta}  <meta property="og:url" content="{text(url)}">
  <meta name="twitter:card" content="summary_large_image">
{schema_tag}</head>
<body class="static">
  {header_html}

  {body}

  <footer>
    <div class="wrap foot">
      <strong>ЧТО ПОСМОТРЕТЬ<span style="color:var(--blue)">?</span></strong>
      <span>Данные — <a href="https://www.themoviedb.org/" target="_blank" rel="noopener">TMDB</a> и <a href="https://kinopoisk.dev" target="_blank" rel="noopener">Кинопоиск API</a></span>
      <nav class="foot-docs">
        <a href="/download/">Приложение</a>
        <a href="/contacts.html">Контакты</a>
        <a href="/privacy.html">Политика конфиденциальности</a>
        <a href="/terms.html">Пользовательское соглашение</a>
      </nav>
    </div>
  </footer>

  <nav class="tabbar" aria-label="Навигация">
    <a href="/"><span>⌂</span>Главная</a>
    <a href="/catalog/"><span>▤</span>Каталог</a>
    <a href="/nowplaying/"><span>◉</span>Обзор</a>
    <a href="/collections/"><span>✦</span>Подборки</a>
    <a href="/saved/"><span>♡</span>Избранное</a>
  </nav>

  <script src="/effects.js?v={effects_js_v}" defer></script>
  <script src="/newyear.js?v={newyear_js_v}" defer></script>
  <script src="/film.js?v=8" defer></script>
  <script src="/navfx.js?v={navfx_js_v}" defer></script>
  <script src="{analytics_src}" defer></script>
</body>
</html>
"""


def movie_card(movie, genre_names, prefix="../../", rank=None):
    """Карточка фильма в оформлении каталога: постер, название, год и жанр."""
    mid = movie["id"]
    movie_title = movie.get("title") or "Фильм"
    genre = ""
    for gid in movie.get("genres") or []:
        genre = genre_names.get(gid, "")
        if genre:
            break
    sub_parts = [str(movie.get("year") or ""), genre.upper() if genre else ""]
    sub = " · ".join(part for part in sub_parts if part)
    rating = movie.get("rating")
    rating_html = ""
    if rating:
        rating_html = (
            '<span class="poster-rating"><span class="rating-star" aria-hidden="true">★</span>'
            f"<span>{float(rating):.1f}</span></span>"
        )
    rank_html = f'<span class="poster-rank">{int(rank):03d}</span>' if rank else ""
    poster_src = poster_rel(movie, prefix)
    return (
        '<article class="movie">'
        f'<a class="movie-link" href="{prefix}film/{mid}/" aria-label="Открыть «{text(movie_title)}»">'
        f'<div class="poster"><img alt="{text(movie_title)}" loading="lazy" src="{text(poster_src)}">'
        f"{rating_html}{rank_html}</div>"
        f'<div class="movie-title">{text(movie_title)}</div>'
        f'<div class="movie-sub">{text(sub)}</div>'
        "</a></article>"
    )


def home_rail_card(movie, genre_names=None, upcoming=False):
    """Компактная карточка для статического рельса на главной."""
    mid = movie["id"]
    title = movie.get("title") or "Фильм"
    if upcoming and movie.get("release_date"):
        sub = "В КИНО " + human_date(movie["release_date"]).upper()
    elif movie.get("rating"):
        sub = f"★ {float(movie['rating']):.1f}"
    else:
        sub = str(movie.get("year") or "")
    return (
        f'<a class="rail-card" href="/film/{mid}/" title="{text(title)}">'
        f'<div class="poster"><img alt="{text(title)}" loading="lazy" src="{text(poster_rel(movie, "/"))}"></div>'
        f'<div class="movie-title">{text(title)}</div>'
        f'<div class="movie-sub">{text(sub)}</div>'
        "</a>"
    )


def inject_home_static(movies, movies_by_id, genre_names, lists):
    """Кладёт в главную статические карточки и ссылки для поисковых роботов.

    app.js при загрузке заменит эти блоки на обычную выдачу каталога, но без JS
    страница остаётся полезной: в ней есть ссылки на конкретные фильмы.
    """
    index_path = os.path.join(ROOT, "index.html")
    with open(index_path, encoding="utf-8") as f:
        page = f.read()

    picks = [movie for movie in movies if movie.get("id") and movie.get("title")][:12]
    now = [movies_by_id[mid] for mid in (lists.get("now_playing") or []) if mid in movies_by_id][:10]
    if not now:
        now = picks[:10]

    today = datetime.date.today().isoformat()
    upcoming = [
        movies_by_id[mid]
        for mid in (lists.get("upcoming") or [])
        if mid in movies_by_id
    ]
    upcoming = [
        movie for movie in upcoming
        if (movie.get("release_date") or "")[:10] >= today
    ]
    upcoming.sort(key=lambda movie: movie.get("release_date") or "9999-99-99")
    if not upcoming:
        upcoming = [
            movies_by_id[mid]
            for mid in (lists.get("upcoming") or [])
            if mid in movies_by_id
        ]
    upcoming = upcoming[:8]

    blocks = {
        "GRID": "".join(movie_card(movie, genre_names, "/") for movie in picks),
        "NOW": "".join(home_rail_card(movie) for movie in now),
        "SOON": "".join(home_rail_card(movie, upcoming=True) for movie in upcoming),
    }
    for name, value in blocks.items():
        start = f"<!-- SEO_HOME_{name}_START -->"
        end = f"<!-- SEO_HOME_{name}_END -->"
        pattern = re.compile(re.escape(start) + r".*?" + re.escape(end), re.S)
        if not pattern.search(page):
            print(f"главная: не найдены маркеры {name}, блок не обновлён")
            continue
        page = pattern.sub(lambda _match, s=start, v=value, e=end: s + v + e, page, count=1)
    write_atomic(index_path, page)


def load_collection_intros():
    """Редакционные вступления к подборкам — отдельно от данных каталога."""
    path = os.path.join(ROOT, "scripts", "collection_intros.json")
    if not os.path.exists(path):
        return {}
    with open(path, encoding="utf-8") as f:
        data = json.load(f)
    return {str(key): str(value) for key, value in data.items() if value}


def app_shell(template, page_title, description, url, view, page_html="", schema="", image=""):
    """Оболочка SPA-раздела на основе index.html с уникальными метаданными.

    Активные подборки рисует app.js, но поисковик получает правильные
    title/description/canonical, JSON-LD и видимый статический текст страницы.
    """
    page = template
    # Статическая выдача главной не должна дублироваться на страницах подборок.
    for name in ("GRID", "NOW", "SOON"):
        page = re.sub(
            rf"(<!-- SEO_HOME_{name}_START -->).*?(<!-- SEO_HOME_{name}_END -->)",
            r"\1\2",
            page,
            count=1,
            flags=re.S,
        )
    page = re.sub(r"<title>.*?</title>", f"<title>{text(page_title)}</title>", page, count=1, flags=re.S)
    page = re.sub(
        r'<meta name="description" content="[^"]*">',
        f'<meta name="description" content="{text(description)}">',
        page,
        count=1,
    )
    page = re.sub(
        r'<link rel="canonical" href="[^"]*">',
        f'<link rel="canonical" href="{text(url)}">',
        page,
        count=1,
    )
    for prop, value in (
        ("og:title", page_title),
        ("og:description", description),
        ("og:url", url),
        ("og:image", image),
    ):
        if not value:
            continue
        page = re.sub(
            rf'(<meta property="{prop}" content=")[^"]*(">)',
            lambda match, v=value: f"{match.group(1)}{text(v)}{match.group(2)}",
            page,
            count=1,
        )
    if image:
        page = re.sub(
            r'(<meta name="twitter:card" content=")[^"]*(">)',
            r"\1summary_large_image\2",
            page,
            count=1,
        )
    page = page.replace("<body>", f'<body data-view="{view}">', 1)
    if page_html:
        page = page.replace(
            '<section id="collectionsPage" hidden></section>',
            f'<section id="collectionsPage">\n    {page_html}\n  </section>',
            1,
        )
    if schema:
        schema_tag = f'  <script type="application/ld+json">{schema}</script>\n'
        page = page.replace("</head>", schema_tag + "</head>", 1)
    return page


def render_collections_shell(collections, template):
    """Активная страница списка подборок: collections/index.html."""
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

    tiles = []
    for collection, items in collections:
        if not items:
            continue
        cid = collection["id"]
        cover = collection_cover(collection)
        first_poster = poster_rel(items[0], "/")
        src = f"/{cover}" if cover else first_poster
        fallback_attr = f' data-fallback="{text(first_poster)}"' if cover else ""
        total = (
            f" из {collection['total']}"
            if collection.get("total") and collection["total"] > len(items)
            else ""
        )
        source = " · LETTERBOXD" if collection.get("source") == "letterboxd" else ""
        meta_line = f"{films_count(len(items)).upper()}{total}{source}"
        title = collection.get("title") or "Подборка"
        description = collection.get("description") or ""
        desc_html = f'<p class="coll-tile-desc">{text(description)}</p>' if description else ""
        tiles.append(
            f'<a class="coll-tile" href="/collections/{text(cid)}/" data-coll-link="{text(cid)}" title="{text(title)}">'
            f'<div class="coll-cover"><img alt="" loading="lazy" decoding="async" src="{text(src)}"{fallback_attr}>'
            f'<span class="coll-cover-count">{len(items)}</span></div>'
            f'<div class="coll-tile-body">'
            f'<div class="coll-tile-title">{text(title)}</div>'
            f'<div class="coll-tile-meta">{text(meta_line)}</div>'
            f'{desc_html}'
            f'</div>'
            "</a>"
        )
    page_html = (
        '<div class="wrap coll-page-head">'
        '<a class="movie-back" href="/" data-nav title="На главную">← На главную</a>'
        '<div class="section-head"><h1 class="section-title">Подборки фильмов</h1></div>'
        f'<p class="coll-desc">{text(description)}</p>'
        "</div>"
        f'<div class="wrap"><div class="coll-tiles">{"".join(tiles)}</div></div>'
    )
    return app_shell(
        template,
        page_title=page_title,
        description=description,
        url=url,
        view="collections",
        page_html=page_html,
        schema=schema_json,
        image=image,
    )


def render_collection_shell(collection, items, template, intro="", genre_names=None):
    """Активная страница одной подборки: collections/<id>/index.html."""
    cid = collection["id"]
    title = collection.get("title") or "Подборка"
    description = collection.get("description") or ""
    url = f"{BASE}/collections/{cid}/"
    page_title = f"{title} — Что посмотреть?"
    meta_description = short(description) or f"Подборка фильмов «{title}»."
    image = collection_image(collection, items)
    cards_html = "".join(
        movie_card(movie, genre_names or {}, "/", rank=position)
        for position, movie in enumerate(items, 1)
    )
    if not cards_html:
        cards_html = '<div class="empty">Фильмы подборки появятся после следующего обновления базы.</div>'
    desc_html = f'<p class="coll-desc">{text(description)}</p>' if description else ""
    intro_html = f'<p class="coll-intro">{text(intro)}</p>' if intro else ""
    page_html = (
        '<div class="wrap coll-page-head">'
        '<a class="movie-back" href="/collections/" data-nav title="Все подборки">← Все подборки</a>'
        f'<div class="section-head"><h1 class="section-title">{text(title)}</h1>'
        f'<div class="section-meta">{text(films_count(len(items)))}</div></div>'
        f"{desc_html}{intro_html}"
        "</div>"
        f'<div class="wrap"><div class="grid">{cards_html}</div></div>'
    )
    return app_shell(
        template,
        page_title=page_title,
        description=meta_description,
        url=url,
        view="collection",
        page_html=page_html,
        schema=collection_schema(collection, items),
        image=image,
    )

def render_genre(genre, items, genre_names=None, assets=None):
    """Статическая страница жанра: /genre/<slug>/."""
    genre_names = genre_names or {}
    name = genre.get("name") or "жанр"
    display = name[:1].upper() + name[1:]
    slug = GENRE_SLUGS.get(name)
    if not slug:
        return None
    url = f"{BASE}/genre/{slug}/"
    page_title = f"Фильмы в жанре «{display}» — Что посмотреть?"
    intro = (
        f"В каталоге — {films_count(len(items))} в жанре «{display}». "
        "В подборке собраны самые заметные картины, с которых удобно начать знакомство "
        "или освежить список любимых фильмов. Ниже — 60 фильмов с постерами и ссылками "
        "на подробные страницы; остальные можно найти в каталоге по фильтрам."
    )
    meta_description = short(intro) or f"Фильмы в жанре «{display}»."
    top_items = sorted(
        items,
        key=lambda movie: (
            (movie.get("rating") or 0) * (movie.get("vote_count") or 0),
            movie.get("popularity") or 0,
        ),
        reverse=True,
    )[:60]
    cards = "".join(movie_card(movie, genre_names) for movie in top_items)
    image = poster_url(top_items[0]) if top_items else ""

    schema = {
        "@context": "https://schema.org",
        "@type": "CollectionPage",
        "name": f"Фильмы в жанре «{display}»",
        "url": url,
        "description": intro,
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
                for position, movie in enumerate(top_items, 1)
            ],
        },
    }
    if image:
        schema["image"] = image
    schema_json = json.dumps(schema, ensure_ascii=False).replace("</", "<\\/")

    body = f"""<main>
    <div class="wrap coll-page-head">
      <a class="film-back" href="/">← На главную</a>
      <div class="section-head"><h1 class="section-title">Фильмы в жанре «{text(display)}»</h1><div class="section-meta">{text(films_count(len(items)))}</div></div>
      <p class="coll-desc">{text(intro)}</p>
    </div>
    <div class="wrap"><div class="grid">{cards}</div></div>
  </main>"""

    return page_shell(
        page_title=page_title,
        description=meta_description,
        url=url,
        body=body,
        assets=assets,
        analytics_src="../../analytics.js",
        schema=schema_json,
        image=image,
    )


def asset_version(path):
    with open(path, "rb") as f:
        return hashlib.sha256(f.read().replace(b"\r\n", b"\n")).hexdigest()[:8]


COUNTRY_ALIAS = {"United States": "United States of America", "USA": "United States of America"}


def load_country_ru():
    """Названия стран по-русски лежат в app.js — берём оттуда, чтобы не держать две копии."""
    try:
        with open(os.path.join(ROOT, "app.js"), encoding="utf-8") as f:
            source = f.read()
        start = source.index("const COUNTRY_RU =") + len("const COUNTRY_RU =")
        end = source.index("\n};", start)
        raw = source[start:end + 2]
        # В app.js это JS-объект: перед закрывающей скобкой стоит висячая запятая.
        return json.loads(re.sub(r",\s*}", "}", raw.strip()))
    except Exception:
        return {}


COUNTRY_RU = load_country_ru()


def country_label(name):
    return COUNTRY_RU.get(COUNTRY_ALIAS.get(name, name), name)


def rating_class(value):
    try:
        value = float(value)
    except (TypeError, ValueError):
        return "bad"
    return "good" if value >= 7.5 else ("mid" if value >= 6 else "bad")


def runtime_label(minutes):
    try:
        minutes = int(minutes)
    except (TypeError, ValueError):
        return ""
    if minutes <= 0:
        return ""
    hours, rest = divmod(minutes, 60)
    if hours and rest:
        return f"{hours} ч {rest} мин"
    return f"{hours} ч" if hours else f"{rest} мин"


def format_money(value, currency):
    try:
        number = float(value)
    except (TypeError, ValueError):
        return ""
    if number <= 0:
        return ""
    signs = {"USD": "$", "EUR": "€", "RUB": "₽", "GBP": "£", "UAH": "₴", "KZT": "₸"}
    code = str(currency or "").strip().upper()
    digits = f"{int(round(number)):,}".replace(",", " ")
    if code in signs:
        return f"{digits} {signs[code]}"
    return f"{digits} {text(code)}" if code else digits


def movie_info_modal_html(movie):
    """Мелкая кнопка и окно «О фильме»: бюджет, сборы, награды."""
    box = movie.get("box_office") or {}
    stats = []
    for label, key in (
        ("Бюджет", "budget"),
        ("Сборы в мире", "world"),
        ("Сборы в США", "usa"),
        ("Сборы в России", "russia"),
    ):
        amount = format_money(box.get(key), box.get(f"{key}_currency"))
        if amount:
            cls = "info-stat is-featured" if key == "world" else "info-stat"
            stats.append(f'<div class="{cls}"><span>{label}</span><b>{amount}</b></div>')
    awards = [a for a in (movie.get("awards") or []) if isinstance(a, dict) and a.get("name")]
    wins = sum(1 for a in awards if a.get("win"))
    nominations = len(awards) - wins
    awards_html = ""
    if awards:
        items = []
        for award in awards:
            cls = "is-win" if award.get("win") else ""
            mark = "★" if award.get("win") else "☆"
            nomination = (
                f'<span class="info-award-nom">{text(award["nomination"])}</span>'
                if award.get("nomination") else ""
            )
            year = (
                f'<span class="info-award-year">{text(str(award["year"]))}</span>'
                if award.get("year") else ""
            )
            items.append(
                f'<li class="{cls}"><span class="info-award-mark" aria-hidden="true">{mark}</span>'
                f'<div class="info-award-text"><b>{text(award["name"])}</b>{nomination}</div>'
                f'{year}</li>'
            )
        meta_parts = []
        if wins:
            meta_parts.append(f'<span class="is-win">★ Побед: {wins}</span>')
        if nominations:
            meta_parts.append(f'<span>☆ Номинаций: {nominations}</span>')
        awards_html = (
            '<section class="info-section">'
            '<div class="info-section-head"><h3>Награды и номинации</h3>'
            f'<div class="info-awards-meta">{"".join(meta_parts)}</div></div>'
            f'<ul class="info-awards">{"".join(items)}</ul></section>'
        )
    if not stats and not awards_html:
        return "", ""
    body = ""
    if stats:
        body += (
            '<section class="info-section"><h3>Бюджет и сборы</h3>'
            f'<div class="info-stats">{"".join(stats)}</div></section>'
        )
    body += awards_html
    has_stats = bool(stats)
    if has_stats and awards_html:
        title_attr = "Бюджет, сборы и награды"
    elif has_stats:
        title_attr = "Бюджет и сборы"
    else:
        title_attr = "Награды и номинации"
    button = (
        f'<button class="info-trigger" type="button" data-info-open="1" '
        f'title="{title_attr}" aria-label="{title_attr}">i</button>'
    )
    title = text((movie.get("title") or "").strip())
    year = movie.get("year") or ""
    year_html = f' <span>({text(str(year))})</span>' if year else ""
    modal = (
        '<div class="info-modal" id="movieInfoModal" hidden>'
        '<div class="info-dialog scroll-thin" role="dialog" aria-modal="true" aria-labelledby="movieInfoTitle">'
        '<button type="button" class="info-close" aria-label="Закрыть информацию" title="Закрыть">✕</button>'
        '<div class="info-sheet-handle" aria-hidden="true"></div>'
        '<div class="info-head">'
        '<div class="info-kicker">О фильме</div>'
        f'<h2 id="movieInfoTitle">{title}{year_html}</h2>'
        '</div>'
        f'<div class="info-body">{body}</div>'
        '</div></div>'
    )
    return button, modal


def render(movie, genre_names, movies_by_id, series_items, movie_collections=(), cast=(), assets=None):
    """Страница фильма в оформлении сайта: шапка, постер, метаданные, актёры.

    Всё содержимое — в HTML, JS нужен только для кнопки «Поделиться».
    """
    assets = assets or {}
    mid = movie["id"]
    title = (movie.get("title") or "Без названия").strip()
    year = movie.get("year") or ""
    original = movie.get("original_title") or ""
    description = movie.get("description") or movie.get("description_en") or ""
    url = f"{BASE}/film/{mid}/"
    image = poster_url(movie)
    poster_src = poster_rel(movie, "../../")

    genre_list = [genre_names.get(g, "") for g in movie.get("genres") or []]
    genre_list = [g for g in genre_list if g]
    director = movie.get("director") or ""

    meta_top = []
    if movie.get("rating"):
        meta_top.append(
            f'<span class="mi score {rating_class(movie["rating"])}">★ {float(movie["rating"]):.1f}</span>'
        )
    if movie.get("kp_rating"):
        meta_top.append(
            f'<span class="mi kp {rating_class(movie["kp_rating"])}">КП {float(movie["kp_rating"]):.1f}</span>'
        )
    if year:
        meta_top.append(f'<span class="mi">{text(year)}</span>')
    runtime = runtime_label(movie.get("runtime"))
    if runtime:
        meta_top.append(f'<span class="mi">{text(runtime)}</span>')

    countries = [country_label(c) for c in (movie.get("countries") or [])]
    countries = list(dict.fromkeys(countries))

    meta_rows = []
    if meta_top:
        meta_rows.append('<div class="mi-row">' + "".join(meta_top) + "</div>")
    if countries:
        country_spans = "".join(f'<span class="mi">{text(c)}</span>' for c in countries)
        meta_rows.append('<div class="mi-row">' + country_spans + "</div>")
    meta_strip = '<div class="movie-meta-strip">' + "".join(meta_rows) + "</div>" if meta_rows else ""

    chips = "".join(
        f'<a class="chip" href="../../genre/{GENRE_SLUGS[g]}/">{text(g)}</a>'
        if g in GENRE_SLUGS
        else f'<span class="chip">{text(g)}</span>'
        for g in genre_list
    )

    vk = (movie.get("trailer_vk") or "").strip()
    rutube = (movie.get("trailer_rutube") or "").strip()
    youtube = (movie.get("trailer") or "").strip()
    trailer_url = ""
    if vk:
        trailer_url = f"https://vk.com/video{vk}"
    elif rutube:
        trailer_url = f"https://rutube.ru/video/{rutube}/"
    elif youtube:
        trailer_url = f"https://www.youtube.com/watch?v={youtube}"
    trailer_html = (
        f'<a class="primary trailer-btn" href="{text(trailer_url)}" target="_blank" rel="noopener"'
        f' data-trailer="{text(youtube)}" data-trailer-rutube="{text(rutube)}" data-trailer-vk="{text(vk)}">'
        f"▶ Трейлер</a>"
        if trailer_url
        else ""
    )
    info_button_html, info_modal_html = movie_info_modal_html(movie)

    cast_cards = []
    for person in list(cast)[:12]:
        person_name = text(person.get("name") or "")
        photo = person.get("photo") or ""
        if photo:
            face = f'<img alt="{person_name}" loading="lazy" src="{text("https://wsrv.nl/?url=image.tmdb.org/t/p/w185" + photo)}">'
        else:
            initial = (person.get("name") or "?").strip()[:1].upper()
            face = f'<div class="cast-photo-empty">{text(initial)}</div>'
        role = f'<div class="cast-role">{text(person.get("character"))}</div>' if person.get("character") else ""
        actor_href = "/actor/?name=" + quote(person.get("name") or "", safe="")
        cast_cards.append(
            f'<a class="cast-card" href="{actor_href}" title="Фильмы актёра">'
            f"{face}<div class=\"cast-name\">{person_name}</div>{role}</a>"
        )
    cast_html = (
        '<div class="cast-section"><h3>Актёры</h3><div class="cast-row">'
        + "".join(cast_cards)
        + "</div></div>"
        if cast_cards
        else ""
    )

    facts = [fact for fact in (movie.get("facts") or []) if fact][:5]
    facts_html = ""
    if facts:
        items = "".join(f"<li>{text(fact)}</li>" for fact in facts)
        facts_html = f'<div class="facts-section"><h3>Интересные факты</h3><ul>{items}</ul></div>'

    similar_items = [movies_by_id[i] for i in (movie.get("similar") or []) if i in movies_by_id][:6]
    similar_html = ""
    if similar_items:
        cards = "".join(
            f'<a class="similar-card" href="../{m["id"]}/">'
            f'<img alt="{text(m.get("title") or "")}" loading="lazy" src="{text(relative_poster(m))}">'
            f'<span>{text(m.get("title") or "Фильм")}</span></a>'
            for m in similar_items
        )
        similar_html = f'<div class="similar-section"><h3>Похожее</h3><div class="similar-row">{cards}</div></div>'

    series_html = ""
    if len(series_items) > 1:
        series_name = (movie.get("series") or {}).get("name") or "Серия"
        parts = []
        for index, part in enumerate(series_items, 1):
            is_current = part["id"] == mid
            part_year = f'<span class="series-year">{text(part["year"])}</span>' if part.get("year") else ""
            here_html = '<span class="series-here">Вы здесь</span>' if is_current else ""
            parts.append(
                f'<a class="series-card{" current" if is_current else ""}" href="../{part["id"]}/"'
                f'{" aria-current=page" if is_current else ""}>'
                f'<span class="series-num">{index}</span>'
                f'<img alt="{text(part.get("title") or "")}" loading="lazy" src="{text(relative_poster(part))}">'
                f'<span class="series-title">{text(part.get("title") or "Фильм")}</span>{part_year}'
                f'{here_html}</a>'
            )
        series_html = (
            f'<div class="series-section"><h3>Серия «{text(series_name)}»</h3>'
            f'<div class="series-row">{"".join(parts)}</div></div>'
        )

    collections_html = ""
    if movie_collections:
        links = "".join(
            f'<a class="film-coll" href="../../collections/{text(cid)}/">'
            f'<img alt="" loading="lazy" src="../../posters/collections/{text(cid)}.webp">'
            f'<span>{text(ctitle)}</span></a>'
            for cid, ctitle in movie_collections
        )
        collections_html = f'<div class="film-collections"><h3>В подборках</h3><div class="coll-row">{links}</div></div>'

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
            {"@type": "Person", "name": name.strip()} for name in director.split(",") if name.strip()
        ]
    actors = []
    for person in list(cast)[:10]:
        person_name = (person.get("name") or "").strip()
        if person_name:
            actors.append({"@type": "Person", "name": person_name})
    if actors:
        schema["actor"] = actors
    try:
        runtime_minutes = int(movie.get("runtime") or 0)
    except (TypeError, ValueError):
        runtime_minutes = 0
    if runtime_minutes > 0:
        schema["duration"] = f"PT{runtime_minutes}M"
    try:
        rating_value = float(movie.get("rating") or 0)
        rating_count = int(movie.get("vote_count") or 0)
    except (TypeError, ValueError):
        rating_value = 0
        rating_count = 0
    if rating_value > 0 and rating_count > 0:
        schema["aggregateRating"] = {
            "@type": "AggregateRating",
            "ratingValue": round(rating_value, 1),
            "ratingCount": rating_count,
            "bestRating": 10,
            "worstRating": 1,
        }
    schema_json = json.dumps(schema, ensure_ascii=False).replace("</", "<\\/")

    share_url = f"{READABLE_BASE}/film/{mid}/"
    title_year = f"{title} ({year})" if year else title
    meta_description = short(description) or f"Описание фильма {title}."
    description_html = text(description) or "Описание отсутствует."
    director_html = f'<p class="movie-byline">Режиссёр: <b>{text(director)}</b></p>' if director else ""
    original_html = f'<p class="movie-sub">{text(original)}</p>' if original else ""
    style_v = assets.get("style", "")
    fonts_v = assets.get("fonts", "")
    effects_css_v = assets.get("effects_css", "")
    newyear_css_v = assets.get("newyear_css", "")
    effects_js_v = assets.get("effects_js", "")
    newyear_js_v = assets.get("newyear_js", "")
    navfx_js_v = assets.get("navfx_js", "")

    hero_chain = hero_sources(movie)
    hero_src = hero_chain[0] if hero_chain else ""
    hero_fallback = "|".join(hero_chain[1:])
    hero_html = ""
    if hero_src:
        fallback_attr = f' data-fallback="{text(hero_fallback)}"' if hero_fallback else ""
        hero_html = (
            f'<div class="movie-hero">'
            f'<img class="hero-art" alt="" src="{text(hero_src)}"{fallback_attr}>'
            f'<div class="hero-shade"></div></div>'
        )
    head_class = "movie-head" if hero_src else "movie-head no-hero"

    return f"""<!DOCTYPE html>
<html lang="ru">
<head>
  <meta charset="UTF-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src 'self' https: data:; style-src 'self' 'unsafe-inline'; script-src 'self' https://mc.yandex.ru; connect-src https://mc.yandex.ru https://yandex.ru; font-src 'self'; frame-src https://vk.com https://vkvideo.ru https://rutube.ru https://www.youtube.com https://mc.yandex.ru; base-uri 'self'">
  <meta name="referrer" content="strict-origin-when-cross-origin">
  <meta name="robots" content="max-image-preview:large">
  <title>{text(title_year)} — Что посмотреть?</title>
  <meta name="description" content="{text(meta_description)}">
  <link rel="canonical" href="{text(url)}">
  {FAVICON_LINKS}
  <link rel="stylesheet" href="/fonts/fonts.css?v={fonts_v}">
  <link rel="stylesheet" href="/style.css?v={style_v}">
  <link rel="stylesheet" href="/effects.css?v={effects_css_v}">
  <link rel="stylesheet" href="/newyear.css?v={newyear_css_v}">
  <meta property="og:type" content="video.movie">
  <meta property="og:title" content="{text(title_year)}">
  <meta property="og:description" content="{text(short(description))}">
  <meta property="og:image" content="{text(image)}">
  <meta property="og:url" content="{text(url)}">
  <meta name="twitter:card" content="summary_large_image">
  <script type="application/ld+json">{schema_json}</script>
</head>
<body class="static film-page">
  {site_header()}

  <main class="film-main">
    <a class="movie-back" href="/" title="На главную">← Назад</a>
    {hero_html}
    <div class="{head_class}">
      <img class="hero-thumb" src="{text(poster_src)}" alt="{text(title)}">
      <div class="hero-text">
        <h1>{text(title)}</h1>
        {director_html}
        {original_html}
        {meta_strip}
        <div class="movie-tags">
          <div class="chips">{chips}</div>
          {info_button_html}
        </div>
        <div class="movie-actions">
          <button class="fav-btn" data-fav="{mid}" type="button" title="В избранное" aria-label="В избранное" aria-pressed="false">{HEART_SVG}<span>В избранное</span></button>
          {trailer_html}
          <button class="movie-action" type="button" data-share-link="{text(share_url)}">Поделиться</button>
        </div>
      </div>
    </div>

    <div class="wrap movie-page-body">
      <div class="overview-block"><p class="overview">{description_html}</p></div>
      {collections_html}
      {cast_html}
      {facts_html}
      {series_html}
      {similar_html}
    </div>
  </main>

  <footer>
    <div class="wrap foot">
      <strong>ЧТО ПОСМОТРЕТЬ<span style="color:var(--blue)">?</span></strong>
      <span>Данные — <a href="https://www.themoviedb.org/" target="_blank" rel="noopener">TMDB</a> и <a href="https://kinopoisk.dev" target="_blank" rel="noopener">Кинопоиск API</a></span>
      <nav class="foot-docs">
        <a href="/download/">Приложение</a>
        <a href="/contacts.html">Контакты</a>
        <a href="/privacy.html">Политика конфиденциальности</a>
        <a href="/terms.html">Пользовательское соглашение</a>
      </nav>
    </div>
  </footer>

  {info_modal_html}

  <nav class="tabbar" aria-label="Навигация">
    <a href="/"><span>⌂</span>Главная</a>
    <a href="/catalog/"><span>▤</span>Каталог</a>
    <a href="/nowplaying/"><span>◉</span>Обзор</a>
    <a href="/collections/"><span>✦</span>Подборки</a>
    <a href="/saved/"><span>♡</span>Избранное</a>
  </nav>

  <script src="/effects.js?v={effects_js_v}" defer></script>
  <script src="/newyear.js?v={newyear_js_v}" defer></script>
  <script src="/film.js?v=8" defer></script>
  <script src="/navfx.js?v={navfx_js_v}" defer></script>
  <script src="../../analytics.js" defer></script>
</body>
</html>
"""

def human_number(value):
    """10510 -> «10 510»: читать легче."""
    try:
        return f"{int(value):,}".replace(",", " ")
    except (TypeError, ValueError):
        return str(value)


def human_size(size):
    """Размер файла в мегабайтах с запятой: 3425081 -> «3,3 МБ»."""
    try:
        megabytes = float(size) / (1024 * 1024)
    except (TypeError, ValueError):
        return ""
    return f"{megabytes:.1f}".replace(".", ",") + " МБ"


MONTHS_RU = (
    "января", "февраля", "марта", "апреля", "мая", "июня",
    "июля", "августа", "сентября", "октября", "ноября", "декабря",
)


def human_date(value):
    """2026-12-09T15:53:32Z -> «9 декабря 2026»."""
    import datetime

    try:
        moment = datetime.datetime.strptime(str(value)[:10], "%Y-%m-%d")
    except (TypeError, ValueError):
        return ""
    return f"{moment.day} {MONTHS_RU[moment.month - 1]} {moment.year}"


def render_download(assets, release, movies_count, collections_count):
    """Страница загрузки APK: /download/."""
    url = f"{BASE}/download/"
    page_title = "Скачать приложение — Что посмотреть?"
    version = release.get("versionName") or ""
    size = human_size(release.get("size"))
    published = human_date(release.get("publishedAt"))
    apk_url = release.get("apkUrl") or f"{BASE}/app/WhatToWatch.apk"
    notes = [note for note in (release.get("notes") or []) if note]
    description = (
        f"Android-приложение «Что посмотреть?»: {human_number(movies_count)} фильмов, "
        f"{collections_count} подборок, трейлеры и избранное с синхронизацией. "
        f"Скачать APK {version} ({size})."
    )

    mock_posters = ["508", "10195", "11324", "771", "1581", "299536"]
    posters = "".join(
        f'<img src="/posters/{mid}.webp" alt="" loading="lazy" width="120" height="180">'
        for mid in mock_posters
        if os.path.exists(os.path.join(ROOT, "posters", f"{mid}.webp"))
    )

    features = [
        (
            '<path d="M4 6h16M4 12h16M4 18h10"/>',
            "Каталог с фильтрами",
            f"{human_number(movies_count)} фильмов: жанры, годы, страны, рейтинги Кинопоиска и TMDB.",
        ),
        (
            '<path d="m12 3 2.6 5.6 6.1.8-4.5 4.2 1.2 6-5.4-3-5.4 3 1.2-6L3.3 9.4l6.1-.8L12 3z"/>',
            "Подборки на вечер",
            f"{collections_count} тематических подборок: новогодние, фантастика, триллеры с финалом-переворотом.",
        ),
        (
            '<path d="M12 21s-7-4.4-7-10a4 4 0 0 1 7-2.6A4 4 0 0 1 19 11c0 5.6-7 10-7 10z"/>',
            "Избранное и просмотрено",
            "Списки синхронизируются с сайтом по коду — телефон и компьютер видят одно и то же.",
        ),
        (
            '<path d="m9 8 7 4-7 4V8z"/><rect x="3" y="4" width="18" height="16" rx="3"/>',
            "Трейлеры и актёры",
            "Карточка фильма: описание, рейтинги, состав, серия и похожие картины.",
        ),
        (
            '<path d="M12 3v12m0 0 4-4m-4 4-4-4"/><path d="M4 17v2a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-2"/>',
            "Постеры уже внутри",
            "Картинки лежат в приложении — каталог открывается быстро и без чужих серверов.",
        ),
        (
            '<path d="M4 12a8 8 0 0 1 16 0"/><path d="M7.5 12a4.5 4.5 0 0 1 9 0"/><circle cx="12" cy="12" r="1.2"/>',
            "Обновления сами",
            f"Приложение проверяет новые версии и предлагает обновиться. Сейчас {version}.",
        ),
    ]
    features_html = "".join(
        f'<div class="dl-feature">'
        f'<span class="dl-feature-icon"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" '
        f'stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">{icon}</svg></span>'
        f"<h3>{text(title)}</h3><p>{text(desc)}</p></div>"
        for icon, title, desc in features
    )

    notes_html = "".join(f"<li>{text(note)}</li>" for note in notes)
    updates_html = (
        f'<div class="dl-updates-card"><p class="dl-updates-version">Версия {text(version)}'
        f'{" · " + text(published) if published else ""}</p>'
        f'<ul class="dl-notes">{notes_html}</ul></div>'
        if notes or version
        else ""
    )

    body = f"""<main>
    <section class="dl-hero">
      <div class="wrap dl-hero-inner">
        <div class="dl-copy">
          <span class="dl-eyebrow">ANDROID-ПРИЛОЖЕНИЕ</span>
          <h1>Весь каталог<br><em>в кармане</em></h1>
          <p class="dl-lead">{text(human_number(movies_count))} фильмов, {text(collections_count)} подборок, трейлеры и избранное, которое синхронизируется с сайтом.</p>
          <div class="dl-actions">
            <a class="dl-download" href="{text(apk_url)}" download>
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 3v12m0 0 4-4m-4 4-4-4"/><path d="M4 17v2a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-2"/></svg>
              <span class="dl-download-text">Скачать APK<span>{text(version)}{" · " + text(size) if size else ""}</span></span>
            </a>
            <a class="dl-quiet" href="#install">Как установить</a>
          </div>
          <p class="dl-note">Android 8.0 и новее{" · обновлено " + text(published) if published else ""}</p>
        </div>
        <div class="dl-visual" aria-hidden="true">
          <div class="dl-phone">
            <div class="dl-phone-screen">
              <div class="dl-phone-top"><span class="dl-phone-brand">ЧТО ПОСМОТРЕТЬ<span>?</span></span></div>
              <div class="dl-phone-grid">{posters}</div>
              <div class="dl-phone-nav"><span></span><span></span><span></span><span></span></div>
            </div>
          </div>
        </div>
      </div>
    </section>

    <section class="wrap dl-section" id="features">
      <h2 class="dl-h2">Что внутри</h2>
      <div class="dl-features">{features_html}</div>
    </section>

    <section class="wrap dl-section" id="install">
      <h2 class="dl-h2">Как установить</h2>
      <ol class="dl-steps">
        <li><b>Скачайте APK</b><span>Нажмите «Скачать APK» — файл {text(size) or "небольшой"} загрузится на телефон.</span></li>
        <li><b>Разрешите установку</b><span>Android спросит разрешение для браузера или проводника — включите «Разрешить из этого источника».</span></li>
        <li><b>Откройте файл</b><span>Нажмите «Установить» и дождитесь окончания. После установки APK можно удалить.</span></li>
      </ol>
    </section>

    <section class="wrap dl-section" id="updates">
      <h2 class="dl-h2">Обновления</h2>
      {updates_html}
    </section>

    <section class="wrap dl-section">
      <div class="dl-rustore">
        <div>
          <span class="dl-badge">Скоро</span>
          <h2 class="dl-h2">RuStore</h2>
          <p>Версия для RuStore проходит модерацию. Как только её одобрят, здесь появится кнопка установки из магазина.</p>
        </div>
        <span class="dl-rustore-soon">RuStore · на модерации</span>
      </div>
    </section>
  </main>"""

    schema = {
        "@context": "https://schema.org",
        "@type": "SoftwareApplication",
        "name": "Что посмотреть?",
        "applicationCategory": "EntertainmentApplication",
        "operatingSystem": "Android 8.0+",
        "url": url,
        "downloadUrl": apk_url,
        "softwareVersion": version,
        "inLanguage": "ru",
        "offers": {"@type": "Offer", "price": "0", "priceCurrency": "RUB"},
        "description": description,
    }
    schema_json = json.dumps(schema, ensure_ascii=False).replace("</", "<\\/")

    return page_shell(
        page_title=page_title,
        description=description,
        url=url,
        body=body,
        assets=assets,
        analytics_src="/analytics.js",
        schema=schema_json,
        image=f"{BASE}/icons/icon-512.png",
        og_type="website",
    )


def write_atomic(path, content):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8", newline="\n") as f:
        f.write(content)
    os.replace(tmp, path)


SHELL_ROUTES = ("catalog", "nowplaying", "saved", "trending", "soon", "actor")


def render_catalog_shell(source):
    """Отдельная страница каталога /catalog/: виден только каталог, без блоков главной."""
    page = source.replace("<body>", '<body data-view="catalog">', 1)
    page_title = "Каталог фильмов — Что посмотреть?"
    description = (
        "Каталог фильмов с поиском и фильтрами: жанр, страна, год, рейтинг и статус выхода. "
        "Отбирайте фильмы по вкусу и добавляйте лучшие в избранное."
    )
    page = re.sub(r"<title>.*?</title>", f"<title>{text(page_title)}</title>", page, count=1, flags=re.S)
    page = re.sub(
        r'<meta name="description" content="[^"]*">',
        f'<meta name="description" content="{text(description)}">',
        page,
        count=1,
    )
    page = re.sub(
        r'<link rel="canonical" href="[^"]*">',
        f'<link rel="canonical" href="{BASE}/catalog/">',
        page,
        count=1,
    )
    for prop, value in (
        ("og:title", page_title),
        ("og:description", description),
        ("og:url", f"{BASE}/catalog/"),
    ):
        page = re.sub(
            rf'(<meta property="{prop}" content=")[^"]*(">)',
            lambda match, v=value: f"{match.group(1)}{text(v)}{match.group(2)}",
            page,
            count=1,
        )
    return page


def write_shells():
    """Разделы живут по своим адресам: /catalog/, /nowplaying/, /saved/ и т.д.

    GitHub Pages не переписывает пути, поэтому в каждом каталоге лежит копия
    оболочки приложения. Адрес открывается с кодом 200, а нужный экран
    рисует роутер по пути. Каталог — самостоятельная страница; остальные
    разделы дублируют главную, поэтому закрыты noindex.
    """
    index_path = os.path.join(ROOT, "index.html")
    with open(index_path, "rb") as f:
        source = f.read().decode("utf-8")
    shell = source.replace(
        '<meta name="robots" content="max-image-preview:large">',
        '<meta name="robots" content="noindex, follow">',
    )
    for name in SHELL_ROUTES:
        content = render_catalog_shell(source) if name == "catalog" else shell
        write_atomic(os.path.join(ROOT, name, "index.html"), content)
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
    lists = {}
    lists_path = os.path.join(DATA, "lists.json")
    if os.path.exists(lists_path):
        with open(lists_path, encoding="utf-8") as f:
            lists = json.load(f)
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

    cast_by_movie = {}
    cast_path = os.path.join(DATA, "cast.json")
    if os.path.exists(cast_path):
        with open(cast_path, encoding="utf-8") as f:
            cast_by_movie = json.load(f)

    assets = {
        "style": asset_version(os.path.join(ROOT, "style.css")),
        "fonts": asset_version(os.path.join(ROOT, "fonts", "fonts.css")),
        "effects_css": asset_version(os.path.join(ROOT, "effects.css")),
        "effects_js": asset_version(os.path.join(ROOT, "effects.js")),
        "newyear_css": asset_version(os.path.join(ROOT, "newyear.css")),
        "newyear_js": asset_version(os.path.join(ROOT, "newyear.js")),
        "navfx_js": asset_version(os.path.join(ROOT, "navfx.js")),
    }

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
                cast_by_movie.get(str(mid), []),
                assets,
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
        # Оставляем только активные подборки — те, у которых есть фильмы в каталоге.
        if items:
            collection_pages.append((collection, items))

    os.makedirs(GENRE_DIR, exist_ok=True)
    genre_pages = []
    for genre in genres:
        if not isinstance(genre, dict):
            continue
        genre_id = genre.get("id")
        genre_name = genre.get("name") or ""
        genre_slug = GENRE_SLUGS.get(genre_name)
        if not genre_slug:
            continue
        items = [
            movie for movie in movies
            if genre_id in (movie.get("genres") or [])
        ]
        if len(items) < 20:
            continue
        page = render_genre(genre, items, genre_names, assets)
        if not page:
            continue
        write_atomic(os.path.join(GENRE_DIR, genre_slug, "index.html"), page)
        genre_pages.append((genre, items, genre_slug))

    removed_genres = 0
    genre_slugs = {slug for _genre, _items, slug in genre_pages}
    for name in os.listdir(GENRE_DIR):
        path = os.path.join(GENRE_DIR, name)
        if os.path.isdir(path) and name not in genre_slugs:
            shutil.rmtree(path)
            removed_genres += 1

    release = {}
    latest_path = os.path.join(ROOT, "app", "latest.json")
    if os.path.exists(latest_path):
        with open(latest_path, encoding="utf-8") as f:
            release = json.load(f)
    write_atomic(
        os.path.join(ROOT, "download", "index.html"),
        render_download(assets, release, len(movies), len(collection_pages)),
    )

    removed_collections = 0
    collection_ids = {collection["id"] for collection, _items in collection_pages}
    for name in os.listdir(COLLECTIONS_DIR):
        path = os.path.join(COLLECTIONS_DIR, name)
        if os.path.isdir(path) and name not in collection_ids:
            shutil.rmtree(path)
            removed_collections += 1

    urls = (
        [f"{BASE}/", f"{BASE}/catalog/", f"{BASE}/privacy.html", f"{BASE}/terms.html", f"{BASE}/contacts.html", f"{BASE}/download/", COLLECTIONS_URL]
        + [f"{BASE}/collections/{collection['id']}/" for collection, _items in collection_pages]
        + [f"{BASE}/genre/{slug}/" for _genre, _items, slug in genre_pages]
        + [f"{BASE}/film/{mid}/" for mid in sorted(ids)]
    )
    sitemap = (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n'
        + "".join(f"  <url><loc>{url}</loc></url>\n" for url in urls)
        + "</urlset>\n"
    )
    write_atomic(os.path.join(ROOT, "sitemap.xml"), sitemap)
    inject_home_static(movies, movies_by_id, genre_names, lists)

    # Активные подборки: оболочка SPA + видимый статический текст и карточки.
    with open(os.path.join(ROOT, "index.html"), encoding="utf-8") as f:
        template = f.read()
    intros = load_collection_intros()
    for collection, items in collection_pages:
        cid = collection["id"]
        write_atomic(
            os.path.join(COLLECTIONS_DIR, cid, "index.html"),
            render_collection_shell(
                collection, items, template, intro=intros.get(cid, ""), genre_names=genre_names
            ),
        )
    write_atomic(
        os.path.join(COLLECTIONS_DIR, "index.html"),
        render_collections_shell(collection_pages, template),
    )
    shells = write_shells()

    print(
        f"страниц: {len(ids)}, подборок: {len(collection_pages)}, жанров: {len(genre_pages)}, "
        f"разделов: {shells}, удалено устаревших: {removed + removed_collections + removed_genres}, "
        f"url в sitemap: {len(urls)}"
    )
    for cid, missing in skipped.items():
        print(f"подборка {cid}: пропущено id вне каталога: {', '.join(map(str, missing))}")


if __name__ == "__main__":
    main()
