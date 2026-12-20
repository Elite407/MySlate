package com.olp.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic K-3 misconception classifier on the shared, versioned rule table (Phase 3.5 Step 4).
 *
 * <p>Tags, confidences, micro-skills, parent reasons, child hints and the K-3 lexicon come from
 * {@code k3/k3-misconception-rules.v1.json}, the canonical copy that {@code ai-service/k3/} mirrors byte for
 * byte. The bug simulators are code, here and in {@code ai-service/k3_rules.py}: a column trace cannot be
 * expressed in JSON. {@code eval/datasets/k3-classifier-fixtures.jsonl} is read by both test suites, so the
 * two implementations cannot drift apart again.
 *
 * <p>Arithmetic is diagnosed by running the column algorithm with each candidate bug injected and comparing
 * the child's answer with each buggy result. When more than one bug explains it, the result is
 * {@code AMBIGUOUS_REGROUPING} with a probe item on which the candidates give different answers.
 */
public final class K3MisconceptionClassifier {

    public static final String RULES_RESOURCE = "k3/k3-misconception-rules.v1.json";

    public static final String SFL = "SUBTRACTION_SMALLER_FROM_LARGER";
    public static final String FORGOT_BORROW = "SUBTRACTION_FORGOT_BORROW";
    public static final String BORROW_ZERO = "SUBTRACTION_BORROW_ACROSS_ZERO";
    public static final String CARRY_DROPPED = "ADDITION_FORGOT_CARRY";
    public static final String CARRY_CONCAT = "ADDITION_CARRY_CONCATENATED";
    public static final String AMBIGUOUS = "AMBIGUOUS_REGROUPING";

    public static final String STATUS_CORRECT = "CORRECT";
    public static final String STATUS_DIAGNOSED = "DIAGNOSED";

    private static final Pattern EXPR = Pattern.compile("(\\d+)\\s*([+\\-xX*×÷/])\\s*(\\d+)");
    private static final Pattern ANCHOR = Pattern.compile("\\s*[=?]");
    private static final Pattern INT = Pattern.compile("\\d+");
    private static final Pattern WHOLE_INT = Pattern.compile("\\s*\\d+\\s*");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{(\\w+)\\}");
    private static final Pattern COMPARISON = Pattern.compile("\\bhow many more\\b|\\bdifference\\b");
    private static final Set<Character> VOWELS = Set.of('a', 'e', 'i', 'o', 'u');
    private static final Map<String, String> OP_WORDS = Map.of("+", "addition", "-", "subtraction", "x", "multiplication", "/", "division");
    private static final List<String> SUB_BUGS = List.of(SFL, FORGOT_BORROW, BORROW_ZERO);
    private static final List<String> ADD_BUGS = List.of(CARRY_DROPPED, CARRY_CONCAT);
    private static final int[] PROBE_DELTAS = {1, -1, 2, -2, 3, -3, 4, -4, 6, -6, 7, -7, 8, -8, 9, -9};

    private static volatile K3MisconceptionClassifier shared;

    private final JsonNode rules;
    private final String version;
    private final String sha256;
    private final String fallbackTag;
    private final int countingOnMax;
    private final Set<String> lexicon;
    private final List<String> digraphs;
    private final List<String> vowelTeams;
    private final List<String> multiGraphemes;
    private final Map<String, List<String>> wordCues;

    /** Candidate explanation of an ambiguous answer, ready to show once the probe resolves it. */
    public record Candidate(String answer, double confidence, String parentReason, String childHint) {}

    /** A follow-up item on which every candidate bug, and the correct method, give different answers. */
    public record Probe(String questionText, String correctAnswer, Map<String, Candidate> candidates) {}

    public record Classification(String status, String ruleId, String misconceptionTag, double confidence,
                                 String microSkill, String parentReason, String childHint, Probe probe) {
        public boolean correct() { return STATUS_CORRECT.equals(status); }
    }

