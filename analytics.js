(function () {
  "use strict";

  var COUNTER = 114238596;
  var NOTICE_KEY = "metrika-notice";
  var loaded = false;

  function loadMetrika() {
    if (loaded) return;
    loaded = true;
    (function (m, e, t, r, i, k, a) {
      m[i] = m[i] || function () { (m[i].a = m[i].a || []).push(arguments); };
      m[i].l = 1 * new Date();
      for (var j = 0; j < document.scripts.length; j++) {
        if (document.scripts[j].src === r) return;
      }
      k = e.createElement(t);
      a = e.getElementsByTagName(t)[0];
      k.async = 1;
      k.src = r;
      a.parentNode.insertBefore(k, a);
    })(window, document, "script", "https://mc.yandex.ru/metrika/tag.js?id=" + COUNTER, "ym");

    window.ym(COUNTER, "init", {
      ssr: true,
      webvisor: false,
      clickmap: true,
      ecommerce: "dataLayer",
      referrer: document.referrer,
      url: location.href,
      accurateTrackBounce: true,
      trackLinks: true
    });
  }

  function noticeSeen() {
    try { return localStorage.getItem(NOTICE_KEY) === "ok"; } catch (e) { return false; }
  }

  function markNoticeSeen() {
    try { localStorage.setItem(NOTICE_KEY, "ok"); } catch (e) {}
  }

  function showNotice() {
    if (document.getElementById("consent")) return;

    var style = document.createElement("style");
    style.textContent = [
      ".ym-consent{position:fixed;z-index:60;left:16px;right:16px;bottom:16px;max-width:720px;margin:0 auto;background:#11161f;border:1px solid #303949;border-radius:12px;padding:16px 18px;box-shadow:0 12px 40px #000a;display:flex;gap:16px;align-items:center;justify-content:space-between;flex-wrap:wrap;font-family:Manrope,Arial,sans-serif}",
      ".ym-consent p{margin:0;font-size:12px;line-height:1.5;color:#aab3c0;max-width:480px}",
      ".ym-consent a{color:#7fa0ff}",
      ".ym-consent-actions{display:flex;gap:8px;flex-wrap:wrap}",
      ".ym-consent button{border-radius:7px;padding:9px 13px;font:700 12px Montserrat,Arial,sans-serif;cursor:pointer;background:#2f6bff;border:1px solid #2f6bff;color:#fff}",
      "@media(max-width:650px){.ym-consent{bottom:70px}}"
    ].join("");
    document.head.appendChild(style);

    var box = document.createElement("div");
    box.id = "consent";
    box.className = "ym-consent";
    box.innerHTML =
      '<p>Сайт использует файлы cookie и Яндекс.Метрику для сбора обезличенной статистики посещений. ' +
      'Продолжая пользоваться сайтом, вы соглашаетесь с <a href="/privacy.html">политикой конфиденциальности</a>.</p>' +
      '<div class="ym-consent-actions"><button id="consentOk" type="button">Понятно</button></div>';
    document.body.appendChild(box);

    document.getElementById("consentOk").addEventListener("click", function () {
      markNoticeSeen();
      box.remove();
    });
  }

  loadMetrika();

  if (!noticeSeen()) {
    if (document.readyState === "loading") {
      document.addEventListener("DOMContentLoaded", showNotice);
    } else {
      showNotice();
    }
  }
})();
