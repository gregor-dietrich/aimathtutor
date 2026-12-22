package de.vptr.aimathtutor.component.button;

import org.vaadin.lineawesome.LineAwesomeIcon;

import com.vaadin.flow.component.ClickEvent;
import com.vaadin.flow.component.ComponentEventListener;
import com.vaadin.flow.component.button.Button;

/**
 * Button that triggers a filter action. Displays a filter icon. Parent layouts can use this button to start search or
 * filter operations.
 */
public class FilterButton extends Button {

    /**
     * Constructs a FilterButton with the specified action and tooltip.
     */
    public FilterButton(final ComponentEventListener<ClickEvent<Button>> filterAction, final String tooltipText) {
        super("", filterAction);
        this.setIcon(LineAwesomeIcon.FILTER_SOLID.create());
        this.setTooltipText(tooltipText);
        this.getElement().setAttribute("aria-label", tooltipText);
    }
}
