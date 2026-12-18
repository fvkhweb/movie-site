(() => {
  "use strict";

  const $ = (sel, root = document) => root.querySelector(sel);
  const $$ = (sel, root = document) => Array.from(root.querySelectorAll(sel));
  const clamp = (v, a, b) => Math.min(b, Math.max(a, v));
  const reduceMotion = window.matchMedia("(prefers-reduced-motion: reduce)").matches;

  let bar = null;
  let marqueeTrack = null;
  let marqueeHalf = 0;
  let marqueeX = 0;
  let lastY = window.scrollY;
  let lastT = 0;

  const MARQUEE_WORDS = ["ИЩИ", "ВЫБИРАЙ", "СМОТРИ", "СОХРАНЯЙ", "ДЕЛИСЬ"];
  const marqueeGroup = () => `
    <div class="eff-marquee-group">
      ${MARQUEE_WORDS.map((w) => `<span>${w}</span><span class="dot">·</span>`).join("")}
    </div>`;

  function injectProgress() {
    if ($(".eff-progress")) return;
    const node = document.createElement("div");
    node.className = "eff-progress";
    node.setAttribute("aria-hidden", "true");
    node.innerHTML = "<i></i>";
    document.body.appendChild(node);
    bar = node.firstElementChild;
  }

  function injectMarquee() {
    const catalog = document.getElementById("catalog");
    const feature = document.getElementById("feature");
    const onCatalog = document.body.dataset.view === "catalog" && catalog;
    if (!catalog && !feature) return;
    if ($(".eff-marquee")) return;
    const node = document.createElement("div");
    node.className = "eff-marquee";
    node.setAttribute("aria-hidden", "true");
    node.innerHTML = `<div class="eff-marquee-track">${marqueeGroup()}${marqueeGroup()}${marqueeGroup()}</div>`;
    if (onCatalog) {
      // В каталоге бегущая полоса над строкой поиска и сортировки.
      const tools = $(".catalog-tools");
      if (tools) tools.parentNode.insertBefore(node, tools);
      else catalog.parentNode.insertBefore(node, catalog);
    } else if (feature) {
      // На главной — под блоком «Выбор редакции».
      feature.insertAdjacentElement("afterend", node);
    } else {
      catalog.parentNode.insertBefore(node, catalog);
    }
    marqueeTrack = $(".eff-marquee-track", node);
    measureMarquee();
  }

  function measureMarquee() {
    if (!marqueeTrack) return;
    const first = marqueeTrack.children[0];
    const second = marqueeTrack.children[1];
    if (!first || !second) return;
    const width = second.offsetLeft - first.offsetLeft;
    if (!width) return;
    marqueeHalf = width;
    // После смены шрифта ширина группы меняется — держим сдвиг в её пределах,
    // иначе на стыке появляется пустота и слова «исчезают».
    if (marqueeX) {
      marqueeX = -((-marqueeX) % width);
      marqueeTrack.style.transform = `translate3d(${marqueeX.toFixed(1)}px,0,0)`;
    }
  }

  function highResBackdrop(movie) {
    if (!movie) return "";
    if (movie.backdrop) {
      const proxy = typeof PROXY_IMG !== "undefined" ? PROXY_IMG : "https://wsrv.nl/?url=";
      return `${proxy}image.tmdb.org/t/p/original${movie.backdrop}&w=1280&output=webp&q=80`;
    }
    if (movie.frame && typeof kpFrameSources === "function") {
      const kp = kpFrameSources(movie.frame);
      if (kp && kp.orig) return kp.orig;
    }
    return "";
  }

  function featuredId() {
    const button = document.querySelector("#feature [data-open]");
    return button ? Number(button.dataset.open) : 0;
  }

  function upgradeFeatureImage() {
    const img = document.querySelector("#feature .feature-art img");
    if (!img) return;
    const id = featuredId();
    if (!id || typeof movieById !== "function") return;
    const movie = movieById(id);
    const hi = highResBackdrop(movie);
    if (!hi || img.getAttribute("src") === hi) return;
    const chain = [img.getAttribute("src"), ...(img.dataset.fallback || "").split("|")].filter(Boolean);
    img.dataset.fallback = [...new Set(chain)].join("|");
    img.src = hi;
  }

  function upgradeMovieHero() {
    const page = document.getElementById("moviePage");
    if (!page || page.hidden) return;
    const art = page.querySelector(".hero-art");
    if (!art) return;
    // id берём из data-атрибута страницы: адрес теперь без «#».
    const movieId = Number(page.dataset.movieId);
    if (!movieId || typeof movieById !== "function") return;
    const movie = movieById(movieId);
    const hi = highResBackdrop(movie);
    if (!hi || art.getAttribute("src") === hi) return;
    if (art.dataset.hiLoading === hi) return;
    art.dataset.hiLoading = hi;
    const pre = new Image();
    pre.onload = () => {
      art.dataset.hiLoading = "";
      if (!art.isConnected) return;
      art.src = hi;
      art.hidden = false;
    };
    pre.onerror = () => {
      art.dataset.hiLoading = "";
    };
    pre.src = hi;
  }

  function observeFeature() {
    const feature = document.getElementById("feature");
    const onChange = () => {
      upgradeFeatureImage();
    };
    if (feature) {
      new MutationObserver(onChange).observe(feature, {
        childList: true,
        subtree: true,
        attributes: true,
        attributeFilter: ["src"]
      });
    }
    window.addEventListener("load", onChange, { once: true });
    setTimeout(onChange, 300);
  }

  function observeMoviePage() {
    const page = document.getElementById("moviePage");
    if (!page) return;
    new MutationObserver(upgradeMovieHero).observe(page, {
      childList: true,
      subtree: true,
      attributes: true,
      attributeFilter: ["src"]
    });
    window.addEventListener("popstate", () => setTimeout(upgradeMovieHero, 300));
    setTimeout(upgradeMovieHero, 300);
  }

  function frame(now) {
    const y = window.scrollY;
    const vh = window.innerHeight;
    const max = Math.max(1, document.documentElement.scrollHeight - vh);

    if (bar) bar.style.transform = `scaleX(${clamp(y / max, 0, 1)})`;

    if (!reduceMotion) {
      const feature = document.getElementById("feature");
      const featureImg = feature && $(".feature-art img", feature);
      if (feature && featureImg && !feature.hidden) {
        const rect = feature.getBoundingClientRect();
        if (rect.bottom > 0 && rect.top < vh) {
          const p = clamp((vh - rect.top) / Math.max(1, vh + rect.height), 0, 1);
          featureImg.style.setProperty("--featureY", `${((p - 0.5) * 22).toFixed(1)}px`);
        }
      }

      if (marqueeTrack) {
        const dt = Math.min(50, now - (lastT || now));
        lastT = now;
        marqueeX -= 0.05 * dt + Math.min(2, Math.abs(y - lastY)) * 0.5;
        if (!marqueeHalf) measureMarquee();
        if (marqueeHalf > 0 && -marqueeX >= marqueeHalf) marqueeX += marqueeHalf;
        marqueeTrack.style.transform = `translate3d(${marqueeX.toFixed(1)}px,0,0)`;
      }
    }

    lastY = y;
    requestAnimationFrame(frame);
  }

  function init() {
    injectProgress();
    injectMarquee();
    observeFeature();
    observeMoviePage();
    window.addEventListener("resize", measureMarquee, { passive: true });
    if (document.fonts && document.fonts.ready) document.fonts.ready.then(measureMarquee).catch(() => {});
    requestAnimationFrame(frame);
  }

  if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", init, { once: true });
  else init();
})();
