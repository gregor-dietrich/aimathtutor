package de.vptr.aimathtutor.view;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import jakarta.inject.Inject;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.badge.Badge;
import com.vaadin.flow.component.badge.BadgeVariant;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.H4;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.AfterNavigationEvent;
import com.vaadin.flow.router.AfterNavigationObserver;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.router.RouteParameters;

import de.vptr.aimathtutor.component.DifficultyBadge;
import de.vptr.aimathtutor.component.GlassAccentBar;
import de.vptr.aimathtutor.dto.ExerciseViewDto;
import de.vptr.aimathtutor.dto.LessonViewDto;
import de.vptr.aimathtutor.service.ExerciseService;
import de.vptr.aimathtutor.service.LessonService;
import de.vptr.aimathtutor.service.security.AuthService;
import de.vptr.aimathtutor.util.AppStyles;
import de.vptr.aimathtutor.util.AsyncDataLoader;
import de.vptr.aimathtutor.util.NotificationUtil;

/**
 * Public lessons view listing available lessons and their exercises.
 */
@Route(value = "", layout = MainLayout.class)
public class LessonsView extends VerticalLayout implements BeforeEnterObserver, AfterNavigationObserver {
    @Inject
    private transient AuthService authService;

    @Inject
    private transient LessonService lessonService;

    @Inject
    private transient ExerciseService exerciseService;

    // Welcome header rendered immediately so the user has feedback while lessons/exercises load in the background.
    private final H2 welcomeLabel = new H2();

    /**
     * Constructs the LessonsView with alignment and padding.
     */
    public LessonsView() {
        this.welcomeLabel.getStyle().set("margin-bottom", "var(--vaadin-gap-m)");
        this.setAlignItems(Alignment.START);
        this.setJustifyContentMode(JustifyContentMode.START);
        this.setPadding(true);
        this.setSpacing(true);
        this.setSizeFull();
    }

    /**
     * Prepare the lessons view before navigation by building the UI.
     */
    @Override
    public void beforeEnter(final BeforeEnterEvent event) {
        // Resolve the username here, on the request thread: it is a database lookup, and renderLessons runs inside
        // ui.access() from a background thread, where no CDI request context is active.
        this.welcomeLabel.setText("Welcome, " + this.authService.getUsername() + "!");
        this.buildUi();
    }

    /**
     * Starts the lessons load after every navigation to this view. The router reuses the instance for a navigation to
     * the same route and does not attach it again, so the load cannot start in {@code onAttach}.
     */
    @Override
    public void afterNavigation(final AfterNavigationEvent event) {
        // Resolve the user id on the UI thread: AsyncDataLoader runs its supplier on a background
        // thread where VaadinSession.getCurrent() (and thus AuthService.getUserId()) is null, which
        // would otherwise drop the per-user completion badges.
        final Long userId = this.authService.getUserId();
        AsyncDataLoader.load(() -> {
            final List<LessonViewDto> lessons = this.lessonService.getAllLessons();
            final Map<String, List<ExerciseViewDto>> exercisesByLesson =
                    this.exerciseService.findPublishedExercisesByLessonMap(userId);
            return new LessonsPayload(lessons, exercisesByLesson);
        }, this, this::renderLessons, "Failed to load lessons. Please try again.");
    }

    private void buildUi() {
        this.removeAll();
        this.add(this.welcomeLabel);
    }

    private void renderLessons(final LessonsPayload payload) {
        // Re-build UI to clear the lessons an earlier navigation's load rendered
        this.buildUi();

        // Exercises with no lesson are stored under null key
        final List<ExerciseViewDto> standaloneExercises = payload.exercisesByLesson.getOrDefault(null, List.of());

        // Build a lookup map for child lesson resolution
        final Map<String, LessonViewDto> lessonByPublicId = new HashMap<>();
        for (final LessonViewDto l : payload.lessons) {
            lessonByPublicId.put(l.getPublicId(), l);
        }

        // Only root lessons are rendered at the top level
        final List<LessonViewDto> rootLessons = payload.lessons.stream().filter(LessonViewDto::isRootLesson).toList();

        if (rootLessons.isEmpty() && standaloneExercises.isEmpty()) {
            final var noLessonsMsg = new Paragraph("No lessons available yet. Check back soon!");
            noLessonsMsg.getStyle().set("color", "var(--vaadin-text-color-secondary)");
            this.add(noLessonsMsg);
            return;
        }

        for (final LessonViewDto lesson : rootLessons) {
            final Set<String> visited = new HashSet<>();
            this.add(this.createLessonSection(lesson, 0, lessonByPublicId, payload.exercisesByLesson, visited));
        }

        if (!standaloneExercises.isEmpty()) {
            final var standaloneSection = new VerticalLayout();
            standaloneSection.setSpacing(false);
            standaloneSection.setPadding(true);
            standaloneSection.setWidthFull();

            standaloneSection.addClassName(AppStyles.GLASS_CARD);

            final var accentBar = new GlassAccentBar();

            final var standaloneTitle = new H3("Additional Exercises");
            standaloneTitle.getStyle().set("margin", "0 0 var(--vaadin-gap-s) 0");

            final var exerciseGrid = this.createExerciseGrid(standaloneExercises);

            standaloneSection.add(accentBar, standaloneTitle, exerciseGrid);
            this.add(standaloneSection);
        }
    }

    private record LessonsPayload(List<LessonViewDto> lessons, Map<String, List<ExerciseViewDto>> exercisesByLesson) {
    }

