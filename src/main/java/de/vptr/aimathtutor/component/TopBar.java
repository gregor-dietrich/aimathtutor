package de.vptr.aimathtutor.component;

import java.util.Objects;

import jakarta.annotation.Nullable;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;

import de.vptr.aimathtutor.component.button.ThemeToggleButton;
import de.vptr.aimathtutor.service.ThemeService;
import de.vptr.aimathtutor.service.security.AuthService;
import de.vptr.aimathtutor.util.AppStyles;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

/**
 * Shared top bar layout: a width-full horizontal bar that always carries a right-side group ending with a
 * {@link ThemeToggleButton}.
 *
 * <p>
 * Layouts customise the bar by:
 * <ul>
 * <li>{@link #setLeftContent(Component)} — set/replace the leftmost content (e.g. navigation tabs or a title)</li>
 * <li>{@link #addRightSideButtons(Component...)} — insert buttons immediately before the trailing theme toggle</li>
 * <li>{@link #removeFromRightSide(Component...)} — detach previously added buttons</li>
 * </ul>
 */
public class TopBar extends HorizontalLayout {

    private final HorizontalLayout rightSide;
    private final ThemeToggleButton themeToggle;

    /**
     * Build a width-full top bar with the theme toggle pre-attached on the right, hidden until
     * {@link #setThemeToggleVisible(boolean)} shows it for a signed-in user.
     */
    public TopBar(final ThemeService themeService, final AuthService authService) {
        this.addClassName(AppStyles.TOP_BAR);
        this.setWidthFull();
        this.setJustifyContentMode(JustifyContentMode.END);
        this.setPadding(true);

        this.rightSide = new HorizontalLayout();
        this.rightSide.setSpacing(true);
        this.themeToggle = new ThemeToggleButton(themeService, authService);
        this.themeToggle.setVisible(false);
        this.rightSide.add(this.themeToggle);

        this.add(this.rightSide);
    }

    /**
     * Show the theme toggle for a signed-in user, hide it otherwise.
     */
    public void setThemeToggleVisible(final boolean visible) {
        this.themeToggle.setVisible(visible);
    }

    /**
     * The right-side container. Exposed so layouts can append additional widgets; prefer
     * {@link #addRightSideButtons(Component...)} for the standard pattern of inserting before the theme toggle.
     */
    @SuppressFBWarnings(value = "EI_EXPOSE_REP",
            justification = "Right side is intentionally exposed for child layouts")
    public HorizontalLayout getRightSide() {
        return this.rightSide;
    }

    /**
     * Replace the left-side content with the given component. Pass {@code null} to leave only the right-side group
     * (justified to the end).
     */
    public void setLeftContent(@Nullable final Component leftContent) {
        this.getChildren().filter(c -> !Objects.equals(c, this.rightSide)).toList().forEach(this::remove);

        if (leftContent != null) {
            this.addComponentAsFirst(leftContent);
            this.setJustifyContentMode(JustifyContentMode.BETWEEN);
        } else {
            this.setJustifyContentMode(JustifyContentMode.END);
        }
    }

    /**
     * Insert buttons on the right side, immediately before the trailing theme toggle. The first button becomes the
     * leftmost of the inserted group. Null entries are ignored.
     */
    @SuppressWarnings("NullAway")
    public void addRightSideButtons(final Component... buttons) {
        final int insertIndex = Math.max(0, this.rightSide.getComponentCount() - 1);
        for (int i = buttons.length - 1; i >= 0; i--) {
            if (buttons[i] != null) {
                this.rightSide.addComponentAtIndex(insertIndex, buttons[i]);
            }
        }
    }

    /**
     * Remove the given components from the right side. Null and detached components are ignored.
     */
    @SuppressWarnings("NullAway")
    public void removeFromRightSide(final Component... components) {
        for (final Component c : components) {
            if (c != null) {
                this.rightSide.remove(c);
            }
        }
    }
}
