package com.medevidence.repository;

import com.medevidence.model.PaperPage;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;
import java.util.Objects;

@Repository
public class PaperPageRepository {
    private final JdbcTemplate jdbc;

    public PaperPageRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public PaperPage save(long paperId, int pageNumber, String text, String normalizedText) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "MERGE INTO paper_page (paper_id, page_number, text, normalized_text) " +
                    "KEY(paper_id, page_number) VALUES(?,?,?,?)",
                    new String[]{"id"});
            ps.setLong(1, paperId);
            ps.setInt(2, pageNumber);
            ps.setString(3, text);
            ps.setString(4, normalizedText);
            return ps;
        }, kh);
        Number key = kh.getKey();
        long id = key == null ? findRowId(paperId, pageNumber) : key.longValue();
        return findById(id);
    }

    private long findRowId(long paperId, int pageNumber) {
        Long id = jdbc.queryForObject(
                "SELECT id FROM paper_page WHERE paper_id=? AND page_number=?",
                Long.class, paperId, pageNumber);
        return Objects.requireNonNull(id);
    }

    public PaperPage findById(long id) {
        List<PaperPage> list = jdbc.query(
                "SELECT id, paper_id, page_number, text, normalized_text FROM paper_page WHERE id = ?",
                (rs, i) -> new PaperPage(
                        rs.getLong("id"), rs.getLong("paper_id"), rs.getInt("page_number"),
                        rs.getString("text"), rs.getString("normalized_text")),
                id);
        return list.isEmpty() ? null : list.get(0);
    }

    public PaperPage findByPaperAndPage(long paperId, int pageNumber) {
        List<PaperPage> list = jdbc.query(
                "SELECT id, paper_id, page_number, text, normalized_text FROM paper_page " +
                "WHERE paper_id = ? AND page_number = ?",
                (rs, i) -> new PaperPage(
                        rs.getLong("id"), rs.getLong("paper_id"), rs.getInt("page_number"),
                        rs.getString("text"), rs.getString("normalized_text")),
                paperId, pageNumber);
        return list.isEmpty() ? null : list.get(0);
    }

    public List<PaperPage> findByPaperId(long paperId) {
        return jdbc.query(
                "SELECT id, paper_id, page_number, text, normalized_text FROM paper_page " +
                "WHERE paper_id = ? ORDER BY page_number",
                (rs, i) -> new PaperPage(
                        rs.getLong("id"), rs.getLong("paper_id"), rs.getInt("page_number"),
                        rs.getString("text"), rs.getString("normalized_text")),
                paperId);
    }

    public int countByPaperId(long paperId) {
        Integer c = jdbc.queryForObject(
                "SELECT COUNT(*) FROM paper_page WHERE paper_id = ?", Integer.class, paperId);
        return c == null ? 0 : c;
    }
}