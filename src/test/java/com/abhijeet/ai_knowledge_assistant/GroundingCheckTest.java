package com.abhijeet.ai_knowledge_assistant;

import com.abhijeet.ai_knowledge_assistant.util.GroundingCheck;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GroundingCheckTest {

    @Test
    void answerBuiltFromContextIsGrounded() {
        String context = "Pega Certified Senior System Architect CSSA 2018";
        String answer = "The certifications are Pega Certified Senior System Architect CSSA 2018";

        assertTrue(GroundingCheck.isGrounded(answer, context, 0.45));
    }

    @Test
    void unrelatedAnswerIsNotGrounded() {
        String context = "Pega Certified Senior System Architect";
        String answer = "Bananas are especially rich in potassium and magnesium";

        assertFalse(GroundingCheck.isGrounded(answer, context, 0.45));
    }

    @Test
    void emptyAnswerIsNotGrounded() {
        assertEquals(0.0, GroundingCheck.overlap("", "anything meaningful here"));
        assertFalse(GroundingCheck.isGrounded("", "anything meaningful here", 0.45));
    }

    @Test
    void emptyContextDoesNotGroundAnAnswer() {
        assertEquals(0.0, GroundingCheck.overlap("meaningful answer tokens", ""));
        assertFalse(GroundingCheck.isGrounded("meaningful answer tokens", "", 0.45));
    }

    @Test
    void unicodeLettersAreTokenized() {
        assertEquals(1.0, GroundingCheck.overlap("seguridad naïve", "La seguridad naïve"));
    }

    @Test
    void invalidThresholdNeverReportsGrounding() {
        assertFalse(GroundingCheck.isGrounded("meaningful answer", "meaningful answer", 0.0));
        assertFalse(GroundingCheck.isGrounded("meaningful answer", "meaningful answer", 1.1));
    }

    @Test
    void overlapIsBetweenZeroAndOne() {
        double overlap = GroundingCheck.overlap("alpha beta gamma delta", "alpha beta");
        assertTrue(overlap >= 0.0 && overlap <= 1.0);
    }
}
