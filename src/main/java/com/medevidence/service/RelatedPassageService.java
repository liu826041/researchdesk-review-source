package com.medevidence.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class RelatedPassageService {
    private final JdbcTemplate jdbc;
    public RelatedPassageService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Passage(long chunkId, long paperId, String title, int page, String text, double similarity) {}
    private record Source(long id, String text) {}

    @Transactional
    public List<Passage> find(long projectId, long chunkId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM evidence_chunk c JOIN paper p ON p.id=c.paper_id WHERE c.id=? AND p.project_id=?", Integer.class, chunkId, projectId);
        if (count == null || count == 0) return List.of();
        // Older papers get indexed on first use. Repeated requests reuse the stored vectors.
        var missing = jdbc.query("""
            SELECT c.id,c.text FROM evidence_chunk c JOIN paper p ON p.id=c.paper_id
            WHERE p.project_id=? AND NOT EXISTS(SELECT 1 FROM chunk_term_vector v WHERE v.chunk_id=c.id)
            ORDER BY c.id
            """, (rs,i)->new Source(rs.getLong(1),rs.getString(2)),projectId);
        for (Source source : missing) {
            Map<String,Integer> tf = new HashMap<>();
            MixedLanguageTokenizer.tokenizeForScore(source.text()).forEach(t -> tf.merge(t,1,Integer::sum));
            double norm = Math.sqrt(tf.values().stream().mapToDouble(n -> Math.pow(1+Math.log(n),2)).sum());
            if (!tf.isEmpty()) jdbc.batchUpdate("MERGE INTO chunk_term_vector(chunk_id,term,weight) KEY(chunk_id,term) VALUES(?,?,?)",
                tf.entrySet(), 256, (ps,e)->{ps.setLong(1,source.id());ps.setString(2,e.getKey());ps.setDouble(3,(1+Math.log(e.getValue()))/norm);});
        }
        return jdbc.query("""
            SELECT c.id,c.paper_id,p.title,c.page_number,c.text,r.similarity FROM (
              SELECT b.chunk_id,SUM(a.weight*b.weight) similarity FROM chunk_term_vector a
              JOIN chunk_term_vector b ON b.term=a.term JOIN evidence_chunk d ON d.id=b.chunk_id
              JOIN paper dp ON dp.id=d.paper_id WHERE a.chunk_id=? AND b.chunk_id<>? AND dp.project_id=?
              GROUP BY b.chunk_id ORDER BY similarity DESC,b.chunk_id LIMIT 5
            ) r JOIN evidence_chunk c ON c.id=r.chunk_id JOIN paper p ON p.id=c.paper_id
            ORDER BY r.similarity DESC,c.id
            """,(rs,i)->new Passage(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getInt(4),rs.getString(5),rs.getDouble(6)),chunkId,chunkId,projectId);
    }
}
