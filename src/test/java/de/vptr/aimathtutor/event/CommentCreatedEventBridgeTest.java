package de.vptr.aimathtutor.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import jakarta.enterprise.event.Event;
import jakarta.inject.Inject;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Tests that {@link CommentCreatedEventBridge} delivers only after the firing transaction has committed. The test
 * drives its own transactions and writes nothing to the database.
 */
@QuarkusTest
class CommentCreatedEventBridgeTest {

    @Inject
    CommentCreatedEventBridge bridge;

    @Inject
    Event<CommentCreatedEvent> events;

    private static CommentCreatedEvent newEvent() {
        return new CommentCreatedEvent(1L, 2L, 3L, "user", "content", LocalDateTime.now(ZoneId.systemDefault()));
    }

    @Test
    @DisplayName("listeners are called once, after the creating transaction commits")
    void testListenersCalledAfterCommit() {
        final List<CommentCreatedEvent> received = new CopyOnWriteArrayList<>();
        final Consumer<CommentCreatedEvent> listener = received::add;
        final var event = newEvent();
        this.bridge.addListener(listener);
        try {
            QuarkusTransaction.requiringNew().run(() -> {
                this.events.fire(event);
                assertTrue(received.isEmpty(), "not called while the transaction is open");
            });
            assertEquals(List.of(event), received, "called exactly once, with that event, after the commit");
        } finally {
            this.bridge.removeListener(listener);
        }
    }

    @Test
    @DisplayName("listeners are never called for a create that rolls back")
    void testListenersNotCalledOnRollback() {
        final List<CommentCreatedEvent> received = new CopyOnWriteArrayList<>();
        final Consumer<CommentCreatedEvent> listener = received::add;
        this.bridge.addListener(listener);
        try {
            QuarkusTransaction.begin();
            this.events.fire(newEvent());
            QuarkusTransaction.rollback();
            assertTrue(received.isEmpty(), "never called after a rollback");
        } finally {
            this.bridge.removeListener(listener);
        }
    }
}
