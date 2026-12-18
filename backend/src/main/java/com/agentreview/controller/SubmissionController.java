package com.agentreview.controller;

import com.agentreview.common.Result;
import com.agentreview.dto.SnippetSubmitRequest;
import com.agentreview.security.CurrentUser;
import com.agentreview.security.LoginUser;
import com.agentreview.service.SubmissionService;
import com.agentreview.vo.FileContentVO;
import com.agentreview.vo.SubmissionVO;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 代码提交接口。
 */
@RestController
@RequestMapping("/api/submissions")
public class SubmissionController {

    private final SubmissionService submissionService;

    public SubmissionController(SubmissionService submissionService) {
        this.submissionService = submissionService;
    }

    @PostMapping(value = "/zip", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<SubmissionVO> uploadZip(@CurrentUser LoginUser loginUser,
                                          @RequestParam Long projectId,
                                          @RequestParam MultipartFile file) {
        return Result.ok(submissionService.uploadZip(loginUser.userId(), projectId, file));
    }

    @PostMapping(value = "/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<SubmissionVO> uploadFiles(@CurrentUser LoginUser loginUser,
                                            @RequestParam Long projectId,
                                            @RequestParam List<MultipartFile> files) {
        return Result.ok(submissionService.uploadFiles(loginUser.userId(), projectId, files));
    }

    @PostMapping("/snippet")
    public Result<SubmissionVO> submitSnippet(@CurrentUser LoginUser loginUser,
                                              @Valid @RequestBody SnippetSubmitRequest request) {
        return Result.ok(submissionService.submitSnippet(loginUser.userId(), request));
    }

    @DeleteMapping("/{submissionId}")
    public Result<Void> discard(@CurrentUser LoginUser loginUser, @PathVariable Long submissionId) {
        submissionService.discard(loginUser.userId(), submissionId);
        return Result.ok(null);
    }

    @GetMapping("/{submissionId}")
    public Result<SubmissionVO> detail(@CurrentUser LoginUser loginUser,
                                       @PathVariable Long submissionId) {
        return Result.ok(submissionService.detail(loginUser.userId(), submissionId));
    }

    @GetMapping("/{submissionId}/files/{fileId}")
    public Result<FileContentVO> fileContent(@CurrentUser LoginUser loginUser,
                                             @PathVariable Long submissionId,
                                             @PathVariable Long fileId) {
        return Result.ok(submissionService.fileContent(loginUser.userId(), submissionId, fileId));
    }
}
