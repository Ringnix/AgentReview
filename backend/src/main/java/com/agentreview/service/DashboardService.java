package com.agentreview.service;

import com.agentreview.common.BizException;
import com.agentreview.common.ErrorCode;
import com.agentreview.entity.ReviewTask;
import com.agentreview.mapper.DashboardMapper;
import com.agentreview.mapper.ReviewTaskMapper;
import com.agentreview.vo.DashboardAgentStatsVO;
import com.agentreview.vo.DashboardIssueStatsVO;
import com.agentreview.vo.DashboardSummaryVO;
import com.agentreview.vo.DashboardTaskStatsVO;
import com.agentreview.vo.DashboardTrendPointVO;
import com.agentreview.vo.TaskVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 统计服务（FR-67—FR-71）。
 *
 * <p>所有统计只覆盖当前用户的数据；聚合在数据库侧完成。
 */
@Service
public class DashboardService {

    private static final int DEFAULT_TREND_DAYS = 30;
    private static final int MAX_TREND_DAYS = 365;
    private static final int RECENT_TASK_LIMIT = 5;

    private static final List<String> SEVERITIES =
            List.of("CRITICAL", "HIGH", "MEDIUM", "LOW", "INFO");
    private static final List<String> CATEGORIES =
            List.of("BUG", "SECURITY", "PERFORMANCE", "QUALITY");
    private static final List<String> ISSUE_STATUSES =
            List.of("OPEN", "CONFIRMED", "FALSE_POSITIVE", "FIXED");
    private static final List<String> MODES = List.of("RULE", "AI");

    private final DashboardMapper dashboardMapper;
    private final ReviewTaskMapper taskMapper;
    private final ProjectService projectService;

    public DashboardService(DashboardMapper dashboardMapper,
                            ReviewTaskMapper taskMapper,
                            ProjectService projectService) {
        this.dashboardMapper = dashboardMapper;
        this.taskMapper = taskMapper;
        this.projectService = projectService;
    }

    public DashboardSummaryVO summary(Long userId) {
        long projectCount = safe(dashboardMapper.countProjects(userId));
        long taskCount = safe(dashboardMapper.countTasks(userId));
        long issueCount = safe(dashboardMapper.countIssues(userId));

        List<ReviewTask> recent = taskMapper.selectList(
                new LambdaQueryWrapper<ReviewTask>()
                        .eq(ReviewTask::getCreatedBy, userId)
                        .orderByDesc(ReviewTask::getCreatedAt)
                        .orderByDesc(ReviewTask::getId)
                        .last("LIMIT " + RECENT_TASK_LIMIT));
        Map<Long, String> projectNames = projectService.namesByIds(recent.stream()
                .map(ReviewTask::getProjectId).distinct().toList());
        List<TaskVO> recentTasks = recent.stream()
                .map(t -> new TaskVO(t.getId(), t.getProjectId(),
                        projectNames.getOrDefault(t.getProjectId(), ""),
                        t.getReviewMode(), t.getStatus(), t.getIssueCount(), t.getDurationMs(),
                        t.getCreatedAt(), t.getFinishedAt()))
                .toList();

        return new DashboardSummaryVO(projectCount, taskCount, issueCount, recentTasks);
    }

    public DashboardTaskStatsVO tasks(Long userId) {
        Map<String, Long> byStatus = toCountMap(dashboardMapper.countTasksByStatus(userId), "status");
        Map<String, Long> byMode = withDefaults(
                toCountMap(dashboardMapper.countTasksByMode(userId), "reviewMode"), MODES);

        return new DashboardTaskStatsVO(
                safe(dashboardMapper.countTasks(userId)),
                byStatus.getOrDefault("COMPLETED", 0L),
                byStatus.getOrDefault("FAILED", 0L),
                byMode);
    }

    public DashboardIssueStatsVO issues(Long userId) {
        return new DashboardIssueStatsVO(
                withDefaults(toCountMap(dashboardMapper.countIssuesBySeverity(userId), "severity"),
                        SEVERITIES),
                withDefaults(toCountMap(dashboardMapper.countIssuesByCategory(userId), "category"),
                        CATEGORIES),
                withDefaults(toCountMap(dashboardMapper.countIssuesByStatus(userId), "status"),
                        ISSUE_STATUSES));
    }

