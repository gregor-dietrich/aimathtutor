package de.vptr.aimathtutor;

import java.io.IOException;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * A servlet outside Vaadin that opens an HTTP session, so tests can get a servlet response without the Vaadin frontend
 * bundle, which a fresh checkout lacks. It always adds a second cookie, {@code probe=1}, which hardening must leave
 * alone. The query parameter picks the mode:
 *
 * <ul>
 * <li>none: opens a session and answers 204;
 * <li>{@code check}: opens no session, and answers 200 with {@code present} when the request's session ID finds an
 * existing session, else {@code absent};
 * <li>{@code renew}: opens a session and changes its ID, which gives the response a new session cookie, then answers
 * 200 with a short text body;
 * <li>{@code error}: opens a session, then throws an unchecked exception, so the container answers 500;
 * <li>{@code senderror}: opens a session, then answers 500 through {@code sendError}.
 * </ul>
 */
@WebServlet(urlPatterns = "/session-probe")
public class SessionProbeServlet extends HttpServlet {

    @Override
    protected void doGet(final HttpServletRequest req, final HttpServletResponse resp) throws IOException {
        resp.addCookie(new Cookie("probe", "1"));
        if (req.getParameter("check") != null) {
            resp.setContentType("text/plain");
            resp.getWriter().write(req.getSession(false) == null ? "absent" : "present");
            return;
        }
        final var _ = req.getSession(true);
        if (req.getParameter("error") != null) {
            throw new IllegalStateException("probe error");
        }
        if (req.getParameter("senderror") != null) {
            resp.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
            return;
        }
        if (req.getParameter("renew") != null) {
            final var _ = req.changeSessionId();
            resp.setContentType("text/plain");
            resp.getWriter().write("renewed");
            return;
        }
        resp.setStatus(HttpServletResponse.SC_NO_CONTENT);
    }
}
