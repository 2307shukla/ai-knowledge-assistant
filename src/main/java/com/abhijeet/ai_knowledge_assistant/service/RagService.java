package com.abhijeet.ai_knowledge_assistant.service;

import com.abhijeet.ai_knowledge_assistant.domain.DocumentChunk;
import com.abhijeet.ai_knowledge_assistant.domain.KnowledgeDocument;
import com.abhijeet.ai_knowledge_assistant.rag.Ranking;
import com.abhijeet.ai_knowledge_assistant.rag.SourceHit;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Objects;
import java.util.UUID;

/**
 * Vector store access. PgVectorStore when PostgreSQL is configured, otherwise a JSON file on disk.
 *
 * <p><b>Privacy:</b> every chunk is stored with an {@code owner} metadata field, and every search
 * goes through {@link #search(String, String, int)}, which filters to the caller's own documents
 * plus the public sample. There is no unfiltered search method.
 */
@Service
public class RagService {

    private static final Logger log = LoggerFactory.getLogger(RagService.class);

    public static final String OWNER = "owner";
    public static final String DOCUMENT_ID = "documentId";
    public static final String FILE = "file";
    public static final String PAGE = "page";
    public static final String POSITION = "position";

    /** Passages retrieved per question. */
    public static final int TOP_K = 4;

    private static final int CANDIDATES_PER_RESULT = 3;

    private final VectorStore vectorStore;
    private final SimpleVectorStore fileStore;
    private final Path storePath;

    private final double minScore;
    private final KeywordSearch keywords;

    public RagService(EmbeddingModel embeddingModel, KeywordSearch keywords,
                      ObjectProvider<VectorStore> providedStore,
                      @Value("${app.vector-store.path:./data/vector-store.json}") String path,
                      @Value("${app.rag.min-score:0.25}") double minScore) {
        this.minScore = minScore;
        this.keywords = keywords;
        VectorStore custom = providedStore.getIfAvailable();
        if (custom != null) {
            this.vectorStore = custom;
            this.fileStore = null;
            this.storePath = null;
            log.info("Vector store backend: PgVectorStore (persistent)");
        } else {
            SimpleVectorStore simple = SimpleVectorStore.builder(embeddingModel).build();
            this.fileStore = simple;
            this.vectorStore = simple;
            this.storePath = Paths.get(path);
            log.info("Vector store backend: SimpleVectorStore (local JSON file)");
            loadFromDisk();
        }
    }

    /** Embeds the document's chunks and records each chunk's vector id. */
    public void index(KnowledgeDocument document) {
        List<Document> vectors = new ArrayList<>();
        for (DocumentChunk chunk : document.getChunks()) {
            String id = UUID.randomUUID().toString();
            chunk.setVectorId(id);
            vectors.add(new Document(id, chunk.getText(), metadata(document, chunk)));
        }
        if (!vectors.isEmpty()) {
            vectorStore.add(vectors);
            persist();
        }
    }

    /** Removes the document's vectors (its database rows are removed by the caller). */
    public void remove(KnowledgeDocument document) {
        List<String> ids = document.getChunks().stream()
                .map(DocumentChunk::getVectorId)
                .filter(Objects::nonNull)
                .toList();
        removeVectors(ids);
    }

    public void removeVectors(List<String> ids) {
        if (!ids.isEmpty()) {
            vectorStore.delete(ids);
            persist();
        }
    }

    /**
     * The passages closest to the question, from the caller's own documents and the public
     * sample only. Numbered from 1 for citation.
     */
    public List<SourceHit> search(String question, String owner, int topK) {
        return search(question, owner, topK, Set.of());
    }

    /**
     * Like {@link #search(String, String, int)}, limited to the given documents when the set is not
     * empty. The owner filter always applies too, so an id the caller may not read returns nothing.
     * Passages scoring below {@code app.rag.min-score} are dropped: weak matches are not evidence.
     */
    public List<SourceHit> search(String question, String owner, int topK, Set<String> documentIds) {
        if (owner == null || owner.isBlank()) {
            throw new IllegalArgumentException("A search always needs an owner");
        }
        SearchRequest request = SearchRequest.builder()
                .query(question)
                // Extra vector candidates, so re-ranking has a choice.
                .topK(topK * CANDIDATES_PER_RESULT)
                .filterExpression(ownerFilter(owner, documentIds))
                .build();
        List<Document> results = vectorStore.similaritySearch(request);
        if (log.isInfoEnabled()) {
            // Scores only (numbers): never the question or passage text. Used to tune app.rag.min-score.
            StringBuilder scores = new StringBuilder();
            for (Document d : results) {
                if (scores.length() > 0) {
                    scores.append(", ");
                }
                scores.append(d.getScore() == null ? "n/a" : String.format(java.util.Locale.ROOT, "%.3f", d.getScore()));
            }
            log.info("Retrieval scores [{}] with cutoff {}", scores, minScore);
        }
        List<Ranking.Candidate> candidates = new ArrayList<>();
        for (Document d : results) {
            Map<String, Object> m = d.getMetadata();
            // Defence in depth: never return a passage the filter should have excluded.
            Object docOwner = m.get(OWNER);
            if (!owner.equals(docOwner) && !KnowledgeDocument.PUBLIC.equals(docOwner)) {
                continue;
            }
            if (!documentIds.isEmpty() && !documentIds.contains(String.valueOf(m.get(DOCUMENT_ID)))) {
                continue;
            }
            if (d.getScore() != null && d.getScore() < minScore) {
                continue;
            }
            Integer position = integer(m.get(POSITION));
            candidates.add(new Ranking.Candidate(String.valueOf(m.get(DOCUMENT_ID)), String.valueOf(m.get(FILE)),
                    integer(m.get(PAGE)), position == null ? -1 : position, d.getText(), d.getScore()));
        }
        // Hybrid search: passages with the question's exact words, even when no vector match is close enough.
        candidates.addAll(keywords.search(question, owner, documentIds));

        List<SourceHit> hits = new ArrayList<>();
        for (Ranking.Candidate c : Ranking.rerank(question, candidates)) {
            if (hits.size() == topK) {
                break;
            }
            hits.add(new SourceHit(hits.size() + 1, c.documentId(), c.file(), c.page(), c.text(), c.vectorScore()));
        }
        return hits;
    }

