/* Переходы между страницами для статических документов (film/<id>/, collections/…).

   Главная меняет экраны без перезагрузки (этим занимается app.js), а страница
   фильма, подборки и разделы — отдельные документы: браузер грузит новый HTML.
   Чтобы смена выглядела так же, направление считаем в момент клика, запоминаем
   в sessionStorage на pagehide (он бывает только при настоящем уходе со
   страницы) и на новом документе вешаем класс nav-in-* — анимацию рисует
   style.css: «вниз/вверх» для каталога и обзора, «вбок» и «проявление» для
   остальных экранов. */
(() => {
  "use strict";
  const KEY = "navfx:dir";
  const HOME = ["/", "/catalog/", "/nowplaying/"];
  const withSlash = (path) => (path.endsWith("/") ? path : `${path}/`);
  const isSoft = (path) =>
    path === "/collections/" ||
    path.startsWith("/collections/") ||
    path === "/saved/" ||
    path.startsWith("/actor/") ||
    path === "/trending/" ||
    path === "/soon/";

  const direction = (from, to) => {
    if (!from || !to || from === to) return "";
    const fromHome = HOME.indexOf(from);
    const toHome = HOME.indexOf(to);
    // Главная → Каталог → Обзор и обратно листаются по вертикали.
    if (fromHome >= 0 && toHome >= 0) return toHome > fromHome ? "up" : "down";
    if (toHome >= 0) return toHome === 0 ? "down" : "up";
    // Подборки и избранное — не «сбоку», а мягким проявлением.
    if (isSoft(to)) return "fade";
    return "left";
  };

  let pending = "";
  let pendingAt = 0;

  document.addEventListener(
    "click",
    (event) => {
      if (event.defaultPrevented || event.button !== 0) return;
      if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
      const link = event.target.closest("a[href]");
      if (!link || link.hasAttribute("download")) return;
      if (link.target && link.target !== "_self") return;
      let url;
      try {
        url = new URL(link.getAttribute("href"), location.origin);
      } catch {
        return;
      }
      if (url.origin !== location.origin) return;
      pending = direction(withSlash(location.pathname), withSlash(url.pathname));
      pendingAt = Date.now();
    },
    true
  );

  // pagehide бывает только при настоящем уходе со страницы (в том числе
  // с уходом в bfcache — тогда event.persisted = true, но направление всё
  // равно нужно). Если клик обработал app.js без перезагрузки, pagehide
  // не случится. Метка времени отсекает старые клики (например, перед F5).
  window.addEventListener("pagehide", () => {
    if (!pending || Date.now() - pendingAt > 2000) return;
    try {
      sessionStorage.setItem(KEY, JSON.stringify({ dir: pending, at: Date.now() }));
    } catch {}
    pending = "";
  });

  // Возврат «назад» из bfcache: страница не перезагружается, поэтому
  // сохранённое направление убираем, чтобы оно не сработало позже.
  window.addEventListener("pageshow", (event) => {
    if (!event.persisted) return;
    try {
      sessionStorage.removeItem(KEY);
    } catch {}
  });

  const apply = () => {
    let dir = "";
    try {
      const raw = sessionStorage.getItem(KEY) || "";
      sessionStorage.removeItem(KEY);
      const saved = JSON.parse(raw);
      if (saved && Date.now() - Number(saved.at || 0) < 5000) dir = String(saved.dir || "");
    } catch {}
    if (!dir) return;
    const root = document.documentElement;
    const cls = `nav-in-${dir}`;
    root.classList.add(cls);
    setTimeout(() => root.classList.remove(cls), 500);
  };

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", apply);
  } else {
    apply();
  }
})();
