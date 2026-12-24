package com.medevidence.repository;

import com.medevidence.model.Citation;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;
import java.util.Objects;

@Repository
public class CitationRepository {
    private final JdbcTemplate jdbc;

    public CitationRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Citation insert(long claimId, Long chunkId, long paperId, int pageNumber,
                           String exactQuote, String verifyStatus, String verifyMessage) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO citation(claim_id, chunk_id, paper_id, page_number, " +
                    "exact_quote, verify_status, verify_message) VALUES(?,?,?,?,?,?,?)",
                    new String[]{"id"});
            ps.setLong(1, claimId);
            if (chunkId == null) ps.setNull(2, java.sql.Types.BIGINT); else ps.setLong(2, chunkId);
            ps.setLong(3, paperId);
            ps.setInt(4, pageNumber);
            ps.setString(5, exactQuote);
            ps.setString(6, verifyStatus);
            ps.setString(7, verifyMessage);
            return ps;
        }, kh);
        long id = Objects.requireNonNull(kh.getKey()).longValue();
        return findById(id);
    }

    public Citation updateStatus(long id, String verifyStatus, String verifyMessage) {
        jdbc.update("UPDATE citation SET verify_status=?, verify_message=? WHERE id=?",
                verifyStatus, verifyMessage, id);
        return findById(id);
    }

    public Citation findById(long id) {
        List<Citation> list = jdbc.query(
                "SELECT id, claim_id, chunk_id, paper_id, page_number, exact_quote, " +
                "verify_status, verify_message FROM citation WHERE id = ?",
                mapRow(), id);
        return list.isEmpty() ? null : list.get(0);
    }

    public List<Citation> findByClaimId(long claimId) {
        return jdbc.query(
                "SELECT id, claim_id, chunk_id, paper_id, page_number, exact_quote, " +
                "verify_status, verify_message FROM citation WHERE claim_id = ? ORDER BY id",
                mapRow(), claimId);
    }

    private org.springframework.jdbc.core.RowMapper<Citation> mapRow() {
        return (rs, i) -> new Citation(
                rs.getLong("id"), rs.getLong("claim_id"), rs.getObject("chunk_id", Long.class),
                rs.getLong("paper_id"), rs.getInt("page_number"),
                rs.getString("exact_quote"), rs.getString("verify_status"),
                rs.getString("verify_message"));
    }
}