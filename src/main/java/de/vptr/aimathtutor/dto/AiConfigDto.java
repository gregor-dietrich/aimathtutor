package de.vptr.aimathtutor.dto;

import jakarta.annotation.Nullable;

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * Holds the type and category enums of an AI configuration entry.
 */
public class AiConfigDto {

    /**
     * Enumeration of configuration value types. Maps to string values stored in the database and used in UI components.
     */
    public enum ConfigType {
        STRING("STRING"), INTEGER("INTEGER"), DOUBLE("DOUBLE"), BOOLEAN("BOOLEAN"), TEXT("TEXT");

        private final String value;

        ConfigType(final String value) {
            this.value = value;
        }

        @JsonValue
        public String getValue() {
            return this.value;
        }

        @Override
        public String toString() {
            return this.value;
        }

        /**
         * Converts a string value to the corresponding ConfigType enum.
         *
         * @param value
         *            the string value to convert
         * @return the matching ConfigType, or null if no match
         */
        @Nullable
        public static ConfigType fromString(final String value) {
            if (value == null) {
                return null;
            }
            for (final ConfigType type : values()) {
                if (type.value.equalsIgnoreCase(value)) {
                    return type;
                }
            }
            return null;
        }
    }

    /**
     * Enumeration of configuration categories. Maps to string values stored in the database and used in UI components.
     */
    public enum ConfigCategory {
        GENERAL("GENERAL"), GOOGLE("GOOGLE"), OPENAI("OPENAI"), OLLAMA("OLLAMA"), PROMPTS("PROMPTS");

        private final String value;

        ConfigCategory(final String value) {
            this.value = value;
        }

        @JsonValue
        public String getValue() {
            return this.value;
        }

        @Override
        public String toString() {
            return this.value;
        }

        /**
         * Converts a string value to the corresponding ConfigCategory enum.
         *
         * @param value
         *            the string value to convert
         * @return the matching ConfigCategory, or null if no match
         */
        @Nullable
        public static ConfigCategory fromString(final String value) {
            if (value == null) {
                return null;
            }
            for (final ConfigCategory category : values()) {
                if (category.value.equalsIgnoreCase(value)) {
                    return category;
                }
            }
            return null;
        }
    }
}
