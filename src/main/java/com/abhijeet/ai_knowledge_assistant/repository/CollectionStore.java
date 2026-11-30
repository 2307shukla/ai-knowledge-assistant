package com.abhijeet.ai_knowledge_assistant.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Which named collection each of a user's documents is in (at most one). Rows are removed with
 * their document (ON DELETE CASCADE). Callers check document ownership before changing anything.
 */
@Repository
public class CollectionStore {

    private final JdbcTemplate jdbc;

    public CollectionStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Puts the document in the named collection, or takes it out of any when name is null. */
    public void assign(String owner, String documentId, String name) {
        jdbc.update("DELETE FROM document_collection WHERE document_id = ? AND owner = ?", documentId, owner);
        if (name != null) {
            jdbc.update("INSERT INTO document_collection (document_id, owner, name) VALUES (?, ?, ?)",
                    documentId, owner, name);
        }
    }

    /** Collection name to document ids, names in alphabetical order. */
    public Map<String, List<String>> byName(String owner) {
        Map<String, List<String>> out = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        jdbc.query("SELECT name, document_id FROM document_collection WHERE owner = ? ORDER BY name, document_id",
                rs -> {
                    out.computeIfAbsent(rs.getString(1), k -> new java.util.ArrayList<>()).add(rs.getString(2));
                }, owner);
        return out;
    }

    /** Document id to collection name, for showing each document's collection. */
    public Map<String, String> byDocument(String owner) {
        Map<String, String> out = new LinkedHashMap<>();
        jdbc.query("SELECT document_id, name FROM document_collection WHERE owner = ?",
                rs -> {
                    out.put(rs.getString(1), rs.getString(2));
                }, owner);
        return out;
    }

    public Set<String> documentIds(String owner, String name) {
        return Set.copyOf(jdbc.queryForList(
                "SELECT document_id FROM document_collection WHERE owner = ? AND LOWER(name) = LOWER(?)",
                String.class, owner, name));
    }
}
