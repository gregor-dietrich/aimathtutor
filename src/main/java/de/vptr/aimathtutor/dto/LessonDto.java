package de.vptr.aimathtutor.dto;

import jakarta.annotation.Nullable;
import jakarta.validation.constraints.Size;

import de.vptr.aimathtutor.util.AppConstants;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

/**
 * DTO for lesson operations (POST, PUT, PATCH).
 * 
 * - POST: name required (validated by service), parent optional - PUT: name required (validated by service), parent
 * optional for parent changes - PATCH: name optional (allows null), parent optional for parent changes. A parent is
 * identified by its public ID.
 */
@SuppressFBWarnings(value = "PA_PUBLIC_PRIMITIVE_ATTRIBUTE",
        justification = "DTO public fields intentionally used for JSON mapping and convenience")
public class LessonDto {

    @Nullable
    public String publicId;

    @Nullable
    @Size(min = AppConstants.LESSON_NAME_MIN_LENGTH, max = AppConstants.LESSON_NAME_MAX_LENGTH,
            message = "Name must be between {min} and {max} characters")
    public String name;

    @Nullable
    public String parentPublicId;

    @Nullable
    public ParentField parent;

    /**
     * Nested field representing a parent lesson reference.
     */
    public static class ParentField {
        @Nullable
        public String publicId;

        /**
         * Default constructor for JSON mapping.
         */
        public ParentField() {
        }

        /**
         * Constructs a ParentField with the given public ID.
         *
         * @param publicId
         *            the parent lesson's public identifier
         */
        public ParentField(final String publicId) {
            this.publicId = publicId;
        }
    }

    /**
     * Synchronizes the nested parent field with the flat parentPublicId field.
     */
    public void syncParent() {
        if (this.parent != null && this.parent.publicId != null) {
            this.parentPublicId = this.parent.publicId;
        } else if (this.parentPublicId != null) {
            this.parent = new ParentField(this.parentPublicId);
        }
    }
}
