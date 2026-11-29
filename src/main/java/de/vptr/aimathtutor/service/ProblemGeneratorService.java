package de.vptr.aimathtutor.service;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

import jakarta.annotation.Nullable;
import jakarta.enterprise.context.ApplicationScoped;

import org.jboss.logging.Logger;

import de.vptr.aimathtutor.dto.ExerciseDto.DifficultyLevel;
import de.vptr.aimathtutor.dto.GraspableProblemDto;
import de.vptr.aimathtutor.service.ai.AiTutorService;
import de.vptr.aimathtutor.util.LogUtil;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

/**
 * Service for generating random math problems for the Graspable Math workspace.
 *
 * <p>
 * Extracted from {@link AiTutorService} to separate problem generation from AI tutoring orchestration.
 * </p>
 */
@ApplicationScoped
public class ProblemGeneratorService {

    private static final Logger LOG = Logger.getLogger(ProblemGeneratorService.class);

    // Null when no Random was injected: in that case random() resolves ThreadLocalRandom.current()
    // on the calling thread. Do NOT cache ThreadLocalRandom.current() in a field — its seed is
    // per-thread and only initialized by current(), so a cached instance reused from other threads
    // can produce correlated sequences.
    @Nullable
    private final Random injectedRandom;

    public ProblemGeneratorService() {
        this.injectedRandom = null;
    }

    @SuppressFBWarnings(value = "CT_CONSTRUCTOR_THROW",
            justification = "CDI bean cannot be final; no field is written before the validating throw")
    public ProblemGeneratorService(final Random random) {
        Objects.requireNonNull(random, "random must not be null");
        this.injectedRandom = new Random(random.nextLong());
    }

    private Random random() {
        return this.injectedRandom != null ? this.injectedRandom : ThreadLocalRandom.current();
    }

    /**
     * Generates a new math problem based on the given category.
     *
     * @param difficulty
     *            The difficulty level
     * @param category
     *            The problem category (type of math problem)
     * @return A new Graspable Math problem
     */
    public GraspableProblemDto generateProblem(final DifficultyLevel difficulty,
            final GraspableProblemDto.ProblemCategory category) {
        LOG.debugf("Generating problem: difficulty=%s, category=%s", LogUtil.safe(difficulty), LogUtil.safe(category));

        final var problem = new GraspableProblemDto();
        problem.difficulty = difficulty;
        final var effectiveCategory =
                category != null ? category : GraspableProblemDto.ProblemCategory.LINEAR_EQUATIONS;
        problem.category = effectiveCategory;

        // Generate random problems based on category
        // ThreadLocalRandom is used (not SecureRandom) because:
        // - Problem generation does not require cryptographic security
        // - ThreadLocalRandom is more efficient for concurrent access
        // - Each thread has its own random instance, avoiding contention
        // - No initialization overhead compared to SecureRandom
        final var random = this.random();

        generatorFor(effectiveCategory).fill(problem, random, difficulty);
        return problem;
    }

    /** Fills a problem's text, operations and hints, drawing its numbers from the given random source. */
    @FunctionalInterface
    private interface Generator {
        void fill(GraspableProblemDto problem, Random random, DifficultyLevel difficulty);
    }

    // No default: the compiler refuses this switch when a category lacks a generator
    private static Generator generatorFor(final GraspableProblemDto.ProblemCategory category) {
        return switch (category) {
            case LINEAR_EQUATIONS -> ProblemGeneratorService::fillLinearEquations;
            case QUADRATIC_EQUATIONS -> ProblemGeneratorService::fillQuadraticEquations;
            case POLYNOMIAL_SIMPLIFICATION -> ProblemGeneratorService::fillPolynomialSimplification;
            case FACTORING -> ProblemGeneratorService::fillFactoring;
            case FRACTIONS -> ProblemGeneratorService::fillFractions;
            case EXPONENTS -> ProblemGeneratorService::fillExponents;
            case SYSTEMS_OF_EQUATIONS -> ProblemGeneratorService::fillSystemsOfEquations;
            case INEQUALITIES -> ProblemGeneratorService::fillInequalities;
        };
    }

