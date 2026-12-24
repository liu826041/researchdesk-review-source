package com.medevidence.repository;

import com.medevidence.model.AgentRun;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** Agent 步骤运行轨迹仓储。 */
@Repository
public class AgentRunRepository {

    private final JdbcTemplate jdbc;

    public AgentRunRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public AgentRun save(AgentRun run) {
        if (run.id() == null || run.id() == 0L) {
            jdbc.update("INSERT INTO agent_run (task_id, agent_name, step_order, status, " +
                            "input_summary, output_text, error_message, retry_count, " +
                            "started_at, finished_at) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    run.taskId(), run.agentName(), run.stepOrder(),
                    run.status() == null ? "queued" : run.status(),
                    run.inputSummary(), run.outputText(), run.errorMessage(),
                    run.retryCount(), run.startedAt(), run.finishedAt());
            return jdbc.query("SELECT * FROM agent_run ORDER BY id DESC LIMIT 1",
                    AgentRunMapper.INSTANCE).stream().findFirst().orElseThrow();
        } else {
            jdbc.update("UPDATE agent_run SET task_id=?, agent_name=?, step_order=?, status=?, " +
                    "input_summary=?, output_text=?, error_message=?, retry_count=?, " +
                    "started_at=?, finished_at=? WHERE id=?",
                    run.taskId(), run.agentName(), run.stepOrder(), run.status(),
                    run.inputSummary(), run.outputText(), run.errorMessage(),
                    run.retryCount(), run.startedAt(), run.finishedAt(), run.id());
            return run;
        }
    }

    public List<AgentRun> findByTaskId(long taskId) {
        return jdbc.query(
                "SELECT * FROM agent_run WHERE task_id = ? ORDER BY step_order ASC, id ASC",
                AgentRunMapper.INSTANCE, taskId);
    }

    public Optional<AgentRun> findById(long id) {
        List<AgentRun> list = jdbc.query("SELECT * FROM agent_run WHERE id = ?",
                AgentRunMapper.INSTANCE, id);
        return list.isEmpty() ? Optional.empty() : Optional.of(list.get(0));
    }

    private static final class AgentRunMapper implements RowMapper<AgentRun> {
        static final AgentRunMapper INSTANCE = new AgentRunMapper();
        @Override public AgentRun mapRow(ResultSet rs, int rowNum) throws SQLException {
            return new AgentRun(
                    rs.getLong("id"),
                    rs.getLong("task_id"),
                    rs.getString("agent_name"),
                    rs.getInt("step_order"),
                    rs.getString("status"),
                    rs.getString("input_summary"),
                    rs.getString("output_text"),
                    rs.getString("error_message"),
                    rs.getInt("retry_count"),
                    rs.getObject("started_at", LocalDateTime.class),
                    rs.getObject("finished_at", LocalDateTime.class)
            );
        }
    }
}