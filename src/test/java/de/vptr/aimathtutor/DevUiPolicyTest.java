package de.vptr.aimathtutor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;

import io.quarkus.arc.Arc;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.vertx.http.runtime.filters.Filters;
import io.vertx.core.Handler;
import io.vertx.core.MultiMap;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.ext.web.RoutingContext;

@QuarkusTest
@DisplayName("DevUiPolicy")
class DevUiPolicyTest {

    @ParameterizedTest(name = "{0}")
    @CsvSource({ "/q/dev-ui, true", "/q/dev-ui/, true", "/q/dev-ui/extensions, true", "/q/health, false",
            "/login, false", "/q/dev-uix, false" })
    @DisplayName("only the Dev UI's paths get its policy")
    void testReplacesPolicyOfDevUiPathsOnly(final String path, final boolean replaced) {
        final var headers = MultiMap.caseInsensitiveMultiMap().add("Content-Security-Policy", "fixed");
        final var response = mock(HttpServerResponse.class);
        when(response.headers()).thenReturn(headers);
        final var context = mock(RoutingContext.class);
        when(context.normalizedPath()).thenReturn(path);
        when(context.response()).thenReturn(response);

        filter().handle(context);

        assertEquals(replaced
                ? "default-src 'self' 'unsafe-inline' 'unsafe-eval' data:; object-src 'none'; base-uri 'self'; "
                        + "frame-ancestors 'none';"
                : "fixed", String.join("|", headers.getAll("Content-Security-Policy")));
        verify(context).next();
    }

    @SuppressWarnings("unchecked")
    private static Handler<RoutingContext> filter() {
        final var filters = mock(Filters.class);
        final ArgumentCaptor<Handler<RoutingContext>> handler = ArgumentCaptor.forClass(Handler.class);
        new DevUiPolicy().register(filters);
        verify(filters).register(handler.capture(), anyInt());
        return handler.getValue();
    }

    @Test
    @DisplayName("outside the dev profile the filter is not registered")
    void testNotRegisteredOutsideDevProfile() {
        assertTrue(Arc.container().instance(ErrorResponseHeaders.class).isAvailable(), "a filter bean is found");
        assertFalse(Arc.container().instance(DevUiPolicy.class).isAvailable());
    }
}
