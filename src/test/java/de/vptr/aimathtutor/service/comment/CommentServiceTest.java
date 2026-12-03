package de.vptr.aimathtutor.service.comment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.ToLongFunction;
import java.util.stream.Stream;

import jakarta.annotation.Nullable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Event;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import jakarta.validation.ValidationException;

import org.hibernate.SessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import de.vptr.aimathtutor.dto.CommentDto;
import de.vptr.aimathtutor.dto.CommentDto.CommentStatus;
import de.vptr.aimathtutor.dto.CommentThreadDto;
import de.vptr.aimathtutor.dto.CommentViewDto;
import de.vptr.aimathtutor.dto.ExerciseDto;
import de.vptr.aimathtutor.dto.ExerciseViewDto;
import de.vptr.aimathtutor.dto.SessionCredentials;
import de.vptr.aimathtutor.entity.CommentEntity;
import de.vptr.aimathtutor.entity.ExerciseEntity;
import de.vptr.aimathtutor.entity.UserEntity;
import de.vptr.aimathtutor.event.CommentCreatedEvent;
import de.vptr.aimathtutor.event.DailyCommentLimitReachedEvent;
import de.vptr.aimathtutor.exception.PermissionDeniedException;
import de.vptr.aimathtutor.repository.CommentFlagRepository;
import de.vptr.aimathtutor.repository.CommentRepository;
import de.vptr.aimathtutor.repository.UserRepository;
import de.vptr.aimathtutor.service.ExerciseService;
import de.vptr.aimathtutor.service.security.AuthService;
import de.vptr.aimathtutor.service.security.PermissionService;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.TestLogCapture;
import de.vptr.aimathtutor.util.TestTexts;
import de.vptr.aimathtutor.util.UlidUtil;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.InjectMock;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
// The rule measures the number of tests here, not their complexity
@SuppressWarnings("PMD.TooManyMethods")
class CommentServiceTest {

    // The mocked PermissionService and the mocked AuthService (requireSessionUser) accept any credentials; the
    // service's own checks are tested with them (the guards themselves are tested in PermissionServiceTest and
    // AuthServiceRequireUserTest)
    private static final SessionCredentials CREDENTIALS =
            new SessionCredentials("admin-public-id", "stamp", "session-key");

    @Inject
    private CommentService commentService;

    @Inject
    private EntityManager entityManager;

    @Inject
    private ExerciseService exerciseService;

    @Inject
    private UserRepository userRepository;

    @Inject
    private CommentRepository commentRepository;

    @Inject
    private CommentFlagRepository commentFlagRepository;

    @Inject
    private EventRecorder eventRecorder;

    @Inject
    private Event<DailyCommentLimitReachedEvent> dailyLimitEvents;

    @InjectMock
    private PermissionService permissionService;

    @InjectMock
    private CommentRateLimitService commentRateLimitService;

    @InjectMock
    private AuthService authService;

    @BeforeEach
    void signInTeacher() {
        when(this.authService.requireCurrentUser()).thenReturn(this.userRepository.findByUsername("teacher"));
    }

    /** Makes {@code actor} the signed-in user and returns the service under test. */
    private CommentService as(final UserEntity actor) {
        when(this.authService.requireCurrentUser()).thenReturn(actor);
        return this.commentService;
    }

    private ExerciseEntity commentableExercise() {
        return this.entityManager.find(ExerciseEntity.class, this.createCommentableExercise().id);
    }

    private ExerciseViewDto createCommentableExercise() {
        final var teacher = this.userRepository.findByUsername("teacher");
        assertNotNull(teacher);
        final var dto = new ExerciseDto();
        final var suffix = UUID.randomUUID().toString().substring(0, 8);
        dto.title = "ex_" + suffix;
        dto.content = "exercise content " + suffix;
        dto.published = true;
        dto.commentable = true;
        return this.exerciseService.createExercise(dto);
    }

    @Test
    @DisplayName("Should throw ValidationException when creating comment with null content")
    @Transactional
    void shouldThrowValidationExceptionWhenCreatingCommentWithNullContent() {
        final var exercise = this.createCommentableExercise();
        final var student = this.userRepository.findByUsername("student1");
        assertNotNull(student, "student1 fixture must exist");
        final var dto = new CommentDto();
        dto.content = null;
        dto.exercisePublicId = exercise.publicId;

        assertThrows(ValidationException.class, () -> {
            this.as(student).createComment(dto);
        });
    }

    @Test
    @DisplayName("Should throw ValidationException when creating comment with empty content")
    @Transactional
    void shouldThrowValidationExceptionWhenCreatingCommentWithEmptyContent() {
        final var exercise = this.createCommentableExercise();
        final var student = this.userRepository.findByUsername("student1");
        assertNotNull(student, "student1 fixture must exist");
        final var dto = new CommentDto();
        dto.content = "";
        dto.exercisePublicId = exercise.publicId;

        assertThrows(ValidationException.class, () -> {
            this.as(student).createComment(dto);
        });
    }

