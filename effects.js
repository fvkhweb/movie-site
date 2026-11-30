(() => {
  "use strict";

  const $ = (sel, root = document) => root.querySelector(sel);
  const $$ = (sel, root = document) => Array.from(root.querySelectorAll(sel));
  const clamp = (v, a, b) => Math.min(b, Math.max(a, v));
  const reduceMotion = window.matchMedia("(prefers-reduced-motion: reduce)").matches;

  let bar = null;
  let headerEl = null;
  let marqueeTrack = null;
  let marqueeHalf = 0;
  let marqueeX = 0;
  let lastY = window.scrollY;
  let lastT = 0;
  let introImg = null;
  let collBound = false;
  let collFrame = 0;

  const marqueeGroup = () => `
    <div class="eff-marquee-group">
      <span>СМОТРИ</span><span class="dot">·</span>
      <span>ВЫБИРАЙ</span><span class="dot">·</span>
      <span>СОХРАНЯЙ</span><span class="dot">·</span>
      <span>СМОТРИ</span><span class="dot">·</span>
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
    node.innerHTML = `<div class="eff-marquee-track">${marqueeGroup()}${marqueeGroup()}</div>`;
    anchor.parentNode.insertBefore(node, anchor);
    marqueeTrack = $(".eff-marquee-track", node);
    measureMarquee();
  }

  function measureMarquee() {
    if (!marqueeTrack) return;
    marqueeHalf = marqueeTrack.scrollWidth / 2;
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

  function observeFeature() {
    const feature = document.getElementById("feature");
    if (feature) {
      new MutationObserver(updateIntroBg).observe(feature, {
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
    window.addEventListener("load", updateIntroBg, { once: true });
    setTimeout(updateIntroBg, 300);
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
    if (!target || target.dataset.src === source) return;

    target.dataset.src = source;
    const apply = () => {
      layers.forEach((img) => img.classList.toggle("is-on", img === target));
    };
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

    if (!reduceMotion && headerEl) {
      if (y > 140 && y > lastY + 3) headerEl.classList.add("eff-head-hidden");
      else if (y < 90 || y < lastY - 4) headerEl.classList.remove("eff-head-hidden");
    }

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
    headerEl = document.querySelector("header");
    injectProgress();
    injectMarquee();
    injectIntroBg();
    observeFeature();
    observeCollections();
    window.addEventListener("resize", measureMarquee, { passive: true });
    if (document.fonts && document.fonts.ready) document.fonts.ready.then(measureMarquee).catch(() => {});
    requestAnimationFrame(frame);
  }

  if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", init, { once: true });
  else init();
})();
