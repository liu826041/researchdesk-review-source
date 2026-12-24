package com.medevidence.service;

import com.medevidence.model.EvidenceChunk;
import com.medevidence.repository.EvidenceChunkRepository;
import dev.langchain4j.model.embedding.onnx.allminilml6v2q.AllMiniLmL6V2QuantizedEmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.sql.DriverManager;
import java.util.*;

@Service
public class HybridRetriever {
    private final Bm25Service lexical;
    private final EvidenceChunkRepository chunks;
    private final String url;

    public HybridRetriever(Bm25Service lexical, EvidenceChunkRepository chunks,
                           @Value("${RESEARCHDESK_VECTOR_JDBC_URL:}") String url) {
        this.lexical = lexical;
        this.chunks = chunks;
        this.url = url;
    }

    private static class Encoder {
        static final AllMiniLmL6V2QuantizedEmbeddingModel MODEL = new AllMiniLmL6V2QuantizedEmbeddingModel();
        static String vector(String text) {
            return Arrays.toString(MODEL.embed(text).content().vector());
        }
    }

    // Identifiers are preserved literally by BM25, including uncommon mutation codes.
    private static final java.util.regex.Pattern IDENTIFIER = java.util.regex.Pattern.compile(
            "(?<![A-Za-z0-9])(?:[A-Z]{2,}[0-9]*|[A-Z][0-9]{2,}[A-Z])(?![A-Za-z0-9])");

    static double lexicalWeight(String query) {
        return query != null && IDENTIFIER.matcher(query).find() ? 0.65 : 0.50;
    }

    record Result(List<EvidenceChunk> chunks, String mode) {}

    Result search(long project, String query, List<Long> scope, int limit) throws Exception {
        boolean hybrid = !url.isBlank() && query != null && !query.isBlank();
        int depth = hybrid ? Math.max(limit, Math.min(100, limit * 3)) : limit;
        double lexicalWeight = lexicalWeight(query);
        var ranks = lexical.search(project, query, scope, depth);
        var byId = new LinkedHashMap<Long,EvidenceChunk>();
        var scores = new HashMap<Long,Double>();
        for (var hit : ranks) {
            byId.put(hit.id(), new EvidenceChunk(hit.id(),hit.paperId(),hit.pageNumber(),hit.section(),
                    hit.text(),hit.normalizedText(),hit.startOffset(),hit.endOffset()));
            scores.put(hit.id(),lexicalWeight/(60+byId.size()));
        }
        if (url.isBlank() || query == null || query.isBlank())
            return new Result(List.copyOf(byId.values()), "BM25");
        var papers = lexical.getCandidatePaperIds(project,scope);
        if (papers.isEmpty()) return new Result(List.of(),"BM25 + pgvector");
        var candidates = chunks.findByPaperIds(papers);
        // A transaction-scoped index prevents collisions between independent offline workspaces.
        try (var conn = DriverManager.getConnection(url)) {
            conn.setAutoCommit(false);
            try (var st = conn.createStatement()) {
                st.execute("CREATE TABLE IF NOT EXISTS researchdesk_minilm_v1 (digest char(64) PRIMARY KEY, embedding vector(384) NOT NULL)");
                st.execute("CREATE TEMP TABLE retrieval_scope(id bigint PRIMARY KEY, digest char(64)) ON COMMIT DROP");
            }
            var textByHash=new HashMap<String,String>();
            var sha=java.security.MessageDigest.getInstance("SHA-256");
            try (var insert=conn.prepareStatement("INSERT INTO retrieval_scope VALUES (?,?)")) {
                for(var c:candidates){
                    byId.put(c.id(),c);
                    String hash=HexFormat.of().formatHex(sha.digest(c.text().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                    textByHash.put(hash,c.text());
                    insert.setLong(1,c.id());insert.setString(2,hash);insert.addBatch();
                }
                insert.executeBatch();
            }
            try(var missing=conn.createStatement(); var rows=missing.executeQuery("SELECT DISTINCT s.digest FROM retrieval_scope s LEFT JOIN researchdesk_minilm_v1 v USING(digest) WHERE v.digest IS NULL");
                var save=conn.prepareStatement("INSERT INTO researchdesk_minilm_v1 VALUES (?,?::vector) ON CONFLICT DO NOTHING")){
                while(rows.next()){
                    String hash=rows.getString(1);save.setString(1,hash);save.setString(2,Encoder.vector(textByHash.get(hash)));save.addBatch();
                }
                save.executeBatch();
            }
            try (var select = conn.prepareStatement("SELECT id FROM retrieval_scope JOIN researchdesk_minilm_v1 USING(digest) WHERE embedding <=> ?::vector < 0.65 ORDER BY embedding <=> ?::vector,id LIMIT ?")) {
                String vector = Encoder.vector(query);
                select.setString(1,vector);select.setString(2,vector);select.setInt(3,depth);
                try (var rows = select.executeQuery()) {
                    int rank = 0;
                    while (rows.next()) scores.merge(rows.getLong(1),(1.0 - lexicalWeight)/(60 + ++rank),Double::sum);
                }
            }
            conn.commit();
        }
        var result = scores.keySet().stream().sorted(Comparator.<Long>comparingDouble(scores::get)
                .reversed().thenComparingLong(Long::longValue)).limit(limit).map(byId::get).toList();
        return new Result(result,"BM25 + pgvector · RRF（关键词 " + Math.round(100 * lexicalWeight) + "%）");
    }
}