    @Test
    @DisplayName("Should throw ValidationException when creating comment with whitespace content")
    @Transactional
    void shouldThrowValidationExceptionWhenCreatingCommentWithWhitespaceContent() {
        final var exercise = this.createCommentableExercise();
        final var student = this.userRepository.findByUsername("student1");
        assertNotNull(student, "student1 fixture must exist");
        final var dto = new CommentDto();
        dto.content = "   ";
        dto.exercisePublicId = exercise.publicId;

        assertThrows(ValidationException.class, () -> {
            this.as(student).createComment(dto);
        });
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should store comment content as typed on create, trimmed")
    @TestTransaction
    void shouldStoreContentAsTypedOnCreate() {
        final ExerciseViewDto exercise = this.createCommentableExercise();

        final var dto = new CommentDto();
        dto.content = "  " + TestTexts.typedContent() + "  ";
        dto.exercisePublicId = exercise.publicId;

        final CommentViewDto created = this.as(this.userRepository.findByUsername("student1")).createComment(dto);

        assertEquals(TestTexts.typedContent(), created.content);
        this.entityManager.flush();
        this.entityManager.clear();
        assertEquals(TestTexts.typedContent(),
                this.commentRepository.findByPublicId(created.publicId).orElseThrow().content);
        verify(this.permissionService).requireCommentAdd();
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should refuse comment content holding a NUL character on create")
    @TestTransaction
    void shouldRefuseNulCharacterOnCreate() {
        final var dto = this.commentDto("a" + Character.toString(0) + "b");

        final var thrown = assertThrows(ValidationException.class, () -> {
            this.as(this.userRepository.findByUsername("student1")).createComment(dto);
            this.entityManager.flush();
        });

        assertEquals(ValidationException.class, thrown.getClass());
        assertEquals(AppConstants.NUL_CHARACTER_MESSAGE, thrown.getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should refuse edited comment content holding a NUL character")
    @TestTransaction
    void shouldRefuseNulCharacterOnEdit() {
        final var student = this.userRepository.findByUsername("student1");
        final CommentViewDto created = this.as(student).createComment(this.commentDto("original content"));
        final var editDto = new CommentDto();
        editDto.content = "a" + Character.toString(0) + "b";

        final var thrown =
                assertThrows(ValidationException.class, () -> this.as(student).editComment(created.publicId, editDto));

        assertEquals(ValidationException.class, thrown.getClass());
        assertEquals(AppConstants.NUL_CHARACTER_MESSAGE, thrown.getMessage());
    }

    /** Posts the comment as the actor, expects a refusal and asserts it logged no warning. */
    private ValidationException refusedWithoutWarning(final UserEntity actor, final CommentDto dto) {
        final var thrown = new ArrayList<ValidationException>();
        final var warnings = TestLogCapture.warnings(CommentService.class,
                () -> thrown.add(assertThrows(ValidationException.class, () -> this.as(actor).createComment(dto))));
        assertTrue(warnings.isEmpty(), () -> "Unexpected warnings: " + warnings);
        return thrown.getFirst();
    }

    @SuppressWarnings("NullAway")
    private CommentDto commentDto(final String content) {
        final var dto = new CommentDto();
        dto.content = content;
        dto.exercisePublicId = this.createCommentableExercise().publicId;
        return dto;
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should store comment content as typed on edit")
    @TestTransaction
    void shouldStoreContentAsTypedOnEdit() {
        final var student = this.userRepository.findByUsername("student1");
        final CommentViewDto created = this.as(student).createComment(this.commentDto("before"));

        final var editDto = new CommentDto();
        editDto.content = TestTexts.typedContent();
        final CommentViewDto edited = this.as(student).editComment(created.publicId, editDto);

        assertEquals(TestTexts.typedContent(), edited.content);
        this.entityManager.flush();
        this.entityManager.clear();
        assertEquals(TestTexts.typedContent(),
                this.commentRepository.findByPublicId(created.publicId).orElseThrow().content);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should store the sessionId of the DTO on the created comment")
    @TestTransaction
    void shouldStoreSessionIdOnCreate() {
        final var dto = new CommentDto();
        dto.content = "comment with a session";
        dto.exercisePublicId = this.createCommentableExercise().publicId;
        dto.sessionId = "test-session-" + UUID.randomUUID();

        final CommentViewDto created = this.as(this.userRepository.findByUsername("student1")).createComment(dto);

        final var stored = this.commentRepository.findByPublicId(created.publicId).orElseThrow();
        assertEquals(dto.sessionId, stored.sessionId);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should reject comment on non-commentable exercise")
    @TestTransaction
    void shouldRejectCommentOnNonCommentableExercise() {
        final var teacher = this.userRepository.findByUsername("teacher");
        assertNotNull(teacher, "teacher fixture must exist");
        final var exDto = new ExerciseDto();
        exDto.title = "noncommentable_" + UUID.randomUUID().toString().substring(0, 8);
        exDto.content = "x";
        exDto.published = true;
        exDto.commentable = false;
        final var ex = this.exerciseService.createExercise(exDto);

        final var dto = new CommentDto();
        dto.content = "hi";
        dto.exercisePublicId = ex.publicId;

        final var thrown = this.refusedWithoutWarning(this.userRepository.findByUsername("student1"), dto);
        assertEquals("Comments not allowed on this exercise", thrown.getMessage());
        verify(this.permissionService).requireCommentAdd();
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should list comments by exercise id")
    @TestTransaction
    void shouldListCommentsByExercise() {
        final ExerciseViewDto exercise = this.createCommentableExercise();
        final var dto = new CommentDto();
        dto.content = "comment one";
        dto.exercisePublicId = exercise.publicId;
        this.as(this.userRepository.findByUsername("student1")).createComment(dto);

        final var comments = this.commentService.findByExerciseId(CREDENTIALS, exercise.id);

        assertEquals(1, comments.size());
        assertEquals("comment one", comments.get(0).content);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should soft-delete comment as author")
    @TestTransaction
    void shouldSoftDeleteCommentAsAuthor() {
        final ExerciseViewDto exercise = this.createCommentableExercise();
        final var dto = new CommentDto();
        dto.content = "to delete";
        dto.exercisePublicId = exercise.publicId;
        final CommentViewDto created = this.as(this.userRepository.findByUsername("student1")).createComment(dto);
        final var student = this.userRepository.findByUsername("student1");
        assertNotNull(student, "student1 fixture must exist");

        this.as(student).deleteComment(created.publicId, true);

        assertTrue(this.commentRepository.findByPublicId(created.publicId).isPresent(),
                "Soft-deleted comment should still be findable");
        assertEquals(student.publicId,
                this.commentRepository.findByPublicId(created.publicId).orElseThrow().deletedBy.publicId);
        verify(this.permissionService).requireCommentAdd();
        verify(this.permissionService, never()).requireCommentDelete();
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest
    @EnumSource(names = { "HIDDEN", "DELETED" })
    @DisplayName("deleteComment refuses the author of a comment that is not visible and changes nothing")
    @TestTransaction
    void testDeleteComment_authorRefusedUnlessVisible(final CommentStatus status) {
        final var student = this.userRepository.findByUsername("student1");
        final var comment = this.persistComment(this.commentableExercise(), student, null, "content", status,
                LocalDateTime.now(ZoneId.systemDefault()).minusHours(1));
        final var deletedBy = comment.deletedBy;
        final var deletedAt = comment.deletedAt;

        final var ex =
                assertThrows(ValidationException.class, () -> this.as(student).deleteComment(comment.publicId, true));

        assertEquals(AppConstants.COMMENT_UNAVAILABLE_MESSAGE, ex.getMessage());
        assertEquals(status, comment.status);
        assertEquals(deletedBy, comment.deletedBy);
        assertEquals(deletedAt, comment.deletedAt);
        verify(this.permissionService, never()).requireCommentDelete();
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest
    @EnumSource(CommentStatus.class)
    @DisplayName("deleteComment lets a caller with the permission soft-delete another user's comment in any status")
    @TestTransaction
    void testDeleteComment_moderatorSoftDeletesAnyStatus(final CommentStatus status) {
        final var moderator = this.userRepository.findByUsername("teacher");
        final var comment =
                this.persistComment(this.commentableExercise(), this.userRepository.findByUsername("student1"), null,
                        "content", status, LocalDateTime.now(ZoneId.systemDefault()).minusHours(1));

        this.as(moderator).deleteComment(comment.publicId, true);

        assertEquals(CommentStatus.DELETED, comment.status);
        verify(this.permissionService).requireCommentDelete();
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should hide comment via moderation")
    @TestTransaction
    void shouldHideCommentViaModeration() {
        final ExerciseViewDto exercise = this.createCommentableExercise();
        final var dto = new CommentDto();
        dto.content = "needs hiding";
        dto.exercisePublicId = exercise.publicId;
        final CommentViewDto created = this.as(this.userRepository.findByUsername("student1")).createComment(dto);
        final var admin = this.userRepository.findByUsername("admin");
        assertNotNull(admin);

        this.as(admin).moderateComment(created.publicId, "HIDE", "spam");

        final var hidden = this.commentService.findByStatus(CREDENTIALS, CommentStatus.HIDDEN);
        assertTrue(hidden.stream().anyMatch(c -> c.publicId.equals(created.publicId)));
        assertEquals(admin.publicId,
                this.commentRepository.findByPublicId(created.publicId).orElseThrow().moderator.publicId);
        verify(this.permissionService).requireCommentAdd();
        verify(this.permissionService).requireCommentEdit();
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("editComment updates content for the author and marks it edited")
    @TestTransaction
    void testEditComment_authorCanEdit() {
        final ExerciseViewDto exercise = this.createCommentableExercise();
        final var student = this.userRepository.findByUsername("student1");
        final var dto = new CommentDto();
        dto.content = "original content";
        dto.exercisePublicId = exercise.publicId;
        final CommentViewDto created = this.as(student).createComment(dto);

        final var editDto = new CommentDto();
        editDto.content = "edited content";
        final CommentViewDto edited = this.as(student).editComment(created.publicId, editDto);

        assertEquals("edited content", edited.content);

        final var persisted = this.commentRepository.findByPublicId(created.publicId);
        assertTrue(persisted.isPresent());
        assertEquals("edited content", persisted.get().content, "Edited content should be persisted in the database");
        assertNotNull(persisted.get().lastEdit, "a change of the text marks the comment edited");
        verify(this.permissionService, never()).requireCommentEdit();
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("editComment calls requireCommentEdit for non-author")
    @TestTransaction
    void testEditComment_nonAuthorRequiresPermission() {
        final ExerciseViewDto exercise = this.createCommentableExercise();
        final var student1 = this.userRepository.findByUsername("student1");
        final var student2 = this.userRepository.findByUsername("student2");
        final var dto = new CommentDto();
        dto.content = "student1's comment";
        dto.exercisePublicId = exercise.publicId;
        final CommentViewDto created = this.as(student1).createComment(dto);

        doThrow(new PermissionDeniedException("Forbidden")).when(this.permissionService).requireCommentEdit();

        final var editDto = new CommentDto();
        editDto.content = "student2 sneaking in";

        final var ex = assertThrows(PermissionDeniedException.class,
                () -> this.as(student2).editComment(created.publicId, editDto));
        assertEquals("Forbidden", ex.getMessage());

        final var reloaded = this.commentRepository.findByPublicId(created.publicId).orElseThrow();
        assertEquals(created.content, reloaded.content, "Comment content should be unchanged after failed edit");
        verify(this.permissionService).requireCommentEdit();
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest
    @EnumSource(names = { "HIDDEN", "DELETED" })
    @DisplayName("editComment refuses the author of a comment that is not visible")
    @TestTransaction
    void testEditComment_authorRefusedUnlessVisible(final CommentStatus status) {
        final var exercise = this.commentableExercise();
        final var student = this.userRepository.findByUsername("student1");
        final var comment = this.persistComment(exercise, student, null, "original content", status,
                LocalDateTime.now(ZoneId.systemDefault()).minusHours(1));

        final var editDto = new CommentDto();
        editDto.content = "edited content";
        final var ex =
                assertThrows(ValidationException.class, () -> this.as(student).editComment(comment.publicId, editDto));

        assertEquals(AppConstants.COMMENT_UNAVAILABLE_MESSAGE, ex.getMessage());
        this.entityManager.flush();
        this.entityManager.clear();
        assertEquals("original content", this.commentRepository.findByPublicId(comment.publicId).orElseThrow().content);
        verify(this.permissionService, never()).requireCommentEdit();
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest
    @EnumSource(names = { "VISIBLE", "DELETED", "HIDDEN" })
    @DisplayName("editComment refuses the author of a visible reply only under a hidden thread head")
    @TestTransaction
    void testEditComment_authorOfReplyUnderHead(final CommentStatus headStatus) {
        final var exercise = this.commentableExercise();
        final var student = this.userRepository.findByUsername("student1");
        final var now = LocalDateTime.now(ZoneId.systemDefault());
        final var head = this.persistComment(exercise, this.userRepository.findByUsername("student2"), null, "head",
                headStatus, now.minusHours(2));
        final var reply = this.persistComment(exercise, student, head, "original content", CommentStatus.VISIBLE,
                now.minusHours(1));
        final var editDto = new CommentDto();
        editDto.content = "edited content";

        if (headStatus == CommentStatus.HIDDEN) {
            final var ex = assertThrows(ValidationException.class,
                    () -> this.as(student).editComment(reply.publicId, editDto));
            assertEquals(AppConstants.COMMENT_UNAVAILABLE_MESSAGE, ex.getMessage());
            assertEquals("original content", reply.content);
        } else {
            this.as(student).editComment(reply.publicId, editDto);
            assertEquals("edited content", reply.content);
        }
        verify(this.permissionService, never()).requireCommentEdit();
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest
    @EnumSource(CommentStatus.class)
    @DisplayName("editComment lets a caller with the permission edit another user's comment in any status")
    @TestTransaction
    void testEditComment_moderatorEditsAnyStatus(final CommentStatus status) {
        final var exercise = this.commentableExercise();
        final var student = this.userRepository.findByUsername("student1");
        final var moderator = this.userRepository.findByUsername("teacher");
        final var comment = this.persistComment(exercise, student, null, "original content", status,
                LocalDateTime.now(ZoneId.systemDefault()).minusHours(1));

        final var editDto = new CommentDto();
        editDto.content = "moderated content";
        this.as(moderator).editComment(comment.publicId, editDto);

        assertEquals("moderated content",
                this.commentRepository.findByPublicId(comment.publicId).orElseThrow().content);
        verify(this.permissionService).requireCommentEdit();
    }

    /** Persists a comment directly, with the given creation time (the column is generated, so it is set by SQL). */
    private CommentEntity persistComment(final ExerciseEntity exercise, final UserEntity author,
            @Nullable final CommentEntity parent, final String content, final CommentStatus status,
            final LocalDateTime created) {
        final var comment = new CommentEntity();
        comment.content = content;
        comment.exercise = exercise;
        comment.user = author;
        comment.parentComment = parent;
        comment.status = status;
        this.commentRepository.persist(comment);
        this.entityManager.flush();
        this.entityManager.createNativeQuery("UPDATE comments SET created = ?1 WHERE id = ?2").setParameter(1, created)
                .setParameter(2, comment.id).executeUpdate();
        return comment;
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest
    @EnumSource(CommentStatus.class)
    @DisplayName("A reply to a visible reply is stored under its top-level comment: deleted allowed, hidden not")
    @TestTransaction
    void testCreateComment_replyToReplyStoredUnderTopLevel(final CommentStatus headStatus) {
        final var exercise = this.commentableExercise();
        final var student = this.userRepository.findByUsername("student1");
        final var now = LocalDateTime.now(ZoneId.systemDefault());
        final var root = this.persistComment(exercise, student, null, "root", headStatus, now.minusHours(3));
        final var reply =
                this.persistComment(exercise, student, root, "reply", CommentStatus.VISIBLE, now.minusHours(2));
        // From a fresh persistence context the head is reached through a lazy proxy
        this.entityManager.flush();
        this.entityManager.clear();
        final var dto = new CommentDto();
        dto.content = "answer to the reply";
        dto.exercisePublicId = exercise.publicId;
        dto.parentCommentPublicId = reply.publicId;

        if (headStatus == CommentStatus.HIDDEN) {
            final var ex = assertThrows(ValidationException.class, () -> this.as(student).createComment(dto));
            assertEquals(AppConstants.COMMENT_UNAVAILABLE_MESSAGE, ex.getMessage());
            assertEquals(2L,
                    this.entityManager
                            .createQuery("SELECT COUNT(c) FROM CommentEntity c WHERE c.exercise.id = ?1", Long.class)
                            .setParameter(1, exercise.id).getSingleResult(),
                    "no comment is stored");
            return;
        }
        final var created = this.as(student).createComment(dto);
        assertEquals(root.id, this.commentRepository.findByPublicId(created.publicId).orElseThrow().parentComment.id);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("listCommentThreads pages the comments and attaches visible replies to their parent, oldest first; "
            + "a deleted head with a visible reply is a placeholder without content, author or edit time")
    @TestTransaction
    void testListCommentThreads_repliesPerParent() {
        final var exercise = this.commentableExercise();
        final var student = this.userRepository.findByUsername("student1");
        final var teacher = this.userRepository.findByUsername("teacher");
        final var now = LocalDateTime.now(ZoneId.systemDefault());
        final var first =
                this.persistComment(exercise, student, null, "first", CommentStatus.VISIBLE, now.minusMinutes(30));
        final var second =
                this.persistComment(exercise, student, null, "second", CommentStatus.VISIBLE, now.minusMinutes(20));
        this.persistComment(exercise, student, null, "hidden top", CommentStatus.HIDDEN, now.minusMinutes(10));
        this.persistComment(exercise, teacher, first, "first newer", CommentStatus.VISIBLE, now.minusMinutes(5));
        this.persistComment(exercise, teacher, first, "first older", CommentStatus.VISIBLE, now.minusMinutes(15));
        this.persistComment(exercise, teacher, first, "first hidden", CommentStatus.HIDDEN, now.minusMinutes(8));
        this.persistComment(exercise, teacher, second, "second only", CommentStatus.VISIBLE, now.minusMinutes(2));
        final var deleted =
                this.persistComment(exercise, student, null, "secret", CommentStatus.DELETED, now.minusMinutes(40));
        this.persistComment(exercise, teacher, deleted, "kept", CommentStatus.VISIBLE, now.minusMinutes(39));
        this.persistComment(exercise, teacher, deleted, "gone", CommentStatus.DELETED, now.minusMinutes(38));
        final var deletedHiddenReply =
                this.persistComment(exercise, student, null, "secret two", CommentStatus.DELETED, now.minusMinutes(37));
        this.persistComment(exercise, teacher, deletedHiddenReply, "hidden reply", CommentStatus.HIDDEN,
                now.minusMinutes(36));
        this.persistComment(exercise, student, null, "secret three", CommentStatus.DELETED, now.minusMinutes(35));
        final var deletedWithDeletedReply = this.persistComment(exercise, student, null, "secret four",
                CommentStatus.DELETED, now.minusMinutes(34));
        this.persistComment(exercise, teacher, deletedWithDeletedReply, "gone too", CommentStatus.DELETED,
                now.minusMinutes(33));
        // Mark every row edited, so the placeholder's missing last edit is withheld, not absent
        this.entityManager.flush();
        this.entityManager.createNativeQuery("UPDATE comments SET last_edit = created WHERE exercise_id = ?1")
                .setParameter(1, exercise.id).executeUpdate();
        this.entityManager.clear();

        final var threads = this.commentService.listCommentThreads(CREDENTIALS, exercise.id, 0, 10, 10);

        assertEquals(3, threads.size(),
                "the hidden and the deleted top-level comments without a visible reply are not threads");
        assertEquals("second", threads.get(0).comment().content);
        assertEquals(List.of("second only"), threads.get(0).replies().stream().map(r -> r.content).toList());
        assertEquals("first", threads.get(1).comment().content);
        assertEquals(List.of("first older", "first newer"),
                threads.get(1).replies().stream().map(r -> r.content).toList());
        final var head = threads.get(2).comment();
        assertEquals(deleted.publicId, head.publicId);
        assertEquals(CommentStatus.DELETED, head.status);
        assertNull(head.content, "the text of a deleted comment never leaves the server");
        assertNotNull(threads.get(0).comment().lastEdit, "control: every row was marked edited");
        assertNull(head.lastEdit, "a placeholder does not show a last edit");
        assertNull(head.username, "a placeholder does not show its author");
        assertEquals(List.of("kept"), threads.get(2).replies().stream().map(r -> r.content).toList());

        final var page1 = this.commentService.listCommentThreads(CREDENTIALS, exercise.id, 1, 1, 10);
        assertEquals(List.of("first"), page1.stream().map(t -> t.comment().content).toList());
        assertEquals(2, page1.get(0).replies().size());
        final var page2 = this.commentService.listCommentThreads(CREDENTIALS, exercise.id, 2, 1, 10);
        assertEquals(List.of(deleted.publicId), page2.stream().map(t -> t.comment().publicId).toList());
        assertEquals(CommentStatus.DELETED, page2.get(0).comment().status);
        assertTrue(this.commentService.listCommentThreads(CREDENTIALS, exercise.id, 3, 1, 10).isEmpty());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("listCommentThreads gives each thread its newest visible replies, oldest first, and says when older "
            + "ones exist; equal creation times count the higher id as newer")
    @TestTransaction
    void testListCommentThreads_newestRepliesPerThread() {
        final var exercise = this.commentableExercise();
        final var student = this.userRepository.findByUsername("student1");
        final var teacher = this.userRepository.findByUsername("teacher");
        final var now = LocalDateTime.now(ZoneId.systemDefault());
        final var many = this.persistComment(exercise, student, null, "many", CommentStatus.VISIBLE, now.minusHours(9));
        final var exact =
                this.persistComment(exercise, student, null, "exact", CommentStatus.VISIBLE, now.minusHours(8));
        this.persistComment(exercise, student, null, "none", CommentStatus.VISIBLE, now.minusHours(7));
        final var tie = this.persistComment(exercise, student, null, "tie", CommentStatus.VISIBLE, now.minusHours(6));
        for (int i = 1; i <= 4; i++) {
            this.persistComment(exercise, teacher, many, "m" + i, CommentStatus.VISIBLE, now.minusMinutes(60 - i));
        }
        this.persistComment(exercise, teacher, many, "newer hidden", CommentStatus.HIDDEN, now.minusMinutes(1));
        this.persistComment(exercise, teacher, exact, "e1", CommentStatus.VISIBLE, now.minusMinutes(30));
        this.persistComment(exercise, teacher, exact, "e2", CommentStatus.VISIBLE, now.minusMinutes(29));
        final var same = now.minusMinutes(20);
        for (int i = 1; i <= 3; i++) {
            this.persistComment(exercise, teacher, tie, "t" + i, CommentStatus.VISIBLE, same);
        }
        this.entityManager.flush();
        this.entityManager.clear();

        final var byHead = new HashMap<String, CommentThreadDto>();
        this.commentService.listCommentThreads(CREDENTIALS, exercise.id, 0, 10, 2)
                .forEach(t -> byHead.put(t.comment().content, t));

        assertEquals(4, byHead.size());
        assertEquals(List.of("m3", "m4"), byHead.get("many").replies().stream().map(r -> r.content).toList());
        assertTrue(byHead.get("many").hasEarlierReplies());
        assertEquals(List.of("e1", "e2"), byHead.get("exact").replies().stream().map(r -> r.content).toList());
        assertFalse(byHead.get("exact").hasEarlierReplies());
        assertTrue(byHead.get("none").replies().isEmpty());
        assertFalse(byHead.get("none").hasEarlierReplies());
        assertEquals(List.of("t2", "t3"), byHead.get("tie").replies().stream().map(r -> r.content).toList());
        assertTrue(byHead.get("tie").hasEarlierReplies());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("listReplies returns every visible reply of a visible or deleted top-level comment, oldest first, "
            + "and refuses a hidden one, an unknown id and a reply")
    @TestTransaction
    void testListReplies_visibilityAndOrder() {
        final var exercise = this.commentableExercise();
        final var student = this.userRepository.findByUsername("student1");
        final var teacher = this.userRepository.findByUsername("teacher");
        final var now = LocalDateTime.now(ZoneId.systemDefault());
        final var visible =
                this.persistComment(exercise, student, null, "visible", CommentStatus.VISIBLE, now.minusHours(3));
        final var deleted =
                this.persistComment(exercise, student, null, "deleted", CommentStatus.DELETED, now.minusHours(2));
        final var hidden =
                this.persistComment(exercise, student, null, "hidden", CommentStatus.HIDDEN, now.minusHours(1));
        final var reply =
                this.persistComment(exercise, teacher, visible, "b", CommentStatus.VISIBLE, now.minusMinutes(5));
        this.persistComment(exercise, teacher, visible, "a", CommentStatus.VISIBLE, now.minusMinutes(9));
        this.persistComment(exercise, teacher, visible, "c hidden", CommentStatus.HIDDEN, now.minusMinutes(1));
        this.persistComment(exercise, teacher, deleted, "d2", CommentStatus.VISIBLE, now.minusMinutes(4));
        this.persistComment(exercise, teacher, deleted, "d1", CommentStatus.VISIBLE, now.minusMinutes(6));
        this.persistComment(exercise, teacher, hidden, "h", CommentStatus.VISIBLE, now.minusMinutes(3));
        this.entityManager.flush();
        this.entityManager.clear();

        assertEquals(List.of("a", "b"),
                this.commentService.listReplies(CREDENTIALS, visible.publicId).stream().map(r -> r.content).toList());
        assertEquals(List.of("d1", "d2"),
                this.commentService.listReplies(CREDENTIALS, deleted.publicId).stream().map(r -> r.content).toList());
        for (final String id : List.of(hidden.publicId, UlidUtil.generate(), reply.publicId)) {
            final var e =
                    assertThrows(ValidationException.class, () -> this.commentService.listReplies(CREDENTIALS, id));
            assertEquals(AppConstants.COMMENT_UNAVAILABLE_MESSAGE, e.getMessage());
        }
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("listReplies refuses an ended or missing session")
    @TestTransaction
    void testListReplies_sessionChecked() {
        final var headId =
                this.persistComment(this.commentableExercise(), this.userRepository.findByUsername("student1"), null,
                        "head", CommentStatus.VISIBLE, LocalDateTime.now(ZoneId.systemDefault())).publicId;
        this.assertSessionChecked(credentials -> this.commentService.listReplies(credentials, headId));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("listCommentThreads refuses an ended or missing session")
    @TestTransaction
    void testListCommentThreads_sessionChecked() {
        final var exerciseId = this.createCommentableExercise().id;
        this.assertSessionChecked(
                credentials -> this.commentService.listCommentThreads(credentials, exerciseId, 0, 10, 10));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("listCommentThreads refuses fewer than one reply per thread")
    @TestTransaction
    void testListCommentThreads_repliesPerThreadBelowOne() {
        final var exerciseId = this.createCommentableExercise().id;
        assertThrows(IllegalArgumentException.class,
                () -> this.commentService.listCommentThreads(CREDENTIALS, exerciseId, 0, 10, 0));
    }

    /** Runs a read with no, an ended and a valid session: the first two are refused, the last passes the check. */
    @SuppressWarnings("NullAway")
    private void assertSessionChecked(final Consumer<SessionCredentials> read) {
        final var stale = new SessionCredentials("stale-public-id", "old-stamp", "session-key");
        when(this.authService.requireSessionUser(null))
                .thenThrow(new ValidationException(AppConstants.SESSION_ENDED_MESSAGE));
        when(this.authService.requireSessionUser(stale))
                .thenThrow(new ValidationException(AppConstants.SESSION_ENDED_MESSAGE));

        for (final SessionCredentials credentials : new SessionCredentials[] { null, stale }) {
            final var e = assertThrows(ValidationException.class, () -> read.accept(credentials));
            assertEquals(AppConstants.SESSION_ENDED_MESSAGE, e.getMessage());
        }
        read.accept(CREDENTIALS);
        verify(this.authService).requireSessionUser(CREDENTIALS);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("listCommentThreads issues a fixed number of statements however many authors and replies")
    @TestTransaction
    void testListCommentThreads_statementCount() {
        final var exercise = this.commentableExercise();
        final var noRepliesExercise = this.commentableExercise();
        final var emptyExerciseId = this.createCommentableExercise().id;
        final var student1 = this.userRepository.findByUsername("student1");
        final var student2 = this.userRepository.findByUsername("student2");
        final var replier = this.userRepository.findByUsername("teacher");
        final var now = LocalDateTime.now(ZoneId.systemDefault());
        final var a = this.persistComment(exercise, student1, null, "a", CommentStatus.VISIBLE, now.minusMinutes(9));
        final var b = this.persistComment(exercise, student2, null, "b", CommentStatus.VISIBLE, now.minusMinutes(8));
        this.persistComment(exercise, student1, null, "c", CommentStatus.VISIBLE, now.minusMinutes(7));
        this.persistComment(exercise, replier, a, "reply a1", CommentStatus.VISIBLE, now.minusMinutes(6));
        this.persistComment(exercise, replier, a, "reply a2", CommentStatus.VISIBLE, now.minusMinutes(5));
        this.persistComment(exercise, replier, b, "reply b1", CommentStatus.VISIBLE, now.minusMinutes(4));
        this.persistComment(noRepliesExercise, student1, null, "x", CommentStatus.VISIBLE, now.minusMinutes(3));
        this.persistComment(noRepliesExercise, student2, null, "y", CommentStatus.VISIBLE, now.minusMinutes(2));
        final var stale = new SessionCredentials("stale-public-id", "old-stamp", "session-key");
        when(this.authService.requireSessionUser(stale))
                .thenThrow(new ValidationException(AppConstants.SESSION_ENDED_MESSAGE));

        final var statistics =
                this.entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        // Counts the statements of one call. Everything persisted above sits in the first-level cache; without the
        // flush and clear a lazy load would cost no statement and the count would not notice an N+1
        final ToLongFunction<Runnable> statementsOf = call -> {
            this.entityManager.flush();
            this.entityManager.clear();
            final boolean wasEnabled = statistics.isStatisticsEnabled();
            statistics.setStatisticsEnabled(true);
            try {
                statistics.clear();
                call.run();
                return statistics.getPrepareStatementCount();
            } finally {
                statistics.setStatisticsEnabled(wasEnabled);
            }
        };

        // AuthService is mocked in this class, so a passing session check issues no SQL
        assertEquals(0,
                statementsOf.applyAsLong(() -> assertThrows(ValidationException.class,
                        () -> this.commentService.listCommentThreads(stale, exercise.id, 0, 10, 10))),
                "a refused session reads nothing: the check runs before any query");
        assertEquals(1,
                statementsOf.applyAsLong(() -> assertTrue(
                        this.commentService.listCommentThreads(CREDENTIALS, emptyExerciseId, 0, 10, 10).isEmpty())),
                "an empty page costs only the page query, no reply query");
        assertEquals(2,
                statementsOf.applyAsLong(() -> assertEquals(2,
                        this.commentService.listCommentThreads(CREDENTIALS, noRepliesExercise.id, 0, 10, 10).size())),
                "page query (top-level comments with authors and exercise fetched) + reply query finding nothing");
        final var threads = new ArrayList<CommentThreadDto>();
        assertEquals(2, statementsOf.applyAsLong(
                () -> threads.addAll(this.commentService.listCommentThreads(CREDENTIALS, exercise.id, 0, 10, 10))),
                "page query + reply query, no per-comment or per-author lookups");
        assertEquals(3, threads.size());
        assertEquals(List.of(2, 1, 0), List.of(threads.get(2).replies().size(), threads.get(1).replies().size(),
                threads.get(0).replies().size()));
        assertEquals(2,
                statementsOf.applyAsLong(() -> assertTrue(this.commentService
                        .listCommentThreads(CREDENTIALS, exercise.id, 0, 10, 1).get(2).hasEarlierReplies())),
                "a bound of 1 with a thread over it is still the same two statements");
        assertEquals(0, statementsOf.applyAsLong(() -> assertThrows(ValidationException.class,
                () -> this.commentService.listReplies(stale, a.publicId))), "a refused session reads nothing");
        assertEquals(2,
                statementsOf.applyAsLong(
                        () -> assertEquals(2, this.commentService.listReplies(CREDENTIALS, a.publicId).size())),
                "the thread's head + its replies");
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("findByUserId returns only comments by that user")
    @TestTransaction
    void testFindByUserId_filtered() {
        final ExerciseViewDto exercise = this.createCommentableExercise();
        final var student = this.userRepository.findByUsername("student1");
        final var dto = new CommentDto();
        dto.content = "my comment";
        dto.exercisePublicId = exercise.publicId;
        this.as(student).createComment(dto);

        final var results = this.commentService.findByUserId(CREDENTIALS, student.id);
        assertNotNull(results);
        assertFalse(results.isEmpty());
        assertTrue(results.stream().allMatch(c -> student.username.equals(c.username)),
                "All comments should belong to student1");
    }

    @Test
    @DisplayName("searchComments returns empty list for blank query")
    @TestTransaction
    void testSearchComments_blank() {
        final var results = this.commentService.searchComments(CREDENTIALS, "");
        assertNotNull(results);
        assertTrue(results.isEmpty(), "Blank search should return empty list per service contract");
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("searchComments finds content with a dotted capital I")
    @TestTransaction
    void testSearchComments_dottedCapitalI() {
        final var dto = new CommentDto();
        dto.content = "İstanbul";
        dto.exercisePublicId = this.createCommentableExercise().publicId;
        this.as(this.userRepository.findByUsername("student1")).createComment(dto);

        final var results = this.commentService.searchComments(CREDENTIALS, "İstanbul");
        assertTrue(results.stream().anyMatch(c -> "İstanbul".equals(c.content)));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("searchComments finds a comment by part of its content")
    @TestTransaction
    void testSearchComments_substring() {
        final var part = UUID.randomUUID().toString();
        final var content = "Before " + part + " after";
        this.as(this.userRepository.findByUsername("student1")).createComment(this.commentDto(content));

        final var results = this.commentService.searchComments(CREDENTIALS, part);
        assertTrue(results.stream().anyMatch(c -> content.equals(c.content)));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("findFlaggedComments with minFlags=0 returns non-null list")
    @TestTransaction
    void testFindFlaggedComments_zeroMin() {
        final ExerciseViewDto exercise = this.createCommentableExercise();
        final var student = this.userRepository.findByUsername("student1");
        final var dto = new CommentDto();
        dto.content = "flaggable comment";
        dto.exercisePublicId = exercise.publicId;
        final CommentViewDto created = this.as(student).createComment(dto);

        final var entity = this.commentRepository.findByPublicId(created.publicId).orElseThrow();
        entity.flagsCount = 2;

        final var results = this.commentService.findFlaggedComments(CREDENTIALS, 0);
        assertNotNull(results);
        assertTrue(results.stream().anyMatch(c -> created.publicId.equals(c.publicId)),
                "Flagged comment should appear in results");
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("findByStatus VISIBLE returns visible comments")
    @TestTransaction
    void testFindByStatus_visible() {
        final ExerciseViewDto exercise = this.createCommentableExercise();
        final var student = this.userRepository.findByUsername("student1");
        final var dto = new CommentDto();
        dto.content = "visible comment";
        dto.exercisePublicId = exercise.publicId;
        final CommentViewDto created = this.as(student).createComment(dto);

        final var visible = this.commentService.findByStatus(CREDENTIALS, CommentStatus.VISIBLE);
        assertNotNull(visible);
        assertTrue(visible.stream().anyMatch(c -> c.publicId.equals(created.publicId)),
                "Newly created comment should have VISIBLE status");
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("getAllComments returns non-null list that includes newly created comment")
    @TestTransaction
    void testGetAllComments() {
        final ExerciseViewDto exercise = this.createCommentableExercise();
        final var student = this.userRepository.findByUsername("student1");
        final var dto = new CommentDto();
        dto.content = "all comments test";
        dto.exercisePublicId = exercise.publicId;
        final CommentViewDto created = this.as(student).createComment(dto);

        final var all = this.commentService.getAllComments(CREDENTIALS);
        assertNotNull(all);
        assertTrue(all.stream().anyMatch(c -> c.publicId.equals(created.publicId)),
                "Newly created comment should appear in getAllComments");
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("hard delete removes comment from repository")
    @TestTransaction
    void testHardDeleteComment() {
        final ExerciseViewDto exercise = this.createCommentableExercise();
        final var student = this.userRepository.findByUsername("student1");
        final var dto = new CommentDto();
        dto.content = "to hard delete";
        dto.exercisePublicId = exercise.publicId;
        final CommentViewDto created = this.as(student).createComment(dto);

        this.as(student).deleteComment(created.publicId, false);

        assertFalse(this.commentRepository.findByPublicId(created.publicId).isPresent(),
                "Hard-deleted comment should be removed from the repository");
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("createComment rejects unpublished exercise")
    @TestTransaction
    void testCreateComment_unpublishedExercise() {
        final var teacher = this.userRepository.findByUsername("teacher");
        assertNotNull(teacher);
        final var exDto = new ExerciseDto();
        exDto.title = "unpublished_" + UUID.randomUUID().toString().substring(0, 8);
        exDto.content = "x";
        exDto.published = false;
        exDto.commentable = true;
        final var ex = this.exerciseService.createExercise(exDto);

        final var dto = new CommentDto();
        dto.content = "test";
        dto.exercisePublicId = ex.publicId;

        final var thrown = this.refusedWithoutWarning(this.userRepository.findByUsername("student1"), dto);
        assertEquals("Cannot comment on unpublished exercise", thrown.getMessage());
    }

    @Test
    @DisplayName("createComment rejects missing exercise by default")
    @TestTransaction
    void testCreateComment_missingExercisePublicId() {
        final var student = this.userRepository.findByUsername("student1");
        assertNotNull(student);
        final var dto = new CommentDto();
        dto.content = "test";
        dto.exercisePublicId = null;

        assertThrows(ValidationException.class, () -> this.as(student).createComment(dto));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("createComment with non-existent parent publicId is refused")
    @TestTransaction
    void testCreateComment_nonexistentParent() {
        final var exercise = this.createCommentableExercise();
        final var student = this.userRepository.findByUsername("student1");
        final var dto = new CommentDto();
        dto.content = "reply to nowhere";
        dto.exercisePublicId = exercise.publicId;
        dto.parentCommentPublicId = "00000000000000000000000000";

        final var ex = assertThrows(ValidationException.class, () -> this.as(student).createComment(dto));
        assertEquals(AppConstants.COMMENT_UNAVAILABLE_MESSAGE, ex.getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("createComment with parent from different exercise throws IllegalArgumentException")
    @TestTransaction
    void testCreateComment_parentDifferentExercise() {
        final var exercise1 = this.createCommentableExercise();
        final var exercise2 = this.createCommentableExercise();
        final var student = this.userRepository.findByUsername("student1");

        final var parentDto = new CommentDto();
        parentDto.content = "parent";
        parentDto.exercisePublicId = exercise1.publicId;
        final var parent = this.as(student).createComment(parentDto);

        final var replyDto = new CommentDto();
        replyDto.content = "reply";
        replyDto.exercisePublicId = exercise2.publicId;
        replyDto.parentCommentPublicId = parent.publicId;

        final var ex = assertThrows(IllegalArgumentException.class, () -> this.as(student).createComment(replyDto));
        assertEquals("Parent comment belongs to a different exercise", ex.getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("findByDateRange returns empty list for null dates")
    @TestTransaction
    void testFindByDateRange_nullDates() {
        assertTrue(this.commentService.findByDateRange(CREDENTIALS, null, null).isEmpty());
    }

    @Test
    @DisplayName("findByDateRange returns empty list for invalid date strings")
    @TestTransaction
    void testFindByDateRange_invalidDates() {
        assertTrue(this.commentService.findByDateRange(CREDENTIALS, "not-a-date", "also-not-a-date").isEmpty());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("flagComment calls through to flagging service")
    @TestTransaction
    void testFlagComment() {
        final var exercise = this.createCommentableExercise();
        final var student = this.userRepository.findByUsername("student1");
        final var otherStudent = this.userRepository.findByUsername("student2");
        assertNotNull(otherStudent, "student2 fixture must exist");
        final var dto = new CommentDto();
        dto.content = "flaggable";
        dto.exercisePublicId = exercise.publicId;
        final CommentViewDto created = this.as(student).createComment(dto);

        // Use a different user to flag (can't flag own comment)
        this.as(otherStudent).flagComment(created.publicId, "inappropriate");

        final var flagged = this.commentRepository.findByPublicId(created.publicId).orElseThrow();
        assertEquals(1, flagged.flagsCount);
        assertTrue(this.commentFlagRepository.hasUserFlaggedComment(flagged.id, otherStudent.id));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("searchComments(null) returns empty list")
    void testSearchComments_null() {
        assertTrue(this.commentService.searchComments(CREDENTIALS, null).isEmpty());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("findByDateRange returns results for valid date strings")
    @TestTransaction
    void testFindByDateRange_validDates() {
        final var exercise = this.createCommentableExercise();
        final var student = this.userRepository.findByUsername("student1");
        final var dto = new CommentDto();
        dto.content = "date range test";
        dto.exercisePublicId = exercise.publicId;
        this.as(student).createComment(dto);

        final String today = LocalDate.now(ZoneId.systemDefault()).toString();
        final String tomorrow = LocalDate.now(ZoneId.systemDefault()).plusDays(1).toString();
        final var results = this.commentService.findByDateRange(CREDENTIALS, today, tomorrow);
        assertNotNull(results);
        assertFalse(results.isEmpty());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("editComment and deleteComment refuse a non-existent publicId as unavailable")
    @TestTransaction
    void testEditAndDeleteComment_notFound() {
        final var student = this.userRepository.findByUsername("student1");
        final var editDto = new CommentDto();
        editDto.content = "edited content";
        final var editEx = assertThrows(ValidationException.class,
                () -> this.as(student).editComment("00000000000000000000000000", editDto));
        assertEquals(AppConstants.COMMENT_UNAVAILABLE_MESSAGE, editEx.getMessage());
        final var deleteEx = assertThrows(ValidationException.class,
                () -> this.as(student).deleteComment("00000000000000000000000000", false));
        assertEquals(AppConstants.COMMENT_UNAVAILABLE_MESSAGE, deleteEx.getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("every comment write refuses an ended session and changes nothing")
    @TestTransaction
    void testEndedSession_refusesEveryWrite() {
        final var exercise = this.createCommentableExercise();
        final var student = this.userRepository.findByUsername("student1");
        final var dto = new CommentDto();
        dto.content = "comment to keep";
        dto.exercisePublicId = exercise.publicId;
        final var created = this.as(student).createComment(dto);

        final var editDto = new CommentDto();
        editDto.content = "new content";
        when(this.authService.requireCurrentUser())
                .thenThrow(new ValidationException(AppConstants.SESSION_ENDED_MESSAGE));
        final Executable[] writes = { () -> this.commentService.createComment(dto),
                () -> this.commentService.editComment(created.publicId, editDto),
                () -> this.commentService.deleteComment(created.publicId, true),
                () -> this.commentService.flagComment(created.publicId, "spam"),
                () -> this.commentService.moderateComment(created.publicId, "HIDE", "spam") };
        for (final Executable write : writes) {
            final var ex = assertThrows(ValidationException.class, write);
            assertEquals(AppConstants.SESSION_ENDED_MESSAGE, ex.getMessage());
        }

        final var reloaded = this.commentRepository.findByPublicId(created.publicId).orElseThrow();
        assertEquals("comment to keep", reloaded.content, "Comment content must be unchanged");
        assertEquals(CommentStatus.VISIBLE, reloaded.status, "Comment must be neither deleted nor hidden");
        assertEquals(0, reloaded.flagsCount, "Comment must not be flagged");
        assertEquals(1, this.commentService.findByExerciseId(CREDENTIALS, exercise.id).size(),
                "No second comment may be stored");
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("createComment persists the session user as author and rate-limits on that user")
    @TestTransaction
    void testCreateComment_authorIsSessionUser() {
        final var exercise = this.createCommentableExercise();
        final var student = this.userRepository.findByUsername("student2");
        final var dto = new CommentDto();
        dto.content = "authored by the session user";
        dto.exercisePublicId = exercise.publicId;

        final var created = this.as(student).createComment(dto);

        assertEquals(student.publicId,
                this.commentRepository.findByPublicId(created.publicId).orElseThrow().user.publicId);
        verify(this.commentRateLimitService).checkRateLimit(student.id);
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest
    @EnumSource(value = CommentStatus.class, names = { "HIDDEN", "DELETED" })
    @DisplayName("createComment refuses a reply to a hidden or deleted parent")
    @TestTransaction
    void testCreateComment_parentNotVisible(final CommentStatus status) {
        final var exercise = this.createCommentableExercise();
        final var student = this.userRepository.findByUsername("student1");
        final var parentDto = new CommentDto();
        parentDto.content = "parent";
        parentDto.exercisePublicId = exercise.publicId;
        final var parent = this.as(student).createComment(parentDto);
        this.commentRepository.findByPublicId(parent.publicId).orElseThrow().status = status;

        final var replyDto = new CommentDto();
        replyDto.content = "reply";
        replyDto.exercisePublicId = exercise.publicId;
        replyDto.parentCommentPublicId = parent.publicId;

        final var ex = assertThrows(ValidationException.class, () -> this.as(student).createComment(replyDto));
        assertEquals(AppConstants.COMMENT_UNAVAILABLE_MESSAGE, ex.getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("createComment with an unknown exercise publicId is refused")
    @TestTransaction
    void testCreateComment_unknownExercise() {
        final var student = this.userRepository.findByUsername("student1");
        final var dto = new CommentDto();
        dto.content = "nowhere";
        dto.exercisePublicId = UlidUtil.generate();

        final var ex = this.refusedWithoutWarning(student, dto);
        assertEquals("Exercise not found", ex.getMessage());
    }

    private static boolean isDailyLimitWarning(final String message) {
        return message.contains("Daily comment limit reached");
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("createComment fires one daily-limit event naming the author when it brings the author to the daily"
            + " limit, and logs no warning before the commit")
    @TestTransaction
    void testCreateComment_firesDailyLimitEvent() {
        final var exercise = this.createCommentableExercise();
        final var student = this.userRepository.findByUsername("student1");
        when(this.commentRateLimitService.checkRateLimit(anyLong())).thenReturn(true);
        final var dto = new CommentDto();
        dto.content = "the last allowed comment";
        dto.exercisePublicId = exercise.publicId;
        this.eventRecorder.limitEvents().clear();

        final var warnings = TestLogCapture.warnings(CommentService.class, () -> this.as(student).createComment(dto));

        assertEquals(List.of(new DailyCommentLimitReachedEvent(student.id)), this.eventRecorder.limitEvents());
        assertTrue(warnings.stream().noneMatch(CommentServiceTest::isDailyLimitWarning),
                "logged only after the commit");
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = { "unknown exercise", "unknown parent" })
    @DisplayName("createComment fires no daily-limit event for a post refused after the rate-limit check")
    @TestTransaction
    void testCreateComment_noLimitEventWhenRefused(final String refusal) {
        final var student = this.userRepository.findByUsername("student1");
        when(this.commentRateLimitService.checkRateLimit(anyLong())).thenReturn(true);
        final var dto = new CommentDto();
        dto.content = "nowhere";
        final var unknownParent = "unknown parent".equals(refusal);
        dto.exercisePublicId = unknownParent ? this.createCommentableExercise().publicId : UlidUtil.generate();
        dto.parentCommentPublicId = unknownParent ? UlidUtil.generate() : null;
        this.eventRecorder.limitEvents().clear();

        assertThrows(ValidationException.class, () -> this.as(student).createComment(dto));

        verify(this.commentRateLimitService).checkRateLimit(student.id);
        assertTrue(this.eventRecorder.limitEvents().isEmpty());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("createComment fires no daily-limit event below the limit")
    @TestTransaction
    void testCreateComment_noLimitEventBelowLimit() {
        final var exercise = this.createCommentableExercise();
        final var student = this.userRepository.findByUsername("student1");
        final var dto = new CommentDto();
        dto.content = "an ordinary comment";
        dto.exercisePublicId = exercise.publicId;
        this.eventRecorder.limitEvents().clear();

        this.as(student).createComment(dto);

        assertTrue(this.eventRecorder.limitEvents().isEmpty());
    }

    @Test
    @DisplayName("the daily-limit warning is logged once, naming the author, after the transaction commits")
    void testDailyLimitWarningAfterCommit() {
        final var event = new DailyCommentLimitReachedEvent(42L);

        final var warnings =
                TestLogCapture
                        .warnings(CommentService.class,
                                () -> QuarkusTransaction
                                        .requiringNew().run(
                                                () -> assertTrue(
                                                        TestLogCapture
                                                                .warnings(CommentService.class,
                                                                        () -> this.dailyLimitEvents.fire(event))
                                                                .isEmpty(),
                                                        "not logged while the transaction is open")))
                        .stream().filter(CommentServiceTest::isDailyLimitWarning).toList();

        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains("userId=42"));
    }

    @Test
    @DisplayName("the daily-limit warning is never logged for a transaction that rolls back")
    void testDailyLimitWarningNotOnRollback() {
        final var warnings = TestLogCapture.warnings(CommentService.class, () -> {
            QuarkusTransaction.begin();
            this.dailyLimitEvents.fire(new DailyCommentLimitReachedEvent(42L));
            QuarkusTransaction.rollback();
        });

        assertTrue(warnings.stream().noneMatch(CommentServiceTest::isDailyLimitWarning));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("createComment fires one CommentCreatedEvent describing the created comment")
    @TestTransaction
    void testCreateComment_firesEvent() {
        final var exercise = this.createCommentableExercise();
        final var student = this.userRepository.findByUsername("student1");
        final var dto = new CommentDto();
        dto.content = "event content " + UUID.randomUUID();
        dto.exercisePublicId = exercise.publicId;
        this.eventRecorder.events().clear();

        final var created = new ArrayList<CommentViewDto>();
        final var lines = TestLogCapture.infoOrAbove(CommentService.class,
                () -> created.add(this.as(student).createComment(dto)));
        assertTrue(lines.isEmpty(), () -> "Unexpected log lines: " + lines);

        final var stored = this.commentRepository.findByPublicId(created.getFirst().publicId).orElseThrow();
        assertEquals(1, this.eventRecorder.events().size());
        final var event = this.eventRecorder.events().get(0);
        assertEquals(stored.id, event.getCommentId());
        assertEquals(stored.exercise.id, event.getExerciseId());
        assertEquals(student.id, event.getUserId());
        assertEquals(student.username, event.getUsername());
        assertEquals(dto.content, event.getContent());
        assertEquals(stored.created, event.getCreatedAt());
    }

    /** Test-scope observer that records the events the service fires, in the firing thread and transaction. */
    @ApplicationScoped
    static class EventRecorder {
        private final List<CommentCreatedEvent> events = new CopyOnWriteArrayList<>();
        private final List<DailyCommentLimitReachedEvent> limitEvents = new CopyOnWriteArrayList<>();

        // Methods, not field reads: the injected reference is a client proxy, whose own fields are empty
        List<CommentCreatedEvent> events() {
            return this.events;
        }

        List<DailyCommentLimitReachedEvent> limitEvents() {
            return this.limitEvents;
        }

        void record(@Observes final CommentCreatedEvent event) {
            this.events.add(event);
        }

        void recordLimit(@Observes final DailyCommentLimitReachedEvent event) {
            this.limitEvents.add(event);
        }
    }

    static Stream<String> blankContents() {
        return TestTexts.blankLookingCharacters();
    }

    @ParameterizedTest
    @MethodSource("blankContents")
    @DisplayName("Should refuse comment content that displays as blank, on create and on edit")
    @TestTransaction
    void shouldRefuseBlankLookingContent(final String blank) {
        final var student = Objects.requireNonNull(this.userRepository.findByUsername("student1"));
        final var dto = this.commentDto(blank);
        final String createdId =
                Objects.requireNonNull(this.as(student).createComment(this.commentDto("original content")).publicId);
        final var editDto = new CommentDto();
        editDto.content = blank;

        final var onCreate = assertThrows(ValidationException.class, () -> this.as(student).createComment(dto));
        final var onEdit =
                assertThrows(ValidationException.class, () -> this.as(student).editComment(createdId, editDto));

        assertEquals(ValidationException.class, onCreate.getClass());
        assertEquals("Comment content cannot be blank", onCreate.getMessage());
        assertEquals(ValidationException.class, onEdit.getClass());
        assertEquals("Comment content cannot be blank", onEdit.getMessage());
    }

    @Test
    @DisplayName("Should refuse an edit of plain spaces or an ideographic space, keep the content, log no line at INFO"
            + " or above for the edit, and no warning for a post of one")
    @TestTransaction
    void shouldRefuseBlankEditAndLogNoWarningForBlankPost() {
        final var student = Objects.requireNonNull(this.userRepository.findByUsername("student1"));
        final String createdId =
                Objects.requireNonNull(this.as(student).createComment(this.commentDto("original content")).publicId);

        for (final var blank : List.of("   ", Character.toString(0x3000))) {
            final var editDto = new CommentDto();
            editDto.content = blank;
            final var editLines = TestLogCapture.infoOrAbove(CommentService.class, () -> {
                final var onEdit =
                        assertThrows(ValidationException.class, () -> this.as(student).editComment(createdId, editDto));
                assertEquals("Comment content cannot be blank", onEdit.getMessage());
            });
            assertTrue(editLines.isEmpty(), editLines::toString);
            assertEquals("original content", this.commentRepository.findByPublicId(createdId).orElseThrow().content);
            assertEquals("Content is required",
                    this.refusedWithoutWarning(student, this.commentDto(blank)).getMessage());
        }
    }
}
