package de.vptr.aimathtutor.dto;

/**
 * Holds the type and category enums of an AI configuration entry.
 */
public interface AiConfigDto {

    /**
     * Enumeration of configuration value types.
     */
    enum ConfigType {
        STRING, INTEGER, DOUBLE, BOOLEAN, TEXT
    }

    /**
     * Enumeration of configuration categories.
     */
    enum ConfigCategory {
        GENERAL, GOOGLE, OPENAI, OLLAMA, PROMPTS
    }
}
