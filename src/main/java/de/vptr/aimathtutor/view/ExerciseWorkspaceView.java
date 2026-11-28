package de.vptr.aimathtutor.view;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.annotation.Nullable;
import jakarta.inject.Inject;

import org.jboss.logging.Logger;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.ClientCallable;
import com.vaadin.flow.component.DetachEvent;
import com.vaadin.flow.component.Text;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.H4;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;

import de.vptr.aimathtutor.component.DifficultyBadge;
import de.vptr.aimathtutor.component.layout.AiChatPanel;
import de.vptr.aimathtutor.component.layout.CommentsPanel;
import de.vptr.aimathtutor.dto.AiFeedbackDto;
import de.vptr.aimathtutor.dto.ChatMessageDto;
import de.vptr.aimathtutor.dto.ConversationContextDto;
import de.vptr.aimathtutor.dto.ExerciseViewDto;
import de.vptr.aimathtutor.dto.GraspableEventDto;
import de.vptr.aimathtutor.service.ExerciseService;
import de.vptr.aimathtutor.service.GraspableMathService;
import de.vptr.aimathtutor.service.ai.AiTutorService;
import de.vptr.aimathtutor.service.security.AuthService;
import de.vptr.aimathtutor.util.AiChatUtil;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.AppStyles;
import de.vptr.aimathtutor.util.ExerciseHintUtil;
import de.vptr.aimathtutor.util.GraspableEventFactory;
import de.vptr.aimathtutor.util.GraspableMathConnector;
import de.vptr.aimathtutor.util.LogUtil;
import de.vptr.aimathtutor.util.NotificationUtil;
import de.vptr.aimathtutor.util.ServiceRejectionUtil;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

/**
 * ExerciseWorkspaceView - Student-facing view for working on specific exercises with integrated Graspable Math
 * workspace and AI tutor feedback. Uses the updated Graspable Math API with external JavaScript.
 */
@Route(value = "exercise/:exerciseId", layout = MainLayout.class)
@PageTitle("Exercise Workspace")
@SuppressWarnings("NullAway")
@SuppressFBWarnings(value = "NP_NULL_ON_SOME_PATH",
        justification = "Vaadin lifecycle: fields are built before these methods run")
public class ExerciseWorkspaceView extends HorizontalLayout implements BeforeEnterObserver {
    private static final Logger LOG = Logger.getLogger(ExerciseWorkspaceView.class);

    @Inject
    private transient ExerciseService exerciseService;

    @Inject
    private transient AiTutorService aiTutorService;

    @Inject
    private transient GraspableMathService graspableMathService;

    @Inject
    private transient AuthService authService;

    @Nullable
    private transient Long exerciseId;
    @Nullable
    private transient ExerciseViewDto exercise;
    @Nullable
    private transient String currentSessionId;
    private transient int hintCount = 0;
    // volatile only satisfies SpotBugs AT_STALE_THREAD_WRITE_OF_PRIMITIVE; every access is on the UI thread
    private transient volatile boolean problemSolved = false;
    private final transient ConversationContextDto conversationContext = new ConversationContextDto();

    // UI Components
    @Nullable
    private transient Div graspableCanvas;
    @Nullable
    private transient AiChatPanel chatPanel;
    @Nullable
    private transient CommentsPanel commentsPanel;
    @Nullable
    private transient VerticalLayout hintsPanel;
    @Nullable
    private transient Button requestHintButton;
    @Nullable
    private transient Button backButton;
    @Nullable
    private transient String currentExpression;
    // Re-entry guard: Vaadin reuses this view instance when navigating between two
    // /exercise/:exerciseId routes (only the parameter changes), so beforeEnter fires
    // again on the same instance. Tracks which exercise the UI was built for.
    @Nullable
    private transient String initializedExercisePublicId;
    private final transient ConcurrentHashMap<String, CompletableFuture<?>> pendingAsyncFutures =
            new ConcurrentHashMap<>();