    /** Picks the parameter for a difficulty level. */
    private static int byDifficulty(final DifficultyLevel difficulty, final int beginner, final int intermediate,
            final int advanced, final int expert) {
        return switch (difficulty) {
            case BEGINNER -> beginner;
            case INTERMEDIATE -> intermediate;
            case ADVANCED -> advanced;
            case EXPERT -> expert;
        };
    }

    private static int coefMax(final DifficultyLevel difficulty) {
        return byDifficulty(difficulty, 4, 9, 15, 20);
    }

    private static int constMax(final DifficultyLevel difficulty) {
        return byDifficulty(difficulty, 6, 10, 20, 30);
    }

    private static void fillLinearEquations(final GraspableProblemDto problem, final Random random,
            final DifficultyLevel difficulty) {
        final int coefMax = coefMax(difficulty);
        final int constMax = constMax(difficulty);
        final int varMax = byDifficulty(difficulty, 6, 10, 20, 30);
        // Generate random linear equation: ax + b = c
        final int a = random.nextInt(coefMax) + 1; // 1 to coefMax
        final int b = random.nextInt(constMax * 2 + 1) - constMax; // -constMax to constMax
        final int x = random.nextInt(varMax * 2 + 1) - varMax; // -varMax to varMax
        final int c = a * x + b;
        problem.title = "Solve for x";
        final String coefStr = a == 1 ? "x" : a + "x";
        problem.initialExpression = String.format("%s %s %d = %d", coefStr, b >= 0 ? "+" : "-", Math.abs(b), c);
        problem.targetExpression = "x = " + x;
        problem.allowedOperations.addAll(Arrays.asList("simplify", "move", "divide"));
        problem.hints.add("First, isolate the term with x");
        problem.hints.add("Remember to do the same operation on both sides");
    }

    private static void fillQuadraticEquations(final GraspableProblemDto problem, final Random random,
            final DifficultyLevel difficulty) {
        // Generate simple quadratic: x^2 = n (perfect square)
        final int sqrtMax = byDifficulty(difficulty, 5, 10, 15, 20);
        final int sqrtVal = random.nextInt(sqrtMax) + 1; // 1 to sqrtMax
        final int nSquared = sqrtVal * sqrtVal;
        problem.title = "Solve for x";
        problem.initialExpression = String.format("x^2 = %d", nSquared);
        problem.targetExpression = String.format("x = ±%d", sqrtVal);
        problem.allowedOperations.addAll(Arrays.asList("sqrt", "simplify"));
        problem.hints.add("Take the square root of both sides");
        problem.hints.add("Remember there are two solutions: positive and negative");
    }

    private static void fillPolynomialSimplification(final GraspableProblemDto problem, final Random random,
            final DifficultyLevel difficulty) {
        final int coefMax = coefMax(difficulty);
        // Generate random simplification
        final int coef1 = random.nextInt(coefMax) + 1;
        final int coef2 = random.nextInt(coefMax) + 1;
        problem.title = "Simplify the expression";
        problem.initialExpression = String.format("%dx + %dx", coef1, coef2);
        problem.targetExpression = (coef1 + coef2) + "x";
        problem.allowedOperations.addAll(Arrays.asList("simplify", "combine"));
        problem.hints.add("Combine like terms");
        problem.hints.add("Add the coefficients of x");
    }

    private static void fillFactoring(final GraspableProblemDto problem, final Random random,
            final DifficultyLevel difficulty) {
        // Generate random factorable quadratic
        final int factorMax = byDifficulty(difficulty, 5, 9, 15, 20);
        final int p = random.nextInt(factorMax) + 1;
        final int q = random.nextInt(factorMax) + 1;
        final int sum = p + q;
        final int product = p * q;
        problem.title = "Factor the expression";
        problem.initialExpression = String.format("x^2 + %dx + %d", sum, product);
        problem.targetExpression = String.format("(x + %d)(x + %d)", p, q);
        problem.allowedOperations.addAll(Arrays.asList("factor", "expand"));
        problem.hints.add(String.format("Look for two numbers that multiply to %d and add to %d", product, sum));
    }

