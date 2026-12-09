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