    static Filter.Expression ownerFilter(String owner, Set<String> documentIds) {
        FilterExpressionBuilder b = new FilterExpressionBuilder();
        if (documentIds.isEmpty()) {
            return b.in(OWNER, owner, KnowledgeDocument.PUBLIC).build();
        }
        return b.and(b.in(OWNER, owner, KnowledgeDocument.PUBLIC),
                b.in(DOCUMENT_ID, documentIds.toArray())).build();
    }

    static Map<String, Object> metadata(KnowledgeDocument document, DocumentChunk chunk) {
        Map<String, Object> m = new HashMap<>();
        m.put(OWNER, document.getOwner());
        m.put(DOCUMENT_ID, document.getId());
        m.put(FILE, document.getFilename());
        m.put(POSITION, chunk.getPosition());
        if (chunk.getPage() != null) {
            m.put(PAGE, chunk.getPage());
        }
        return m;
    }

    /**
     * File-store mode only: the vectors that survived a restart, grouped by document, so the
     * database registry (lost when the in-memory database restarts) can be rebuilt without re-embedding anything.
     */
    public List<StoredDocument> storedDocuments() {
        if (storePath == null || !Files.exists(storePath)) {
            return List.of();
        }
        Map<String, StoredDocument> byId = new HashMap<>();
        try {
            JsonNode root = JsonMapper.builder().build().readTree(storePath.toFile());
            root.properties().forEach(entry -> {
                JsonNode node = entry.getValue();
                JsonNode meta = node.path("metadata");
                String documentId = meta.path(DOCUMENT_ID).asText(null);
                String owner = meta.path(OWNER).asText(null);
                if (documentId == null || owner == null) {
                    return; // legacy vector without an owner: never searchable, never restored
                }
                String text = node.hasNonNull("text") ? node.get("text").asText() : node.path("content").asText("");
                StoredDocument doc = byId.computeIfAbsent(documentId, id ->
                        new StoredDocument(id, owner, meta.path(FILE).asText("document"), new ArrayList<>()));
                doc.chunks().add(new StoredChunk(entry.getKey(), meta.path(POSITION).asInt(doc.chunks().size()),
                        meta.has(PAGE) ? meta.get(PAGE).asInt() : null, text));
            });
        } catch (Exception e) {
            log.warn("Could not read the vector-store file to restore the document list: {}", e.getClass().getSimpleName());
        }
        return new ArrayList<>(byId.values());
    }

    public record StoredDocument(String id, String owner, String file, List<StoredChunk> chunks) {
    }

    public record StoredChunk(String vectorId, int position, Integer page, String text) {
    }

    /** The underlying store. For maintenance and tests only: it has no owner filter. */
    public VectorStore vectorStore() {
        return vectorStore;
    }

    public boolean usesFileStore() {
        return fileStore != null;
    }

    private static Integer integer(Object value) {
        if (value instanceof Number n) {
            return n.intValue();
        }
        try {
            return value == null ? null : Integer.valueOf(String.valueOf(value));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void persist() {
        if (fileStore != null) {
            saveToDisk();
        }
    }

    private void loadFromDisk() {
        try {
            if (Files.exists(storePath) && Files.size(storePath) > 4) {
                fileStore.load(storePath.toFile());
                log.info("Loaded the vector-store file");
            }
        } catch (Exception e) {
            log.warn("Could not load the vector-store file: {}", e.getClass().getSimpleName());
        }
    }

    private void saveToDisk() {
        try {
            Path parent = storePath.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            fileStore.save(storePath.toFile());
        } catch (Exception e) {
            log.warn("Could not save the vector-store file: {}", e.getClass().getSimpleName());
        }
    }
}
