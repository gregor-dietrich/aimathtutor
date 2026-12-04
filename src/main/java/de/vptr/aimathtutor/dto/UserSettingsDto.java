package de.vptr.aimathtutor.dto;

/**
 * DTO for user settings: avatar customization. Password changes go through {@code UserService.changePassword}.
 */
public class UserSettingsDto {
    public String userAvatarEmoji;

    public String tutorAvatarEmoji;

    public UserSettingsDto(final String userAvatarEmoji, final String tutorAvatarEmoji) {
        this.userAvatarEmoji = userAvatarEmoji;
        this.tutorAvatarEmoji = tutorAvatarEmoji;
    }
}
