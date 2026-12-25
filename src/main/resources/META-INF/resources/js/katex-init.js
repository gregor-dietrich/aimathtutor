/**
 * KaTeX Integration
 * Loads KaTeX and exposes a safe render helper for AI tutor chat messages.
 *
 * katex/<version>/ holds unmodified files of the npm package
 * (https://registry.npmjs.org/katex/-/katex-<version>.tgz): the minified
 * stylesheet and scripts from dist/, their fonts as woff2 only, which every
 * supported browser reads, and LICENSE as LICENSE.txt. The package has no
 * licence text for the fonts: fonts/OFL.txt adds it, with the copyright the font
 * files state.
 * An upgrade adds the new version's directory with that OFL.txt, removes the old
 * one and changes KATEX_VERSION. AppScripts loads this script from a URL that
 * names the application's version, so after a release no page runs an old copy,
 * which would ask for the removed directory.
 */

(function () {
    if (window.aiMathRender) {
        return; // Already initialized
    }

    var KATEX_VERSION = "0.16.46";
    var BASE = "/js/katex/" + KATEX_VERSION + "/";

    var ready = false;
    var pending = [];

    var DELIMITERS = [
        { left: "$$", right: "$$", display: true },
        { left: "$", right: "$", display: false },
        { left: "\\(", right: "\\)", display: false },
        { left: "\\[", right: "\\]", display: true },
    ];

    function typeset(el) {
        try {
            window.renderMathInElement(el, {
                delimiters: DELIMITERS,
                throwOnError: false,
                trust: false,
                strict: "ignore",
            });
        } catch (e) {
            console.error("[KaTeX] render failed:", e);
        }
    }

    function flushPending() {
        ready = true;
        var queued = pending;
        pending = [];
        queued.forEach(function (el) {
            typeset(el);
        });
    }

    function loadCss() {
        if (document.querySelector('link[data-katex="1"]')) {
            return;
        }
        var link = document.createElement("link");
        link.rel = "stylesheet";
        link.href = BASE + "katex.min.css";
        link.setAttribute("data-katex", "1");
        document.head.appendChild(link);
    }

    function loadScript(src, onload) {
        var s = document.createElement("script");
        s.src = src;
        s.defer = true;
        s.onload = onload;
        s.onerror = function () {
            console.error("[KaTeX] Failed to load:", src);
        };
        document.head.appendChild(s);
    }

    loadCss();
    loadScript(BASE + "katex.min.js", function () {
        loadScript(BASE + "contrib/auto-render.min.js", flushPending);
    });

    /**
     * Render AI message text into el. Sets textContent first (XSS-safe and a
     * graceful fallback if KaTeX never loads), then typesets matched math
     * delimiters once KaTeX is ready. Unmatched lone "$" (e.g. currency) is
     * left untouched by KaTeX auto-render.
     */
    window.aiMathRender = function (el, text) {
        if (!el) {
            return;
        }
        el.textContent = text == null ? "" : String(text);
        if (ready) {
            typeset(el);
        } else {
            pending.push(el);
        }
    };
})();
