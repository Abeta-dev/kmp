(function () {
  "use strict";

  var root = document.documentElement;
  var liveStatus = document.getElementById("liveStatus");
  var themeMeta = document.getElementById("themeColorMeta");
  var themeToggle = document.getElementById("themeToggle");

  function announce(message) {
    if (!liveStatus) return;
    liveStatus.textContent = "";
    window.requestAnimationFrame(function () {
      liveStatus.textContent = message;
    });
  }

  function isDarkActive() {
    var explicit = root.getAttribute("data-theme");
    if (explicit === "dark") return true;
    if (explicit === "light") return false;
    return Boolean(window.matchMedia && window.matchMedia("(prefers-color-scheme: dark)").matches);
  }

  function syncThemeUI() {
    var dark = isDarkActive();
    if (themeMeta) themeMeta.setAttribute("content", dark ? "#080c14" : "#f8fafc");
    if (themeToggle) {
      themeToggle.setAttribute("aria-pressed", dark ? "true" : "false");
      themeToggle.setAttribute("aria-label", dark ? "Switch to light theme" : "Switch to dark theme");
    }
  }

  syncThemeUI();

  if (themeToggle) {
    themeToggle.addEventListener("click", function () {
      var next = isDarkActive() ? "light" : "dark";
      root.setAttribute("data-theme", next);
      try { localStorage.setItem("abeta-portal-theme", next); } catch (_) {}
      syncThemeUI();
      announce("Switched to " + next + " theme.");
    });
  }

  if (window.matchMedia) {
    var darkQuery = window.matchMedia("(prefers-color-scheme: dark)");
    if (typeof darkQuery.addEventListener === "function") darkQuery.addEventListener("change", syncThemeUI);
  }

  // Mobile navigation menu
  var mobileBtn = document.getElementById("mobileMenuBtn");
  var mobileNav = document.getElementById("mobileNav");

  function closeMobileMenu(restoreFocus) {
    if (!mobileBtn || !mobileNav) return;
    mobileBtn.setAttribute("aria-expanded", "false");
    mobileBtn.setAttribute("aria-label", "Open navigation menu");
    mobileNav.hidden = true;
    if (restoreFocus) mobileBtn.focus();
  }

  if (mobileBtn && mobileNav) {
    mobileBtn.addEventListener("click", function () {
      var open = mobileBtn.getAttribute("aria-expanded") !== "true";
      mobileBtn.setAttribute("aria-expanded", open ? "true" : "false");
      mobileBtn.setAttribute("aria-label", open ? "Close navigation menu" : "Open navigation menu");
      mobileNav.hidden = !open;
    });

    mobileNav.querySelectorAll("a").forEach(function (link) {
      link.addEventListener("click", function () { closeMobileMenu(false); });
    });

    document.addEventListener("keydown", function (event) {
      if (event.key === "Escape" && !mobileNav.hidden) closeMobileMenu(true);
    });
  }

  // WAI-ARIA APG Tabs (roving tabindex + ArrowLeft/ArrowRight/Home/End)
  var tabs = Array.prototype.slice.call(document.querySelectorAll('[role="tab"]'));
  var panels = Array.prototype.slice.call(document.querySelectorAll('[role="tabpanel"]'));

  function activateTab(selectedTab, moveFocus) {
    var targetId = selectedTab.getAttribute("aria-controls");
    tabs.forEach(function (tab) {
      var active = tab === selectedTab;
      tab.setAttribute("aria-selected", active ? "true" : "false");
      tab.setAttribute("tabindex", active ? "0" : "-1");
    });
    panels.forEach(function (panel) { panel.hidden = panel.id !== targetId; });
    if (moveFocus) selectedTab.focus();
  }

  tabs.forEach(function (tab, index) {
    tab.addEventListener("click", function () { activateTab(tab, false); });
    tab.addEventListener("keydown", function (event) {
      var nextIndex = null;
      if (event.key === "ArrowRight") nextIndex = (index + 1) % tabs.length;
      else if (event.key === "ArrowLeft") nextIndex = (index - 1 + tabs.length) % tabs.length;
      else if (event.key === "Home") nextIndex = 0;
      else if (event.key === "End") nextIndex = tabs.length - 1;
      if (nextIndex !== null) {
        event.preventDefault();
        activateTab(tabs[nextIndex], true);
      }
    });
  });

  // Honest Clipboard Copy (async Clipboard -> textarea execCommand -> range selection recovery)
  function copyViaTextarea(text) {
    var area = document.createElement("textarea");
    area.value = text;
    area.setAttribute("readonly", "");
    area.style.cssText = "position:fixed;opacity:0;pointer-events:none;";
    document.body.appendChild(area);
    area.select();
    var ok = false;
    try { ok = document.execCommand("copy"); } catch (_) { ok = false; }
    document.body.removeChild(area);
    return ok;
  }

  function selectCodeBlock(el) {
    if (!window.getSelection || !document.createRange) return;
    var range = document.createRange();
    range.selectNodeContents(el);
    var selection = window.getSelection();
    if (!selection) return;
    selection.removeAllRanges();
    selection.addRange(range);
  }

  function setCopyFeedback(btn, state, text, announcement) {
    var label = btn.querySelector(".copy-label") || btn;
    btn.classList.remove("copied", "copy-error");
    if (state) btn.classList.add(state);
    label.textContent = text;
    announce(announcement);
    window.clearTimeout(btn._resetTimer);
    btn._resetTimer = window.setTimeout(function () {
      btn.classList.remove("copied", "copy-error");
      label.textContent = "Copy";
    }, 2200);
  }

  document.querySelectorAll("[data-copy-target]").forEach(function (btn) {
    btn.addEventListener("click", function () {
      var codeEl = document.getElementById(btn.getAttribute("data-copy-target"));
      if (!codeEl) return;
      var text = codeEl.textContent || "";

      function onSuccess() {
        setCopyFeedback(btn, "copied", "Copied!", "Code snippet copied to clipboard.");
      }

      function onFailure() {
        if (copyViaTextarea(text)) {
          onSuccess();
        } else {
          selectCodeBlock(codeEl);
          setCopyFeedback(btn, "copy-error", "Press Cmd/Ctrl+C", "Automatic copy unavailable. Code selected; press Command or Control C to copy.");
        }
      }

      if (navigator.clipboard && typeof navigator.clipboard.writeText === "function") {
        navigator.clipboard.writeText(text).then(onSuccess, onFailure);
      } else {
        onFailure();
      }
    });
  });

  // Accessible Lightbox Dialog (dynamic img on open, error state, focus restoration)
  var dialog = document.getElementById("lightbox");
  var dialogBody = document.getElementById("lightboxBody");
  var dialogTitle = document.getElementById("lightboxTitle");
  var dialogClose = document.getElementById("lightboxClose");
  var dialogError = document.getElementById("lightboxError");
  var lastFocusedTrigger = null;

  function clearLightboxImage() {
    if (!dialogBody) return;
    var existing = dialogBody.querySelector("img");
    if (existing) existing.remove();
    if (dialogError) dialogError.hidden = true;
  }

  if (dialog && dialogBody && typeof dialog.showModal === "function") {
    document.querySelectorAll(".zoom-trigger[data-zoom-src]").forEach(function (trigger) {
      trigger.addEventListener("click", function () {
        var src = trigger.getAttribute("data-zoom-src");
        var title = trigger.getAttribute("data-zoom-title") || "Screenshot preview";
        var zoomWidth = parseInt(trigger.getAttribute("data-zoom-width") || "", 10);
        var zoomHeight = parseInt(trigger.getAttribute("data-zoom-height") || "", 10);
        if (!src) return;
        lastFocusedTrigger = trigger;
        clearLightboxImage();
        if (dialogTitle) dialogTitle.textContent = title;

        var img = document.createElement("img");
        img.alt = title;
        img.decoding = "async";
        if (zoomWidth > 0 && zoomHeight > 0) {
          img.width = zoomWidth;
          img.height = zoomHeight;
        }
        img.addEventListener("error", function () {
          img.remove();
          if (dialogError) dialogError.hidden = false;
        });
        img.src = src;
        dialogBody.appendChild(img);
        dialog.showModal();
      });
    });

    if (dialogClose) dialogClose.addEventListener("click", function () { dialog.close(); });
    dialog.addEventListener("click", function (event) { if (event.target === dialog) dialog.close(); });
    dialog.addEventListener("close", function () {
      clearLightboxImage();
      if (lastFocusedTrigger && typeof lastFocusedTrigger.focus === "function") lastFocusedTrigger.focus();
      lastFocusedTrigger = null;
    });
  }
})();
