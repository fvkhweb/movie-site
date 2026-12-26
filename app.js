/* «Что посмотреть?» v2 — каталог с фильтрами, актёрами и избранным.
   Все данные статичные, постеры локальные (работает без VPN). */

// На мобильных батч меньше: сотни постеров разом душат слабые сети.
// Пересчитывается при повороте/ресайзе — иначе после смены ориентации
// страница остаётся с чужим размером батча.
function pageSize() {
  return window.matchMedia("(max-width: 650px)").matches ? 30 : 60;
}
let PAGE_SIZE = pageSize();
const PROXY_IMG = "https://wsrv.nl/?url=";
const PROXY_IMG_2 = "https://images.weserv.nl/?url=";
const FILM_BASE = "https://найди-кино.рф";
const DATA_VERSION = "b3785e65"; // bump при изменении формата данных — сбрасывает кэш файлов data/*
const HOME_TITLE = "Что посмотреть? — ваш кинонавигатор по фильмам и подборкам";

/* Адреса экранов. Никаких «#»: у каждого экрана свой путь, как у обычного
   сайта. Страницы фильмов и подборок при этом есть и отдельными файлами —
   прямой заход отдаёт готовую страницу, а переход внутри приложения просто
   меняет адрес и рисует экран без перезагрузки. */
const PATHS = {
  home: "/",
  catalog: "/catalog/",
  nowPlaying: "/nowplaying/",
  collections: "/collections/",
  saved: "/saved/",
  trending: "/trending/",
  soon: "/soon/",
  actor: "/actor/",
};

function normPath(path) {
  let p = String(path || "/").split("?")[0].split("#")[0];
  if (p.endsWith("/index.html")) p = p.slice(0, -"index.html".length);
  if (!p.startsWith("/")) p = `/${p}`;
  if (!p.endsWith("/")) p = `${p}/`;
  return p;
}

function currentPath() {
  return normPath(location.pathname);
}

// Адрес меняем сами: pushState вместо location.hash, чтобы не было «#».
function goPath(path, { replace = false } = {}) {
  const url = new URL(path, location.origin);
  const target = url.pathname + url.search;
  if (target === location.pathname + location.search) return;
  if (replace) history.replaceState(history.state, "", target);
  else history.pushState(history.state, "", target);
  route();
}

// Битое или старое значение в localStorage не должно ронять весь сайт
function saveFavorites(ids) {
  try {
    localStorage.setItem("favorites", JSON.stringify(ids));
  } catch {}
}

function readFavorites() {
  try {
    const raw = localStorage.getItem("favorites");
    if (!raw) return [];
    const value = JSON.parse(raw);
    if (!Array.isArray(value)) return [];
    const ids = [];
    for (const item of value) {
      const rawId = item && typeof item === "object" ? item.id : item;
      const id = Number(rawId);
      if (rawId != null && rawId !== "" && Number.isFinite(id) && !ids.includes(id)) ids.push(id);
    }
    if (JSON.stringify(ids) !== raw) saveFavorites(ids);
    return ids;
  } catch {
    return [];
  }
}

/* Отметки «просмотрено» синхронизируются вместе с избранным.
   В общей карте они лежат под ключами "w:<id>": старые версии сайта и
   приложения такие ключи не понимают, но сохраняют и возвращают обратно. */
const SAVED_WATCHED_KEY = "favorites.watched";
const WATCHED_PREFIX = "w:";
const SAVED_SORT_KEY = "favorites.sort";

// Снятые сердечки на странице избранного применяются не сразу:
// фильм остаётся на месте (помеченным), пока человек не уйдёт со страницы.
// Переход в карточку фильма выходом не считается.
const pendingFavoriteRemovals = new Set();

function readWatched() {
  try {
    const raw = localStorage.getItem(SAVED_WATCHED_KEY);
    if (!raw) return new Set();
    const value = JSON.parse(raw);
    if (!Array.isArray(value)) return new Set();
    const ids = new Set();
    for (const item of value) {
      const id = Number(item);
      if (Number.isFinite(id)) ids.add(id);
    }
    return ids;
  } catch {
    return new Set();
  }
}

function saveWatched(ids) {
  try {
    localStorage.setItem(SAVED_WATCHED_KEY, JSON.stringify([...ids]));
  } catch {}
}

function watchedFromMap(map) {
  const ids = new Set();
  for (const [key, row] of Object.entries(map || {})) {
    if (!key.startsWith(WATCHED_PREFIX)) continue;
    if (!Array.isArray(row) || Number(row[1]) !== 1) continue;
    const id = Number(key.slice(WATCHED_PREFIX.length));
    if (Number.isFinite(id)) ids.add(id);
  }
  return ids;
}

function ensureWatchedTimestamps() {
  const map = favMap();
  // Старый локальный список переносим в карту. Если запись уже есть — она
  // главнее: там может стоять снятая на другом устройстве отметка.
  let changed = false;
  let index = 0;
  for (const id of state.watched) {
    const key = `${WATCHED_PREFIX}${id}`;
    const row = map[key];
    if (!Array.isArray(row)) {
      map[key] = [index + 1, 1];
      changed = true;
    } else if (Number(row[1]) === 1 && !Number(row[0])) {
      // Старым отметкам без времени даём синтетический порядок,
      // чтобы сортировка «Просмотрено» не сваливала их в кучу.
      row[0] = index + 1;
      changed = true;
    }
    index++;
  }
  if (changed) saveFavMap(map);
  state.watched = watchedFromMap(map);
  saveWatched(state.watched);
}

function readSavedPref(key, fallback, allowed) {
  try {
    const value = localStorage.getItem(key);
    if (value && allowed.includes(value)) return value;
  } catch {}
  return fallback;
}

function saveSavedPref(key, value) {
  try {
    localStorage.setItem(key, value);
  } catch {}
}

/* Избранное (хочу посмотреть) и просмотренное — разные категории.
   В общей карте id остаётся активным для обоих (так его понимают старые
   версии сайта и приложения), а отметка "w:<id>" переводит фильм
   из избранного в просмотренное. В интерфейсе они не пересекаются. */
function isFavorite(id) {
  return state.favorites.includes(id) && !state.watched.has(id);
}

function isFavoriteShown(id) {
  return isFavorite(id) && !pendingFavoriteRemovals.has(id);
}

function wantIds() {
  return state.favorites.filter((id) => !state.watched.has(id));
}

/* ── Синхронизация избранного между устройствами ──────
   Список хранится картой «id → [метка времени, 1/0]»: так телефон и ПК
   могут добавлять фильмы независимо, ничего не затирая. Слияние делает
   сервер (Supabase) по каждому фильму отдельно, побеждает свежая запись. */
const SYNC_URL = "https://gxrobwzdcgigvnchpzua.supabase.co/rest/v1/rpc/sync_favorites";
const SYNC_KEY = "sb_publishable_A-vN74EpVcnv89QUaZQ20Q_NnscwT1R";
const SYNC_MAP_KEY = "favorites.map";
const SYNC_CODE_KEY = "favorites.code";
// Без похожих символов: код вводят руками и диктуют голосом.
const SYNC_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

let syncCode = "";
try {
  const saved = (localStorage.getItem(SYNC_CODE_KEY) || "").replace(/[^A-Z0-9]/g, "");
  if (saved.length === 10) syncCode = saved;
} catch {}
let syncBusy = false;
let syncTimer = 0;
let syncState = syncCode ? "idle" : "off";

function favMap() {
  try {
    const parsed = JSON.parse(localStorage.getItem(SYNC_MAP_KEY) || "null");
    if (parsed && parsed.m && typeof parsed.m === "object") return parsed.m;
  } catch {}
  // Первый запуск после обновления: старый массив превращаем в карту.
  const map = {};
  for (const id of state.favorites) map[id] = [0, 1];
  for (const id of state.watched) {
    if (!Array.isArray(map[id])) map[id] = [0, 1];
    map[`${WATCHED_PREFIX}${id}`] = [0, 1];
  }
  return map;
}

function saveFavMap(map) {
  try {
    localStorage.setItem(SYNC_MAP_KEY, JSON.stringify({ v: 1, m: map }));
  } catch {}
}

function applyFavMap(map) {
  const ids = Object.keys(map)
    .filter((id) => Array.isArray(map[id]) && Number(map[id][1]) === 1)
    .sort((a, b) => Number(map[b][0]) - Number(map[a][0]))
    .map(Number)
    .filter((id) => Number.isFinite(id));
  state.favorites = ids;
  saveFavorites(ids);
  state.watched = watchedFromMap(map);
  saveWatched(state.watched);
  pruneWatched();
  for (const id of [...pendingFavoriteRemovals]) {
    if (!isFavorite(id)) pendingFavoriteRemovals.delete(id);
  }
  updateFavBadge();
  paintFavorites();
  if (state.movies.length) renderSaved();
}

function syncCodeText() {
  return syncCode ? `${syncCode.slice(0, 5)}-${syncCode.slice(5)}` : "";
}

function renderSyncPanel() {
  const text = el("syncText");
  if (!text) return;
  const labels = {
    off: "Синхронизация не подключена",
    idle: "Подключено",
    syncing: "Синхронизируем…",
    ok: `Синхронизировано · ${syncCodeText()}`,
    error: "Не удалось связаться — попробуем позже",
    offline: "Нет сети — синхронизируем позже",
  };
  text.textContent = labels[syncState] || labels.idle;
  const dot = el("syncDot");
  if (dot) dot.className = `sync-dot ${syncState}`;
  el("syncConnect").hidden = !!syncCode;
  el("syncDisconnect").hidden = !syncCode;
}

function setSyncState(next) {
  syncState = next;
  renderSyncPanel();
}

function normalizeSyncCode(raw) {
  return String(raw || "").toUpperCase().replace(/[^A-Z0-9]/g, "");
}

function newSyncCode() {
  const bytes = new Uint8Array(10);
  crypto.getRandomValues(bytes);
  let out = "";
  // 256 делится на 32 без остатка, поэтому смещения вероятностей нет.
  for (const b of bytes) out += SYNC_ALPHABET[b % SYNC_ALPHABET.length];
  return out;
}