    /**
     * Called before navigation occurs. Extracts exercise ID from route, loads exercise data, initializes session ID,
     * validates exercise is published/commentable, and builds workspace UI. Redirects to lessons view if exercise not
     * found or invalid.
     *
     * @param event
     *            the before enter navigation event
     */
    @Override
    public void beforeEnter(final BeforeEnterEvent event) {
        // Extract exerciseId from route parameters
        final var params = event.getRouteParameters();
        final var exerciseIdParam = params.get("exerciseId");

        if (exerciseIdParam.isEmpty()) {
            NotificationUtil.showError("Exercise ID is required");
            event.rerouteTo(LessonsView.class);
            return;
        }

        final String exercisePublicId = exerciseIdParam.get();
        if (exercisePublicId.isBlank()) {
            NotificationUtil.showError("Invalid exercise ID");
            event.rerouteTo(LessonsView.class);
            return;
        }

        // Load exercise from database
        final Optional<ExerciseViewDto> exerciseOpt = this.exerciseService.findByPublicId(exercisePublicId);
        if (exerciseOpt.isEmpty()) {
            NotificationUtil.showError("Exercise not found");
            event.rerouteTo(LessonsView.class);
            return;
        }

        this.exercise = exerciseOpt.get();
        this.exerciseId = Objects.requireNonNull(this.exercise.id);

        // Check if exercise is published (students can only see published exercises)
        if (!Boolean.TRUE.equals(this.exercise.published)) {
            NotificationUtil.showError("This exercise is not available");
            event.rerouteTo(LessonsView.class);
            return;
        }

        // Skip rebuilding when re-entering the same exercise on this instance; a different
        // exercise id rebuilds the UI from scratch (initializeView clears previous content).
        if (exercisePublicId.equals(this.initializedExercisePublicId)) {
            return;
        }
        this.initializedExercisePublicId = exercisePublicId;

        // Initialize the view (supports both Graspable and non-Graspable exercises)
        this.initializeView(event);
    }

    private void initializeView(final BeforeEnterEvent event) {
        this.resetForNewExercise();

        // Create session for this exercise
        if (!this.startSession(event)) {
            return;
        }

        // Left side: Exercise content and Graspable Math canvas (70%)
        final var leftPanel = new VerticalLayout();
        leftPanel.setWidthFull();
        leftPanel.setSpacing(true);
        leftPanel.setPadding(true);
        leftPanel.getStyle().set("width", "70%");

        final var header = this.createHeader();
        final var hintsSection = this.createHintsSection();
        this.addExerciseContent(leftPanel, header, hintsSection);

        if (Boolean.TRUE.equals(this.exercise.commentable)) {
            this.addCommentsSection(leftPanel);
        }

        // Right side: AI Chat panel with built-in styling (30%)
        final var avatars = AiChatUtil.getAvatars(this.authService.getCurrentUserEntity());
        this.chatPanel = new AiChatPanel(this::handleUserQuestion, avatars.userAvatar(), avatars.tutorAvatar());

        // Add welcome message
        this.chatPanel.addMessage(ChatMessageDto
                .system("Work on the problem and I'll provide feedback. Feel free to ask questions anytime!"));

        // Main layout: 70% for exercise + graspable + comments, 30% for chat
        final var mainContentLayout = new HorizontalLayout();
        mainContentLayout.setWidthFull();
        mainContentLayout.setSpacing(false);
        mainContentLayout.setPadding(false);
        mainContentLayout.setFlexGrow(1, leftPanel);
        mainContentLayout.add(leftPanel, this.chatPanel);

        this.add(mainContentLayout);
    }

    private void resetForNewExercise() {
        // Cancel callbacks from the previous exercise so they cannot touch the rebuilt
        // UI or log with a stale sessionId, and drop the old AI conversation history.
        this.cancelPendingAsyncFutures();
        this.currentSessionId = null;
        this.conversationContext.clear();
        this.removeAll();
        this.hintCount = 0;
        this.problemSolved = false;
        this.currentExpression = null;

        this.setWidthFull();
        this.setSpacing(false);
        this.setPadding(false);
        this.setAlignItems(Alignment.STRETCH);
    }

    /**
     * Creates the session for the exercise. If that fails or is refused, the user is sent back to the lessons view.
     *
     * @return false if no session was created
     */
    private boolean startSession(final BeforeEnterEvent event) {
        final String createdSessionId;
        try {
            createdSessionId = ServiceRejectionUtil.callOrShowRejection(
                    () -> this.graspableMathService.createSession(Objects.requireNonNull(this.exerciseId)));
        } catch (final Exception e) {
            LOG.error("Failed to create session", e);
            NotificationUtil.showError("The exercise session could not be started");
            this.initializedExercisePublicId = null;
            event.rerouteTo(LessonsView.class);
            return false;
        }
        if (createdSessionId == null) {
            // Refused, and the rejection was shown (a session that ended reloads to login)
            this.initializedExercisePublicId = null;
            event.rerouteTo(LessonsView.class);
            return false;
        }
        this.currentSessionId = createdSessionId;
        return true;
    }

