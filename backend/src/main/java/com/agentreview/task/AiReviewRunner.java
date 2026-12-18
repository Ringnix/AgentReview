package com.agentreview.task;

import com.agentreview.client.AiDtos;
import com.agentreview.client.AiServiceClient;
import com.agentreview.common.BizException;
import com.agentreview.common.ErrorCode;
import com.agentreview.config.AiServiceProperties;
import com.agentreview.detector.CodeContext;
import com.agentreview.detector.DetectorFactory;
import com.agentreview.detector.RawIssue;
import com.agentreview.entity.AgentExecution;
import com.agentreview.entity.ReviewTask;
import com.agentreview.fusion.IssueParser;
import com.agentreview.service.SysConfigService;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * AI 模式执行器。
 *
 * <p>整体提交给 Python 服务（多 Agent 在 Python 侧并行调用模型），
 * Java 轮询进度与结果，再按 Agent 归属解析为 RawIssue。
 *
 * <p>融合仍在 Java 侧完成（详见详细设计 §8）。
 *
 * <p>异常约定：模型输出无法解析时该 Agent 记为 {@code FAILED(PARSE_ERROR)}，
 * **不得**记为 SUCCESS——否则问题会被静默丢弃，报告看起来"干净"却不可信。
 */
@Component
public class AiReviewRunner {

    private static final Logger log = LoggerFactory.getLogger(AiReviewRunner.class);
    private static final long POLL_INTERVAL_MS = 1000L;

    private final AiServiceClient aiServiceClient;
    private final AiServiceProperties aiProperties;
    private final IssueParser issueParser;
    private final SysConfigService sysConfigService;

    public AiReviewRunner(AiServiceClient aiServiceClient,
                          AiServiceProperties aiProperties,
                          IssueParser issueParser, SysConfigService sysConfigService) {
        this.aiServiceClient = aiServiceClient;
        this.aiProperties = aiProperties;
        this.issueParser = issueParser;
        this.sysConfigService = sysConfigService;
    }

    /** 执行结果。 */
    public record AiRunResult(List<RawIssue> issues, boolean allFailed) {
    }

    /**
     * 提交并等待 AI 评审完成。
     *
     * @param task       任务
     * @param contexts   代码上下文
     * @param executions Agent 执行记录（用于回写状态）
     * @param writer     状态回写回调
     */
    public AiRunResult run(ReviewTask task, List<CodeContext> contexts,
                           List<AgentExecution> executions, AgentStatusWriter writer) {
        return run(task, contexts, executions, writer, () -> false);
    }

    /**
     * 提交并等待 AI 评审完成，支持取消。
     *
     * @param cancelled 轮询间隙检查任务是否已被取消；返回 true 时抛出 {@link TaskCancelledException}
     */
    public AiRunResult run(ReviewTask task, List<CodeContext> contexts,
                           List<AgentExecution> executions, AgentStatusWriter writer,
                           BooleanSupplier cancelled) {
        return run(task, contexts, executions, writer, cancelled, null, List.of());
    }

    AiRunResult run(ReviewTask task, List<CodeContext> contexts,
                    List<AgentExecution> executions, AgentStatusWriter writer,
                    BooleanSupplier cancelled, String projectName, List<RawIssue> previous) {
        List<AiDtos.AiFileInput> files = contexts.stream()
                .map(c -> new AiDtos.AiFileInput(c.fileId(), c.filePath(), c.content(), c.lineCount(),
                        c.language(), c.fileKind(), c.target()))
                .toList();
        List<String> agentNames = executions.stream().map(AgentExecution::getAgentName).toList();

        for (AgentExecution execution : executions) {
            writer.markRunning(execution);
        }

        long runId = task.getRunVersion() == null || task.getRunVersion() == 0
                ? task.getId() : ThreadLocalRandom.current().nextLong(Long.MIN_VALUE, 0);
        String apiKey = sysConfigService.personalApiKey(task.getCreatedBy(), task.getReviewModel());
        aiServiceClient.submit(new AiDtos.AiSubmitRequest(runId, files, agentNames, task.getReviewModel(), apiKey,
                projectName, previous.stream().limit(100)
                        .map(issue -> new AiDtos.ProjectFinding(issue.filePath(), issue.startLine(), issue.title())).toList()));

        AiDtos.AiTaskStatus status;
        try {
            status = awaitResult(runId, task.getId(), executions, writer, cancelled);
        } finally {
            aiServiceClient.cancel(runId);
        }
        if (status == null) {
            for (AgentExecution execution : executions) {
                writer.markFinished(execution, "FAILED", null, null, null,
                        "TASK_TIMEOUT", "AI 任务超时", null);
            }
            throw new BizException(ErrorCode.AI_SERVICE_UNAVAILABLE, "AI 任务超时");
        }

        List<RawIssue> issues = new ArrayList<>();
        Map<String, AiDtos.AiAgentResult> byAgent = new HashMap<>();
        if (status.agents() != null) {
            status.agents().forEach(a -> byAgent.put(a.agentName(), a));
        }

        boolean allFailed = true;
        for (AgentExecution execution : executions) {
            AiDtos.AiAgentResult result = byAgent.get(execution.getAgentName());
            if (result == null) {
                writer.markFinished(execution, "FAILED", null, null, null,
                        "NO_RESULT", "AI 服务未返回该 Agent 结果", null);
                continue;
            }
            if (!"SUCCESS".equals(result.status())) {
                writer.markFinished(execution, "FAILED", result.durationMs(),
                        result.promptTokens(), result.completionTokens(),
                        result.errorCode(), result.errorMessage(), result.rawResult());
                continue;
            }

            IssueParser.ParseResult parsed = issueParser.parse(result.rawResult());
            if (!parsed.success()) {
                log.warn("Agent {} 输出解析失败：{}", execution.getAgentName(), parsed.errorCode());
                writer.markFinished(execution, "FAILED", result.durationMs(),
                        result.promptTokens(), result.completionTokens(),
                        "PARSE_ERROR", "模型输出无法解析：" + parsed.errorCode(), result.rawResult());
                continue;
            }

            List<RawIssue> agentIssues = new ArrayList<>();
            for (JsonNode item : parsed.items()) {
                RawIssue raw = issueParser.toRawIssue(item, execution.getAgentName(),
                        DetectorFactory.categoryOf(execution.getAgentName()));
                if (raw != null) {
                    agentIssues.add(raw);
                }
            }
            if (!parsed.items().isEmpty() && agentIssues.isEmpty()) {
                writer.markFinished(execution, "FAILED", result.durationMs(),
                        result.promptTokens(), result.completionTokens(),
                        "INVALID_SCHEMA", "模型输出没有通过校验的问题条目", result.rawResult());
                continue;
            }
            allFailed = false;
            issues.addAll(agentIssues);
            writer.markFinished(execution, "SUCCESS", result.durationMs(),
                    result.promptTokens(), result.completionTokens(),
                    null, null, result.rawResult());
        }

        return new AiRunResult(issues, allFailed);
    }

