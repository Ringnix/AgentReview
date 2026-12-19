package com.agentreview.controller;

import com.agentreview.client.AiServiceClient;
import com.agentreview.common.Result;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/change-impact")
public class ChangeImpactController {

    private static final String COMMIT_ID = "(?:[0-9a-f]{40}|[0-9a-f]{64})";
    private final AiServiceClient client;

    public ChangeImpactController(AiServiceClient client) {
        this.client = client;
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

    public record RepositoryQuery(@NotBlank @Size(max = 160) String repository) {}

    public record ComparisonQuery(@NotBlank @Size(max = 160) String repository,
                                  @NotBlank @Pattern(regexp = COMMIT_ID) String base,
                                  @NotBlank @Pattern(regexp = COMMIT_ID) String target) {}

    public record FileQuery(@NotBlank @Size(max = 160) String repository,
                            @NotBlank @Pattern(regexp = COMMIT_ID) String base,
                            @NotBlank @Pattern(regexp = COMMIT_ID) String target,
                            @NotNull @Min(0) @Max(499) Integer index) {}
}