    private record Expr(long a, String op, long b) {}

    K3MisconceptionClassifier(byte[] rawRules) {
        try {
            this.rules = new ObjectMapper().readTree(rawRules);
        } catch (IOException e) {
            throw new UncheckedIOException("Unreadable K-3 rule table", e);
        }
        this.sha256 = sha256Hex(rawRules);
        this.version = rules.path("version").asText();
        this.fallbackTag = rules.path("fallbackTag").asText();
        this.countingOnMax = rules.path("countingOnMax").asInt(20);
        this.lexicon = new HashSet<>(strings(rules.path("lexicon")));
        this.digraphs = strings(rules.path("consonantDigraphs"));
        this.vowelTeams = strings(rules.path("vowelTeams"));
        List<String> multi = new ArrayList<>(digraphs);
        multi.addAll(vowelTeams);
        multi.sort(Comparator.comparingInt(String::length).reversed());
        this.multiGraphemes = List.copyOf(multi);
        this.wordCues = new LinkedHashMap<>();
        rules.path("wordProblemCues").fields().forEachRemaining(e -> wordCues.put(e.getKey(), strings(e.getValue())));
    }

    /** The classifier on the classpath rule table. */
    public static K3MisconceptionClassifier shared() {
        K3MisconceptionClassifier local = shared;
        if (local == null) {
            synchronized (K3MisconceptionClassifier.class) {
                local = shared;
                if (local == null) {
                    try (InputStream in = K3MisconceptionClassifier.class.getClassLoader().getResourceAsStream(RULES_RESOURCE)) {
                        if (in == null) throw new IllegalStateException("Missing classpath resource " + RULES_RESOURCE);
                        local = new K3MisconceptionClassifier(in.readAllBytes());
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                    shared = local;
                }
            }
        }
        return local;
    }

    public String version() { return version; }
    public String sha256() { return sha256; }

    // ---- entry points ---------------------------------------------------------------------------

    /** Deterministic classification, or null when no rule applies (the caller may then try Tier 1). */
    public Classification classify(String questionText, String submitted, String correctAnswer, String skillName) {
        String skill = skillName != null ? skillName.trim() : "";
        Classification result = classifyArithmetic(questionText, submitted, correctAnswer, skill);
        return result != null ? result : classifyLiteracy(submitted, correctAnswer, skill);
    }

    public Classification fallback(String submitted, String skillName) {
        String skill = skillName != null ? skillName.trim() : "";
        Map<String, Object> params = new HashMap<>();
        params.put("submitted", submitted != null ? submitted : "");
        params.put("skill", skill.isEmpty() ? "this skill" : skill);
        return result(fallbackTag, params, skill, "", null);
    }

    /** {name} placeholders; unknown names become empty. Identical to {@code k3_rules.fill}. */
    public static String fill(String template, Map<String, Object> params) {
        if (template == null) return "";
        Matcher m = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            Object value = params.get(m.group(1));
            m.appendReplacement(out, Matcher.quoteReplacement(value != null ? String.valueOf(value) : ""));
        }
        m.appendTail(out);
        return out.toString();
    }

    // ---- arithmetic -----------------------------------------------------------------------------

