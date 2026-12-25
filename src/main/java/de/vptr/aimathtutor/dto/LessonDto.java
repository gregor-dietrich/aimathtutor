package de.vptr.aimathtutor.dto;

import jakarta.annotation.Nullable;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

/**
 * DTO for lessons. A parent is identified by its public ID.
 */
@SuppressFBWarnings(value = "PA_PUBLIC_PRIMITIVE_ATTRIBUTE",
        justification = "DTO public fields intentionally used for UI binding and convenience")
public class LessonDto {

    @Nullable
    public String publicId;

    @Nullable
    public String name;

    @Nullable
    public String parentPublicId;

    @Nullable
    public ParentField parent;

    /**
     * The version the caller loaded; a write is refused when the stored version differs. Null skips the check.
     */
    @Nullable
    public Long version;

    /**
     * Nested field representing a parent lesson reference.
     */
    public static class ParentField {
        @Nullable
        public String publicId;

        /**
         * Creates an empty parent reference.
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
