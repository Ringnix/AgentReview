package com.agentreview.controller;

import com.agentreview.client.AiServiceClient;
import com.agentreview.common.BizException;
import com.agentreview.common.ErrorCode;
import com.agentreview.common.Result;
import com.agentreview.security.CurrentUser;
import com.agentreview.security.LoginUser;
import com.agentreview.service.ChangeRiskReportComparison;
import com.agentreview.service.ChangeRiskReportService;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/change-impact")
public class ChangeImpactController {

    private static final String COMMIT_ID = "(?:[0-9a-f]{40}|[0-9a-f]{64})";
    private static final String JOB_ID = "[0-9a-f]{32}";
    private static final MediaType MARKDOWN = new MediaType("text", "markdown", StandardCharsets.UTF_8);
    private final AiServiceClient client;
    private final ChangeRiskReportService reports;

    public ChangeImpactController(AiServiceClient client, ChangeRiskReportService reports) {
        this.client = client;
        this.reports = reports;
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
    public Result<Map<String, String>> report(@CurrentUser LoginUser user, @RequestBody @Valid ComparisonQuery query) {
        return Result.ok(Map.of("job", reports.start(user.userId(), query.repository(), query.base(), query.target())));
    }

    @PostMapping("/report-status")
    public Result<ChangeRiskReportService.Detail> status(@CurrentUser LoginUser user,
                                                         @RequestBody @Valid ReportQuery query) {
        return Result.ok(reports.detail(user.userId(), query.job()));
    }

    @GetMapping("/reports")
    public Result<ChangeRiskReportService.History> history(@CurrentUser LoginUser user,
                                                           @ModelAttribute @Valid HistoryQuery query) {
        return Result.ok(reports.history(user.userId(), nonblank(query.repository()), commitPrefix(query.base()),
                commitPrefix(query.target()), query.page() == null ? 1 : query.page()));
    }

    @GetMapping("/reports/{id}")
    public Result<ChangeRiskReportService.Detail> historyDetail(@CurrentUser LoginUser user,
                                                                @PathVariable String id) {
        validateReportId(id);
        return Result.ok(reports.detail(user.userId(), id));
    }

    @PostMapping("/reports/compare")
    public Result<ChangeRiskReportComparison> compareReports(@CurrentUser LoginUser user,
                                                            @RequestBody @Valid ReportComparison query) {
        return Result.ok(reports.compareReports(user.userId(), query.baselineId(), query.comparisonId()));
    }

    @GetMapping("/reports/{id}/export")
    public ResponseEntity<byte[]> exportReport(@CurrentUser LoginUser user, @PathVariable String id) {
        validateReportId(id);
        return markdown("change-risk-report-" + id + ".md", reports.exportReport(user.userId(), id));
    }

    @PostMapping("/reports/compare/export")
    public ResponseEntity<byte[]> exportComparison(@CurrentUser LoginUser user,
                                                    @RequestBody @Valid ReportComparison query) {
        String filename = "change-risk-comparison-" + query.baselineId() + "-" + query.comparisonId() + ".md";
        return markdown(filename, reports.exportComparison(user.userId(), query.baselineId(), query.comparisonId()));
    }

    private static ResponseEntity<byte[]> markdown(String filename, String body) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
                .cacheControl(CacheControl.noStore())
                .contentType(MARKDOWN)
                .body(body.getBytes(StandardCharsets.UTF_8));
    }

    private static void validateReportId(String id) {
        if (!id.matches(JOB_ID)) {
            throw new BizException(ErrorCode.REPORT_NOT_FOUND, "变更报告不存在");
        }
    }

    private static String nonblank(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static String commitPrefix(String value) {
        return value == null ? null : value.toLowerCase(Locale.ROOT);
    }

    public record ReportQuery(@NotBlank @Pattern(regexp = JOB_ID) String job) {}

    public record ReportComparison(@NotBlank @Pattern(regexp = JOB_ID) String baselineId,
                                   @NotBlank @Pattern(regexp = JOB_ID) String comparisonId) {}

    public record HistoryQuery(@Size(max = 160) String repository,
                               @Pattern(regexp = "[0-9a-fA-F]{4,64}") String base,
                               @Pattern(regexp = "[0-9a-fA-F]{4,64}") String target,
                               @Min(1) @Max(10000) Integer page) {}

    public record RepositoryQuery(@NotBlank @Size(max = 160) String repository) {}

    public record ComparisonQuery(@NotBlank @Size(max = 160) String repository,
                                  @NotBlank @Pattern(regexp = COMMIT_ID) String base,
                                  @NotBlank @Pattern(regexp = COMMIT_ID) String target) {}

    public record FileQuery(@NotBlank @Size(max = 160) String repository,
                            @NotBlank @Pattern(regexp = COMMIT_ID) String base,
                            @NotBlank @Pattern(regexp = COMMIT_ID) String target,
                            @NotNull @Min(0) @Max(499) Integer index) {}
}
