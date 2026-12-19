package com.agentreview.controller;

import com.agentreview.client.AiServiceClient;
import com.agentreview.common.Result;
import com.agentreview.security.CurrentUser;
import com.agentreview.security.LoginUser;
import com.agentreview.service.SysConfigService;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/change-impact")
public class ChangeImpactController {

    private static final String COMMIT_ID = "(?:[0-9a-f]{40}|[0-9a-f]{64})";
    private final AiServiceClient client;
    private final SysConfigService configs;

    public ChangeImpactController(AiServiceClient client, SysConfigService configs) {
        this.client = client;
        this.configs = configs;
    }

    @PostMapping("/import")
    public Result<JsonNode> importRepository(@RequestBody @Valid RepositoryQuery query) {
        return Result.ok(client.changeImpact("import", query));
    }

    @PostMapping("/compare")
    public Result<JsonNode> compare(@RequestBody @Valid ComparisonQuery query) {
        return Result.ok(client.changeImpact("compare", query));
    }

    @PostMapping("/lines")
    public Result<JsonNode> lines(@RequestBody @Valid FileQuery query) {
        return Result.ok(client.changeImpact("lines", query));
    }

    @PostMapping("/report")
    public Result<JsonNode> report(@CurrentUser LoginUser user, @RequestBody @Valid ComparisonQuery query) {
        var model = configs.selectedModel(user.userId());
        configs.requireConfigured(user.userId(), model);
        String snapshot = model.snapshot();
        return Result.ok(client.changeImpact("report", Map.of(
                "repository", query.repository(), "base", query.base(), "target", query.target(),
                "owner", user.userId(), "review_model", snapshot),
                configs.personalApiKey(user.userId(), snapshot)));
    }

    @PostMapping("/report-status")
    public Result<JsonNode> status(@CurrentUser LoginUser user, @RequestBody @Valid ReportQuery query) {
        return Result.ok(client.changeImpact("report-status", Map.of("owner", user.userId(), "job", query.job())));
    }

    public record ReportQuery(@NotBlank @Pattern(regexp = "[0-9a-f]{32}") String job) {}

    public record RepositoryQuery(@NotBlank @Size(max = 160) String repository) {}

    public record ComparisonQuery(@NotBlank @Size(max = 160) String repository,
                                  @NotBlank @Pattern(regexp = COMMIT_ID) String base,
                                  @NotBlank @Pattern(regexp = COMMIT_ID) String target) {}

    public record FileQuery(@NotBlank @Size(max = 160) String repository,
                            @NotBlank @Pattern(regexp = COMMIT_ID) String base,
                            @NotBlank @Pattern(regexp = COMMIT_ID) String target,
                            @NotNull @Min(0) @Max(499) Integer index) {}
}
