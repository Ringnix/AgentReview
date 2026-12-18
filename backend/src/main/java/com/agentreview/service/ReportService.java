package com.agentreview.service;

import com.agentreview.common.BizException;
import com.agentreview.common.ErrorCode;
import com.agentreview.common.PageResult;
import com.agentreview.dto.ReportQuery;
import com.agentreview.entity.ReviewReport;
import com.agentreview.entity.ReviewTask;
import com.agentreview.mapper.ReviewReportMapper;
import com.agentreview.mapper.ReviewTaskMapper;
import com.agentreview.vo.ReportListItemVO;
import com.agentreview.vo.ReportStatistics;
import com.agentreview.vo.ReportVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 报告服务（FR-59—FR-63、FR-65）。
 *
 * <p>报告在任务完成时由融合链路生成（阶段 4），本服务只负责查询与导出。
 */
@Service
public class ReportService {

    private static final Logger log = LoggerFactory.getLogger(ReportService.class);

    private final ReviewReportMapper reportMapper;
    private final ReviewTaskMapper taskMapper;
    private final ReviewTaskService reviewTaskService;
    private final ProjectService projectService;
    private final ObjectMapper objectMapper;

    public ReportService(ReviewReportMapper reportMapper,
                         ReviewTaskMapper taskMapper,
                         ReviewTaskService reviewTaskService,
                         ProjectService projectService,
                         ObjectMapper objectMapper) {
        this.reportMapper = reportMapper;
        this.taskMapper = taskMapper;
        this.reviewTaskService = reviewTaskService;
        this.projectService = projectService;
        this.objectMapper = objectMapper;
    }

    public ReportVO detail(Long userId, Long taskId) {
        ReviewTask task = reviewTaskService.requireOwned(userId, taskId);
        ReviewReport report = requireReport(taskId);
        return new ReportVO(taskId, task.getReviewMode(), report.getConclusion(),
                report.getSummary(), report.getCoverageNote(),
                parseStatistics(report.getStatisticsJson()), report.getGeneratedAt());
    }

    public PageResult<ReportListItemVO> list(Long userId, ReportQuery query) {
        if (query.getFrom() != null && query.getTo() != null && query.getFrom().isAfter(query.getTo())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "起始日期不能晚于结束日期");
        }

        LambdaQueryWrapper<ReviewReport> wrapper = new LambdaQueryWrapper<ReviewReport>()
                .inSql(ReviewReport::getTaskId, ownedTaskSubquery(userId, query))
                .orderByDesc(ReviewReport::getGeneratedAt)
                .orderByDesc(ReviewReport::getId);
        if (query.getKeyword() != null && !query.getKeyword().isBlank()) {
            wrapper.apply("""
                    (LOCATE(LOWER({0}), LOWER(review_report.summary)) > 0
                      OR EXISTS (
                        SELECT 1 FROM review_task task
                        JOIN code_project project ON project.id = task.project_id
                        WHERE task.id = review_report.task_id AND project.user_id = task.created_by
                          AND (
                            LOCATE(LOWER({0}), LOWER(project.name)) > 0
                            OR LOCATE(LOWER({0}), LOWER(project.description)) > 0
                            OR LOCATE(LOWER({0}), LOWER(project.branch)) > 0
                            OR EXISTS (
                              SELECT 1 FROM submitted_file source_file
                              WHERE source_file.submission_id = task.submission_id
                                AND LOCATE(LOWER({0}), LOWER(source_file.file_path)) > 0
                            )
                          )
                      ))
                    """, query.getKeyword().strip());
        }
        if (query.getFrom() != null) {
            wrapper.ge(ReviewReport::getGeneratedAt, query.getFrom().atStartOfDay());
        }
        if (query.getTo() != null) {
            wrapper.le(ReviewReport::getGeneratedAt, query.getTo().atTime(LocalTime.MAX));
        }

