package de.vptr.aimathtutor.util;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.page.Page;

import de.vptr.aimathtutor.component.layout.AiChatPanel;

/**
 * Checks the URLs a page loads the application's scripts from. Quarkus leaves the application's version unset in tests,
 * so a test that needs one sets it.
 */
@DisplayName("AppScripts")
class AppScriptsTest {

    private static final String VERSION = "quarkus.application.version";

    @AfterEach
    void tearDown() {
        System.clearProperty(VERSION);
    }

    /** Attaches the component to a page of its own. */
    private static Page attach(final Component component) {
        final var page = mock(Page.class);
        new UI() {
            @Override
            public Page getPage() {
                return page;
            }
        }.add(component);
        return page;
    }

    private static void assertCanvasScript(final String url) {
        final var view = new Div();
        final var page = attach(view);
        GraspableMathConnector.start(view);
        verify(page).addJavaScript(url);
    }

    private static void assertChatScript(final String url) {
        verify(attach(new AiChatPanel(message -> {
        }))).addJavaScript(url);
    }

    @Test
    @DisplayName("the canvas and the chat script are loaded from a URL that changes with the release")
    void testScriptUrls_nameTheVersion() {
        System.setProperty(VERSION, "5.0.0");
        assertCanvasScript("/js/graspable-math-init.js?v=5.0.0");
        assertChatScript("/js/katex-init.js?v=5.0.0");

        System.setProperty(VERSION, "5.0.1");
        assertCanvasScript("/js/graspable-math-init.js?v=5.0.1");
        assertChatScript("/js/katex-init.js?v=5.0.1");
    }

    @Test
    @DisplayName("without a version, as in tests, a script is loaded from its plain URL")
    void testScriptUrls_withoutVersion() {
        assertCanvasScript("/js/graspable-math-init.js");
        assertChatScript("/js/katex-init.js");
    }
}
