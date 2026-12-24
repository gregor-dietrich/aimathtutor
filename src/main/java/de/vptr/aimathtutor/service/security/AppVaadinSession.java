package de.vptr.aimathtutor.service.security;

import java.util.List;
import java.util.UUID;

import jakarta.annotation.Nullable;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinServletRequest;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.shared.communication.PushMode;

/**
 * The application's Vaadin session, created by {@code AppVaadinServlet}. Sign-in and logout move the Vaadin session
 * into a new servlet session ({@code VaadinService.reinitializeSession}), so what somebody learned about it before must
 * not lead into it afterwards. Vaadin leaves two such ways open, which this class closes.
 *
 * <ul>
 * <li>The push ID stays the same for the life of a {@link VaadinSession}, and it is all that Vaadin asks of a browser
 * that opens a page's push connection: it does not check the {@code Origin}. A script on another origin of the same
 * site, which gets the session cookie sent despite {@code SameSite=Lax}, could receive the signed-in page's updates
 * with a push ID from before the sign-in. {@link #renewPushId()} ends that for every push transport.
 * <li>A request that asks for a new page and waits for the session lock during the sign-in would go on in the signed-in
 * session, and its response would hold the new push ID and the page's security key. {@link #addUI} refuses it.
 * </ul>
 */
public class AppVaadinSession extends VaadinSession {

    private String pushId = newPushId();

    public AppVaadinSession(final VaadinService service) {
        super(service);
    }

    private static String newPushId() {
        return UUID.randomUUID().toString();
    }

    /**
     * Replaces the servlet session, which defeats session fixation, renews the push ID and closes the session's other
     * pages. Replacing it ends the old session, so a request opened under the old ID and still waiting on the session
     * lock cannot read or act on the signed-in (or signed-out) pages. {@code changeSessionId()} only renames the
     * session and leaves that request in it (measured: a concurrent request then reads the signed-in page).
     *
     * <p>
     * The current page's push connection is closed first, while its servlet session still exists. The server would not
     * notice the browser closing it afterwards, and the old page's unload would then wait a second for it, holding the
     * session lock while the next page loads (measured with Vaadin 25.4.0 and another push connection open in the
     * application). Push has to be off for that, or the next push would find no connection.
     *
     * <p>
     * Closing it needs the new push ID as well. The browser reconnects after five seconds if the next page has not
     * loaded by then; with the old ID Vaadin only tells it to reload, while with a valid one it blocks a server thread
     * and leaves the user on the old page (measured). The ID is renewed before the session is replaced, so that a
     * failed replacement does not leave the old one valid.
     *
     * <p>
     * {@code VaadinService.reinitializeSession} is deprecated for removal and used deliberately, because
     * {@code changeSessionId()} does not end the old session. Once Vaadin removes the method, whatever replaces it must
     * still end the old servlet session (see the "Session at sign-in" rule in {@code AGENTS.md}).
     */
    @SuppressWarnings("removal")
    static void renewSession(@Nullable final VaadinSession session) {
        final var request = VaadinServletRequest.getCurrent();
        final var current = UI.getCurrent();
        if (current != null) {
            current.getPushConfiguration().setPushMode(PushMode.DISABLED);
            current.getInternals().setPushConnection(null);
        }
        if (session instanceof final AppVaadinSession own) {
            own.renewPushId();
        }
        if (request != null) {
            VaadinService.reinitializeSession(request);
        }
        if (session != null) {
            for (final var ui : List.copyOf(session.getUIs())) {
                if (!ui.equals(current)) {
                    ui.close();
                }
            }
        }
    }

    @Override
    public String getPushId() {
        this.checkHasLock();
        return this.pushId;
    }

    /** Replaces the push ID; a push connection opened with the old one from now on is refused. */
    void renewPushId() {
        this.checkHasLock();
        this.pushId = newPushId();
    }

    /**
     * Adds a new page, unless the request that opens it belongs to a servlet session this session has since left.
     *
     * @param ui
     *            the page
     * @throws IllegalStateException
     *             if the servlet session of the current request ended while the request waited
     */
    @Override
    public void addUI(final UI ui) {
        final var request = VaadinRequest.getCurrent();
        if (request != null) {
            final var requested = request.getWrappedSession(false);
            final var own = this.getSession();
            if (requested == null || own == null || !requested.getId().equals(own.getId())) {
                throw new IllegalStateException("The session of this request ended while the request waited");
            }
        }
        super.addUI(ui);
    }
}
