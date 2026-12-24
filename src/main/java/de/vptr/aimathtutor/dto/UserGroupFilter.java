package de.vptr.aimathtutor.dto;

import java.io.Serializable;

import jakarta.annotation.Nullable;

import de.vptr.aimathtutor.util.SearchPatternUtil;

/**
 * The conditions of an admin user group listing. All set conditions apply together; a null component sets none.
 *
 * @param name
 *            text the group name must contain, ignoring case; trimmed, and null when blank
 * @param userPublicId
 *            the public ID of a user who must be a member of the group
 */
public record UserGroupFilter(@Nullable String name, @Nullable String userPublicId) implements Serializable {

    /** Trims the name, and turns a blank one into null. */
    public UserGroupFilter {
        name = SearchPatternUtil.trimToNull(name);
    }
}
