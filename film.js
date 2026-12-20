/* Кнопка «Поделиться» на статической странице фильма:
   копирует адрес страницы, без хешей и параметров. */
(() => {
  const button = document.querySelector("[data-share-link]");
  if (!button) return;

  button.addEventListener("click", () => {
    // Адрес берём из разметки: там читаемый домен, а location.origin даёт punycode.
    const url = button.getAttribute("data-share-link") || location.origin + location.pathname;
    const label = button.textContent;
    const done = () => {
      button.textContent = "Ссылка скопирована";
      setTimeout(() => {
        button.textContent = label;
      }, 2000);
    };

    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(url).then(done, () => window.prompt("Скопируйте ссылку:", url));
      return;
    }

    const field = document.createElement("textarea");
    field.value = url;
    field.setAttribute("readonly", "");
    field.style.position = "fixed";
    field.style.opacity = "0";
    document.body.appendChild(field);
    field.select();
    let copied = false;
    try {
      copied = document.execCommand("copy");
    } catch {}
    field.remove();
    if (copied) done();
    else window.prompt("Скопируйте ссылку:", url);
  });
})();

/* Избранное на статической странице: тот же ключ localStorage, что у app.js.
   Нужен, чтобы прямой заход на страницу фильма вёл себя как экран в каталоге. */
(() => {
  const KEY = "favorites";
  const WATCHED_KEY = "favorites.watched";
  const MAP_KEY = "favorites.map";
  const WATCHED_PREFIX = "w:";

  const readIds = () => {
    try {
      const raw = localStorage.getItem(KEY);
      if (!raw) return [];
      const value = JSON.parse(raw);
      if (!Array.isArray(value)) return [];
      const ids = [];
      for (const item of value) {
        const rawId = item && typeof item === "object" ? item.id : item;
        const id = Number(rawId);
        if (rawId != null && rawId !== "" && Number.isFinite(id) && !ids.includes(id)) ids.push(id);
      }
      return ids;
    } catch {
      return [];
    }
  };

  const writeIds = (ids) => {
    try {
      localStorage.setItem(KEY, JSON.stringify(ids));
    } catch {}
  };

  const readWatched = () => {
    try {
      const raw = localStorage.getItem(WATCHED_KEY);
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
  };

  const writeWatched = (ids) => {
    try {
      localStorage.setItem(WATCHED_KEY, JSON.stringify([...ids]));
    } catch {}
  };

  const readMap = () => {
    try {
      const parsed = JSON.parse(localStorage.getItem(MAP_KEY) || "null");
      if (parsed && parsed.m && typeof parsed.m === "object") return parsed.m;
    } catch {}
    const map = {};
    for (const id of readIds()) map[id] = [0, 1];
    for (const id of readWatched()) {
      if (!Array.isArray(map[id])) map[id] = [0, 1];
      map[`${WATCHED_PREFIX}${id}`] = [0, 1];
    }
    return map;
  };

  const writeMap = (map) => {
    try {
      localStorage.setItem(MAP_KEY, JSON.stringify({ v: 1, m: map }));
    } catch {}
  };

  const wantIds = (ids = readIds(), watched = readWatched()) =>
    ids.filter((id) => !watched.has(id));

  const paintCount = () => {
    const badge = document.getElementById("favCount");
    if (badge) badge.textContent = `${wantIds().length} В ИЗБРАННОМ`;
  };

  const button = document.querySelector("[data-fav]");
  if (button) {
    const id = Number(button.dataset.fav);
    const paint = () => {
      const active = wantIds().includes(id);
      button.classList.toggle("active", active);
      button.setAttribute("aria-pressed", String(active));
      button.title = active ? "Убрать из избранного" : "В избранное";
      button.setAttribute("aria-label", button.title);
      const label = button.querySelector("span");
      if (label) label.textContent = active ? "В избранном" : "В избранное";
    };
    button.addEventListener("click", () => {
      const ids = readIds();
      const watched = readWatched();
      const map = readMap();
      const now = Date.now();
      const wasWant = ids.includes(id) && !watched.has(id);
      if (!wasWant) {
        if (!ids.includes(id)) ids.push(id);
        const wasWatched = watched.delete(id);
        if (wasWatched || (Array.isArray(map[`${WATCHED_PREFIX}${id}`]) && Number(map[`${WATCHED_PREFIX}${id}`][1]) === 1)) {
          map[`${WATCHED_PREFIX}${id}`] = [now, 0];
        }
        map[id] = [now, 1];
        try {
          if (typeof window.ym === "function") window.ym(114238596, "reachGoal", "add_to_favorites");
        } catch {}
      } else {
        const index = ids.indexOf(id);
        if (index !== -1) ids.splice(index, 1);
        watched.delete(id);
        map[id] = [now, 0];
        map[`${WATCHED_PREFIX}${id}`] = [now, 0];
      }
      writeIds(ids);
      writeWatched(watched);
      writeMap(map);
      paint();
      paintCount();
    });
    paint();
  }
  paintCount();

  // Резервные адреса у картинок (шапка, постеры). Событие error не всплывает,
  // поэтому ловим его в фазе перехвата.
  document.addEventListener(
    "error",
    (event) => {
      const img = event.target;
      if (!img || img.tagName !== "IMG") return;
      const chain = (img.dataset.fallback || "").split("|").filter(Boolean);
      if (chain.length) {
        if (chain.length > 1) img.dataset.fallback = chain.slice(1).join("|");
        else delete img.dataset.fallback;
        img.src = chain[0];
        return;
      }
      // У шапки нет заглушки: пусть останется градиент, а не битая картинка.
      if (!img.dataset.noPoster && !img.classList.contains("hero-art")) {
        img.dataset.noPoster = "1";
        img.src = "/icons/no-poster.svg";
      }
    },
    true
  );
})();

/* Кнопка «Бюджет и сборы» на статической странице фильма: окно «О фильме». */
(() => {
  const button = document.querySelector("[data-info-open]");
  const modal = document.getElementById("movieInfoModal");
  if (!button || !modal) return;
  const dialog = modal.querySelector(".info-dialog");
  const closeBtn = modal.querySelector(".info-close");

  const close = () => {
    modal.hidden = true;
    document.documentElement.classList.remove("info-open");
    document.body.classList.remove("info-open");
    document.removeEventListener("keydown", onKey);
    button.focus();
  };
  const onKey = (event) => {
    if (event.key === "Escape") {
      close();
      return;
    }
    if (event.key !== "Tab" || !dialog) return;
    const items = Array.from(
      dialog.querySelectorAll(
        'button, [href], input, select, textarea, [tabindex]:not([tabindex="-1"])'
      )
    ).filter((node) => !node.disabled && node.offsetParent !== null);
    if (!items.length) return;
    const first = items[0];
    const last = items[items.length - 1];
    if (event.shiftKey && document.activeElement === first) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && document.activeElement === last) {
      event.preventDefault();
      first.focus();
    }
  };
  button.addEventListener("click", () => {
    modal.hidden = false;
    document.documentElement.classList.add("info-open");
    document.body.classList.add("info-open");
    document.addEventListener("keydown", onKey);
    closeBtn?.focus();
  });
  modal.addEventListener("click", (event) => {
    if (event.target === modal) close();
  });
  closeBtn?.addEventListener("click", close);
})();

