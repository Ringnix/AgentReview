package com.agentreview.service;

import com.agentreview.common.BizException;
import com.agentreview.common.ErrorCode;
import com.agentreview.common.PageResult;
import com.agentreview.dto.IssueQuery;
import com.agentreview.entity.AgentExecution;
import com.agentreview.entity.IssueAgentRelation;
import com.agentreview.entity.ReviewIssue;
import com.agentreview.mapper.AgentExecutionMapper;
import com.agentreview.mapper.IssueAgentRelationMapper;
import com.agentreview.mapper.ReviewIssueMapper;
import com.agentreview.vo.IssueDetailVO;
import com.agentreview.vo.IssueSourceVO;
import com.agentreview.vo.IssueStatusVO;
import com.agentreview.vo.IssueVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 问题管理服务（FR-51—FR-58）。
 *
 * <p>数据隔离以任务归属为根：问题本身不存用户 ID，先校验所属任务归属。
 */
@Service
public class IssueService {

    private static final Set<String> ALLOWED_STATUS =
            Set.of("OPEN", "CONFIRMED", "FALSE_POSITIVE", "FIXED");
    private static final Set<String> ALLOWED_SEVERITY =
            Set.of("CRITICAL", "HIGH", "MEDIUM", "LOW", "INFO");
    private static final Set<String> ALLOWED_CATEGORY =
            Set.of("BUG", "SECURITY", "PERFORMANCE", "QUALITY");

    /** 列表按严重程度从高到低排序，同级按 ID 升序，保证分页稳定。 */
    private static final String ORDER_BY_SEVERITY =
            "ORDER BY FIELD(severity,'CRITICAL','HIGH','MEDIUM','LOW','INFO'), id";

    private final ReviewIssueMapper issueMapper;
    private final IssueAgentRelationMapper relationMapper;
    private final AgentExecutionMapper agentExecutionMapper;
    private final ReviewTaskService reviewTaskService;

    public IssueService(ReviewIssueMapper issueMapper,
                        IssueAgentRelationMapper relationMapper,
                        AgentExecutionMapper agentExecutionMapper,
                        ReviewTaskService reviewTaskService) {
        this.issueMapper = issueMapper;
        this.relationMapper = relationMapper;
        this.agentExecutionMapper = agentExecutionMapper;
        this.reviewTaskService = reviewTaskService;
    }

    public PageResult<IssueVO> list(Long userId, Long taskId, IssueQuery query) {
        reviewTaskService.requireOwned(userId, taskId);

        LambdaQueryWrapper<ReviewIssue> wrapper = new LambdaQueryWrapper<ReviewIssue>()
                .eq(ReviewIssue::getTaskId, taskId);

        String severity = normalize(query.getSeverity());
        if (severity != null) {
            wrapper.eq(ReviewIssue::getSeverity, requireIn(severity, ALLOWED_SEVERITY, "严重程度"));
        }
        String category = normalize(query.getCategory());
        if (category != null) {
            wrapper.eq(ReviewIssue::getCategory, requireIn(category, ALLOWED_CATEGORY, "问题类型"));
        }
        String status = normalize(query.getStatus());
        if (status != null) {
            wrapper.eq(ReviewIssue::getStatus, requireIn(status, ALLOWED_STATUS, "问题状态"));
        }
        if (query.getFilePath() != null && !query.getFilePath().isBlank()) {
            wrapper.like(ReviewIssue::getFilePath, query.getFilePath().trim());
        }
        if (query.getKeyword() != null && !query.getKeyword().isBlank()) {
            String keyword = query.getKeyword().strip().replace("!", "!!").replace("%", "!%").replace("_", "!_");
            String match = "%" + keyword + "%";
            wrapper.and(group -> group.apply("title LIKE {0} ESCAPE '!'", match)
                    .or().apply("file_path LIKE {0} ESCAPE '!'", match));
        }
        wrapper.last(ORDER_BY_SEVERITY);

        Page<ReviewIssue> page = new Page<>(query.getCurrent(), query.getPageSize());
        Page<ReviewIssue> result = issueMapper.selectPage(page, wrapper);

        List<ReviewIssue> records = result.getRecords();
        Map<Long, List<String>> agentsByIssue = sourceAgents(records.stream()
                .map(ReviewIssue::getId).toList());

        List<IssueVO> vos = records.stream()
                .map(i -> toVO(i, agentsByIssue.getOrDefault(i.getId(), List.of())))
                .toList();
        return PageResult.of(result.getTotal(), query.getCurrent(), query.getPageSize(), vos);
    }

