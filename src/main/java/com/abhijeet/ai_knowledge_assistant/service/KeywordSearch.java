package com.abhijeet.ai_knowledge_assistant.service;

import com.abhijeet.ai_knowledge_assistant.domain.KnowledgeDocument;
import com.abhijeet.ai_knowledge_assistant.rag.Ranking;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The keyword half of hybrid search: finds passages containing the question's exact words (part
 * numbers, names, codes) that vector search can miss. Same owner rule as vector search: the
 * caller's own documents plus the public sample, and only the chosen documents when there are any.
 */
@Service
public class KeywordSearch {

    private static final int MAX_TERMS = 8;
    private static final int MAX_ROWS = 40;
    /** A passage must contain at least half of the question's words to count. */
    private static final double MIN_COVERAGE = 0.5;

    private final JdbcTemplate jdbc;

    public KeywordSearch(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Ranking.Candidate> search(String question, String owner, Set<String> documentIds) {
        List<String> terms = Ranking.terms(question);
        if (terms.isEmpty()) {
            return List.of();
        }
        terms = terms.subList(0, Math.min(terms.size(), MAX_TERMS));

        StringBuilder sql = new StringBuilder("SELECT c.document_id, d.filename, c.page_number, c.chunk_position, "
                + "c.chunk_text FROM document_chunk c JOIN knowledge_document d ON d.id = c.document_id "
                + "WHERE d.owner IN (?, ?)");
        List<Object> args = new ArrayList<>(List.of(owner, KnowledgeDocument.PUBLIC));
        if (!documentIds.isEmpty()) {
            sql.append(" AND d.id IN (").append("?,".repeat(documentIds.size() - 1)).append("?)");
            args.addAll(documentIds);
        }
        sql.append(" AND (");
        for (int i = 0; i < terms.size(); i++) {
            sql.append(i == 0 ? "" : " OR ").append("LOWER(c.chunk_text) LIKE ? ESCAPE '!'");
            args.add("%" + escape(terms.get(i)) + "%");
        }
        sql.append(") FETCH FIRST ").append(MAX_ROWS).append(" ROWS ONLY");

        List<Ranking.Candidate> found = jdbc.query(sql.toString(), (rs, n) -> new Ranking.Candidate(
                rs.getString(1), rs.getString(2), (Integer) rs.getObject(3), rs.getInt(4), rs.getString(5), null),
                args.toArray());
        return found.stream().filter(c -> Ranking.coverage(question, c.text()) >= MIN_COVERAGE).toList();
    }

    /** The words are plain text: LIKE wildcards in them must not match anything. */
    static String escape(String term) {
        return term.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }
}
