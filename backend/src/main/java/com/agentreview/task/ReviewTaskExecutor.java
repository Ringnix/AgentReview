package com.agentreview.task;

import com.agentreview.config.AsyncConfig;
import com.agentreview.detector.CodeContext;
import com.agentreview.detector.Detector;
import com.agentreview.detector.DetectorFactory;
import com.agentreview.detector.RawIssue;
import com.agentreview.entity.AgentExecution;
import com.agentreview.entity.CodeSubmission;
import com.agentreview.entity.IssueAgentRelation;
import com.agentreview.entity.ReviewIssue;
import com.agentreview.entity.ReviewReport;
import com.agentreview.entity.ReviewTask;
import com.agentreview.entity.SubmittedFile;
import com.agentreview.entity.TaskLog;
import com.agentreview.fusion.FusedIssue;
import com.agentreview.fusion.FusionService;
import com.agentreview.fusion.ReportBuilder;
import com.agentreview.mapper.AgentExecutionMapper;
import com.agentreview.mapper.CodeSubmissionMapper;
import com.agentreview.mapper.IssueAgentRelationMapper;
import com.agentreview.mapper.ReviewIssueMapper;
import com.agentreview.mapper.ReviewReportMapper;
import com.agentreview.mapper.ReviewTaskMapper;
import com.agentreview.mapper.SubmittedFileMapper;
import com.agentreview.mapper.TaskLogMapper;
import com.agentreview.util.FileHashUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * 评审任务执行器。
 *
 * <p>流程：预处理 → 检测执行（按 Agent 并行）→ 融合 → 落库。
 * 规则模式在本地执行；AI 模式通过 {@link Detector} 实现调用 Python 服务。
 *
 * <p>部分失败约定（NFR-14）：单个 Agent 失败不影响其他 Agent，
 * 只要有任意 Agent 成功，任务仍标记 COMPLETED 并在报告中说明覆盖范围。
 */
@Component
public class ReviewTaskExecutor implements AiReviewRunner.AgentStatusWriter {

    private static final Logger log = LoggerFactory.getLogger(ReviewTaskExecutor.class);

    private final ReviewTaskMapper taskMapper;
    private final AgentExecutionMapper agentExecutionMapper;
    private final CodeSubmissionMapper submissionMapper;
    private final SubmittedFileMapper fileMapper;
    private final ReviewIssueMapper issueMapper;
    private final IssueAgentRelationMapper relationMapper;
    private final ReviewReportMapper reportMapper;
    private final TaskLogMapper taskLogMapper;
    private final DetectorFactory detectorFactory;
    private final AiReviewRunner aiReviewRunner;
    private final FusionService fusionService;
    private final ReportBuilder reportBuilder;
    private final com.agentreview.config.StorageProperties storageProperties;
    private final Executor taskExecutor;

    public ReviewTaskExecutor(ReviewTaskMapper taskMapper,
                              AgentExecutionMapper agentExecutionMapper,
                              CodeSubmissionMapper submissionMapper,
                              SubmittedFileMapper fileMapper,
                              ReviewIssueMapper issueMapper,
                              IssueAgentRelationMapper relationMapper,
                              ReviewReportMapper reportMapper,
                              TaskLogMapper taskLogMapper,
                              DetectorFactory detectorFactory,
                              AiReviewRunner aiReviewRunner,
                              FusionService fusionService,
                              ReportBuilder reportBuilder,
                              com.agentreview.config.StorageProperties storageProperties,
                              @Qualifier(AsyncConfig.TASK_POOL) Executor taskExecutor) {
        this.taskMapper = taskMapper;
        this.agentExecutionMapper = agentExecutionMapper;
        this.submissionMapper = submissionMapper;
        this.fileMapper = fileMapper;
        this.issueMapper = issueMapper;
        this.relationMapper = relationMapper;
        this.reportMapper = reportMapper;
        this.taskLogMapper = taskLogMapper;
        this.detectorFactory = detectorFactory;
        this.aiReviewRunner = aiReviewRunner;
        this.fusionService = fusionService;
        this.reportBuilder = reportBuilder;
        this.storageProperties = storageProperties;
        this.taskExecutor = taskExecutor;
    }

    /** 异步提交任务执行。 */
    public void submit(Long taskId) {
        taskExecutor.execute(() -> execute(taskId));
    }

