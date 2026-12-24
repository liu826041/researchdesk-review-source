package com.medevidence.repository;

import com.medevidence.model.Project;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;
import java.util.Objects;

/** 项目 CRUD 仓储。 */
@Repository
public class ProjectRepository {
    private final JdbcTemplate jdbc;

    public ProjectRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Project save(String name, String description) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO project(name, description) VALUES(?, ?)",
                    new String[]{"id"});
            ps.setString(1, name);
            ps.setString(2, description);
            return ps;
        }, kh);
        long id = Objects.requireNonNull(kh.getKey()).longValue();
        return findById(id);
    }

    public Project findById(long id) {
        List<Project> list = jdbc.query(
                "SELECT id, name, description, created_at FROM project WHERE id = ?",
                (rs, i) -> new Project(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getString("description"),
                        rs.getTimestamp("created_at").toLocalDateTime()),
                id);
        return list.isEmpty() ? null : list.get(0);
    }

    public List<Project> findAll() {
        return jdbc.query(
                "SELECT id, name, description, created_at FROM project ORDER BY created_at DESC",
                (rs, i) -> new Project(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getString("description"),
                        rs.getTimestamp("created_at").toLocalDateTime()));
    }

    public boolean existsById(long id) {
        Integer c = jdbc.queryForObject("SELECT COUNT(*) FROM project WHERE id = ?", Integer.class, id);
        return c != null && c > 0;
    }
}