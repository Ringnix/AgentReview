package com.agentreview.controller;

import com.agentreview.common.PageResult;
import com.agentreview.common.Result;
import com.agentreview.dto.ReportQuery;
import com.agentreview.security.CurrentUser;
import com.agentreview.security.LoginUser;
import com.agentreview.service.ReportService;
import com.agentreview.vo.ReportListItemVO;
import com.agentreview.vo.ReportVO;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 报告接口。所有接口均做归属校验。
 */
@RestController
@RequestMapping("/api/reports")
public class ReportController {

    private static final MediaType MARKDOWN =
            new MediaType("text", "markdown", StandardCharsets.UTF_8);

    private final ReportService reportService;

    public ReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping
    public Result<PageResult<ReportListItemVO>> list(@CurrentUser LoginUser loginUser,
                                                     @Valid ReportQuery query) {
        return Result.ok(reportService.list(loginUser.userId(), query));
    }

    @GetMapping("/{taskId}")
    public Result<ReportVO> detail(@CurrentUser LoginUser loginUser,
                                   @PathVariable Long taskId) {
        return Result.ok(reportService.detail(loginUser.userId(), taskId));
    }

    @GetMapping("/{taskId}/export")
    public ResponseEntity<byte[]> export(@CurrentUser LoginUser loginUser,
                                         @PathVariable Long taskId,
                                         @RequestParam(required = false, defaultValue = "md") String format) {
        byte[] content = reportService.export(loginUser.userId(), taskId, format);
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename("review-report-" + taskId + ".md", StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .contentType(MARKDOWN)
                .body(content);
    }
}
