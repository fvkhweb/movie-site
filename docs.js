(function () {
  "use strict";

  var back = document.getElementById("back");
  if (!back) return;

  back.addEventListener("click", function () {
    // Возврат туда, откуда пришли. Если истории нет — на главную.
    if (window.history.length > 1) {
      window.history.back();
    } else {
      window.location.href = "/";
    }
  });
})();
