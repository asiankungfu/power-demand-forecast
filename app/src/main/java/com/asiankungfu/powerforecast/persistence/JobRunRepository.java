package com.asiankungfu.powerforecast.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class JobRunRepository {

    private final JdbcTemplate jdbc;

    public JobRunRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long start(String jobName, Instant startedAt, String requestId) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.update(con -> {
            var ps = con.prepareStatement(
                    "INSERT INTO job_run (job_name, started_at, status, request_id) VALUES (?, ?, 'RUNNING', ?)",
                    new String[] {"id"});
            ps.setString(1, jobName);
            ps.setTimestamp(2, Timestamp.from(startedAt));
            ps.setString(3, requestId);
            return ps;
        }, key);
        Number id = key.getKey();
        if (id == null) {
            throw new IllegalStateException("job_run の ID を取得できませんでした");
        }
        return id.longValue();
    }

    public void finish(long id, String status, String detail, Instant finishedAt) {
        jdbc.update("UPDATE job_run SET status = ?, detail = ?, finished_at = ? WHERE id = ?",
                status, detail, Timestamp.from(finishedAt), id);
    }

    public List<JobRun> recent(int limit) {
        return jdbc.query("""
                SELECT id, job_name, started_at, finished_at, status, detail
                  FROM job_run ORDER BY started_at DESC LIMIT ?
                """,
                (rs, n) -> new JobRun(rs.getLong("id"), rs.getString("job_name"),
                        rs.getTimestamp("started_at").toInstant(),
                        Optional.ofNullable(rs.getTimestamp("finished_at")).map(Timestamp::toInstant).orElse(null),
                        rs.getString("status"), rs.getString("detail")),
                limit);
    }

    public record JobRun(long id, String jobName, Instant startedAt, Instant finishedAt, String status, String detail) {
    }
}
