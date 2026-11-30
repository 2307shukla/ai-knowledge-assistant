package com.abhijeet.ai_knowledge_assistant.rag;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/** Re-ranking merged search candidates, and the confidence label shown with an answer. */
class RankingTest {

    private static Ranking.Candidate candidate(String doc, int position, String text, Double vectorScore) {
        return new Ranking.Candidate(doc, "f.pdf", 1, position, text, vectorScore);
    }

    @Test
    void aPassageCoveringEveryQueryWordBeatsACloserVectorMatchThatCoversOne() {
        var lamp = candidate("a", 0, "The lamp is bright.", 0.90);
        var full = candidate("b", 0, "A lighthouse uses a rotating lamp.", 0.80);

        List<Ranking.Candidate> ranked = Ranking.rerank("rotating lamp lighthouse", List.of(lamp, full));

        assertThat(ranked).extracting(Ranking.Candidate::documentId).containsExactly("b", "a");
    }

    @Test
    void theSamePassageFoundByBothSearchesAppearsOnce() {
        var fromVectors = candidate("a", 3, "Tomatoes need sun.", 0.7);
        var fromKeywords = candidate("a", 3, "Tomatoes need sun.", null);

        assertThat(Ranking.rerank("tomatoes sun", List.of(fromVectors, fromKeywords))).hasSize(1)
                .first().extracting(Ranking.Candidate::vectorScore).isEqualTo(0.7);
    }

    @Test
    void dashesAroundWordsAreTrimmedAndLongDashRunsStayFast() {
        assertThat(Ranking.terms("--zx-4471-- valve")).containsExactly("zx-4471", "valve");
        String hostile = "-".repeat(50_000) + "x";
        assertTimeoutPreemptively(Duration.ofSeconds(1), () -> Ranking.terms(hostile));
    }

    @Test
    void coverageIgnoresCaseShortWordsAndCommonWords() {
        assertThat(Ranking.coverage("What is the ZX-4471 valve?", "zx-4471 VALVE torque")).isEqualTo(1.0);
        assertThat(Ranking.terms("What is the ZX-4471 valve?")).containsExactly("zx-4471", "valve");
    }

    @Test
    void confidenceIsHighForStrongWellCoveredSourcesAndLowForWeakOnes() {
        var strong = List.of(new SourceHit(1, "a", "f.pdf", 1, "A lighthouse uses a rotating lamp.", 0.82),
                new SourceHit(2, "a", "f.pdf", 2, "The lighthouse lamp rotates.", 0.75));
        var weak = List.of(new SourceHit(1, "a", "f.pdf", 1, "Boats float.", 0.30));

        assertThat(Ranking.confidence("rotating lamp lighthouse", strong).level()).isEqualTo("high");
        assertThat(Ranking.confidence("rotating lamp lighthouse", weak).level()).isEqualTo("low");
        assertThat(Ranking.confidence("anything", List.of()).level()).isEqualTo("none");
    }
}
