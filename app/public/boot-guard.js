/*
 * Start-up safety net: a plain script (not a module, not inline, so the window's Content-Security-Policy
 * `script-src 'self'` allows it) that runs before the app's own code.
 *
 * - Remembers the first errors thrown while the page loads (script errors, a script file that fails to load,
 *   unhandled promise rejections).
 * - If the app hasn't signalled that it is on screen (src/lib/bootGuard.ts `markBootMounted`) within 20 seconds and
 *   the start-up screen is still showing, the start-up screen offers Reload and "Reset interface data and reload"
 *   instead of waiting forever. A slow start that then finishes cancels it; nothing changes.
 *
 * The interface caches cleared by the reset are listed in src/lib/bootGuard.ts too (a test keeps both lists equal).
 * Accounts, sign-in, settings, profiles and worlds live in the backend's files and are never touched.
 */
(function (w) {
  "use strict";
  if (!w || w.__flintBootGuard) return;

  var MOUNT_TIMEOUT_MS = 20000;
  var MAX_ERRORS = 5;
  var MAX_MESSAGE = 300;
  /** localStorage keys that only cache what the interface showed last. */
  var UI_CACHE_KEYS = ["flint-library-view","flint.servers.icons.v1"];
  var UI_CACHE_PREFIXES = ["flint.store.kept.v1:"];

  function isUiCacheKey(key) {
    if (typeof key !== "string") return false;
    if (UI_CACHE_KEYS.indexOf(key) !== -1) return true;
    for (var i = 0; i < UI_CACHE_PREFIXES.length; i++) if (key.indexOf(UI_CACHE_PREFIXES[i]) === 0) return true;
    return false;
  }

  /** Clears sessionStorage and the interface caches in localStorage; returns the localStorage keys removed. */
  function resetUiData(local, session) {
    var removed = [];
    try {
      if (session) session.clear();
    } catch (e) {
      /* storage unavailable */
    }
    try {
      if (local) {
        for (var i = 0; i < local.length; i++) {
          var key = local.key(i);
          if (isUiCacheKey(key)) removed.push(key);
        }
        for (var j = 0; j < removed.length; j++) local.removeItem(removed[j]);
      }
    } catch (e) {
      /* storage unavailable */
    }
    return removed;
  }

  function describe(value) {
    var text;
    try {
      if (value && typeof value === "object" && "message" in value) text = (value.name ? value.name + ": " : "") + value.message;
      else text = String(value);
    } catch (e) {
      text = "Unknown error";
    }
    text = text.split("\n")[0];
    return text.length > MAX_MESSAGE ? text.slice(0, MAX_MESSAGE - 1) + "…" : text;
  }

  var guard = {
    MOUNT_TIMEOUT_MS: MOUNT_TIMEOUT_MS,
    errors: [],
    mounted: false,
    shown: false,
    timer: null,
    isUiCacheKey: isUiCacheKey,
    resetUiData: resetUiData,
    describe: describe,
  };

  function record(message) {
    if (guard.errors.length < MAX_ERRORS) guard.errors.push(message);
  }

  // Capture phase, so a <script> or stylesheet that fails to load (which doesn't bubble) is seen too.
  w.addEventListener(
    "error",
    function (event) {
      var target = event && event.target;
      if (target && target !== w && target.tagName) {
        var tag = String(target.tagName).toUpperCase();
        if (tag === "SCRIPT" || tag === "LINK") record(describe("Couldn't load " + (target.src || target.href || tag)));
        return;
      }
      record(describe(event && event.error ? event.error : event && event.message));
    },
    true,
  );
  w.addEventListener("unhandledrejection", function (event) {
    record(describe(event ? event.reason : undefined));
  });

  function element(doc, tag, className, text) {
    var node = doc.createElement(tag);
    if (className) node.className = className;
    if (text) node.textContent = text;
    return node;
  }

  function button(doc, className, text, onClick) {
    var node = element(doc, "button", className, text);
    node.type = "button";
    node.addEventListener("click", onClick);
    return node;
  }

  /** Turns the still-showing start-up screen into the recovery choices. False if the app is already on screen. */
  function showRecovery() {
    if (guard.mounted || w.__flintMounted || guard.shown) return false;
    var doc = w.document;
    var boot = doc && doc.querySelector(".boot");
    if (!boot) return false;
    guard.shown = true;
    var slow = boot.querySelector(".boot-slow");
    if (slow && slow.parentNode) slow.parentNode.removeChild(slow);
    boot.setAttribute("role", "alert");
    var panel = element(doc, "div", "boot-recovery");
    panel.appendChild(element(doc, "strong", "boot-recovery-title", "Flint couldn't start"));
    panel.appendChild(
      element(
        doc,
        "span",
        "boot-recovery-body",
        "Reload to try again. If it keeps happening, reset the interface data: your accounts, settings, profiles and worlds are kept.",
      ),
    );
    if (guard.errors.length) panel.appendChild(element(doc, "code", "boot-recovery-error", guard.errors[0]));
    var actions = element(doc, "div", "boot-recovery-actions");
    actions.appendChild(
      button(doc, "boot-recovery-button boot-recovery-primary", "Reload", function () {
        w.location.reload();
      }),
    );
    actions.appendChild(
      button(doc, "boot-recovery-button", "Reset interface data and reload", function () {
        resetUiData(w.localStorage, w.sessionStorage);
        w.location.reload();
      }),
    );
    panel.appendChild(actions);
    boot.appendChild(panel);
    try {
      if (w.console) w.console.error("Flint start-up did not finish within " + MOUNT_TIMEOUT_MS / 1000 + " s", guard.errors);
    } catch (e) {
      /* no console */
    }
    return true;
  }

  guard.showRecovery = showRecovery;
  guard.markMounted = function () {
    guard.mounted = true;
    if (guard.timer !== null) {
      w.clearTimeout(guard.timer);
      guard.timer = null;
    }
  };
  guard.timer = w.setTimeout(function () {
    guard.timer = null;
    showRecovery();
  }, MOUNT_TIMEOUT_MS);

  w.__flintBootGuard = guard;
})(typeof window !== "undefined" ? window : undefined);
