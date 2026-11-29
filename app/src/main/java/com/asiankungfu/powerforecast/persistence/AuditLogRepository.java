package com.asiankungfu.powerforecast.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class AuditLogRepository {

    private final JdbcTemplate jdbc;

    public AuditLogRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 本体の処理が失敗して巻き戻っても、操作ログだけは残すために別トランザクションで書く。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void insert(AuditEntry e) {
        jdbc.update("""
                INSERT INTO audit_log (occurred_at, actor, action, target, outcome, detail, request_id, client_ip)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                Timestamp.from(e.occurredAt()), e.actor(), e.action(), e.target(), e.outcome(),
                e.detail(), e.requestId(), e.clientIp());
    }

    public List<AuditEntry> recent(int limit) {
        return jdbc.query("""
                SELECT occurred_at, actor, action, target, outcome, detail, request_id, client_ip
                  FROM audit_log ORDER BY occurred_at DESC LIMIT ?
                """,
                (rs, n) -> new AuditEntry(rs.getTimestamp("occurred_at").toInstant(), rs.getString("actor"),
                        rs.getString("action"), rs.getString("target"), rs.getString("outcome"),
                        rs.getString("detail"), rs.getString("request_id"), rs.getString("client_ip")),
                limit);
    }

    public record AuditEntry(Instant occurredAt, String actor, String action, String target, String outcome,
                             String detail, String requestId, String clientIp) {
    }
}
