package de.vptr.aimathtutor.event;

import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.function.Consumer;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.event.TransactionPhase;

import org.jboss.logging.Logger;

import de.vptr.aimathtutor.util.LogUtil;

/**
 * Bridge bean that forwards CDI {@link CommentCreatedEvent}s to programmatically registered listeners. Allows non-CDI
 * components (e.g. Vaadin layouts created with {@code new}) to observe comment creation events without becoming beans.
 * Listeners are called after the creating transaction has committed, so a listener that reads in its own transaction
 * sees the comment, and never for a create that rolls back.
 */
@ApplicationScoped
public class CommentCreatedEventBridge {

    private static final Logger LOG = Logger.getLogger(CommentCreatedEventBridge.class);

    private final Set<Consumer<CommentCreatedEvent>> listeners = new CopyOnWriteArraySet<>();

    /**
     * Registers a listener that will be invoked for every comment creation event.
     *
     * @param listener
     *            the consumer to add
     */
    public void addListener(final Consumer<CommentCreatedEvent> listener) {
        this.listeners.add(listener);
    }

    /**
     * Removes a previously registered listener.
     *
     * @param listener
     *            the consumer to remove
     */
    public void removeListener(final Consumer<CommentCreatedEvent> listener) {
        this.listeners.remove(listener);
    }

    void onCommentCreated(@Observes(during = TransactionPhase.AFTER_SUCCESS) final CommentCreatedEvent event) {
        for (final Consumer<CommentCreatedEvent> listener : this.listeners) {
            try {
                listener.accept(event);
            } catch (final Exception t) {
                LOG.errorf(t, "Listener %s failed handling event %s", LogUtil.safe(listener.getClass().getName()),
                        LogUtil.safe(event));
            }
        }
    }
}
