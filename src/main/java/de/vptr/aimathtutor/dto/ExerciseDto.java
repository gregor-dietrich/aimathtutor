package de.vptr.aimathtutor.dto;

import java.time.LocalDateTime;

import jakarta.annotation.Nullable;
import jakarta.validation.constraints.Size;

import org.jboss.logging.Logger;

import com.fasterxml.jackson.annotation.JsonValue;

import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.LogUtil;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

/**
 * DTO for exercise data.
 */
@SuppressFBWarnings(value = "PA_PUBLIC_PRIMITIVE_ATTRIBUTE",
        justification = "DTO used for JSON mapping and UI binding; public fields are intentional")
public class ExerciseDto {

    private static final Logger LOG = Logger.getLogger(ExerciseDto.class);

    /**
     * Enumeration of difficulty levels for exercises and math problems. Maps to string values stored in the database
     * and used in UI components.
     */
    public enum DifficultyLevel {

        BEGINNER("beginner"), INTERMEDIATE("intermediate"), ADVANCED("advanced"), EXPERT("expert");

        private final String value;

        DifficultyLevel(final String value) {
            this.value = value;
        }

        @JsonValue
        public String getValue() {
            return this.value;
        }

        @Override
        public String toString() {
            return this.value;
        }
    }

    @Nullable
    public String publicId;

    @Size(min = AppConstants.EXERCISE_TITLE_MIN_LENGTH, max = AppConstants.EXERCISE_TITLE_MAX_LENGTH,
            message = "Title must be between {min} and {max} characters")
    @Nullable
    public String title;

    @Size(min = AppConstants.EXERCISE_CONTENT_MIN_LENGTH, max = AppConstants.EXERCISE_CONTENT_MAX_LENGTH,
            message = "Content must be between {min} and {max} characters")
    @Nullable
    public String content;

    @Nullable
    public String lessonPublicId;

    @Nullable
    public Boolean published;

    @Nullable
    public Boolean commentable;

    @Nullable
    public LocalDateTime created;

    @Nullable
    public LocalDateTime lastEdit;

    @Nullable
    public Boolean graspableEnabled;

    @Size(max = AppConstants.EXERCISE_EXPRESSION_MAX_LENGTH,
            message = "Initial expression must not exceed {max} characters")
    @Nullable
    public String graspableInitialExpression;

    @Size(max = AppConstants.EXERCISE_EXPRESSION_MAX_LENGTH,
            message = "Target expression must not exceed {max} characters")
    @Nullable
    public String graspableTargetExpression;

    @Nullable
    public DifficultyLevel graspableDifficulty;

    @Size(max = AppConstants.EXERCISE_HINTS_MAX_LENGTH, message = "Hints must not exceed {max} characters")
    @Nullable
    public String graspableHints;

    @Nullable
    public LessonField lesson;

    /**
     * Default constructor for JSON mapping.
     */
    public ExerciseDto() {
    }

    /**
     * Constructs an ExerciseDto with the given exercise details.
     *
     * @param title
     *            the exercise title
     * @param content
     *            the exercise content
     * @param lessonPublicId
     *            the parent lesson's public ID
     * @param published
     *            whether the exercise is published
     * @param commentable
     *            whether comments are enabled
     */
    public ExerciseDto(@Nullable final String title, @Nullable final String content,
            @Nullable final String lessonPublicId, @Nullable final Boolean published,
            @Nullable final Boolean commentable) {
        this.title = title;
        this.content = content;
        this.lessonPublicId = lessonPublicId;
        this.published = published;
        this.commentable = commentable;
    }

    /**
     * Nested field representing a lesson reference.
     */
    public static class LessonField {
        @Nullable
        public String publicId;
        @Nullable
        public String name;

        /**
         * Default constructor for JSON mapping.
         */
        public LessonField() {
        }

        /**
         * Constructs a LessonField with the given public ID.
         *
         * @param publicId
         *            the lesson's public identifier
         */
        public LessonField(final String publicId) {
            this.publicId = publicId;
        }

        public void setPublicId(final String publicId) {
            this.publicId = publicId;
        }

        public void setName(final String name) {
            this.name = name;
        }
    }

    /**
     * Synchronizes the nested user and lesson fields with their flat public ID fields. When both a nested object and
     * its corresponding flat field are present and non-null, the nested object's publicId takes precedence and will
     * overwrite the flat field. A warning is logged when the two values differ.
     */
    public void syncNestedFields() {
        if (this.lesson != null && this.lesson.publicId != null) {
            if (this.lessonPublicId != null && !this.lesson.publicId.equals(this.lessonPublicId)) {
                LOG.warnf(
                        "Conflict in syncNestedFields: lesson.publicId (%s) differs from lessonPublicId (%s). "
                                + "Using nested value.",
                        LogUtil.safe(this.lesson.publicId), LogUtil.safe(this.lessonPublicId));
            }
            this.lessonPublicId = this.lesson.publicId;
        } else if (this.lessonPublicId != null && this.lesson == null) {
            this.lesson = new LessonField(this.lessonPublicId);
        }
    }
}
