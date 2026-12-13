package com.agentreview.controller;

import com.agentreview.common.PageResult;
import com.agentreview.common.Result;
import com.agentreview.dto.CreateProjectRequest;
import com.agentreview.dto.ProjectQuery;
import com.agentreview.security.CurrentUser;
import com.agentreview.security.LoginUser;
import com.agentreview.service.ProjectService;
import com.agentreview.service.ReviewTaskService;
import com.agentreview.dto.TaskQuery;
import com.agentreview.vo.ProjectVO;
import com.agentreview.vo.TaskVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 项目管理接口。所有接口均做归属校验。
 */
@RestController
@RequestMapping("/api/projects")
public class ProjectController {

    private final ProjectService projectService;
    private final ReviewTaskService reviewTaskService;

    public ProjectController(ProjectService projectService, ReviewTaskService reviewTaskService) {
        this.projectService = projectService;
        this.reviewTaskService = reviewTaskService;
    }

    @PostMapping
    public Result<ProjectVO> create(@CurrentUser LoginUser loginUser,
                                    @Valid @RequestBody CreateProjectRequest request) {
        return Result.ok(projectService.create(loginUser.userId(), request));
    }

    @GetMapping
    public Result<PageResult<ProjectVO>> list(@CurrentUser LoginUser loginUser,
                                              @Valid ProjectQuery query) {
        return Result.ok(projectService.list(loginUser.userId(), query));
    }

    @GetMapping("/{projectId}")
    public Result<ProjectVO> detail(@CurrentUser LoginUser loginUser,
                                    @PathVariable Long projectId) {
        return Result.ok(projectService.detail(loginUser.userId(), projectId));
    }

    @PutMapping("/{projectId}")
    public Result<ProjectVO> update(@CurrentUser LoginUser loginUser,
                                    @PathVariable Long projectId,
                                    @Valid @RequestBody CreateProjectRequest request) {
        return Result.ok(projectService.update(loginUser.userId(), projectId, request));
    }

    @DeleteMapping("/{projectId}")
    public Result<Void> delete(@CurrentUser LoginUser loginUser,
                               @PathVariable Long projectId) {
        projectService.delete(loginUser.userId(), projectId);
        return Result.ok();
    }

    @GetMapping("/{projectId}/review-tasks")
    public Result<PageResult<TaskVO>> reviewTasks(@CurrentUser LoginUser loginUser,
                                                  @PathVariable Long projectId,
                                                  @Valid TaskQuery query) {
        projectService.requireOwned(loginUser.userId(), projectId);
        query.setProjectId(projectId);
        return Result.ok(reviewTaskService.list(loginUser.userId(), query));
    }
}
