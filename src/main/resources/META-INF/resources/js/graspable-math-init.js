/**
 * Graspable Math Integration
 * Initializes and manages the Graspable Math canvas
 */

console.log("[GM] Script loaded");

var graspableLibraryLoading = false;
var graspableCanvasFailed = false;
// The equations whose steps may complete the problem, by ID: the loaded ones, and the copies and cases of one that may.
// An ID survives undo and redo.
var problemEquationIds = new Set();
// The equations with a number that is being dragged to another value, each with the function that ends the drag by
// reporting its one step.
var draggedEquations = new Map();

// Global initialization function
window.initializeGraspableMath = function () {
    console.log("[GM] Starting initialization...");
    graspableCanvasFailed = false;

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

    // Load Graspable Math library directly (not the inject script)
    if (!window.gmath) {
        // A page left in the meantime may have asked for the library: its handlers act on the canvas element shown now
        if (graspableLibraryLoading) {
            return;
        }
        graspableLibraryLoading = true;
        console.log("[GM] Loading Graspable Math library (gmath)...");

        // Load the actual library script
        var script = document.createElement("script");
        script.src =
            "https://graspablemath.com/shared/libs/gmath-dist/gmath-3.5.16.min.js";
        script.setAttribute("integrity", "sha384-9p+ZjtQL+J9FuUVrx2j7QCPyU5TLbgKDWBKEi+93X6oDIzNWbDUL7pz6grZIrFf4");
        script.setAttribute("crossorigin", "anonymous");
        script.onload = function () {
            graspableLibraryLoading = false;
            console.log("[GM] Library loaded, initializing canvas...");
            setTimeout(initializeCanvas, 500);
        };
        script.onerror = function () {
            graspableLibraryLoading = false;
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
    if (window.graspableCanvas || graspableCanvasFailed) {
        return; // another page's pending call has created the canvas, or failed to, already
    }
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
        console.log("[GM] No canvas element: the page was left");
        return;
    }

    try {
        // The library takes canvas settings from the page address (?options=) unless this default is off. One of them
        // lets a page of another site put content on the canvas, and only the Content-Security-Policy would keep script
        // in it from running as the signed-in user.
        // It has to be the default: the library ignores parse_url_options: false among the options passed below.
        window.gmath.SettingsType.get("Canvas").defaults.set("parse_url_options", false);
        escapeFormulaEditorText();
        // The formula editor's own jQuery (window.jQuery) runs script in HTML it inserts through eval, which the
        // Content-Security-Policy allows, and loads script files named in it. The editor needs neither function (read
        // from gmath 3.5.16: check this again when the version changes).
        window.jQuery.globalEval = window.jQuery._evalUrl = function () {};

        useThemeVariables();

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
            // Off: the library parses dropped HTML in this page, so only the Content-Security-Policy would keep script
            // in HTML dragged from another site from running as the signed-in user, and it uploads dropped picture files
            // to graspablemath.com.
            accept_dropped_assets: false,
            // Off on both pages by decision: the canvas has nothing to save to. A reload therefore drops free work on
            // the math workspace without asking.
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

        // Another tool, tapped with a second finger, takes the dragged number from the first without ending the drag. A
        // first row with others below it then no longer listens, so it would never learn that the first finger left.
        canvas.model.on("active_tool.tutor", function (event) {
            canvas.model.dls().filter(isFirstRowHeld).forEach(function (derivation) {
                var pointer = derivation.rows[0].view.interaction_handler;
                pointer.abort_interaction();
                pointer.mtouch.connected(true);
                pointer.cancelDraggingIfDragging();
                pointer.modeChanged(event.tool);
            });
            draggedEquations.forEach(function (reportDrag) { reportDrag(); });
        });

        // On the model, so that loaded, copied and inserted equations are all covered. The library keeps one listener
        // per event name, hence the suffix.
        canvas.model.on("create.tutor", function (event) {
            if (event.target_type === "derivation") {
                reportSteps(event.target);
            }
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

// The library copies its default colours into each equation it creates, so its dark theme does not reach an equation
// that is already on the canvas. As variables, the colours follow the class the library sets for its dark theme;
// styles.css has their values. The boxes of the "arrange" tool and those of a text are here because the library's dark
// theme leaves them white. "selection_color" has to stay a plain colour: the library calculates with it.
// The library animates the ink by counting the digits in its value up or down, so never write a digit there: a fallback
// such as "var(--name, #333)" would be broken during every animation.
function useThemeVariables() {
    var ink = { color: "var(--gm-equation-ink)", shadow_node_color: "var(--gm-equation-shadow)" };
    var box = function (color, shadow) {
        return { "background-color": "var(" + color + ")", "box-shadow": shadow };
    };
    var low = "0 3px 6px rgba(0, 0, 0, 0.23)";
    var high = "0 10px 20px rgba(0, 0, 0, 0.19), 0 6px 6px rgba(0, 0, 0, 0.23)";

    var boxes = {
        bg_edit_active_style: box("--gm-equation-box", "none"),
        bg_edit_dragging_style: box("--gm-equation-box-dragged", low),
        bg_arrange_style: box("--gm-equation-box", low),
        bg_arrange_active_style: box("--gm-equation-box", high),
        bg_arrange_dragging_style: box("--gm-equation-box-dragged", high),
    };

    window.gmath.SettingsType.get("AlgebraView").defaults.setAll(ink);
    window.gmath.SettingsType.get("TextBox").defaults.setAll(boxes);
    window.gmath.SettingsType.get("Derivation").defaults.setAll({
        ...ink,
        ...boxes,
        row_background_color: "var(--gm-equation-handle)",
        handle_styles: {
            background: "var(--gm-equation-handle)",
            "border-color": "var(--gm-equation-handle-border)",
            "border-width": "2px",
        },
    });
}

// The library's formula editor (MathQuill) puts the text parts of an expression into the page as HTML, so unescaped,
// markup in an exercise's expression or in pasted text would become part of the page, and only the
// Content-Security-Policy and the switched-off jQuery functions would stop its script. Escaping only works here: the
// library reassembles expressions, which undoes a filter on what is loaded. Recheck this when the library version
// changes.
// The mark is on the library's own class, so a library that is loaded again is escaped again.
function escapeFormulaEditorText() {
    var field = window.MathQuill.getInterface(2).MathField(document.createElement("span"));
    field.latex("\\text{a}");
    var textBlock = Object.getPrototypeOf(field.__controller.root.ends[1]);
    if (textBlock.escapesText) {
        return;
    }
    var unescapedHtml = textBlock.html;
    textBlock.html = function () {
        var text = this.textContents().replace(/&/g, "&amp;").replace(/</g, "&lt;");
        return unescapedHtml.call({ id: this.id, textContents: function () { return text; } });
    };
    textBlock.escapesText = true;
}

// Shows a message in place of the canvas. The flag ends showProblem's wait for one.
function showCanvasError() {
    var canvasElement = document.getElementById("graspable-canvas");
    if (!canvasElement) {
        return;
    }
    graspableCanvasFailed = true;
    canvasElement.replaceChildren(createAlert("The math canvas could not be loaded. Reload the page to try again."));
}

function createAlert(text) {
    var message = document.createElement("p");
    message.setAttribute("role", "alert");
    message.style.padding = "var(--vaadin-padding-m)";
    message.textContent = text;
    return message;
}

// Says above the canvas which expressions the library could not read. They are user text: never put them in as HTML.
function showUnreadableMessage(unreadable, anyLoaded) {
    var quoted = unreadable.map(function (eq) { return '"' + eq + '"'; }).join(", ");
    var message = createAlert("The math canvas cannot read " + quoted
        + (anyLoaded ? ". The rest of the problem is shown." : ", so there is nothing to work on."));
    message.className = "gm-unreadable";
    // The library's block is 100% high: the canvas is a flex column, so that the message takes its room from that block.
    Object.assign(message.style, {
        margin: "0",
        boxSizing: "border-box",
        flex: "none",
        maxHeight: "30%",
        overflow: "auto",
        overflowWrap: "anywhere",
    });
    document.getElementById("graspable-canvas").prepend(message);
}

function isFirstRowHeld(derivation) {
    return Boolean(derivation.rows[0]?.view?.interaction_handler?.active_handler);
}

// Reports the steps on an equation to the view, and remembers the copies and the cases of an equation that may complete
// the problem.
// The events and fields used here are read from gmath 3.5.16: check them again when its version changes.
function reportSteps(derivation) {
    // The last row's expression before a change within a row. Some equations, such as a redone insert, get their first
    // row only after they were created: added_line sets it for them.
    var lastModel = derivation.getLastModel();
    var lastKnownEq = lastModel ? lastModel.to_ascii() : "";

    var report = function (type, before, after) {
        // Asked at each step: a loaded equation's ID is added only after it was created
        var canComplete = problemEquationIds.has(derivation.id);
        console.log("[GM] Step:", type, before, "->", after, "can complete:", canComplete);
        if (window.graspableViewConnector) {
            window.graspableViewConnector.onMathAction(type, before, after, canComplete);
        }
    };

    derivation.events.on("clone.tutor", function (event) {
        if (problemEquationIds.has(event.performee)) {
            problemEquationIds.add(event.dl_id);
        }
    });

    // The library splits an equation such as "x=±3" into its cases, with a text between them
    derivation.events.on("spawn_elements.tutor", function (elements) {
        if (problemEquationIds.has(derivation.id)) {
            elements.forEach(function (element) { problemEquationIds.add(element.id); });
        }
    });

    derivation.events.on("added_line.tutor", function () {
        lastKnownEq = derivation.getLastModel().to_ascii();
    });

    // A change within a row adds no row, so the step starts from the last row as it was. If that row stays the same,
    // there is no step: the library also sends changes that change nothing, for example when its settings are saved.
    var reportChangeWithinRow = function () {
        var before = lastKnownEq;
        lastKnownEq = derivation.getLastModel().to_ascii();
        if (lastKnownEq !== before) {
            report("math_step", before, lastKnownEq);
        }
    };

    var reportDrag = function () {
        if (draggedEquations.delete(derivation)) {
            reportChangeWithinRow();
        }
    };

    // "undo" and "redo" can take an equation away while a number in its first row, or a term in its last one, is held.
    // The drag would go on without it.
    derivation.events.on("removed.tutor", function () {
        draggedEquations.delete(derivation);
        derivation.rows.forEach(function (row) { row.view?.interaction_handler?.cancelDraggingIfDragging(); });
    });

    // Whether a change within a row was made in this equation, until the last row reports it
    var changedHere = false;

    derivation.events.on("change.tutor", function (event) {
        // Only a change within a row names the row
        var isWithinRow = event.row !== undefined;

        // A dragged number changes the equation at every value on the way, and the step is reported when the drag ends.
        // The number is in the first row: the library locks the rows below. Its "end-of-interaction" is of no use here,
        // because it does not come when Shift is held at the release.
        if (isWithinRow && isFirstRowHeld(derivation)) {
            draggedEquations.set(derivation, reportDrag);
            derivation.rows[0].view.interaction_handler.events.on("drag_end.tutor", reportDrag);
            return; // lastKnownEq stays the expression from before the drag
        }

        // A change within a row goes on to the rows below, so the last one reports it, and to the equations that follow
        // this one, which do not. The library replaces the model of a row that a change is passed on to.
        changedHere ||= isWithinRow && event.new_model === event.old_model;
        if (!isWithinRow) {
            report(
                derivation.getLastRow().action?.name || "math_step",
                derivation.rows.at(-2).model.to_ascii(),
                derivation.getLastModel().to_ascii()
            );
        } else if (changedHere && event.row === derivation.rows.length - 1) {
            reportChangeWithinRow();
            changedHere = false;
        }
        lastKnownEq = derivation.getLastModel().to_ascii();
    });

    // Listen to undo events
    derivation.events.on("undo.tutor", function () {
        console.log("[GM] Undo event");
        lastKnownEq = derivation.getLastModel().to_ascii();
        report("undo", "", lastKnownEq);
    });

    // Listen to redo events
    derivation.events.on("redo.tutor", function () {
        console.log("[GM] Redo event");
        report("redo", "", derivation.getLastModel().to_ascii());
    });
}

// Utility functions for manipulating the canvas
window.graspableMathUtils = {
    clearCanvas: function () {
        console.log("[GM] Clearing canvas...");
        // Outside the try below, so that all of these also go when the library fails to clear
        document.querySelector("#graspable-canvas > .gm-unreadable")?.remove();
        problemEquationIds.clear();
        draggedEquations.clear();
        if (window.graspableCanvas) {
            try {
                // A term still held in a drag or an open formula editor would change the old problem and report that,
                // and an equation held by its handle would be copied onto the cleared canvas. The reset also empties the
                // undo history, so "undo" cannot bring an old problem back.
                window.graspableCanvas.model.dls().forEach(function (derivation) {
                    derivation.rows.forEach(function (row) {
                        row.view?.interaction_handler?.cancelDraggingIfDragging();
                        row.dragend();
                    });
                });
                window.graspableCanvas.controller.closeKeyboard();
                window.graspableCanvas.controller.reset();
                console.log("[GM] Canvas cleared");
            } catch (error) {
                console.error("[GM] Error clearing canvas:", error);
            }
        }
    },

    // Called by a page that is left, so that nothing of it reaches the next page.
    leaveCanvas: function () {
        window.graspableViewConnector = null;
        this.clearCanvas();
        window.graspableCanvas = null;
    },

    // Makes requestId the current problem, and empties the canvas and puts the problem onto it as soon as there is one.
    // The wait ends when the page was left, when the problem was replaced or the canvas reset (requestId is no longer
    // the current one), or when the canvas could not be loaded.
    showProblem: function (canvasElement, equation, requestId) {
        // Set once, before the wait: setting it again during the wait would make a replaced problem current again.
        window.currentProblemRequestId = requestId;
        var utils = this;
        if (!window.graspableCanvas) {
            console.log("[GM] Waiting for the canvas to show the problem");
        }
        (function showWhenReady() {
            var reason = !canvasElement.isConnected ? "page left"
                : window.currentProblemRequestId !== requestId ? "replaced or reset"
                : graspableCanvasFailed ? "canvas could not be loaded"
                : null;
            if (reason) {
                console.log("[GM] Not showing the problem:", reason);
                return;
            }
            if (!window.graspableCanvas) {
                setTimeout(showWhenReady, 200);
                return;
            }
            utils.clearCanvas();
            utils.loadProblem(equation);
        }());
    },

    loadProblem: function (equation) {
        console.log("[GM] Loading problem:", equation);

        var text = (equation || "").trim();
        // Split equation by semicolon to handle multiple equations (e.g., systems of equations)
        var equations = text.split(';').map(function(eq) { return eq.trim(); }).filter(function(eq) { return eq.length > 0; });
        console.log("[GM] Split into", equations.length, "equation(s):", equations);

        var startY = 50;
        var spacing = 80; // Vertical spacing between equations
        var loaded = 0;
        // Text of semicolons only splits into nothing, which is as unreadable as a bad expression
        var unreadable = equations.length ? [] : [text];

        // Create a derivation for each equation
        equations.forEach(function(eq) {
            var currentY = startY + (loaded * spacing);
            console.log("[GM] Creating derivation for equation", eq, "at y =", currentY);

            try {
                var derivation = window.graspableCanvas.model.createElement(
                    "derivation",
                    {
                        eq: eq,
                        pos: { x: 100, y: currentY },
                        font_size: 40,
                    }
                );

                problemEquationIds.add(derivation.id);
                loaded++;
            } catch (error) {
                unreadable.push(eq);
                console.error("[GM] Error loading equation:", eq, error);
                console.error("[GM] Stack:", error.stack);
            }
        });

        if (unreadable.length) {
            showUnreadableMessage(unreadable, loaded > 0);
        }
        console.log("[GM] Problem loaded:", loaded, "of", equations.length, "equation(s)");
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