    /** Creates the exercise header: title, back button, difficulty badge, completion status and instructions. */
    private VerticalLayout createHeader() {
        final var header = new VerticalLayout();
        header.setSpacing(false);
        header.setPadding(false);

        final var titleLayout = new HorizontalLayout();
        titleLayout.setWidthFull();
        titleLayout.setJustifyContentMode(JustifyContentMode.BETWEEN);
        titleLayout.setAlignItems(Alignment.CENTER);
        titleLayout.setSpacing(true);

        final var titleSection = new VerticalLayout();
        titleSection.setPadding(false);
        titleSection.setSpacing(false);

        final var title = new H2(this.exercise.title);
        title.getStyle().set("margin", "0");
        titleSection.add(title);

        // Add difficulty badge right under the title
        if (this.exercise.graspableDifficulty != null) {
            final var badge = new DifficultyBadge("Difficulty: " + this.exercise.graspableDifficulty.getValue(),
                    this.exercise.graspableDifficulty);
            badge.getStyle().set("margin-top", "0.5rem");
            titleSection.add(badge);
        }

        this.backButton = new Button("← Back to Exercises", ignored -> {
            final var ui = this.getUI().orElse(null);
            if (ui != null) {
                ui.navigate(LessonsView.class);
            }
        });
        this.backButton.addThemeVariants(ButtonVariant.TERTIARY);

        titleLayout.add(titleSection, this.backButton);
        titleLayout.setFlexGrow(1, titleSection);
        header.add(titleLayout);

        // Completion status indicator (if applicable)
        if (Boolean.TRUE.equals(this.exercise.userCompleted)) {
            header.add(this.createCompletionInfo());
        }

        // Exercise content/instructions in a separate section
        if (this.exercise.content != null && !this.exercise.content.isBlank()) {
            header.add(this.createInstructionsSection());
        }
        return header;
    }

    private Paragraph createCompletionInfo() {
        final var completionInfo = new Paragraph();
        completionInfo.getStyle().set("color", AppStyles.SUCCESS).set("font-weight", "500").set("margin",
                "0.5rem 0 0 0");
        final String pluralSuffix =
                this.exercise.userCompletionCount != null && this.exercise.userCompletionCount > 1 ? "times" : "time";
        completionInfo.setText("✓ You have completed this exercise "
                + (this.exercise.userCompletionCount != null ? this.exercise.userCompletionCount : 1) + " "
                + pluralSuffix);
        return completionInfo;
    }

    private VerticalLayout createInstructionsSection() {
        final var contentSection = new VerticalLayout();
        contentSection.setPadding(true);
        contentSection.setSpacing(true);
        contentSection.getStyle().set("background-color", "var(--vaadin-background-container)")
                .set("border", "1px solid var(--vaadin-border-color-secondary)")
                .set("border-radius", "var(--vaadin-radius-m)").set("margin-top", "1rem");

        final var instructionsHeader = new H4("Instructions");
        instructionsHeader.getStyle().set("margin-top", "0");
        contentSection.add(instructionsHeader);

        final var contentDiv = new Div();
        contentDiv.getStyle().set("white-space", "pre-wrap");
        contentDiv.add(new Text(this.exercise.content));
        contentSection.add(contentDiv);
        return contentSection;
    }

    /** Creates the hints section (below the canvas, or below the notice when Graspable Math is off). */
    private VerticalLayout createHintsSection() {
        final var hintsHeader = new H4("Hints");
        this.hintsPanel = new VerticalLayout();
        this.hintsPanel.setSpacing(true);
        this.hintsPanel.setPadding(true);
        this.hintsPanel.addClassName(AppStyles.INSET_PANEL);

        this.requestHintButton = new Button("Request Hint", ignored -> this.showNextHint());
        this.requestHintButton.addThemeVariants(ButtonVariant.PRIMARY);

        final var hintsSection = new VerticalLayout(hintsHeader, this.hintsPanel, this.requestHintButton);
        hintsSection.setSpacing(true);
        hintsSection.setPadding(false);
        hintsSection.setWidthFull();
        return hintsSection;
    }

