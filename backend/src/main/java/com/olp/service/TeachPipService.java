package com.olp.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;

/**
 * "Teach Pip": Pip makes a mistake this child used to make, and the child puts him right.
 *
 * <p>Only mistakes the child has since got past come back, so they are always the expert. Nothing is scored
 * or saved: explaining is the point, and the skill scores should only come from the child's own practice.</p>
 */
@Service
public class TeachPipService {

    /** Right answers in a row, since the mistake, before a child is asked to teach it. */
    private static final int GOT_IT_STREAK = 2;
    private static final int TRIES = 500;

    /** One of Pip's attempts. {@code picture} is set for words only. */
    public record Example(String question, String picture, String pipAnswer, String rightAnswer) {}

    public record Lesson(boolean spelling, Example example, String tip, List<String> choices, Example retry) {}

    record Mistake(String tip, List<String> others, List<List<String>> words) {}

    record Copy(String description, Map<String, Mistake> mistakes) {}

    private final JdbcTemplate jdbc;
    private final Random random;
    private final Copy copy;
    private final K3MisconceptionClassifier classifier = K3MisconceptionClassifier.shared();

    @Autowired
    public TeachPipService(JdbcTemplate jdbc) {
        this(jdbc, new Random());
    }

    TeachPipService(JdbcTemplate jdbc, Random random) {
        this.jdbc = jdbc;
        this.random = random;
        try (InputStream in = new ClassPathResource("k3/teach-pip.v1.json").getInputStream()) {
            this.copy = new ObjectMapper().readValue(in, Copy.class);
        } catch (IOException e) {
            throw new UncheckedIOException("The Teach Pip lessons could not be read", e);
        }
    }

    /** Empty when there is nothing the child has got past yet. */
    public Optional<Lesson> lessonFor(Integer childId) {
        List<String> past = new ArrayList<>(jdbc.queryForList(
                "SELECT DISTINCT last_misconception_tag FROM student_subtopic_mastery "
                        + "WHERE child_profile_id = ? AND last_misconception_tag IS NOT NULL AND consecutive_correct >= ?",
                String.class, childId, GOT_IT_STREAK).stream().map(this::ruleOf).filter(r -> r != null).distinct().toList());
        return past.isEmpty() ? Optional.empty() : Optional.of(lesson(past.get(random.nextInt(past.size()))));
    }

    /** Letter-team tags carry the letters involved, for example DIGRAPH_CONFUSION_SH. */
    private String ruleOf(String tag) {
        if (copy.mistakes().containsKey(tag)) return tag;
        return copy.mistakes().keySet().stream().filter(rule -> tag.startsWith(rule + "_")).findFirst().orElse(null);
    }

    Lesson lesson(String rule) {
        Mistake mistake = copy.mistakes().get(rule);
        Example first;
        Example retry;
        if (mistake.words() != null) {
            List<List<String>> words = new ArrayList<>(mistake.words());
            Collections.shuffle(words, random);
            first = word(words.get(0));
            retry = word(words.get(1));
        } else {
            first = sum(rule);
            do retry = sum(rule); while (retry.question().equals(first.question()));
        }
        List<String> choices = new ArrayList<>(mistake.others());
        choices.add(mistake.tip());
        Collections.shuffle(choices, random);
        return new Lesson(mistake.words() != null, first, mistake.tip(), choices, retry);
    }

    Map<String, Mistake> mistakes() {
        return copy.mistakes();
    }

    private static Example word(List<String> w) {
        return new Example(w.get(1), w.get(0), w.get(2), w.get(1));
    }

    /** Tries sums of the right size until Pip's answer can only be explained by this one mistake. */
    private Example sum(String rule) {
        for (int i = 0; i < TRIES; i++) {
            String[] s = attempt(rule);
            String question = "What is " + s[0] + "?";
            K3MisconceptionClassifier.Classification c = classifier.classify(question, s[1], s[2], "");
            if (c != null && rule.equals(c.ruleId())) return new Example(question, null, s[1], s[2]);
        }
        throw new IllegalStateException("No Teach Pip sum fits " + rule);
    }

    /** {sum, Pip's answer, right answer}. The caller throws away the ones that don't show the mistake. */
    private String[] attempt(String rule) {
        return switch (rule) {
            case "SUBTRACTION_SMALLER_FROM_LARGER", "SUBTRACTION_FORGOT_BORROW" -> bug(rule, between(31, 95), "-", between(12, 29));
            case "SUBTRACTION_BORROW_ACROSS_ZERO" -> bug(rule, between(1, 5) * 100 + between(0, 5), "-", between(12, 89));
            case "ADDITION_FORGOT_CARRY", "ADDITION_CARRY_CONCATENATED" -> bug(rule, between(14, 59), "+", between(14, 39));
            case "OPERATION_CONFUSION" -> {
                long a = between(5, 10), b = between(1, 4);
                yield random.nextBoolean() ? answers(a, "+", b, a - b) : answers(a, "-", b, a + b);
            }
            case "PLACE_VALUE_DIGIT_SWAP" -> {
                long a = between(20, 60), b = between(1, 9);
                yield answers(a, "+", b, Long.parseLong(new StringBuilder(String.valueOf(a + b)).reverse().toString()));
            }
            case "COUNTING_OFF_BY_ONE" -> {
                long a = between(2, 6), b = between(2, 4);
                yield answers(a, "+", b, a + b - 1);
            }
            case "MULTIPLICATION_ADDED_INSTEAD" -> {
                long a = between(2, 6), b = between(3, 6);
                yield answers(a, "x", b, a + b);
            }
            case "MULTIPLICATION_SKIP_COUNT_SLIP" -> {
                long a = between(3, 6), b = between(3, 6);
                yield answers(a, "x", b, (a - 1) * b);
            }
            case "DIVISION_MULTIPLIED_INSTEAD" -> {
                long b = between(2, 5), a = b * between(2, 5);
                yield answers(a, "/", b, a * b);
            }
            case "DIVISION_GROUP_COUNT_SLIP" -> {
                long b = between(2, 5), a = b * between(3, 6);
                yield answers(a, "/", b, a / b - 1);
            }
            default -> throw new IllegalArgumentException("Teach Pip has no sums for " + rule);
        };
    }

    private String[] bug(String rule, long a, String op, long b) {
        Long pip = K3MisconceptionClassifier.bugOutputs(a, op, b).get(rule);
        return answers(a, op, b, pip != null ? pip : K3MisconceptionClassifier.apply(a, op, b));
    }

    private static String[] answers(long a, String op, long b, long pip) {
        return new String[]{a + " " + op + " " + b, String.valueOf(pip), String.valueOf(K3MisconceptionClassifier.apply(a, op, b))};
    }

    private long between(int low, int high) {
        return random.nextInt(low, high + 1);
    }
}
