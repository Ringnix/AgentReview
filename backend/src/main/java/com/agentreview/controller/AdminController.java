package com.agentreview.controller;

import com.agentreview.common.Result;
import com.agentreview.service.SysConfigService;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import com.agentreview.security.CurrentUser;
import com.agentreview.security.LoginUser;

/**
 * 系统设置查询接口。
 *
 * <p>本接口只返回非敏感信息。模型 API Key 等凭据只来自环境变量，
 * 接口只返回"是否已配置"的布尔值，绝不回显密钥本身。
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final SysConfigService sysConfigService;

    public AdminController(SysConfigService sysConfigService) {
        this.sysConfigService = sysConfigService;
    }

    @GetMapping("/review-mode")
    public Result<Map<String, Object>> reviewMode(@CurrentUser LoginUser user) {
        var choice = sysConfigService.selectedModel(user.userId());
        boolean configured = choice.provider().configured();
        return Result.ok(Map.of(
                "defaultReviewMode", sysConfigService.defaultReviewMode(),
                "aiModeAvailable", configured,
                "aiModeUnavailableReason", configured ? "" : "请配置环境变量 " + choice.provider().credential(),
                "provider", choice.provider(),
                "model", choice.model(),
                "ruleModeAvailable", true));
    }

    @GetMapping("/review-model")
    public Result<SysConfigService.ModelSettings> reviewModel(@CurrentUser LoginUser user) {
        return Result.ok(sysConfigService.modelSettings(user.userId()));
    }

    @PutMapping("/review-model")
    public Result<SysConfigService.ModelSettings> updateReviewModel(@CurrentUser LoginUser user,
            @RequestBody SysConfigService.ModelChoice choice) {
        return Result.ok(sysConfigService.saveModel(user.userId(), choice));
    }

    @GetMapping("/model-config")
    public Result<Map<String, Object>> modelConfig() {
        return Result.ok(Map.of(
                "provider", "GLM",
                "baseUrl", String.valueOf(System.getenv().getOrDefault("GLM_BASE_URL",
                        "https://open.bigmodel.cn/api/paas/v4")),
                "model", sysConfigService.getValue(SysConfigService.KEY_GLM_MODEL, "glm-4-flash"),
                "apiKeyConfigured", sysConfigService.aiModeAvailable()));
    }
}