    private static void fillFractions(final GraspableProblemDto problem, final Random random,
            final DifficultyLevel difficulty) {
        // Generate fraction addition: a/b + c/d
        final int fracMax = byDifficulty(difficulty, 3, 5, 9, 12);
        final int num1 = random.nextInt(fracMax) + 1;
        final int den1 = random.nextInt(fracMax) + 2;
        final int num2 = random.nextInt(fracMax) + 1;
        final int den2 = random.nextInt(fracMax) + 2;
        problem.title = "Add the fractions";
        problem.initialExpression = String.format("%d/%d + %d/%d", num1, den1, num2, den2);
        problem.targetExpression = "Simplified form";
        problem.allowedOperations.addAll(Arrays.asList("simplify", "add"));
        problem.hints.add("Find a common denominator");
        problem.hints.add("Add the numerators");
    }

    private static void fillExponents(final GraspableProblemDto problem, final Random random,
            final DifficultyLevel difficulty) {
        // Generate exponent simplification: x^a * x^b = x^(a+b)
        final int expMax = byDifficulty(difficulty, 3, 5, 8, 12);
        final int exp1 = random.nextInt(expMax) + 2; // 2 to expMax+1
        final int exp2 = random.nextInt(expMax) + 2; // 2 to expMax+1
        problem.title = "Simplify using exponent rules";
        problem.initialExpression = String.format("x^%d * x^%d", exp1, exp2);
        problem.targetExpression = String.format("x^%d", exp1 + exp2);
        problem.allowedOperations.addAll(Arrays.asList("simplify", "multiply"));
        problem.hints.add("When multiplying powers with the same base, add the exponents");
        problem.hints.add(String.format("x^%d * x^%d = x^(%d+%d)", exp1, exp2, exp1, exp2));
    }

    private static void fillSystemsOfEquations(final GraspableProblemDto problem, final Random random,
            final DifficultyLevel difficulty) {
        // Generate simple system (substitution method)
        final int sysMax = byDifficulty(difficulty, 5, 10, 20, 30);
        final int yVal = random.nextInt(sysMax) + 1;
        final int xVal = random.nextInt(sysMax) + 1;
        final int coefX = random.nextInt(coefMax(difficulty)) + 1;
        problem.title = "Solve the system of equations";
        problem.initialExpression = String.format("y = %d; %dx + y = %d", yVal, coefX, coefX * xVal + yVal);
        problem.targetExpression = String.format("x = %d; y = %d", xVal, yVal);
        problem.allowedOperations.addAll(Arrays.asList("substitute", "solve", "simplify"));
        problem.hints.add("Substitute the value of y from the first equation into the second");
        problem.hints.add("Solve for x, then verify with y");
    }

    private static void fillInequalities(final GraspableProblemDto problem, final Random random,
            final DifficultyLevel difficulty) {
        final int constMax = constMax(difficulty);
        // Generate simple inequality: ax + b < c
        final int aIneq = random.nextInt(coefMax(difficulty)) + 1;
        final int bIneq = random.nextInt(constMax * 2 + 1) - constMax;
        final int cIneq = random.nextInt(constMax * 4);
        problem.title = "Solve the inequality";
        problem.initialExpression =
                String.format("%dx %s %d < %d", aIneq, bIneq >= 0 ? "+" : "-", Math.abs(bIneq), cIneq);
        final int numerator = cIneq - bIneq;
        final int denominator = aIneq;
        final int gcd = BigInteger.valueOf(numerator).gcd(BigInteger.valueOf(denominator)).intValueExact();
        final int reducedNum = numerator / gcd;
        final int reducedDen = denominator / gcd;
        final String targetValue;
        if (reducedDen == 1) {
            targetValue = String.valueOf(reducedNum);
        } else {
            targetValue = reducedNum + "/" + reducedDen;
        }
        problem.targetExpression = "x < " + targetValue;
        problem.allowedOperations.addAll(Arrays.asList("simplify", "move", "divide"));
        problem.hints.add("Solve like an equation, but keep the inequality sign");
        problem.hints.add("Remember: if dividing by a negative number, flip the inequality");
    }
}
