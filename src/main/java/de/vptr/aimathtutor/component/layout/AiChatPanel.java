package de.vptr.aimathtutor.component.layout;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.annotation.Nullable;

import org.jboss.logging.Logger;

import com.vaadin.flow.component.Key;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H4;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.data.value.ValueChangeMode;

import de.vptr.aimathtutor.dto.ChatMessageDto;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.AppStyles;
import de.vptr.aimathtutor.util.LogUtil;

/**
 * Reusable AI chat panel component for displaying chat messages and handling user input. This component is designed to
 * be used as a right-side panel (30% width) with proper styling and layout that matches across all views. Provides a
 * chat-style interface with proper message alignment and styling.
 */
public class AiChatPanel extends VerticalLayout {

    private static final Logger LOG = Logger.getLogger(AiChatPanel.class);

    private final VerticalLayout chatHistoryPanel;
    private final TextField chatInput;
    private final Button sendButton;
    private final MessageSendListener messageSendListener;
    private String userAvatarEmoji = AppConstants.AVATAR_DEFAULT_USER;
    private String tutorAvatarEmoji = AppConstants.AVATAR_DEFAULT_TUTOR;
    @Nullable
    private HorizontalLayout currentTypingIndicator; // Track current typing indicator
    private final AtomicInteger pendingRequestsCount = new AtomicInteger(0); // Track number of pending AI requests

    /**
     * Callback interface for handling message sends.
     */
    @FunctionalInterface
    public interface MessageSendListener {
        void onMessageSend(String message);
    }

    /**
     * Creates a new AI chat panel.
     *
     * @param messageSendListener
     *            Callback to invoke when user sends a message
     */
    public AiChatPanel(final MessageSendListener messageSendListener) {
        this(messageSendListener, AppConstants.AVATAR_DEFAULT_USER, AppConstants.AVATAR_DEFAULT_TUTOR);
    }

    /**
     * Creates a new AI chat panel with custom avatars.
     *
     * @param messageSendListener
     *            Callback to invoke when user sends a message
     * @param userAvatarEmoji
     *            The emoji to use for user messages
     * @param tutorAvatarEmoji
     *            The emoji to use for AI tutor messages
     */
    public AiChatPanel(final MessageSendListener messageSendListener, final String userAvatarEmoji,
            final String tutorAvatarEmoji) {
        this.messageSendListener = messageSendListener;
        this.userAvatarEmoji = userAvatarEmoji != null ? userAvatarEmoji : AppConstants.AVATAR_DEFAULT_USER;
        this.tutorAvatarEmoji = tutorAvatarEmoji != null ? tutorAvatarEmoji : AppConstants.AVATAR_DEFAULT_TUTOR;

        // Apply right panel styling
        this.setWidth("30%");
        this.setSpacing(true);
        this.setPadding(true);
        this.getStyle().set("background-color", "var(--vaadin-background-container)")
                .set("border-left", "1px solid var(--vaadin-border-color-secondary)").set("display", "flex")
                .set("flex-direction", "column").set("position", "sticky").set("top", "0").set("height", "100vh")
                .set("overflow", "hidden");

        // Correct the height so the panel fills exactly from its rendered top to the
        // viewport bottom. Without this, height:100vh overshoots by the topbar height
        // and the input area is initially hidden below the fold.
        this.addAttachListener(e -> {
            final var page = e.getUI().getPage();
            page.addJavaScript("/js/katex-init.js");
            page.executeJs("setTimeout(function(){" + "  var el=$0; var rect=el.getBoundingClientRect();"
                    + "  el.style.height=(window.innerHeight-rect.top)+'px';" + "},0);", this.getElement());
        });

        // Chat header
        final var chatHeader = new H4("AI Tutor Chat");
        chatHeader.getStyle().set("margin-top", "0").set("flex-shrink", "0");

        // Chat history panel
        this.chatHistoryPanel = new VerticalLayout();
        this.chatHistoryPanel.setSpacing(true);
        this.chatHistoryPanel.setPadding(false);
        this.chatHistoryPanel.setDefaultHorizontalComponentAlignment(Alignment.STRETCH);
        this.chatHistoryPanel.addClassName(AppStyles.INSET_PANEL);
        this.chatHistoryPanel.getStyle().set("flex-grow", "1") // Grow to fill available space
                .set("flex-shrink", "1") // Allow shrinking if needed
                .set("overflow-y", "auto") // Only the history scrolls
                .set("min-height", "0"); // Important for flex shrinking

        // Chat input area
        this.chatInput = new TextField();
        this.chatInput.setPlaceholder("Ask me a question...");
        this.chatInput.setWidthFull();
        this.chatInput.setValueChangeMode(ValueChangeMode.EAGER);

        this.sendButton = new Button("Send", VaadinIcon.PAPERPLANE.create());
        this.sendButton.addThemeVariants(ButtonVariant.PRIMARY);
        this.sendButton.setEnabled(false);
        this.sendButton.addClickListener(e -> this.handleSend());

        // Set up value change listener after sendButton is initialized
        this.chatInput.addValueChangeListener(e -> this.sendButton.setEnabled(!e.getValue().isBlank()));

        // Allow Enter key to send
        this.chatInput.addKeyPressListener(Key.ENTER, e -> {
            if (!this.chatInput.isEmpty()) {
                this.handleSend();
            }
        });

        final var inputLayout = new HorizontalLayout(this.chatInput, this.sendButton);
        inputLayout.setWidthFull();
        inputLayout.setSpacing(true);
        inputLayout.setAlignItems(Alignment.END);
        inputLayout.getStyle().set("flex-shrink", "0"); // Don't shrink input area
        this.chatInput.getStyle().set("flex-grow", "1");

        this.add(chatHeader, this.chatHistoryPanel, inputLayout);
        this.setFlexGrow(1, this.chatHistoryPanel); // Let chat history grow to fill space
    }