    private AiDtos.AiTaskStatus awaitResult(long runId, Long taskId, List<AgentExecution> executions,
                                           AgentStatusWriter writer, BooleanSupplier cancelled) {
        long deadline = System.nanoTime()
                + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(aiProperties.readTimeoutMs() * 40);
        while (System.nanoTime() < deadline) {
            if (cancelled.getAsBoolean()) {
                throw new TaskCancelledException(taskId);
            }
            AiDtos.AiTaskStatus status = aiServiceClient.getStatus(runId);
            if (status != null) {
                if ("DONE".equals(status.stage()) || "FAILED".equals(status.stage())) {
                    return status;
                }
                syncProgress(status, executions, writer);
            }
            sleep(POLL_INTERVAL_MS);
        }
        return null;
    }

    private void syncProgress(AiDtos.AiTaskStatus status, List<AgentExecution> executions,
                              AgentStatusWriter writer) {
        if (status.agents() == null) {
            return;
        }
        Map<String, AiDtos.AiAgentResult> byAgent = new HashMap<>();
        status.agents().forEach(a -> byAgent.put(a.agentName(), a));
        for (AgentExecution execution : executions) {
            AiDtos.AiAgentResult result = byAgent.get(execution.getAgentName());
            if (result != null && "FAILED".equals(result.status())) {
                writer.markFinished(execution, "FAILED", result.durationMs(),
                        result.promptTokens(), result.completionTokens(),
                        result.errorCode(), result.errorMessage(), result.rawResult());
            } else if (result != null && "SUCCESS".equals(result.status())) {
                IssueParser.ParseResult parsed = issueParser.parse(result.rawResult());
                String name = execution.getAgentName();
                if (parsed.success() && (parsed.items().isEmpty() || parsed.items().stream()
                        .anyMatch(item -> issueParser.toRawIssue(item, name, DetectorFactory.categoryOf(name)) != null))) {
                    writer.markFinished(execution, "SUCCESS", result.durationMs(),
                            result.promptTokens(), result.completionTokens(), null, null, result.rawResult());
                }
            }
        }
    }

    List<RawIssue> parsePreviousIssues(AgentExecution execution) {
        IssueParser.ParseResult parsed = issueParser.parse(execution.getRawResult());
        if (!parsed.success()) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "历史 Agent 输出无法读取，请重试整个任务");
        }
        String name = execution.getAgentName();
        return parsed.items().stream()
                .map(item -> issueParser.toRawIssue(item, name, DetectorFactory.categoryOf(name)))
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    private void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException(ErrorCode.INTERNAL_ERROR, "任务被中断");
        }
    }

    /** Agent 状态回写接口，由执行器提供实现。 */
    public interface AgentStatusWriter {

        void markRunning(AgentExecution execution);

        void markFinished(AgentExecution execution, String status, Long durationMs,
                          Integer promptTokens, Integer completionTokens,
                          String errorCode, String errorMessage, String rawResult);
    }

    /** 供状态回写使用的当前时间。 */
    public static LocalDateTime now() {
        return LocalDateTime.now();
    }
}
