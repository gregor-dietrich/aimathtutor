package de.vptr.aimathtutor.service.comment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Objects;

import jakarta.inject.Inject;
import jakarta.validation.ValidationException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.vptr.aimathtutor.dto.CommentDto.CommentStatus;
import de.vptr.aimathtutor.entity.CommentEntity;
import de.vptr.aimathtutor.entity.ExerciseEntity;
import de.vptr.aimathtutor.entity.UserEntity;
import de.vptr.aimathtutor.repository.CommentRepository;
import de.vptr.aimathtutor.repository.ExerciseRepository;
import de.vptr.aimathtutor.repository.UserRepository;
import de.vptr.aimathtutor.service.security.PermissionService;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.TestCommentFactory;
import io.quarkus.test.InjectMock;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class CommentModerationServiceTest {

    @Inject
    CommentModerationService moderationService;

    @Inject
    CommentRepository commentRepository;

    @Inject
    UserRepository userRepository;

    @Inject
    ExerciseRepository exerciseRepository;

    @InjectMock
    PermissionService permissionService;

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should refuse a non-existent comment as unavailable")
    @TestTransaction
    void shouldRefuseNonExistentComment() {
        final UserEntity moderator = this.userRepository.findById(1L);
        final var ex = assertThrows(ValidationException.class, () -> this.moderationService
                .moderateComment("00000000000000000000000000", "HIDE", moderator, "reason"));
        assertEquals(AppConstants.COMMENT_UNAVAILABLE_MESSAGE, ex.getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should hide comment and set moderation fields")
    @TestTransaction
    void shouldHideComment() {
        final var fixture = this.createModerationFixture();

        this.moderationService.moderateComment(fixture.comment().publicId, "HIDE", fixture.moderator(),
                "Offensive content");

        assertEquals(CommentStatus.HIDDEN, fixture.comment().status);
        assertEquals("Offensive content", fixture.comment().moderationReason);
        assertEquals("HIDE", fixture.comment().moderationAction);
        assertNotNull(fixture.comment().moderatedAt);
        assertEquals(fixture.moderator().id, fixture.comment().moderator.id);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should show comment and clear flags")
    @TestTransaction
    void shouldShowComment() {
        final var fixture = this.createModerationFixture();
        fixture.comment().flagsCount = 3;
        fixture.comment().deletedBy = fixture.moderator();
        fixture.comment().deletedAt = LocalDateTime.now(ZoneId.systemDefault());

        this.moderationService.moderateComment(fixture.comment().publicId, "SHOW", fixture.moderator(), "Approved");

        assertEquals(CommentStatus.VISIBLE, fixture.comment().status);
        assertEquals(0, fixture.comment().flagsCount);
        assertNull(fixture.comment().deletedBy);
        assertNull(fixture.comment().deletedAt);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should restore deleted comment")
    @TestTransaction
    void shouldRestoreComment() {
        final var fixture = this.createModerationFixture();
        fixture.comment().status = CommentStatus.DELETED;
        fixture.comment().flagsCount = 4;
        fixture.comment().deletedBy = fixture.moderator();
        fixture.comment().deletedAt = LocalDateTime.now(ZoneId.systemDefault());

        this.moderationService.moderateComment(fixture.comment().publicId, "RESTORE", fixture.moderator(), "Restored");

        assertEquals(CommentStatus.VISIBLE, fixture.comment().status);
        assertEquals(0, fixture.comment().flagsCount);
        assertNull(fixture.comment().deletedBy);
        assertNull(fixture.comment().deletedAt);
        assertEquals("RESTORE", fixture.comment().moderationAction);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should delete comment and set deleted fields")
    @TestTransaction
    void shouldDeleteComment() {
        final var fixture = this.createModerationFixture();

        this.moderationService.moderateComment(fixture.comment().publicId, "DELETE", fixture.moderator(), "Spam");

        assertEquals(CommentStatus.DELETED, fixture.comment().status);
        assertEquals("DELETE", fixture.comment().moderationAction);
        assertNotNull(fixture.comment().deletedAt);
        assertEquals(fixture.moderator().id, fixture.comment().deletedBy.id);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should throw ValidationException for invalid action")
    @TestTransaction
    void shouldThrowForInvalidAction() {
        final var fixture = this.createModerationFixture();

        assertThrows(ValidationException.class, () -> this.moderationService.moderateComment(fixture.comment().publicId,
                "INVALID", fixture.moderator(), "reason"));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should throw ValidationException for reason exceeding 500 chars")
    @TestTransaction
    void shouldThrowForLongReason() {
        final var fixture = this.createModerationFixture();

        final String longReason = "a".repeat(501);
        assertThrows(ValidationException.class, () -> this.moderationService.moderateComment(fixture.comment().publicId,
                "HIDE", fixture.moderator(), longReason));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should throw ValidationException for null action")
    @TestTransaction
    void shouldThrowForNullAction() {
        final var fixture = this.createModerationFixture();

        assertThrows(ValidationException.class, () -> this.moderationService.moderateComment(fixture.comment().publicId,
                null, fixture.moderator(), "reason"));
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest
    @ValueSource(strings = { "HIDE", "SHOW", "RESTORE", "DELETE" })
    @DisplayName("Should record reason, moderator, upper-case action and time for every action, but no edit")
    @TestTransaction
    void shouldRecordModerationFields(final String action) {
        final var fixture = this.createModerationFixture();

        this.moderationService.moderateComment(fixture.comment().publicId, action, fixture.moderator(), "Because");

        assertEquals("Because", fixture.comment().moderationReason);
        assertEquals(fixture.moderator().id, fixture.comment().moderator.id);
        assertEquals(action, fixture.comment().moderationAction);
        assertNotNull(fixture.comment().moderatedAt);
        this.commentRepository.flush();
        assertNull(fixture.comment().lastEdit, "moderating a comment does not mark it edited");
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should accept a lower-case action and store it upper-cased")
    @TestTransaction
    void shouldAcceptLowerCaseAction() {
        final var fixture = this.createModerationFixture();

        this.moderationService.moderateComment(fixture.comment().publicId, "hide", fixture.moderator(), "reason");

        assertEquals(CommentStatus.HIDDEN, fixture.comment().status);
        assertEquals("HIDE", fixture.comment().moderationAction);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should name the invalid action and leave the comment unchanged")
    @TestTransaction
    void shouldLeaveCommentUnchangedForInvalidAction() {
        final var fixture = this.createModerationFixture();

        final var ex = assertThrows(ValidationException.class, () -> this.moderationService
                .moderateComment(fixture.comment().publicId, "INVALID", fixture.moderator(), "reason"));

        assertEquals("Invalid moderation action: INVALID", ex.getMessage());
        assertEquals(CommentStatus.VISIBLE, fixture.comment().status);
        assertNull(fixture.comment().moderationAction);
        assertNull(fixture.comment().moderator);
        assertNull(fixture.comment().moderationReason);
        assertNull(fixture.comment().moderatedAt);
    }

    private record ModerationFixture(UserEntity moderator, CommentEntity comment) {
    }

    @SuppressWarnings("NullAway")
    private ModerationFixture createModerationFixture() {
        final UserEntity moderator = this.userRepository.findById(1L);
        final UserEntity author = this.userRepository.findById(3L);
        final ExerciseEntity exercise = this.exerciseRepository.findById(1L);
        final var comment = TestCommentFactory.createComment(this.commentRepository, exercise, author);
        return new ModerationFixture(moderator, comment);
    }

    @Test
    @DisplayName("Should refuse a reason holding a NUL character and leave the comment unchanged")
    @TestTransaction
    void shouldRefuseNulReason() {
        final var fixture = this.createModerationFixture();
        final CommentStatus before = fixture.comment().status;
        final String reason = "a" + Character.toString(0) + "b";
        final String commentId = Objects.requireNonNull(fixture.comment().publicId);

        final var thrown = assertThrows(ValidationException.class,
                () -> this.moderationService.moderateComment(commentId, "HIDE", fixture.moderator(), reason));

        assertEquals(ValidationException.class, thrown.getClass());
        assertEquals(AppConstants.NUL_CHARACTER_MESSAGE, thrown.getMessage());
        assertEquals(before, fixture.comment().status);
        assertNull(fixture.comment().moderationReason);
    }
}
