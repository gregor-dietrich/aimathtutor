package de.vptr.aimathtutor;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * A servlet outside Vaadin that opens an HTTP session, so tests can get a servlet response without the Vaadin frontend
 * bundle, which a fresh checkout lacks.
 */
@WebServlet(urlPatterns = "/session-probe")
public class SessionProbeServlet extends HttpServlet {

    @Override
    protected void doGet(final HttpServletRequest req, final HttpServletResponse resp) {
        final var _ = req.getSession(true);
        resp.setStatus(HttpServletResponse.SC_NO_CONTENT);
    }
}
