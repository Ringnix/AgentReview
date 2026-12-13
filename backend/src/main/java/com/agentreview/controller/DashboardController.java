package com.agentreview.controller;

import com.agentreview.common.Result;
import com.agentreview.security.CurrentUser;
import com.agentreview.security.LoginUser;
import com.agentreview.service.DashboardService;
import com.agentreview.vo.DashboardAgentStatsVO;
import com.agentreview.vo.DashboardIssueStatsVO;
import com.agentreview.vo.DashboardSummaryVO;
import com.agentreview.vo.DashboardTaskStatsVO;
import com.agentreview.vo.DashboardTrendPointVO;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 统计看板接口。全部只返回当前用户的数据。
 */
@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final DashboardService dashboardService;

    public DashboardController(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GetMapping("/summary")
    public Result<DashboardSummaryVO> summary(@CurrentUser LoginUser loginUser) {
        return Result.ok(dashboardService.summary(loginUser.userId()));
    }

    @GetMapping("/tasks")
    public Result<DashboardTaskStatsVO> tasks(@CurrentUser LoginUser loginUser) {
        return Result.ok(dashboardService.tasks(loginUser.userId()));
    }

    @GetMapping("/issues")
    public Result<DashboardIssueStatsVO> issues(@CurrentUser LoginUser loginUser) {
        return Result.ok(dashboardService.issues(loginUser.userId()));
    }

    @GetMapping("/agents")
    public Result<List<DashboardAgentStatsVO>> agents(@CurrentUser LoginUser loginUser) {
        return Result.ok(dashboardService.agents(loginUser.userId()));
    }

    @GetMapping("/trends")
    public Result<List<DashboardTrendPointVO>> trends(
            @CurrentUser LoginUser loginUser,
            @RequestParam(required = false, defaultValue = "30") Integer days) {
        return Result.ok(dashboardService.trends(loginUser.userId(), days));
    }
}
