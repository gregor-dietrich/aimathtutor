package de.vptr.aimathtutor.service.comment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Objects;

import jakarta.inject.Inject;
import jakarta.validation.ValidationException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import de.vptr.aimathtutor.dto.CommentDto.CommentStatus;
import de.vptr.aimathtutor.entity.ExerciseEntity;
import de.vptr.aimathtutor.entity.UserEntity;
import de.vptr.aimathtutor.entity.UserRankEntity;
import de.vptr.aimathtutor.repository.CommentFlagRepository;
import de.vptr.aimathtutor.repository.CommentRepository;
import de.vptr.aimathtutor.repository.ExerciseRepository;
import de.vptr.aimathtutor.repository.UserRankRepository;
import de.vptr.aimathtutor.repository.UserRepository;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.TestCommentFactory;
import de.vptr.aimathtutor.util.TestLogCapture;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class CommentFlaggingServiceTest {

    private static final String STUDENT_RANK_PUBLIC_ID = "01ARZ3NDEKTSV4RRFFQ69G5FAX";

    @Inject
    CommentFlaggingService flaggingService;

    @Inject
    CommentRepository commentRepository;

    @Inject
    UserRepository userRepository;

    @Inject
    ExerciseRepository exerciseRepository;

    @Inject
    CommentFlagRepository commentFlagRepository;

    @Inject
    UserRankRepository userRankRepository;

    @Test
    @DisplayName("Should refuse a non-existent comment as unavailable")
    @TestTransaction
    void shouldRefuseNonExistentComment() {
        final UserEntity user = this.userRepository.findByUsername("admin");
        assertNotNull(user, "Seeded admin user must exist");
        final var ex = assertThrows(ValidationException.class,
                () -> this.flaggingService.flagComment("00000000000000000000000000", user, "spam"));
        assertEquals(AppConstants.COMMENT_UNAVAILABLE_MESSAGE, ex.getMessage());
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest
    @EnumSource(names = { "HIDDEN", "DELETED" })
    @DisplayName("Should refuse a comment that is not visible and change nothing")
    @TestTransaction
    void shouldRefuseCommentThatIsNotVisible(final CommentStatus status) {
        final var flagger = this.userRepository.findByUsername("teacher");
        final var comment = TestCommentFactory.createComment(this.commentRepository,
                this.exerciseRepository.findById(1L), this.userRepository.findByUsername("admin"));
        comment.status = status;
        this.commentRepository.persist(comment);
        final var publicId = Objects.requireNonNull(comment.publicId);

        final var ex = assertThrows(ValidationException.class,
                () -> this.flaggingService.flagComment(publicId, flagger, "spam"));

        assertEquals(AppConstants.COMMENT_UNAVAILABLE_MESSAGE, ex.getMessage());
        assertEquals(0, comment.flagsCount);
        assertEquals(status, comment.status);
        assertFalse(this.commentFlagRepository.hasUserFlaggedComment(comment.id, flagger.id));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should refuse a second flag by the same user")
    @TestTransaction
    void shouldRefuseDuplicateFlag() {
        final var flagger = this.userRepository.findByUsername("teacher");
        final var comment = TestCommentFactory.createComment(this.commentRepository,
                this.exerciseRepository.findById(1L), this.userRepository.findByUsername("admin"));
        final var publicId = Objects.requireNonNull(comment.publicId);
        final var firstFlagLines = TestLogCapture.infoOrAbove(CommentFlaggingService.class,
                () -> this.flaggingService.flagComment(publicId, flagger, "spam"));
        // The outcome line "Comment flagged" stays at INFO; the line on entry is DEBUG
        assertEquals(1, firstFlagLines.size(), () -> "Unexpected log lines: " + firstFlagLines);
        assertTrue(firstFlagLines.getFirst().startsWith("Comment flagged:"), firstFlagLines::toString);

        final var lines =
                TestLogCapture.infoOrAbove(CommentFlaggingService.class,
                        () -> assertEquals("You have already flagged this comment",
                                assertThrows(ValidationException.class,
                                        () -> this.flaggingService.flagComment(publicId, flagger, "spam"))
                                        .getMessage()));

        assertTrue(lines.isEmpty(), () -> "Unexpected log lines: " + lines);
        assertEquals(1, comment.flagsCount);
    }

    @Test
    @DisplayName("Should prevent self-flagging")
    @TestTransaction
    void shouldPreventSelfFlagging() {
        final UserEntity author = this.userRepository.findByUsername("admin");
        assertNotNull(author, "Seeded admin user must exist");
        final ExerciseEntity exercise = this.exerciseRepository.findById(1L);
        assertNotNull(exercise, "Seeded exercise must exist");
        final var comment = TestCommentFactory.createComment(this.commentRepository, exercise, author);

        final var ex = assertThrows(ValidationException.class,
                () -> this.flaggingService.flagComment(Objects.requireNonNull(comment.publicId), author, "spam"));
        assertEquals("Cannot flag your own comment", ex.getMessage());
    }

    @Test
    @DisplayName("Should increment flags count on successful flag")
    @TestTransaction
    void shouldIncrementFlagsCount() {
        final UserEntity author = this.userRepository.findByUsername("admin");
        final UserEntity flagger = this.userRepository.findByUsername("teacher");
        assertNotNull(author, "Seeded admin user must exist");
        assertNotNull(flagger, "Seeded teacher user must exist");
        final ExerciseEntity exercise = this.exerciseRepository.findById(1L);
        assertNotNull(exercise, "Seeded exercise must exist");
        final var comment = TestCommentFactory.createComment(this.commentRepository, exercise, author);

        this.flaggingService.flagComment(Objects.requireNonNull(comment.publicId), flagger, "inappropriate");
        assertEquals(1, comment.flagsCount);
    }

    @Test
    @DisplayName("Should auto-hide comment when flags reach threshold, without marking it edited")
    @TestTransaction
    void shouldAutoHideWhenFlagsReachThreshold() {
        final UserEntity author = this.userRepository.findByUsername("admin");
        assertNotNull(author, "Seeded admin user must exist");
        final ExerciseEntity exercise = this.exerciseRepository.findById(1L);
        assertNotNull(exercise, "Seeded exercise must exist");
        final var comment = TestCommentFactory.createComment(this.commentRepository, exercise, author);

        final UserEntity teacher = this.userRepository.findByUsername("teacher");
        final UserEntity student1 = this.userRepository.findByUsername("student1");
        final UserEntity student2 = this.userRepository.findByUsername("student2");
        assertNotNull(teacher, "Seeded teacher user must exist");
        assertNotNull(student1, "Seeded student1 user must exist");
        assertNotNull(student2, "Seeded student2 user must exist");
        final UserEntity[] flaggers = { teacher, student1, student2 };
        for (final UserEntity flagger : flaggers) {
            this.flaggingService.flagComment(Objects.requireNonNull(comment.publicId), flagger, "spam");
        }

        // Create additional flaggers to reach threshold
        final UserRankEntity studentRank = this.userRankRepository.findByPublicId(STUDENT_RANK_PUBLIC_ID).orElseThrow();
        for (int i = 0; i < AppConstants.COMMENT_AUTO_HIDE_THRESHOLD - flaggers.length; i++) {
            final UserEntity flagger = new UserEntity();
            flagger.username = "flagger" + i;
            flagger.password = "password";
            flagger.rank = studentRank;
            flagger.activated = true;
            flagger.banned = false;
            this.userRepository.persist(flagger);
            this.flaggingService.flagComment(Objects.requireNonNull(comment.publicId), flagger, "spam");
        }

        assertEquals(AppConstants.COMMENT_AUTO_HIDE_THRESHOLD, comment.flagsCount);
        assertEquals(CommentStatus.HIDDEN, comment.status);
        this.commentRepository.flush();
        assertNull(comment.lastEdit, "reporting a comment does not mark it edited");
    }
}
