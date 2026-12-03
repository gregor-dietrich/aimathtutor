package de.vptr.aimathtutor.service;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

import jakarta.annotation.Nullable;
import jakarta.validation.ValidationException;

import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.StoredTextUtil;

/**
 * The input rules {@link UserService}'s writes apply: password strength, the canonical form of usernames and email
 * addresses, and avatar emoji limits. They are pure functions and need no injected bean.
 */
final class UserInputRules {

    private static final Pattern USERNAME_PATTERN = Pattern.compile(AppConstants.USERNAME_PATTERN);

    private static final int AVATAR_EMOJI_MAX_LENGTH = 10;

    private UserInputRules() {
    }

    /**
     * Validates a password: present, between {@link AppConstants#PASSWORD_MIN_LENGTH} and
     * {@link AppConstants#PASSWORD_MAX_LENGTH} characters and at most {@link AppConstants#PASSWORD_MAX_LENGTH} bytes in
     * UTF-8 (bcrypt reads no more), with an ASCII uppercase and lowercase letter, a digit and one of the symbols its
     * pattern lists.
     */
    static void validatePassword(final String password) {
        if (password == null || password.isBlank()) {
            throw new ValidationException("Password is required");
        }
        requirePasswordSize(password);
        if (!password.matches("^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d)(?=.*[!@#$%^&*()_+\\-=\\[\\]{};':\"\\\\|,.<>/?]).+$")) {
            throw new ValidationException("Password must contain at least one uppercase letter, one lowercase letter, "
                    + "one digit, and one special character");
        }
    }

    private static void requirePasswordSize(final String password) {
        if (password.length() < AppConstants.PASSWORD_MIN_LENGTH
                || password.length() > AppConstants.PASSWORD_MAX_LENGTH) {
            throw new ValidationException("Password must be between " + AppConstants.PASSWORD_MIN_LENGTH + " and "
                    + AppConstants.PASSWORD_MAX_LENGTH + " characters");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > AppConstants.PASSWORD_MAX_LENGTH) {
            throw new ValidationException("Password must not exceed " + AppConstants.PASSWORD_MAX_LENGTH
                    + " bytes when encoded as UTF-8 (some Unicode characters use multiple bytes)");
        }
    }

    /**
     * Normalizes an email address: trims it, and turns a blank one into null, so that several users without an address
     * never collide on the unique column. It does not check that the address is valid.
     */
    @Nullable
    static String normalizeEmail(@Nullable final String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        return email.trim();
    }

    /**
     * Normalizes a username to the canonical form stored in the database: lower-cased. A name
     * {@link AppConstants#USERNAME_PATTERN} refuses is rejected here as well as in the DTO.
     * {@code AuthService.authenticate} lower-cases the login name before its exact-match lookup, so usernames must be
     * persisted in lower case or the account can never authenticate.
     */
    static String normalizeUsername(final String username) {
        if (!USERNAME_PATTERN.matcher(username).matches()) {
            throw new ValidationException(AppConstants.USERNAME_PATTERN_MESSAGE);
        }
        return username.toLowerCase(Locale.ROOT);
    }

    /**
     * Normalizes a username a PATCH may leave out.
     *
     * @return the normalized username, or null if none is provided (null or blank)
     */
    @Nullable
    static String normalizeProvidedUsername(@Nullable final String username) {
        return username != null && !username.isBlank() ? normalizeUsername(username) : null;
    }

    /**
     * Validates the user's and the tutor's avatar emoji: both must be non-blank before either is checked for length, so
     * the user's emoji is reported first within each check.
     *
     * @throws ValidationException
     *             if an emoji is blank, longer than {@value #AVATAR_EMOJI_MAX_LENGTH} characters or holds U+0000
     */
    static void requireAvatarEmojis(@Nullable final String userEmoji, @Nullable final String tutorEmoji) {
        final String user = requireAvatarEmojiPresent(userEmoji, "User");
        final String tutor = requireAvatarEmojiPresent(tutorEmoji, "Tutor");
        requireAvatarEmojiShort(user, "User");
        requireAvatarEmojiShort(tutor, "Tutor");
        StoredTextUtil.requireNoNul(user);
        StoredTextUtil.requireNoNul(tutor);
    }

    private static String requireAvatarEmojiPresent(@Nullable final String emoji, final String label) {
        if (emoji == null || emoji.isBlank()) {
            throw new ValidationException(label + " avatar emoji cannot be empty");
        }
        return emoji;
    }

    private static void requireAvatarEmojiShort(final String emoji, final String label) {
        if (emoji.length() > AVATAR_EMOJI_MAX_LENGTH) {
            throw new ValidationException(label + " avatar emoji is too long");
        }
    }
}
