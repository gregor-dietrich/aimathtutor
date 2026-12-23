/**
 * Graspable Math Integration
 * Initializes and manages the Graspable Math canvas
 */

console.log("[GM] Script loaded");

// Global initialization function
window.initializeGraspableMath = function () {
    console.log("[GM] Starting initialization...");
    window.graspableCanvasFailed = false;

    // Check if canvas element exists in DOM
    var canvasElement = document.getElementById("graspable-canvas");
    if (!canvasElement) {
        console.error("[GM] Canvas element not found in DOM");
        return;
    }

    // Load CSS
    var loadCss = function(url) {
        if (document.querySelector('link[href="' + url + '"]')) return;
        var link = document.createElement("link");
        link.rel = "stylesheet";
        link.href = url;
        link.setAttribute("crossorigin", "anonymous");
        document.head.appendChild(link);
    };

    loadCss("https://graspablemath.com/shared/fonts/fonts.css");
    loadCss("https://graspablemath.com/shared/css/canvas.css");

    // If canvas already exists, clear it and reinitialize
    if (window.graspableCanvas) {
        console.log(
            "[GM] Canvas already exists, clearing for reinitialization..."
        );
        try {
            // Clear the old canvas
            window.graspableCanvas = null;
            canvasElement.innerHTML = "";
        } catch (e) {
            console.error("[GM] Error clearing old canvas:", e);
        }
    }

    // Load Graspable Math library directly (not the inject script)
    if (!window.gmath) {
        console.log("[GM] Loading Graspable Math library (gmath)...");

        // Load the actual library script
        var script = document.createElement("script");
        script.src =
            "https://graspablemath.com/shared/libs/gmath-dist/gmath-3.5.16.min.js";
        script.setAttribute("integrity", "sha384-9p+ZjtQL+J9FuUVrx2j7QCPyU5TLbgKDWBKEi+93X6oDIzNWbDUL7pz6grZIrFf4");
        script.setAttribute("crossorigin", "anonymous");
        script.onload = function () {
            console.log("[GM] Library loaded, initializing canvas...");
            setTimeout(initializeCanvas, 500);
        };
        script.onerror = function () {
            console.error("[GM] Failed to load library");
            showCanvasError();
        };
        document.head.appendChild(script);
    } else {
        console.log("[GM] Library already available");
        setTimeout(initializeCanvas, 100);
    }
};

function initializeCanvas() {
    console.log("[GM] Initializing canvas...");

    // The library exposes 'gmath' globally
    if (!window.gmath) {
        console.error("[GM] gmath not found!");
        showCanvasError();
        return;
    }

    // Set resource path for assets
    if (window.gmath.ui) {
        window.gmath.ui.resource_path = "https://graspablemath.com/shared/";
        console.log("[GM] Set resource_path to:", window.gmath.ui.resource_path);
    }

    console.log("[GM] gmath API found:", window.gmath);

    var canvasElement = document.getElementById("graspable-canvas");
    if (!canvasElement) {
        console.error("[GM] Canvas element not found!");
        return;
    }

    try {
        // The library takes canvas settings from the page address (?options=) unless this default is off. One of them
        // lets a page of another site put content on the canvas, and script in it would run as the signed-in user.
        // It has to be the default: the library ignores parse_url_options: false among the options passed below.
        window.gmath.SettingsType.get("Canvas").defaults.set("parse_url_options", false);
        escapeFormulaEditorText();

        // Check if dark mode is active and set it BEFORE creating canvas
        var isDarkMode = document.documentElement.dataset.colorScheme === "dark";

        if (isDarkMode && window.gmath.setDarkTheme) {
            console.log("[GM] Setting dark theme");
            window.gmath.setDarkTheme(true);
        }

        // The Content-Security-Policy (application.properties) blocks YouTube, GeoGebra and the Google login that
        // "save" and "load" need, so the buttons and menu entries that need them go. Options below do it for the
        // toolbar, the insert menu and the long-press menu (use_hold_menu). The help menu has none: take its video and
        // its page on saving out of the library's own list, and its page on Google Classroom, which describes a share
        // menu this canvas does not have.
        // Read from gmath 3.5.16: check all of this again when the version changes.
        var helpEntries = window.gmath.getHelpEntries();
        helpEntries.splice(0, helpEntries.length, ...helpEntries.filter(function (entry) {
            return !entry.video && !/\/(login-system|gc-integration)\.html$/.test(entry.src);
        }));

        // Create canvas using gmath.Canvas with minimal toolbar
        var canvas = new window.gmath.Canvas(canvasElement, {
            // Off: the library parses dropped HTML in this page, so script in HTML dragged from another site would run
            // as the signed-in user, and it uploads dropped picture files to graspablemath.com.
            accept_dropped_assets: false,
            // Off: the canvas has nothing to save to, so the browser must not ask about unsaved work on leaving.
            ask_confirmation_on_closing: false,
            use_fade_effects: true,
            use_property_effect: true,
            use_toolbar: true,
            vertical_scroll: true,
            horizontal_scroll: false,
            save_btn: false,
            load_btn: false,
            insert_menu_items: { derivation: true, textbox: true, function: true },
            use_hold_menu: ["derivation", "textbox"],
            server: "https://graspablemath.com",
        });

        window.graspableCanvas = canvas;
        console.log("[GM] Canvas created successfully");
        console.log("[GM] Canvas initialization complete! Ready for problems.");
    } catch (error) {
        console.error("[GM] Error creating canvas:", error);
        console.error("[GM] Error details:", error.stack);
        showCanvasError();
    }
}