    private VerticalLayout createLessonSection(final LessonViewDto lesson, final int depth,
            final Map<String, LessonViewDto> lessonByPublicId,
            final Map<String, List<ExerciseViewDto>> exercisesByLesson, final Set<String> visited) {
        final var section = new VerticalLayout();
        section.setSpacing(true);
        section.setPadding(depth == 0);
        section.setWidthFull();

        if (depth == 0) {
            section.addClassName(AppStyles.GLASS_CARD);
            section.getStyle().set("margin-bottom", "var(--vaadin-gap-m)");

            section.add(new GlassAccentBar());
        } else {
            section.getStyle().set("border-left", "3px solid " + AppStyles.ACCENT).set("padding-left",
                    "var(--vaadin-padding-m)");
        }

        section.add(createLessonHeading(lesson, depth));

        visited.add(lesson.getPublicId());

        this.addChildSections(section, lesson, depth, lessonByPublicId, exercisesByLesson, visited);

        final List<ExerciseViewDto> exercises = exercisesByLesson.getOrDefault(lesson.getPublicId(), List.of());
        if (!exercises.isEmpty()) {
            final var exerciseGrid = this.createExerciseGrid(exercises);
            section.add(exerciseGrid);
        } else if (lesson.childrenPublicIds.isEmpty()) {
            final var noExercisesMsg = new Paragraph("No exercises available in this lesson yet.");
            noExercisesMsg.getStyle().set("color", "var(--vaadin-text-color-secondary)").set("font-style", "italic");
            section.add(noExercisesMsg);
        }

        return section;
    }

    /** Adds a section per child not yet shown; {@code visited} grows while earlier children are built. */
    private void addChildSections(final VerticalLayout section, final LessonViewDto lesson, final int depth,
            final Map<String, LessonViewDto> lessonByPublicId,
            final Map<String, List<ExerciseViewDto>> exercisesByLesson, final Set<String> visited) {
        for (final String childId : lesson.childrenPublicIds) {
            if (visited.contains(childId)) {
                continue;
            }
            final LessonViewDto child = lessonByPublicId.get(childId);
            if (child != null) {
                section.add(this.createLessonSection(child, depth + 1, lessonByPublicId, exercisesByLesson, visited));
            }
        }
    }

    private static Component createLessonHeading(final LessonViewDto lesson, final int depth) {
        if (depth == 0) {
            final var h = new H3(lesson.getName());
            h.getStyle().set("margin", "0 0 var(--vaadin-gap-s) 0");
            return h;
        }
        if (depth == 1) {
            final var h = new H4(lesson.getName());
            h.getStyle().set("margin", "0 0 var(--vaadin-gap-xs) 0");
            return h;
        }
        final var s = new Span(lesson.getName());
        s.getStyle().set("font-weight", "600").set("font-size", "0.875em").set("display", "block");
        return s;
    }

    private HorizontalLayout createExerciseGrid(final List<ExerciseViewDto> exercises) {
        final var exerciseGrid = new HorizontalLayout();
        exerciseGrid.setSpacing(true);
        exerciseGrid.getStyle().set("flex-wrap", "wrap");
        for (final ExerciseViewDto exercise : exercises) {
            exerciseGrid.add(this.createExerciseCard(exercise));
        }
        return exerciseGrid;
    }

    private Div createExerciseCard(final ExerciseViewDto exercise) {
        final var card = new Div();
        card.addClassNames(AppStyles.GLASS_CARD, AppStyles.LIFT_ON_HOVER);
        card.getStyle().set("width", "300px").set("cursor", "pointer").set("display", "flex")
                .set("flex-direction", "column").set("overflow", "hidden");

        // Accent bar
        final var accentBar = new GlassAccentBar();

        // Content wrapper
        final var content = new Div();
        content.getStyle().set("padding", "var(--vaadin-padding-l)").set("display", "flex")
                .set("flex-direction", "column").set("gap", "var(--vaadin-gap-s)");

        // Title
        final var titleSpan = new Span(exercise.title);
        titleSpan.getStyle().set("font-weight", "600");

        // Badges
        final var badgeLayout = new HorizontalLayout();
        badgeLayout.setSpacing(true);
        badgeLayout.getStyle().set("flex-wrap", "wrap");

        // Completed badge
        if (Boolean.TRUE.equals(exercise.userCompleted)) {
            final var completedBadge = new Badge("✓ Completed");
            completedBadge.addThemeVariants(BadgeVariant.SUCCESS);
            badgeLayout.add(completedBadge);
        }

        // Graspable Math badge
        if (exercise.graspableEnabled) {
            final var gmBadge = new Badge("📐 Interactive");
            gmBadge.addThemeVariants(BadgeVariant.SUCCESS);
            badgeLayout.add(gmBadge);
        }

        // Difficulty badge
        if (exercise.graspableDifficulty != null) {
            badgeLayout.add(new DifficultyBadge(exercise.graspableDifficulty.getValue(), exercise.graspableDifficulty));
        }

        // Start button
        final var startButton = new Button("Start Exercise");
        startButton.addThemeVariants(ButtonVariant.PRIMARY);
        startButton.setWidthFull();
        startButton.addClickListener(ignored -> {
            if (exercise.publicId == null) {
                NotificationUtil.showError("Exercise ID is missing");
                return;
            }
            UI.getCurrent().navigate(ExerciseWorkspaceView.class, new RouteParameters("exerciseId", exercise.publicId));
        });

        content.add(titleSpan, badgeLayout, startButton);
        card.add(accentBar, content);

        return card;
    }
}