    /** Adds the exercise content to the left panel, with the canvas only if Graspable Math is enabled. */
    private void addExerciseContent(final VerticalLayout leftPanel, final VerticalLayout header,
            final VerticalLayout hintsSection) {
        if (Boolean.TRUE.equals(this.exercise.graspableEnabled)) {
            this.graspableCanvas = GraspableMathConnector.createCanvas();

            leftPanel.add(header, this.graspableCanvas, hintsSection);
        } else {
            // For non-Graspable exercises, just show the instructions
            leftPanel.add(header);

            // Add a notice that this is a non-interactive exercise
            final var noticeDiv = new Div();
            noticeDiv.addClassName(AppStyles.INSET_PANEL);
            noticeDiv.getStyle().set("padding", "1rem").set("margin-top", "1rem");
            noticeDiv.add(
                    new Paragraph("This is a reading/study exercise. Review the content above and use the AI tutor "
                            + "if you have questions."));
            leftPanel.add(noticeDiv, hintsSection);
        }
    }

    /** Adds the comments panel (full width, below canvas) with its header to the left panel. */
    private void addCommentsSection(final VerticalLayout leftPanel) {
        this.commentsPanel = new CommentsPanel(Objects.requireNonNull(this.exerciseId),
                Objects.requireNonNull(this.exercise.publicId), Objects.requireNonNull(this.currentSessionId),
                Objects.requireNonNull(this.authService.getUserId()));
        this.commentsPanel.getStyle().set("margin-top", "1rem");

        final var commentsHeader = new H4("Discussion");
        commentsHeader.getStyle().set("margin-top", "1.5rem");
        leftPanel.add(commentsHeader, this.commentsPanel);
    }

    /**
     * Attaches event listener when view is added to the UI tree. Initializes Graspable Math JavaScript widget if
     * enabled for the exercise.
     *
     * @param attachEvent
     *            the attach event containing lifecycle information
     */
    @Override
    protected void onAttach(final AttachEvent attachEvent) {
        super.onAttach(attachEvent);

        // Initialize Graspable Math widget using external JavaScript (only if enabled)
        if (this.currentSessionId != null && Boolean.TRUE.equals(this.exercise.graspableEnabled)) {
            this.initializeGraspableMath();
        }
    }

    @Override
    protected void onDetach(final DetachEvent detachEvent) {
        // Use detachEvent.getUI(), NOT getUI() — may return empty during detach.
        this.cancelPendingAsyncFutures();
        // Nullify the JS connector to prevent stale callbacks
        final var ui = detachEvent.getUI();
        if (ui != null) {
            ui.getPage().executeJs("if (window.graspableViewConnector) { window.graspableViewConnector = null; }");
        }
        super.onDetach(detachEvent);
    }

    private void cancelPendingAsyncFutures() {
        this.pendingAsyncFutures.values().forEach(future -> {
            if (future != null && !future.isDone()) {
                future.cancel(true);
            }
        });
        this.pendingAsyncFutures.clear();
    }

    /**
     * Initializes the Graspable Math JavaScript widget using the external file. This loads the problem from the
     * exercise configuration.
     */
    private void initializeGraspableMath() {
        if (this.exercise.graspableInitialExpression == null || this.exercise.graspableInitialExpression.isBlank()) {
            LOG.warnf("No initial expression configured for exercise %s", this.exerciseId);
            return;
        }

        final var ui = this.getUI().orElse(null);
        if (ui == null) {
            return;
        }

        // Load the external JavaScript file
        ui.getPage().addJavaScript("/js/graspable-math-init.js");

        // Initialize canvas and load problem once ready
        ui.getPage().executeJs("""
                var initAttempts = 0;
                var maxInitAttempts = 50;
                var checkAndInitialize = function() {
                  if (window.initializeGraspableMath) {
                    window.initializeGraspableMath();
                    var loadProblemWhenReady = function() {
                      if (window.graspableCanvas && window.graspableMathUtils) {
                        console.log('[Exercise] Canvas ready, loading problem');
                        window.graspableMathUtils.loadProblem($0, 100, 50);
                      } else {
                        console.log('[Exercise] Waiting for canvas...');
                        setTimeout(loadProblemWhenReady, 200);
                      }
                    };
                    setTimeout(loadProblemWhenReady, 500);
                  } else {
                    initAttempts++;
                    if (initAttempts < maxInitAttempts) {
                      console.log('[Exercise] Waiting for initializeGraspableMath... attempt ' + initAttempts);
                      setTimeout(checkAndInitialize, 100);
                    } else {
                      console.error('[Exercise] Graspable Math initialization function not found '
                        + 'after ' + maxInitAttempts + ' attempts');
                    }
                  }
                };
                checkAndInitialize();
                """, this.exercise.graspableInitialExpression);

        GraspableMathConnector.register(this);
    }

