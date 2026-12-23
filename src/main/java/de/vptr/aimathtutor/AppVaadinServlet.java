package de.vptr.aimathtutor;

import jakarta.enterprise.inject.spi.BeanManager;
import jakarta.inject.Inject;
import jakarta.servlet.annotation.WebServlet;

import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.server.ServiceException;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinServletService;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.quarkus.QuarkusVaadinServlet;
import com.vaadin.quarkus.QuarkusVaadinServletService;

import de.vptr.aimathtutor.service.security.AppVaadinSession;

/**
 * The Vaadin servlet, registered in place of the extension's own so that every session is an {@link AppVaadinSession}.
 * The mapping and the settings are those the extension gives its own servlet.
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

    /** The extension's service, apart from the class of its sessions. */
    private static final class AppVaadinService extends QuarkusVaadinServletService {

        AppVaadinService(final AppVaadinServlet servlet, final DeploymentConfiguration configuration,
                final BeanManager beans) {
            super(servlet, configuration, beans);
        }

        @Override
        protected VaadinSession createVaadinSession(final VaadinRequest request) {
            return new AppVaadinSession(this);
        }
    }
}
