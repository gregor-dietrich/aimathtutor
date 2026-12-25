package de.vptr.aimathtutor.util;

/**
 * Application-wide constants to eliminate magic values.
 */
public final class AppConstants {

    private AppConstants() {
        // Utility class
    }

    /** Async timeout for admin view data loading in seconds. */
    public static final int ADMIN_ASYNC_TIMEOUT_SECONDS = 30;

    /** Standard grid column width for ID columns. */
    public static final String GRID_ID_WIDTH = "80px";

    /** Standard grid column width for action button columns. */
    public static final String GRID_ACTION_WIDTH = "150px";

    /** Standard grid column width for name/title columns. */
    public static final String GRID_NAME_WIDTH = "200px";

    /** Standard page size for paginated queries. */
    public static final int DEFAULT_PAGE_SIZE = 50;

    /** Maximum retries for external AI service calls. */
    public static final int RETRY_MAX_RETRIES = 3;

    /** Delay between retries in milliseconds. */
    public static final int RETRY_DELAY_MS = 1000;

    /** Jitter added to retry delays in milliseconds. */
    public static final int RETRY_JITTER_MS = 200;

    /** Number of flags before a comment is automatically hidden. */
    public static final int COMMENT_AUTO_HIDE_THRESHOLD = 5;

    /** Notification duration for success messages in milliseconds. */
    public static final int NOTIFICATION_DURATION_SUCCESS_MS = 3000;

    /** Notification duration for error messages in milliseconds. */
    public static final int NOTIFICATION_DURATION_ERROR_MS = 5000;

    /** Notification duration for info messages in milliseconds. */
    public static final int NOTIFICATION_DURATION_INFO_MS = 4000;

    /** Notification duration for warning messages in milliseconds. */
    public static final int NOTIFICATION_DURATION_WARNING_MS = 5000;

    /** Canvas height for the exercise workspace view. */
    public static final String CANVAS_HEIGHT_WORKSPACE = "77vh";

    /** Default user avatar emoji. */
    public static final String AVATAR_DEFAULT_USER = "🧒";

    /** Default tutor avatar emoji. */
    public static final String AVATAR_DEFAULT_TUTOR = "🧑‍🏫";

    /** Default AI avatar emoji. */
    public static final String AVATAR_DEFAULT_AI = "🤖";

    /** Minimum user name length. */
    public static final int USER_USERNAME_MIN_LENGTH = 3;

    /** Maximum user name length. */
    public static final int USER_USERNAME_MAX_LENGTH = 50;

    /**
     * Characters a username may contain: ASCII letters, digits, dot, underscore and hyphen. An allowlist, because
     * Unicode files blank characters (Hangul fillers) as letters and invisible ones as marks, and has lookalike
     * letters.
     */
    public static final String USERNAME_PATTERN = "^[a-zA-Z0-9._-]*$";

    /** Message for a username that contains a character {@link #USERNAME_PATTERN} refuses. */
    public static final String USERNAME_PATTERN_MESSAGE =
            "Username may contain only letters a-z, digits, dots, underscores and hyphens";

    /** Minimum password length. */
    public static final int PASSWORD_MIN_LENGTH = 8;

    /** Maximum password length, in characters and in UTF-8 bytes: bcrypt uses only the first 72 bytes. */
    public static final int PASSWORD_MAX_LENGTH = 72;

    /** Minimum userrank name length. */
    public static final int USERRANK_NAME_MIN_LENGTH = 1;

    /** Maximum userrank name length. */
    public static final int USERRANK_NAME_MAX_LENGTH = 100;

    /** Minimum comment content length. */
    public static final int COMMENT_CONTENT_MIN_LENGTH = 1;

    /** Maximum comment content length. */
    public static final int COMMENT_CONTENT_MAX_LENGTH = 1000;

    /** Minimum exercise name length. */
    public static final int EXERCISE_TITLE_MIN_LENGTH = 1;

    /** Maximum exercise name length. */
    public static final int EXERCISE_TITLE_MAX_LENGTH = 255;

    /** Minimum exercise content length. */
    public static final int EXERCISE_CONTENT_MIN_LENGTH = 1;

    /** Maximum exercise content length. */
    public static final int EXERCISE_CONTENT_MAX_LENGTH = 50_000;

    /** Maximum exercise expression length. */
    public static final int EXERCISE_EXPRESSION_MAX_LENGTH = 1000;

    /** Maximum exercise hints length. */
    public static final int EXERCISE_HINTS_MAX_LENGTH = 5000;

    /** Maximum lesson name length. */
    public static final int LESSON_NAME_MAX_LENGTH = 255;

    /** Maximum user group name length. */
    public static final int USER_GROUP_NAME_MAX_LENGTH = 255;

    /** Maximum length, in code points, of an AI interaction's event type ({@code ai_interactions.event_type}). */
    public static final int AI_EVENT_TYPE_MAX_LENGTH = 50;

    /**
     * Length, in code points, to which {@link StoredTextUtil#cut(String, int)} cuts each text for a prompt, and
     * browser-supplied text wherever the app stores or logs a copy of it. A view keeps a math action's texts, a chat
     * question and a custom problem's expression cut to it ({@link StoredTextUtil#cutBrowserText(String)}), and the
     * chat field and the custom-problem field set it as their maximum length.
     */
    public static final int AI_INPUT_MAX_LENGTH = 2000;

    // Loopback and unspecified host names and addresses: the AI URL settings check refuses the IPv4 and name forms;
    // the IPv4 and IPv6 loopback addresses are also the default trusted proxies
    public static final String BLOCKED_HOST_LOCALHOST = "localhost";

