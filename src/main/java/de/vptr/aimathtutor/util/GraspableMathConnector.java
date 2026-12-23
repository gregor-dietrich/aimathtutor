package de.vptr.aimathtutor.util;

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
     * Creates and styles the Graspable Math canvas container div with the standard workspace dimensions and borders.
     *
     * @return a new {@code Div} with id {@code graspable-canvas} ready to embed the Graspable Math widget
     */
    public static Div createCanvas() {
        final var canvas = new Div();
        canvas.setId("graspable-canvas");
        canvas.getStyle().set("width", "100%").set("height", AppConstants.CANVAS_HEIGHT_WORKSPACE)
                .set("border", "1px solid var(--vaadin-border-color)").set("border-radius", "var(--vaadin-radius-m)")
                .set("background-color", "var(--vaadin-background-color)").set("margin-top", "1rem");
        return canvas;
    }

    /**
     * Registers a server-side connector that JavaScript can call. Exposes
     * {@code window.graspableViewConnector.onMathAction} which forwards to the component's {@code onMathAction} server
     * method.
     *
     * @param component
     *            the Vaadin component hosting the Graspable Math canvas
     */
    public static void register(final Component component) {
        final var ui = component.getUI().orElse(null);
        if (ui == null) {
            return;
        }
        ui.getPage().executeJs("window.graspableViewConnector = { onMathAction: function(type, before, after) { "
                + "   $0.$server.onMathAction(type, before, after); " + "}}", component.getElement());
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
