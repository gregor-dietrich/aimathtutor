package de.vptr.aimathtutor.component.button;

import org.vaadin.lineawesome.LineAwesomeIcon;

import com.vaadin.flow.component.ClickEvent;
import com.vaadin.flow.component.ComponentEventListener;
import com.vaadin.flow.component.button.Button;

/**
 * Button that triggers a search action. Displays a search icon and calls the provided click listener when pressed.
 */
public class SearchButton extends Button {

    /**
     * Constructs a SearchButton with the specified action and tooltip.
     */
    public SearchButton(final ComponentEventListener<ClickEvent<Button>> searchAction, final String tooltipText) {
        super("", searchAction);
        this.setIcon(LineAwesomeIcon.SEARCH_SOLID.create());
        this.setTooltipText(tooltipText);
        this.getElement().setAttribute("aria-label", tooltipText);
    }
}