    public IssueDetailVO detail(Long userId, Long issueId) {
        ReviewIssue issue = requireIssue(issueId);
        reviewTaskService.requireOwned(userId, issue.getTaskId());

        List<IssueAgentRelation> relations = relationMapper.selectList(
                new LambdaQueryWrapper<IssueAgentRelation>()
                        .eq(IssueAgentRelation::getIssueId, issueId)
                        .orderByAsc(IssueAgentRelation::getId));
        Map<Long, String> agentNames = agentNames(relations.stream()
                .map(IssueAgentRelation::getAgentExecutionId).distinct().toList());

        List<IssueSourceVO> sources = relations.stream()
                .map(r -> new IssueSourceVO(agentNames.getOrDefault(r.getAgentExecutionId(), "UNKNOWN"),
                        r.getRawIssueJson()))
                .toList();

        return new IssueDetailVO(issue.getId(), issue.getTaskId(), issue.getFilePath(),
                issue.getStartLine(), issue.getEndLine(), issue.getCategory(), issue.getSeverity(),
                issue.getTitle(), IssueProse.description(issue.getDescription()), issue.getEvidence(),
                IssueProse.suggestion(issue.getSuggestion()),
                issue.getConfidence(), issue.getStatus(), issue.getVerifyFlag(),
                conflictFlag(issue), issue.getRuleId(), sources, issue.getCreatedAt(),
                issue.getStatusUpdatedAt());
    }

    @Transactional(rollbackFor = Exception.class)
    public IssueStatusVO updateStatus(Long userId, Long issueId, String status) {
        String normalized = normalize(status);
        if (normalized == null || !ALLOWED_STATUS.contains(normalized)) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "问题状态只能是 OPEN、CONFIRMED、FALSE_POSITIVE 或 FIXED");
        }

        ReviewIssue issue = requireIssue(issueId);
        reviewTaskService.requireOwned(userId, issue.getTaskId());

        LocalDateTime now = LocalDateTime.now();
        ReviewIssue update = new ReviewIssue();
        update.setId(issueId);
        update.setStatus(normalized);
        update.setStatusUpdatedBy(userId);
        update.setStatusUpdatedAt(now);
        update.setUpdatedAt(now);
        issueMapper.updateById(update);

        return new IssueStatusVO(issueId, normalized, now);
    }

    private ReviewIssue requireIssue(Long issueId) {
        ReviewIssue issue = issueMapper.selectById(issueId);
        if (issue == null) {
            throw new BizException(ErrorCode.ISSUE_NOT_FOUND);
        }
        return issue;
    }

    private Map<Long, List<String>> sourceAgents(List<Long> issueIds) {
        if (issueIds.isEmpty()) {
            return Map.of();
        }
        List<IssueAgentRelation> relations = relationMapper.selectList(
                new LambdaQueryWrapper<IssueAgentRelation>()
                        .in(IssueAgentRelation::getIssueId, issueIds)
                        .orderByAsc(IssueAgentRelation::getId));
        Map<Long, String> agentNames = agentNames(relations.stream()
                .map(IssueAgentRelation::getAgentExecutionId).distinct().toList());

        Map<Long, List<String>> result = new HashMap<>();
        for (IssueAgentRelation relation : relations) {
            String name = agentNames.getOrDefault(relation.getAgentExecutionId(), "UNKNOWN");
            result.computeIfAbsent(relation.getIssueId(), k -> new ArrayList<>()).add(name);
        }
        return result;
    }

    private Map<Long, String> agentNames(List<Long> executionIds) {
        if (executionIds.isEmpty()) {
            return Map.of();
        }
        return agentExecutionMapper.selectList(
                        new LambdaQueryWrapper<AgentExecution>()
                                .in(AgentExecution::getId, executionIds))
                .stream()
                .collect(Collectors.toMap(AgentExecution::getId, AgentExecution::getAgentName,
                        (a, b) -> a));
    }

    private IssueVO toVO(ReviewIssue issue, List<String> sourceAgents) {
        return new IssueVO(issue.getId(), issue.getFilePath(), issue.getStartLine(),
                issue.getEndLine(), issue.getCategory(), issue.getSeverity(), issue.getTitle(),
                issue.getConfidence(), issue.getStatus(), issue.getVerifyFlag(),
                conflictFlag(issue), issue.getRuleId(), sourceAgents);
    }

    private Integer conflictFlag(ReviewIssue issue) {
        return Boolean.TRUE.equals(issue.getConflictFlag()) ? 1 : 0;
    }

    private String normalize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim().toUpperCase();
    }

    private String requireIn(String value, Set<String> allowed, String label) {
        if (!allowed.contains(value)) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    label + "取值非法：" + value);
        }
        return value;
    }
}