    /** 同步执行任务。测试可直接调用。 */
    public void execute(Long taskId) {
        LocalDateTime startedAt = LocalDateTime.now();
        try {
            ReviewTask task = taskMapper.selectById(taskId);
            if (task == null) {
                log.warn("任务不存在 taskId={}", taskId);
                return;
            }
            updateTaskStatus(taskId, "PREPROCESSING", startedAt, null, null);

            List<CodeContext> contexts = loadContexts(task);
            if (contexts.isEmpty()) {
                fail(taskId, "NO_JAVA_FILE", "提交中无可评审的 Java 文件", startedAt);
                return;
            }
            writeLog(taskId, "PREPROCESS", "INFO", null,
                    "预处理完成，可分析 Java 文件 " + contexts.size() + " 个");

            updateTaskStatus(taskId, "REVIEWING", startedAt, null, null);
            List<RawIssue> rawIssues = runAgents(task, contexts);

            if (rawIssues.isEmpty() && allAgentsFailed(taskId)) {
                fail(taskId, "ALL_AGENTS_FAILED", "全部 Agent 执行失败", startedAt);
                return;
            }

            updateTaskStatus(taskId, "AGGREGATING", startedAt, null, null);
            Map<String, CodeContext> ctxMap = FusionService.indexContexts(contexts);
            FusionService.FusionResult fused = fusionService.fuse(rawIssues, ctxMap);

            String coverageNote = buildCoverageNote(taskId);
            persist(task, fused, coverageNote, contexts.size(), startedAt);

            updateTaskStatus(taskId, "COMPLETED", startedAt, null, null);
            writeLog(taskId, "REPORT", "INFO", null,
                    "任务完成，融合后问题 " + fused.issues().size() + " 个，合并 "
                            + fused.mergedCount() + " 条，冲突 " + fused.conflictCount() + " 组");
        } catch (com.agentreview.common.BizException e) {
            log.error("任务执行业务异常 taskId={} code={} msg={}",
                    taskId, e.getErrorCode().getCode(), e.getMessage());
            fail(taskId, e.getErrorCode().name(), e.getMessage(), startedAt);
        } catch (Exception e) {
            log.error("任务执行异常 taskId={}", taskId, e);
            fail(taskId, "INTERNAL_ERROR", "任务执行异常", startedAt);
        }
    }

    private List<CodeContext> loadContexts(ReviewTask task) {
        CodeSubmission submission = submissionMapper.selectById(task.getSubmissionId());
        if (submission == null) {
            return List.of();
        }

        List<SubmittedFile> files = fileMapper.selectList(
                new LambdaQueryWrapper<SubmittedFile>()
                        .eq(SubmittedFile::getSubmissionId, task.getSubmissionId())
                        .eq(SubmittedFile::getIsJava, true)
                        .orderByAsc(SubmittedFile::getFilePath));

        List<Long> scopeIds = parseScope(task.getScopeJson());
        if (!scopeIds.isEmpty()) {
            files = files.stream().filter(f -> scopeIds.contains(f.getId())).toList();
        }

        List<CodeContext> contexts = new ArrayList<>();
        for (SubmittedFile file : files) {
            try {
                String content;
                if ("SNIPPET".equalsIgnoreCase(submission.getSubmitType())) {
                    content = submission.getSnippetText();
                } else {
                    Path baseDir = storageProperties.rootPath()
                            .resolve("submissions")
                            .resolve(String.valueOf(submission.getId()));
                    Path target = baseDir.resolve(file.getFilePath()).normalize();
                    if (!target.startsWith(baseDir)) {
                        continue;
                    }
                    content = FileHashUtil.readText(target);
                }
                if (content == null) {
                    continue;
                }
                contexts.add(new CodeContext(file.getId(), file.getFilePath(), content,
                        FileHashUtil.countLines(content), file.getContentHash()));
            } catch (IOException e) {
                log.warn("读取文件失败 fileId={} path={}", file.getId(), file.getFilePath());
            }
        }
        return contexts;
    }

