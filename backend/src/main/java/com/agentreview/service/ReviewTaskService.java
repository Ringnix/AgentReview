package com.agentreview.service;

import com.agentreview.common.BizException;
import com.agentreview.common.ErrorCode;
import com.agentreview.common.PageResult;
import com.agentreview.dto.CreateTaskRequest;
import com.agentreview.dto.PageQuery;
import com.agentreview.dto.TaskQuery;
import com.agentreview.entity.AgentExecution;
import com.agentreview.entity.CodeSubmission;
import com.agentreview.entity.ReviewTask;
import com.agentreview.entity.SubmittedFile;
import com.agentreview.entity.TaskLog;
import com.agentreview.mapper.AgentExecutionMapper;
import com.agentreview.mapper.ReviewTaskMapper;
import com.agentreview.mapper.SubmittedFileMapper;
import com.agentreview.mapper.TaskLogMapper;
import com.agentreview.vo.AgentStatusVO;
import com.agentreview.vo.CreateTaskVO;
import com.agentreview.vo.TaskDetailVO;
import com.agentreview.vo.TaskLogVO;
import com.agentreview.vo.TaskProgressVO;
import com.agentreview.vo.TaskVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 评审任务服务。
 *
 * <p>阶段 3 范围：任务创建、查询、进度与日志。检测执行在阶段 4 实现，
 * 本阶段任务创建后保持 PENDING，不触发实际评审。
 */
@Service
public class ReviewTaskService {

    private static final Logger log = LoggerFactory.getLogger(ReviewTaskService.class);

    /** 四个专业 Agent，按固定顺序。 */
    public static final List<String> DEFAULT_AGENTS =
            List.of("BugAgent", "SecurityAgent", "PerformanceAgent", "QualityAgent");

    private static final Set<String> ALLOWED_AGENTS = Set.copyOf(DEFAULT_AGENTS);
    private static final List<String> DEFAULT_SEVERITIES =
            List.of("CRITICAL", "HIGH", "MEDIUM", "LOW", "INFO");

    private final ReviewTaskMapper taskMapper;
    private final AgentExecutionMapper agentExecutionMapper;
    private final TaskLogMapper taskLogMapper;
    private final SubmittedFileMapper fileMapper;
    private final ProjectService projectService;
    private final SubmissionService submissionService;
    private final SysConfigService sysConfigService;
    private final ObjectMapper objectMapper;
    private final com.agentreview.task.ReviewTaskExecutor taskExecutor;
    private final com.agentreview.config.TaskProperties taskProperties;

    public ReviewTaskService(ReviewTaskMapper taskMapper,
                             AgentExecutionMapper agentExecutionMapper,
                             TaskLogMapper taskLogMapper,
                             SubmittedFileMapper fileMapper,
                             ProjectService projectService,
                             SubmissionService submissionService,
                             SysConfigService sysConfigService,
                             ObjectMapper objectMapper,
                             com.agentreview.task.ReviewTaskExecutor taskExecutor,
                             com.agentreview.config.TaskProperties taskProperties) {
        this.taskMapper = taskMapper;
        this.agentExecutionMapper = agentExecutionMapper;
        this.taskLogMapper = taskLogMapper;
        this.fileMapper = fileMapper;
        this.projectService = projectService;
        this.submissionService = submissionService;
        this.sysConfigService = sysConfigService;
        this.objectMapper = objectMapper;
        this.taskExecutor = taskExecutor;
        this.taskProperties = taskProperties;
    }