/* Трейлер на статической странице фильма: в каталоге он открывается поверх
   кадра, поэтому здесь повторяем то же поведение. Ссылка остаётся рабочей
   без JS — тогда ролик откроется на внешнем сайте. */
(() => {
  const button = document.querySelector("[data-trailer]");
  if (!button) return;

  const vk = (button.dataset.trailerVk || "").trim();
  const rutube = (button.dataset.trailerRutube || "").trim();
  const youtube = (button.dataset.trailer || "").trim();
  if (!vk && !rutube && !youtube) return;

  button.addEventListener("click", (event) => {
    event.preventDefault();
    if (document.querySelector(".trailer-wrap")) return;

    // VK Видео — самый лёгкий плеер и меньше рекламы, затем Rutube,
    // YouTube оставляем последним резервом.
    const vkMatch = vk.match(/^(-?\d+)_(\d+)$/);
    let src = "";
    if (vkMatch) {
      src = `https://vk.com/video_ext.php?oid=${encodeURIComponent(vkMatch[1])}&id=${encodeURIComponent(vkMatch[2])}&hd=2`;
    } else if (rutube) {
      src = `https://rutube.ru/play/embed/${encodeURIComponent(rutube)}/?autoStart=true`;
    } else {
      src = `https://www.youtube.com/embed/${encodeURIComponent(youtube)}?autoplay=1`;
    }

    const art = document.querySelector(".hero-art");
    const wrap = document.createElement("div");
    wrap.className = art ? "trailer-wrap" : "trailer-wrap trailer-standalone";
    wrap.innerHTML =
      `<iframe src="${src.replace(/&/g, "&amp;").replace(/"/g, "&quot;")}" ` +
      `allow="autoplay; encrypted-media; fullscreen; picture-in-picture" title="Трейлер"></iframe>` +
      `<button type="button" class="trailer-close" aria-label="Закрыть трейлер" title="Закрыть трейлер">✕</button>`;

    if (art) {
      art.replaceWith(wrap);
    } else {
      const head = document.querySelector(".movie-head");
      if (head) head.parentNode.insertBefore(wrap, head);
      else document.querySelector(".film-main").appendChild(wrap);
    }
    button.style.display = "none";

    const restore = () => {
      document.removeEventListener("keydown", onEscape);
      if (!wrap.isConnected) return;
      if (art) wrap.replaceWith(art);
      else wrap.remove();
      button.style.display = "";
    };
    const onEscape = (ev) => {
      if (ev.key === "Escape") restore();
    };
    document.addEventListener("keydown", onEscape);
    wrap.querySelector(".trailer-close").addEventListener("click", restore);
  });
})();

/* Мини-окно с предложением приложения: общий код в promo.js. */
(() => {
  if (document.querySelector("script[data-app-promo]")) return;
  const script = document.createElement("script");
  script.src = "/promo.js?v=3";
  script.defer = true;
  script.dataset.appPromo = "";
  document.head.appendChild(script);
})();