    private List<RawIssue> runAgents(ReviewTask task, List<CodeContext> contexts) {
        List<AgentExecution> executions = agentExecutionMapper.selectList(
                new LambdaQueryWrapper<AgentExecution>()
                        .eq(AgentExecution::getTaskId, task.getId())
                        .orderByAsc(AgentExecution::getId));

        List<AgentExecution> active = executions.stream()
                .filter(e -> !"SKIPPED".equals(e.getStatus()))
                .toList();

        if ("AI".equalsIgnoreCase(task.getReviewMode())) {
            AiReviewRunner.AiRunResult result = aiReviewRunner.run(task, contexts, active, this);
            return result.issues();
        }

        List<RawIssue> all = new ArrayList<>();
        for (AgentExecution execution : active) {
            long begin = System.currentTimeMillis();
            markRunning(execution);
            try {
                Detector detector = detectorFactory.ruleDetector(execution.getAgentName());
                List<RawIssue> issues = detector.detect(contexts);
                all.addAll(issues);
                markFinished(execution, "SUCCESS", System.currentTimeMillis() - begin,
                        null, null, null, null, null);
                writeLog(task.getId(), "AGENT", "INFO", execution.getAgentName(),
                        "执行成功，产出原始问题 " + issues.size() + " 条");
            } catch (Exception e) {
                log.error("Agent 执行失败 taskId={} agent={}", task.getId(), execution.getAgentName(), e);
                markFinished(execution, "FAILED", System.currentTimeMillis() - begin,
                        null, null, "AGENT_ERROR", truncate(e.getMessage(), 1000), null);
                writeLog(task.getId(), "AGENT", "ERROR", execution.getAgentName(),
                        "执行失败：" + e.getClass().getSimpleName());
            }
        }
        return all;
    }

    private String resolveDetector(String reviewMode, String agentName) {
        return detectorFactory.ruleDetector(agentName).detectorName();
    }

    private boolean allAgentsFailed(Long taskId) {
        List<AgentExecution> executions = agentExecutionMapper.selectList(
                new LambdaQueryWrapper<AgentExecution>().eq(AgentExecution::getTaskId, taskId));
        return executions.stream().allMatch(a -> "FAILED".equals(a.getStatus()));
    }

