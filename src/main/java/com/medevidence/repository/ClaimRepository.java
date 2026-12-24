package com.medevidence.repository;

import com.medevidence.model.Claim;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Repository
public class ClaimRepository {

    private final JdbcTemplate jdbc;

    public ClaimRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Claim save(Claim c) {
        if (c.id() == null || c.id() == 0L) {
            KeyHolder kh = new GeneratedKeyHolder();
            jdbc.update(con -> {
                PreparedStatement ps = con.prepareStatement(
                        "INSERT INTO claim (task_id, statement, category, support_status) VALUES (?, ?, ?, ?)",
                        new String[]{"id"});
                ps.setLong(1, c.taskId());
                ps.setString(2, c.statement());
                ps.setString(3, c.category());
                ps.setString(4, c.supportStatus() == null ? "unsupported" : c.supportStatus());
                return ps;
            }, kh);
            long id = Objects.requireNonNull(kh.getKey()).longValue();
            return findById(id).orElseThrow(() -> new IllegalStateException("Failed to load saved claim"));
        } else {
            jdbc.update(
                    "UPDATE claim SET task_id=?, statement=?, category=?, support_status=? WHERE id=?",
                    c.taskId(), c.statement(), c.category(), c.supportStatus(), c.id());
            return c;
        }
    }

    public Optional<Claim> findById(long id) {
        List<Claim> list = jdbc.query(
                "SELECT id, task_id, statement, category, support_status FROM claim WHERE id = ?",
                ClaimMapper.INSTANCE, id);
        return list.stream().findFirst();
    }

    public List<Claim> findByTaskId(long taskId) {
        return jdbc.query(
                "SELECT id, task_id, statement, category, support_status FROM claim WHERE task_id = ? ORDER BY id ASC",
                ClaimMapper.INSTANCE, taskId);
    }

    private static final class ClaimMapper implements RowMapper<Claim> {
        static final ClaimMapper INSTANCE = new ClaimMapper();
        @Override public Claim mapRow(ResultSet rs, int rowNum) throws SQLException {
            return new Claim(
                    rs.getLong("id"),
                    rs.getLong("task_id"),
                    rs.getString("statement"),
                    rs.getString("category"),
                    rs.getString("support_status")
            );
        }
    }
}