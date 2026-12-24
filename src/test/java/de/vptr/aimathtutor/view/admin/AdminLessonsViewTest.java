package de.vptr.aimathtutor.view.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import jakarta.annotation.Nullable;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.data.provider.hierarchy.HierarchicalQuery;
import com.vaadin.flow.data.provider.hierarchy.TreeDataProvider;

import de.vptr.aimathtutor.dto.LessonViewDto;
import de.vptr.aimathtutor.entity.LessonEntity;
import de.vptr.aimathtutor.service.LessonService;

@DisplayName("AdminLessonsView")
class AdminLessonsViewTest extends AbstractAdminListViewTest {

    @Mock
    private LessonService lessonService;

    @InjectMocks
    private AdminLessonsView view;

    /** A lesson with a sub-lesson, and one without. The search matches the two top-level ones. */
    private final LessonViewDto parent = lesson("parent", null);
    private final LessonViewDto child = lesson("child", "parent");
    private final LessonViewDto single = lesson("single", null);

    @Override
    AbstractAdminView view() {
        return this.view;
    }

    @BeforeEach
    void setUp() {
        when(this.lessonService.getAllLessons()).thenReturn(List.of(this.parent, this.child, this.single));
        when(this.lessonService.searchLessonIds("needle")).thenReturn(Set.of("parent", "single"));
    }

    private static LessonViewDto lesson(final String publicId, @Nullable final String parentPublicId) {
        final var lesson = new LessonViewDto(new LessonEntity());
        lesson.publicId = publicId;
        lesson.name = publicId;
        lesson.parentPublicId = parentPublicId;
        lesson.isRootLesson = parentPublicId == null;
        return lesson;
    }

    /** The IDs of all lessons the tree holds, each before its sub-lessons. */
    @SuppressWarnings("unchecked")
    private List<String> shown() {
        final var tree = (TreeDataProvider<LessonViewDto>) this.<LessonViewDto>grid().getDataProvider();
        return children(tree, null).flatMap(root -> Stream.concat(Stream.of(root), children(tree, root)))
                .map(lesson -> lesson.publicId).toList();
    }

    private static Stream<LessonViewDto> children(final TreeDataProvider<LessonViewDto> tree,
            @Nullable final LessonViewDto parent) {
        return tree.fetchChildren(new HierarchicalQuery<>(null, parent));
    }

    private void searchNeedle() {
        this.find(TextField.class, "Search").setValue("needle");
        this.clickByName("Search Lessons");
    }

    @Test
    @DisplayName("Refresh and a write keep the applied search, and clearing the text shows the whole tree")
    void testSearch_keptUntilCleared() {
        this.navigate();
        this.searchNeedle();
        this.clickRefresh();
        assertEquals(List.of("parent", "single"), this.shown());

        final var search = this.find(TextField.class, "Search");
        search.setValue("typed since");
        when(this.lessonService.deleteLesson("single")).thenReturn(true);
        when(this.lessonService.searchLessonIds("needle")).thenReturn(Set.of("parent"));
        this.delete(this.single);
        assertEquals(List.of("parent"), this.shown());

        search.clear();
        assertEquals(List.of("parent", "child", "single"), this.shown());
    }

    @Test
    @DisplayName("a text of only an ideographic or a no-break space shows the whole tree")
    void testSearch_onlySpaces() {
        this.navigate();
        for (final var space : List.of("\u3000", "\u00a0")) {
            this.searchNeedle();
            this.find(TextField.class, "Search").setValue(space);
            assertEquals(List.of("parent", "child", "single"), this.shown());

            this.clickByName("Search Lessons");
            assertEquals(List.of("parent", "child", "single"), this.shown());
        }
    }

    @Test
    @DisplayName("a match deleted before the full list was read is not shown")
    void testSearch_deletedBetweenTheReads() {
        when(this.lessonService.searchLessonIds("needle")).thenReturn(Set.of("deleted", "single"));
        this.navigate();
        this.searchNeedle();

        assertEquals(List.of("single"), this.shown());
    }

    @Test
    @DisplayName("a matching lesson whose sub-lesson is no match is not deleted")
    void testDelete_subLessonOutsideTheMatches() {
        this.navigate();
        this.searchNeedle();

        this.delete(this.parent);

        verify(this.lessonService, never()).deleteLesson("parent");
    }

    /** Searches, opens the only match in the dialog, saves it unchanged and returns what it was saved with. */
    @SuppressWarnings("unchecked")
    private LessonEntity savedAfterSearch() {
        final var dialog = this.editDialog(() -> {
            this.searchNeedle();
            return children((TreeDataProvider<LessonViewDto>) this.<LessonViewDto>grid().getDataProvider(), null)
                    .findFirst().orElseThrow();
        });
        clickByText(dialog, "Save");

        final var saved = ArgumentCaptor.forClass(LessonEntity.class);
        verify(this.lessonService).updateLesson(saved.capture());
        return saved.getValue();
    }

    @Nullable
    private String parentSavedAfterSearch() {
        final var parent = this.savedAfterSearch().parent;
        return parent == null ? null : parent.publicId;
    }

    @Test
    @DisplayName("a save sends the version that was loaded, so that a stale one is refused")
    void testSave_loadedVersion() {
        when(this.lessonService.searchLessonIds("needle")).thenReturn(Set.of("single"));
        this.single.version = 7L;

        assertEquals(7L, this.savedAfterSearch().version);
    }

    @Test
    @DisplayName("a match keeps its parent on a save, although the parent is no match")
    void testSave_parentOutsideTheMatches() {
        when(this.lessonService.searchLessonIds("needle")).thenReturn(Set.of("child"));

        assertEquals("parent", this.parentSavedAfterSearch());
    }

    @Test
    @DisplayName("a match moved between the two reads of a search keeps its new parent on a save")
    void testSave_movedBetweenTheReads() {
        when(this.lessonService.searchLessonIds("needle")).thenAnswer(_ -> {
            when(this.lessonService.getAllLessons())
                    .thenReturn(List.of(this.parent, lesson("child", "single"), this.single));
            return Set.of("child");
        });

        assertEquals("single", this.parentSavedAfterSearch());
    }
}
