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
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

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
public class ReviewTaskExecutor {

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
    private final com.agentreview.mapper.CodeProjectMapper projectMapper;
    private final com.agentreview.config.StorageProperties storageProperties;
    private final Executor taskExecutor;
    private final TransactionTemplate transaction;
    private final ObjectMapper objectMapper;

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
                              ReportBuilder reportBuilder, com.agentreview.mapper.CodeProjectMapper projectMapper,
                              com.agentreview.config.StorageProperties storageProperties,
                              @Qualifier(AsyncConfig.TASK_POOL) Executor taskExecutor,
                              PlatformTransactionManager transactionManager, ObjectMapper objectMapper) {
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
        this.projectMapper = projectMapper;
        this.storageProperties = storageProperties;
        this.taskExecutor = taskExecutor;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.objectMapper = objectMapper;
    }

    /** 异步提交任务执行。 */
    public void submit(Long taskId) {
        try {
            taskExecutor.execute(() -> execute(taskId));
        } catch (RejectedExecutionException e) {
            transaction.executeWithoutResult(status -> {
                ReviewTask pending = taskMapper.lockById(taskId);
                if (pending != null && "PENDING".equals(pending.getStatus())) {
                    failCurrentRun(taskId, "TASK_QUEUE_FULL", "评审队列已满，请稍后重试", LocalDateTime.now());
                }
            });
        }
    }

    /** 同步执行任务。测试可直接调用。 */
    public void execute(Long taskId) {
        LocalDateTime startedAt = LocalDateTime.now();
        ReviewTask task = transaction.execute(status -> {
            ReviewTask pending = taskMapper.lockById(taskId);
            if (pending == null || !"PENDING".equals(pending.getStatus())) {
                return null;
            }
            updateTaskStatus(taskId, "PREPROCESSING", startedAt, null, null);
            return pending;
        });
        if (task == null) {
            return;
        }
        boolean aggregating = false;
        try {
            CodeSubmission submission = submissionMapper.selectById(task.getSubmissionId());
            List<SubmittedFile> files = fileMapper.selectList(new LambdaQueryWrapper<SubmittedFile>()
                    .eq(SubmittedFile::getSubmissionId, task.getSubmissionId())
                    .orderByAsc(SubmittedFile::getFilePath));
            List<CodeContext> contexts = loadContexts(task, submission, files);
            int targetCount = (int) contexts.stream().filter(CodeContext::target).count();
            if (targetCount == 0) {
                fail(task, "NO_REVIEWABLE_FILE", "提交范围内没有可读取的评审目标", startedAt);
                return;
            }
            writeLog(taskId, "PREPROCESS", "INFO", null,
                    "预处理完成，可分析源文件 " + targetCount + " 个");

            changeStage(task, "REVIEWING", startedAt);
            List<RawIssue> rawIssues = runAgents(task, contexts, projectName(task));

            if (rawIssues.isEmpty() && allAgentsFailed(taskId)) {
                fail(task, "ALL_AGENTS_FAILED", agentFailureMessage(taskId), startedAt);
                return;
            }

            aggregating = true;
            changeStage(task, "AGGREGATING", startedAt);
            Map<String, CodeContext> ctxMap = FusionService.indexContexts(contexts);
            FusionService.FusionResult fused = fusionService.fuse(rawIssues, ctxMap);

            String coverageNote = buildCoverageNote(taskId);
            List<AgentExecution> reportAgents = reportExecutions(taskId);
            boolean directReviewSucceeded = reportAgents.stream().anyMatch(agent ->
                    !DetectorFactory.PROJECT_AGENT.equals(agent.getAgentName()) && "SUCCESS".equals(agent.getStatus()));
            int reviewedFiles = directReviewSucceeded ? targetCount : 0;
            withCurrentRun(task, () -> {
                persist(task, fused, coverageNote, reviewedFiles, contexts, files, reportAgents);
                updateTaskStatus(taskId, "COMPLETED", startedAt, null, null);
                writeLog(taskId, "REPORT", "INFO", null,
                        "任务完成，融合后问题 " + fused.issues().size() + " 个，合并 "
                                + fused.mergedCount() + " 条，冲突 " + fused.conflictCount() + " 组");
            });
        } catch (TaskCancelledException e) {
            log.debug("结束已取消的任务 taskId={}", taskId);
        } catch (com.agentreview.common.BizException e) {
            log.error("任务执行业务异常 taskId={} code={} msg={}",
                    taskId, e.getErrorCode().getCode(), e.getMessage());
            fail(task, e.getErrorCode().name(), e.getMessage(), startedAt);
        } catch (Exception e) {
            log.error("任务执行异常 taskId={}", taskId, e);
            fail(task, aggregating ? "AGGREGATION_ERROR" : "INTERNAL_ERROR",
                    aggregating ? "评审结果汇总失败，可重新汇总或查看执行日志。" : "任务处理失败，请查看执行日志。", startedAt);
        }
    }

    private List<CodeContext> loadContexts(ReviewTask task, CodeSubmission submission, List<SubmittedFile> files) {
        if (submission == null) {
            return List.of();
        }

        Set<Long> scopeIds = new HashSet<>(parseScope(task.getScopeJson()));
        boolean ai = "AI".equals(task.getReviewMode());
        boolean project = ai && task.getEnabledAgents() != null && java.util.Arrays.asList(task.getEnabledAgents().split(","))
                .contains(DetectorFactory.PROJECT_AGENT);
        var ruleAdapters = detectorFactory.ruleAdapters();

        List<CodeContext> contexts = new ArrayList<>();
        for (SubmittedFile file : files) {
            boolean inScope = scopeIds.isEmpty() ? file.canReview()
                    : scopeIds.contains(file.getId()) && file.selectable();
            boolean target = inScope && (ai || ruleAdapters.containsKey(file.languageId()));
            if (!target && !(project && file.isProjectContext())) continue;
            try {
                String content;
                if ("SNIPPET".equalsIgnoreCase(submission.getSubmitType())) {
                    content = submission.getSnippetText();
                } else {
                    Path baseDir = storageProperties.rootPath()
                            .resolve("submissions")
                            .resolve(String.valueOf(submission.getId()));
                    Path filePath = baseDir.resolve(file.getFilePath()).normalize();
                    if (!filePath.startsWith(baseDir)) {
                        continue;
                    }
                    content = FileHashUtil.readText(filePath);
                }
                if (content == null) {
                    continue;
                }
                contexts.add(new CodeContext(file.getId(), file.getFilePath(), content,
                        FileHashUtil.countLines(content), file.getContentHash(), file.languageId(), file.kind(), target));
            } catch (IOException e) {
                log.warn("读取文件失败 fileId={} path={}", file.getId(), file.getFilePath());
            }
        }
        return contexts;
    }

    private List<RawIssue> runAgents(ReviewTask task, List<CodeContext> contexts, String projectName) throws IOException {
        List<AgentExecution> executions = agentExecutionMapper.selectList(
                new LambdaQueryWrapper<AgentExecution>()
                        .eq(AgentExecution::getTaskId, task.getId())
                        .orderByAsc(AgentExecution::getId));

        List<AgentExecution> active = executions.stream()
                .filter(e -> "PENDING".equals(e.getStatus()))
                .toList();
        AgentWriter writer = new AgentWriter(task);
        List<RawIssue> all = new ArrayList<>();
        for (AgentExecution execution : executions) {
            if ("SUCCESS".equals(execution.getStatus())) {
                all.addAll(readPreviousIssues(execution, contexts));
            }
        }

        if ("AI".equalsIgnoreCase(task.getReviewMode())) {
            if (!active.isEmpty()) {
                all.addAll(aiReviewRunner.run(task, contexts, active, writer,
                        () -> !isCurrentRun(task, taskMapper.selectById(task.getId())), projectName, all).issues());
            }
            return all;
        }

        for (AgentExecution execution : active) {
            long begin = System.currentTimeMillis();
            writer.markRunning(execution);
            try {
                List<RawIssue> issues = detectRules(execution.getAgentName(), contexts);
                writer.markFinished(execution, "SUCCESS", System.currentTimeMillis() - begin,
                        null, null, null, null, objectMapper.writeValueAsString(issues));
                all.addAll(issues);
                writeLog(task.getId(), "AGENT", "INFO", execution.getAgentName(),
                        "执行成功，产出原始问题 " + issues.size() + " 条");
            } catch (TaskCancelledException e) {
                throw e;
            } catch (Exception e) {
                log.error("Agent 执行失败 taskId={} agent={}", task.getId(), execution.getAgentName(), e);
                writer.markFinished(execution, "FAILED", System.currentTimeMillis() - begin,
                        null, null, "AGENT_ERROR", truncate(e.getMessage(), 1000), null);
                writeLog(task.getId(), "AGENT", "ERROR", execution.getAgentName(),
                        "执行失败：" + e.getClass().getSimpleName());
            }
        }
        return all;
    }

    private List<RawIssue> readPreviousIssues(AgentExecution execution, List<CodeContext> contexts)
            throws IOException {
        if ("LLM".equals(execution.getDetectorType())) {
            return aiReviewRunner.parsePreviousIssues(execution);
        }
        // 阶段 5 及更早的规则模式没有保存检测器原始输出。
        if (execution.getRawResult() == null) {
            return detectRules(execution.getAgentName(), contexts);
        }
        return objectMapper.readValue(execution.getRawResult(), new TypeReference<List<RawIssue>>() {});
    }

    private List<RawIssue> detectRules(String agentName, List<CodeContext> contexts) throws IOException {
        List<RawIssue> issues = new ArrayList<>();
        for (var adapter : detectorFactory.ruleAdapters().entrySet()) {
            var matching = contexts.stream().filter(c -> adapter.getKey().equals(c.language())).toList();
            if (!matching.isEmpty()) issues.addAll(adapter.getValue().apply(agentName).detect(matching));
        }
        return issues;
    }

    private String projectName(ReviewTask task) {
        var project = projectMapper.selectById(task.getProjectId());
        return project == null ? "" : project.getName();
    }

    private List<AgentExecution> reportExecutions(Long taskId) {
        return agentExecutionMapper.selectList(new LambdaQueryWrapper<AgentExecution>()
                .eq(AgentExecution::getTaskId, taskId).orderByAsc(AgentExecution::getId));
    }

    private String agentFailureMessage(Long taskId) {
        var reasons = agentExecutionMapper.selectList(new LambdaQueryWrapper<AgentExecution>()
                        .eq(AgentExecution::getTaskId, taskId)).stream()
                .map(AgentExecution::getErrorMessage).filter(message -> message != null && !message.isBlank())
                .distinct().limit(3).toList();
        return reasons.isEmpty() ? "所有评审维度均未完成，请查看执行日志。"
                : "所有评审维度均未完成：" + truncate(String.join("；", reasons), 240);
    }

    private boolean allAgentsFailed(Long taskId) {
        List<AgentExecution> executions = agentExecutionMapper.selectList(
                new LambdaQueryWrapper<AgentExecution>().eq(AgentExecution::getTaskId, taskId));
        return executions.stream().noneMatch(a -> "SUCCESS".equals(a.getStatus()));
    }

    private String buildCoverageNote(Long taskId) {
        List<AgentExecution> failed = agentExecutionMapper.selectList(
                new LambdaQueryWrapper<AgentExecution>()
                        .eq(AgentExecution::getTaskId, taskId)
                        .in(AgentExecution::getStatus, "FAILED", "SKIPPED"));
        if (failed.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder("本次评审未覆盖以下维度：");
        for (AgentExecution a : failed) {
            sb.append(a.getAgentName())
                    .append("（未完成，原因：")
                    .append(a.getErrorCode() == null ? "未知" : a.getErrorCode())
                    .append("）；");
        }
        sb.append("已覆盖维度的结果完整有效。");
        return sb.toString();
    }

    private void persist(ReviewTask task, FusionService.FusionResult fused, String coverageNote,
                         int totalFiles, List<CodeContext> contexts, List<SubmittedFile> files,
                         List<AgentExecution> executions) {
        Map<List<Object>, ReviewIssue> previous = new HashMap<>();
        if (task.getRunVersion() > 0) {
            for (ReviewIssue issue : issueMapper.selectList(new LambdaQueryWrapper<ReviewIssue>()
                    .eq(ReviewIssue::getTaskId, task.getId()))) {
                previous.put(List.of(issue.getFilePath(), issue.getStartLine(),
                        issue.getCategory(), issue.getTitle()), issue);
            }
            relationMapper.delete(new LambdaQueryWrapper<IssueAgentRelation>()
                    .inSql(IssueAgentRelation::getIssueId,
                            "SELECT id FROM review_issue WHERE task_id = " + task.getId()));
            issueMapper.delete(new LambdaQueryWrapper<ReviewIssue>().eq(ReviewIssue::getTaskId, task.getId()));
            reportMapper.delete(new LambdaQueryWrapper<ReviewReport>().eq(ReviewReport::getTaskId, task.getId()));
        }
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
            ReviewIssue original = previous.get(List.of(issue.getFilePath(), issue.getStartLine(),
                    issue.getCategory(), issue.getTitle()));
            issue.setStatus(original == null ? "OPEN" : original.getStatus());
            if (original != null) {
                issue.setStatusUpdatedBy(original.getStatusUpdatedBy());
                issue.setStatusUpdatedAt(original.getStatusUpdatedAt());
            }
            issue.setVerifyFlag(fusedIssue.verifyFlag());
            issue.setConflictFlag(fusedIssue.conflictFlag());
            issue.setRuleId(fusedIssue.ruleId());
            issue.setCreatedAt(now);
            issue.setUpdatedAt(now);
            issueMapper.insert(issue);

            Set<Long> linkedExecutions = new HashSet<>();
            for (FusedIssue.SourceRef source : fusedIssue.sources()) {
                Long executionId = agentExecutionIds.get(source.agentName());
                if (executionId == null || !linkedExecutions.add(executionId)) {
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
                task.getReviewMode(), totalFiles, coverageNote, projectName(task), contexts, files,
                executions);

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

    private void markRunning(AgentExecution execution) {
        AgentExecution update = new AgentExecution();
        update.setId(execution.getId());
        update.setStatus("RUNNING");
        update.setStartedAt(LocalDateTime.now());
        update.setAttemptCount((execution.getAttemptCount() == null ? 0 : execution.getAttemptCount()) + 1);
        agentExecutionMapper.updateById(update);
    }

    private void markFinished(AgentExecution execution, String status, Long durationMs,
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
            update.setErrorMessage(truncate(errorMessage, 1000));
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

    private void fail(ReviewTask task, String errorCode, String message, LocalDateTime startedAt) {
        try {
            withCurrentRun(task, () -> failCurrentRun(task.getId(), errorCode, message, startedAt));
        } catch (TaskCancelledException ignored) {
            // 取消或后续重试已接管状态。
        }
    }

    private void failCurrentRun(Long taskId, String errorCode, String message, LocalDateTime startedAt) {
        updateTaskStatus(taskId, "FAILED", startedAt, errorCode, message);
        agentExecutionMapper.update(null, new LambdaUpdateWrapper<AgentExecution>()
                .eq(AgentExecution::getTaskId, taskId)
                .in(AgentExecution::getStatus, "PENDING", "RUNNING")
                .set(AgentExecution::getStatus, "FAILED")
                .set(AgentExecution::getErrorCode, errorCode)
                .set(AgentExecution::getErrorMessage, truncate(message, 1000))
                .set(AgentExecution::getFinishedAt, LocalDateTime.now()));
        writeLog(taskId, "REPORT", "ERROR", null, message);
    }

    private void changeStage(ReviewTask task, String stage, LocalDateTime startedAt) {
        withCurrentRun(task, () -> updateTaskStatus(task.getId(), stage, startedAt, null, null));
    }

    private boolean isCurrentRun(ReviewTask task, ReviewTask current) {
        return current != null && !"CANCELLED".equals(current.getStatus())
                && task.getRunVersion().equals(current.getRunVersion());
    }

    private void withCurrentRun(ReviewTask task, Runnable action) {
        transaction.executeWithoutResult(status -> {
            if (!isCurrentRun(task, taskMapper.lockById(task.getId()))) {
                throw new TaskCancelledException(task.getId());
            }
            action.run();
        });
    }

    private final class AgentWriter implements AiReviewRunner.AgentStatusWriter {
        private final ReviewTask task;

        private AgentWriter(ReviewTask task) {
            this.task = task;
        }

        @Override
        public void markRunning(AgentExecution execution) {
            withCurrentRun(task, () -> ReviewTaskExecutor.this.markRunning(execution));
        }

        @Override
        public void markFinished(AgentExecution execution, String status, Long durationMs,
                                 Integer promptTokens, Integer completionTokens,
                                 String errorCode, String errorMessage, String rawResult) {
            withCurrentRun(task, () -> ReviewTaskExecutor.this.markFinished(execution, status, durationMs,
                    promptTokens, completionTokens, errorCode, errorMessage, rawResult));
        }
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
