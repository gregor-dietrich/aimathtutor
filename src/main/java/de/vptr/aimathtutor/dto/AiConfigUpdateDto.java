package de.vptr.aimathtutor.dto;

import jakarta.annotation.Nullable;

/**
 * One AI configuration update: a key, its new value and, from the settings page, the value it loaded. The page saves a
 * list of them, and the reset to defaults builds one per built-in default.
 */
public class AiConfigUpdateDto {
    public String configKey;

    public String configValue;

    /** The value the caller loaded: the save is refused if the stored one differs. Null skips the check. */
    @Nullable
    public String loadedValue;

    /**
     * Constructor with key and value.
     */
    public AiConfigUpdateDto(final String configKey, final String configValue) {
        this(configKey, configValue, null);
    }

    /**
     * Constructor with key, value and the value the caller loaded.
     */
    public AiConfigUpdateDto(final String configKey, final String configValue, @Nullable final String loadedValue) {
        this.configKey = configKey;
        this.configValue = configValue;
        this.loadedValue = loadedValue;
    }
}