    private Classification classifyArithmetic(String questionText, String submitted, String correctAnswer, String skill) {
        Matcher subM = INT.matcher(submitted != null ? submitted : "");
        if (!subM.find()) return null;
        String corrText = correctAnswer != null ? correctAnswer.trim() : "";
        if (!corrText.isEmpty() && !WHOLE_INT.matcher(corrText).matches()) return null;
        long sub = Long.parseLong(subM.group());

        Expr expr = parseExpression(questionText);
        boolean wordProblem = expr == null;
        if (wordProblem) expr = parseWordProblem(questionText);
        if (expr == null) return null;
        long a = expr.a(), b = expr.b();
        String op = expr.op();
        Long correct = !corrText.isEmpty() ? Long.valueOf(corrText.trim()) : apply(a, op, b);
        if (correct == null) return null;
        if (sub == correct) return correctResult();

        Map<String, Object> params = new HashMap<>();
        params.put("left", a);
        params.put("right", b);
        params.put("op", op);
        params.put("submitted", sub);
        params.put("correct", correct);
        params.put("onesL", a % 10);
        params.put("onesR", b % 10);
        params.put("skill", skill.isEmpty() ? "this skill" : skill);

        if (wordProblem) {
            for (String other : List.of("+", "-", "x", "/")) {
                Long alt = apply(a, other, b);
                if (!other.equals(op) && alt != null && alt == sub) {
                    params.put("usedOp", OP_WORDS.get(other));
                    params.put("neededOp", OP_WORDS.get(op));
                    return result("WORD_PROBLEM_WRONG_OPERATION", params, skill, "", null);
                }
            }
        }

        if (op.equals("+") || op.equals("-")) {
            List<String> matches = new ArrayList<>();
            bugOutputs(a, op, b).forEach((bug, out) -> { if (out == sub) matches.add(bug); });
            if (matches.size() == 1) return result(matches.get(0), params, skill, "", null);
            if (matches.size() > 1) {
                return result(AMBIGUOUS, params, skill, "", disambiguatingProbe(a, op, b, matches, params));
            }
            if ((op.equals("-") && sub == a + b) || (op.equals("+") && sub == Math.abs(a - b))) {
                return result("OPERATION_CONFUSION", params, skill, "", null);
            }
        } else if (op.equals("x")) {
            if (sub == a + b) return result("MULTIPLICATION_ADDED_INSTEAD", params, skill, "", null);
            if (sub == a * (b - 1) || sub == a * (b + 1) || sub == (a - 1) * b || sub == (a + 1) * b) {
                return result("MULTIPLICATION_SKIP_COUNT_SLIP", params, skill, "", null);
            }
        } else if (op.equals("/")) {
            if (sub == a * b) return result("DIVISION_MULTIPLIED_INSTEAD", params, skill, "", null);
            if (Math.abs(sub - correct) == 1) return result("DIVISION_GROUP_COUNT_SLIP", params, skill, "", null);
        }

        if (correct >= 10 && sub >= 10 && String.valueOf(sub).equals(new StringBuilder(String.valueOf(correct)).reverse().toString())) {
            return result("PLACE_VALUE_DIGIT_SWAP", params, skill, "", null);
        }
        if (correct != 0 && sub != 0 && (sub == correct * 10 || correct == sub * 10)) {
            return result("PLACE_VALUE_SHIFT", params, skill, "", null);
        }
        if (Math.abs(sub - correct) == 1 && correct <= countingOnMax && Math.max(a, b) <= countingOnMax) {
            return result("COUNTING_OFF_BY_ONE", params, skill, "", null);
        }
        return result("ARITHMETIC_COMPUTATION_SLIP", params, skill, "", null);
    }

    /** Prefers the expression followed by '=' or '?', else the last one: "Unit 2 - 1: What is 5 + 3?" is 5 + 3. */
    static Expr parseExpression(String questionText) {
        String text = questionText != null ? questionText : "";
        Matcher m = EXPR.matcher(text);
        Expr last = null;
        while (m.find()) {
            Expr e = new Expr(Long.parseLong(m.group(1)), normalizeOp(m.group(2)), Long.parseLong(m.group(3)));
            if (ANCHOR.matcher(text.substring(m.end())).lookingAt()) return e;
            last = e;
        }
        return last;
    }