    @Transactional(rollbackFor = Exception.class)
    public CreateTaskVO create(Long userId, CreateTaskRequest request) {
        projectService.requireOwned(userId, request.projectId());
        CodeSubmission submission = submissionService.requireOwned(userId, request.submissionId());
        if (!"READY".equalsIgnoreCase(submission.getStatus())) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "代码提交尚未就绪，无法发起评审");
        }

        String reviewMode = resolveReviewMode(request.reviewMode());
        List<String> agents = resolveAgents(request.enabledAgents());
        String scopeType = resolveScopeType(request.scopeType());
        List<Long> scopeFileIds = resolveScopeFiles(request.scopeFileIds(), scopeType, submission.getId());

        ReviewTask task = new ReviewTask();
        task.setProjectId(request.projectId());
        task.setSubmissionId(request.submissionId());
        task.setCreatedBy(userId);
        task.setReviewMode(reviewMode);
        task.setScopeType(scopeType);
        task.setScopeJson(toJson(scopeFileIds));
        task.setEnabledAgents(String.join(",", agents));
        task.setSeverityFilter(String.join(",",
                request.severityFilter() == null || request.severityFilter().isEmpty()
                        ? DEFAULT_SEVERITIES : request.severityFilter()));
        task.setStatus("PENDING");
        task.setTotalFiles(scopeFileIds.isEmpty() ? submission.getJavaFileCount() : scopeFileIds.size());
        task.setIssueCount(0);
        task.setCreatedAt(LocalDateTime.now());
        task.setUpdatedAt(LocalDateTime.now());
        taskMapper.insert(task);

        for (String agentName : agents) {
            AgentExecution execution = new AgentExecution();
            execution.setTaskId(task.getId());
            execution.setAgentName(agentName);
            execution.setAgentType("SPECIALIST");
            execution.setDetectorType(detectorTypeFor(reviewMode, agentName));
            execution.setStatus("PENDING");
            execution.setAttemptCount(0);
            execution.setCreatedAt(LocalDateTime.now());
            agentExecutionMapper.insert(execution);
        }

        writeLog(task.getId(), "DISPATCH", "INFO", null,
                "任务已创建，模式=" + reviewMode + "，启用 Agent=" + String.join(",", agents));

        // 异步提交执行，立即返回 taskId（NFR-02）；测试中关闭以获得确定性
        if (taskProperties.autoSubmit()) {
            taskExecutor.submit(task.getId());
        }

        return new CreateTaskVO(task.getId(), task.getStatus(), reviewMode, agents, task.getCreatedAt());
    }

    public PageResult<TaskVO> list(Long userId, TaskQuery query) {
        LambdaQueryWrapper<ReviewTask> wrapper = new LambdaQueryWrapper<ReviewTask>()
                .eq(ReviewTask::getCreatedBy, userId)
                .orderByDesc(ReviewTask::getCreatedAt)
                .orderByDesc(ReviewTask::getId);
        if (query.getProjectId() != null) {
            wrapper.eq(ReviewTask::getProjectId, query.getProjectId());
        }
        if (query.getStatus() != null && !query.getStatus().isBlank()) {
            wrapper.eq(ReviewTask::getStatus, query.getStatus());
        }
        if (query.getReviewMode() != null && !query.getReviewMode().isBlank()) {
            wrapper.eq(ReviewTask::getReviewMode, query.getReviewMode());
        }

        Page<ReviewTask> page = new Page<>(query.getCurrent(), query.getPageSize());
        Page<ReviewTask> result = taskMapper.selectPage(page, wrapper);

        List<Long> projectIds = result.getRecords().stream().map(ReviewTask::getProjectId).distinct().toList();
        Map<Long, String> projectNames = projectService.namesByIds(projectIds);

        List<TaskVO> vos = result.getRecords().stream()
                .map(t -> new TaskVO(t.getId(), t.getProjectId(),
                        projectNames.getOrDefault(t.getProjectId(), ""),
                        t.getReviewMode(), t.getStatus(), t.getIssueCount(), t.getDurationMs(),
                        t.getCreatedAt(), t.getFinishedAt()))
                .toList();

        return PageResult.of(result.getTotal(), query.getCurrent(), query.getPageSize(), vos);
    }

    public TaskDetailVO detail(Long userId, Long taskId) {
        ReviewTask task = requireOwned(userId, taskId);
        List<AgentStatusVO> agents = agentStatuses(taskId);
        return new TaskDetailVO(task.getId(), task.getProjectId(), task.getSubmissionId(),
                task.getReviewMode(), task.getStatus(), task.getScopeType(),
                splitAgents(task.getEnabledAgents()), task.getTotalFiles(), task.getIssueCount(),
                task.getErrorCode(), task.getErrorMessage(), task.getStartedAt(), task.getFinishedAt(),
                task.getDurationMs(), task.getCreatedAt(), agents, null);
    }

    public TaskProgressVO progress(Long userId, Long taskId) {
        ReviewTask task = requireOwned(userId, taskId);
        List<AgentStatusVO> agents = agentStatuses(taskId);
        int total = agents.size();
        int finished = (int) agents.stream()
                .filter(a -> Set.of("SUCCESS", "FAILED", "SKIPPED").contains(a.status()))
                .count();
        int percent = total == 0 ? 0 : (int) Math.round(finished * 100.0 / total);
        return new TaskProgressVO(task.getId(), task.getStatus(), stageOf(task.getStatus()),
                percent, agents);
    }

    public List<AgentStatusVO> agents(Long userId, Long taskId) {
        requireOwned(userId, taskId);
        return agentStatuses(taskId);
    }

    public PageResult<TaskLogVO> logs(Long userId, Long taskId, PageQuery query) {
        requireOwned(userId, taskId);
        Page<TaskLog> page = new Page<>(query.getCurrent(), query.getPageSize());
        Page<TaskLog> result = taskLogMapper.selectPage(page,
                new LambdaQueryWrapper<TaskLog>()
                        .eq(TaskLog::getTaskId, taskId)
                        .orderByAsc(TaskLog::getCreatedAt)
                        .orderByAsc(TaskLog::getId));
        List<TaskLogVO> vos = result.getRecords().stream()
                .map(l -> new TaskLogVO(l.getStage(), l.getLevel(), l.getAgentName(),
                        l.getMessage(), l.getCreatedAt()))
                .toList();
        return PageResult.of(result.getTotal(), query.getCurrent(), query.getPageSize(), vos);
    }

    /** 校验任务归属。任务不存在时同样返回无权限。 */
    public ReviewTask requireOwned(Long userId, Long taskId) {
        ReviewTask task = taskMapper.selectById(taskId);
        if (task == null || !task.getCreatedBy().equals(userId)) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        return task;
    }

    private String resolveReviewMode(String requested) {
        String mode = (requested == null || requested.isBlank())
                ? sysConfigService.defaultReviewMode() : requested.toUpperCase();
        if (!Set.of("RULE", "AI").contains(mode)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "评审模式只能是 RULE 或 AI");
        }
        if ("AI".equals(mode) && !sysConfigService.aiModeAvailable()) {
            throw new BizException(ErrorCode.MODE_UNAVAILABLE,
                    sysConfigService.aiModeUnavailableReason());
        }
        return mode;
    }

    private List<String> resolveAgents(List<String> requested) {
        if (requested == null) {
            return DEFAULT_AGENTS;
        }
        if (requested.isEmpty()) {
            throw new BizException(ErrorCode.NO_AGENT_SELECTED);
        }
        List<String> normalized = new ArrayList<>();
        for (String name : requested) {
            if (!ALLOWED_AGENTS.contains(name)) {
                throw new BizException(ErrorCode.PARAM_INVALID, "未知的 Agent：" + name);
            }
            if (!normalized.contains(name)) {
                normalized.add(name);
            }
        }
        // 保持固定顺序，便于展示与比对
        return DEFAULT_AGENTS.stream().filter(normalized::contains).toList();
    }

    private String resolveScopeType(String requested) {
        if (requested == null || requested.isBlank()) {
            return "ALL";
        }
        String scope = requested.toUpperCase();
        if (!Set.of("ALL", "FILES", "SNIPPET").contains(scope)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "评审范围只能是 ALL、FILES 或 SNIPPET");
        }
        return scope;
    }

    private List<Long> resolveScopeFiles(List<Long> scopeFileIds, String scopeType, Long submissionId) {
        if (!"FILES".equals(scopeType)) {
            return List.of();
        }
        if (scopeFileIds == null || scopeFileIds.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "指定文件评审时必须提供文件列表");
        }
        List<SubmittedFile> files = fileMapper.selectList(
                new LambdaQueryWrapper<SubmittedFile>()
                        .eq(SubmittedFile::getSubmissionId, submissionId)
                        .in(SubmittedFile::getId, scopeFileIds));
        if (files.size() != scopeFileIds.size()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "存在不属于本次提交的文件");
        }
        return scopeFileIds;
    }

    private String detectorTypeFor(String reviewMode, String agentName) {
        if ("AI".equals(reviewMode)) {
            return "LLM";
        }
        return "QualityAgent".equals(agentName) ? "CHECKSTYLE" : "PMD";
    }

    private List<AgentStatusVO> agentStatuses(Long taskId) {
        return agentExecutionMapper.selectList(
                        new LambdaQueryWrapper<AgentExecution>()
                                .eq(AgentExecution::getTaskId, taskId)
                                .orderByAsc(AgentExecution::getId))
                .stream()
                .map(a -> new AgentStatusVO(a.getAgentName(), a.getAgentType(), a.getDetectorType(),
                        a.getStatus(), a.getAttemptCount(), a.getDurationMs(), a.getErrorCode(),
                        a.getErrorMessage()))
                .toList();
    }

    private String stageOf(String status) {
        return switch (status) {
            case "PENDING" -> "WAITING";
            case "PREPROCESSING" -> "PREPROCESS";
            case "REVIEWING" -> "AGENT";
            case "AGGREGATING" -> "FUSE";
            case "COMPLETED", "FAILED", "CANCELLED" -> "DONE";
            default -> "UNKNOWN";
        };
    }

    private List<String> splitAgents(String enabledAgents) {
        if (enabledAgents == null || enabledAgents.isBlank()) {
            return List.of();
        }
        return Arrays.stream(enabledAgents.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    private void writeLog(Long taskId, String stage, String level, String agentName, String message) {
        TaskLog taskLog = new TaskLog();
        taskLog.setTaskId(taskId);
        taskLog.setStage(stage);
        taskLog.setLevel(level);
        taskLog.setAgentName(agentName);
        taskLog.setMessage(message);
        taskLog.setCreatedAt(LocalDateTime.now());
        taskLogMapper.insert(taskLog);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            log.warn("序列化失败，使用空数组", e);
            return "[]";
        }
    }
}
