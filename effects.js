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
  let introImg = null;
  let collBound = false;
  let collFrame = 0;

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
    const anchor = catalog || feature;
    if (!anchor || $(".eff-marquee")) return;
    const node = document.createElement("div");
    node.className = "eff-marquee";
    node.setAttribute("aria-hidden", "true");
    node.innerHTML = `<div class="eff-marquee-track">${marqueeGroup()}${marqueeGroup()}${marqueeGroup()}</div>`;
    anchor.parentNode.insertBefore(node, anchor);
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

  function injectIntroBg() {
    const intro = $(".intro");
    if (!intro) return;
    let bg = $(".intro-bg", intro);
    if (!bg) {
      bg = document.createElement("div");
      bg.className = "intro-bg";
      bg.setAttribute("aria-hidden", "true");
      const img = document.createElement("img");
      img.alt = "";
      bg.appendChild(img);
      intro.prepend(bg);
    }
    introImg = $("img", bg);
    introImg.addEventListener("error", () => {
      const chain = (introImg.dataset.fallback || "").split("|").filter(Boolean);
      const current = introImg.getAttribute("src");
      const index = chain.indexOf(current);
      const next = chain[index + 1] || chain[0];
      if (next && next !== current) introImg.src = next;
    });
    updateIntroBg();
  }

  function updateIntroBg() {
    if (!introImg) return;
    const feature = $("#feature .feature-art img");
    const poster = $("#grid .movie .poster img");
    const source = (feature && feature.getAttribute("src")) || (poster && poster.getAttribute("src"));
    if (!source || introImg.getAttribute("src") === source) return;
    introImg.src = source;
    introImg.dataset.fallback = (feature && feature.dataset.fallback) || (poster && poster.dataset.fallback) || "";
  }

  function highResBackdrop(movie) {
    if (!movie) return "";
    if (movie.backdrop) {
      const proxy = typeof PROXY_IMG !== "undefined" ? PROXY_IMG : "https://wsrv.nl/?url=";
      return `${proxy}image.tmdb.org/t/p/original${movie.backdrop}&w=2560&output=webp&q=80`;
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
    const match = location.hash.match(/^#movie\/(\d+)/);
    if (!match || typeof movieById !== "function") return;
    const movie = movieById(Number(match[1]));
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
      updateIntroBg();
    };
    if (feature) {
      new MutationObserver(onChange).observe(feature, {
        childList: true,
        subtree: true,
        attributes: true,
        attributeFilter: ["src"]
      });
    }
    const grid = document.getElementById("grid");
    if (grid) {
      new MutationObserver(updateIntroBg).observe(grid, { childList: true, subtree: true });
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
    window.addEventListener("hashchange", () => setTimeout(upgradeMovieHero, 300));
    setTimeout(upgradeMovieHero, 300);
  }

  function previewMarkup() {
    return `<div class="coll-preview-frame">
      <img class="coll-layer is-on" alt="">
      <img class="coll-layer" alt="">
      <div class="coll-preview-shade"></div>
      <div class="coll-preview-caption"><span class="coll-preview-meta">COLLECTION</span><b class="coll-preview-title"></b></div>
      <span class="coll-preview-count"></span>
    </div>`;
  }

  function observeCollections() {
    const page = document.getElementById("collectionsPage");
    if (!page) return;
    new MutationObserver(() => {
      if (collFrame) return;
      collFrame = requestAnimationFrame(() => {
        collFrame = 0;
        enhanceCollections();
      });
    }).observe(page, { childList: true, subtree: true });
  }

  function enhanceCollections() {
    const page = document.getElementById("collectionsPage");
    if (!page || page.hidden) return;
    const list = document.getElementById("collectionsList");
    if (!list) return;
    const tiles = $$(".coll-tile", list);
    if (!tiles.length) {
      const old = $(".coll-preview", page);
      if (old) old.style.display = "none";
      return;
    }

    let layout = $(".eff-coll-layout", page);
    if (!layout) {
      layout = document.createElement("div");
      layout.className = "eff-coll-layout";
      list.parentNode.insertBefore(layout, list);
      layout.appendChild(list);
    }

    let preview = $(".coll-preview", layout);
    if (!preview) {
      preview = document.createElement("aside");
      preview.className = "coll-preview";
      preview.setAttribute("aria-hidden", "true");
      preview.innerHTML = previewMarkup();
      layout.appendChild(preview);
    }
    preview.style.display = "";

    if (!collBound) {
      page.addEventListener("mouseover", onCollectionHover);
      page.addEventListener("focusin", onCollectionHover);
      collBound = true;
    }

    if (!tiles.some((tile) => tile.classList.contains("is-active"))) activateTile(tiles[0]);
  }

  function onCollectionHover(e) {
    const page = document.getElementById("collectionsPage");
    const tile = e.target.closest(".coll-tile");
    if (!page || !tile || !page.contains(tile)) return;
    activateTile(tile);
  }

  function activateTile(tile) {
    if (!tile || tile.classList.contains("is-active")) return;
    const tiles = $$("#collectionsList .coll-tile");
    tiles.forEach((item) => item.classList.toggle("is-active", item === tile));

    const preview = $("#collectionsPage .coll-preview");
    if (!preview) return;
    const title = $(".coll-tile-title", tile);
    const meta = $(".coll-tile-meta", tile);
    const count = $(".coll-cover-count", tile);

    const titleNode = $(".coll-preview-title", preview);
    const metaNode = $(".coll-preview-meta", preview);
    const countNode = $(".coll-preview-count", preview);
    if (titleNode) titleNode.textContent = title ? title.textContent.trim() : "";
    if (metaNode) metaNode.textContent = `COLLECTION · ${meta ? meta.textContent.trim() : ""}`;
    if (countNode) countNode.textContent = count ? count.textContent.trim() : "";

    const fallbackNode = tile.querySelector(".coll-cover img");
    const fallback = fallbackNode ? fallbackNode.currentSrc || fallbackNode.src : "";
    const shown = preview.querySelector(".coll-layer.is-on");
    if (shown && !shown.getAttribute("src") && fallback) shown.src = fallback;
    setPreviewImage(preview, collectionBackdrop(tile), fallback);
  }

  function collectionBackdrop(tile) {
    if (typeof state !== "undefined" && state && Array.isArray(state.collections) && typeof movieById === "function") {
      const href = tile.getAttribute("href") || "";
      const id = decodeURIComponent(href.replace(/^#collections\//, ""));
      const collection = state.collections.find((item) => item.id === id);
      if (collection) {
        const list = collection.items.map(movieById).filter(Boolean);
        const movie = list.find((item) => item.backdrop) || list[0];
        if (movie && movie.backdrop) {
          const proxy = typeof PROXY_IMG !== "undefined" ? PROXY_IMG : "https://wsrv.nl/?url=";
          return `${proxy}image.tmdb.org/t/p/w1280${movie.backdrop}`;
        }
      }
    }
    return "";
  }

  function setPreviewImage(preview, source, fallback) {
    const layers = $$(".coll-layer", preview);
    if (!layers.length || !source) return;
    const current = layers.find((img) => img.classList.contains("is-on"));
    const target = layers.find((img) => img !== current) || layers[0];
    if (!target) return;
    const apply = () => {
      layers.forEach((img) => img.classList.toggle("is-on", img === target));
    };
    if (target.getAttribute("src") === source) {
      apply();
      return;
    }
    target.onload = apply;
    target.onerror = () => {
      if (fallback && target.getAttribute("src") !== fallback) target.src = fallback;
    };
    target.src = source;
    if (target.complete) apply();
  }

  function frame(now) {
    const y = window.scrollY;
    const vh = window.innerHeight;
    const max = Math.max(1, document.documentElement.scrollHeight - vh);

    if (bar) bar.style.transform = `scaleX(${clamp(y / max, 0, 1)})`;

    if (!reduceMotion) {
      const ib = $(".intro-bg img");
      if (ib) {
        const p = clamp(y / Math.max(1, vh), 0, 1);
        ib.style.setProperty("--introY", `${(p * 54).toFixed(1)}px`);
      }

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
    observeCollections();
    observeMoviePage();
    window.addEventListener("resize", measureMarquee, { passive: true });
    if (document.fonts && document.fonts.ready) document.fonts.ready.then(measureMarquee).catch(() => {});
    requestAnimationFrame(frame);
  }

  if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", init, { once: true });
  else init();
})();