    private Expr parseWordProblem(String questionText) {
        String text = (questionText != null ? questionText : "").toLowerCase(Locale.ROOT);
        List<Long> nums = new ArrayList<>();
        Matcher m = INT.matcher(text);
        while (m.find()) nums.add(Long.parseLong(m.group()));
        if (nums.size() < 2) return null;
        List<String> chosen = new ArrayList<>();
        if (COMPARISON.matcher(text).find()) {
            chosen.add("-"); // comparison: "more" here does not mean joining
        } else {
            String[][] ops = {{"+", "add"}, {"-", "subtract"}, {"x", "multiply"}, {"/", "divide"}};
            for (String[] op : ops) {
                for (String cue : wordCues.getOrDefault(op[1], List.of())) {
                    if (Pattern.compile("\\b" + Pattern.quote(cue) + "\\b").matcher(text).find()) {
                        chosen.add(op[0]);
                        break;
                    }
                }
            }
        }
        if (chosen.size() != 1) return null; // no cue, or contradictory cues: leave it to Tier 1
        long a = nums.get(0), b = nums.get(1);
        String op = chosen.get(0);
        if ((op.equals("-") || op.equals("/")) && b > a) { long t = a; a = b; b = t; }
        return new Expr(a, op, b);
    }

    private static String normalizeOp(String op) {
        return switch (op) {
            case "X", "*", "×" -> "x";
            case "÷" -> "/";
            default -> op;
        };
    }

    static Long apply(long a, String op, long b) {
        return switch (op) {
            case "+" -> a + b;
            case "-" -> a - b;
            case "x" -> a * b;
            case "/" -> (b != 0 && a % b == 0) ? a / b : null;
            default -> null;
        };
    }

    private static long[] digits(long n, int width) {
        long[] d = new long[width];
        for (int i = 0; i < width; i++) { d[i] = n % 10; n /= 10; }
        return d; // ones first
    }

    private static long fromDigits(long[] ds) {
        long total = 0, place = 1;
        for (long d : ds) { total += d * place; place *= 10; }
        return total;
    }

    /** Standard borrowing algorithm, optionally with one bug injected. Null if a < b. */
    static Long simulateSubtraction(long a, long b, String bug) {
        if (a < b || a < 0 || b < 0) return null;
        int width = String.valueOf(a).length();
        long[] top = digits(a, width), bottom = digits(b, width), out = new long[width];
        for (int i = 0; i < width; i++) {
            if (SFL.equals(bug)) { out[i] = Math.abs(top[i] - bottom[i]); continue; }
            if (top[i] < bottom[i]) {
                if (FORGOT_BORROW.equals(bug)) {
                    top[i] += 10; // trades a ten in, never takes it from the next column
                } else {
                    int j = i + 1;
                    while (j < width && top[j] == 0) j++;
                    if (j == width) return null;
                    top[j] -= 1;
                    for (int k = j - 1; k > i; k--) top[k] = BORROW_ZERO.equals(bug) ? 10 : 9; // a zero that lent keeps 9
                    top[i] += 10;
                }
            }
            out[i] = top[i] - bottom[i];
        }
        return fromDigits(out);
    }

    static long simulateAddition(long a, long b, String bug) {
        int width = Math.max(String.valueOf(a).length(), String.valueOf(b).length());
        long[] x = digits(a, width), y = digits(b, width);
        if (CARRY_CONCAT.equals(bug)) {
            StringBuilder s = new StringBuilder();
            for (int i = width - 1; i >= 0; i--) s.append(x[i] + y[i]);
            return Long.parseLong(s.toString());
        }
        long total = 0, carry = 0, place = 1;
        for (int i = 0; i < width; i++) {
            long s = x[i] + y[i] + carry;
            total += (s % 10) * place;
            carry = CARRY_DROPPED.equals(bug) ? 0 : s / 10;
            place *= 10;
        }
        return total + carry * place;
    }