    /**
     * Called from JavaScript when student performs an action in Graspable Math. Updated to match the new event
     * signature from graspable-math-init.js
     */
    @ClientCallable
    public void onMathAction(final String eventType, final String expressionBefore, final String expressionAfter) {
        final var userId = this.resolveUserId();
        if (userId == null) {
            return;
        }

        LOG.debugf("Math action: type=%s, before=%s, after=%s", LogUtil.safe(eventType), LogUtil.safe(expressionBefore),
                LogUtil.safe(expressionAfter));

        this.currentExpression = expressionAfter;

        final var event =
                GraspableEventFactory.createMathActionEvent(eventType, expressionBefore, expressionAfter, userId);
        event.exerciseId = this.exerciseId;
        event.sessionId = this.currentSessionId;
        event.timestamp = LocalDateTime.now(ZoneId.systemDefault());
        event.correct = true;

        // Add event to conversation context
        this.conversationContext.addAction(event);

        final boolean wasAlreadySolved = this.problemSolved;

        if (!wasAlreadySolved) {
            final boolean completionRefused = this.completeIfSolved(event, expressionAfter);
            if (completionRefused) {
                return;
            }
        }

        // Process event through GraspableMathService (for session tracking)
        if (!ServiceRejectionUtil.runOrShowRejection(() -> this.graspableMathService.processEvent(event))) {
            return;
        }

        // Skip action analysis if problem was already solved before this action
        if (wasAlreadySolved) {
            return;
        }

        this.requestAiFeedback(event, userId);
    }

    /**
     * Checks the action against the target expression (only if one is defined) and, on completion, marks the event and
     * the session complete and shows the success notification.
     *
     * @return true only if marking the session complete was refused, so the action must not be processed further
     */
    private boolean completeIfSolved(final GraspableEventDto event, final String expressionAfter) {
        if (this.exercise.graspableTargetExpression == null || this.exercise.graspableTargetExpression.isBlank()
                || !this.graspableMathService.checkCompletion(expressionAfter,
                        this.exercise.graspableTargetExpression)) {
            return false;
        }
        event.isComplete = true;
        // Mark session as completed
        if (!ServiceRejectionUtil
                .runOrShowRejection(() -> this.graspableMathService.markSessionComplete(this.currentSessionId))) {
            return true;
        }
        this.problemSolved = true;

        // Show success notification
        final var notifyUi = this.getUI().orElse(null);
        if (notifyUi != null) {
            final var _ = notifyUi.access(() -> {
                NotificationUtil.showSuccess(AppConstants.EXERCISE_SOLVED_MESSAGE);
            });
        }
        return false;
    }

    /**
     * Gets AI feedback asynchronously (may be null if the action is insignificant). No typing indicator is shown for
     * math actions.
     */
    private void requestAiFeedback(final GraspableEventDto event, final Long userId) {
        final var ui = this.getUI().orElse(null);
        if (ui == null) {
            return;
        }

        final var rootFuture =
                this.aiTutorService.analyzeMathActionAsync(event, this.conversationContext, String.valueOf(userId));
        final String requestId = UUID.randomUUID().toString();
        this.pendingAsyncFutures.put(requestId, rootFuture);
        final var _ = AiChatUtil.handleAsyncFeedback(ui, rootFuture, feedback -> {
            this.aiTutorService.logInteraction(event, feedback);
            this.showFeedback(feedback);
        }, LOG).whenComplete((result, throwable) -> this.pendingAsyncFutures.remove(requestId));
    }

    /** Adds the feedback, with its hints, to the conversation and the chat. */
    private void showFeedback(final AiFeedbackDto feedback) {
        final StringBuilder fullMessage = new StringBuilder(feedback.message);
        if (feedback.hints != null) {
            for (final String hint : feedback.hints) {
                fullMessage.append("\n💡 ").append(hint);
            }
        }
        final var message = ChatMessageDto.aiFeedback(fullMessage.toString());
        message.sessionId = this.currentSessionId;
        this.conversationContext.addAiMessage(message);
        this.chatPanel.addMessage(message);
    }

