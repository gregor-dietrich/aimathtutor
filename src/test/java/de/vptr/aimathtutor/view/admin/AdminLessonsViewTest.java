package de.vptr.aimathtutor.view.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.stream.Stream;

import jakarta.annotation.Nullable;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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
        when(this.lessonService.searchLessons("needle")).thenReturn(List.of(this.parent, this.single));
    }

    private static LessonViewDto lesson(final String publicId, @Nullable final String parentPublicId) {
        final var lesson = new LessonViewDto(new LessonEntity());
        lesson.publicId = publicId;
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

    @SuppressWarnings("NullAway")
    private static Stream<LessonViewDto> children(final TreeDataProvider<LessonViewDto> tree,
            @Nullable final LessonViewDto parent) {
        return tree.fetchChildren(new HierarchicalQuery<>(null, parent));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Refresh and a write keep the applied search, and clearing the text shows the whole tree")
    void testSearch_keptUntilCleared() {
        this.navigate();
        final var search = this.find(TextField.class, "Search");
        search.setValue("needle");
        this.clickByName("Search Lessons");
        this.clickRefresh();
        assertEquals(List.of("parent", "single"), this.shown());

        search.setValue("typed since");
        when(this.lessonService.deleteLesson("single")).thenReturn(true);
        when(this.lessonService.searchLessons("needle")).thenReturn(List.of(this.parent));
        this.delete(this.single);
        assertEquals(List.of("parent"), this.shown());

        search.clear();
        assertEquals(List.of("parent", "child", "single"), this.shown());
    }

    @Test
    @DisplayName("a match added after the full list was read is not shown, since its parent is missing there")
    void testSearch_addedBetweenTheReads() {
        when(this.lessonService.searchLessons("needle"))
                .thenReturn(List.of(lesson("added", "added parent"), this.single));
        this.navigate();
        this.find(TextField.class, "Search").setValue("needle");
        this.clickByName("Search Lessons");

        assertEquals(List.of("single"), this.shown());
    }

    @Test
    @DisplayName("a matching lesson whose sub-lesson is no match is not deleted")
    void testDelete_subLessonOutsideTheMatches() {
        this.navigate();
        this.find(TextField.class, "Search").setValue("needle");
        this.clickByName("Search Lessons");

        this.delete(this.parent);

        verify(this.lessonService, never()).deleteLesson("parent");
    }
}