    /** Bug -> its answer, keeping only bugs that change the answer on this item. */
    static Map<String, Long> bugOutputs(long a, String op, long b) {
        Long correct = apply(a, op, b);
        Map<String, Long> outs = new LinkedHashMap<>();
        if (op.equals("-")) {
            for (String bug : SUB_BUGS) {
                Long r = simulateSubtraction(a, b, bug);
                if (r != null && !r.equals(correct)) outs.put(bug, r);
            }
        } else if (op.equals("+")) {
            for (String bug : ADD_BUGS) {
                long r = simulateAddition(a, b, bug);
                if (correct == null || r != correct) outs.put(bug, r);
            }
        }
        return outs;
    }

    /** For 42 - 17 (both bugs give 35) this is 43 - 17: smaller-from-larger gives 34, forgot-borrow 36. */
    Probe disambiguatingProbe(long a, String op, long b, List<String> bugs, Map<String, Object> params) {
        int width = String.valueOf(a).length();
        for (int delta : PROBE_DELTAS) {
            long[][] tries = {{a + delta, b}, {a, b + delta}};
            for (long[] t : tries) {
                long left = t[0], right = t[1];
                if (left <= 0 || right <= 0 || String.valueOf(left).length() != width || left <= right) continue;
                Long correct = apply(left, op, right);
                Map<String, Long> outs = bugOutputs(left, op, right);
                if (!outs.keySet().containsAll(bugs)) continue;
                Set<Long> answers = new HashSet<>();
                for (String bug : bugs) answers.add(outs.get(bug));
                if (answers.size() == bugs.size() && !answers.contains(correct)) {
                    Map<String, Candidate> candidates = new LinkedHashMap<>();
                    for (String bug : bugs) {
                        JsonNode rule = rule(bug);
                        candidates.put(bug, new Candidate(String.valueOf(outs.get(bug)), rule.path("confidence").asDouble(),
                                fill(rule.path("parentReason").asText(), params), fill(rule.path("childHint").asText(), params)));
                    }
                    String sign = op.equals("-") ? "-" : "+";
                    return new Probe("What is " + left + " " + sign + " " + right + "?", String.valueOf(correct), candidates);
                }
            }
        }
        return null;
    }

    // ---- literacy -------------------------------------------------------------------------------

    static String cleanWord(String text) {
        return (text != null ? text.trim().toLowerCase(Locale.ROOT) : "").replaceAll("[^a-z]", "");
    }

    /** Greedy split into digraphs, vowel teams and single letters: school -> s, ch, oo, l. */
    List<String> graphemes(String word) {
        List<String> out = new ArrayList<>();
        int i = 0;
        outer:
        while (i < word.length()) {
            for (String g : multiGraphemes) {
                if (word.startsWith(g, i)) { out.add(g); i += g.length(); continue outer; }
            }
            out.add(String.valueOf(word.charAt(i)));
            i++;
        }
        return out;
    }

    private boolean phoneticAlternate(String grapheme, String written, String word) {
        for (JsonNode alt : rules.path("phoneticAlternates")) {
            if (alt.path("grapheme").asText().equals(grapheme) && alt.path("written").asText().equals(written)
                    && Pattern.compile(alt.path("contextPattern").asText()).matcher(word).find()) {
                return true;
            }
        }
        return false;
    }