    /**
     * Handles sending a message.
     */
    private void handleSend() {
        final String message = this.chatInput.getValue().trim();
        if (message.isEmpty()) {
            return;
        }

        // Clear input and disable button
        this.chatInput.clear();
        this.sendButton.setEnabled(false);

        // Notify listener
        if (this.messageSendListener != null) {
            this.messageSendListener.onMessageSend(message);
        }
    }

    /**
     * Adds a chat message to the chat panel.
     *
     * @param message
     *            The message to add
     */
    public void addMessage(final ChatMessageDto message) {
        final var _ = UI.getCurrent().access(() -> {
            // Outer container for the entire message row (avatar + bubble)
            final var messageRow = new HorizontalLayout();
            messageRow.setWidthFull();
            messageRow.setSpacing(true);
            messageRow.setPadding(false);
            messageRow.getStyle().set("margin-bottom", "var(--vaadin-gap-s)");

            // Avatar label (outside bubble)
            final var avatarLabel = new Span();
            avatarLabel.getStyle().set("font-size", "1.5rem").set("flex-shrink", "0").set("align-self", "flex-end");

            // Message bubble
            final var messageDiv = new Div();
            messageDiv.addClassName(AppStyles.CHAT_BUBBLE);

            if (message.sender == ChatMessageDto.Sender.AI
                    && message.messageType != ChatMessageDto.MessageType.SYSTEM) {
                // AI feedback/answer text may contain LaTeX math ($...$, $$...$$).
                // Render it with KaTeX. textContent is set client-side first, so
                // it is XSS-safe and degrades gracefully if KaTeX fails to load.
                final var mathContent = new Div();
                mathContent.getStyle().set("margin", "0").set("white-space", "pre-wrap");
                messageDiv.add(mathContent);
                final var text = message.message != null ? message.message : "";
                UI.getCurrent().getPage().executeJs("if (typeof window.aiMathRender === 'function') {"
                        + "  window.aiMathRender($0, $1);" + "} else {" + "  $0.textContent = $1;" + "}",
                        mathContent.getElement(), text);
            } else {
                final var messagePara = new Paragraph(Objects.toString(message.message, ""));
                messagePara.getStyle().set("margin", "0").set("white-space", "pre-wrap");
                messageDiv.add(messagePara);
            }

            // Style based on sender
            if (message.sender == ChatMessageDto.Sender.USER) {
                // User messages: right-aligned, avatar on right
                messageRow.setJustifyContentMode(JustifyContentMode.END);
                avatarLabel.setText(this.userAvatarEmoji);
                messageDiv.addClassName(AppStyles.CHAT_BUBBLE_USER);
                messageRow.add(messageDiv, avatarLabel);
            } else if (message.messageType == ChatMessageDto.MessageType.SYSTEM) {
                // System messages: centered, no avatar
                messageRow.setJustifyContentMode(JustifyContentMode.CENTER);
                messageDiv.addClassName(AppStyles.CHAT_BUBBLE_SYSTEM);
                messageRow.add(messageDiv);
            } else {
                // AI messages: left-aligned, avatar on left
                messageRow.setJustifyContentMode(JustifyContentMode.START);
                avatarLabel.setText(this.tutorAvatarEmoji);
                messageDiv.addClassName(AppStyles.CHAT_BUBBLE_TUTOR);
                messageRow.add(avatarLabel, messageDiv);
            }

            this.chatHistoryPanel.add(messageRow);

            // Auto-scroll to bottom
            UI.getCurrent().getPage().executeJs("const panel = $0; panel.scrollTop = panel.scrollHeight;",
                    this.chatHistoryPanel.getElement());

            // Limit chat history to 20 messages
            if (this.chatHistoryPanel.getComponentCount() > 20) {
                this.chatHistoryPanel.remove(this.chatHistoryPanel.getComponentAt(0));
            }
        });
    }