    public List<DashboardAgentStatsVO> agents(Long userId) {
        List<Map<String, Object>> stats = dashboardMapper.agentExecutionStats(userId);
        Map<String, Long> issuesByAgent =
                toCountMap(dashboardMapper.countIssuesByAgent(userId), "agentName");

        List<DashboardAgentStatsVO> result = new ArrayList<>();
        for (Map<String, Object> row : stats) {
            String agentName = String.valueOf(row.get("agentName"));
            long executionCount = toLong(row.get("executionCount"));
            long successCount = toLong(row.get("successCount"));
            double successRate = executionCount == 0 ? 0.0
                    : BigDecimal.valueOf(successCount)
                            .divide(BigDecimal.valueOf(executionCount), 2, RoundingMode.HALF_UP)
                            .doubleValue();
            Object avg = row.get("avgDurationMs");
            Long avgDurationMs = avg == null ? null
                    : BigDecimal.valueOf(((Number) avg).doubleValue())
                            .setScale(0, RoundingMode.HALF_UP).longValue();
            result.add(new DashboardAgentStatsVO(agentName, executionCount, successRate,
                    avgDurationMs, issuesByAgent.getOrDefault(agentName, 0L)));
        }
        return result;
    }

    public List<DashboardTrendPointVO> trends(Long userId, Integer days) {
        int range = days == null ? DEFAULT_TREND_DAYS : days;
        if (range < 1 || range > MAX_TREND_DAYS) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "统计天数必须在 1 到 " + MAX_TREND_DAYS + " 之间");
        }

        LocalDate today = LocalDate.now();
        LocalDate start = today.minusDays(range - 1L);

        Map<LocalDate, long[]> buckets = new LinkedHashMap<>();
        for (LocalDate date = start; !date.isAfter(today); date = date.plusDays(1)) {
            buckets.put(date, new long[2]);
        }

        for (Map<String, Object> row : dashboardMapper.taskTrend(userId, start.atStartOfDay())) {
            LocalDate day = toLocalDate(row.get("day"));
            if (day != null && buckets.containsKey(day)) {
                buckets.get(day)[0] = toLong(row.get("cnt"));
            }
        }
        for (Map<String, Object> row : dashboardMapper.issueTrend(userId, start.atStartOfDay())) {
            LocalDate day = toLocalDate(row.get("day"));
            if (day != null && buckets.containsKey(day)) {
                buckets.get(day)[1] = toLong(row.get("cnt"));
            }
        }

        List<DashboardTrendPointVO> points = new ArrayList<>();
        buckets.forEach((date, counts) ->
                points.add(new DashboardTrendPointVO(date, counts[0], counts[1])));
        return points;
    }

    private Map<String, Long> toCountMap(List<Map<String, Object>> rows, String keyColumn) {
        Map<String, Long> map = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            Object key = row.get(keyColumn);
            if (key != null) {
                map.put(String.valueOf(key), toLong(row.get("cnt")));
            }
        }
        return map;
    }

    private Map<String, Long> withDefaults(Map<String, Long> source, List<String> keys) {
        Map<String, Long> map = new LinkedHashMap<>();
        for (String key : keys) {
            map.put(key, source.getOrDefault(key, 0L));
        }
        source.forEach(map::putIfAbsent);
        return map;
    }

    private long safe(Long value) {
        return value == null ? 0L : value;
    }

    private long toLong(Object value) {
        return value == null ? 0L : ((Number) value).longValue();
    }

    private LocalDate toLocalDate(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof java.sql.Date date) {
            return date.toLocalDate();
        }
        if (value instanceof LocalDate date) {
            return date;
        }
        if (value instanceof java.time.LocalDateTime dateTime) {
            return dateTime.toLocalDate();
        }
        return LocalDate.parse(String.valueOf(value));
    }
}
