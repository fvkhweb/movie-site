/* Мини-окно «Есть приложение»: новому посетителю через 30 секунд после
   загрузки страницы предлагает скачать Android-приложение.

   Подключается из app.js (главная и разделы) и film.js (страницы фильмов,
   подборок и другие статические страницы), поэтому код живёт в одном месте.
   ?promo в адресе — показать сразу и не запоминать (удобно для проверки).

   Если правишь promo.js или promo.css — подними ?v= в загрузчиках
   (app.js, film.js), чтобы браузеры не взяли старую версию из кэша. */

(() => {
  const KEY = "appPromoSeen";
  const DELAY = 30000;
  const STYLE_ID = "appPromoStyle";
  const CSS_HREF = "/promo.css?v=1";

  if (window.__appPromoLoaded) return;
  window.__appPromoLoaded = true;
  if (location.pathname.startsWith("/download/")) return;

  const forced = new URLSearchParams(location.search).has("promo");
  const seen = () => {
    try {
      return localStorage.getItem(KEY) === "1";
    } catch {
      return false;
    }
  };
  if (!forced && seen()) return;

  // Стили грузим сразу, чтобы окно появилось уже оформленным.
  if (!document.getElementById(STYLE_ID)) {
    const link = document.createElement("link");
    link.id = STYLE_ID;
    link.rel = "stylesheet";
    link.href = CSS_HREF;
    document.head.appendChild(link);
  }

  const markup = `
    <button class="app-promo-close" type="button" aria-label="Закрыть">
      <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><path d="m6 6 12 12M18 6 6 18"/></svg>
    </button>
    <img class="app-promo-icon" src="/icons/icon-192.png" alt="" width="46" height="46">
    <div class="app-promo-body">
      <p class="app-promo-kicker">Есть приложение</p>
      <h2 class="app-promo-title" id="appPromoTitle">«Что посмотреть?» в кармане</h2>
      <p class="app-promo-text" id="appPromoText">Весь каталог, трейлеры и избранное с синхронизацией. Android 8.0+, бесплатно.</p>
      <div class="app-promo-actions">
        <a class="app-promo-get" href="/download/">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 3v11m0 0 4-4m-4 4-4-4"/><path d="M4 16v3a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-3"/></svg>
          Скачать приложение
        </a>
        <button class="app-promo-later" type="button">Позже</button>
      </div>
    </div>`;

  let shown = false;
  let box = null;

  // Баннер cookie живёт там же внизу экрана: пока его не закрыли, окно не
  // показываем, иначе одно перекрывает другое (и кнопку «Принять» не нажать).
  // Элемент ищем каждый раз: promo.js может выполниться раньше, чем браузер
  // дочитает страницу до баннера.
  const consentBox = () => document.getElementById("consent");
  const consentOpen = () => {
    const node = consentBox();
    return !!node && !node.hidden;
  };

  const hide = () => {
    if (!box) return;
    const node = box;
    box = null;
    node.classList.remove("is-open");
    document.removeEventListener("keydown", onKey);
    setTimeout(() => node.remove(), 260);
  };

  const onKey = (event) => {
    if (event.key === "Escape") hide();
  };

  const onConsent = () => {
    if (consentOpen()) return;
    consentBox().removeEventListener("click", onConsent);
    show();
  };

  const show = () => {
    if (shown) return;
    if (document.hidden) {
      document.addEventListener("visibilitychange", onVisible);
      return;
    }
    if (consentOpen()) {
      consentBox().addEventListener("click", onConsent);
      return;
    }
    shown = true;
    if (!forced) {
      try {
        localStorage.setItem(KEY, "1");
      } catch {}
    }
    box = document.createElement("aside");
    box.id = "appPromo";
    box.className = "app-promo";
    box.setAttribute("role", "dialog");
    box.setAttribute("aria-modal", "false");
    box.setAttribute("aria-labelledby", "appPromoTitle");
    box.setAttribute("aria-describedby", "appPromoText");
    box.innerHTML = markup;
    document.body.appendChild(box);
    requestAnimationFrame(() => box && box.classList.add("is-open"));
    box.querySelector(".app-promo-close").addEventListener("click", hide);
    box.querySelector(".app-promo-later").addEventListener("click", hide);
    document.addEventListener("keydown", onKey);
  };

  const onVisible = () => {
    if (document.hidden) return;
    document.removeEventListener("visibilitychange", onVisible);
    show();
  };

  const start = () => setTimeout(show, forced ? 0 : DELAY);
  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", start, { once: true });
  } else {
    start();
  }
})();