// The library's formula editor (MathQuill) puts the text parts of an expression into the page as HTML, so script in an
// exercise's expression or in pasted text would run as the signed-in user. Escaping only works here: the library
// reassembles expressions, which undoes a filter on what is loaded. Recheck this when the library version changes.
function escapeFormulaEditorText() {
    if (window.formulaEditorTextEscaped) {
        return;
    }
    var field = window.MathQuill.getInterface(2).MathField(document.createElement("span"));
    field.latex("\\text{a}");
    var textBlock = Object.getPrototypeOf(field.__controller.root.ends[1]);
    var unescapedHtml = textBlock.html;
    textBlock.html = function () {
        var text = this.textContents().replace(/&/g, "&amp;").replace(/</g, "&lt;");
        return unescapedHtml.call({ id: this.id, textContents: function () { return text; } });
    };
    window.formulaEditorTextEscaped = true;
}

// Says in place of the canvas that there is none. The flag ends the views' wait for a canvas to load a problem into.
function showCanvasError() {
    window.graspableCanvasFailed = true;

    var canvasElement = document.getElementById("graspable-canvas");
    if (!canvasElement) {
        return;
    }
    var message = document.createElement("p");
    message.setAttribute("role", "alert");
    message.style.padding = "1rem";
    message.textContent =
        "The math canvas could not be loaded. Check your internet connection, then reload the page.";
    canvasElement.replaceChildren(message);
}

function handleGraspableEvent(event) {
    var eventData = {
        type: event.type || "unknown",
        expressionBefore: event.before || "",
        expressionAfter: event.after || "",
    };

    console.log("[GM] Event:", eventData);

    if (window.graspableViewConnector) {
        window.graspableViewConnector.onMathAction(
            eventData.type,
            eventData.expressionBefore,
            eventData.expressionAfter
        );
    }
}

