package de.vptr.aimathtutor.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mockito;
import org.mockito.stubbing.Answer;

import de.vptr.aimathtutor.dto.ExerciseDto.DifficultyLevel;
import de.vptr.aimathtutor.dto.GraspableProblemDto;
import de.vptr.aimathtutor.dto.GraspableProblemDto.ProblemCategory;

class ProblemGeneratorServiceTest {

    private ProblemGeneratorService service;

    @BeforeEach
    void setUp() {
        this.service = new ProblemGeneratorService();
    }

    @ParameterizedTest
    @EnumSource(ProblemCategory.class)
    @DisplayName("Should generate problem for every category at INTERMEDIATE difficulty")
    void shouldGenerateProblemForEveryCategory(final ProblemCategory category) {
        final GraspableProblemDto problem = this.service.generateProblem(DifficultyLevel.INTERMEDIATE, category);

        assertNotNull(problem);
        assertEquals(category, problem.category);
        assertEquals(DifficultyLevel.INTERMEDIATE, problem.difficulty);
        assertNotNull(problem.title);
        assertFalse(problem.title.isBlank());
        assertNotNull(problem.initialExpression);
        assertFalse(problem.initialExpression.isBlank());
        assertNotNull(problem.targetExpression);
        assertFalse(problem.targetExpression.isBlank());
        assertNotNull(problem.allowedOperations);
        assertFalse(problem.allowedOperations.isEmpty());
        assertNotNull(problem.hints);
        assertFalse(problem.hints.isEmpty());
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest
    @EnumSource(DifficultyLevel.class)
    @DisplayName("Should generate linear equation at every difficulty")
    void shouldGenerateLinearEquationAtEveryDifficulty(final DifficultyLevel difficulty) {
        final GraspableProblemDto problem = this.service.generateProblem(difficulty, ProblemCategory.LINEAR_EQUATIONS);

        assertNotNull(problem);
        assertEquals(difficulty, problem.difficulty);
        assertEquals(ProblemCategory.LINEAR_EQUATIONS, problem.category);
        assertTrue(problem.targetExpression.startsWith("x ="));
    }

    @Test
    @DisplayName("Should default to LINEAR_EQUATIONS when category is null")
    @SuppressWarnings("NullAway")
    void shouldDefaultCategoryWhenNull() {
        final GraspableProblemDto problem = this.service.generateProblem(DifficultyLevel.BEGINNER, null);

        assertNotNull(problem);
        assertEquals(ProblemCategory.LINEAR_EQUATIONS, problem.category);
    }

    @Test
    @DisplayName("Should produce varied problems across invocations")
    void shouldProduceVariedProblemsAcrossInvocations() {
        final Random deterministicRandom = new Random(42L);
        final ProblemGeneratorService testService = new ProblemGeneratorService(deterministicRandom);
        final Set<String> expressions = new HashSet<>();
        for (int i = 0; i < 20; i++) {
            final GraspableProblemDto p =
                    testService.generateProblem(DifficultyLevel.INTERMEDIATE, ProblemCategory.LINEAR_EQUATIONS);
            expressions.add(p.initialExpression);
        }
        assertTrue(expressions.size() > 1, "Expected randomized expressions, got " + expressions.size());
    }

    // The four tests below pin every branch the generators take on a *random* value:
    // the "a == 1" and "b >= 0" ternaries in LINEAR_EQUATIONS, and the "bIneq >= 0" ternary
    // plus the "reducedDen == 1" if/else in INEQUALITIES. Without them those arms are only
    // reached when the dice happen to land there, which leaves the rendering unverified and
    // makes the JaCoCo branch count fluctuate between runs.
    //
    // The seeds are hard-coded because the constructor re-seeds from the supplied Random
    // (new Random(random.nextLong())); scripting the draws instead means replacing the Random it
    // constructs, as generateWithMaximumDraws does. The JDK's Random is a contractually specified
    // linear congruential generator, so a seed always yields the same sequence on every JVM.

    @Test
    @DisplayName("Should omit the coefficient when the linear coefficient is 1")
    void shouldOmitCoefficientWhenLinearCoefficientIsOne() {
        // seed 1 -> a=1, b=-5, x=2: exercises the "a == 1" and "b < 0" arms
        final ProblemGeneratorService seeded = new ProblemGeneratorService(new Random(1L));
        final GraspableProblemDto problem =
                seeded.generateProblem(DifficultyLevel.BEGINNER, ProblemCategory.LINEAR_EQUATIONS);

        assertEquals("x - 5 = -3", problem.initialExpression);
        assertEquals("x = 2", problem.targetExpression);
    }

    @Test
    @DisplayName("Should render the coefficient and a plus sign when the linear coefficient exceeds 1")
    void shouldRenderCoefficientWhenLinearCoefficientExceedsOne() {
        // seed 2 -> a=4, b=4, x=-2: exercises the "a != 1" and "b >= 0" arms
        final ProblemGeneratorService seeded = new ProblemGeneratorService(new Random(2L));
        final GraspableProblemDto problem =
                seeded.generateProblem(DifficultyLevel.BEGINNER, ProblemCategory.LINEAR_EQUATIONS);

        assertEquals("4x + 4 = -4", problem.initialExpression);
        assertEquals("x = -2", problem.targetExpression);
    }

    @Test
    @DisplayName("Should render a whole-number bound when the inequality divides evenly")
    void shouldRenderWholeNumberBoundForInequality() {
        // seed 1 -> a=1, b=-5, c=6: exercises the "bIneq < 0" and "reducedDen == 1" arms
        final ProblemGeneratorService seeded = new ProblemGeneratorService(new Random(1L));
        final GraspableProblemDto problem =
                seeded.generateProblem(DifficultyLevel.BEGINNER, ProblemCategory.INEQUALITIES);

        assertEquals("1x - 5 < 6", problem.initialExpression);
        assertEquals("x < 11", problem.targetExpression);
    }

    @Test
    @DisplayName("Should render a reduced fraction bound when the inequality does not divide evenly")
    void shouldRenderFractionalBoundForInequality() {
        // seed 4 -> a=4, b=0, c=3: exercises the "bIneq >= 0" and "reducedDen != 1" arms
        final ProblemGeneratorService seeded = new ProblemGeneratorService(new Random(4L));
        final GraspableProblemDto problem =
                seeded.generateProblem(DifficultyLevel.BEGINNER, ProblemCategory.INEQUALITIES);

        assertEquals("4x + 0 < 3", problem.initialExpression);
        assertEquals("x < 3/4", problem.targetExpression);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should produce factorable quadratic with matching factored form")
    void shouldGenerateFactorableQuadratic() {
        final GraspableProblemDto problem =
                this.service.generateProblem(DifficultyLevel.BEGINNER, ProblemCategory.FACTORING);

        assertTrue(problem.initialExpression.startsWith("x^2"));
        assertTrue(problem.targetExpression.startsWith("(x + "));
        assertTrue(problem.allowedOperations.contains("factor"));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should always set sensible operations and hints for exponents")
    void shouldGenerateExponentsProblem() {
        final GraspableProblemDto problem =
                this.service.generateProblem(DifficultyLevel.ADVANCED, ProblemCategory.EXPONENTS);

        assertTrue(problem.initialExpression.contains("x^"));
        assertTrue(problem.targetExpression.startsWith("x^"));
        assertTrue(problem.allowedOperations.contains("simplify"));
    }

    // The constructor re-seeds from the Random it is given (new Random(random.nextLong())), so the draws can only
    // be scripted by replacing the Random it constructs, with an answer for every bounded draw.
    @SuppressWarnings("try")
    private static GraspableProblemDto generateWithDraws(final DifficultyLevel difficulty,
            final ProblemCategory category, final Answer<Integer> nextInt) {
        try (var ignored = Mockito.mockConstruction(Random.class,
                (random, context) -> Mockito.when(random.nextInt(Mockito.anyInt())).thenAnswer(nextInt))) {
            return new ProblemGeneratorService(new Random(0L)).generateProblem(difficulty, category);
        }
    }

    // Every bounded draw returns the largest value allowed, which exposes each difficulty bound
    private static GraspableProblemDto generateWithMaximumDraws(final DifficultyLevel difficulty,
            final ProblemCategory category) {
        return generateWithDraws(difficulty, category, call -> (int) call.getArgument(0) - 1);
    }

    @Test
    @DisplayName("Should draw a system's y value before its x value and its coefficient")
    void shouldDrawSystemValuesInOrder() {
        // Raw draws in consumption order: y = 0 + 1, x = 4 + 1, coefficient = 3 + 1; swapping y and x would give
        // "y = 5; 4x + y = 9"
        final var draws = new ArrayDeque<>(List.of(0, 4, 3));
        final GraspableProblemDto problem = generateWithDraws(DifficultyLevel.BEGINNER,
                ProblemCategory.SYSTEMS_OF_EQUATIONS, call -> draws.removeFirst());

        assertEquals("y = 1; 4x + y = 21", problem.initialExpression);
        assertEquals("x = 5; y = 1", problem.targetExpression);
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest(name = "{0} at {1}")
    @CsvSource(delimiter = '|', value = { "LINEAR_EQUATIONS | BEGINNER | 4x + 6 = 30 | x = 6",
            "LINEAR_EQUATIONS | INTERMEDIATE | 9x + 10 = 100 | x = 10",
            "LINEAR_EQUATIONS | ADVANCED | 15x + 20 = 320 | x = 20",
            "LINEAR_EQUATIONS | EXPERT | 20x + 30 = 630 | x = 30", "QUADRATIC_EQUATIONS | BEGINNER | x^2 = 25 | x = ±5",
            "QUADRATIC_EQUATIONS | INTERMEDIATE | x^2 = 100 | x = ±10",
            "QUADRATIC_EQUATIONS | ADVANCED | x^2 = 225 | x = ±15",
            "QUADRATIC_EQUATIONS | EXPERT | x^2 = 400 | x = ±20", "POLYNOMIAL_SIMPLIFICATION | BEGINNER | 4x + 4x | 8x",
            "POLYNOMIAL_SIMPLIFICATION | INTERMEDIATE | 9x + 9x | 18x",
            "POLYNOMIAL_SIMPLIFICATION | ADVANCED | 15x + 15x | 30x",
            "POLYNOMIAL_SIMPLIFICATION | EXPERT | 20x + 20x | 40x",
            "FACTORING | BEGINNER | x^2 + 10x + 25 | (x + 5)(x + 5)",
            "FACTORING | INTERMEDIATE | x^2 + 18x + 81 | (x + 9)(x + 9)",
            "FACTORING | ADVANCED | x^2 + 30x + 225 | (x + 15)(x + 15)",
            "FACTORING | EXPERT | x^2 + 40x + 400 | (x + 20)(x + 20)",
            "FRACTIONS | BEGINNER | 3/4 + 3/4 | Simplified form",
            "FRACTIONS | INTERMEDIATE | 5/6 + 5/6 | Simplified form",
            "FRACTIONS | ADVANCED | 9/10 + 9/10 | Simplified form",
            "FRACTIONS | EXPERT | 12/13 + 12/13 | Simplified form", "EXPONENTS | BEGINNER | x^4 * x^4 | x^8",
            "EXPONENTS | INTERMEDIATE | x^6 * x^6 | x^12", "EXPONENTS | ADVANCED | x^9 * x^9 | x^18",
            "EXPONENTS | EXPERT | x^13 * x^13 | x^26",
            "SYSTEMS_OF_EQUATIONS | BEGINNER | y = 5; 4x + y = 25 | x = 5; y = 5",
            "SYSTEMS_OF_EQUATIONS | INTERMEDIATE | y = 10; 9x + y = 100 | x = 10; y = 10",
            "SYSTEMS_OF_EQUATIONS | ADVANCED | y = 20; 15x + y = 320 | x = 20; y = 20",
            "SYSTEMS_OF_EQUATIONS | EXPERT | y = 30; 20x + y = 630 | x = 30; y = 30",
            "INEQUALITIES | BEGINNER | 4x + 6 < 23 | x < 17/4", "INEQUALITIES | INTERMEDIATE | 9x + 10 < 39 | x < 29/9",
            "INEQUALITIES | ADVANCED | 15x + 20 < 79 | x < 59/15",
            "INEQUALITIES | EXPERT | 20x + 30 < 119 | x < 89/20" })
    @DisplayName("Should draw each category's numbers up to its per-difficulty bound")
    void shouldBoundEachCategoryByDifficulty(final ProblemCategory category, final DifficultyLevel difficulty,
            final String initial, final String target) {
        final GraspableProblemDto problem = generateWithMaximumDraws(difficulty, category);

        assertEquals(initial, problem.initialExpression);
        assertEquals(target, problem.targetExpression);
    }
}
