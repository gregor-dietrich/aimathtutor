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
        LINEAR_EQUATIONS("Linear Equations"), QUADRATIC_EQUATIONS("Quadratic Equations"),
        POLYNOMIAL_SIMPLIFICATION("Polynomial Simplification"), FACTORING("Factoring"),
        FRACTIONS("Fraction Operations"), EXPONENTS("Exponent Rules"), SYSTEMS_OF_EQUATIONS("Systems of Equations"),
        INEQUALITIES("Inequalities");

        private final String displayName;

        ProblemCategory(final String displayName) {
            this.displayName = displayName;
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
