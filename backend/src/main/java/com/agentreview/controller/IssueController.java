package com.agentreview.controller;

import com.agentreview.common.Result;
import com.agentreview.dto.UpdateIssueStatusRequest;
import com.agentreview.security.CurrentUser;
import com.agentreview.security.LoginUser;
import com.agentreview.service.IssueService;
import com.agentreview.vo.IssueDetailVO;
import com.agentreview.vo.IssueStatusVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 问题详情与状态接口。所有接口均做归属校验。
 */
@RestController
@RequestMapping("/api/issues")
public class IssueController {

    private final IssueService issueService;

    public IssueController(IssueService issueService) {
        this.issueService = issueService;
    }

    @GetMapping("/{issueId}")
    public Result<IssueDetailVO> detail(@CurrentUser LoginUser loginUser,
                                        @PathVariable Long issueId) {
        return Result.ok(issueService.detail(loginUser.userId(), issueId));
    }

    @PatchMapping("/{issueId}/status")
    public Result<IssueStatusVO> updateStatus(@CurrentUser LoginUser loginUser,
                                              @PathVariable Long issueId,
                                              @Valid @RequestBody UpdateIssueStatusRequest request) {
        return Result.ok(issueService.updateStatus(loginUser.userId(), issueId, request.status()));
    }
}
