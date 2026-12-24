package com.medevidence.repository;

import com.medevidence.model.ReadingTask;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Repository
public class ReadingTaskRepository {

    private static final String SELECT_COLUMNS = "id, project_id, question, mode, status, error_message, " +
            "created_at, started_at, finished_at, population, dimensions_json, format, selected_paper_ids_json";

    private final JdbcTemplate jdbc;

    public ReadingTaskRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public ReadingTask save(ReadingTask t) {
        if (t.id() == null || t.id() == 0L) {
            KeyHolder kh = new GeneratedKeyHolder();
            jdbc.update(con -> {
                PreparedStatement ps = con.prepareStatement(
                        "INSERT INTO reading_task (project_id, question, mode, status, error_message, " +
                                "created_at, started_at, finished_at, population, dimensions_json, format, selected_paper_ids_json) " +
                                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                        new String[]{"id"});
                ps.setLong(1, t.projectId());
                ps.setString(2, t.question());
                ps.setString(3, t.mode() == null ? "local" : t.mode());
                ps.setString(4, t.status() == null ? "queued" : t.status());
                ps.setString(5, t.errorMessage());
                ps.setObject(6, t.createdAt() == null ? LocalDateTime.now() : t.createdAt());
                ps.setObject(7, t.startedAt());
                ps.setObject(8, t.finishedAt());
                ps.setString(9, t.population());
                ps.setString(10, t.dimensionsJson());
                ps.setString(11, t.format());
                ps.setString(12, t.selectedPaperIdsJson());
                return ps;
            }, kh);
            long id = Objects.requireNonNull(kh.getKey()).longValue();
            return findById(id).orElseThrow(() -> new IllegalStateException("Failed to load saved task"));
        } else {
            jdbc.update(
                    "UPDATE reading_task SET project_id=?, question=?, mode=?, status=?, " +
                            "error_message=?, started_at=?, finished_at=?, population=?, " +
                            "dimensions_json=?, format=?, selected_paper_ids_json=? WHERE id=?",
                    t.projectId(), t.question(), t.mode(), t.status(),
                    t.errorMessage(), t.startedAt(), t.finishedAt(),
                    t.population(), t.dimensionsJson(), t.format(), t.selectedPaperIdsJson(),
                    t.id());
            return t;
        }
    }

    public Optional<ReadingTask> findById(long id) {
        List<ReadingTask> list = jdbc.query(
                "SELECT " + SELECT_COLUMNS + " FROM reading_task WHERE id = ?",
                ReadingTaskMapper.INSTANCE, id);
        return list.stream().findFirst();
    }

    public List<ReadingTask> findAll() {
        return jdbc.query(
                "SELECT " + SELECT_COLUMNS + " FROM reading_task ORDER BY id DESC",
                ReadingTaskMapper.INSTANCE);
    }

    public List<ReadingTask> findByProjectId(long projectId) {
        return jdbc.query(
                "SELECT " + SELECT_COLUMNS + " FROM reading_task WHERE project_id = ? ORDER BY id DESC",
                ReadingTaskMapper.INSTANCE, projectId);
    }

    public boolean existsById(long id) {
        Integer c = jdbc.queryForObject(
                "SELECT COUNT(*) FROM reading_task WHERE id = ?", Integer.class, id);
        return c != null && c > 0;
    }

    public void updateStatus(long id, String status, String errorMessage) {
        jdbc.update("UPDATE reading_task SET status = ?, error_message = ? WHERE id = ?",
                status, errorMessage, id);
    }

    public void markStarted(long id) {
        jdbc.update("UPDATE reading_task SET status = ?, started_at = ? WHERE id = ?",
                "running", LocalDateTime.now(), id);
    }

    public void markFinished(long id, String status) {
        jdbc.update("UPDATE reading_task SET status = ?, finished_at = ? WHERE id = ?",
                status, LocalDateTime.now(), id);
    }

    private static final class ReadingTaskMapper implements RowMapper<ReadingTask> {
        static final ReadingTaskMapper INSTANCE = new ReadingTaskMapper();
        @Override public ReadingTask mapRow(ResultSet rs, int rowNum) throws SQLException {
            return new ReadingTask(
                    rs.getLong("id"),
                    rs.getLong("project_id"),
                    rs.getString("question"),
                    rs.getString("mode"),
                    rs.getString("status"),
                    rs.getString("error_message"),
                    rs.getObject("created_at", LocalDateTime.class),
                    rs.getObject("started_at", LocalDateTime.class),
                    rs.getObject("finished_at", LocalDateTime.class),
                    rs.getString("population"),
                    rs.getString("dimensions_json"),
                    rs.getString("format"),
                    rs.getString("selected_paper_ids_json")
            );
        }
    }
}