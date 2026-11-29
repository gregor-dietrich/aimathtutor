package de.vptr.aimathtutor.util;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.function.Predicate;

import jakarta.annotation.Nullable;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.internal.UIInternals;
import com.vaadin.flow.router.Location;

@DisplayName("LayoutNavigationUtil.updateButtonVisibility")
class LayoutNavigationUtilTest {

    private final Runnable show = mock(Runnable.class);
    private final Runnable hide = mock(Runnable.class);
    @SuppressWarnings("unchecked")
    private final Predicate<String> predicate = mock(Predicate.class);

    private UI uiAt(@Nullable final Location location) {
        final var ui = mock(UI.class);
        final var internals = mock(UIInternals.class);
        when(ui.getInternals()).thenReturn(internals);
        when(internals.getActiveViewLocation()).thenReturn(location);
        return ui;
    }

    private void assertOnlyHidden() {
        verify(this.hide).run();
        verify(this.show, never()).run();
    }

    @Test
    @DisplayName("A signed-out user gets the buttons hidden without a path check")
    void signedOutHides() {
        LayoutNavigationUtil.updateButtonVisibility(Optional.of(this.uiAt(new Location("lessons"))), false,
                this.predicate, this.show, this.hide);

        this.assertOnlyHidden();
        verifyNoInteractions(this.predicate);
    }

    @Test
    @DisplayName("A signed-in user without a UI gets the buttons hidden")
    void emptyUiHides() {
        LayoutNavigationUtil.updateButtonVisibility(Optional.empty(), true, this.predicate, this.show, this.hide);

        this.assertOnlyHidden();
        verifyNoInteractions(this.predicate);
    }

    @Test
    @DisplayName("A UI without an active view location gets the buttons hidden")
    void nullLocationHides() {
        LayoutNavigationUtil.updateButtonVisibility(Optional.of(this.uiAt(null)), true, this.predicate, this.show,
                this.hide);

        this.assertOnlyHidden();
        verify(this.predicate, never()).test(any());
    }

    @Test
    @DisplayName("A path the predicate accepts shows the buttons, and the predicate receives that path")
    void acceptedPathShows() {
        when(this.predicate.test("lessons")).thenReturn(true);

        LayoutNavigationUtil.updateButtonVisibility(Optional.of(this.uiAt(new Location("lessons"))), true,
                this.predicate, this.show, this.hide);

        verify(this.show).run();
        verify(this.hide, never()).run();
        verify(this.predicate).test("lessons");
    }

    @ParameterizedTest
    @ValueSource(strings = { "lessons", "admin/users" })
    @DisplayName("A path the predicate rejects hides the buttons")
    void rejectedPathHides(final String path) {
        when(this.predicate.test(path)).thenReturn(false);

        LayoutNavigationUtil.updateButtonVisibility(Optional.of(this.uiAt(new Location(path))), true, this.predicate,
                this.show, this.hide);

        this.assertOnlyHidden();
        verify(this.predicate).test(path);
    }
}
