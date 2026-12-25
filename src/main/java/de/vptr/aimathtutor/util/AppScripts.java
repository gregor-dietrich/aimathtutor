package de.vptr.aimathtutor.util;

import org.eclipse.microprofile.config.ConfigProvider;

import com.vaadin.flow.component.page.Page;

/**
 * Loads the application's own scripts into a page.
 */
public final class AppScripts {

    private AppScripts() {
        // Utility class
    }

    /**
     * Loads a script from a URL that names the application's version. A browser may use its copy of a URL for an hour
     * without asking, so under a URL that never changes, a page could run the script of the release before an upgrade.
     * Builds of the same version share the URL, and a signed-in user can read the version from it.
     *
     * @param page
     *            the page that needs the script
     * @param path
     *            the script's path on the server
     */
    public static void load(final Page page, final String path) {
        // Quarkus sets it to the project's version, but leaves it unset in tests
        final var version = ConfigProvider.getConfig().getOptionalValue("quarkus.application.version", String.class);
        page.addJavaScript(version.map(value -> path + "?v=" + value).orElse(path));
    }
}
