package com.agentreview.controller;

import com.agentreview.common.PageResult;
import com.agentreview.common.Result;
import com.agentreview.dto.CreateTaskRequest;
import com.agentreview.dto.IssueQuery;
import com.agentreview.dto.PageQuery;
import com.agentreview.dto.TaskQuery;
import com.agentreview.security.CurrentUser;
import com.agentreview.security.LoginUser;
import com.agentreview.service.IssueService;
import com.agentreview.service.ReviewTaskService;
import com.agentreview.vo.AgentStatusVO;
import com.agentreview.vo.CreateTaskVO;
import com.agentreview.vo.IssueVO;
import com.agentreview.vo.TaskDetailVO;
import com.agentreview.vo.TaskLogVO;
import com.agentreview.vo.TaskProgressVO;
import com.agentreview.vo.TaskVO;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 评审任务接口。
 */
@RestController
@RequestMapping("/api/review-tasks")
public class ReviewTaskController {

    private final ReviewTaskService reviewTaskService;
    private final IssueService issueService;

    public ReviewTaskController(ReviewTaskService reviewTaskService, IssueService issueService) {
        this.reviewTaskService = reviewTaskService;
        this.issueService = issueService;
    }

    @PostMapping
    public Result<CreateTaskVO> create(@CurrentUser LoginUser loginUser,
                                       @Valid @RequestBody CreateTaskRequest request) {
        return Result.ok(reviewTaskService.create(loginUser.userId(), request));
    }

    @GetMapping
    public Result<PageResult<TaskVO>> list(@CurrentUser LoginUser loginUser,
                                           @Valid TaskQuery query) {
        return Result.ok(reviewTaskService.list(loginUser.userId(), query));
    }

    @GetMapping("/{taskId}")
    public Result<TaskDetailVO> detail(@CurrentUser LoginUser loginUser,
                                       @PathVariable Long taskId) {
        return Result.ok(reviewTaskService.detail(loginUser.userId(), taskId));
    }

    @GetMapping("/{taskId}/progress")
    public Result<TaskProgressVO> progress(@CurrentUser LoginUser loginUser,
                                           @PathVariable Long taskId) {
        return Result.ok(reviewTaskService.progress(loginUser.userId(), taskId));
    }

    @GetMapping("/{taskId}/agents")
    public Result<List<AgentStatusVO>> agents(@CurrentUser LoginUser loginUser,
                                              @PathVariable Long taskId) {
        return Result.ok(reviewTaskService.agents(loginUser.userId(), taskId));
    }

    @PostMapping("/{taskId}/cancel")
    public Result<Void> cancel(@CurrentUser LoginUser loginUser, @PathVariable Long taskId) {
        reviewTaskService.cancel(loginUser.userId(), taskId);
        return Result.ok(null);
    }

    @PostMapping("/{taskId}/retry")
    public Result<Void> retry(@CurrentUser LoginUser loginUser, @PathVariable Long taskId,
                              @RequestBody(required = false) RetryRequest request) {
        reviewTaskService.retry(loginUser.userId(), taskId, request == null ? null : request.agentNames(), request != null && request.aggregateOnly());
        return Result.ok(null);
    }

    public record RetryRequest(List<String> agentNames, boolean aggregateOnly) {}

    @GetMapping("/{taskId}/logs")
    public Result<PageResult<TaskLogVO>> logs(@CurrentUser LoginUser loginUser,
                                              @PathVariable Long taskId,
                                              @Valid PageQuery query) {
        return Result.ok(reviewTaskService.logs(loginUser.userId(), taskId, query));
    }

    @GetMapping("/{taskId}/issues")
    public Result<PageResult<IssueVO>> issues(@CurrentUser LoginUser loginUser,
                                              @PathVariable Long taskId,
                                              @Valid IssueQuery query) {
        return Result.ok(issueService.list(loginUser.userId(), taskId, query));
    }
}
