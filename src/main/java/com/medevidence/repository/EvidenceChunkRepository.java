package com.medevidence.repository;

import com.medevidence.model.EvidenceChunk;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Repository
public class EvidenceChunkRepository {
    private final JdbcTemplate jdbc;

    public EvidenceChunkRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public EvidenceChunk insert(long paperId, int pageNumber, String section,
                                String text, String normalizedText,
                                int startOffset, int endOffset) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO evidence_chunk(paper_id, page_number, section, text, " +
                    "normalized_text, start_offset, end_offset) VALUES(?,?,?,?,?,?,?)",
                    new String[]{"id"});
            ps.setLong(1, paperId);
            ps.setInt(2, pageNumber);
            ps.setString(3, section);
            ps.setString(4, text);
            ps.setString(5, normalizedText);
            ps.setInt(6, startOffset);
            ps.setInt(7, endOffset);
            return ps;
        }, kh);
        long id = Objects.requireNonNull(kh.getKey()).longValue();
        return findById(id);
    }

    public EvidenceChunk findById(long id) {
        List<EvidenceChunk> list = jdbc.query(
                "SELECT id, paper_id, page_number, section, text, normalized_text, " +
                "start_offset, end_offset FROM evidence_chunk WHERE id = ?",
                (rs, i) -> new EvidenceChunk(
                        rs.getLong("id"), rs.getLong("paper_id"), rs.getInt("page_number"),
                        rs.getString("section"), rs.getString("text"), rs.getString("normalized_text"),
                        rs.getInt("start_offset"), rs.getInt("end_offset")),
                id);
        return list.isEmpty() ? null : list.get(0);
    }

    public List<EvidenceChunk> findByPaperId(long paperId) {
        return jdbc.query(
                "SELECT id, paper_id, page_number, section, text, normalized_text, " +
                "start_offset, end_offset FROM evidence_chunk WHERE paper_id = ? ORDER BY page_number, start_offset",
                (rs, i) -> new EvidenceChunk(
                        rs.getLong("id"), rs.getLong("paper_id"), rs.getInt("page_number"),
                        rs.getString("section"), rs.getString("text"), rs.getString("normalized_text"),
                        rs.getInt("start_offset"), rs.getInt("end_offset")),
                paperId);
    }

    /** 加载一组 paperId 对应的所有 chunk（无关键词过滤，用于 BM25 在内存里做打分）。 */
    public List<EvidenceChunk> findByPaperIds(List<Long> paperIds) {
        if (paperIds == null || paperIds.isEmpty()) return List.of();
        StringBuilder sql = new StringBuilder(
                "SELECT id, paper_id, page_number, section, text, normalized_text, " +
                "start_offset, end_offset FROM evidence_chunk WHERE paper_id IN (");
        for (int i = 0; i < paperIds.size(); i++) {
            sql.append(i == 0 ? "?" : ",?");
        }
        sql.append(") ORDER BY paper_id, page_number, start_offset");
        Object[] args = paperIds.toArray();
        return jdbc.query(sql.toString(),
                (rs, i) -> new EvidenceChunk(
                        rs.getLong("id"), rs.getLong("paper_id"), rs.getInt("page_number"),
                        rs.getString("section"), rs.getString("text"), rs.getString("normalized_text"),
                        rs.getInt("start_offset"), rs.getInt("end_offset")),
                args);
    }

    /** 简易的词项检索：将关键词按空格拆分后在 normalized_text 中做 LIKE（保留原有 API 以兼容 RetrieveAgent）。 */
    public List<EvidenceChunk> search(long projectId, String keyword) {
        return search(projectId, keyword, null);
    }

    /**
     * scope 感知检索。当 scopePaperIds 非空时，必须是 projectId 范围内的子集，
     * 仅在指定 paper 中检索；否则退回项目全量范围。
     */
    public List<EvidenceChunk> search(long projectId, String keyword, List<Long> scopePaperIds) {
        // 先取项目下所有 paperId
        List<Long> projectPapers = jdbc.queryForList(
                "SELECT id FROM paper WHERE project_id = ?", Long.class, projectId);
        if (projectPapers.isEmpty() || keyword == null || keyword.isBlank()) {
            return List.of();
        }

        // 若传入 scope，则做交叉取交集 + 合法性校验
        List<Long> targetPaperIds;
        if (scopePaperIds != null && !scopePaperIds.isEmpty()) {
            List<Long> cross = new ArrayList<>();
            for (Long id : scopePaperIds) {
                if (id != null && projectPapers.contains(id)) cross.add(id);
            }
            targetPaperIds = cross;
        } else {
            targetPaperIds = projectPapers;
        }

        if (targetPaperIds.isEmpty()) return List.of();

        String[] terms = keyword.toLowerCase().split("\\s+");
        if (terms.length == 0) return List.of();

        StringBuilder sql = new StringBuilder(
                "SELECT c.id, c.paper_id, c.page_number, c.section, c.text, c.normalized_text, " +
                "c.start_offset, c.end_offset FROM evidence_chunk c " +
                "WHERE c.paper_id IN (");
        for (int i = 0; i < targetPaperIds.size(); i++) {
            sql.append(i == 0 ? "?" : ",?");
        }
        sql.append(") AND (");
        for (int i = 0; i < terms.length; i++) {
            sql.append(i == 0 ? "LOWER(c.normalized_text) LIKE ?" : " OR LOWER(c.normalized_text) LIKE ?");
        }
        sql.append(") ORDER BY c.paper_id, c.page_number, c.start_offset");

        Object[] args = new Object[targetPaperIds.size() + terms.length];
        for (int i = 0; i < targetPaperIds.size(); i++) args[i] = targetPaperIds.get(i);
        for (int i = 0; i < terms.length; i++) args[targetPaperIds.size() + i] = "%" + terms[i] + "%";

        return jdbc.query(sql.toString(),
                (rs, i) -> new EvidenceChunk(
                        rs.getLong("id"), rs.getLong("paper_id"), rs.getInt("page_number"),
                        rs.getString("section"), rs.getString("text"), rs.getString("normalized_text"),
                        rs.getInt("start_offset"), rs.getInt("end_offset")),
                args);
    }
}