package de.vptr.aimathtutor.service.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.WrappedSession;

@DisplayName("The application's Vaadin session")
class AppVaadinSessionTest {

    @Test
    @DisplayName("refuses a new page once it has left its servlet session, also while the request still has one")
    void testAddUi_withoutServletSession() {
        final var request = mock(VaadinRequest.class);
        when(request.getWrappedSession(false)).thenReturn(mock(WrappedSession.class));
        // Bound to no servlet session yet, a new session looks like one that Vaadin has closed
        final var session = new AppVaadinSession(mock(VaadinService.class));

        try (var requests = mockStatic(VaadinRequest.class)) {
            requests.when(VaadinRequest::getCurrent).thenReturn(request);

            final var refusal = assertThrows(IllegalStateException.class, () -> session.addUI(mock(UI.class)));

            assertEquals("The session of this request ended while the request waited", refusal.getMessage());
        }
    }
}
