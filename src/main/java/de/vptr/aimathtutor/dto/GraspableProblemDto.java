package de.vptr.aimathtutor.dto;

import jakarta.annotation.Nullable;

/**
 * Represents a Graspable Math problem definition. This DTO is used to initialize the Graspable Math canvas with a
 * specific problem.
 */
public class GraspableProblemDto {

    /**
     * Enum for different math problem categories.
     */
    public enum ProblemCategory {
        LINEAR_EQUATIONS("Linear Equations", "algebra"), QUADRATIC_EQUATIONS("Quadratic Equations", "algebra"),
        POLYNOMIAL_SIMPLIFICATION("Polynomial Simplification", "algebra"), FACTORING("Factoring", "algebra"),
        FRACTIONS("Fraction Operations", "arithmetic"), EXPONENTS("Exponent Rules", "algebra"),
        SYSTEMS_OF_EQUATIONS("Systems of Equations", "algebra"), INEQUALITIES("Inequalities", "algebra");

        private final String displayName;
        private final String topic;

        ProblemCategory(final String displayName, final String topic) {
            this.displayName = displayName;
            this.topic = topic;
        }

        /**
         * Get the human-readable display name for this category.
         *
         * @return display name
         */
        public String getDisplayName() {
            return this.displayName;
        }

        /**
         * Get the short topic identifier associated with this category.
         *
         * @return topic id
         */
        public String getTopic() {
            return this.topic;
        }

        /**
         * Return the display name when converting to string.
         */
        @Override
        public String toString() {
            return this.displayName;
        }
    }

    @Nullable
    public String title;

    @Nullable
    public String initialExpression; // The starting mathematical expression

    @Nullable
    public String targetExpression; // The goal expression (if any)

    public GraspableProblemDto() {
    }

    /**
     * Constructs a GraspableProblemDto with the specified title and initial expression.
     */
    public GraspableProblemDto(final String title, final String initialExpression) {
        this();
        this.title = title;
        this.initialExpression = initialExpression;
    }

    /**
     * Returns a string representation of the GraspableProblemDto.
     *
     * @return a string containing the title and expressions
     */
    @Override
    public String toString() {
        return "GraspableProblemDto{" + "title='" + this.title + '\'' + ", initialExpression='" + this.initialExpression
                + '\'' + ", targetExpression='" + this.targetExpression + '\'' + '}';
    }
}