// Utility functions for manipulating the canvas
window.graspableMathUtils = {
    clearCanvas: function () {
        console.log("[GM] Clearing canvas...");
        if (window.graspableCanvas) {
            try {
                // Remove all elements from the canvas; a copy, because each removal shortens the library's own list
                var elements = window.graspableCanvas.model.elements().slice();
                console.log(
                    "[GM] Found",
                    elements.length,
                    "elements to remove"
                );

                elements.forEach(function (element) {
                    window.graspableCanvas.model.removeElement(element);
                });

                console.log("[GM] Canvas cleared");
            } catch (error) {
                console.error("[GM] Error clearing canvas:", error);
            }
        }
    },

    loadProblem: function (equation, x, y) {
        console.log("[GM] Loading problem:", equation, "at", x, y);
        if (!window.graspableCanvas) {
            console.error("[GM] Canvas not initialized");
            return;
        }

        try {
            // Split equation by semicolon to handle multiple equations (e.g., systems of equations)
            var equations = equation.split(';').map(function(eq) { return eq.trim(); }).filter(function(eq) { return eq.length > 0; });
            console.log("[GM] Split into", equations.length, "equation(s):", equations);

            var startY = y || 50;
            var spacing = 80; // Vertical spacing between equations

            // Create a derivation for each equation
            equations.forEach(function(eq, index) {
                var currentY = startY + (index * spacing);
                console.log("[GM] Creating derivation for equation", index + 1, ":", eq, "at y =", currentY);

                var derivation = window.graspableCanvas.model.createElement(
                    "derivation",
                    {
                        eq: eq,
                        pos: { x: x || 100, y: currentY },
                        font_size: 40,
                    }
                );

                // Set up event listener for this derivation
                if (derivation && derivation.events) {
                var lastKnownEq = derivation.getLastModel().to_ascii();

                derivation.events.on("change", function (event) {
                    try {
                        var currentEq = derivation.getLastModel().to_ascii();
                        console.log("[GM] Change event:", event);
                        console.log("[GM] Equation changed to:", currentEq);
                        console.log("[GM] Derivation rows count:", derivation.rows ? derivation.rows.length : "no rows");

                        // Try to get more detailed action information
                        var actionType = "math_step"; // Changed default to be more specific
                        var beforeEq = lastKnownEq;

                        // Try multiple ways to access row information
                        if (derivation.rows && derivation.rows.length > 0) {
                            console.log("[GM] Total rows:", derivation.rows.length);

                            // Get the last row (most recent action)
                            var lastRow = derivation.rows[derivation.rows.length - 1];
                            console.log("[GM] Last row:", lastRow);

                            // Check if this row has an action
                            if (lastRow && lastRow.action) {
                                console.log("[GM] Action found:", lastRow.action);
                                console.log("[GM] Action name:", lastRow.action.name);
                                console.log("[GM] Action type:", lastRow.action.type);

                                actionType = lastRow.action.name || lastRow.action.type || "math_step";
                            }

                            // Get the before equation from the previous row if available
                            if (derivation.rows.length > 1) {
                                var prevRow = derivation.rows[derivation.rows.length - 2];
                                if (prevRow && prevRow.model) {
                                    beforeEq = prevRow.model.to_ascii();
                                }
                            }
                        }

                        console.log("[GM] Action type:", actionType);
                        console.log("[GM] Before:", beforeEq, "-> After:", currentEq);

                        handleGraspableEvent({
                            type: actionType,
                            before: beforeEq,
                            after: currentEq,
                        });

                        // Update last known equation
                        lastKnownEq = currentEq;
                    } catch (error) {
                        console.error("[GM] Error in change handler:", error);
                        console.error("[GM] Stack trace:", error.stack);
                        // Fallback to simple change event
                        handleGraspableEvent({
                            type: "math_step",
                            before: lastKnownEq,
                            after: derivation.getLastModel().to_ascii(),
                        });
                        lastKnownEq = derivation.getLastModel().to_ascii();
                    }
                });

                // Also listen to mistake events
                derivation.events.on("mistake", function (model) {
                    console.log("[GM] Mistake event - invalid action attempted");
                    // Optionally notify the backend about mistakes
                    // handleGraspableEvent({
                    //     type: "mistake",
                    //     before: model.to_ascii(),
                    //     after: model.to_ascii(),
                    // });
                });

                // Listen to undo events
                derivation.events.on("undo", function () {
                    console.log("[GM] Undo event");
                    handleGraspableEvent({
                        type: "undo",
                        before: "",
                        after: derivation.getLastModel().to_ascii(),
                    });
                });

                // Listen to redo events
                derivation.events.on("redo", function () {
                    console.log("[GM] Redo event");
                    handleGraspableEvent({
                        type: "redo",
                        before: "",
                        after: derivation.getLastModel().to_ascii(),
                    });
                });
            }
            });

            console.log("[GM] Problem loaded successfully with", equations.length, "equation(s)");
        } catch (error) {
            console.error("[GM] Error loading problem:", error);
            console.error("[GM] Stack:", error.stack);
        }
    },
};

// Re-apply dark/light theme when the effective colour scheme on <html> changes (js/appearance.js)
(function () {
    var htmlEl = document.documentElement;
    var lastTheme = null;
    var warned = false;

    function applyTheme() {
        if (!window.gmath || !window.gmath.setDarkTheme) return;
        var isDark = htmlEl.dataset.colorScheme === "dark";
        if (isDark === lastTheme) return;
        try {
            window.gmath.setDarkTheme(isDark);
        } catch (error) {
            // gmath 3.5.16 cannot switch from dark back to light and keeps its dark theme.
            // Not recorded as applied, so a later change is still tried; warn only once.
            if (!warned) {
                warned = true;
                console.warn("[GM] Could not switch the theme (" + error.message
                    + "); the math workspace stays dark until the next page load");
            }
            return;
        }
        lastTheme = isDark;
        console.log("[GM] Theme changed, setDarkTheme(" + isDark + ")");
    }

    var observer = new MutationObserver(applyTheme);
    observer.observe(htmlEl, { attributes: true, attributeFilter: ["data-color-scheme"] });
    applyTheme();
}());

console.log("[GM] Script ready");
