/* Новогодняя тема — тонкий слой поверх сайта (см. newyear.css).
   Ничего не грузит: ни картинок, ни canvas, ни покадрового JS.
   Снежинки — фиксированное число элементов с CSS-анимацией transform.

   Включение:
   - автоматически с 1 декабря по 14 января;
   - вручную кнопкой-снежинкой в шапке (выбор запоминается);
   - для показа вне сезона: ?newyear=1, выключить: ?newyear=0. */
(() => {
  "use strict";

  const KEY = "newyear";
  const root = document.documentElement;
  const reduceMotion = window.matchMedia("(prefers-reduced-motion: reduce)");

  const now = new Date();
  const inSeason = now.getMonth() === 11 || (now.getMonth() === 0 && now.getDate() <= 14);
  const holidayYear = now.getMonth() === 11 ? now.getFullYear() + 1 : now.getFullYear();

  let stored = null;
  try { stored = localStorage.getItem(KEY); } catch (e) {}

  const param = new URLSearchParams(location.search).get("newyear");
  let enabled = param === "1" ? true
    : param === "0" ? false
    : stored ? stored === "on"
    : inSeason;

  const FLAKE_COLORS = ["#ffd27a", "#9ecbff", "#fff3d6", "#ff9d8a"];

  const flakeCount = () => {
    if (reduceMotion.matches) return 0;
    const mem = navigator.deviceMemory || 4;
    const cores = navigator.hardwareConcurrency || 4;
    if (mem <= 2 || cores <= 4) return 18;
    return window.innerWidth <= 768 ? 26 : 44;
  };

  function snowflakeSVG(cls) {
    return `<svg class="${cls}" viewBox="0 0 24 24" fill="none" stroke="currentColor"
      stroke-width="1.7" stroke-linecap="round" aria-hidden="true">
      <path d="M12 2v20M3.5 7l17 10M20.5 7l-17 10"/>
      <path d="M12 2l-2.2 2.6M12 2l2.2 2.6M12 22l-2.2-2.6M12 22l2.2-2.6"/>
    </svg>`;
  }

  /* ---------- Снег ---------- */
  function mountSnow() {
    if (document.querySelector(".ny-sky")) return;
    const count = flakeCount();
    if (!count) return;

    const sky = document.createElement("div");
    sky.className = "ny-sky";
    sky.dataset.ny = "";
    sky.setAttribute("aria-hidden", "true");

    let html = "";
    for (let i = 0; i < count; i++) {
      const size = (Math.random() * 2.4 + 1.4).toFixed(2);
      const dur = (Math.random() * 15 + 11).toFixed(1);
      const delay = (-Math.random() * dur).toFixed(1);
      const drift = (Math.random() * 100 - 50).toFixed(0);
      const op = (Math.random() * 0.45 + 0.35).toFixed(2);
      const left = (Math.random() * 100).toFixed(2);
      html += `<i style="left:${left}%;width:${size}px;height:${size}px;--dur:${dur}s;--delay:${delay}s;--drift:${drift}px;--op:${op}"></i>`;
    }
    sky.innerHTML = html;
    document.body.appendChild(sky);
  }

  /* ---------- Гирлянда ---------- */
  function mountGarland() {
    const header = document.querySelector("header");
    if (!header || header.querySelector(".ny-garland")) return;

    const N = 12;
    let path = "M0 4";
    let bulbs = "";
    for (let i = 0; i < N; i++) {
      const x0 = (i / N) * 1000;
      const x1 = ((i + 1) / N) * 1000;
      path += ` Q${((x0 + x1) / 2).toFixed(1)} 40 ${x1.toFixed(1)} 4`;
      const color = FLAKE_COLORS[i % FLAKE_COLORS.length];
      bulbs += `<i class="ny-bulb" style="left:${(((i + 0.5) / N) * 100).toFixed(2)}%;--c:${color};--d:${(-i * 0.37).toFixed(2)}s"></i>`;
    }

    const garland = document.createElement("div");
    garland.className = "ny-garland";
    garland.dataset.ny = "";
    garland.setAttribute("aria-hidden", "true");
    garland.innerHTML = `<svg viewBox="0 0 1000 26" preserveAspectRatio="none"><path d="${path}"/></svg>${bulbs}`;
    header.appendChild(garland);
  }

  /* ---------- Поздравление и снежинка у логотипа ---------- */
  function mountGreeting() {
    const intro = document.querySelector(".intro > div");
    if (intro && !intro.querySelector(".ny-greet")) {
      const greet = document.createElement("div");
      greet.className = "ny-greet";
      greet.dataset.ny = "";
      greet.innerHTML =
        `${snowflakeSVG("")}<span>С Новым годом · <em>${holidayYear}</em></span>${snowflakeSVG("")}`;
      intro.insertBefore(greet, intro.firstChild);
    }

    const brand = document.querySelector(".brand");
    if (brand && !brand.querySelector(".ny-brand")) {
      const flake = document.createElement("span");
      flake.className = "ny-brand";
      flake.dataset.ny = "";
      flake.innerHTML = snowflakeSVG("");
      brand.appendChild(flake);
    }
  }

  /* ---------- Кнопка включения/выключения ---------- */
  function mountToggle() {
    const nav = document.querySelector(".navright");
    if (!nav || nav.querySelector(".ny-toggle")) return;

    const btn = document.createElement("button");
    btn.className = "iconbtn ny-toggle";
    btn.id = "nyToggle";
    btn.type = "button";
    btn.title = "Новогоднее оформление";
    btn.setAttribute("aria-label", "Новогоднее оформление");
    btn.setAttribute("aria-pressed", enabled ? "true" : "false");
    btn.innerHTML = snowflakeSVG("");
    btn.addEventListener("click", () => {
      enabled = !enabled;
      try { localStorage.setItem(KEY, enabled ? "on" : "off"); } catch (e) {}
      apply();
    });
    nav.insertBefore(btn, nav.firstChild);
  }

  /* ---------- Применение состояния ---------- */
  function apply() {
    root.classList.toggle("ny-on", enabled);
    const btn = document.getElementById("nyToggle");
    if (btn) btn.setAttribute("aria-pressed", enabled ? "true" : "false");

    if (!enabled) {
      document.querySelectorAll("[data-ny]").forEach((el) => { el.hidden = true; });
      return;
    }

    document.querySelectorAll("[data-ny]").forEach((el) => { el.hidden = false; });
    mountSnow();
    mountGarland();
    mountGreeting();
  }

  function watchTab() {
    const sync = () => root.classList.toggle("ny-paused", document.hidden);
    document.addEventListener("visibilitychange", sync);
    sync();
  }

  function init() {
    // Вне сезона без ручного включения не показываем ни тему, ни кнопку.
    if (enabled || inSeason) {
      mountToggle();
      apply();
    }
    watchTab();

    // Состав снега зависит от ширины экрана — пересобираем только при смене режима.
    let compact = window.innerWidth <= 768;
    let t = 0;
    window.addEventListener("resize", () => {
      const next = window.innerWidth <= 768;
      if (next === compact) return;
      compact = next;
      clearTimeout(t);
      t = setTimeout(() => {
        if (!enabled) return;
        const old = document.querySelector(".ny-sky");
        if (old) old.remove();
        mountSnow();
      }, 250);
    }, { passive: true });

    if (reduceMotion.addEventListener) {
      reduceMotion.addEventListener("change", () => {
        const old = document.querySelector(".ny-sky");
        if (old) old.remove();
        if (enabled) mountSnow();
      });
    }
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", init, { once: true });
  } else {
    init();
  }
})();
