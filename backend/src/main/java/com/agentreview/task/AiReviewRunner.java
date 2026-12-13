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
import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
 */
@Component
public class AiReviewRunner {

    private static final Logger log = LoggerFactory.getLogger(AiReviewRunner.class);
    private static final long POLL_INTERVAL_MS = 1000L;

    private final AiServiceClient aiServiceClient;
    private final AiServiceProperties aiProperties;
    private final IssueParser issueParser;

    public AiReviewRunner(AiServiceClient aiServiceClient,
                          AiServiceProperties aiProperties,
                          IssueParser issueParser) {
        this.aiServiceClient = aiServiceClient;
        this.aiProperties = aiProperties;
        this.issueParser = issueParser;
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
     * @param callbacks  状态回写回调
     */
    public AiRunResult run(ReviewTask task, List<CodeContext> contexts,
                           List<AgentExecution> executions, AgentStatusWriter writer) {
        List<AiDtos.AiFileInput> files = contexts.stream()
                .map(c -> new AiDtos.AiFileInput(c.fileId(), c.filePath(), c.content(), c.lineCount()))
                .toList();
        List<String> agentNames = executions.stream().map(AgentExecution::getAgentName).toList();

        for (AgentExecution execution : executions) {
            writer.markRunning(execution);
        }

        aiServiceClient.submit(new AiDtos.AiSubmitRequest(task.getId(), files, agentNames));

        long deadline = System.currentTimeMillis() + aiProperties.readTimeoutMs() * 40;
        AiDtos.AiTaskStatus status = null;
        while (System.currentTimeMillis() < deadline) {
            status = aiServiceClient.getStatus(task.getId());
            if (status == null) {
                sleep(POLL_INTERVAL_MS);
                continue;
            }
            if ("DONE".equals(status.stage()) || "FAILED".equals(status.stage())) {
                break;
            }
            // 进度可见：把 Python 侧已完成的 Agent 状态同步回库
            syncProgress(status, executions, writer);
            sleep(POLL_INTERVAL_MS);
        }

        if (status == null || (!"DONE".equals(status.stage()) && !"FAILED".equals(status.stage()))) {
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
            if ("SUCCESS".equals(result.status())) {
                allFailed = false;
                List<RawIssue> parsed = parseRaw(result, execution.getAgentName());
                issues.addAll(parsed);
                writer.markFinished(execution, "SUCCESS", result.durationMs(),
                        result.promptTokens(), result.completionTokens(),
                        null, null, result.rawResult());
            } else {
                writer.markFinished(execution, "FAILED", result.durationMs(),
                        result.promptTokens(), result.completionTokens(),
                        result.errorCode(), result.errorMessage(), result.rawResult());
            }
        }

        return new AiRunResult(issues, allFailed);
    }

    /** 解析 Agent 原始输出为 RawIssue。 */
    List<RawIssue> parseRaw(AiDtos.AiAgentResult result, String agentName) {
        List<RawIssue> issues = new ArrayList<>();
        String category = DetectorFactory.categoryOf(agentName);

        IssueParser.ParseResult parsed = issueParser.parse(result.rawResult());
        if (!parsed.success()) {
            log.warn("Agent {} 输出解析失败：{}", agentName, parsed.errorCode());
            return issues;
        }
        for (JsonNode item : parsed.items()) {
            RawIssue raw = issueParser.toRawIssue(item, agentName, category);
            if (raw != null) {
                issues.add(raw);
            }
        }
        return issues;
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
            if (result != null && "SUCCESS".equals(result.status())) {
                writer.markFinished(execution, "SUCCESS", result.durationMs(),
                        result.promptTokens(), result.completionTokens(),
                        null, null, result.rawResult());
            }
        }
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