async function syncNow() {
  if (!syncCode || syncBusy) return;
  if (navigator.onLine === false) {
    setSyncState("offline");
    return;
  }
  syncBusy = true;
  setSyncState("syncing");
  try {
    const res = await fetch(SYNC_URL, {
      method: "POST",
      headers: {
        apikey: SYNC_KEY,
        Authorization: `Bearer ${SYNC_KEY}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ p_code: syncCode, p_map: favMap() }),
    });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    const data = await res.json();
    const map = data && data.m;
    if (!map || typeof map !== "object") throw new Error("bad payload");
    saveFavMap(map);
    applyFavMap(map);
    setSyncState("ok");
  } catch {
    setSyncState("error");
  } finally {
    syncBusy = false;
  }
}

function scheduleSync() {
  if (!syncCode) return;
  clearTimeout(syncTimer);
  syncTimer = setTimeout(syncNow, 2500);
}

function connectSync(code) {
  syncCode = code;
  try {
    localStorage.setItem(SYNC_CODE_KEY, code);
  } catch {}
  setSyncState("idle");
  syncNow();
}

function disconnectSync() {
  syncCode = "";
  try {
    localStorage.removeItem(SYNC_CODE_KEY);
  } catch {}
  setSyncState("off");
}

function bindSync() {
  if (!el("syncPanel")) return;
  renderSyncPanel();
  el("syncConnect").onclick = () => {
    el("syncForm").hidden = false;
    el("syncCode").focus();
  };
  el("syncCancel").onclick = () => {
    el("syncForm").hidden = true;
    el("syncError").textContent = "";
  };
  el("syncCreate").onclick = () => {
    const code = newSyncCode();
    el("syncCode").value = `${code.slice(0, 5)}-${code.slice(5)}`;
    el("syncForm").hidden = true;
    connectSync(code);
  };
  el("syncForm").onsubmit = (event) => {
    event.preventDefault();
    const code = normalizeSyncCode(el("syncCode").value);
    if (code.length !== 10 || [...code].some((c) => !SYNC_ALPHABET.includes(c))) {
      el("syncError").textContent = "Код — 10 символов, например K7F2-9QLM";
      return;
    }
    el("syncError").textContent = "";
    el("syncForm").hidden = true;
    connectSync(code);
  };
  el("syncDisconnect").onclick = () => {
    if (confirm("Отключить синхронизацию? Список на этом устройстве останется.")) disconnectSync();
  };
  // Вернулись на вкладку или появилась сеть — подтягиваем изменения.
  document.addEventListener("visibilitychange", () => {
    if (document.visibilityState === "visible") syncNow();
  });
  window.addEventListener("online", syncNow);
}

const state = {
  movies: [],
  genres: [],
  lists: { popular: [], top_rated: [], now_playing: [], upcoming: [] },
  cast: null,   // { movieId: [{id, name, character, photo}] }
  people: null, // [{ id, name, photo, movies: [] }]
  collections: [], // пользовательские подборки (data/collections.json)
  collectionsLoaded: false,
  collId: null, // открытая подборка (#collections/<id>)
  trailerOpenId: null, // id фильма с открытым трейлером (переживает перерисовку)
  genre: "",    // активный жанр (чипсы)
  genreExclude: new Set(), // исключённые жанры (чипсы, второй клик)
  status: "",   // показ: все / вышедшие / премьеры
  countries: [], // страны из данных: [{ name, label, count }]
  countryInclude: new Set(), // показывать только эти страны
  countryExclude: new Set(), // исключить эти страны
  countryQuery: "", // поиск по списку стран
  favorites: readFavorites(),
  watched: readWatched(),
  savedTab: "want",
  savedSort: readSavedPref(SAVED_SORT_KEY, "added_desc", ["added_desc", "added_asc"]),
  limit: PAGE_SIZE,
  actor: "",    // фильтр «фильмы актёра»
  homeScroll: 0, // позиция прокрутки до перехода на страницу фильма
};

const el = (id) => document.getElementById(id);

const HEART_SVG =
  '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" aria-hidden="true"><path d="M20.8 4.6a5.5 5.5 0 0 0-7.8 0L12 5.6l-1-1a5.5 5.5 0 0 0-7.8 7.8l1 1L12 21l7.8-7.6 1-1a5.5 5.5 0 0 0 0-7.8z"/></svg>';

/* ── Даты релиза ───────────────────────────────────── */

// Фильм, до премьеры которого не больше недели, ещё показываем в каталоге
// с плашкой «Скоро в кино». Премьеры дальше недели живут только
// в блоке «Скоро в кино», чтобы не забивать «Новинки».
const SOON_DAYS = 7;
const DAY_MS = 86400000;

function todayISO() {
  const d = new Date();
  const pad = (n) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

// «YYYY-MM-DD» — это календарная дата, а не момент UTC: разбираем части
// вручную, иначе в западных часовых поясах показывается предыдущий день.
function parseISODate(iso) {
  const m = String(iso || "").match(/^(\d{4})-(\d{2})-(\d{2})/);
  if (!m) return null;
  const d = new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3]));
  return isNaN(d.getTime()) ? null : d;
}

// Сколько дней осталось до премьеры: >0 — ещё не вышел, null — даты нет
function daysUntilRelease(m) {
  const raw = (m && m.release_date) || "";
  const t = parseISODate(raw);
  if (!t) return null;
  const today = new Date();
  today.setHours(0, 0, 0, 0);
  return Math.round((t - today) / DAY_MS);
}

function isUnreleased(m) {
  const d = daysUntilRelease(m);
  return d !== null && d > 0;
}

function isFarUpcoming(m) {
  const d = daysUntilRelease(m);
  return d !== null && d > SOON_DAYS;
}

// Фильм ещё не вышел: дата премьеры в будущем или известен только будущий год.
function isUpcoming(m) {
  if (isUnreleased(m)) return true;
  const y = parseInt(m && m.year, 10);
  return !(m && m.release_date) && Number.isFinite(y) && y > new Date().getFullYear();
}

/* ── Утилиты ───────────────────────────────────────── */

function escapeHtml(v) {
  return String(v ?? "")
    .replaceAll("&", "&amp;").replaceAll("<", "&lt;").replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;").replaceAll("'", "&#39;");
}

function escapeAttr(v) {
  return escapeHtml(v);
}

function personPhotoSources(path, width) {
  // Цепочка прокси: wsrv → images.weserv.nl → imagetmdb → statically.io → прямой TMDB.
  // Все — бесплатных CDN-зеркал TMDB: если одно лежит, подхватывает следующее.
  if (!path) return null;
  const w = width || 185;
  const p = `image.tmdb.org/t/p/w${w}${path}`;
  return {
    src: `${PROXY_IMG}${p}`,
    fallback: `${PROXY_IMG_2}${p}|https://imagetmdb.com/t/p/w${w}${path}|https://cdn.statically.io/img/${p}|https://${p}`,
  };
}

function ratingClass(value) {
  if (value >= 7.5) return "good";
  if (value >= 6) return "mid";
  return "bad";
}

function movieDescription(m) {
  // Русский обзор — основной; если его нет (или он оказался чужим и был
  // выброшен ботом), показываем английский оригинал с TMDB
  return m.description || m.description_en || "";
}

function posterSources(movie) {
  // Локальный файл всегда первый, резерв — Кинопоиск (Яндекс.CDN) или wsrv-прокси
  if (!movie.poster && !movie.poster_fallback) {
    return { local: "icons/no-poster.svg", fallback: "" };
  }
  const local = movie.poster || `posters/${movie.id}.webp`;
  const fallback = movie.poster_fallback || "";
  return { local, fallback };
}

function kpFrameSources(url) {
  // Кадр Кинопоиска бывает в размере /orig (~4 МБ!) и /960x540 (~80 КБ).
  // Просим маленький, оригинал держим запасным.
  if (!url) return null;
  const small = url.replace(/\/orig$/, "/960x540");
  return { small, orig: url };
}

function runtimeLabel(min) {
  if (!min) return "";
  const h = Math.floor(min / 60);
  const m = min % 60;
  return h ? `${h} ч ${m ? m + " мин" : ""}`.trim() : `${m} мин`;
}

/* ── Появление карточек при прокрутке (аккуратные анимации) ── */

const revealIO = new IntersectionObserver((entries) => {
  entries.forEach((e) => {
    if (e.isIntersecting) {
      const node = e.target;
      node.classList.add("visible");
      revealIO.unobserve(node);
      // Задержка появления не должна тормозить hover-анимации после показа.
      const clearDelay = () => {
        node.style.transitionDelay = "";
      };
      node.addEventListener("transitionend", clearDelay, { once: true });
      setTimeout(clearDelay, 1500);
    }
  });
}, { rootMargin: "40px" });

function reveal(root) {
  (root || document).querySelectorAll(".anim:not(.visible)").forEach((n, i) => {
    n.style.transitionDelay = `${(i % 10) * 25}ms`;
    revealIO.observe(n);
  });
}

let moviesByIdCache = null;
let moviesByIdSource = null;

function movieById(id) {
  // Линейный find на каждый вызов — это O(n) в renderSaved/similar.
  // Держим Map и пересобираем только при смене массива фильмов.
  if (moviesByIdSource !== state.movies) {
    moviesByIdSource = state.movies;
    moviesByIdCache = new Map(state.movies.map((m) => [m.id, m]));
  }
  return moviesByIdCache.get(id);
}

/* Части серии (коллекция TMDB), которые есть в каталоге. Порядок — по дате
   выхода: так серия читается как навигационная карта, а не как залежи. */
function seriesParts(movie) {
  const seriesId = movie && movie.series && movie.series.id;
  if (!seriesId) return [];
  return state.movies
    .filter((m) => m.series && m.series.id === seriesId)
    .sort((a, b) => {
      const da = a.release_date || (a.year ? `${a.year}-01-01` : "9999-99-99");
      const db = b.release_date || (b.year ? `${b.year}-01-01` : "9999-99-99");
      return da.localeCompare(db) || a.id - b.id;
    });
}

function normalizeSearch(value) {
  return String(value ?? "").toLowerCase().replaceAll("ё", "е").trim();
}

/* ── Подсказки поиска ───────────────────────────────
   Ищем по названиям фильмов и именам актёров прямо во время ввода.
   «Ё/е» сравниваются как одна буква, опечатка в одну букву прощается. */
let searchIndex = null;
let searchSuggestActive = -1;

function buildSearchIndex() {
  const key = `${state.movies.length}:${state.people ? state.people.length : 0}`;
  if (searchIndex && searchIndex.key === key) return searchIndex;
  searchIndex = {
    key,
    films: state.movies.map((m, i) => ({
      id: m.id,
      title: m.title || "",
      year: m.year || "",
      norm: normalizeSearch(m.title || ""),
      rank: i,
    })),
    people: state.people || [],
  };
  return searchIndex;
}

function searchScore(norm, q) {
  const idx = norm.indexOf(q);
  if (idx < 0) return 0;
  if (idx === 0) return 3;
  return norm[idx - 1] === " " ? 2 : 1;
}

function oneEditAway(a, b) {
  if (a === b) return true;
  if (Math.abs(a.length - b.length) > 1) return false;
  let i = 0;
  let j = 0;
  let edits = 0;
  while (i < a.length && j < b.length) {
    if (a[i] === b[j]) {
      i++;
      j++;
      continue;
    }
    // Перестановка двух соседних букв — тоже одна опечатка.
    if (edits === 0 && a[i] === b[j + 1] && a[i + 1] === b[j]) {
      i += 2;
      j += 2;
      edits++;
      continue;
    }
    if (++edits > 1) return false;
    if (a.length > b.length) i++;
    else if (a.length < b.length) j++;
    else {
      i++;
      j++;
    }
  }
  return edits + (a.length - i) + (b.length - j) <= 1;
}

function searchFuzzyHit(norm, q) {
  if (q.length < 4) return false;
  for (const word of norm.split(/\s+/)) {
    if (word.length >= 3 && oneEditAway(q, word)) return true;
  }
  return false;
}

function closeSearchSuggest() {
  const box = el("searchSuggest");
  if (!box) return;
  box.hidden = true;
  box.innerHTML = "";
  searchSuggestActive = -1;
}

function renderSearchSuggest() {
  const box = el("searchSuggest");
  const input = el("search");
  if (!box || !input) return;
  const q = normalizeSearch(input.value);
  if (q.length < 2) {
    closeSearchSuggest();
    return;
  }
  if (!state.people) {
    ensurePeople().then(() => {
      if (input.value.trim().length >= 2) {
        renderSearchSuggest();
        render();
      }
    });
  }
  const idx = buildSearchIndex();
  let films = [];
  for (const f of idx.films) {
    const score = searchScore(f.norm, q);
    if (score) films.push({ ...f, score });
  }
  // Опечатки ищем, только если точных совпадений мало.
  if (films.length < 4 && q.length >= 4) {
    for (const f of idx.films) {
      if (films.some((x) => x.id === f.id)) continue;
      if (searchFuzzyHit(f.norm, q)) films.push({ ...f, score: 0.5 });
    }
  }
  films.sort((a, b) => b.score - a.score || a.rank - b.rank);
  films = films.slice(0, 6);

  let people = [];
  for (const p of idx.people) {
    const score = searchScore(normalizeSearch(p.name || ""), q);
    if (score) people.push({ name: p.name, count: (p.movies || []).length, score });
  }
  people.sort((a, b) => b.score - a.score || b.count - a.count);
  people = people.slice(0, 3);

  if (!films.length && !people.length) {
    closeSearchSuggest();
    return;
  }

  const highlight = (text) => {
    const pos = normalizeSearch(text).indexOf(q);
    if (pos < 0) return escapeHtml(text);
    return (
      escapeHtml(text.slice(0, pos)) +
      `<b>${escapeHtml(text.slice(pos, pos + q.length))}</b>` +
      escapeHtml(text.slice(pos + q.length))
    );
  };

  let html = "";
  if (films.length) {
    html += '<div class="search-suggest-head">Фильмы</div>';
    html += films
      .map(
        (f) =>
          `<button type="button" class="search-suggest-item" data-film="${f.id}">` +
          `<span>${highlight(f.title)}</span><span class="search-suggest-meta">${escapeHtml(String(f.year || ""))}</span></button>`
      )
      .join("");
  }
  if (people.length) {
    html += '<div class="search-suggest-head">Актёры</div>';
    html += people
      .map(
        (p) =>
          `<button type="button" class="search-suggest-item" data-actor="${escapeAttr(p.name)}">` +
          `<span>${highlight(p.name)}</span><span class="search-suggest-meta">${p.count} ${filmsWord(p.count).toLowerCase()}</span></button>`
      )
      .join("");
  }
  box.innerHTML = html;
  box.hidden = false;
  searchSuggestActive = -1;
}

function debounce(fn, ms) {
  let timer = 0;
  return (...args) => {
    clearTimeout(timer);
    timer = setTimeout(() => fn(...args), ms);
  };
}

/* ── Загрузка данных ───────────────────────────────── */

async function fetchJSON(url, attempts = 2, timeoutMs = 15000) {
  let lastError;
  for (let attempt = 0; attempt < attempts; attempt++) {
    const ctrl = new AbortController();
    const timer = setTimeout(() => ctrl.abort(), timeoutMs);
    try {
      const r = await fetch(url, { signal: ctrl.signal });
      if (!r.ok) throw new Error(`HTTP ${r.status}`);
      return await r.json();
    } catch (e) {
      lastError = e;
      if (attempt + 1 < attempts) {
        await new Promise((resolve) => setTimeout(resolve, 600 * (attempt + 1)));
      }
    } finally {
      clearTimeout(timer);
    }
  }
  throw lastError;
}

function showLoadError() {
  const feature = el("feature");
  if (feature) feature.hidden = true;
  el("grid").innerHTML =
    "<p style='color:#aaa; grid-column: 1/-1;'>Не удалось загрузить каталог. " +
    "Проверьте соединение и попробуйте ещё раз. " +
    "<button class='filtertoggle' id='retryLoad' style='margin-left:10px;'>Повторить</button></p>";
  el("retryLoad")?.addEventListener("click", () => {
    el("grid").innerHTML = Array.from({ length: 12 }, () => '<div class="skeleton"></div>').join("");
    loadData();
  });
}

let castPromise = null;
let peoplePromise = null;
let collectionsPromise = null;

function ensureCollections() {
  if (state.collectionsLoaded) return Promise.resolve(state.collections);
  if (!collectionsPromise) {
    collectionsPromise = fetch(`data/collections.json?v=${DATA_VERSION}`)
      .then((r) => (r.ok ? r.json() : null))
      .then((data) => {
        if (data && Array.isArray(data.collections)) state.collections = data.collections;
        state.collectionsLoaded = true;
        return state.collections;
      })
      .catch(() => {
        state.collectionsLoaded = true;
        return state.collections;
      });
  }
  return collectionsPromise;
}

// Тяжёлые справочники грузим только когда они реально нужны:
// cast — на странице фильма, people — при поиске актёра и на его странице.
function ensureCast() {
  if (state.cast) return Promise.resolve(state.cast);
  if (!castPromise) {
    castPromise = fetch(`data/cast.json?v=${DATA_VERSION}`)
      .then((r) => (r.ok ? r.json() : null))
      .then((data) => (state.cast = data || {}))
      .catch(() => (state.cast = {}));
  }
  return castPromise;
}

function ensurePeople() {
  if (state.people) return Promise.resolve(state.people);
  if (!peoplePromise) {
    peoplePromise = fetch(`data/people.json?v=${DATA_VERSION}`)
      .then((r) => (r.ok ? r.json() : null))
      .then((data) => (state.people = data || []))
      .catch(() => (state.people = []));
  }
  return peoplePromise;
}

async function loadData() {
  const v = `?v=${DATA_VERSION}`;
  const [moviesRes, genresRes, listsRes] = await Promise.allSettled([
    fetchJSON(`data/movies.json${v}`),
    fetchJSON(`data/genres.json${v}`, 1).catch(() => []),
    fetchJSON(`data/lists.json${v}`, 1).catch(() => null),
  ]);

  if (moviesRes.status !== "fulfilled" || !Array.isArray(moviesRes.value) || !moviesRes.value.length) {
    showLoadError();
    return;
  }

  state.movies = moviesRes.value;
  state.genres = Array.isArray(genresRes.value) ? genresRes.value : [];
  if (listsRes.value) state.lists = { ...state.lists, ...listsRes.value };

  fillControls();
  buildChips();
  render();
  renderFeature();
  renderRails();
  // Список с сервера подтягиваем после отрисовки, чтобы он сразу лёг в сетку
  if (syncCode) syncNow();
  // Прямая ссылка на фильм (в том числе /?film=…): рисуем после загрузки базы
  const directId = currentMovieId() ?? filmFromQuery();
  if (directId !== null) renderMoviePage(directId);
  if (document.body.dataset.view === "rails") renderRailsPage();
  // /nowplaying/: до отрисовки контента прокручивать было некуда,
  // поэтому доезжаем до секции уже с готовой сеткой.
  // /catalog/ — отдельная страница со своим экраном, прокрутка с начала.
  const sectionAnchor = currentPath() === PATHS.nowPlaying ? "nowPlaying" : "";
  if (sectionAnchor) {
    const node = document.getElementById(sectionAnchor);
    if (node) jumpTo(node);
  }

  // Подборки грузим отдельно; актёры и люди — по требованию.
  ensureCollections().then(() => {
    const view = document.body.dataset.view;
    if (view === "collections") renderCollectionsPage();
    else if (view === "collection") renderCollectionPage();
  });
  // Прямой заход на страницу актёра: people.json мог прийти раньше movies.json —
  // перерисовываем фильмографию, когда база фильмов уже загружена.
  if (document.body.dataset.view === "actor" && state.actorName) renderActorPage();
}

function fillControls() {
  const years = state.movies
    .map((m) => parseInt(m.year, 10))
    .filter((y) => y > 1900);
  const minYear = Math.min(...years);
  // Годы в фильтре — только по текущий: анонсы 2027+ не должны
  // предлагаться в выпадающих списках
  const maxYear = Math.min(Math.max(...years), new Date().getFullYear());

  for (const sel of [el("yearFrom"), el("yearTo")]) {
    for (let y = maxYear; y >= minYear; y--) {
      const opt = document.createElement("option");
      opt.value = y;
      opt.textContent = y;
      sel.appendChild(opt);
    }
  }
  syncYearPicks();

  buildCountryFilter();
}

/* ── Годы: свой список вместо системного select ─────── */
let yearPickerSelect = null;

function yearPickerButton(sel) {
  return el(sel.id === "yearFrom" ? "yearFromPick" : "yearToPick");
}

function syncYearPick(sel) {
  const btn = yearPickerButton(sel);
  if (!btn) return;
  const value = sel.value || "любой";
  const label = btn.querySelector(".year-pick-value");
  if (label) label.textContent = value;
  btn.setAttribute("aria-label", `${sel.title}: ${value}`);
}

function syncYearPicks() {
  for (const sel of [el("yearFrom"), el("yearTo")]) if (sel) syncYearPick(sel);
}

function closeYearPicker() {
  const pop = el("yearPopover");
  if (!pop || pop.hidden) return;
  pop.hidden = true;
  if (yearPickerSelect) {
    const btn = yearPickerButton(yearPickerSelect);
    if (btn) btn.setAttribute("aria-expanded", "false");
  }
  yearPickerSelect = null;
}

function renderYearOptions(sel) {
  const list = el("yearList");
  list.innerHTML = "";
  for (const opt of sel.options) {
    const item = document.createElement("button");
    item.type = "button";
    item.className = "year-option";
    item.setAttribute("role", "option");
    item.setAttribute("aria-selected", String(opt.value === sel.value));
    item.textContent = opt.textContent;
    item.addEventListener("click", () => {
      sel.value = opt.value;
      sel.dispatchEvent(new Event("change", { bubbles: true }));
      syncYearPick(sel);
      closeYearPicker();
    });
    list.appendChild(item);
  }
}

function openYearPicker(sel, btn) {
  const pop = el("yearPopover");
  if (!pop) return;
  if (yearPickerSelect === sel && !pop.hidden) {
    closeYearPicker();
    return;
  }
  closeYearPicker();
  yearPickerSelect = sel;
  renderYearOptions(sel);
  // Внутри панели с transform position:fixed считается от неё,
  // поэтому список годов живёт в body и позиционируется от окна.
  if (pop.parentElement !== document.body) document.body.appendChild(pop);
  pop.hidden = false;
  btn.setAttribute("aria-expanded", "true");

  const rect = btn.getBoundingClientRect();
  const width = Math.max(rect.width, 132);
  pop.style.width = `${width}px`;
  const popHeight = pop.offsetHeight;
  let left = rect.left;
  if (left + width > window.innerWidth - 8) left = window.innerWidth - width - 8;
  left = Math.max(8, left);
  let top = rect.bottom + 6;
  if (top + popHeight > window.innerHeight - 8) top = Math.max(8, rect.top - popHeight - 6);
  pop.style.left = `${left}px`;
  pop.style.top = `${top}px`;

  const list = el("yearList");
  list.onkeydown = (e) => {
    if (!["ArrowDown", "ArrowUp", "Home", "End"].includes(e.key)) return;
    const items = [...list.querySelectorAll(".year-option")];
    const index = items.indexOf(document.activeElement);
    if (index < 0) return;
    e.preventDefault();
    let next = index;
    if (e.key === "ArrowDown") next = Math.min(items.length - 1, index + 1);
    else if (e.key === "ArrowUp") next = Math.max(0, index - 1);
    else if (e.key === "Home") next = 0;
    else next = items.length - 1;
    items[next]?.focus();
  };
  const selected = list.querySelector('[aria-selected="true"]');
  if (selected) {
    list.scrollTop = Math.max(0, selected.offsetTop - list.clientHeight / 2 + selected.offsetHeight / 2);
    selected.focus({ preventScroll: true });
  } else {
    list.scrollTop = 0;
  }
}

/* ── Фильтр по жанрам: выпадающий список ───────────── */

function buildChips() {
  const chips = el("genreChips");
  if (!chips) return;
  renderGenreChips();
  chips.addEventListener("click", (e) => {
    const option = e.target.closest(".country-option");
    if (!option) return;
    toggleGenreChip(option.dataset.genre);
  });
}

function genreOptionTitle(include, exclude) {
  if (include) return "Включён — клик, чтобы исключить";
  if (exclude) return "Исключён — клик, чтобы снять";
  return "Клик — включить, ещё раз — исключить";
}

function renderGenreChips() {
  const wrap = el("genreChips");
  if (!wrap) return;
  const query = (el("genreSearch")?.value || "").trim().toLowerCase();
  const all = !state.genre && !state.genreExclude.size;
  const rows = [
    `<button type="button" class="country-option${all ? " include" : ""}" data-genre="" title="${genreOptionTitle(all, false)}"><span class="cname">Все фильмы</span><span class="mark" aria-hidden="true"></span></button>`,
    ...state.genres
      .filter((g) => !query || String(g.name).toLowerCase().includes(query))
      .map((g) => {
        const include = state.genre === String(g.id);
        const exclude = state.genreExclude.has(Number(g.id));
        const cls = include ? " include" : exclude ? " exclude" : "";
        const label = escapeHtml(g.name.charAt(0).toUpperCase() + g.name.slice(1));
        return `<button type="button" class="country-option${cls}" data-genre="${g.id}" title="${genreOptionTitle(include, exclude)}"><span class="cname">${label}</span><span class="mark" aria-hidden="true"></span></button>`;
      }),
  ];
  wrap.innerHTML = rows.join("");
  updateGenreBadge();
}

function updateGenreBadge() {
  const total = (state.genre ? 1 : 0) + state.genreExclude.size;
  const badge = el("genreBadge");
  if (badge) {
    badge.hidden = !total;
    badge.textContent = total;
  }
  const summary = el("genreSummary");
  if (summary) {
    const selected = state.genres.find((g) => String(g.id) === state.genre);
    const parts = [];
    if (selected) parts.push(`выбран: ${selected.name.charAt(0).toUpperCase() + selected.name.slice(1)}`);
    if (state.genreExclude.size) parts.push(`исключено: ${state.genreExclude.size}`);
    summary.textContent = parts.length ? parts.join(" · ") : "Жанры не выбраны";
  }
}

function paintGenreChips() {
  document.querySelectorAll("#genreChips .country-option").forEach((c) => {
    const raw = c.dataset.genre;
    const id = raw ? Number(raw) : 0;
    const include = raw ? raw === state.genre : !state.genre && !state.genreExclude.size;
    const exclude = Boolean(id) && state.genreExclude.has(id);
    c.classList.toggle("include", include);
    c.classList.toggle("exclude", exclude);
    c.title = genreOptionTitle(include, exclude);
  });
  updateGenreBadge();
}

function toggleGenreChip(rawId) {
  const id = rawId ? Number(rawId) : 0;
  if (!id) {
    state.genre = "";
    state.genreExclude.clear();
  } else if (state.genre === rawId) {
    state.genre = "";
    state.genreExclude.add(id);
  } else if (state.genreExclude.has(id)) {
    state.genreExclude.delete(id);
  } else {
    state.genre = rawId;
  }
  paintGenreChips();
  updateFilterHighlight();
  render();
}

function clearGenres() {
  state.genre = "";
  state.genreExclude.clear();
  const search = el("genreSearch");
  if (search) search.value = "";
  renderGenreChips();
  updateFilterHighlight();
  render();
}

function positionFilterPopover(pop, btn) {
  const headerH = document.querySelector("header")?.offsetHeight || 64;
  const r = btn.getBoundingClientRect();
  const margin = 12;
  const drawer = btn.closest(".filter-drawer");
  const d = drawer ? drawer.getBoundingClientRect() : null;
  const wide = window.matchMedia("(min-width: 1840px)").matches;
  let width;
  let left;
  if (d && d.width && !wide) {
    // Выдвижная панель: попап не шире её и не выходит за экран.
    width = Math.min(d.width - margin * 2, window.innerWidth - margin * 2);
    left = Math.min(Math.max(d.left + margin, margin), window.innerWidth - width - margin);
  } else if (wide && d) {
    // Широкая раскладка: фильтры — колонка слева, попап раскрывается рядом.
    width = Math.min(560, window.innerWidth - margin * 2);
    left = Math.min(Math.max(r.left, margin), window.innerWidth - width - margin);
  } else {
    width = Math.min(720, window.innerWidth - margin * 2);
    left = (window.innerWidth - width) / 2;
  }
  // Держим попап в окне и сверху, и снизу: под ним всегда остаётся запас.
  const top = Math.max(headerH + 8, Math.min(r.bottom + 8, window.innerHeight - 200));
  pop.style.width = `${Math.round(width)}px`;
  pop.style.left = `${Math.round(left)}px`;
  pop.style.transform = "none";
  pop.style.top = `${Math.round(top)}px`;
  pop.style.maxHeight = `${Math.max(160, Math.min(window.innerHeight * 0.72, window.innerHeight - top - 16, 560))}px`;
}

// Внутри панели у неё есть transform, и position:fixed считается от панели,
// а не от окна — попап уезжал за край экрана. Переносим его в body
// и дальше считаем координаты от окна.
function mountFilterPopover(pop, btn) {
  if (!btn.closest(".filter-drawer")) return;
  pop.classList.add("pop-drawer");
  if (pop.parentElement !== document.body) document.body.appendChild(pop);
}

function openGenrePopover() {
  closeCountryPopover();
  const pop = el("genrePopover");
  const btn = el("genreToggle");
  if (!pop || !btn) return;
  mountFilterPopover(pop, btn);
  positionFilterPopover(pop, btn);
  pop.hidden = false;
  btn.setAttribute("aria-expanded", "true");
  window.addEventListener("scroll", onGenreScroll, { passive: true });
  window.addEventListener("resize", closeGenrePopover, { passive: true });
  el("genreSearch").focus({ preventScroll: true });
}

function closeGenrePopover() {
  const pop = el("genrePopover");
  if (!pop || pop.hidden) return;
  pop.hidden = true;
  el("genreToggle").setAttribute("aria-expanded", "false");
  window.removeEventListener("scroll", onGenreScroll);
  window.removeEventListener("resize", closeGenrePopover);
}

function onGenreScroll() {
  const pop = el("genrePopover");
  const btn = el("genreToggle");
  if (!pop || !btn || pop.hidden) return;
  const r = btn.getBoundingClientRect();
  // Кнопка ушла за экран — закрываем, иначе просто держим попап у неё.
  if (r.bottom < 0 || r.top > window.innerHeight) {
    closeGenrePopover();
    return;
  }
  positionFilterPopover(pop, btn);
}

function setGenre(genreId) {
  state.genre = genreId;
  paintGenreChips();
  updateFilterHighlight();
  render();
}

/* ── Фильтр по странам: широкий выпадающий список ──── */

function buildCountryFilter() {
  const counts = new Map();
  state.movies.forEach((m) => {
    // Одна страна может быть записана двумя именами — считаем фильм один раз.
    new Set((m.countries || []).map(countryKey)).forEach((key) => {
      counts.set(key, (counts.get(key) || 0) + 1);
    });
  });
  state.countries = [...counts.entries()]
    .map(([name, count]) => ({ name, label: countryLabel(name), count }))
    .sort((a, b) => a.label.localeCompare(b.label, "ru"));
  renderCountryChips();
}

function renderCountryChips() {
  const box = el("countryChips");
  if (!box) return;
  const q = state.countryQuery.trim().toLowerCase();
  const list = state.countries.filter(
    (c) => !q || c.label.toLowerCase().includes(q) || c.name.toLowerCase().includes(q)
  );
  box.innerHTML = list.length
    ? list
        .map((c) => {
          const inc = state.countryInclude.has(c.name);
          const exc = state.countryExclude.has(c.name);
          const cls = inc ? " include" : exc ? " exclude" : "";
          const title = inc
            ? "Включена — клик, чтобы исключить"
            : exc
              ? "Исключена — клик, чтобы снять"
              : "Клик — включить, ещё раз — исключить";
          return `<button type="button" class="country-option${cls}" data-country="${escapeAttr(c.name)}" title="${title}"><span class="cname">${escapeHtml(c.label)}</span><span class="mark" aria-hidden="true"></span></button>`;
        })
        .join("")
    : `<div class="country-nothing">Ничего не найдено</div>`;
  updateCountryBadge();
}

function updateCountryBadge() {
  const total = state.countryInclude.size + state.countryExclude.size;
  const badge = el("countryBadge");
  if (badge) {
    badge.hidden = !total;
    badge.textContent = total;
  }
  const summary = el("countrySummary");
  if (summary) {
    const parts = [];
    if (state.countryInclude.size) parts.push(`показывать: ${state.countryInclude.size}`);
    if (state.countryExclude.size) parts.push(`исключить: ${state.countryExclude.size}`);
    summary.textContent = parts.length ? parts.join(" · ") : "Страны не выбраны";
  }
}

function countryOptionEl(name) {
  return [...document.querySelectorAll(".country-option")].find(
    (b) => b.dataset.country === name
  );
}

// Красим один пункт на месте, чтобы список не терял прокрутку при клике
function paintCountryOption(btn, name) {
  if (!btn) return;
  const inc = state.countryInclude.has(name);
  const exc = state.countryExclude.has(name);
  btn.classList.toggle("include", inc);
  btn.classList.toggle("exclude", exc);
  btn.title = inc
    ? "Включена — клик, чтобы исключить"
    : exc
      ? "Исключена — клик, чтобы снять"
      : "Клик — включить, ещё раз — исключить";
}

// Тройное состояние: выкл → включить → исключить → выкл
function cycleCountry(name) {
  if (state.countryInclude.has(name)) {
    state.countryInclude.delete(name);
    state.countryExclude.add(name);
  } else if (state.countryExclude.has(name)) {
    state.countryExclude.delete(name);
  } else {
    state.countryInclude.add(name);
  }
  paintCountryOption(countryOptionEl(name), name);
  updateCountryBadge();
  updateFilterHighlight();
  render();
}

function clearCountries() {
  state.countryInclude.clear();
  state.countryExclude.clear();
  state.countryQuery = "";
  el("countrySearch").value = "";
  renderCountryChips();
  updateFilterHighlight();
  render();
}

// Полный сброс фильтров — и из панели, и кнопкой в строке поиска.
function resetAllFilters() {
  el("search").value = "";
  el("clearSearch").hidden = true;
  state.genreExclude.clear();
  state.status = "";
  document.querySelectorAll("#statusChips .seg").forEach((b) => b.classList.toggle("is-active", !b.dataset.status));
  el("yearFrom").value = "";
  el("yearTo").value = "";
  syncYearPicks();
  closeYearPicker();
  el("ratingMin").value = "";
  document.querySelectorAll("#ratingChips .seg").forEach((b) => b.classList.toggle("is-active", !b.dataset.rating));
  el("sortSelect").value = "default";
  state.actor = "";
  clearCountries();
  setGenre("");
  startSearchHint();
  updateFilterHighlight();
  render();
}

function openCountryPopover() {
  closeGenrePopover();
  const pop = el("countryPopover");
  const btn = el("countryToggle");
  if (!pop || !btn) return;
  mountFilterPopover(pop, btn);
  positionFilterPopover(pop, btn);
  pop.hidden = false;
  btn.setAttribute("aria-expanded", "true");
  window.addEventListener("scroll", onCountryScroll, { passive: true });
  window.addEventListener("resize", closeCountryPopover, { passive: true });
  el("countrySearch").focus({ preventScroll: true });
}

function closeCountryPopover() {
  const pop = el("countryPopover");
  if (!pop || pop.hidden) return;
  pop.hidden = true;
  el("countryToggle").setAttribute("aria-expanded", "false");
  window.removeEventListener("scroll", onCountryScroll);
  window.removeEventListener("resize", closeCountryPopover);
}

function onCountryScroll() {
  const pop = el("countryPopover");
  const btn = el("countryToggle");
  if (!pop || !btn || pop.hidden) return;
  const r = btn.getBoundingClientRect();
  if (r.bottom < 0 || r.top > window.innerHeight) {
    closeCountryPopover();
    return;
  }
  positionFilterPopover(pop, btn);
}

function updateFilterHighlight() {
  const active =
    (state.genre ? 1 : 0) +
    state.genreExclude.size +
    (state.status ? 1 : 0) +
    (el("ratingMin").value ? 1 : 0) +
    (el("yearFrom").value ? 1 : 0) +
    (el("yearTo").value ? 1 : 0) +
    state.countryInclude.size +
    state.countryExclude.size;
  const badge = el("filterBadge");
  if (badge) {
    badge.hidden = active === 0;
    badge.textContent = active;
  }
  el("filterToggle").classList.toggle("has-filters", active > 0);
  const toolbarReset = el("toolbarReset");
  if (toolbarReset) toolbarReset.hidden = active === 0 && !state.actor;
  el("countryToggle").classList.toggle(
    "has-country",
    state.countryInclude.size > 0 || state.countryExclude.size > 0
  );
}

/* ── Фильтрация ────────────────────────────────────── */

function currentList() {
  return state.movies;
}

function actorMatches(query) {
  if (!state.people) return null;
  const q = normalizeSearch(query);
  const set = new Set();
  state.people.forEach((p) => {
    if (p.name && normalizeSearch(p.name).includes(q)) {
      p.movies.forEach((id) => set.add(id));
    }
  });
  return set;
}

// «Показать ещё» и случайный фильм пересчитывают тот же список заново.
// Кэшируем результат, пока не изменились данные или фильтры.
let filterCache = null;

function filterSignature() {
  return [
    state.genre,
    state.actor,
    state.status,
    [...state.countryInclude].sort().join(","),
    [...state.countryExclude].sort().join(","),
    el("search").value,
    [...state.genreExclude].sort((a, b) => a - b).join(","),
    el("yearFrom").value,
    el("yearTo").value,
    el("ratingMin").value,
    el("sortSelect").value,
  ].join("\u0001");
}

// Байесовская оценка для сортировки: 9,5 с 20 голосами не должна обгонять
// 8,7 с 30 000 голосов. 1000 «виртуальных» голосов с оценкой 7,0 гасят шум.
const RATING_SORT_MIN_VOTES = 1000;
const RATING_SORT_PRIOR = 7;

function weightedRating(value, votes) {
  const rating = Number(value) || 0;
  if (!rating) return 0;
  const count = Math.max(0, Number(votes) || 0);
  return (count * rating + RATING_SORT_MIN_VOTES * RATING_SORT_PRIOR) / (count + RATING_SORT_MIN_VOTES);
}

function filteredList() {
  const signature = filterSignature();
  if (
    filterCache &&
    filterCache.movies === state.movies &&
    filterCache.people === state.people &&
    filterCache.signature === signature
  ) {
    return filterCache.list;
  }

  let list = currentList();

  const q = normalizeSearch(el("search").value);
  const genre = state.genre;
  const yFrom = el("yearFrom").value;
  const yTo = el("yearTo").value;
  const ratingMin = el("ratingMin").value;
  const sortType = el("sortSelect").value;

  let actorIds = null;
  if (state.actor) {
    const actorKey = normalizeSearch(state.actor);
    actorIds = new Set(
      (state.people || []).find((p) => normalizeSearch(p.name) === actorKey)?.movies || []
    );
    list = list.filter((m) => actorIds.has(m.id));
  } else if (q && state.people) {
    actorIds = actorMatches(q);
  }

  list = list.filter((m) => {
    // Дальние премьеры не мешают каталогу: они живут в блоке «Скоро в кино».
    // Исключение — явный поиск по названию: человек ищет конкретный фильм.
    if (!q && state.status !== "soon" && isFarUpcoming(m)) return false;
    if (state.status === "released" && isUpcoming(m)) return false;
    if (state.status === "soon" && !isUpcoming(m)) return false;
    const countries = (m.countries || []).map(countryKey);
    if (state.countryExclude.size && countries.some((c) => state.countryExclude.has(c))) return false;
    if (state.countryInclude.size && !countries.some((c) => state.countryInclude.has(c))) return false;
    // state.actor уже отфильтровал list выше; здесь применяем остальные фильтры.
    if (state.genreExclude.size && (m.genres || []).some((g) => state.genreExclude.has(g))) return false;
    if (genre && !(m.genres || []).includes(Number(genre))) return false;
    if (yFrom && parseInt(m.year, 10) < Number(yFrom)) return false;
    if (yTo && parseInt(m.year, 10) > Number(yTo)) return false;
    if (ratingMin && (m.rating || 0) < Number(ratingMin)) return false;
    if (q) {
      const inTitle =
        normalizeSearch(m.title).includes(q) ||
        normalizeSearch(m.original_title).includes(q);
      const inActor = actorIds ? actorIds.has(m.id) : false;
      if (!inTitle && !inActor) return false;
    }
    return true;
  });

  const byId = (a, b, dir) => dir * String(a ?? "").localeCompare(String(b ?? ""), "ru");
  const num = (v) => Number(v) || 0;
  // Сортировка по новизне учитывает не только год, но и месяц и день выхода
  // (release_date вида "2026-03-14"). Если точной даты нет, берём год как "1 января".
  const releaseTS = (m) => {
    const d = parseISODate(m.release_date || (m.year ? `${m.year}-01-01` : ""));
    return d ? d.getTime() : 0;
  };
  const ratingSort = (key) => (a, b) =>
    weightedRating(b[key], b.vote_count) - weightedRating(a[key], a.vote_count) ||
    num(b.vote_count) - num(a.vote_count);
  if (sortType === "rating_desc") list.sort(ratingSort("rating"));
  else if (sortType === "kp_rating_desc") list.sort(ratingSort("kp_rating"));
  else if (sortType === "year_desc") list.sort((a, b) => releaseTS(b) - releaseTS(a) || num(b.year) - num(a.year));
  else if (sortType === "year_asc") list.sort((a, b) => releaseTS(a) - releaseTS(b) || num(a.year) - num(b.year));
  else if (sortType === "title_asc") list.sort((a, b) => byId(a.title, b.title, 1));
  else if (sortType === "runtime_desc") list.sort((a, b) => num(b.runtime) - num(a.runtime));
  else list.sort((a, b) => num(b.popularity) - num(a.popularity));

  filterCache = { movies: state.movies, people: state.people, signature, list };
  return list;
}

/* ── Отрисовка ─────────────────────────────────────── */

// Русские названия стран TMDB (в данных они на английском).
// Незнакомые страны показываем как есть — база обновляется автоматически.
const COUNTRY_RU = {
  "United States of America": "США",
  "United Kingdom": "Великобритания",
  "France": "Франция",
  "Japan": "Япония",
  "Germany": "Германия",
  "Canada": "Канада",
  "Italy": "Италия",
  "Spain": "Испания",
  "India": "Индия",
  "China": "Китай",
  "South Korea": "Южная Корея",
  "Mexico": "Мексика",
  "Australia": "Австралия",
  "Hong Kong": "Гонконг",
  "Belgium": "Бельгия",
  "Ireland": "Ирландия",
  "Brazil": "Бразилия",
  "Sweden": "Швеция",
  "Switzerland": "Швейцария",
  "Denmark": "Дания",
  "New Zealand": "Новая Зеландия",
  "Finland": "Финляндия",
  "Poland": "Польша",
  "Netherlands": "Нидерланды",
  "Thailand": "Таиланд",
  "Norway": "Норвегия",
  "Romania": "Румыния",
  "Indonesia": "Индонезия",
  "Czech Republic": "Чехия",
  "United Arab Emirates": "ОАЭ",
  "Austria": "Австрия",
  "Luxembourg": "Люксембург",
  "Taiwan": "Тайвань",
  "Philippines": "Филиппины",
  "South Africa": "ЮАР",
  "Turkey": "Турция",
  "Russia": "Россия",
  "Cyprus": "Кипр",
  "Greece": "Греция",
  "Morocco": "Марокко",
  "Ukraine": "Украина",
  "Saudi Arabia": "Саудовская Аравия",
  "Hungary": "Венгрия",
  "Soviet Union": "СССР",
  "Colombia": "Колумбия",
  "Israel": "Израиль",
  "Singapore": "Сингапур",
  "Yugoslavia": "Югославия",
  "Croatia": "Хорватия",
  "Serbia": "Сербия",
  "Bulgaria": "Болгария",
  "Egypt": "Египет",
  "Portugal": "Португалия",
  "Iceland": "Исландия",
  "Netherlands Antilles": "Антильские острова",
  "Latvia": "Латвия",
  "Palestinian Territory": "Палестина",
  "Argentina": "Аргентина",
  "Chile": "Чили",
  "Qatar": "Катар",
  "Vietnam": "Вьетнам",
  "Lebanon": "Ливан",
  "Tunisia": "Тунис",
  "Malawi": "Малави",
  "Bahamas": "Багамы",
  "Belarus": "Беларусь",
  "Ecuador": "Эквадор",
  "Iran": "Иран",
  "Macedonia": "Македония",
  "Ethiopia": "Эфиопия",
  "Ghana": "Гана",
  "Jordan": "Иордания",
  "Namibia": "Намибия",
  "Puerto Rico": "Пуэрто-Рико",
  "Nigeria": "Нигерия",
  "Cuba": "Куба",
  "Congo": "Конго",
  "Syrian Arab Republic": "Сирия",
  "Gabon": "Габон",
  "Rwanda": "Руанда",
  "Chad": "Чад",
  "Cote D'Ivoire": "Кот-д’Ивуар",
  "Estonia": "Эстония",
  "Montenegro": "Черногория",
  "Slovenia": "Словения",
  "Czechoslovakia": "Чехословакия",
  "West Germany": "ФРГ",
  "East Germany": "ГДР",
  "Georgia": "Грузия",
  "Armenia": "Армения",
  "Kazakhstan": "Казахстан",
  "Uzbekistan": "Узбекистан",
  "Moldova": "Молдова",
  "Lithuania": "Литва",
  "Azerbaijan": "Азербайджан",
};

// Одна страна в данных TMDB встречается под разными именами. Сводим их
// к одному ключу, иначе в фильтре появляются две записи США.
const COUNTRY_ALIAS = {
  "United States": "United States of America",
  USA: "United States of America",
};

function countryKey(name) {
  return COUNTRY_ALIAS[name] || name;
}

function countryLabel(name) {
  return COUNTRY_RU[countryKey(name)] || name;
}

function filmsWord(n) {
  const d = n % 10, h = n % 100;
  if (d === 1 && h !== 11) return "ФИЛЬМ";
  if (d >= 2 && d <= 4 && (h < 12 || h > 14)) return "ФИЛЬМА";
  return "ФИЛЬМОВ";
}

function cardHtml(m, opts = {}) {
  const { local, fallback } = posterSources(m);
  const pending = !!opts.pending;
  const isFav = isFavoriteShown(m.id) && !pending;
  const rating = m.rating ? Number(m.rating).toFixed(1) : "";
  const genreName = (state.genres.find((g) => g.id === (m.genres || [])[0]) || {}).name || "";
  const upcoming = isUpcoming(m);
  const savedTitle = escapeAttr(m.title || "Без названия");
  const savedAction = pending && opts.saved === "want"
    ? `<span class="saved-mark saved-mark-pending">Уберём при выходе</span>`
    : opts.saved === "watched"
      ? `<button class="saved-mark" type="button" data-watch="${m.id}" data-watched="1" aria-label="Вернуть «${savedTitle}» в список к просмотру"><span aria-hidden="true">↩</span>Вернуть</button>`
      : opts.saved === "want"
        ? `<button class="saved-mark" type="button" data-watch="${m.id}" data-watched="0" aria-label="Отметить «${savedTitle}» просмотренным"><span aria-hidden="true">✓</span>Просмотрено</button>`
        : "";
  const sub = (opts.date || upcoming) && m.release_date
    ? `В КИНО ${fmtDateRu(m.release_date).toUpperCase()}`
    : [m.year || "", genreName ? genreName.toUpperCase() : ""].filter(Boolean).map(escapeHtml).join(" &nbsp;·&nbsp; ");

  return `
  <article class="movie anim${pending ? " is-pending-removal" : ""}" data-id="${m.id}">
    <a class="movie-link" href="${filmHref(m.id)}" data-film-link="${m.id}" aria-label="Открыть «${savedTitle}»">
      <div class="poster">
        <img alt="${escapeAttr(m.title || "")}" loading="lazy" decoding="async"
             src="${escapeAttr(local)}" ${fallback ? `data-fallback="${escapeAttr(fallback)}"` : ""}>
        ${rating ? `<span class="poster-rating"><span class="rating-star" aria-hidden="true">★</span><span>${rating}</span></span>` : ""}
        ${opts.rank ? `<span class="poster-rank">${String(opts.rank).padStart(3, "0")}</span>` : ""}
        ${upcoming && !opts.date ? `<span class="poster-soon">СКОРО В КИНО</span>` : ""}
      </div>
      <div class="movie-title">${escapeHtml(m.title || "Без названия")}</div>
      <div class="movie-sub">${sub}</div>
    </a>
        <button class="heart ${isFav ? "saved" : ""}${pending ? " pending-removal" : ""}" data-id="${m.id}" aria-label="${pending ? "Вернуть в избранное" : isFav ? "Убрать из избранного" : "В избранное"}" aria-pressed="${isFav}">${HEART_SVG}</button>
        ${savedAction}
  </article>`;
}

function render() {
  const grid = el("grid");
  if (!grid) return;

  // Возврат из фильма не должен сбрасывать догруженную ленту:
  // если фильтры и данные те же, оставляем прежний лимит.
  const signature = filterSignature();
  const sameView = render.lastSignature === signature && render.lastMovies === state.movies;
  state.limit = sameView ? Math.max(PAGE_SIZE, state.limit) : PAGE_SIZE;
  render.lastSignature = signature;
  render.lastMovies = state.movies;

  const list = filteredList();

  el("emptyState").hidden = list.length > 0;
  updateResultsCount(list.length);
  updateCatalogTitle();
  grid.innerHTML = list.slice(0, state.limit).map(cardHtml).join("");
  el("sentinel").hidden = list.length <= state.limit;
  reveal(grid);

  renderSaved();
  renderFeature();
  updateFavBadge();
  updateFilterHighlight();
  updateNavFromScroll();
}

/* ── Прыжок к секции ─────────────────────────────────
   Для меню — плавная анимация; для роутера и восстановления
   позиции — мгновенный прыжок с коррекцией по кадрам: длинная
   страница, лента догружает карточки, высота блоков меняется. */
let scrollToken = 0;

function prefersReducedMotion() {
  return window.matchMedia("(prefers-reduced-motion: reduce)").matches;
}

// Секциям у низа страницы не хватает «страницы под ними», чтобы встать
// к шапке — временно наращиваем высоту, пока пользователь не уйдёт выше.
function ensureScrollRoom(target, headerH) {
  const want = target.getBoundingClientRect().top + window.scrollY - headerH - 8;
  const max = document.documentElement.scrollHeight - window.innerHeight;
  if (want <= max) return null;
  const spacer = document.createElement("div");
  spacer.style.height = `${want - max}px`;
  document.body.appendChild(spacer);
  return { spacer, want };
}

// Отпускаем добавленную высоту только когда пользователь ушёл выше секции:
// во время плавного скролла вниз scrollY ещё меньше want, и удалять рано.
function releaseScrollRoom(room) {
  if (!room) return;
  const { spacer, want } = room;
  const release = () => {
    if (window.scrollY < want - 200) {
      spacer.remove();
      window.removeEventListener("scroll", release);
    }
  };
  window.addEventListener("scroll", release, { passive: true });
}

function settleAt(target, headerH, token = scrollToken) {
  const align = () => {
    const y = target.getBoundingClientRect().top + window.scrollY - headerH - 8;
    window.scrollTo({ top: Math.max(0, y), behavior: "instant" });
  };
  align();
  // Картинки и лента меняют высоту страницы ещё секунду-другую после
  // прыжка — корректируем позицию, пока она не стабилизируется.
  let stable = 0;
  let frames = 0;
  const tick = () => {
    if (token !== scrollToken) return;
    const delta = target.getBoundingClientRect().top - headerH - 8;
    if (Math.abs(delta) <= 2) {
      stable++;
    } else {
      stable = 0;
      align();
    }
    if (stable < 10 && frames++ < 180) requestAnimationFrame(tick);
  };
  requestAnimationFrame(tick);
}

function animateTo(target, headerH = document.querySelector("header")?.offsetHeight || 64) {
  if (!target) return;
  const room = ensureScrollRoom(target, headerH);
  const token = ++scrollToken;
  const startY = window.scrollY;
  const startTime = performance.now();
  const firstGoal = Math.max(0, target.getBoundingClientRect().top + window.scrollY - headerH - 8);
  const duration = Math.min(900, Math.max(420, Math.abs(firstGoal - startY) * 0.28));
  let released = false;
  const release = () => {
    if (released) return;
    released = true;
    releaseScrollRoom(room);
  };
  const cancel = () => {
    if (token === scrollToken) scrollToken++;
  };
  const cleanup = () => {
    window.removeEventListener("wheel", cancel);
    window.removeEventListener("touchstart", cancel);
    release();
  };
  window.addEventListener("wheel", cancel, { passive: true });
  window.addEventListener("touchstart", cancel, { passive: true });

  const frame = (now) => {
    if (token !== scrollToken) {
      cleanup();
      return;
    }
    const progress = Math.min(1, (now - startTime) / duration);
    const eased = progress < 0.5
      ? 4 * progress * progress * progress
      : 1 - Math.pow(-2 * progress + 2, 3) / 2;
    const goal = Math.max(0, target.getBoundingClientRect().top + window.scrollY - headerH - 8);
    window.scrollTo({ top: startY + (goal - startY) * eased, behavior: "instant" });
    if (progress < 1) {
      requestAnimationFrame(frame);
    } else {
      cleanup();
      settleAt(target, headerH, token);
    }
  };
  requestAnimationFrame(frame);
}

function animateScrollTo(goal) {
  const token = ++scrollToken;
  const startY = window.scrollY;
  const startTime = performance.now();
  const distance = Math.abs(goal - startY);
  if (distance < 2) {
    window.scrollTo({ top: goal, behavior: "instant" });
    return;
  }
  const duration = Math.min(700, Math.max(320, distance * 0.22));
  const cancel = () => {
    if (token === scrollToken) scrollToken++;
  };
  const cleanup = () => {
    window.removeEventListener("wheel", cancel);
    window.removeEventListener("touchstart", cancel);
  };
  window.addEventListener("wheel", cancel, { passive: true });
  window.addEventListener("touchstart", cancel, { passive: true });

  const frame = (now) => {
    if (token !== scrollToken) {
      cleanup();
      return;
    }
    const progress = Math.min(1, (now - startTime) / duration);
    const eased = progress < 0.5
      ? 4 * progress * progress * progress
      : 1 - Math.pow(-2 * progress + 2, 3) / 2;
    window.scrollTo({ top: startY + (goal - startY) * eased, behavior: "instant" });
    if (progress < 1) {
      requestAnimationFrame(frame);
    } else {
      cleanup();
      window.scrollTo({ top: goal, behavior: "instant" });
    }
  };
  requestAnimationFrame(frame);
}

function scrollTop(smooth = true) {
  if (!smooth || prefersReducedMotion()) {
    scrollToken++;
    window.scrollTo({ top: 0, behavior: "instant" });
    return;
  }
  animateScrollTo(0);
}

function jumpTo(target, smooth = false) {
  if (!target) return;
  const headerH = document.querySelector("header")?.offsetHeight || 64;
  if (smooth && !prefersReducedMotion()) {
    animateTo(target, headerH);
    return;
  }
  const room = ensureScrollRoom(target, headerH);
  const token = ++scrollToken;
  settleAt(target, headerH, token);
  releaseScrollRoom(room);
}

/* ── Фич-блок «Выбор редакции» ─────────────────────── */

function renderFeature() {
  const feature = el("feature");
  if (!feature || !state.movies.length) return;
  // Кинопоиск добавляем только в каталог: главная — по рейтингам TMDB.
  const films = state.movies.filter((m) => m.source !== "kp");
  // Если у популярных фильмов есть кадры с Кинопоиска (Яндекс.CDN) —
  // показываем фильм с кадром: он ландшафтный и красиво заполняет блок
  const withFrame = films.filter((m) => m.frame && movieDescription(m) && m.rating);
  const pool = withFrame.length
    ? withFrame
    : films.filter((m) => movieDescription(m) && m.rating);
  if (!pool.length) {
    feature.hidden = true;
    return;
  }
  const m = pool.sort((a, b) => (b.popularity || 0) - (a.popularity || 0))[0];

  const { local, fallback } = posterSources(m);
  const kp = kpFrameSources(m.frame);
  const artSrc = (kp && kp.small) || local;
  const artFallback = kp ? [kp.orig, local].filter(Boolean).join("|") : fallback;
  const isFav = isFavoriteShown(m.id);
  const genreName = (state.genres.find((g) => g.id === (m.genres || [])[0]) || {}).name || "";
  const tag = [genreName.toUpperCase(), countryLabel((m.countries || [])[0] || "").toUpperCase()].filter(Boolean).join(" · ");

  feature.innerHTML = `
    <div class="feature-art">
      <img alt="${escapeAttr(m.title || "")}" src="${escapeAttr(artSrc)}" ${artFallback ? `data-fallback="${escapeAttr(artFallback)}"` : ""}>
    </div>
    <div class="feature-copy">
      <div class="tag">${escapeHtml(tag || "ВЫБОР РЕДАКЦИИ")}</div>
      <h2>${escapeHtml(m.title || "")}</h2>
      <div class="meta">
        ${m.year ? `<span>${escapeHtml(m.year)}</span>` : ""}
        ${m.runtime ? `<span>${runtimeLabel(m.runtime).toUpperCase()}</span>` : ""}
        <span class="rating">★ ${Number(m.rating).toFixed(1)}</span>
      </div>
      <p>${escapeHtml(movieDescription(m))}</p>
      <div class="feature-actions">
        <button class="primary" data-open="${m.id}">О фильме <span>↗</span></button>
        <button class="secondary" data-heart="${m.id}">${isFav ? "♥ В избранном" : "♡ В избранное"}</button>
      </div>
    </div>`;
  feature.hidden = false;
  feature.removeAttribute("aria-busy");
}

/* ── Подборки (#collections — список, #collections/<id> — одна подборка) ── */

function renderCollectionsPage() {
  const wrap = el("collectionsList");
  if (!wrap) return;
  if (!state.collectionsLoaded) {
    const skel =
      '<div class="coll-tile" aria-hidden="true">' +
      '<div class="skeleton" style="aspect-ratio:16/9;width:100%;border-radius:0"></div>' +
      '<div class="coll-tile-body">' +
      '<div class="skeleton" style="aspect-ratio:auto;height:16px;width:80%;border-radius:4px"></div>' +
      '<div class="skeleton" style="aspect-ratio:auto;height:11px;width:45%;border-radius:4px"></div>' +
      '<div class="skeleton" style="aspect-ratio:auto;height:11px;width:95%;border-radius:4px"></div>' +
      "</div></div>";
    wrap.innerHTML = Array.from({ length: 6 }, () => skel).join("");
    return;
  }
  if (!state.collections.length) {
    wrap.innerHTML = '<div class="empty">Подборки появятся после следующего обновления базы.</div>';
    return;
  }
  wrap.innerHTML = state.collections
    .map((c) => {
      const list = c.items.map(movieById).filter(Boolean);
      if (!list.length) return "";
      // Обложка подборки — та же картинка, что на её странице и в og:image.
      const cover = collectionCover(c);
      const total = c.total && c.total > list.length ? ` из ${c.total}` : "";
      const source = c.source === "letterboxd" ? " · LETTERBOXD" : "";
      return `
    <a class="coll-tile anim" href="/collections/${encodeURIComponent(c.id)}/" data-coll-link="${escapeAttr(c.id)}" title="${escapeAttr(c.title || "")}">
      <div class="coll-cover">
        <img alt="" loading="lazy" decoding="async" src="${escapeAttr(cover.src)}" data-fallback="${escapeAttr(cover.fallback)}">
        <span class="coll-cover-count">${list.length}</span>
      </div>
      <div class="coll-tile-body">
        <div class="coll-tile-title">${escapeHtml(c.title || "Подборка")}</div>
        <div class="coll-tile-meta">${escapeHtml(`${list.length} ${filmsWord(list.length)}${total}${source}`)}</div>
        ${c.description ? `<p class="coll-tile-desc">${escapeHtml(c.description)}</p>` : ""}
      </div>
    </a>`;
    })
    .join("");
  reveal(wrap);
}

function renderCollectionPage() {
  const grid = el("collGrid");
  if (!grid) return;
  if (!state.collectionsLoaded) {
    const skel =
      '<article class="movie" aria-hidden="true">' +
      '<div class="skeleton"></div>' +
      '<div class="skeleton" style="aspect-ratio:auto;height:12px;width:85%;margin-top:8px;border-radius:4px"></div>' +
      '<div class="skeleton" style="aspect-ratio:auto;height:10px;width:55%;margin-top:6px;border-radius:4px"></div>' +
      "</article>";
    grid.innerHTML = Array.from({ length: 12 }, () => skel).join("");
    return;
  }
  const c = state.collections.find((x) => x.id === state.collId);
  if (!c) {
    grid.innerHTML = '<div class="empty">Подборка не найдена.</div>';
    return;
  }
  const heading = el("collTitle");
  if (heading) heading.textContent = (c.title || "Подборка").toUpperCase();
  document.title = `${c.title || "Подборка"} — Что посмотреть?`;
  const list = c.items.map(movieById).filter(Boolean);
  const meta = el("collMeta");
  if (meta) {
    const total = c.total && c.total > list.length ? ` из ${c.total}` : "";
    const source = c.source === "letterboxd" ? " · LETTERBOXD" : "";
    meta.textContent = `${list.length} ${filmsWord(list.length)}${total}${source}`;
  }
  const desc = el("collDesc");
  if (desc) desc.textContent = c.description || "";
  if (!list.length) {
    grid.innerHTML = '<div class="empty">Подборка появится после следующего обновления базы.</div>';
    return;
  }
  grid.innerHTML = list.map((m, i) => cardHtml(m, { rank: i + 1 })).join("");
  reveal(grid);
}

function showCollectionsPage() {
  state.collId = null;
  document.body.dataset.view = "collections";
  const page = el("collectionsPage");
  page.innerHTML =
    `<div class="wrap coll-page-head">
      <button class="movie-back" id="collBack" title="Назад">← Назад</button>
      <div class="section-head"><h1 class="section-title">Подборки фильмов</h1></div>
      <p class="coll-desc">Тематические подборки фильмов: новогодние и рождественские истории, фэнтези, триллеры с неожиданным финалом, боевики, фантастика и многое другое. Выбирайте подборку и смотрите фильмы в каталоге.</p>
    </div>
    <div class="wrap"><div class="coll-tiles" id="collectionsList"></div></div>`;
  page.hidden = false;
  document.title = "Подборки фильмов — Что посмотреть?";
  renderCollectionsPage();
  updateNavActive();
  window.scrollTo({ top: 0, behavior: "instant" });
}

function showCollectionPage(id) {
  state.collId = id;
  document.body.dataset.view = "collection";
  const page = el("collectionsPage");
  const c = state.collections.find((x) => x.id === id);
  const title = (c && c.title ? c.title : "Подборка").toUpperCase();
  page.innerHTML = `
    <div class="wrap coll-page-head">
      <a class="movie-back" id="collBackToList" href="/collections/" data-nav title="Все подборки">← Все подборки</a>
      <div class="section-head"><h1 class="section-title" id="collTitle">${escapeHtml(title)}</h1><div class="section-meta" id="collMeta"></div></div>
      <div class="coll-desc" id="collDesc"></div>
      <div class="movie-actions">
        <button class="movie-action" data-share-coll="${escapeAttr(id)}" title="Скопировать ссылку на подборку">Поделиться</button>
      </div>
    </div>
    <div class="wrap"><div class="grid" id="collGrid"></div></div>`;
  page.hidden = false;
  document.title = `${c && c.title ? c.title : "Подборка"} — Что посмотреть?`;
  renderCollectionPage();
  updateNavActive();
  window.scrollTo({ top: 0, behavior: "instant" });
}

function hideCollectionsPage() {
  state.collId = null;
  document.body.dataset.view = "";
  const page = el("collectionsPage");
  page.hidden = true;
  page.innerHTML = "";
  document.title = HOME_TITLE;
}

/* ── Страница «Избранное» (#saved) ─────────────────── */

function showSavedPage() {
  // На страницу избранного всегда заходим на вкладке «Хочу посмотреть».
  state.savedTab = "want";
  document.body.dataset.view = "saved";
  el("savedPage").hidden = false;
  const sort = el("savedSort");
  if (sort) sort.value = state.savedSort;
  renderSaved();
  updateFavBadge();
  document.title = "Избранное — Что посмотреть?";
  updateNavActive();
  window.scrollTo({ top: 0, behavior: "instant" });
}

function hideSavedPage() {
  // Отложенные удаления применяет роутер: при переходе в фильм они ждут возврата.
  el("savedPage").hidden = true;
  document.body.dataset.view = "";
  document.title = HOME_TITLE;
}

/* ── Страница актёра (#actor/{имя}) ────────────────── */

function actorMovies(name) {
  const key = normalizeSearch(name);
  const person = (state.people || []).find((p) => normalizeSearch(p.name) === key);
  if (person && Array.isArray(person.movies)) {
    return person.movies.map(movieById).filter(Boolean);
  }
  return state.movies.filter((m) => {
    const cast = (state.cast && state.cast[String(m.id)]) || m.cast || [];
    return cast.some((c) => normalizeSearch(c.name) === key);
  });
}

// Порядок как в каталоге «Сначала популярные» — по позиции в movies.json.
function popularityRank() {
  if (!state.popRank || state.popRank.size !== state.movies.length) {
    state.popRank = new Map(state.movies.map((m, i) => [m.id, i]));
  }
  return state.popRank;
}

function renderActorPage() {
  if (document.body.dataset.view !== "actor") return;
  const page = el("actorPage");
  const name = state.actorName || "";
  if (!state.people) {
    const skel =
      '<article class="movie" aria-hidden="true">' +
      '<div class="skeleton"></div>' +
      '<div class="skeleton" style="aspect-ratio:auto;height:12px;width:85%;margin-top:8px;border-radius:4px"></div>' +
      '<div class="skeleton" style="aspect-ratio:auto;height:10px;width:55%;margin-top:6px;border-radius:4px"></div>' +
      "</article>";
    page.innerHTML = `
    <div class="wrap coll-page-head">
      <button class="movie-back" id="actorBack" title="Назад">← Назад</button>
      <div class="section-head">
        <div class="section-title">${escapeHtml(name)}</div>
        <div class="section-meta">АКТЁР</div>
      </div>
    </div>
    <div class="wrap"><div class="grid">${Array.from({ length: 12 }, () => skel).join("")}</div></div>`;
    ensurePeople().then(() => {
      if (document.body.dataset.view === "actor" && state.actorName === name) {
        renderActorPage();
      }
    });
    return;
  }
  const rank = popularityRank();
  const list = actorMovies(name).sort(
    (a, b) => (rank.get(a.id) ?? 1e9) - (rank.get(b.id) ?? 1e9)
  );
  page.innerHTML = `
    <div class="wrap coll-page-head">
      <button class="movie-back" id="actorBack" title="Назад">← Назад</button>
      <div class="section-head">
        <div class="section-title">${escapeHtml(name)}</div>
        <div class="section-meta">АКТЁР · ${list.length} ${filmsWord(list.length)}</div>
      </div>
    </div>
    <div class="wrap">
      ${
        list.length
          ? `<div class="grid" id="actorGrid">${list.map((m) => cardHtml(m)).join("")}</div>`
          : '<div class="empty">Фильмов этого актёра пока нет в базе.</div>'
      }
    </div>`;
  const grid = el("actorGrid");
  if (grid) reveal(grid);
  // people.json мог догрузиться уже после возврата из фильма: пока списка
  // не было, страница была короткой и прокрутку некуда было поставить.
  if (pendingActorScroll != null && document.body.dataset.view === "actor") {
    const y = pendingActorScroll;
    pendingActorScroll = null;
    scrollToken++;
    window.scrollTo({ top: y, behavior: "instant" });
  }
}

function showActorPage(name) {
  state.actorName = name;
  document.body.dataset.view = "actor";
  el("actorPage").hidden = false;
  renderActorPage();
  document.title = `${name} — Что посмотреть?`;
  updateNavActive();
  window.scrollTo({ top: 0, behavior: "instant" });
}

function hideActorPage() {
  state.actorName = "";
  pendingActorScroll = null;
  document.body.dataset.view = "";
  const page = el("actorPage");
  page.hidden = true;
  page.innerHTML = "";
  document.title = HOME_TITLE;
}

/* ── Страницы «На слуху сейчас» (#trending) и «Скоро в кино» (#soon) ── */

const RAIL_TITLES = {
  trending: { title: "НА СЛУХУ СЕЙЧАС", meta: "", page: "На слуху сейчас" },
  soon: { title: "СКОРО В КИНО", meta: "", page: "Скоро в кино" },
};

function renderRailsPage() {
  if (document.body.dataset.view !== "rails") return;
  const grid = el("railsGrid");
  if (!grid) return;
  const mode = state.railsMode;
  const info = RAIL_TITLES[mode];
  const today = todayISO();
  let list;
  if (mode === "soon") {
    const raw = (state.lists.upcoming || []).map(movieById).filter(Boolean);
    list = [
      ...raw
        .filter((m) => m.release_date && m.release_date.slice(0, 10) >= today)
        .sort((a, b) => a.release_date.localeCompare(b.release_date)),
      ...raw.filter((m) => !m.release_date),
    ];
  } else {
    list = (state.lists.now_playing || []).map(movieById).filter(Boolean);
  }
  const meta = el("railsMeta");
  if (meta) meta.textContent = `${list.length} ${filmsWord(list.length)}`;
  if (!list.length) {
    grid.innerHTML = '<div class="empty">Список подтянется при следующем обновлении базы.</div>';
    return;
  }
  grid.innerHTML = list.map((m) => cardHtml(m, { date: mode === "soon" })).join("");
  bindImageFallbacks(grid);
  reveal(grid);
}

function showRailsPage(mode) {
  state.railsMode = mode;
  document.body.dataset.view = "rails";
  const info = RAIL_TITLES[mode];
  const page = el("railsPage");
  page.innerHTML = `<div class="wrap coll-page-head">
      <button class="movie-back" id="railsBack" title="Назад">← Назад</button>
      <div class="section-head"><div class="section-title">${info.title}</div><div class="section-meta" id="railsMeta"></div></div>
    </div>
    <div class="wrap"><div class="grid" id="railsGrid"></div></div>`;
  page.hidden = false;
  document.title = `${info.page} — Что посмотреть?`;
  bindImageFallbacks(el("railsGrid")); // свежий контейнер — свежий обработчик
  renderRailsPage();
  updateNavActive();
  window.scrollTo({ top: 0, behavior: "instant" });
}

function hideRailsPage() {
  state.railsMode = null;
  document.body.dataset.view = "";
  const page = el("railsPage");
  page.hidden = true;
  page.innerHTML = "";
  document.title = HOME_TITLE;
}

/* ── Ленты «На слуху сейчас» и «Скоро в кино» ──────── */

function fmtDateRu(iso) {
  const d = parseISODate(iso);
  if (!d) return "";
  return d.toLocaleDateString("ru-RU", { day: "numeric", month: "long" });
}

function railCardHtml(m, opts = {}) {
  const sub = opts.date && m.release_date
    ? `В КИНО ${fmtDateRu(m.release_date).toUpperCase()}`
    : m.rating
      ? `★ ${Number(m.rating).toFixed(1)}`
      : escapeHtml(m.year || "");
  return `
  <a class="rail-card anim" href="${filmHref(m.id)}" data-film-link="${m.id}" data-id="${m.id}" title="${escapeAttr(m.title || "")}">
    <div class="poster">
      <img alt="${escapeAttr(m.title || "")}" loading="lazy" decoding="async"
           src="${escapeAttr(m.poster || `posters/${m.id}.webp`)}" ${m.poster_fallback ? `data-fallback="${escapeAttr(m.poster_fallback)}"` : ""}>
    </div>
    <div class="movie-title">${escapeHtml(m.title || "Без названия")}</div>
    <div class="movie-sub">${sub}</div>
  </a>`;
}

function renderRails() {
  const today = todayISO();
  const now = (state.lists.now_playing || []).map(movieById).filter(Boolean);
  // «Скоро в кино» — только невышедшие, ближайшие первыми;
  // страховка от залежавшихся дат в данных. Анонсы без точной даты
  // (например, просто «2027») — в конце списка.
  const upRaw = (state.lists.upcoming || []).map(movieById).filter(Boolean);
  const up = [
    ...upRaw
      .filter((m) => m.release_date && m.release_date.slice(0, 10) >= today)
      .sort((a, b) => a.release_date.localeCompare(b.release_date)),
    ...upRaw.filter((m) => !m.release_date),
  ];

  const nowRow = el("nowRow");
  if (nowRow) {
    nowRow.innerHTML = now.map((m) => railCardHtml(m)).join("");
    el("nowPlaying").hidden = !now.length;
    el("nowEmpty").hidden = !!now.length;
    reveal(nowRow);
  }
  const upRow = el("upRow");
  if (upRow) {
    upRow.innerHTML = up.map((m) => railCardHtml(m, { date: true })).join("");
    el("upcoming").hidden = !up.length;
    el("upEmpty").hidden = !!up.length;
    reveal(upRow);
  }
}

/* ── «Твой список» ─────────────────────────────────── */

// Старым избранным без отметки времени даём синтетический порядок:
// так сортировка по дате добавления не сваливает их в случайную кучу.
function ensureFavoriteTimestamps() {
  const map = favMap();
  let changed = false;
  state.favorites.forEach((id, index) => {
    const row = map[id];
    if (!Array.isArray(row)) {
      map[id] = [index + 1, 1];
      changed = true;
    } else if (!Number(row[0])) {
      row[0] = index + 1;
      changed = true;
    }
  });
  if (changed) saveFavMap(map);
}

function pruneWatched() {
  let changed = false;
  const map = favMap();
  for (const id of state.watched) {
    if (!state.favorites.includes(id)) {
      state.watched.delete(id);
      // Снимаем отметку и в общей карте, иначе она вернётся с другого устройства.
      map[`${WATCHED_PREFIX}${id}`] = [Date.now(), 0];
      changed = true;
    }
  }
  if (changed) {
    saveFavMap(map);
    saveWatched(state.watched);
  }
}

function favoriteAddedAt(map, id) {
  const row = map[id];
  return Array.isArray(row) ? Number(row[0]) || 0 : 0;
}

function watchedAddedAt(map, id) {
  const row = map[`${WATCHED_PREFIX}${id}`];
  return Array.isArray(row) ? Number(row[0]) || 0 : 0;
}

function sortSavedList(list, map, isWatchedTab) {
  const dir = state.savedSort === "added_asc" ? 1 : -1;
  return list.slice().sort((a, b) => {
    const ta = isWatchedTab ? watchedAddedAt(map, a.id) : favoriteAddedAt(map, a.id);
    const tb = isWatchedTab ? watchedAddedAt(map, b.id) : favoriteAddedAt(map, b.id);
    // Array.prototype.sort стабилен: при равных датах сохраняется порядок списка.
    return ta === tb ? 0 : (ta - tb) * dir;
  });
}

function renderSaved() {
  const grid = el("savedGrid");
  if (!grid) return;
  const all = state.favorites.map(movieById).filter(Boolean);
  const watched = all.filter((m) => state.watched.has(m.id));
  const want = all.filter((m) => !state.watched.has(m.id));
  const isWatchedTab = state.savedTab === "watched";
  const map = favMap();
  const list = sortSavedList(isWatchedTab ? watched : want, map, isWatchedTab);

  grid.innerHTML = list.map((m) => cardHtml(m, {
    saved: isWatchedTab ? "watched" : "want",
    pending: !isWatchedTab && pendingFavoriteRemovals.has(m.id),
  })).join("");
  reveal(grid);

  const wantCount = el("savedWantCount");
  if (wantCount) wantCount.textContent = want.length;
  const watchedCount = el("savedWatchedCount");
  if (watchedCount) watchedCount.textContent = watched.length;

  document.querySelectorAll("[data-saved-tab]").forEach((tab) => {
    const active = tab.dataset.savedTab === state.savedTab;
    tab.classList.toggle("is-active", active);
    tab.setAttribute("aria-pressed", String(active));
  });

  const pendingBox = el("savedPending");
  if (pendingBox) {
    const count = pendingFavoriteRemovals.size;
    pendingBox.hidden = count === 0;
    const pendingText = el("savedPendingText");
    if (pendingText) pendingText.textContent = `${count} ${filmsWord(count).toLowerCase()} уберём при выходе`;
  }

  const empty = el("savedEmpty");
  if (empty) {
    empty.hidden = list.length > 0;
    if (!all.length) empty.textContent = "Нажми на сердечко у фильма, чтобы сохранить его здесь.";
    else if (isWatchedTab) empty.textContent = "Здесь появятся фильмы, которые ты отметил просмотренными.";
    else empty.textContent = "Все фильмы из списка отмечены просмотренными. Загляни во вкладку «Просмотрено».";
  }
}

function togglePendingFavoriteRemoval(id) {
  if (!isFavorite(id)) return;
  if (pendingFavoriteRemovals.has(id)) pendingFavoriteRemovals.delete(id);
  else pendingFavoriteRemovals.add(id);
  renderSaved();
  paintFavorites();
}

function cancelPendingFavoriteRemovals() {
  if (!pendingFavoriteRemovals.size) return;
  pendingFavoriteRemovals.clear();
  renderSaved();
  paintFavorites();
}

function flushPendingFavoriteRemovals() {
  const ids = [...pendingFavoriteRemovals];
  if (!ids.length) return;
  pendingFavoriteRemovals.clear();
  const map = favMap();
  const base = Date.now();
  let favChanged = false;
  let watchedChanged = false;
  let mapChanged = false;
  ids.forEach((id, index) => {
    const stamp = base + index;
    const i = state.favorites.indexOf(id);
    if (i !== -1) {
      state.favorites.splice(i, 1);
      favChanged = true;
      map[id] = [stamp, 0];
      mapChanged = true;
    }
    if (state.watched.delete(id)) {
      watchedChanged = true;
      map[`${WATCHED_PREFIX}${id}`] = [stamp, 0];
      mapChanged = true;
    } else if (Array.isArray(map[`${WATCHED_PREFIX}${id}`]) && Number(map[`${WATCHED_PREFIX}${id}`][1]) === 1) {
      map[`${WATCHED_PREFIX}${id}`] = [stamp, 0];
      mapChanged = true;
    }
  });
  if (favChanged) saveFavorites(state.favorites);
  if (watchedChanged) saveWatched(state.watched);
  if (mapChanged) {
    saveFavMap(map);
    scheduleSync();
  }
  updateFavBadge();
  paintFavorites();
  if (state.movies.length) renderFeature();
}

function toggleWatched(id) {
  if (!state.favorites.includes(id)) return;
  pendingFavoriteRemovals.delete(id);
  const map = favMap();
  const now = Date.now();
  const nowWatched = !state.watched.has(id);
  if (nowWatched) {
    state.watched.add(id);
    map[`${WATCHED_PREFIX}${id}`] = [now, 1];
  } else {
    state.watched.delete(id);
    map[`${WATCHED_PREFIX}${id}`] = [now, 0];
  }
  // В общей карте id остаётся активным: так просмотренные видят старые
  // версии сайта и приложения. В интерфейсе фильм живёт в одной из вкладок.
  if (!Array.isArray(map[id]) || Number(map[id][1]) !== 1) map[id] = [now, 1];
  saveWatched(state.watched);
  saveFavMap(map);
  scheduleSync();
  updateFavBadge();
  paintFavorites();
  renderSaved();
  renderFeature();
}

/* ── Новогодний «Кино-архетип» ────────────────────────
   Четыре вопроса + избранное и просмотренное дают один
   из 12 архетипов, пару цифр и фильм на вечер.
   Категория «что смотришь» считается по жанрам фильмов
   из списка (просмотренное весит вдвое больше избранного),
   тип «как смотришь» — по ответам на первые три вопроса,
   настроение на вечер — по четвёртому. */

const KA_QUESTIONS = [
  {
    q: "Как обычно выбираешь фильм?",
    options: [
      { text: "Ищу что-нибудь совершенно новое", type: "pioneer" },
      { text: "Иду к знакомым именам", type: "keeper" },
      { text: "Что первым зацепит", type: "spontaneous" },
      { text: "Решаю прямо перед просмотром", type: "spontaneous" },
    ],
  },
  {
    q: "Что для тебя важнее всего в кино?",
    options: [
      { text: "Неожиданно удивить меня", type: "pioneer" },
      { text: "Подарить знакомые эмоции", type: "keeper" },
      { text: "Попасть точно в настроение", type: "spontaneous" },
      { text: "Унести меня куда-то подальше", type: "pioneer" },
    ],
  },
  {
    q: "Как часто возвращаешься к любимым фильмам?",
    options: [
      { text: "Почти никогда, впереди столько нового", type: "pioneer" },
      { text: "Регулярно, любимое не надоедает", type: "keeper" },
      { text: "Когда случайно захочется", type: "spontaneous" },
      { text: "Под настроение, могу устроить марафон", type: "spontaneous" },
    ],
  },
  {
    q: "Какой вечерний кинорежим включаем?",
    options: [
      { text: "Удиви меня чем-нибудь неожиданным", mood: "open" },
      { text: "Хочу чего-то уютного и знакомого", mood: "cozy" },
      { text: "Дай эмоций на полную", mood: "strong" },
      { text: "Пусть будет легко и весело", mood: "light" },
    ],
  },
];

const KA_TYPES = {
  pioneer: "Первопроходец",
  keeper: "Хранитель",
  spontaneous: "Стихийный",
};

const KA_CATEGORIES = {
  life: "Про жизнь",
  nerve: "На нерве",
  worlds: "Иные миры",
  warm: "Смех и тепло",
};

const KA_ARCHETYPES = {
  life: {
    pioneer: { name: "Летописец судеб", caption: "Открывает новые истории, эпохи и человеческие судьбы." },
    keeper: { name: "Страж воспоминаний", caption: "Возвращается к историям, которые давно стали родными." },
    spontaneous: { name: "Знаток душевных бурь", caption: "Выбирает между надрывом и тишиной по настроению." },
  },
  nerve: {
    pioneer: { name: "Следопыт неизвестного", caption: "Ищет новые загадки и любит непредсказуемые развязки." },
    keeper: { name: "Мастер второго взгляда", caption: "Знает развязку, но всё равно замечает новые детали." },
    spontaneous: { name: "Повелитель случайностей", caption: "Никогда не знает, чем обернётся сегодняшний выбор." },
  },
  worlds: {
    pioneer: { name: "Картограф невозможного", caption: "Прокладывает маршруты туда, где ещё не бывал." },
    keeper: { name: "Хранитель порталов", caption: "У любимых миров всегда найдётся дорога обратно." },
    spontaneous: { name: "Странник между мирами", caption: "Сегодня магия, завтра космос. Всё решает настроение." },
  },
  warm: {
    pioneer: { name: "Охотник за улыбками", caption: "Проверяет новые комедии в поисках хорошего настроения." },
    keeper: { name: "Архивариус улыбок", caption: "У любимых комедий нет срока годности." },
    spontaneous: { name: "Укротитель хандры", caption: "Знает, какое кино поможет сделать вечер теплее." },
  },
};

// Жанры из data/genres.json → четыре категории «что смотришь».
const KA_GENRE_CATEGORY = {
  18: "life", 36: "life", 10752: "life", 99: "life",
  53: "nerve", 9648: "nerve", 80: "nerve", 27: "nerve", 28: "nerve", 37: "nerve",
  878: "worlds", 14: "worlds", 12: "worlds", 16: "worlds",
  35: "warm", 10749: "warm", 10751: "warm", 10402: "warm",
};

// Настроение с четвёртого вопроса → порядок предпочтения категорий для фильма на вечер.
const KA_MOODS = {
  open: { label: "Удиви меня", order: ["worlds", "nerve", "life", "warm"] },
  cozy: { label: "Уютный вечер", order: ["warm", "life", "worlds", "nerve"] },
  strong: { label: "Сильные эмоции", order: ["life", "nerve", "worlds", "warm"] },
  light: { label: "Легко и весело", order: ["warm", "worlds", "life", "nerve"] },
};

const KA_CATEGORY_ORDER = ["life", "nerve", "worlds", "warm"];

let kaStep = 0;
let kaAnswers = [];
let kaOverlay = null;

function kaSavedMovies() {
  const seen = new Set();
  const list = [];
  const ids = [...state.favorites, ...state.watched];
  for (const id of ids) {
    if (seen.has(id)) continue;
    seen.add(id);
    const movie = movieById(id);
    if (movie) list.push(movie);
  }
  return list;
}

function kaCategoryScores(movies) {
  const scores = { life: 0, nerve: 0, worlds: 0, warm: 0 };
  for (const movie of movies) {
    const weight = state.watched.has(movie.id) ? 2 : 1;
    const cats = new Set();
    for (const gid of movie.genres || []) {
      const cat = KA_GENRE_CATEGORY[gid];
      if (cat) cats.add(cat);
    }
    for (const cat of cats) scores[cat] += weight;
  }
  return scores;
}

function kaCategory(movies) {
  const scores = kaCategoryScores(movies);
  let best = "life";
  let bestScore = 0;
  for (const cat of KA_CATEGORY_ORDER) {
    if (scores[cat] > bestScore) {
      best = cat;
      bestScore = scores[cat];
    }
  }
  return best;
}

// Любимый жанр для карточки: чаще всего встречается в списке.
function kaTopGenre(movies) {
  const counts = new Map();
  for (const movie of movies) {
    const seen = new Set();
    for (const gid of movie.genres || []) {
      if (!KA_GENRE_CATEGORY[gid] || seen.has(gid)) continue;
      seen.add(gid);
      counts.set(gid, (counts.get(gid) || 0) + 1);
    }
  }
  let bestId = null;
  let bestCount = 0;
  for (const [gid, count] of counts) {
    if (count > bestCount) {
      bestId = gid;
      bestCount = count;
    }
  }
  if (bestId == null) return "";
  const genre = state.genres.find((g) => Number(g.id) === Number(bestId));
  return genre ? genre.name : "";
}

// Тип «как смотришь»: по баллам за первые три вопроса; при равенстве —
// тип из ответа на вопрос №1, затем из ответа на №3.
function kaTypeFromAnswers(answers) {
  const points = { pioneer: 0, keeper: 0, spontaneous: 0 };
  for (let i = 0; i < 3; i++) {
    const t = answers[i] && answers[i].type;
    if (t) points[t]++;
  }
  let max = -1;
  for (const t of Object.keys(points)) max = Math.max(max, points[t]);
  const leaders = Object.keys(points).filter((t) => points[t] === max);
  if (leaders.length === 1) return leaders[0];
  for (const idx of [0, 2]) {
    const t = answers[idx] && answers[idx].type;
    if (t && leaders.includes(t)) return t;
  }
  return leaders[0];
}

function kaMovieInCategory(movie, cat) {
  return (movie.genres || []).some((gid) => KA_GENRE_CATEGORY[gid] === cat);
}

// Фильм на вечер: из «Хочу посмотреть»; если там пусто — из просмотренного
// («самое время пересмотреть»). Невышедшие фильмы пропускаем, если есть выбор.
function kaPickEveningFilm(moodKey) {
  const mood = KA_MOODS[moodKey] || KA_MOODS.open;
  const all = kaSavedMovies();
  const rank = new Map(all.map((m, i) => [m.id, i]));
  const want = all.filter((m) => !state.watched.has(m.id));
  const watched = all.filter((m) => state.watched.has(m.id));

  const pick = (pool) => {
    if (!pool.length) return null;
    const ready = pool.filter((m) => !isUpcoming(m));
    const list = (ready.length ? ready : pool).slice().sort((a, b) => {
      const ra = Number(a.rating) || 0;
      const rb = Number(b.rating) || 0;
      if (rb !== ra) return rb - ra;
      return (rank.get(a.id) || 0) - (rank.get(b.id) || 0);
    });
    for (const cat of mood.order) {
      const hit = list.find((m) => kaMovieInCategory(m, cat));
      if (hit) return hit;
    }
    return list[0];
  };

  const fromWant = pick(want);
  if (fromWant) return { film: fromWant, rewatch: false };
  const fromWatched = pick(watched);
  if (fromWatched) return { film: fromWatched, rewatch: true };
  return null;
}

function kaEnsureModal() {
  if (kaOverlay && document.body.contains(kaOverlay)) return kaOverlay;
  kaOverlay = document.createElement("div");
  kaOverlay.className = "ka-overlay";
  kaOverlay.id = "kaModal";
  kaOverlay.hidden = true;
  kaOverlay.innerHTML = '<div class="ka-dialog" role="dialog" aria-modal="true" aria-labelledby="kaTitle"></div>';
  kaOverlay.addEventListener("click", kaOnClick);
  document.body.appendChild(kaOverlay);
  return kaOverlay;
}

function kaOpen() {
  const movies = kaSavedMovies();
  const overlay = kaEnsureModal();
  kaStep = 0;
  kaAnswers = [];
  overlay.hidden = false;
  document.body.classList.add("ka-open");
  if (!movies.length) kaRenderEmpty(overlay);
  else kaRenderQuestion(overlay, 0);
}

function kaClose() {
  if (kaOverlay) kaOverlay.hidden = true;
  document.body.classList.remove("ka-open");
}

function kaRenderEmpty(overlay) {
  const dialog = overlay.querySelector(".ka-dialog");
  dialog.innerHTML =
    '<button class="ka-close" type="button" data-ka="close" aria-label="Закрыть">✕</button>' +
    '<div class="ka-empty">' +
      '<div class="ka-result-kicker">Твой кино-архетип</div>' +
      '<h2 class="ka-q" id="kaTitle">Пока не с чем работать</h2>' +
      '<p class="ka-empty-text">Добавь в избранное пару фильмов или отметь что-нибудь просмотренным — и мы соберём твой кино-архетип.</p>' +
      '<button class="ka-btn primary" type="button" data-ka="catalog">В каталог</button>' +
    '</div>';
}

function kaRenderQuestion(overlay, step) {
  const q = KA_QUESTIONS[step];
  const total = KA_QUESTIONS.length;
  const dialog = overlay.querySelector(".ka-dialog");
  dialog.innerHTML =
    '<button class="ka-close" type="button" data-ka="close" aria-label="Закрыть">✕</button>' +
    '<div class="ka-progress" aria-hidden="true"><span style="width:' + Math.round(((step + 1) / total) * 100) + '%"></span></div>' +
    '<div class="ka-kicker">Вопрос ' + (step + 1) + ' из ' + total + '</div>' +
    '<h2 class="ka-q" id="kaTitle">' + escapeHtml(q.q) + '</h2>' +
    '<div class="ka-options">' +
      q.options.map((o, i) =>
        '<button class="ka-opt" type="button" data-ka="answer" data-i="' + i + '">' + escapeHtml(o.text) + '</button>'
      ).join("") +
    '</div>' +
    (step > 0 ? '<button class="ka-back" type="button" data-ka="back">← Назад</button>' : "");
  const first = dialog.querySelector(".ka-opt");
  if (first) first.focus({ preventScroll: true });
}

function kaRenderResult(overlay) {
  const movies = kaSavedMovies();
  const category = kaCategory(movies);
  const type = kaTypeFromAnswers(kaAnswers);
  const arch = KA_ARCHETYPES[category][type];
  const watchedCount = movies.filter((m) => state.watched.has(m.id)).length;
  const totalCount = movies.length;
  const topGenre = kaTopGenre(movies);
  const moodKey = (kaAnswers[3] && kaAnswers[3].mood) || "open";
  const mood = KA_MOODS[moodKey] || KA_MOODS.open;
  const evening = kaPickEveningFilm(moodKey);

  const filmsWordLower = (n) => filmsWord(n).toLowerCase();
  const watchedOne = watchedCount % 10 === 1 && watchedCount % 100 !== 11;
  const statOne = watchedCount > 0
    ? '<div class="ka-stat"><b>' + watchedCount + '</b><span>' + filmsWordLower(watchedCount) + (watchedOne ? ' отмечен просмотренным' : ' отмечено просмотренными') + '</span></div>'
    : '<div class="ka-stat"><b>' + totalCount + '</b><span>' + filmsWordLower(totalCount) + ' в избранном</span></div>';
  const statTwo = topGenre
    ? '<div class="ka-stat"><b>' + escapeHtml(topGenre.charAt(0).toUpperCase() + topGenre.slice(1)) + '</b><span>чаще всего в твоём списке</span></div>'
    : '';

  let filmHtml = "";
  if (evening && evening.film) {
    const film = evening.film;
    const poster = posterSources(film);
    const genreName = (state.genres.find((g) => g.id === (film.genres || [])[0]) || {}).name || "";
    const sub = [film.year || "", genreName].filter(Boolean).map(escapeHtml).join(" · ");
    filmHtml =
      '<div class="ka-tonight">' +
        '<div class="ka-tonight-head">' +
          '<span class="ka-tonight-kicker">' + (evening.rewatch ? "Самое время пересмотреть" : "На вечер") + '</span>' +
          '<span class="ka-tonight-mood">' + escapeHtml(mood.label) + '</span>' +
        '</div>' +
        '<a class="ka-tonight-movie" href="' + escapeAttr(filmHref(film.id)) + '" data-film-link="' + film.id + '">' +
          '<img class="ka-tonight-poster" alt="' + escapeAttr(film.title || "") + '" loading="lazy" decoding="async" src="' + escapeAttr(poster.local) + '">' +
          '<span class="ka-tonight-info">' +
            '<span class="ka-tonight-title">' + escapeHtml(film.title || "Без названия") + '</span>' +
            '<span class="ka-tonight-sub">' + sub + '</span>' +
          '</span>' +
        '</a>' +
      '</div>';
  }

  const dialog = overlay.querySelector(".ka-dialog");
  dialog.innerHTML =
    '<button class="ka-close" type="button" data-ka="close" aria-label="Закрыть">✕</button>' +
    '<div class="ka-result">' +
      '<div class="ka-result-kicker">Твой кино-архетип</div>' +
      '<h2 class="ka-result-name" id="kaTitle">' + escapeHtml(arch.name) + '</h2>' +
      '<p class="ka-result-caption">' + escapeHtml(arch.caption) + '</p>' +
      '<div class="ka-tags">' +
        '<span class="ka-tag">' + escapeHtml(KA_CATEGORIES[category]) + '</span>' +
        '<span class="ka-tag">' + escapeHtml(KA_TYPES[type]) + '</span>' +
      '</div>' +
      '<div class="ka-stats">' + statOne + statTwo + '</div>' +
      filmHtml +
      '<div class="ka-actions">' +
        '<button class="ka-btn ghost" type="button" data-ka="again">Пройти ещё раз</button>' +
        '<button class="ka-btn primary" type="button" data-ka="close">Закрыть</button>' +
      '</div>' +
    '</div>';
}

function kaOnClick(e) {
  const overlay = e.currentTarget;
  if (e.target === overlay) {
    kaClose();
    return;
  }
  if (e.target.closest("a[data-film-link]")) {
    kaClose();
    return;
  }
  const btn = e.target.closest("[data-ka]");
  if (!btn) return;
  const action = btn.dataset.ka;
  if (action === "close") {
    kaClose();
  } else if (action === "catalog") {
    kaClose();
    goPath(PATHS.catalog);
  } else if (action === "answer") {
    const opt = KA_QUESTIONS[kaStep] && KA_QUESTIONS[kaStep].options[Number(btn.dataset.i)];
    if (!opt) return;
    kaAnswers[kaStep] = { type: opt.type || null, mood: opt.mood || null };
    if (kaStep + 1 < KA_QUESTIONS.length) {
      kaStep++;
      kaRenderQuestion(overlay, kaStep);
    } else {
      kaRenderResult(overlay);
    }
  } else if (action === "back") {
    if (kaStep > 0) {
      kaStep--;
      kaRenderQuestion(overlay, kaStep);
    }
  } else if (action === "again") {
    kaStep = 0;
    kaAnswers = [];
    kaRenderQuestion(overlay, 0);
  }
}

function initArchetypeEntry() {
  const page = el("savedPage");
  const sync = el("syncPanel");
  if (!page || !sync || el("kaEntry")) return;
  const entry = document.createElement("div");
  entry.className = "ka-entry";
  entry.id = "kaEntry";
  entry.innerHTML =
    '<div class="ka-entry-text">' +
      '<div class="ka-entry-kicker">Новогодний экспресс</div>' +
      '<div class="ka-entry-title">Какой у тебя кино-архетип?</div>' +
      '<div class="ka-entry-note">Четыре коротких вопроса — и узнаешь, кто ты в кино, а заодно что посмотреть сегодня вечером.</div>' +
    '</div>' +
    '<button class="ka-entry-btn" type="button" data-ka-open>Узнать свой архетип</button>';
  sync.insertAdjacentElement("afterend", entry);
  entry.querySelector("[data-ka-open]").addEventListener("click", kaOpen);
  document.addEventListener("keydown", (e) => {
    if (e.key === "Escape" && kaOverlay && !kaOverlay.hidden) kaClose();
  });
}

function renderMore() {
  const list = filteredList();
  if (state.limit >= list.length) {
    el("sentinel").hidden = true;
    return;
  }
  const grid = el("grid");
  const prev = state.limit;
  state.limit += PAGE_SIZE;
  // Добавляем только новые карточки — полная перерисовка прерывала бы
  // плавный скролл по якорям и сбрасывала бы загрузку картинок
  const frag = document.createElement("div");
  frag.innerHTML = list.slice(prev, state.limit).map(cardHtml).join("");
  while (frag.firstChild) grid.appendChild(frag.firstChild);
  el("sentinel").hidden = list.length <= state.limit;
  reveal(grid);
}

function updateResultsCount(count) {
  let text = `${count} ${filmsWord(count)}`;
  if (state.actor) text += ` · АКТЁР: «${escapeHtml(state.actor)}» <button class="iconbtn small" id="clearActor" title="Убрать фильтр">✕</button>`;
  el("resultCount").innerHTML = text;
  const apply = el("filterApply");
  if (apply) apply.textContent = `Показать ${count} ${filmsWord(count).toLowerCase()}`;
  const clearActor = el("clearActor");
  if (clearActor) clearActor.onclick = () => {
    state.actor = "";
    // Убираем актёра и из адреса, чтобы «Назад» не возвращал фильтр.
    if (location.search.includes("actor=")) goPath(PATHS.catalog, { replace: true });
    render();
  };
}

// Подписи сортировки для заголовка каталога
const SORT_TITLES = {
  default: "ПОПУЛЯРНОЕ СЕЙЧАС",
  rating_desc: "ЛУЧШИЕ ПО РЕЙТИНГУ",
  kp_rating_desc: "ЛУЧШИЕ ПО КИНОПОИСКУ",
  year_desc: "НОВИНКИ",
  year_asc: "КЛАССИКА СНАЧАЛА",
  title_asc: "ПО АЛФАВИТУ",
  runtime_desc: "САМЫЕ ДЛИННЫЕ",
};

function updateCatalogTitle() {
  const q = el("search").value.trim();
  const title = q || state.actor
    ? "РЕЗУЛЬТАТЫ ПОИСКА"
    : state.genre
      ? (state.genres.find((g) => String(g.id) === state.genre) || {}).name?.toUpperCase() || "КАТАЛОГ"
      : SORT_TITLES[el("sortSelect").value] || SORT_TITLES.default;
  el("catalogTitle").textContent = title;
}

function updateFavBadge() {
  const badge = el("favCount");
  if (!badge) return;
  badge.textContent = `${wantIds().length} В ИЗБРАННОМ`;
}

/* ── Избранное ─────────────────────────────────────── */

function paintFavorites() {
  document.querySelectorAll(".heart").forEach((b) => {
    const id = Number(b.dataset.id);
    const pending = pendingFavoriteRemovals.has(id);
    const active = isFavorite(id) && !pending;
    b.classList.toggle("saved", active);
    b.classList.toggle("pending-removal", pending);
    b.setAttribute("aria-pressed", String(active));
    b.setAttribute("aria-label", pending ? "Вернуть в избранное" : active ? "Убрать из избранного" : "В избранное");
  });
  document.querySelectorAll(".fav-btn").forEach((b) => {
    const id = Number(b.dataset.id);
    const active = isFavoriteShown(id);
    b.classList.toggle("active", active);
    b.setAttribute("aria-pressed", String(active));
    b.setAttribute("aria-label", active ? "Убрать из избранного" : "В избранное");
    b.title = active ? "Убрать из избранного" : "В избранное";
    const label = b.querySelector("span");
    if (label) label.textContent = active ? "В избранном" : "В избранное";
  });
  document.querySelectorAll("#feature [data-heart]").forEach((b) => {
    b.textContent = isFavoriteShown(Number(b.dataset.heart)) ? "♥ В избранном" : "♡ В избранное";
  });
}

function toggleFavorite(id) {
  // Если фильм помечен на удаление, но человек вернул сердечко (например,
  // в карточке фильма) — просто отменяем отложенное удаление.
  if (pendingFavoriteRemovals.has(id)) {
    pendingFavoriteRemovals.delete(id);
    updateFavBadge();
    paintFavorites();
    if (state.movies.length) {
      renderSaved();
      renderFeature();
    }
    return;
  }
  const wasFavorite = isFavorite(id);
  const wasInLibrary = state.favorites.includes(id);
  const map = favMap();
  const now = Date.now();
  if (wasFavorite) {
    const i = state.favorites.indexOf(id);
    if (i !== -1) state.favorites.splice(i, 1);
    // Убранный из избранного фильм не должен оставаться в «Просмотрено».
    if (state.watched.delete(id)) {
      map[`${WATCHED_PREFIX}${id}`] = [now, 0];
      saveWatched(state.watched);
    } else if (Array.isArray(map[`${WATCHED_PREFIX}${id}`]) && Number(map[`${WATCHED_PREFIX}${id}`][1]) === 1) {
      map[`${WATCHED_PREFIX}${id}`] = [now, 0];
    }
    map[id] = [now, 0];
  } else {
    // Добавляем в избранное. Если фильм был просмотрен — переносим
    // в «Хочу посмотреть», потому что это разные категории.
    if (!wasInLibrary) state.favorites.push(id);
    const wasWatched = state.watched.delete(id);
    if (wasWatched) {
      map[`${WATCHED_PREFIX}${id}`] = [now, 0];
      saveWatched(state.watched);
    } else if (Array.isArray(map[`${WATCHED_PREFIX}${id}`]) && Number(map[`${WATCHED_PREFIX}${id}`][1]) === 1) {
      map[`${WATCHED_PREFIX}${id}`] = [now, 0];
    }
    map[id] = [now, 1];
    try {
      if (typeof window.ym === "function") window.ym(114238596, "reachGoal", "add_to_favorites");
    } catch {}
  }
  saveFavorites(state.favorites);
  saveFavMap(map);
  scheduleSync();
  updateFavBadge();
  paintFavorites();
  if (state.movies.length) {
    renderSaved();
    renderFeature();
  }
}

/* ── Страница фильма (отдельный «экран» по адресу #movie/{id}) ── */

/* Старые ссылки с «#» продолжают работать: адрес молча переписываем на
   новый, без перезагрузки — на страницы /film/ и /collections/ и разделы. */
function migrateLegacyHash() {
  const hash = location.hash;
  if (!hash || hash === "#") return;
  let target = "";
  if (hash === "#home") target = PATHS.home;
  else if (hash === "#catalog" || hash.startsWith("#catalog?")) {
    const query = hash.includes("?") ? hash.slice(hash.indexOf("?") + 1) : "";
    target = query ? `${PATHS.catalog}?${query}` : PATHS.catalog;
  } else if (hash === "#nowPlaying" || hash === "#upcoming") target = PATHS.nowPlaying;
  else if (hash === "#saved") target = PATHS.saved;
  else if (hash === "#trending") target = PATHS.trending;
  else if (hash === "#soon") target = PATHS.soon;
  else if (hash === "#collections") target = PATHS.collections;
  else if (hash.startsWith("#collections/")) target = `${PATHS.collections}${hash.slice("#collections/".length)}/`;
  else if (hash.startsWith("#movie/")) target = `/film/${hash.slice("#movie/".length)}/`;
  else if (hash.startsWith("#actor/")) target = `${PATHS.actor}?name=${hash.slice("#actor/".length)}`;
  if (!target) return;
  history.replaceState(history.state, "", target);
}

function currentMovieId() {
  const mm = currentPath().match(/^\/film\/(\d+)\/$/);
  return mm ? Number(mm[1]) : null;
}

/* Ссылка «поделиться» ведёт на приложение: /?film=123. Так человек попадает
   в приложение, а не на статическую страницу для поисковика. */
function filmFromQuery() {
  if (currentPath() !== PATHS.home) return null;
  const raw = new URLSearchParams(location.search).get("film");
  const id = Number(raw);
  return Number.isFinite(id) && id > 0 ? id : null;
}

function currentCollectionId() {
  const mm = currentPath().match(/^\/collections\/([^/]+)\/$/);
  if (!mm) return null;
  try {
    return decodeURIComponent(mm[1]);
  } catch {
    return mm[1];
  }
}

function currentActorName() {
  if (currentPath() !== PATHS.actor) return "";
  return new URLSearchParams(location.search).get("name") || "";
}

function openMovie(id) {
  // Фильм открывается по адресу /film/{id}/: ссылку можно скопировать,
  // а кнопка «назад» в браузере возвращает к каталогу.
  if (!movieById(id)) return;
  rememberViewScroll();
  goPath(`/film/${id}/`);
}

function movieHeroSources(m) {
  const chain = [];
  // Широкий кадр TMDB (backdrop) — основной вариант шапки: он чище
  // и качественнее случайного кадра из фильма. Кадр Кинопоиска
  // оставляем резервом на случай, если backdrop недоступен.
  if (m.backdrop) {
    const p = `image.tmdb.org/t/p/w1280${m.backdrop}`;
    chain.push(`${PROXY_IMG}${p}`, `${PROXY_IMG_2}${p}`, `https://imagetmdb.com/t/p/w1280${m.backdrop}`, `https://cdn.statically.io/img/${p}`, `https://${p}`);
  }
  const kp = kpFrameSources(m.frame);
  if (kp) chain.push(kp.small, kp.orig);
  return chain.filter(Boolean);
}

/* Ссылка «поделиться» ведёт в приложение, а не на статическую страницу
   для поисковика: человек должен увидеть сайт с меню, трейлером и актёрами. */
function shareFilmUrl(id) {
  return `${FILM_BASE}/?film=${id}`;
}

function collectionUrl(id) {
  return `${FILM_BASE}/collections/${encodeURIComponent(id)}/`;
}

// Ссылка на настоящую страницу фильма: её видят поисковики и открывают
// пользователи без JS. Внутри приложения такой клик перехватывается.
function filmHref(id) {
  return `/film/${id}/`;
}

function copyTextFallback(value) {
  const field = document.createElement("textarea");
  field.value = value;
  field.setAttribute("readonly", "");
  field.style.position = "fixed";
  field.style.opacity = "0";
  document.body.appendChild(field);
  field.select();
  let copied = false;
  try { copied = document.execCommand("copy"); } catch {}
  field.remove();
  if (!copied) {
    try { window.prompt("Скопируйте ссылку:", value); } catch {}
  }
  return copied;
}

function copyText(value) {
  // navigator.clipboard есть только в secure context и может быть запрещён
  try {
    if (navigator.clipboard && navigator.clipboard.writeText) {
      return navigator.clipboard.writeText(value).then(() => true, () => copyTextFallback(value));
    }
  } catch {}
  return Promise.resolve(copyTextFallback(value));
}

function shareLink(url, btn) {
  const label = btn.textContent;
  copyText(url).then((copied) => {
    if (!copied) return; // prompt уже показал ссылку
    btn.textContent = "Ссылка скопирована";
    setTimeout(() => {
      btn.textContent = label;
    }, 2000);
  });
}

function shareMovie(id, btn) {
  shareLink(shareFilmUrl(id), btn);
}

// Подборки, в которые входит фильм: на карточке фильма показываем ссылки.
function collectionsFor(movieId) {
  return (state.collections || []).filter(
    (c) => Array.isArray(c.items) && c.items.includes(movieId)
  );
}

function collectionCover(c) {
  const first = (c.items || []).map(movieById).find(Boolean);
  const fallback = first ? first.poster || `posters/${first.id}.webp` : "icons/no-poster.svg";
  return { src: `posters/collections/${c.id}.webp`, fallback };
}

function formatMoney(value, currency) {
  const num = Number(value);
  if (!Number.isFinite(num) || num <= 0) return "";
  const signs = { USD: "$", EUR: "€", RUB: "₽", GBP: "£", UAH: "₴", KZT: "₸" };
  const code = String(currency || "").trim().toUpperCase();
  const digits = String(Math.round(num)).replace(/\B(?=(\d{3})+(?!\d))/g, " ");
  if (signs[code]) return `${digits} ${signs[code]}`;
  return code ? `${digits} ${escapeHtml(code)}` : digits;
}

function movieHasBoxOffice(m) {
  const box = m.box_office || {};
  return Object.keys(box).some(
    (k) => !k.endsWith("_currency") && Number(box[k]) > 0
  );
}

function movieHasInfo(m) {
  return Boolean(
    movieHasBoxOffice(m) || (Array.isArray(m.awards) && m.awards.length)
  );
}

function movieInfoTitle(m) {
  const hasBox = movieHasBoxOffice(m);
  const hasAwards = Array.isArray(m.awards) && m.awards.length > 0;
  if (hasBox && hasAwards) return "Бюджет, сборы и награды";
  if (hasBox) return "Бюджет и сборы";
  return "Награды и номинации";
}

function movieInfoBodyHtml(m) {
  const box = m.box_office || {};
  const stats = [
    ["Бюджет", box.budget, box.budget_currency, ""],
    ["Сборы в мире", box.world, box.world_currency, " is-featured"],
    ["Сборы в США", box.usa, box.usa_currency, ""],
    ["Сборы в России", box.russia, box.russia_currency, ""],
  ]
    .map(([label, value, currency, extra]) => {
      const text = formatMoney(value, currency);
      return text
        ? `<div class="info-stat${extra}"><span>${label}</span><b>${text}</b></div>`
        : "";
    })
    .join("");
  const awards = Array.isArray(m.awards) ? m.awards : [];
  const wins = awards.filter((a) => a && a.win).length;
  const nominations = awards.length - wins;
  const metaParts = [
    wins ? `<span class="is-win">★ Побед: ${wins}</span>` : "",
    nominations ? `<span>☆ Номинаций: ${nominations}</span>` : "",
  ]
    .filter(Boolean)
    .join("");
  const awardsHtml = awards.length
    ? `<section class="info-section">` +
      `<div class="info-section-head"><h3>Награды и номинации</h3>` +
      `<div class="info-awards-meta">${metaParts}</div></div>` +
      `<ul class="info-awards">` +
      awards
        .map(
          (a) =>
            `<li class="${a.win ? "is-win" : ""}">` +
            `<span class="info-award-mark" aria-hidden="true">${a.win ? "★" : "☆"}</span>` +
            `<div class="info-award-text"><b>${escapeHtml(a.name || "")}</b>` +
            (a.nomination ? `<span class="info-award-nom">${escapeHtml(a.nomination)}</span>` : "") +
            `</div>` +
            (a.year ? `<span class="info-award-year">${escapeHtml(String(a.year))}</span>` : "") +
            `</li>`
        )
        .join("") +
      `</ul></section>`
    : "";
  if (!stats && !awardsHtml) return "";
  const statsHtml = stats
    ? `<section class="info-section"><h3>Бюджет и сборы</h3><div class="info-stats">${stats}</div></section>`
    : "";
  return `<div class="info-body">${statsHtml}${awardsHtml}</div>`;
}

let closeInfoModalHandler = null;

function closeMovieInfo() {
  if (closeInfoModalHandler) {
    closeInfoModalHandler();
    closeInfoModalHandler = null;
  }
  document.querySelectorAll(".info-modal").forEach((node) => node.remove());
  document.documentElement.classList.remove("info-open");
  document.body.classList.remove("info-open");
}

function openMovieInfo(id, opener) {
  const m = movieById(id);
  if (!m || !movieHasInfo(m)) return;
  closeMovieInfo();
  const wrap = document.createElement("div");
  wrap.className = "info-modal";
  wrap.id = "movieInfoModal";
  wrap.innerHTML =
    `<div class="info-dialog scroll-thin" role="dialog" aria-modal="true" aria-labelledby="infoTitle">` +
    `<button type="button" class="info-close" aria-label="Закрыть информацию" title="Закрыть">✕</button>` +
    `<div class="info-sheet-handle" aria-hidden="true"></div>` +
    `<div class="info-head">` +
    `<div class="info-kicker">О фильме</div>` +
    `<h2 id="infoTitle">${escapeHtml(m.title || "")}${m.year ? ` <span>(${escapeHtml(String(m.year))})</span>` : ""}</h2>` +
    `</div>` +
    movieInfoBodyHtml(m) +
    `</div>`;
  document.body.appendChild(wrap);
  document.documentElement.classList.add("info-open");
  document.body.classList.add("info-open");
  const onKey = (e) => {
    if (e.key === "Escape") {
      closeMovieInfo();
      return;
    }
    if (e.key !== "Tab") return;
    const dialog = wrap.querySelector(".info-dialog");
    if (!dialog) return;
    const items = Array.from(
      dialog.querySelectorAll(
        'button, [href], input, select, textarea, [tabindex]:not([tabindex="-1"])'
      )
    ).filter((node) => !node.disabled && node.offsetParent !== null);
    if (!items.length) return;
    const first = items[0];
    const last = items[items.length - 1];
    if (e.shiftKey && document.activeElement === first) {
      e.preventDefault();
      last.focus();
    } else if (!e.shiftKey && document.activeElement === last) {
      e.preventDefault();
      first.focus();
    }
  };
  const close = () => {
    document.removeEventListener("keydown", onKey);
    wrap.remove();
    document.documentElement.classList.remove("info-open");
    document.body.classList.remove("info-open");
    closeInfoModalHandler = null;
    if (opener && document.contains(opener)) opener.focus();
  };
  closeInfoModalHandler = close;
  document.addEventListener("keydown", onKey);
  wrap.addEventListener("click", (e) => {
    if (e.target === wrap) closeMovieInfo();
  });
  wrap.querySelector(".info-close")?.addEventListener("click", closeMovieInfo);
  wrap.querySelector(".info-close")?.focus();
}

function moviePageHtml(m) {
  const { local, fallback } = posterSources(m);
  const isFav = isFavoriteShown(m.id);
  const heroChain = movieHeroSources(m);
  const heroSrc = heroChain[0] || "";
  const heroFallback = heroChain.slice(1).join("|");
  const genreChips = (m.genres || [])
    .map((gid) => (state.genres.find((g) => g.id === gid) || {}).name)
    .filter(Boolean)
    .map((name) => `<span class="chip">${escapeHtml(name)}</span>`)
    .join("");

  const metaTop = [
    m.rating ? `<span class="mi score ${ratingClass(m.rating)}">★ ${Number(m.rating).toFixed(1)}</span>` : "",
    m.kp_rating ? `<span class="mi kp ${ratingClass(m.kp_rating)}">КП ${Number(m.kp_rating).toFixed(1)}</span>` : "",
    m.year ? `<span class="mi">${escapeHtml(String(m.year))}</span>` : "",
    m.runtime ? `<span class="mi">${runtimeLabel(m.runtime)}</span>` : "",
  ].filter(Boolean);
  const metaBottom = [
    (m.countries || []).length ? `<span class="mi">${escapeHtml([...new Set(m.countries.map(countryKey))].map(countryLabel).join(", "))}</span>` : "",
  ].filter(Boolean);
  const metaStrip =
    metaTop.length || metaBottom.length
      ? `<div class="movie-meta-strip">${metaTop.length ? `<div class="mi-row">${metaTop.join("")}</div>` : ""}${metaBottom.length ? `<div class="mi-row">${metaBottom.join("")}</div>` : ""}</div>`
      : "";

  const cast = (state.cast && state.cast[String(m.id)]) || m.cast || [];
  const trailerYoutube = (m.trailer || "").trim();
  const trailerRutube = (m.trailer_rutube || "").trim();
  const trailerVk = (m.trailer_vk || "").trim();
  const hasTrailer = Boolean(trailerYoutube || trailerRutube || trailerVk);
  const castHtml = cast.length
    ? `<div class="cast-section"><h3>Актёры</h3><div class="cast-row">${cast
        .map(
          (c) => `
      <div class="cast-card" data-actor="${escapeAttr(c.name)}" title="Фильмы актёра">
        ${
          c.photo
            ? (() => {
                const ps = personPhotoSources(c.photo);
                return `<img alt="${escapeAttr(c.name)}" loading="lazy" src="${escapeAttr(ps.src)}" data-fallback="${escapeAttr(ps.fallback)}">`;
              })()
            : `<div class="cast-photo-empty">${escapeHtml((c.name || "?").trim().charAt(0).toUpperCase())}</div>`
        }
        <div class="cast-name">${escapeHtml(c.name)}</div>
        ${c.character ? `<div class="cast-role">${escapeHtml(c.character)}</div>` : ""}
      </div>`
        )
        .join("")}</div></div>`
    : "";

  const facts = (m.facts || []).slice(0, 5);
  const factsHtml = facts.length
    ? `<div class="facts-section"><h3>Интересные факты</h3><ul>${facts
        .map((f) => `<li>${escapeHtml(f)}</li>`)
        .join("")}</ul></div>`
    : "";

  const similar = (m.similar || []).map(movieById).filter(Boolean).slice(0, 10);
  const similarHtml = similar.length
    ? `<div class="similar-section"><h3>Похожее</h3><div class="similar-row">${similar
        .map(
          (s) => `
      <a class="similar-card" href="${filmHref(s.id)}" data-film-link="${s.id}" data-id="${s.id}">
        <img alt="${escapeAttr(s.title || "")}" loading="lazy" src="${escapeAttr(s.poster || `posters/${s.id}.webp`)}">
        <span>${escapeHtml(s.title || "")}</span>
      </a>`
        )
        .join("")}</div></div>`
    : "";

  // Фильм может быть в нескольких подборках — показываем все со ссылками.
  const relatedCollections = collectionsFor(m.id);
  const collectionsHtml = relatedCollections.length
    ? `<div class="film-collections"><h3>В подборках</h3><div class="coll-row">${relatedCollections
        .map((c) => {
          const cover = collectionCover(c);
          return `
      <a class="film-coll" href="${PATHS.collections}${encodeURIComponent(c.id)}/" data-coll-link="${escapeAttr(c.id)}">
        <img alt="" loading="lazy" src="${escapeAttr(cover.src)}" data-fallback="${escapeAttr(cover.fallback)}">
        <span>${escapeHtml(c.title || "Подборка")}</span>
      </a>`;
        })
        .join("")}</div></div>`
    : "";

  const series = seriesParts(m);
  const seriesHtml =
    series.length > 1
      ? `<div class="series-section"><h3>Серия «${escapeHtml((m.series && m.series.name) || "Фильмы")}»</h3><div class="series-row">${series
          .map(
            (s, i) => `
      <a class="series-card${s.id === m.id ? " current" : ""}" href="${filmHref(s.id)}" data-film-link="${s.id}" data-id="${s.id}"${s.id === m.id ? ' aria-current="page"' : ""}>
        <span class="series-num">${i + 1}</span>
        <img alt="${escapeAttr(s.title || "")}" loading="lazy" src="${escapeAttr(s.poster || `posters/${s.id}.webp`)}">
        <span class="series-title">${escapeHtml(s.title || "")}</span>
        <span class="series-year">${escapeHtml(s.year || "")}</span>
        ${s.id === m.id ? '<span class="series-here">вы здесь</span>' : ""}
      </a>`
          )
          .join("")}</div></div>`
      : "";

  // Плашка премьеры — только у ещё не вышедших фильмов;
  // у вышедших дата ни к чему (она есть в описании и фактах)
  const premiere = isUnreleased(m)
    ? `ПРЕМЬЕРА ${escapeHtml(fmtDateRu(m.release_date).toUpperCase())}`
    : "";

  return `
  <button class="movie-back" id="movieBack" title="Назад">← Назад</button>
  ${heroSrc ? `<div class="movie-hero"><img class="hero-art" alt="" src="${escapeAttr(heroSrc)}"${heroFallback ? ` data-fallback="${escapeAttr(heroFallback)}"` : ""}><div class="hero-shade"></div></div>` : ""}
  <div class="movie-head${heroSrc ? "" : " no-hero"}">
    ${
      local || fallback
        ? `<img class="hero-thumb" alt="${escapeAttr(m.title || "")}" src="${escapeAttr(local)}" ${fallback ? `data-fallback="${escapeAttr(fallback)}"` : ""}>`
        : `<div class="hero-thumb poster-empty">Нет постера</div>`
    }
    <div class="hero-text">
      ${premiere ? `<div class="tag">${premiere}</div>` : ""}
      <h1>${escapeHtml(m.title || "Без названия")}</h1>
      ${m.director ? `<p class="movie-byline">Режиссёр: <b>${escapeHtml(m.director)}</b></p>` : ""}
      <p class="movie-sub">${escapeHtml(m.original_title || "")}</p>
      ${metaStrip}
      <div class="movie-tags">
        <div class="chips">${genreChips}</div>
        ${movieHasInfo(m) ? `<button class="info-trigger" type="button" data-info="${m.id}" title="${movieInfoTitle(m)}" aria-label="${movieInfoTitle(m)}">i</button>` : ""}
      </div>
      <div class="movie-actions">
        <button class="fav-btn ${isFav ? "active" : ""}" data-id="${m.id}" title="${isFav ? "Убрать из избранного" : "В избранное"}" aria-label="${isFav ? "Убрать из избранного" : "В избранное"}" aria-pressed="${isFav}">${HEART_SVG}<span>${isFav ? "В избранном" : "В избранное"}</span></button>
        ${hasTrailer ? `<button class="primary trailer-btn" data-trailer="${escapeAttr(trailerYoutube)}" data-trailer-rutube="${escapeAttr(trailerRutube)}" data-trailer-vk="${escapeAttr(trailerVk)}">▶ Трейлер</button>` : ""}
        <button class="movie-action share-btn" data-share="${m.id}" title="Скопировать постоянную ссылку на фильм">Поделиться</button>
      </div>
    </div>
  </div>
  <div class="wrap movie-page-body">
    <div class="overview-block"><p class="overview">${escapeHtml(movieDescription(m) || "Описание отсутствует.")}</p></div>
    ${collectionsHtml}
    ${castHtml}
    ${factsHtml}
    ${seriesHtml}
    ${similarHtml}
  </div>`;
}

function moviePageSkeletonHtml() {
  const castCard =
    '<div class="cast-card">' +
    '<div class="skeleton" style="aspect-ratio:1;width:132px;border-radius:50%"></div>' +
    '<div class="skeleton" style="aspect-ratio:auto;height:12px;width:90px;margin-top:8px;border-radius:4px"></div>' +
    "</div>";
  return `
  <button class="movie-back" id="movieBack" title="Назад">← Назад</button>
  <div class="movie-hero"><div class="skeleton" style="position:absolute;inset:0;width:100%;height:100%;aspect-ratio:auto;border-radius:0"></div></div>
  <div class="movie-head">
    <div class="hero-thumb skeleton" style="border-radius:12px"></div>
    <div class="hero-text">
      <div class="skeleton" style="aspect-ratio:auto;height:16px;width:110px;border-radius:4px"></div>
      <div class="skeleton" style="aspect-ratio:auto;height:40px;width:72%;margin:16px 0 12px;border-radius:8px"></div>
      <div class="skeleton" style="aspect-ratio:auto;height:14px;width:48%;border-radius:4px"></div>
      <div class="skeleton" style="aspect-ratio:auto;height:34px;width:70%;margin-top:18px;border-radius:8px"></div>
      <div class="skeleton" style="aspect-ratio:auto;height:42px;width:240px;margin-top:20px;border-radius:10px"></div>
    </div>
  </div>
  <div class="wrap movie-page-body">
    <div class="overview-block">
      <div class="skeleton" style="aspect-ratio:auto;height:14px;width:100%;border-radius:4px"></div>
      <div class="skeleton" style="aspect-ratio:auto;height:14px;width:94%;margin-top:10px;border-radius:4px"></div>
      <div class="skeleton" style="aspect-ratio:auto;height:14px;width:76%;margin-top:10px;border-radius:4px"></div>
    </div>
    <div class="cast-section">
      <h3>Актёры</h3>
      <div class="cast-row">${Array.from({ length: 8 }, () => castCard).join("")}</div>
    </div>
  </div>`;
}

function renderMoviePage(id) {
  const page = el("moviePage");
  const m = movieById(id);
  if (!m) {
    // Фильма нет в базе — уходим на главную, не плодя записей в истории.
    if (state.movies.length && currentPath() !== PATHS.home) {
      goPath(PATHS.home, { replace: true });
      return;
    }
    if (!state.movies.length && page && (document.body.dataset.view !== "movie" || page.dataset.movieId !== "__loading")) {
      document.body.dataset.view = "movie";
      page.dataset.movieId = "__loading";
      page.innerHTML = moviePageSkeletonHtml();
      page.hidden = false;
      document.title = "Загрузка фильма — Что посмотреть?";
      window.scrollTo({ top: 0, behavior: "instant" });
    }
    return; // данные ещё не догрузились — роутер вызовется снова после загрузки
  }
  if (!state.cast || !state.collectionsLoaded) {
    const key = String(id);
    if (document.body.dataset.view !== "movie" || page.dataset.movieId !== key) {
      document.body.dataset.view = "movie";
      page.dataset.movieId = key;
      page.innerHTML = moviePageSkeletonHtml();
      page.hidden = false;
      document.title = `${m.title || "Фильм"} — Что посмотреть?`;
      window.scrollTo({ top: 0, behavior: "instant" });
    }
    const still = () => document.body.dataset.view === "movie" && el("moviePage").dataset.movieId === key;
    if (!state.cast) ensureCast().then(() => { if (still()) renderMoviePage(id); });
    if (!state.collectionsLoaded) ensureCollections().then(() => { if (still()) renderMoviePage(id); });
    return;
  }
  const key = String(id);
  if (document.body.dataset.view === "movie" && page.dataset.renderedId === key) return;
  closeMovieInfo();
  const same = document.body.dataset.view === "movie" && page.dataset.movieId === key;
  // Трейлер мог быть открыт до того, как догрузился cast.json:
  // renderMoviePage ниже перерисует страницу и без этого потеряет плеер.
  if (state.trailerOpenId !== null && state.trailerOpenId !== id) state.trailerOpenId = null;
  document.body.dataset.view = "movie";
  page.innerHTML = moviePageHtml(m);
  page.dataset.movieId = key;
  page.dataset.renderedId = key;
  page.hidden = false;
  if (state.trailerOpenId === id) {
    const btn = page.querySelector(".trailer-btn");
    if (btn) btn.click();
  }
  document.title = `${m.title || "Фильм"} — Что посмотреть?`;
  if (!same) {
    window.scrollTo({ top: 0, behavior: "instant" });
  }
}

function exitMoviePage() {
  closeMovieInfo();
  document.body.dataset.view = "";
  state.trailerOpenId = null;
  const page = el("moviePage");
  page.hidden = true;
  page.innerHTML = "";
  delete page.dataset.renderedId;
  delete page.dataset.movieId;
  document.title = HOME_TITLE;
}

function setNavActive(section) {
  document.querySelectorAll(".navlinks a, .tabbar a").forEach((a) => {
    // У «Подборок» href — настоящий адрес страницы, подсветку задаёт data-section.
    const target = a.dataset.section || (a.getAttribute("href") || "").replace(/^#/, "");
    a.classList.toggle("active", target === section);
  });
}

function updateNavActive() {
  const path = currentPath();
  let section = "";
  // На странице фильма (в том числе по ссылке /?film=…) меню не подсвечиваем.
  if (currentMovieId() !== null || filmFromQuery() !== null) section = "";
  else if (path === PATHS.home) section = "home";
  else if (path === PATHS.catalog) section = "catalog";
  else if (path === PATHS.nowPlaying) section = "nowPlaying";
  else if (path === PATHS.saved) section = "saved";
  // Страница одной подборки (/collections/<id>/) подсвечивает «Подборки».
  else if (path === PATHS.collections || path.startsWith(PATHS.collections)) section = "collections";
  setNavActive(section);
}

/* Подсветка меню по тому, что реально видно на экране: в каталог, жанры
   и избранное можно попасть обычной прокруткой, без клика по ссылке.
   На отдельных экранах (фильм, подборки, ленты) подсветкой управляет роутер. */
function updateNavFromScroll() {
  if (document.body.dataset.view) return;
  const header = document.querySelector("header");
  const headerH = header ? header.offsetHeight : 64;
  // Когда каталог закончился, sticky-панель фильтров выталкивается вверх
  // и лезет под шапку. В этот момент её лучше убрать, а не показывать
  // обрезанной поверх логотипа.
  const drawer = document.getElementById("filterDrawer");
  // Панель фильтров есть только в каталоге: на главной она скрыта, и её
  // нулевой прямоугольник не должен включать класс .is-out.
  if (drawer && drawer.getClientRects().length && window.matchMedia("(min-width: 1840px)").matches) {
    const out = drawer.getBoundingClientRect().top < headerH + 16;
    drawer.classList.toggle("is-out", out);
    if (out) {
      closeGenrePopover();
      closeCountryPopover();
    }
  }
  const line = window.scrollY + headerH + 64;
  let section = "home";
  [["filters", "catalog"], ["nowPlaying", "nowPlaying"], ["upcoming", "nowPlaying"]].forEach(([id, name]) => {
    const node = document.getElementById(id);
    // Скрытый блок (например, каталог на главной) не должен перехватывать подсветку.
    if (!node || !node.getClientRects().length) return;
    const top = node.getBoundingClientRect().top + window.scrollY;
    if (top <= line) section = name;
  });
  setNavActive(section);
}

function bindNavScrollSpy() {
  let lastRun = 0;
  let trailing = 0;
  const run = () => {
    clearTimeout(trailing);
    trailing = 0;
    lastRun = performance.now();
    updateNavFromScroll();
  };
  // Троттлинг по времени, а не по кадрам: в фоновой вкладке requestAnimationFrame
  // замирает, и флаг «кадр уже заказан» мог остаться включённым навсегда.
  const update = () => {
    const wait = 80 - (performance.now() - lastRun);
    if (wait <= 0) run();
    else if (!trailing) trailing = setTimeout(run, wait);
  };
  window.addEventListener("scroll", update, { passive: true });
  window.addEventListener("resize", update);
  window.addEventListener("pageshow", update);
  document.addEventListener("visibilitychange", () => {
    if (!document.hidden) run();
  });
  run();
}

/* ── Возврат со страницы фильма ──────────────────────
   Позицию экрана запоминаем в момент клика по карточке: адрес меняется
   через pushState, поэтому после перехода роутер видит уже новый путь и
   не знает, откуда пришли. Ключ — сам путь: home, trending, saved,
   collections/<id>, actor:<имя>. */
const viewScroll = new Map();
let pendingActorScroll = null;
let historyNav = false; // навигация кнопками браузера «назад/вперёд»

function viewKey() {
  const p = currentPath();
  if (p === PATHS.home) return "home";
  const key = p.replace(/^\/|\/$/g, "") || "home";
  // У страницы актёра имя живёт в query — без него ключи разных актёров склеятся.
  const actor = currentActorName();
  return actor ? `${key}:${actor}` : key;
}

function rememberViewScroll() {
  // Уходим с фильма на другой фильм — прежнюю позицию не перезаписываем.
  if (currentMovieId() !== null) return;
  viewScroll.set(viewKey(), window.scrollY);
}

function restoreViewScroll() {
  const key = viewKey();
  if (!viewScroll.has(key)) return false;
  const y = viewScroll.get(key);
  const actor = key.startsWith("actor");
  const peopleMissing = actor && !state.people;
  if (peopleMissing) pendingActorScroll = y;
  scrollToken++;
  window.scrollTo({ top: y, behavior: "instant" });
  updateNavActive();
  updateNavFromScroll();
  return true;
}

/* ── Анимация перехода между экранами ────────────────
   Главная → Каталог → Обзор листаются по вертикали (новый экран приезжает
   снизу, как при прокрутке), остальные экраны приезжают сбоку, подборки и
   избранное мягко проявляются. Рисуем через View Transitions: он снимает
   старый экран, даёт роутеру нарисовать новый и проигрывает анимацию.
   Шапка в style.css получает view-transition-name и остаётся на месте. */
const HOME_PATHS = [PATHS.home, PATHS.catalog, PATHS.nowPlaying];

function isSoftPath(path) {
  return (
    path === PATHS.collections ||
    path.startsWith(PATHS.collections) ||
    path === PATHS.saved ||
    path.startsWith(PATHS.actor) ||
    path === PATHS.trending ||
    path === PATHS.soon
  );
}

function navDirection(from, to) {
  if (!from || !to || from === to) return "";
  const fromHome = HOME_PATHS.indexOf(from);
  const toHome = HOME_PATHS.indexOf(to);
  // Главная → Каталог → Обзор и обратно «листаем» по вертикали.
  if (fromHome >= 0 && toHome >= 0) return toHome > fromHome ? "up" : "down";
  if (toHome >= 0) return toHome === 0 ? "down" : "up";
  // Подборки и избранное — не «сбоку», а мягким проявлением.
  if (isSoftPath(to)) return "fade";
  return "left";
}

let routeStarted = false;
let routeApplying = false;
let routePrevPath = currentPath();
let pendingSearchFocus = false;

function openCatalogSearch() {
  if (currentPath() !== PATHS.catalog) {
    pendingSearchFocus = true;
    goPath(PATHS.catalog);
    return;
  }
  el("search")?.focus();
  scrollTop(true);
}

/* Роутер: /film/{id}/ — страница фильма, /collections/ — список подборок,
   /collections/{id}/ — одна подборка, /catalog/ и /nowplaying/ — главная,
   прокрученная к нужной секции. */
function route() {
  // Вложенный вызов (например, goPath из самого роутера) — без новой анимации.
  if (routeApplying) return applyRoute();
  const from = routePrevPath;
  const to = currentPath();
  routePrevPath = to;
  const dir =
    routeStarted && !prefersReducedMotion() && typeof document.startViewTransition === "function"
      ? navDirection(from, to)
      : "";
  routeStarted = true;
  if (!dir) {
    applyRoute();
    return;
  }
  const root = document.documentElement;
  root.dataset.vt = dir;
  routeApplying = true;
  const done = () => {
    routeApplying = false;
    if (root.dataset.vt === dir) delete root.dataset.vt;
  };
  const transition = document.startViewTransition(() => applyRoute());
  transition.finished.then(done, done);
}

function applyRoute() {
  // Любая навигация роутера отменяет незавершённую плавную прокрутку.
  scrollToken++;
  const path = currentPath();
  if (path !== PATHS.catalog) pendingSearchFocus = false;
  // /?film=123 — ссылка «поделиться»: фильм открываем прямо на главной.
  const id = currentMovieId() ?? filmFromQuery();
  // Отложенные удаления из избранного применяем при уходе со страницы.
  // Переход в карточку фильма и возврат в само избранное — не выход.
  if (pendingFavoriteRemovals.size && id === null && path !== PATHS.saved) {
    flushPendingFavoriteRemovals();
  }
  const view = document.body.dataset.view;
  const wasMovie = view === "movie";
  const wasColl = view === "collections" || view === "collection";
  const wasRails = view === "rails";
  const wasSaved = view === "saved";
  const wasActor = view === "actor";
  const wasAny = wasMovie || wasColl || wasRails || wasSaved || wasActor;
  // «Назад»/«вперёд» браузера: возвращаемся туда же, где экран оставили.
  // Обычный переход по ссылке (pushState без popstate) — это новый экран.
  const returning = historyNav;
  historyNav = false;
  // /catalog/?actor=Имя — каталог актёра. Держим фильтр в адресе,
  // чтобы «Назад» из фильма возвращал именно к нему.
  if (path === PATHS.catalog) {
    const name = new URLSearchParams(location.search).get("actor") || "";
    if (name !== state.actor) {
      state.actor = name;
      if (state.movies.length) render();
    }
  }
  if (id !== null) {
    if (!wasAny) state.homeScroll = window.scrollY;
    if (wasColl) hideCollectionsPage();
    if (wasRails) hideRailsPage();
    if (wasSaved) hideSavedPage();
    if (wasActor) hideActorPage();
    renderMoviePage(id);
    return;
  }
  // Одна подборка: /collections/<id>/.
  const collId = currentCollectionId();
  if (collId) {
    if (!wasAny) state.homeScroll = window.scrollY;
    if (wasMovie) exitMoviePage();
    if (wasRails) hideRailsPage();
    if (wasSaved) hideSavedPage();
    if (wasActor) hideActorPage();
    if (view !== "collection" || state.collId !== collId) showCollectionPage(collId);
    if (returning) restoreViewScroll();
    return;
  }
  if (path === PATHS.collections) {
    if (!wasAny) state.homeScroll = window.scrollY;
    if (wasMovie) exitMoviePage();
    if (wasRails) hideRailsPage();
    if (wasSaved) hideSavedPage();
    if (wasActor) hideActorPage();
    if (view !== "collections" || !el("collectionsList")) showCollectionsPage();
    if (returning) restoreViewScroll();
    return;
  }
  if (path === PATHS.saved) {
    if (!wasAny) state.homeScroll = window.scrollY;
    if (wasMovie) exitMoviePage();
    if (wasColl) hideCollectionsPage();
    if (wasRails) hideRailsPage();
    if (wasActor) hideActorPage();
    if (view !== "saved") showSavedPage();
    if (returning) restoreViewScroll();
    return;
  }
  if (path === PATHS.actor) {
    const name = currentActorName();
    if (!name) {
      // /actor/ без имени — показываем главную.
      goPath(PATHS.home, { replace: true });
      return;
    }
    if (!wasAny) state.homeScroll = window.scrollY;
    if (wasMovie) exitMoviePage();
    if (wasColl) hideCollectionsPage();
    if (wasRails) hideRailsPage();
    if (wasSaved) hideSavedPage();
    if (view !== "actor" || state.actorName !== name) showActorPage(name);
    if (returning) restoreViewScroll();
    return;
  }
  if (path === PATHS.trending || path === PATHS.soon) {
    const mode = path === PATHS.trending ? "trending" : "soon";
    if (!wasAny) state.homeScroll = window.scrollY;
    if (wasMovie) exitMoviePage();
    if (wasColl) hideCollectionsPage();
    if (wasSaved) hideSavedPage();
    if (wasActor) hideActorPage();
    if (!wasRails || state.railsMode !== mode) showRailsPage(mode);
    if (returning) restoreViewScroll();
    return;
  }
  // возврат на главную или в каталог
  if (wasMovie) exitMoviePage();
  if (wasColl) hideCollectionsPage();
  if (wasRails) hideRailsPage();
  if (wasSaved) hideSavedPage();
  if (wasActor) hideActorPage();
  // /catalog/ — отдельный экран: на главной блоки каталога скрыты, здесь
  // скрыты блоки главной (см. style.css). Остальные пути — обычная главная.
  document.body.dataset.view = path === PATHS.catalog ? "catalog" : "";
  if (path === PATHS.catalog) {
    // На главной скрытая панель фильтров могла получить .is-out при прокрутке —
    // в каталоге её нужно вернуть, иначе фильтры остаются невидимыми до перезагрузки.
    document.getElementById("filterDrawer")?.classList.remove("is-out");
  }
  document.title = path === PATHS.catalog
    ? "Каталог фильмов — Что посмотреть?"
    : HOME_TITLE;
  if (wasAny) {
    updateNavActive();
    render();
  } else {
    updateNavActive();
  }
  // /nowplaying/ — главная с прокруткой к ленте «На слуху».
  const anchorId = path === PATHS.nowPlaying ? "nowPlaying" : "";
  if (anchorId) {
    const target = document.getElementById(anchorId);
    if (target) {
      // Возврат из фильма: остаёмся там, где был пользователь, а не у заголовка.
      if (returning && restoreViewScroll()) return;
      jumpTo(target);
      return;
    }
  }
  if (returning && restoreViewScroll()) return;
  // Прежнюю позицию в каталоге возвращаем только кнопкой «Назад».
  // Обычный переход по меню «Главная» должен открывать начало страницы.
  if (wasAny && returning && state.homeScroll) {
    window.scrollTo({ top: state.homeScroll, behavior: "instant" });
  } else {
    window.scrollTo({ top: 0, behavior: "instant" });
  }
  updateNavFromScroll();
  if (pendingSearchFocus && path === PATHS.catalog) {
    pendingSearchFocus = false;
    el("search")?.focus();
    el("search")?.scrollIntoView({ block: "center" });
  }
}

/* Кнопка «Назад» на отдельных страницах: один шаг истории.
   Раньше проверяли смену экрана (view), и переход фильм → похожий фильм
   сбрасывался на каталог. Теперь смотрим именно на адрес. */
function goBack() {
  const before = location.pathname + location.search;
  let moved = false;
  const onPop = () => {
    moved = true;
  };
  window.addEventListener("popstate", onPop, { once: true });
  history.back();
  setTimeout(() => {
    window.removeEventListener("popstate", onPop);
    // Шага назад нет (страницу открыли по прямой ссылке) — уходим на главную.
    if (!moved && location.pathname + location.search === before) {
      goPath(PATHS.home, { replace: true });
    }
  }, 600);
}

/* Клик внутри страницы фильма (и модалки-запаски): избранное, трейлер,
   актёр, похожий фильм. Кнопки «Назад» обрабатываются на документе. */
function bindMovieBodyActions(root) {
  root.addEventListener("click", (e) => {
    const fav = e.target.closest(".fav-btn");
    if (fav) {
      toggleFavorite(Number(fav.dataset.id));
      fav.classList.remove("is-pop");
      void fav.offsetWidth;
      fav.classList.add("is-pop");
      setTimeout(() => fav.classList.remove("is-pop"), 600);
      return;
    }
    const share = e.target.closest("[data-share]");
    if (share) {
      shareMovie(Number(share.dataset.share), share);
      return;
    }
    const infoBtn = e.target.closest(".info-trigger");
    if (infoBtn) {
      openMovieInfo(Number(infoBtn.dataset.info), infoBtn);
      return;
    }
    const trailer = e.target.closest(".trailer-btn");
    if (trailer) {
      if (root.querySelector(".trailer-wrap")) return;
      const vk = (trailer.dataset.trailerVk || "").trim();
      const rutube = (trailer.dataset.trailerRutube || "").trim();
      const youtube = (trailer.dataset.trailer || "").trim();
      if (!vk && !rutube && !youtube) return;
      // VK Видео — самый лёгкий плеер и меньше рекламы, затем Rutube,
      // YouTube оставляем последним резервом.
      const vkMatch = vk.match(/^(-?\d+)_(\d+)$/);
      let src = "";
      if (vkMatch) {
        src = `https://vk.com/video_ext.php?oid=${vkMatch[1]}&id=${vkMatch[2]}&hd=2`;
      } else if (rutube) {
        src = `https://rutube.ru/play/embed/${encodeURIComponent(rutube)}/?autoStart=true`;
      } else {
        src = `https://www.youtube.com/embed/${encodeURIComponent(youtube)}?autoplay=1`;
      }
      const art = root.querySelector(".hero-art") || root.querySelector(".hero-poster");
      const wrap = document.createElement("div");
      wrap.className = art ? "trailer-wrap" : "trailer-wrap trailer-standalone";
      wrap.innerHTML =
        `<iframe src="${escapeAttr(src)}" ` +
        `allow="autoplay; encrypted-media; fullscreen; picture-in-picture" title="Трейлер"></iframe>` +
        `<button type="button" class="trailer-close" aria-label="Закрыть трейлер" title="Закрыть трейлер">✕</button>`;
      if (art) {
        art.replaceWith(wrap);
      } else {
        // У фильма нет кадра — трейлер встаёт отдельным блоком перед заголовком.
        const head = root.querySelector(".movie-head");
        if (head) head.parentNode.insertBefore(wrap, head);
        else root.appendChild(wrap);
      }
      trailer.style.display = "none";
      state.trailerOpenId = Number(root.dataset.movieId) || null;
      const restore = () => {
        state.trailerOpenId = null;
        document.removeEventListener("keydown", onTrailerEsc);
        if (!wrap.isConnected) return;
        if (art) wrap.replaceWith(art);
        else wrap.remove();
        trailer.style.display = "";
      };
      const onTrailerEsc = (ev) => {
        if (ev.key === "Escape") restore();
      };
      document.addEventListener("keydown", onTrailerEsc);
      wrap.querySelector(".trailer-close").addEventListener("click", restore);
      return;
    }
    const actor = e.target.closest(".cast-card");
    if (actor) {
      // Актёр — отдельная страница, а не фильтр каталога.
      goPath(`${PATHS.actor}?name=${encodeURIComponent(actor.dataset.actor)}`);
      return;
    }
  });
}

function openRandom() {
  const list = filteredList();
  if (!list.length) return;
  openMovie(list[Math.floor(Math.random() * list.length)].id);
}

/* ── Запасные ссылки для картинок ──────────────────── */

function bindImageFallbacks(root) {
  root.addEventListener(
    "error",
    (e) => {
      const img = e.target;
      if (img.tagName !== "IMG") return;
      // data-fallback может содержать цепочку ссылок через |
      const chain = (img.dataset.fallback || "").split("|").filter(Boolean);
      if (chain.length) {
        if (chain.length > 1) img.dataset.fallback = chain.slice(1).join("|");
        else delete img.dataset.fallback;
        img.src = chain[0];
      } else {
        // Ни локального файла, ни резерва — общая заглушка вместо пустоты.
        // Флаг не даёт зациклить error, если и заглушка не загрузилась.
        if (!img.dataset.noPoster) {
          img.dataset.noPoster = "1";
          img.src = "icons/no-poster.svg";
          img.style.opacity = "1";
        }
      }
    },
    true
  );
}

/* ── События ───────────────────────────────────────── */

const SEARCH_HINTS = [
  "Найти фильм",
  "Найти актёра",
  "Что посмотреть вечером?",
  "Найти любимую классику",
];
let searchHintTimer = 0;
let searchHintIndex = 0;
let searchHintText = "";
let searchHintDeleting = false;

function stopSearchHint() {
  clearTimeout(searchHintTimer);
  searchHintTimer = 0;
}

function typeSearchHint() {
  const input = el("search");
  if (!input || input.value) return;
  const full = SEARCH_HINTS[searchHintIndex];
  if (searchHintDeleting) {
    searchHintText = full.slice(0, Math.max(0, searchHintText.length - 1));
    input.placeholder = searchHintText;
    if (!searchHintText) {
      searchHintDeleting = false;
      searchHintIndex = (searchHintIndex + 1) % SEARCH_HINTS.length;
      searchHintTimer = setTimeout(typeSearchHint, 320);
      return;
    }
    searchHintTimer = setTimeout(typeSearchHint, 32);
    return;
  }
  searchHintText = full.slice(0, searchHintText.length + 1);
  input.placeholder = searchHintText;
  if (searchHintText === full) {
    searchHintDeleting = true;
    searchHintTimer = setTimeout(typeSearchHint, 1500);
    return;
  }
  searchHintTimer = setTimeout(typeSearchHint, 62);
}

function startSearchHint() {
  stopSearchHint();
  const input = el("search");
  if (!input) return;
  if (prefersReducedMotion()) {
    input.placeholder = "Найти фильм или актёра...";
    return;
  }
  if (input.value) return;
  searchHintText = "";
  searchHintDeleting = false;
  searchHintIndex = 0;
  typeSearchHint();
}

/* ── Ленты «На слуху» и «Скоро в кино»: перетаскивание мышью ── */
function bindRailDrag() {
  let drag = null;
  let suppressClick = false;

  const stopDrag = () => {
    if (!drag) return;
    if (drag.active) {
      drag.rail.classList.remove("is-dragging");
      suppressClick = true;
      setTimeout(() => {
        suppressClick = false;
      }, 0);
    }
    drag = null;
  };

  document.addEventListener("mousedown", (e) => {
    if (e.button !== 0) return;
    const rail = e.target.closest(".rail");
    if (!rail) return;
    drag = {
      rail,
      startX: e.clientX,
      startLeft: rail.scrollLeft,
      active: false,
    };
    e.preventDefault();
  });

  window.addEventListener("mousemove", (e) => {
    if (!drag) return;
    const dx = e.clientX - drag.startX;
    if (!drag.active && Math.abs(dx) > 5) {
      drag.active = true;
      drag.rail.classList.add("is-dragging");
    }
    if (!drag.active) return;
    e.preventDefault();
    drag.rail.scrollLeft = drag.startLeft - dx;
  });

  window.addEventListener("mouseup", stopDrag);
  window.addEventListener("blur", stopDrag);

  // После перетаскивания клик по карточке не должен открывать фильм.
  document.addEventListener(
    "click",
    (e) => {
      if (!suppressClick || !e.target.closest(".rail")) return;
      e.preventDefault();
      e.stopPropagation();
    },
    true
  );

  document.addEventListener("dragstart", (e) => {
    if (e.target.closest(".rail")) e.preventDefault();
  });
}

function bindEvents() {
  bindRailDrag();
  bindImageFallbacks(el("grid"));
  bindImageFallbacks(el("savedGrid"));
  bindImageFallbacks(el("feature"));
  bindImageFallbacks(el("moviePage"));
  bindImageFallbacks(el("collectionsPage"));
  bindImageFallbacks(el("actorPage"));
  bindImageFallbacks(el("nowRow"));
  bindImageFallbacks(el("upRow"));

  // Позиция экрана до перехода вглубь (фильм, подборка). Ссылки обычные,
  // поэтому запоминаем её в фазе перехвата: к моменту смены адреса
  // старый экран уже не восстановить.
  document.addEventListener(
    "click",
    (e) => {
      if (e.target.closest('a[data-film-link], a[data-coll-link]')) rememberViewScroll();
    },
    true
  );

  // Поиск перерисовывает сетку на каждый символ — даём 150 мс на паузу.
  const renderSearch = debounce(render, 150);
  for (const id of ["search", "yearFrom", "yearTo", "ratingMin", "sortSelect"]) {
    const node = el(id);
    const handler = id === "search" ? renderSearch : render;
    node.addEventListener(node.tagName === "INPUT" ? "input" : "change", handler);
  }

  el("search").addEventListener("input", () => {
    const value = el("search").value;
    el("clearSearch").hidden = !value;
    if (value) stopSearchHint();
    else startSearchHint();
  });
  el("clearSearch").addEventListener("click", () => {
    el("search").value = "";
    el("clearSearch").hidden = true;
    state.actor = "";
    closeSearchSuggest();
    startSearchHint();
    render();
  });

  // Подсказки: фильмы и актёры по мере ввода.
  el("search").addEventListener("input", debounce(renderSearchSuggest, 110));
  el("search").addEventListener("focus", renderSearchSuggest);
  el("search").addEventListener("keydown", (e) => {
    const box = el("searchSuggest");
    if (!box || box.hidden) return;
    const items = [...box.querySelectorAll(".search-suggest-item")];
    if (!items.length) return;
    if (e.key === "ArrowDown" || e.key === "ArrowUp") {
      e.preventDefault();
      searchSuggestActive =
        (searchSuggestActive + (e.key === "ArrowDown" ? 1 : -1) + items.length) % items.length;
      items.forEach((it, i) => it.classList.toggle("is-active", i === searchSuggestActive));
      items[searchSuggestActive].scrollIntoView({ block: "nearest" });
    } else if (e.key === "Enter") {
      // Enter открывает выбранную подсказку, а если не выбрана — первую.
      e.preventDefault();
      (items[searchSuggestActive] || items[0]).click();
    } else if (e.key === "Escape") {
      closeSearchSuggest();
    }
  });
  el("searchSuggest").addEventListener("mousedown", (e) => e.preventDefault());
  el("searchSuggest").addEventListener("click", (e) => {
    const film = e.target.closest("[data-film]");
    const actor = e.target.closest("[data-actor]");
    if (film) {
      closeSearchSuggest();
      openMovie(Number(film.dataset.film));
    } else if (actor) {
      closeSearchSuggest();
      goPath(`${PATHS.actor}?name=${encodeURIComponent(actor.dataset.actor)}`);
    }
  });
  document.addEventListener("click", (e) => {
    if (!e.target.closest(".searchbox")) closeSearchSuggest();
  });
  // Прокрутка уводит поле под шапку — подсказки в этот момент закрываем.
  window.addEventListener("scroll", closeSearchSuggest, { passive: true });
  startSearchHint();

  el("randomBtn").addEventListener("click", openRandom);

  for (const [selId, btnId] of [["yearFrom", "yearFromPick"], ["yearTo", "yearToPick"]]) {
    const sel = el(selId);
    const btn = el(btnId);
    if (!sel || !btn) continue;
    btn.addEventListener("click", (e) => {
      e.stopPropagation();
      openYearPicker(sel, btn);
    });
    sel.addEventListener("change", () => syncYearPick(sel));
  }
  document.addEventListener("click", (e) => {
    if (!e.target.closest(".yearfield") && !e.target.closest("#yearPopover")) closeYearPicker();
  });
  document.addEventListener("keydown", (e) => {
    if (e.key === "Escape") closeYearPicker();
  });
  window.addEventListener("resize", closeYearPicker);
  // Фокус на кнопке иногда сам прокручивает страницу — закрываем список
  // только от явного скролла колесом/пальцем, а не от любого scroll.
  window.addEventListener("wheel", (e) => {
    if (!e.target.closest("#yearPopover")) closeYearPicker();
  }, { passive: true });
  window.addEventListener("touchmove", (e) => {
    if (!e.target.closest("#yearPopover")) closeYearPicker();
  }, { passive: true });

  const savedTabs = el("savedTabs");
  if (savedTabs) {
    savedTabs.addEventListener("click", (e) => {
      const tab = e.target.closest("[data-saved-tab]");
      if (!tab) return;
      state.savedTab = tab.dataset.savedTab === "watched" ? "watched" : "want";
      renderSaved();
    });
  }

  const pendingUndo = el("savedPendingUndo");
  if (pendingUndo) pendingUndo.addEventListener("click", cancelPendingFavoriteRemovals);

  const savedSort = el("savedSort");
  if (savedSort) {
    savedSort.value = state.savedSort;
    savedSort.addEventListener("change", () => {
      state.savedSort = savedSort.value === "added_asc" ? "added_asc" : "added_desc";
      saveSavedPref(SAVED_SORT_KEY, state.savedSort);
      renderSaved();
    });
  }

  el("genreSearch").addEventListener("input", renderGenreChips);
  el("genreToggle").addEventListener("click", () => {
    if (el("genrePopover").hidden) openGenrePopover();
    else closeGenrePopover();
  });
  el("genreClear").addEventListener("click", clearGenres);

  el("countrySearch").addEventListener("input", () => {
    state.countryQuery = el("countrySearch").value;
    renderCountryChips();
  });
  el("countryChips").addEventListener("click", (e) => {
    const option = e.target.closest(".country-option");
    if (option) cycleCountry(option.dataset.country);
  });
  el("countryToggle").addEventListener("click", () => {
    if (el("countryPopover").hidden) openCountryPopover();
    else closeCountryPopover();
  });
  // Колесо внутри списка стран не должно листать страницу на краях списка.
  el("countryChips").addEventListener(
    "wheel",
    (e) => {
      const grid = e.currentTarget;
      const atTop = grid.scrollTop <= 0 && e.deltaY < 0;
      const atBottom = grid.scrollTop + grid.clientHeight >= grid.scrollHeight - 1 && e.deltaY > 0;
      if (atTop || atBottom) e.preventDefault();
    },
    { passive: false }
  );
  el("countryClear").addEventListener("click", clearCountries);
  document.addEventListener("click", (e) => {
    if (!e.target.closest("#countryDropdown") && !e.target.closest("#countryPopover")) closeCountryPopover();
    if (!e.target.closest("#genreDropdown") && !e.target.closest("#genrePopover")) closeGenrePopover();
  });
  document.addEventListener("keydown", (e) => {
    if (e.key === "Escape") {
      closeCountryPopover();
      closeGenrePopover();
    }
  });

  const filterDrawer = el("filterDrawer");
  const filterBackdrop = el("filterBackdrop");
  const filterClose = el("filterClose");
  const desktopFilters = window.matchMedia("(min-width: 1840px)");
  let filterReturnFocus = null;

  const openFilters = () => {
    if (!filterDrawer || !filterDrawer.hidden || desktopFilters.matches) return;
    filterReturnFocus = el("filterToggle");
    filterDrawer.hidden = false;
    filterBackdrop.hidden = false;
    document.documentElement.classList.add("filters-open");
    document.body.classList.add("filters-open");
    el("filterToggle").setAttribute("aria-expanded", "true");
    filterDrawer.focus();
  };

  const closeFilters = () => {
    if (!filterDrawer || filterDrawer.hidden || desktopFilters.matches) return;
    closeYearPicker();
    closeCountryPopover();
    closeGenrePopover();
    filterDrawer.hidden = true;
    filterBackdrop.hidden = true;
    document.documentElement.classList.remove("filters-open");
    document.body.classList.remove("filters-open");
    el("filterToggle").setAttribute("aria-expanded", "false");
    if (filterReturnFocus && typeof filterReturnFocus.focus === "function") {
      filterReturnFocus.focus();
    }
    filterReturnFocus = null;
  };

  // На десктопе панель фильтров стоит слева от сетки постоянно. На узком
  // экране это прежний выдвижной ящик: прячем панель и открываем по кнопке.
  const syncFilterPanelMode = () => {
    if (!filterDrawer) return;
    filterDrawer.hidden = !desktopFilters.matches;
    if (filterBackdrop) filterBackdrop.hidden = true;
    document.documentElement.classList.remove("filters-open");
    document.body.classList.remove("filters-open");
    el("filterToggle").setAttribute("aria-expanded", "false");
    filterReturnFocus = null;
  };
  syncFilterPanelMode();
  desktopFilters.addEventListener("change", syncFilterPanelMode);

  el("filterToggle").addEventListener("click", () => {
    if (filterDrawer.hidden) openFilters();
    else closeFilters();
  });
  filterClose?.addEventListener("click", closeFilters);
  filterBackdrop?.addEventListener("click", closeFilters);
  el("filterApply")?.addEventListener("click", closeFilters);
  document.addEventListener("keydown", (e) => {
    if (e.key !== "Escape") return;
    if (!el("yearPopover").hidden || !el("countryPopover").hidden || !el("genrePopover").hidden) return;
    closeFilters();
  }, true);

  const statusChips = el("statusChips");
  if (statusChips) {
    statusChips.addEventListener("click", (e) => {
      const seg = e.target.closest(".seg");
      if (!seg) return;
      statusChips.querySelectorAll(".seg").forEach((b) => b.classList.toggle("is-active", b === seg));
      state.status = seg.dataset.status || "";
      render();
    });
  }

  const ratingChips = el("ratingChips");
  if (ratingChips) {
    ratingChips.addEventListener("click", (e) => {
      const seg = e.target.closest(".seg");
      if (!seg) return;
      ratingChips.querySelectorAll(".seg").forEach((b) => b.classList.toggle("is-active", b === seg));
      el("ratingMin").value = seg.dataset.rating || "";
      render();
    });
  }

  el("resetBtn").addEventListener("click", resetAllFilters);
  el("toolbarReset").addEventListener("click", resetAllFilters);

  el("topSearch").addEventListener("click", openCatalogSearch);
  el("homeSearch")?.addEventListener("click", openCatalogSearch);

  // Поиск из статической шапки ведёт на /catalog/#search, а старые ссылки
  // могут содержать ?focus=search. Ставим курсор в поле, не меняя адрес:
  // history.replaceState здесь Google трактует как редирект страницы.
  if (location.hash === "#search" || new URLSearchParams(location.search).get("focus") === "search") {
    pendingSearchFocus = true;
  }

  // Плавные переходы по верхнему меню и нижнему таббару. Если открыт
  // отдельный экран, сначала закрываем его и уже потом едем к секции.
  // Переходы по верхнему меню и нижнему таббару: адрес меняем сами через
  // pushState, экран рисует роутер. Если уже на месте — просто прокручиваем.
  document.addEventListener("click", (e) => {
    const link = e.target.closest("a[data-nav]");
    if (!link || e.defaultPrevented) return;
    if (e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) return;
    const href = link.getAttribute("href");
    if (!href || !href.startsWith("/")) return;
    e.preventDefault();
    const target = normPath(href);
    if (target === currentPath()) {
      const anchorId = target === PATHS.catalog ? "catalog" : target === PATHS.nowPlaying ? "nowPlaying" : "";
      const node = anchorId ? document.getElementById(anchorId) : null;
      if (node) jumpTo(node, true);
      else scrollTop(true);
      return;
    }
    goPath(href);
  });

  // Меню: переходы по путям обрабатывает роутер (route после pushState)
  // Клик по карточке / сердечку / фич-блоку (делегирование на документе,
  // работает и для каталога, и для «Твоего списка»)
  document.addEventListener("click", (e) => {
    const back = e.target.closest("#movieBack, #collBack, #railsBack, #savedBack, #actorBack");
    if (back) {
      goBack();
      return;
    }
    const heart = e.target.closest(".heart");
    if (heart) {
      e.stopPropagation();
      const heartId = Number(heart.dataset.id);
      if (state.savedTab === "want" && heart.closest("#savedGrid")) {
        togglePendingFavoriteRemoval(heartId);
        return;
      }
      toggleFavorite(heartId);
      heart.classList.remove("is-pop");
      void heart.offsetWidth;
      heart.classList.add("is-pop");
      setTimeout(() => heart.classList.remove("is-pop"), 600);
      return;
    }
    const watch = e.target.closest("[data-watch]");
    if (watch) {
      e.preventDefault();
      toggleWatched(Number(watch.dataset.watch));
      return;
    }
    const featOpen = e.target.closest("#feature [data-open]");
    if (featOpen) {
      openMovie(Number(featOpen.dataset.open));
      return;
    }
    const featHeart = e.target.closest("#feature [data-heart]");
    if (featHeart) {
      toggleFavorite(Number(featHeart.dataset.heart));
      return;
    }
    // «Поделиться» на странице подборки: копируем короткий адрес с русским доменом.
    const shareColl = e.target.closest("[data-share-coll]");
    if (shareColl) {
      shareLink(collectionUrl(shareColl.dataset.shareColl), shareColl);
      return;
    }
    // Карточки ведут на настоящую страницу /film/{id}/ (для поисковиков),
    // но вживую открываем тот же фильм внутри приложения, без перезагрузки.
    // Подборки так же: настоящая страница в ссылке, экран приложения по клику.
    const collLink = e.target.closest("a[data-coll-link]");
    if (collLink && !e.defaultPrevented) {
      e.preventDefault();
      goPath(`${PATHS.collections}${encodeURIComponent(collLink.dataset.collLink)}/`);
      return;
    }
    const filmLink = e.target.closest("a[data-film-link]");
    if (filmLink && !e.defaultPrevented) {
      const fid = Number(filmLink.dataset.filmLink);
      // Данные ещё не загрузились — отпускаем ссылку на настоящую страницу.
      if (fid && movieById(fid)) {
        e.preventDefault();
        openMovie(fid);
      }
    }
  });

  bindMovieBodyActions(el("moviePage"));
  bindImageFallbacks(el("moviePage"));
  bindSync();

  // Поворот телефона/ресайз меняет размер батча каталога.
  // Пересчитываем на каждое событие, но перерисовываем только если
  // порог 650px реально пересечён.
  const syncPageSize = debounce(() => {
    const next = pageSize();
    if (next === PAGE_SIZE) return;
    PAGE_SIZE = next;
    state.limit = PAGE_SIZE;
    if (state.movies.length) render();
  }, 150);
  window.addEventListener("resize", syncPageSize, { passive: true });
  window.addEventListener("orientationchange", syncPageSize, { passive: true });

  // Бесконечная прокрутка
  const observer = new IntersectionObserver((entries) => {
    if (entries[0].isIntersecting) renderMore();
  }, { rootMargin: "600px" });
  observer.observe(el("sentinel"));

  bindNavScrollSpy();
}

/* ── Старт ─────────────────────────────────────────── */

document.addEventListener("DOMContentLoaded", () => {
  // Прокрутку восстанавливаем сами (см. route): иначе браузер при переходе
  // на главную возвращает старую позицию и кидает в середину каталога.
  if ("scrollRestoration" in history) history.scrollRestoration = "manual";
  // Скелетоны нужны только если в HTML нет статической выдачи: она уже
  // отрисована генератором и не должна мигать при загрузке данных.
  const initialGrid = el("grid");
  if (initialGrid && !initialGrid.querySelector(".movie")) {
    initialGrid.innerHTML = Array.from({ length: 12 }, () => '<div class="skeleton"></div>').join("");
  }
  ensureFavoriteTimestamps();
  ensureWatchedTimestamps();
  pruneWatched();
  bindEvents();
  initArchetypeEntry();
  // «Назад»/«Вперёд» браузера помечаем: роутеру нужно вернуть позицию экрана,
  // а не открыть его сверху. Слушатель должен стоять до обработки очереди.
  window.addEventListener("popstate", () => {
    historyNav = true;
  });
  // popstate приходит и от кнопок браузера, и от нашего goBack — ставим
  // route в очередь на ближайший тик и схлопываем дубли.
  let routeQueued = false;
  const queueRoute = () => {
    if (routeQueued) return;
    routeQueued = true;
    setTimeout(() => {
      routeQueued = false;
      route();
    }, 0);
  };
  window.addEventListener("popstate", queueRoute);
  migrateLegacyHash();
  route();
  loadData();
});

/* Мини-окно с предложением приложения: общий код в promo.js. */
(() => {
  if (document.querySelector("script[data-app-promo]")) return;
  const script = document.createElement("script");
  script.src = "/promo.js?v=3";
  script.defer = true;
  script.dataset.appPromo = "";
  document.head.appendChild(script);
})();
