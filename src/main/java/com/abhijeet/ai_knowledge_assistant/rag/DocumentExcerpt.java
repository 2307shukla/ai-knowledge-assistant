package com.abhijeet.ai_knowledge_assistant.rag;

import java.util.List;

/**
 * Text from a whole document, small enough for one model call. A short document is used in full;
 * a long one gives passages spread evenly from first to last, so the end is not ignored.
 */
public final class DocumentExcerpt {

    private static final String GAP = "\n\n";

    private DocumentExcerpt() {
    }

    public static String of(List<String> passages, int maxChars) {
        long total = passages.stream().mapToLong(p -> p.length() + GAP.length()).sum();
        if (total <= maxChars) {
            return String.join(GAP, passages);
        }
        int longest = passages.stream().mapToInt(String::length).max().orElse(1);
        int wanted = Math.max(2, Math.min(passages.size(), maxChars / (longest + GAP.length())));
        int share = maxChars / wanted - GAP.length();
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < wanted; i++) {
            // Evenly spaced, always including the first and the last passage.
            String passage = passages.get((int) Math.round((double) i * (passages.size() - 1) / (wanted - 1)));
            out.append(out.isEmpty() ? "" : GAP).append(passage, 0, Math.min(passage.length(), share));
        }
        return out.toString();
    }
}
