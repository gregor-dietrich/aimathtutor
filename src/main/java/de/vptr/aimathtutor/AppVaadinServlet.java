package de.vptr.aimathtutor;

import jakarta.annotation.Nullable;
import jakarta.enterprise.inject.spi.BeanManager;
import jakarta.inject.Inject;
import jakarta.servlet.annotation.WebServlet;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.server.ServiceException;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinServletResponse;
import com.vaadin.flow.server.VaadinServletService;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.server.communication.IndexHtmlResponse;
import com.vaadin.quarkus.QuarkusVaadinServlet;
import com.vaadin.quarkus.QuarkusVaadinServletService;

import de.vptr.aimathtutor.service.security.AppVaadinSession;

/**
 * The Vaadin servlet, registered in place of the extension's own to run {@link AppVaadinService}. The mapping and the
 * settings are those the extension gives its own servlet.
 */
@WebServlet(urlPatterns = "/*", asyncSupported = true, loadOnStartup = 1)
public class AppVaadinServlet extends QuarkusVaadinServlet {

    @Inject
    transient BeanManager beans;

    @Override
    protected VaadinServletService createServletService(final DeploymentConfiguration configuration)
            throws ServiceException {
        final var service = new AppVaadinService(this, configuration, this.beans);
        service.init();
        return service;
    }

    /**
     * The extension's service, apart from the class of its sessions, the nonce on its pages and the lookup of a page
     * after its session ended.
     */
    private static final class AppVaadinService extends QuarkusVaadinServletService {

        AppVaadinService(final AppVaadinServlet servlet, final DeploymentConfiguration configuration,
                final BeanManager beans) {
            super(servlet, configuration, beans);
        }

        @Override
        protected VaadinSession createVaadinSession(final VaadinRequest request) {
            return new AppVaadinSession(this);
        }

        /** Adds the page's nonce after the page listeners, so that the inline scripts they insert get it too. */
        @Override
        public void modifyIndexHtmlResponse(final IndexHtmlResponse response) {
            super.modifyIndexHtmlResponse(response);
            InlineScriptNonce.add(response.getDocument(), (VaadinServletResponse) response.getVaadinResponse());
        }

        /**
         * Finds the page a request belongs to, which is none for an HTTP request whose servlet session ended while it
         * waited, as at a sign-in. Vaadin would open a new servlet session for it, and the answer's cookie would
         * replace the signed-in one in the browser (measured).
         */
        @Override
        @Nullable
        public UI findUI(final VaadinRequest request) {
            if (request.getWrappedSession(false) == null) {
                UI.setCurrent(null);
                return null;
            }
            return super.findUI(request);
        }
    }
}
