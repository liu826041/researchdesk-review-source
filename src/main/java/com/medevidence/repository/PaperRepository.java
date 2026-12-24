package com.medevidence.repository;

import com.medevidence.model.Paper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Types;
import java.util.List;
import java.util.Objects;

@Repository
public class PaperRepository {
    private final JdbcTemplate jdbc;

    public PaperRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Paper insert(long projectId, String title, String authors, Integer year,
                         String originalFilename, String storedFilename, long fileSize,
                         String mimeType, int pageCount) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO paper(project_id, title, authors, year, original_filename, " +
                    "stored_filename, file_size, mime_type, page_count, parse_status) " +
                    "VALUES(?,?,?,?,?,?,?,?,?,?)",
                    new String[]{"id"});
            ps.setLong(1, projectId);
            ps.setString(2, title);
            ps.setString(3, authors);
            if (year == null) ps.setNull(4, Types.INTEGER); else ps.setInt(4, year);
            ps.setString(5, originalFilename);
            ps.setString(6, storedFilename);
            ps.setLong(7, fileSize);
            ps.setString(8, mimeType);
            ps.setInt(9, pageCount);
            ps.setString(10, pageCount > 0 ? "succeeded" : "queued");
            return ps;
        }, kh);
        long id = Objects.requireNonNull(kh.getKey()).longValue();
        return findById(id);
    }

    public Paper findById(long id) {
        List<Paper> list = jdbc.query(
                "SELECT id, project_id, title, authors, year, original_filename, " +
                "stored_filename, file_size, mime_type, page_count, parse_status, parse_error, uploaded_at " +
                "FROM paper WHERE id = ?", this::mapRow, id);
        return list.isEmpty() ? null : list.get(0);
    }

    public List<Paper> findByProjectId(long projectId) {
        return jdbc.query(
                "SELECT id, project_id, title, authors, year, original_filename, " +
                "stored_filename, file_size, mime_type, page_count, parse_status, parse_error, uploaded_at " +
                "FROM paper WHERE project_id = ? ORDER BY uploaded_at DESC",
                this::mapRow, projectId);
    }

    public boolean existsInProject(long paperId, long projectId) {
        Integer c = jdbc.queryForObject(
                "SELECT COUNT(*) FROM paper WHERE id = ? AND project_id = ?",
                Integer.class, paperId, projectId);
        return c != null && c > 0;
    }

    public void updateParseStatus(long id, String status, String error) {
        jdbc.update("UPDATE paper SET parse_status = ?, parse_error = ? WHERE id = ?",
                status, error, id);
    }

    /** PDF 解析完成后回填真实页数。 */
    public void updatePageCount(long id, int pageCount) {
        jdbc.update("UPDATE paper SET page_count = ? WHERE id = ?", pageCount, id);
    }

    private Paper mapRow(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Paper(
                rs.getLong("id"),
                rs.getLong("project_id"),
                rs.getString("title"),
                rs.getString("authors"),
                rs.getObject("year", Integer.class),
                rs.getString("original_filename"),
                rs.getString("stored_filename"),
                rs.getLong("file_size"),
                rs.getString("mime_type"),
                rs.getInt("page_count"),
                rs.getString("parse_status"),
                rs.getString("parse_error"),
                rs.getTimestamp("uploaded_at").toLocalDateTime());
    }
}