    /**
     * Shows a typing indicator (simple version that doesn't require tracking the indicator). Increments the pending
     * requests counter and only creates indicator if none exists. The row is added when the queued UI command runs, and
     * only if it is still the tracked one: a {@link #clearMessages()} in between drops it. This method is synchronized
     * to prevent race conditions when called from multiple async callbacks.
     */
    public synchronized void showTypingIndicator() {
        this.pendingRequestsCount.incrementAndGet();

        // Only create indicator if one doesn't already exist
        if (this.currentTypingIndicator == null) {
            // Assign before queueing: the command must find the field set
            final var typingRow = this.buildTypingIndicator();
            this.currentTypingIndicator = typingRow;
            final var _ = UI.getCurrent().access(() -> {
                synchronized (this) {
                    if (!typingRow.equals(this.currentTypingIndicator)) {
                        return;
                    }
                }
                this.chatHistoryPanel.add(typingRow);
                // Auto-scroll to bottom
                UI.getCurrent().getPage().executeJs("const panel = $0; panel.scrollTop = panel.scrollHeight;",
                        this.chatHistoryPanel.getElement());
            });
        }
    }

    /**
     * Builds the typing indicator row without adding it to the panel.
     *
     * @return The typing indicator component
     */
    private HorizontalLayout buildTypingIndicator() {
        final var typingRow = new HorizontalLayout();
        typingRow.setWidthFull();
        typingRow.setSpacing(true);
        typingRow.setPadding(false);
        typingRow.setJustifyContentMode(JustifyContentMode.START);
        typingRow.getStyle().set("margin-bottom", "var(--vaadin-gap-s)");

        // Avatar
        final var avatarLabel = new Span(this.tutorAvatarEmoji);
        avatarLabel.getStyle().set("font-size", "1.5rem").set("flex-shrink", "0").set("align-self", "flex-end");

        // Typing indicator
        final var typingDiv = new Div();
        typingDiv.addClassNames(AppStyles.CHAT_BUBBLE, AppStyles.CHAT_BUBBLE_TUTOR);

        final var typingText = new Span("typing...");
        typingText.getStyle().set("font-style", "italic").set("color", "var(--vaadin-text-color-secondary)")
                .set("animation", "pulse 1.5s ease-in-out infinite");
        typingDiv.add(typingText);

        typingRow.add(avatarLabel, typingDiv);
        return typingRow;
    }

    /**
     * Hides the typing indicator (simple version that uses tracked indicator). Decrements the pending requests counter
     * and only removes indicator when counter reaches zero. This method is synchronized to prevent race conditions when
     * called from multiple async callbacks.
     */
    public synchronized void hideTypingIndicator() {
        // Decrement counter (ensure it doesn't go negative)
        final var count = this.pendingRequestsCount.updateAndGet(c -> c > 0 ? c - 1 : 0);

        // Only remove indicator when all pending requests are complete
        if (count == 0) {
            final var indicatorToRemove = this.currentTypingIndicator;
            if (indicatorToRemove != null) {
                // Clear reference immediately within synchronized block to prevent
                // another thread from seeing stale reference
                this.currentTypingIndicator = null;
                final var _ = UI.getCurrent().access(() -> {
                    try {
                        this.chatHistoryPanel.remove(indicatorToRemove);
                    } catch (final Exception e) {
                        LOG.tracef("Typing indicator removal race: %s", LogUtil.safe(indicatorToRemove));
                    }
                });

            }
        }
    }

    /**
     * Clears all messages from the chat panel, and the typing indicator with its count of pending requests.
     */
    public synchronized void clearMessages() {
        this.chatHistoryPanel.removeAll();
        this.pendingRequestsCount.set(0);
        this.currentTypingIndicator = null;
    }
}