    @SuppressWarnings("PMD.AvoidUsingHardCodedIP")
    public static final String BLOCKED_HOST_LOOPBACK_IPV4 = "127.0.0.1";

    @SuppressWarnings("PMD.AvoidUsingHardCodedIP")
    public static final String BLOCKED_HOST_LOOPBACK_IPV6 = "::1";

    @SuppressWarnings("PMD.AvoidUsingHardCodedIP")
    public static final String BLOCKED_HOST_ANY = "0.0.0.0";

    /** Message shown when an exercise is solved correctly. */
    public static final String EXERCISE_SOLVED_MESSAGE = "🎉 Congratulations! You've solved the problem correctly!";

    /**
     * Rejection message for a user or rank change that would leave no active administrator: an active user whose rank
     * has every permission checkbox of the admin UI ticked.
     */
    public static final String LAST_ADMINISTRATOR_MESSAGE =
            "This would leave no active user whose rank has every permission. "
                    + "Give another active user such a rank first.";

    /**
     * Rejection message for an admin-area password change on the caller's own account, and the label of the admin user
     * dialog's button that leads to the settings page instead, hence no closing period. Only the settings page changes
     * one's own password, after checking the current one.
     */
    public static final String OWN_PASSWORD_MESSAGE = "Change your own password on the Settings page";

    /**
     * Refuses an action on a comment that is gone, deleted or hidden since the page loaded.
     */
    public static final String COMMENT_UNAVAILABLE_MESSAGE = "This comment is no longer available.";

    /**
     * Refuses text holding U+0000, which PostgreSQL text cannot store.
     */
    public static final String NUL_CHARACTER_MESSAGE = "Text cannot contain a null character (U+0000)";

    /**
     * Rejection message for a write to a user, group, rank, lesson or exercise that changed after the caller loaded it
     * (the version the caller sent no longer matches the stored one).
     */
    public static final String STALE_EDIT_MESSAGE =
            "This entry was changed after the list was loaded. Refresh the list and edit it again.";

    /** Message shown when the caller's session is no longer valid. */
    public static final String SESSION_ENDED_MESSAGE = "Your session has ended. Please sign in again.";

    /** Rejection message for a change to, or assignment of, a user or rank above the caller's own rank. */
    public static final String PRIVILEGE_CEILING_MESSAGE =
            "You can't create, change, assign or delete a user or rank with permissions your rank doesn't have.";

    /**
     * Vaadin session attribute key for the authenticated user's public ID. The public ID, unlike the username, survives
     * a rename and is never re-used by another account.
     */
    public static final String SESSION_KEY_USER_PUBLIC_ID = "authenticated.userPublicId";

    /**
     * Vaadin session attribute key for the credential stamp the session was issued, which the stamp of the account's
     * current password hash must still equal for the session to stay valid.
     */
    public static final String SESSION_KEY_CREDENTIAL_STAMP = "authenticated.credentialStamp";

    // Fallbacks for missing ai_config rows and the admin "reset to defaults" values. V1 seeded
    // ai_config with these values on fresh installs only; never add a migration that syncs edits
    // here into ai_config, it would overwrite admin-customised prompts. Diverging is expected.
    // Assigned in a static initializer (not as constant-expression field
    // initializers) so the literals are NOT inlined into every referencing
    // class; that inlining triggers SpotBugs HSC_HUGE_SHARED_STRING_CONSTANT.

    /** Default prefix prompt for AI question answering. */
    public static final String PROMPT_QUESTION_ANSWERING_PREFIX;

    /** Default postfix prompt for AI question answering. */
    public static final String PROMPT_QUESTION_ANSWERING_POSTFIX;

    /** Default prefix prompt for AI math tutoring. */
    public static final String PROMPT_MATH_TUTORING_PREFIX;

    /** Default postfix prompt for AI math tutoring. */
    public static final String PROMPT_MATH_TUTORING_POSTFIX;

    static {
        PROMPT_QUESTION_ANSWERING_PREFIX = "You are a helpful AI math tutor. "
                + "A student is working on an algebra problem and has asked you a question.";

        PROMPT_QUESTION_ANSWERING_POSTFIX = """
                Provide a helpful, encouraging answer that:
                - Guides the student's thinking without solving it for them
                - Is concise (2-3 sentences max)
                - Relates to their current problem if possible
                - Uses clear, simple language
                - Encourages them to try the next step
                - Writes mathematical expressions in LaTeX: wrap inline math in single $...$ \
                and display math in $$...$$; do not use other math notations

                Your answer:""";

        PROMPT_MATH_TUTORING_PREFIX = "You are an encouraging but concise AI math tutor helping a student learn "
                + "algebra. Analyze the student's action and provide brief, helpful feedback.";

        PROMPT_MATH_TUTORING_POSTFIX = """
                Provide feedback in the following JSON format:
                {
                  "type": "POSITIVE" or "CORRECTIVE" or "HINT" or "SUGGESTION",
                  "message": "Your brief, encouraging feedback (ONE sentence only)",
                  "hints": [],
                  "confidence": 0.0 to 1.0
                }

                IMPORTANT Guidelines:
                - Keep message to ONE SHORT sentence (max 15 words)
                - Be encouraging but not overly enthusiastic
                - If the action is correct, give brief praise
                - If incorrect, point out the error gently
                - Only provide hints array if student made a mistake (max 1-2 hints)
                - Do NOT provide hints for correct actions
                - Be specific about what they did, not generic
                - In the "message" field, write mathematical expressions in LaTeX: wrap inline \
                math in single $...$ and display math in $$...$$""";
    }
}