    /**
     * Handles user questions from the chat panel.
     */
    private void handleUserQuestion(final String question) {
        final var userId = this.resolveUserId();
        if (userId == null) {
            return;
        }

        // Create and add user message to context
        final var userMessage = ChatMessageDto.userQuestion(question);
        userMessage.sessionId = this.currentSessionId;
        this.conversationContext.addQuestion(userMessage);

        // Display user message
        this.chatPanel.addMessage(userMessage);

        // Show typing indicator while waiting for AI response
        this.chatPanel.showTypingIndicator();

        // Get exercise ID before async call (to avoid context issues)
        final var exerciseId = this.exercise != null ? this.exercise.id : null;
        final var sessionId = this.currentSessionId;

        // Get AI answer asynchronously
        final var ui = this.getUI().orElse(null);
        if (ui == null) {
            this.chatPanel.hideTypingIndicator();
            return;
        }
        final var rootFuture = this.aiTutorService.answerQuestionAsync(question, this.currentExpression,
                this.exercise != null ? this.exercise.graspableInitialExpression : null,
                this.exercise != null ? this.exercise.graspableTargetExpression : null, this.currentSessionId,
                this.conversationContext, String.valueOf(userId));
        final String requestId = UUID.randomUUID().toString();
        this.pendingAsyncFutures.put(requestId, rootFuture);
        final var _ = rootFuture.thenAccept(answer -> {
            if (sessionId != null) {
                try {
                    this.aiTutorService.logQuestionInteraction(sessionId, userId, exerciseId, question,
                            answer.message != null ? answer.message : "");
                } catch (final Exception e) {
                    LOG.warn("Failed to log question interaction", e);
                }
            }

            AiChatUtil.handleAsyncAnswer(ui, answer, this.chatPanel, this.conversationContext);
        }).exceptionally(ex -> {
            AiChatUtil.handleAsyncError(ui, ex, this.chatPanel, LOG);
            return null;
        }).whenComplete((result, throwable) -> this.pendingAsyncFutures.remove(requestId));
    }

    /**
     * Resolves the signed-in user's ID for one action, on the UI thread. A refusal is shown (an ended session returns
     * to login).
     *
     * @return the user's ID, or null if the session no longer identifies an active user
     */
    @Nullable
    private Long resolveUserId() {
        return ServiceRejectionUtil
                .callOrShowRejection(() -> Objects.requireNonNull(this.authService.requireCurrentUser().id));
    }

    private void showNextHint() {
        if (this.exercise.graspableHints == null || this.exercise.graspableHints.isBlank()) {
            NotificationUtil.showInfo("No hints available for this exercise");
            return;
        }

        final var hints = ExerciseHintUtil.parseHints(this.exercise.graspableHints);

        if (this.hintCount >= hints.size()) {
            NotificationUtil.showInfo("No more hints available");
            this.requestHintButton.setEnabled(false);
            return;
        }

        final String hint = hints.get(this.hintCount);

        // Record hint usage; a refused write reveals nothing
        try {
            if (!ServiceRejectionUtil
                    .runOrShowRejection(() -> this.graspableMathService.recordHintUsed(this.currentSessionId))) {
                return;
            }
        } catch (final Exception e) {
            LOG.warn("Could not record hint usage", e);
        }
        this.hintCount++;

        // Display hint
        final var hintDiv = new Div();
        hintDiv.getStyle().set("padding", "0.5rem").set("margin-bottom", "0.5rem")
                .set("background-color", AppStyles.ACCENT_SOFT).set("border-left", "3px solid " + AppStyles.ACCENT)
                .set("border-radius", "var(--vaadin-radius-s)");
        hintDiv.add(new Paragraph("💡 Hint " + this.hintCount + ": " + hint));

        this.hintsPanel.add(hintDiv);

        // Update button text
        if (this.hintCount >= hints.size()) {
            this.requestHintButton.setText("No More Hints");
            this.requestHintButton.setEnabled(false);
        } else {
            this.requestHintButton.setText("Request Hint (" + (hints.size() - this.hintCount) + " remaining)");
        }

        NotificationUtil.showSuccess("Hint revealed!");
    }
}
