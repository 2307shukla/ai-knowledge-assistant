package com.abhijeet.ai_knowledge_assistant.rag;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Re-ranks passages found by vector search and keyword search, and rates how well the chosen
 * passages support an answer. No model call: relevance mixes the vector similarity with how many
 * of the question's words the passage contains.
 */
public final class Ranking {

    private static final double VECTOR_WEIGHT = 0.6;
    private static final double COVERAGE_WEIGHT = 0.4;

    private static final Set<String> COMMON = Set.of("what", "which", "when", "where", "who", "whom", "why",
            "how", "does", "did", "the", "and", "for", "are", "was", "were", "with", "this", "that", "these",
            "those", "from", "about", "into", "your", "you", "can", "tell", "they", "them", "their", "there",
            "have", "has", "had", "will", "would", "should", "could", "not", "but", "its", "our", "any", "all",
            "some", "please", "explain", "give", "show", "list", "say", "says");

    /** A passage found by either search; {@code vectorScore} is null when only keywords found it. */
    public record Candidate(String documentId, String file, Integer page, int position, String text,
                            Double vectorScore) {

        String key() {
            return documentId + ":" + position;
        }
    }

    /** How well the sources support an answer: high, medium, low, or none when there are no sources. */
    public record Confidence(String level, double score) {
    }

    private Ranking() {
    }

    /** The question's meaningful words: lower case, at least 3 characters, common words removed. */
    public static List<String> terms(String question) {
        Set<String> out = new LinkedHashSet<>();
        for (String raw : (question == null ? "" : question).toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}-]+")) {
            String word = trimDashes(raw);
            if (word.length() >= 3 && !COMMON.contains(word)) {
                out.add(word);
            }
        }
        return new ArrayList<>(out);
    }

    /** Drops leading and trailing dashes in one pass (a regex here can backtrack on long dash runs). */
    private static String trimDashes(String word) {
        int start = 0;
        int end = word.length();
        while (start < end && word.charAt(start) == '-') {
            start++;
        }
        while (end > start && word.charAt(end - 1) == '-') {
            end--;
        }
        return word.substring(start, end);
    }

    /** Share of the question's words that appear in the text (0 to 1). */
    public static double coverage(String question, String text) {
        List<String> terms = terms(question);
        if (terms.isEmpty() || text == null) {
            return 0;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        return (double) terms.stream().filter(lower::contains).count() / terms.size();
    }

    static double relevance(String question, String text, Double vectorScore) {
        double vector = vectorScore == null ? 0 : Math.max(0, Math.min(1, vectorScore));
        return VECTOR_WEIGHT * vector + COVERAGE_WEIGHT * coverage(question, text);
    }

    /** Merges duplicates (keeping the vector score) and sorts by relevance, best first. */
    public static List<Candidate> rerank(String question, List<Candidate> candidates) {
        Map<String, Candidate> unique = new LinkedHashMap<>();
        for (Candidate c : candidates) {
            unique.merge(c.key(), c, (a, b) -> a.vectorScore() != null ? a : b);
        }
        List<Candidate> sorted = new ArrayList<>(unique.values());
        sorted.sort(Comparator.comparingDouble(
                (Candidate c) -> relevance(question, c.text(), c.vectorScore())).reversed());
        return sorted;
    }

    public static Confidence confidence(String question, List<SourceHit> hits) {
        if (hits == null || hits.isEmpty()) {
            return new Confidence("none", 0);
        }
        double best = hits.stream().mapToDouble(h -> relevance(question, h.text(), h.score())).max().orElse(0);
        double score = 0.7 * best + 0.3 * Math.min(hits.size(), 3) / 3.0;
        score = Math.round(score * 100) / 100.0;
        String level = score >= 0.65 ? "high" : score >= 0.4 ? "medium" : "low";
        return new Confidence(level, score);
    }
}