    private String buildCoverageNote(Long taskId) {
        List<AgentExecution> failed = agentExecutionMapper.selectList(
                new LambdaQueryWrapper<AgentExecution>()
                        .eq(AgentExecution::getTaskId, taskId)
                        .eq(AgentExecution::getStatus, "FAILED"));
        if (failed.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder("本次评审未覆盖以下维度：");
        for (AgentExecution a : failed) {
            sb.append(a.getAgentName())
                    .append("（执行失败，原因：")
                    .append(a.getErrorCode() == null ? "未知" : a.getErrorCode())
                    .append("）；");
        }
        sb.append("已覆盖维度的结果完整有效。");
        return sb.toString();
    }

    private void persist(ReviewTask task, FusionService.FusionResult fused, String coverageNote,
                         int totalFiles, LocalDateTime startedAt) {
        Map<String, Long> agentExecutionIds = new HashMap<>();
        for (AgentExecution a : agentExecutionMapper.selectList(
                new LambdaQueryWrapper<AgentExecution>().eq(AgentExecution::getTaskId, task.getId()))) {
            agentExecutionIds.put(a.getAgentName(), a.getId());
        }

        LocalDateTime now = LocalDateTime.now();
        for (FusedIssue fusedIssue : fused.issues()) {
            ReviewIssue issue = new ReviewIssue();
            issue.setTaskId(task.getId());
            issue.setFilePath(fusedIssue.filePath());
            issue.setStartLine(fusedIssue.startLine());
            issue.setEndLine(fusedIssue.endLine());
            issue.setCategory(fusedIssue.category());
            issue.setSeverity(fusedIssue.severity());
            issue.setTitle(truncate(fusedIssue.title(), 200));
            issue.setDescription(fusedIssue.description());
            issue.setEvidence(fusedIssue.evidence());
            issue.setSuggestion(fusedIssue.suggestion());
            issue.setConfidence(fusedIssue.confidence() == null ? null
                    : BigDecimal.valueOf(fusedIssue.confidence()).setScale(2, RoundingMode.HALF_UP));
            issue.setStatus("OPEN");
            issue.setVerifyFlag(fusedIssue.verifyFlag());
            issue.setConflictFlag(fusedIssue.conflictFlag());
            issue.setRuleId(fusedIssue.ruleId());
            issue.setCreatedAt(now);
            issue.setUpdatedAt(now);
            issueMapper.insert(issue);

            for (FusedIssue.SourceRef source : fusedIssue.sources()) {
                Long executionId = agentExecutionIds.get(source.agentName());
                if (executionId == null) {
                    continue;
                }
                IssueAgentRelation relation = new IssueAgentRelation();
                relation.setIssueId(issue.getId());
                relation.setAgentExecutionId(executionId);
                relation.setRawIssueJson(source.rawJson());
                relation.setCreatedAt(now);
                relationMapper.insert(relation);
            }
        }

        ReportBuilder.ReportContent content = reportBuilder.build(fused.issues(),
                task.getReviewMode(), totalFiles, coverageNote);

        ReviewReport report = new ReviewReport();
        report.setTaskId(task.getId());
        report.setSummary(content.summary());
        report.setConclusion(content.conclusion());
        report.setStatisticsJson(content.statisticsJson());
        report.setCoverageNote(content.coverageNote());
        report.setContentMd(content.contentMd());
        report.setGeneratedAt(now);
        report.setCreatedAt(now);
        reportMapper.insert(report);

        ReviewTask update = new ReviewTask();
        update.setId(task.getId());
        update.setIssueCount(fused.issues().size());
        update.setTotalFiles(totalFiles);
        update.setUpdatedAt(now);
        taskMapper.updateById(update);
    }

    @Override
    public void markRunning(AgentExecution execution) {
        AgentExecution update = new AgentExecution();
        update.setId(execution.getId());
        update.setStatus("RUNNING");
        update.setStartedAt(LocalDateTime.now());
        update.setAttemptCount((execution.getAttemptCount() == null ? 0 : execution.getAttemptCount()) + 1);
        agentExecutionMapper.updateById(update);
    }

    @Override
    public void markFinished(AgentExecution execution, String status, Long durationMs,
                             Integer promptTokens, Integer completionTokens,
                             String errorCode, String errorMessage, String rawResult) {
        AgentExecution update = new AgentExecution();
        update.setId(execution.getId());
        update.setStatus(status);
        update.setDurationMs(durationMs);
        update.setPromptTokens(promptTokens);
        update.setCompletionTokens(completionTokens);
        update.setFinishedAt(LocalDateTime.now());
        update.setErrorCode(errorCode);
        update.setErrorMessage(errorMessage);
        update.setRawResult(rawResult);
        agentExecutionMapper.updateById(update);
    }

    private void updateTaskStatus(Long taskId, String status, LocalDateTime startedAt,
                                  String errorCode, String errorMessage) {
        ReviewTask update = new ReviewTask();
        update.setId(taskId);
        update.setStatus(status);
        update.setUpdatedAt(LocalDateTime.now());
        if (errorCode != null) {
            update.setErrorCode(errorCode);
            update.setErrorMessage(errorMessage);
        }
        if ("COMPLETED".equals(status) || "FAILED".equals(status)) {
            update.setFinishedAt(LocalDateTime.now());
            update.setDurationMs(Duration.between(startedAt, LocalDateTime.now()).toMillis());
        }
        if ("PREPROCESSING".equals(status)) {
            update.setStartedAt(startedAt);
        }
        taskMapper.updateById(update);
    }

    private void fail(Long taskId, String errorCode, String message, LocalDateTime startedAt) {
        updateTaskStatus(taskId, "FAILED", startedAt, errorCode, message);
        writeLog(taskId, "REPORT", "ERROR", null, message);
    }

    private void writeLog(Long taskId, String stage, String level, String agentName, String message) {
        TaskLog taskLog = new TaskLog();
        taskLog.setTaskId(taskId);
        taskLog.setStage(stage);
        taskLog.setLevel(level);
        taskLog.setAgentName(agentName);
        taskLog.setMessage(truncate(message, 1000));
        taskLog.setCreatedAt(LocalDateTime.now());
        taskLogMapper.insert(taskLog);
    }

    private List<Long> parseScope(String scopeJson) {
        if (scopeJson == null || scopeJson.isBlank()) {
            return List.of();
        }
        List<Long> ids = new ArrayList<>();
        String cleaned = scopeJson.replace("[", "").replace("]", "").trim();
        if (cleaned.isEmpty()) {
            return List.of();
        }
        for (String part : cleaned.split(",")) {
            try {
                ids.add(Long.parseLong(part.trim()));
            } catch (NumberFormatException ignored) {
                // 非法值忽略
            }
        }
        return ids;
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
