package com.agentreview.service;

import com.agentreview.common.BizException;
import com.agentreview.common.ErrorCode;
import com.agentreview.common.PageResult;
import com.agentreview.dto.CreateProjectRequest;
import com.agentreview.dto.ProjectQuery;
import com.agentreview.entity.CodeProject;
import com.agentreview.entity.ReviewTask;
import com.agentreview.mapper.CodeProjectMapper;
import com.agentreview.mapper.ReviewTaskMapper;
import com.agentreview.vo.ProjectVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 项目管理服务。所有操作均做归属校验，userId 为数据隔离根。
 */
@Service
public class ProjectService {

    private final CodeProjectMapper projectMapper;
    private final ReviewTaskMapper taskMapper;

    public ProjectService(CodeProjectMapper projectMapper, ReviewTaskMapper taskMapper) {
        this.projectMapper = projectMapper;
        this.taskMapper = taskMapper;
    }

    @Transactional(rollbackFor = Exception.class)
    public ProjectVO create(Long userId, CreateProjectRequest request) {
        CodeProject project = new CodeProject();
        project.setUserId(userId);
        project.setName(request.name());
        project.setDescription(request.description());
        project.setRepoUrl(request.repoUrl());
        project.setBranch(request.branch());
        project.setCreatedAt(LocalDateTime.now());
        project.setUpdatedAt(LocalDateTime.now());
        projectMapper.insert(project);
        return toVO(project, 0L, null);
    }

    public PageResult<ProjectVO> list(Long userId, ProjectQuery query) {
        LambdaQueryWrapper<CodeProject> wrapper = new LambdaQueryWrapper<CodeProject>()
                .eq(CodeProject::getUserId, userId)
                .orderByDesc(CodeProject::getCreatedAt)
                .orderByDesc(CodeProject::getId);
        if (query.getKeyword() != null && !query.getKeyword().isBlank()) {
            wrapper.like(CodeProject::getName, query.getKeyword());
        }

        Page<CodeProject> page = new Page<>(query.getCurrent(), query.getPageSize());
        Page<CodeProject> result = projectMapper.selectPage(page, wrapper);

        List<CodeProject> records = result.getRecords();
        if (records.isEmpty()) {
            return PageResult.of(result.getTotal(), query.getCurrent(), query.getPageSize(), List.of());
        }

        List<Long> projectIds = records.stream().map(CodeProject::getId).toList();
        Map<Long, List<ReviewTask>> tasksByProject = taskMapper.selectList(
                        new LambdaQueryWrapper<ReviewTask>().in(ReviewTask::getProjectId, projectIds))
                .stream()
                .collect(Collectors.groupingBy(ReviewTask::getProjectId));

        List<ProjectVO> vos = records.stream()
                .map(p -> {
                    List<ReviewTask> tasks = tasksByProject.getOrDefault(p.getId(), List.of());
                    LocalDateTime lastTaskAt = tasks.stream()
                            .map(ReviewTask::getCreatedAt)
                            .filter(java.util.Objects::nonNull)
                            .max(LocalDateTime::compareTo)
                            .orElse(null);
                    return toVO(p, (long) tasks.size(), lastTaskAt);
                })
                .toList();

        return PageResult.of(result.getTotal(), query.getCurrent(), query.getPageSize(), vos);
    }

    public ProjectVO detail(Long userId, Long projectId) {
        CodeProject project = requireOwned(userId, projectId);
        List<ReviewTask> tasks = taskMapper.selectList(
                new LambdaQueryWrapper<ReviewTask>().eq(ReviewTask::getProjectId, projectId));
        LocalDateTime lastTaskAt = tasks.stream()
                .map(ReviewTask::getCreatedAt)
                .filter(java.util.Objects::nonNull)
                .max(LocalDateTime::compareTo)
                .orElse(null);
        return toVO(project, (long) tasks.size(), lastTaskAt);
    }

    @Transactional(rollbackFor = Exception.class)
    public ProjectVO update(Long userId, Long projectId, CreateProjectRequest request) {
        CodeProject project = requireOwned(userId, projectId);
        project.setName(request.name());
        project.setDescription(request.description());
        project.setRepoUrl(request.repoUrl());
        project.setBranch(request.branch());
        project.setUpdatedAt(LocalDateTime.now());
        projectMapper.updateById(project);
        return toVO(project, null, null);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long userId, Long projectId) {
        requireOwned(userId, projectId);
        Long taskCount = taskMapper.selectCount(
                new LambdaQueryWrapper<ReviewTask>().eq(ReviewTask::getProjectId, projectId));
        if (taskCount != null && taskCount > 0) {
            throw new BizException(ErrorCode.HAS_RELATED_DATA, "项目下存在评审任务，无法删除");
        }
        projectMapper.deleteById(projectId);
    }

    /**
     * 校验项目归属。项目不存在时同样返回无权限，避免泄露资源存在性。
     */
    public CodeProject requireOwned(Long userId, Long projectId) {
        CodeProject project = projectMapper.selectById(projectId);
        if (project == null || !project.getUserId().equals(userId)) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        return project;
    }

    private ProjectVO toVO(CodeProject p, Long taskCount, LocalDateTime lastTaskAt) {
        return new ProjectVO(p.getId(), p.getName(), p.getDescription(), p.getRepoUrl(), p.getBranch(),
                taskCount, lastTaskAt, p.getCreatedAt());
    }

    /** 供其他服务复用的项目名查询。 */
    public Map<Long, String> namesByIds(List<Long> projectIds) {
        if (projectIds == null || projectIds.isEmpty()) {
            return Map.of();
        }
        return projectMapper.selectList(new LambdaQueryWrapper<CodeProject>()
                        .in(CodeProject::getId, projectIds))
                .stream()
                .collect(Collectors.toMap(CodeProject::getId, CodeProject::getName, (a, b) -> a));
    }

    /** 内部使用：按函数式接口简化调用。 */
    public <T> T withOwned(Long userId, Long projectId, Function<CodeProject, T> fn) {
        return fn.apply(requireOwned(userId, projectId));
    }
}