    private Classification classifyLiteracy(String submitted, String correctAnswer, String skill) {
        String sub = cleanWord(submitted), corr = cleanWord(correctAnswer);
        if (sub.isEmpty() || corr.length() < 2) return null;
        String rawCorrect = correctAnswer != null ? correctAnswer.trim() : "";
        if (!rawCorrect.isEmpty() && rawCorrect.split("\\s+").length > 2) return null; // sentence answers
        if (sub.equals(corr)) return correctResult();
        Map<String, Object> params = new HashMap<>();
        params.put("submitted", sub);
        params.put("correct", corr);
        params.put("skill", skill.isEmpty() ? "this skill" : skill);

        if (sub.length() == corr.length()) {
            String[][] pairs = {{"b", "d", "LETTER_REVERSAL_BD"}, {"p", "q", "LETTER_REVERSAL_PQ"}};
            for (String[] pair : pairs) {
                boolean any = false, all = true;
                for (int i = 0; i < sub.length(); i++) {
                    char s = sub.charAt(i), c = corr.charAt(i);
                    if (s == c) continue;
                    any = true;
                    String sc = String.valueOf(s), cc = String.valueOf(c);
                    if (!((sc.equals(pair[0]) && cc.equals(pair[1])) || (sc.equals(pair[1]) && cc.equals(pair[0])))) all = false;
                }
                if (any && all) {
                    // bog -> dog: both are real words, so it may be a different word rather than a reversal
                    return result(lexicon.contains(sub) ? "REAL_WORD_SUBSTITUTION" : pair[2], params, skill, "", null);
                }
            }
        }

        if (corr.endsWith("e") && corr.length() >= 4 && sub.equals(corr.substring(0, corr.length() - 1))) {
            return result("SILENT_E_OMISSION", params, skill, "", null);
        }

        List<String> gSub = graphemes(sub), gCorr = graphemes(corr);
        if (gSub.size() == gCorr.size()) {
            int diffAt = -1, diffs = 0;
            for (int i = 0; i < gSub.size(); i++) {
                if (!gSub.get(i).equals(gCorr.get(i))) { diffs++; diffAt = i; }
            }
            if (diffs == 1) {
                String written = gSub.get(diffAt), grapheme = gCorr.get(diffAt);
                params.put("written", written);
                params.put("grapheme", grapheme);
                if (phoneticAlternate(grapheme, written, corr)) return result("PHONETIC_SPELLING", params, skill, "", null);
                if (digraphs.contains(grapheme)) return result("DIGRAPH_CONFUSION", params, skill, grapheme, null);
                if (vowelTeams.contains(grapheme)) return result("VOWEL_TEAM_CONFUSION", params, skill, grapheme, null);
                if (grapheme.length() == 1 && written.length() == 1 && VOWELS.contains(grapheme.charAt(0))
                        && VOWELS.contains(written.charAt(0)) && corr.length() <= 5) {
                    return result("SHORT_VOWEL_SWAP", params, skill, "", null);
                }
            }
        }

        if (sub.length() == corr.length()) {
            char[] x = sub.toCharArray(), y = corr.toCharArray();
            Arrays.sort(x);
            Arrays.sort(y);
            if (Arrays.equals(x, y)) return result("LETTER_ORDER_TRANSPOSITION", params, skill, "", null);
        }
        return null;
    }

    // ---- results --------------------------------------------------------------------------------

    private JsonNode rule(String ruleId) {
        JsonNode rule = rules.path("rules").path(ruleId);
        if (rule.isMissingNode()) throw new IllegalStateException("K-3 rule table has no rule " + ruleId);
        return rule;
    }

    private Classification result(String ruleId, Map<String, Object> params, String skill, String tagSuffix, Probe probe) {
        JsonNode rule = rule(ruleId);
        String tag = ruleId + (tagSuffix.isEmpty() ? "" : "_" + tagSuffix.toUpperCase(Locale.ROOT));
        return new Classification(STATUS_DIAGNOSED, ruleId, tag, rule.path("confidence").asDouble(),
                skill.isEmpty() ? fill(rule.path("microSkill").asText(), params) : skill,
                fill(rule.path("parentReason").asText(), params), fill(rule.path("childHint").asText(), params), probe);
    }

    private static Classification correctResult() {
        return new Classification(STATUS_CORRECT, null, null, 1.0, null, null, null, null);
    }

    private static List<String> strings(JsonNode array) {
        List<String> out = new ArrayList<>();
        array.forEach(n -> out.add(n.asText()));
        return out;
    }

    private static String sha256Hex(byte[] raw) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw);
            StringBuilder hex = new StringBuilder();
            for (byte x : digest) hex.append(String.format("%02x", x));
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