        Page<ReviewReport> page = new Page<>(query.getCurrent(), query.getPageSize());
        Page<ReviewReport> result = reportMapper.selectPage(page, wrapper);
        List<ReviewReport> records = result.getRecords();
        if (records.isEmpty()) {
            return PageResult.of(result.getTotal(), query.getCurrent(), query.getPageSize(), List.of());
        }

        List<Long> taskIds = records.stream().map(ReviewReport::getTaskId).distinct().toList();
        Map<Long, ReviewTask> tasks = taskMapper.selectList(
                        new LambdaQueryWrapper<ReviewTask>().in(ReviewTask::getId, taskIds))
                .stream()
                .collect(java.util.stream.Collectors.toMap(ReviewTask::getId, t -> t, (a, b) -> a));
        Map<Long, String> projectNames = projectService.namesByIds(tasks.values().stream()
                .map(ReviewTask::getProjectId).distinct().toList());

        List<ReportListItemVO> vos = records.stream()
                .map(r -> {
                    ReviewTask task = tasks.get(r.getTaskId());
                    return new ReportListItemVO(r.getId(), r.getTaskId(),
                            task == null ? null : task.getProjectId(),
                            task == null ? "" : projectNames.getOrDefault(task.getProjectId(), ""),
                            task == null ? null : task.getReviewMode(),
                            r.getConclusion(), r.getSummary(),
                            task == null ? null : task.getIssueCount(), r.getGeneratedAt());
                })
                .toList();
        return PageResult.of(result.getTotal(), query.getCurrent(), query.getPageSize(), vos);
    }

    /**
     * 导出 Markdown 报告全文。
     *
     * @param format 导出格式，仅支持 {@code md}
     * @return 报告 Markdown 字节内容
     */
    public byte[] export(Long userId, Long taskId, String format) {
        reviewTaskService.requireOwned(userId, taskId);

        String normalized = format == null || format.isBlank() ? "md" : format.trim().toLowerCase();
        if ("pdf".equals(normalized)) {
            throw new BizException(ErrorCode.INTERNAL_ERROR,
                    "PDF 导出尚未实现，请使用 format=md 导出 Markdown 报告");
        }
        if (!"md".equals(normalized)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "导出格式只能是 md 或 pdf");
        }

        ReviewReport report = requireReport(taskId);
        String content = report.getContentMd();
        if (content == null || content.isBlank()) {
            throw new BizException(ErrorCode.REPORT_NOT_FOUND, "报告内容为空");
        }
        return content.getBytes(StandardCharsets.UTF_8);
    }

    private ReviewReport requireReport(Long taskId) {
        ReviewReport report = reportMapper.selectOne(
                new LambdaQueryWrapper<ReviewReport>().eq(ReviewReport::getTaskId, taskId));
        if (report == null) {
            throw new BizException(ErrorCode.REPORT_NOT_FOUND, "任务未完成或报告未生成");
        }
        return report;
    }

    private ReportStatistics parseStatistics(String statisticsJson) {
        if (statisticsJson == null || statisticsJson.isBlank()) {
            return new ReportStatistics(0, Map.of(), Map.of(), Map.of(), Map.of(), null, null);
        }
        try {
            return objectMapper.readValue(statisticsJson, ReportStatistics.class);
        } catch (Exception e) {
            log.warn("报告统计解析失败，返回空统计", e);
            return new ReportStatistics(0, Map.of(), Map.of(), Map.of(), Map.of(), null, null);
        }
    }

    /**
     * 构造"当前用户的任务"子查询。
     *
     * <p>参数均为 Long 类型，不存在注入风险；不使用字符串拼接用户输入。
     */
    private String ownedTaskSubquery(Long userId, ReportQuery query) {
        StringBuilder sql = new StringBuilder("SELECT id FROM review_task WHERE created_by = ")
                .append(Objects.requireNonNull(userId));
        if (query.getProjectId() != null) {
            sql.append(" AND project_id = ").append(query.getProjectId());
        }
        if (query.getTaskId() != null) {
            sql.append(" AND id = ").append(query.getTaskId());
        }
        return sql.toString();
    }
}
