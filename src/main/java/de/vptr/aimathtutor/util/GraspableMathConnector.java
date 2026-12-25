package de.vptr.aimathtutor.util;

import jakarta.annotation.Nullable;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.html.Div;

/**
 * The parts of the Graspable Math canvas that the views embedding it share.
 */
public final class GraspableMathConnector {

    private GraspableMathConnector() {
        // Utility class
    }

    /**
     * Creates and styles the Graspable Math canvas container div with the standard workspace dimensions and borders. It
     * is a flex column, so that a message the script puts above the canvas takes its room from the canvas.
     *
     * @return a new {@code Div} with id {@code graspable-canvas} ready to embed the Graspable Math widget
     */
    public static Div createCanvas() {
        final var canvas = new Div();
        canvas.setId("graspable-canvas");
        canvas.getStyle().set("width", "100%").set("height", AppConstants.CANVAS_HEIGHT_WORKSPACE)
                .set("border", "1px solid var(--vaadin-border-color)").set("border-radius", "var(--vaadin-radius-m)")
                .set("margin-top", "var(--vaadin-gap-l)").set("display", "flex").set("flex-direction", "column");
        return canvas;
    }

    /**
     * Loads the canvas script, sets up the canvas of the page and connects it to the view's {@code onMathAction} server
     * method.
     *
     * @param view
     *            the Vaadin component hosting the Graspable Math canvas
     */
    public static void start(final Component view) {
        final var ui = view.getUI().orElse(null);
        if (ui == null) {
            return;
        }
        AppScripts.load(ui.getPage(), "/js/graspable-math-init.js");

        // Vaadin runs this once the file has loaded, so there is no need to wait for it.
        ui.getPage().executeJs("""
                if (window.initializeGraspableMath) {
                    window.initializeGraspableMath();
                } else {
                    console.error('[GM] Initialization function not found');
                }
                window.graspableViewConnector = {
                    onMathAction: function(type, before, after, canComplete) {
                        $0.$server.onMathAction(type, before, after, canComplete);
                    }
                };
                """, view.getElement());
    }

    /**
     * Empties the canvas and shows a problem on it as soon as it is ready, unless by then the problem was replaced, the
     * canvas reset or found not to load, or the page left.
     *
     * @param canvas
     *            the canvas container
     * @param expression
     *            the expression to show
     * @param requestId
     *            the problem's request ID, or null for a page that shows one problem only
     */
    public static void showProblem(final Component canvas, @Nullable final String expression,
            @Nullable final Long requestId) {
        // The page's executeJs, not the element's: the element's runs later, which breaks the order with other scripts.
        canvas.getUI()
                .ifPresent(ui -> ui.getPage().executeJs(
                        "if (window.graspableMathUtils) { window.graspableMathUtils.showProblem($0, $1, $2); }",
                        canvas.getElement(), expression, requestId));
    }

    /**
     * Ends the canvas of a page that is left and removes its connector, so that nothing of it reaches the next page.
     *
     * @param ui
     *            the UI the page is detached from, as its detach event names it
     */
    public static void leave(final UI ui) {
        ui.getPage().executeJs("if (window.graspableMathUtils) { window.graspableMathUtils.leaveCanvas(); }");
    }
}
