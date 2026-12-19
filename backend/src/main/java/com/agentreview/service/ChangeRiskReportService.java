package com.agentreview.service;

import com.agentreview.client.AiServiceClient;
import com.agentreview.common.BizException;
import com.agentreview.common.ErrorCode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class ChangeRiskReportService {
    private static final Logger log = LoggerFactory.getLogger(ChangeRiskReportService.class);
    private static final int PAGE_SIZE = 20;
    private static final Duration START_GRACE = Duration.ofSeconds(30);
    private static final Duration MAX_RUNTIME = Duration.ofMinutes(15);
    private static final Set<String> RISKS = Set.of("CRITICAL", "HIGH", "MEDIUM", "LOW", "UNDETERMINED");
    private static final String SUMMARY = """
            id, repository, base_commit, target_commit, status, risk, created_at, finished_at
            """;

    private final JdbcClient jdbc;
    private final AiServiceClient client;
    private final SysConfigService configs;
    private final ObjectMapper json;

    public ChangeRiskReportService(JdbcClient jdbc, AiServiceClient client,
                                   SysConfigService configs, ObjectMapper json) {
        this.jdbc = jdbc;
        this.client = client;
        this.configs = configs;
        this.json = json;
    }

    public String start(long owner, String repository, String base, String target) {
        var model = configs.selectedModel(owner);
        configs.requireConfigured(owner, model);
        String snapshot = model.snapshot();
        String apiKey = configs.personalApiKey(owner, snapshot);
        String id = UUID.randomUUID().toString().replace("-", "");
        jdbc.sql("""
                INSERT INTO change_risk_report (id, owner_id, repository, base_commit, target_commit, status, created_at)
                VALUES (:id, :owner, :repository, :base, :target, 'RUNNING', UTC_TIMESTAMP(6))
                """).param("id", id).param("owner", owner).param("repository", repository)
                .param("base", base).param("target", target).update();
        try {
            client.changeImpact("report", Map.of("job", id, "repository", repository, "base", base, "target", target,
                    "owner", owner, "review_model", snapshot), apiKey);
        } catch (BizException error) {
            // A timeout may happen after dispatch. Leave that job eligible for reconciliation.
            if (error.getErrorCode() == ErrorCode.AI_SERVICE_UNAVAILABLE) {
                log.warn("变更报告提交状态待确认 id={}", id);
            } else {
                jdbc.sql("DELETE FROM change_risk_report WHERE id = :id AND status = 'RUNNING'")
                        .param("id", id).update();
                throw error;
            }
        }
        return id;
    }

    public Detail detail(long owner, String id) {
        return jdbc.sql("SELECT " + SUMMARY + ", report_json, message FROM change_risk_report "
                        + "WHERE owner_id = :owner AND id = :id")
                .param("owner", owner).param("id", id)
                .query((row, index) -> new Detail(summary(row), parse(row.getString("report_json")), row.getString("message")))
                .optional().orElseThrow(() -> new BizException(ErrorCode.REPORT_NOT_FOUND, "变更报告不存在"));
    }

    public History history(long owner, String repository, String base, String target, int page) {
        List<Summary> rows = jdbc.sql("SELECT " + SUMMARY + """
                 FROM change_risk_report WHERE owner_id = :owner
                """ + (repository == null ? "" : " AND repository = :repository")
                    + (base == null ? "" : " AND base_commit LIKE :base")
                    + (target == null ? "" : " AND target_commit LIKE :target")
                    + " ORDER BY created_at DESC, id DESC LIMIT :limit OFFSET :offset")
                .param("owner", owner).param("repository", repository)
                .param("base", base == null ? null : base + "%").param("target", target == null ? null : target + "%")
                .param("limit", PAGE_SIZE + 1).param("offset", (page - 1L) * PAGE_SIZE)
                .query((row, index) -> summary(row)).list();
        return new History(rows.subList(0, Math.min(rows.size(), PAGE_SIZE)), rows.size() > PAGE_SIZE);
    }

    public ChangeRiskReportComparison compareReports(long owner, String baselineId, String comparisonId) {
        if (baselineId.equals(comparisonId)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "请选择两份不同的报告");
        }
        Detail baseline = detail(owner, baselineId);
        Detail comparison = detail(owner, comparisonId);
        if (!baseline.summary().repository().equals(comparison.summary().repository())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "请选择同一仓库的两份报告");
        }
        requireComplete(baseline);
        requireComplete(comparison);
        return ChangeRiskReportComparison.between(baseline, comparison);
    }

    public String exportReport(long owner, String id) {
        Detail detail = detail(owner, id);
        requireComplete(detail);
        return ChangeRiskReportMarkdown.report(detail);
    }

    public String exportComparison(long owner, String baselineId, String comparisonId) {
        return ChangeRiskReportMarkdown.comparison(compareReports(owner, baselineId, comparisonId));
    }

    private static void requireComplete(Detail detail) {
        if (!"DONE".equals(detail.summary().status()) || detail.report() == null
                || !detail.report().path("findings").isArray()) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "请选择已完成且包含分析结果的报告");
        }
    }

    @Scheduled(fixedDelay = 2000)
    public void collect() {
        List<Pending> jobs = jdbc.sql("""
                SELECT owner_id, id, base_commit, target_commit,
                       TIMESTAMPDIFF(SECOND, created_at, UTC_TIMESTAMP(6)) AS age_seconds
                  FROM change_risk_report WHERE status = 'RUNNING'
                 ORDER BY created_at, id LIMIT 32
                """).query((row, index) -> new Pending(row.getLong("owner_id"), row.getString("id"),
                        row.getString("base_commit"), row.getString("target_commit"),
                        Duration.ofSeconds(row.getLong("age_seconds")))).list();
        for (Pending job : jobs) {
            try {
                JsonNode outcome = client.changeImpact("report-status", Map.of("owner", job.owner(), "job", job.id()));
                String status = outcome.path("status").asText();
                if ("DONE".equals(status)) {
                    JsonNode report = outcome.path("report");
                    String risk = report.path("risk").asText();
                    if (RISKS.contains(risk) && job.base().equals(report.path("base").asText())
                            && job.target().equals(report.path("target").asText())) {
                        finish(job.id(), "DONE", risk, report.toString(), null);
                    } else {
                        fail(job, "分析结果与请求的提交不一致，请重新生成");
                    }
                } else if ("FAILED".equals(status)) {
                    fail(job, outcome.path("message").asText("变更报告生成失败"));
                } else if (job.age().compareTo(MAX_RUNTIME) >= 0) {
                    fail(job, "报告生成超时，请重新生成");
                }
            } catch (BizException error) {
                if (error.getErrorCode() == ErrorCode.REPORT_NOT_FOUND && job.age().compareTo(START_GRACE) >= 0) {
                    fail(job, "分析任务已中断，请重新生成");
                } else if (job.age().compareTo(MAX_RUNTIME) >= 0) {
                    fail(job, "报告生成超时，请重新生成");
                } else if (error.getErrorCode() == ErrorCode.AI_SERVICE_UNAVAILABLE) {
                    // A shared outage affects the remaining jobs too. Retry on the next pass.
                    break;
                }
            }
        }
    }

    private void fail(Pending job, String message) {
        finish(job.id(), "FAILED", null, null, message.substring(0, Math.min(message.length(), 256)));
    }

    private void finish(String id, String status, String risk, String report, String message) {
        jdbc.sql("""
                UPDATE change_risk_report SET status = :status, risk = :risk, report_json = :report,
                       message = :message, finished_at = UTC_TIMESTAMP(6)
                 WHERE id = :id AND status = 'RUNNING'
                """).param("status", status).param("risk", risk).param("report", report)
                .param("message", message).param("id", id).update();
    }

    private JsonNode parse(String report) throws SQLException {
        try {
            return report == null ? null : json.readTree(report);
        } catch (JsonProcessingException error) {
            throw new SQLException("变更报告内容无效", error);
        }
    }

    private static Summary summary(ResultSet row) throws SQLException {
        var finished = row.getObject("finished_at", LocalDateTime.class);
        return new Summary(row.getString("id"), row.getString("repository"), row.getString("base_commit"),
                row.getString("target_commit"), row.getString("status"), row.getString("risk"),
                row.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                finished == null ? null : finished.toInstant(ZoneOffset.UTC));
    }

    private record Pending(long owner, String id, String base, String target, Duration age) {}

    public record Summary(String id, String repository, String base, String target, String status, String risk,
                          Instant createdAt, Instant finishedAt) {}

    public record Detail(@JsonUnwrapped Summary summary, JsonNode report, String message) {}

    public record History(List<Summary> items, boolean hasMore) {}
}
