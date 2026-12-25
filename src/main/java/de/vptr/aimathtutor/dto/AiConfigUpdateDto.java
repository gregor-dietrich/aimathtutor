package de.vptr.aimathtutor.dto;

import jakarta.annotation.Nullable;

/**
 * One AI configuration update: a key, its new value and optionally the value the caller loaded, which lets the save
 * refuse to undo a change made since. The settings page saves a list of them, and the reset to defaults builds one per
 * built-in default, without a loaded value.
 */
public class AiConfigUpdateDto {
    public String configKey;

    public String configValue;

    /** The value the caller loaded, or null to save without comparing it with the stored one. */
    @Nullable
    public String loadedValue;

    /**
     * Constructor with key and value; the stored value is not checked.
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
