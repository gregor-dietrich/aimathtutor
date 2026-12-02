package de.vptr.aimathtutor.dto;

import jakarta.annotation.Nullable;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * One AI configuration update: a key and its new value. The settings page saves a list of them, and the reset to
 * defaults builds one per built-in default.
 */
public class AiConfigUpdateDto {
    @JsonProperty("config_key")
    @Nullable
    public String configKey;

    @JsonProperty("config_value")
    @Nullable
    public String configValue;

    /**
     * Constructor with key and value.
     */
    public AiConfigUpdateDto(final String configKey, final String configValue) {
        this.configKey = configKey;
        this.configValue = configValue;
    }
}
