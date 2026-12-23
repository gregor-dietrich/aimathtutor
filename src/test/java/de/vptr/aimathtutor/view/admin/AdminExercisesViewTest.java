package de.vptr.aimathtutor.view.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

import jakarta.annotation.Nullable;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.datepicker.DatePicker;
import com.vaadin.flow.component.textfield.IntegerField;
import com.vaadin.flow.component.textfield.TextField;

import de.vptr.aimathtutor.component.CutListNote;
import de.vptr.aimathtutor.component.button.EditButton;
import de.vptr.aimathtutor.component.dialog.FormDialog;
import de.vptr.aimathtutor.component.layout.ComponentTrees;
import de.vptr.aimathtutor.dto.ExerciseDto;
import de.vptr.aimathtutor.dto.ExerciseFilter;
import de.vptr.aimathtutor.dto.ExerciseViewDto;
import de.vptr.aimathtutor.dto.LessonViewDto;
import de.vptr.aimathtutor.dto.LimitedList;
import de.vptr.aimathtutor.entity.ExerciseEntity;
import de.vptr.aimathtutor.entity.LessonEntity;
import de.vptr.aimathtutor.service.ExerciseService;
import de.vptr.aimathtutor.service.LessonService;

@DisplayName("AdminExercisesView")
class AdminExercisesViewTest extends AbstractAdminListViewTest {

    private static final ExerciseFilter NO_CONDITION = new ExerciseFilter(null, null, null, null, false);
    private static final LocalDate DAY = LocalDate.of(2026, 3, 10);

    @Mock
    private ExerciseService exerciseService;

    @Mock
    private LessonService lessonService;

    @InjectMocks
    private AdminExercisesView view;

    /** The filter of every load, in order. */
    private final List<ExerciseFilter> asked = new ArrayList<>();

    /** What the next load returns. */
    private LimitedList<ExerciseViewDto> found = new LimitedList<>(List.of(), false);

    @Override
    AbstractAdminView view() {
        return this.view;
    }

    @SuppressWarnings("NullAway")
    @BeforeEach
    void setUp() {
        when(this.exerciseService.findExercises(eq(CREDENTIALS), any())).thenAnswer(invocation -> {
            this.asked.add(invocation.getArgument(1));
            return this.found;
        });
        when(this.lessonService.getAllLessons()).thenReturn(List.of());
    }

    private static ExerciseViewDto exercise(final String publicId) {
        final var exercise = new ExerciseViewDto(new ExerciseEntity());
        exercise.publicId = publicId;
        return exercise;
    }

    @Test
    @DisplayName("all fields reach the filter together, also through the search button")
    void testFilters_everyField() {
        this.navigate();
        assertEquals(List.of(NO_CONDITION), this.asked);

        this.fillSearchAndDates("needle", DAY);
        this.find(IntegerField.class, "User ID").setValue(3);
        this.find(Checkbox.class, "Published only").setValue(true);
        final var all = new ExerciseFilter("needle", DAY, DAY, 3L, true);
        assertEquals(all, this.asked.getLast());

        this.clickByName("Search Exercises");
        this.clickByName("Filter by Date");
        this.clickByName("Filter by User");
        assertEquals(List.of(all, all, all), this.asked.subList(2, 5));
    }

    @Test
    @DisplayName("a date works alone, and Refresh keeps the filters")
    void testFilters_dateAloneAndRefresh() {
        this.navigate();
        this.find(DatePicker.class, "End Date").setValue(DAY);
        this.asked.clear();

        this.clickByName("Filter by Date");
        this.clickRefresh();

        final var filter = new ExerciseFilter(null, null, DAY, null, false);
        assertEquals(List.of(filter, filter), this.asked);
    }

    @Test
    @DisplayName("an unreadable field and reversed dates load nothing and warn")
    void testFilters_refused() {
        this.navigate();
        this.asked.clear();

        this.assertDatesRefused(this.asked);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("a write reloads with the applied filter, not with a value typed since")
    void testDelete_reloadsWithAppliedFilter() {
        this.navigate();
        this.find(Checkbox.class, "Published only").setValue(true);
        this.find(IntegerField.class, "User ID").setValue(3);
        this.asked.clear();
        when(this.exerciseService.deleteExercise("gone")).thenReturn(true);

        this.delete(exercise("gone"));

        assertEquals(List.of(new ExerciseFilter(null, null, null, null, true)), this.asked);
    }

    /** Edits an exercise of the lesson "own" in the dialog, saves it and returns the lesson ID it was saved with. */
    @SuppressWarnings({ "unchecked", "NullAway" })
    @Nullable
    private String savedLesson(final Consumer<ComboBox<LessonViewDto>> edit) {
        final var row = exercise("edited");
        row.title = "Title";
        row.content = "Content";
        row.lessonPublicId = "own";
        row.lessonName = "Own";
        final var content = ArgumentCaptor.forClass(Component.class);
        // The dialog needs a UI to open; take its content instead
        try (var dialogs = mockConstruction(FormDialog.class)) {
            this.navigate();
            this.rowButton(row, EditButton.class).click();
            verify(dialogs.constructed().getFirst()).add(content.capture());
        }
        edit.accept(ComponentTrees.descendants(content.getValue(), ComboBox.class)
                .filter(field -> "Lesson".equals(field.getLabel())).findFirst().orElseThrow());
        ComponentTrees.descendants(content.getValue(), Button.class).filter(b -> "Save".equals(b.getText())).findFirst()
                .orElseThrow().click();

        final var saved = ArgumentCaptor.forClass(ExerciseDto.class);
        verify(this.exerciseService, atLeastOnce()).updateExercise(eq("edited"), saved.capture());
        return saved.getValue().lessonPublicId;
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @DisplayName("the dialog shows and keeps the exercise's lesson, also one missing among the loaded ones")
    void testSave_lesson(final boolean ownLoaded) {
        final var lessons = Stream.of("own", "other").filter(id -> ownLoaded || !"own".equals(id)).map(id -> {
            final var lesson = new LessonViewDto(new LessonEntity());
            lesson.publicId = id;
            lesson.name = "own".equals(id) ? "Own" : "Other";
            return lesson;
        }).toList();
        when(this.lessonService.getAllLessons()).thenReturn(lessons);

        assertEquals("own", this.savedLesson(field -> assertEquals("Own", field.getValue().name)));
        assertEquals("other", this.savedLesson(field -> field.setValue(lessons.getLast())));
        assertNull(this.savedLesson(ComboBox::clear));
    }

    @Test
    @DisplayName("the note shows for a cut list only")
    void testCutNote() {
        this.found = new LimitedList<>(List.of(exercise("first")), true);
        this.navigate();
        final var note = this.findFirst(CutListNote.class);
        assertTrue(note.isVisible());
        assertEquals("Showing the first 1 exercises. Narrow the filters to see others.", note.getText());

        this.found = new LimitedList<>(List.of(exercise("first")), false);
        this.clickRefresh();
        assertFalse(note.isVisible());
    }

    @Test
    @DisplayName("a result that arrives after a later load is dropped, and the search button restored")
    void testOutdatedResultDropped() {
        this.navigate();
        final var search = this.buttonByName("Search Exercises");
        this.find(TextField.class, "Search").setValue("needle");
        this.found = new LimitedList<>(List.of(exercise("old")), true);
        this.holdResults = true;
        search.click();
        assertFalse(search.isEnabled());

        this.holdResults = false;
        this.found = new LimitedList<>(List.of(exercise("new")), false);
        this.clickRefresh();
        this.held.getFirst().run();

        assertEquals(List.of("new"), this.<ExerciseViewDto>rows().stream().map(e -> e.publicId).toList());
        assertFalse(this.findFirst(CutListNote.class).isVisible());
        assertTrue(search.isEnabled());
    }
}
