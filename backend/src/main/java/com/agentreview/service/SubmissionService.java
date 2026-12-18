package com.agentreview.service;

import com.agentreview.common.BizException;
import com.agentreview.common.ErrorCode;
import com.agentreview.config.StorageProperties;
import com.agentreview.config.UploadProperties;
import com.agentreview.dto.SnippetSubmitRequest;
import com.agentreview.entity.CodeProject;
import com.agentreview.entity.CodeSubmission;
import com.agentreview.entity.SubmittedFile;
import com.agentreview.entity.ReviewTask;
import com.agentreview.mapper.CodeSubmissionMapper;
import com.agentreview.mapper.SubmittedFileMapper;
import com.agentreview.mapper.ReviewTaskMapper;
import com.agentreview.util.FileHashUtil;
import com.agentreview.util.ZipSafeExtractor;
import com.agentreview.util.ProjectIgnore;
import com.agentreview.detector.LanguageRegistry;
import com.agentreview.vo.FileContentVO;
import com.agentreview.vo.FileTreeNodeVO;
import com.agentreview.vo.SubmissionVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

/**
 * 代码提交与预处理服务。
 *
 * <p>约定：只静态读取与分析代码，**不执行**用户上传的项目代码。
 */
@Service
public class SubmissionService {

    private static final Logger log = LoggerFactory.getLogger(SubmissionService.class);

    private final CodeSubmissionMapper submissionMapper;
    private final SubmittedFileMapper fileMapper;
    private final ReviewTaskMapper taskMapper;
    private final ProjectService projectService;
    private final ZipSafeExtractor zipSafeExtractor;
    private final StorageProperties storageProperties;
    private final UploadProperties uploadProperties;

    public SubmissionService(CodeSubmissionMapper submissionMapper,
                             SubmittedFileMapper fileMapper, ReviewTaskMapper taskMapper,
                             ProjectService projectService,
                             ZipSafeExtractor zipSafeExtractor,
                             StorageProperties storageProperties,
                             UploadProperties uploadProperties) {
        this.submissionMapper = submissionMapper;
        this.fileMapper = fileMapper;
        this.taskMapper = taskMapper;
        this.projectService = projectService;
        this.zipSafeExtractor = zipSafeExtractor;
        this.storageProperties = storageProperties;
        this.uploadProperties = uploadProperties;
    }

    @Transactional(rollbackFor = Exception.class)
    public SubmissionVO uploadZip(Long userId, Long projectId, MultipartFile file) {
        projectService.requireOwned(userId, projectId);
        validateZipFile(file);

        CodeSubmission submission = newSubmission(projectId, "ZIP");
        Path baseDir = submissionDir(submission.getId());
        Path zipPath = null;

        try {
            Files.createDirectories(baseDir);
            zipPath = Files.createTempFile(baseDir.getParent(), "upload-", ".zip");
            file.transferTo(zipPath.toFile());

            ZipSafeExtractor.ExtractResult extracted = zipSafeExtractor.extract(zipPath, baseDir);

            List<SubmittedFile> saved = persistFiles(submission.getId(), baseDir, extracted);
            return finalizeSubmission(submission, saved, extracted.totalBytes());
        } catch (BizException e) {
            markFailed(submission.getId(), e.getMessage());
            cleanupQuietly(baseDir);
            throw e;
        } catch (IOException e) {
            log.error("ZIP 处理失败 submissionId={}", submission.getId(), e);
            markFailed(submission.getId(), "文件处理失败");
            cleanupQuietly(baseDir);
            throw new BizException(ErrorCode.INTERNAL_ERROR, "文件处理失败");
        } finally {
            if (zipPath != null) cleanupQuietly(zipPath);
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public SubmissionVO uploadFiles(Long userId, Long projectId, List<MultipartFile> files) {
        projectService.requireOwned(userId, projectId);
        if (files == null || files.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "未选择任何文件");
        }
        if (files.size() > uploadProperties.maxFiles()) {
            throw new BizException(ErrorCode.UPLOAD_TOO_LARGE,
                    "文件数量超过上限 " + uploadProperties.maxFiles());
        }

        long totalSize = 0L;
        for (MultipartFile f : files) {
            validateFile(f);
            totalSize += f.getSize();
        }
        checkTotalSize(totalSize);

        CodeSubmission submission = newSubmission(projectId, "FILES");
        Path baseDir = submissionDir(submission.getId());
        List<SubmittedFile> saved = new ArrayList<>();

        try {
            Files.createDirectories(baseDir);
            for (MultipartFile f : files) {
                String safeName = ZipSafeExtractor.safeRelativePath(f.getOriginalFilename());
                Path target = baseDir.resolve(safeName);
                if (Files.exists(target)) {
                    throw new BizException(ErrorCode.PARAM_INVALID, "提交中存在重复文件路径");
                }
                Files.createDirectories(target.getParent());
                f.transferTo(target.toFile());
                saved.add(buildFileRow(submission.getId(), baseDir, target, false));
            }
            return finalizeSubmission(submission, saved, totalSize);
        } catch (BizException e) {
            markFailed(submission.getId(), e.getMessage());
            cleanupQuietly(baseDir);
            throw e;
        } catch (IOException e) {
            log.error("文件保存失败 submissionId={}", submission.getId(), e);
            markFailed(submission.getId(), "文件处理失败");
            cleanupQuietly(baseDir);
            throw new BizException(ErrorCode.INTERNAL_ERROR, "文件处理失败");
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public SubmissionVO submitSnippet(Long userId, SnippetSubmitRequest request) {
        projectService.requireOwned(userId, request.projectId());
        String path = ZipSafeExtractor.safeRelativePath(request.fileName());
        var metadata = LanguageRegistry.classify(path, request.code(), false);
        if (!metadata.reviewable()) {
            throw new BizException(ErrorCode.UPLOAD_TYPE_UNSUPPORTED, "请输入受支持的源代码文件名和内容");
        }
        byte[] bytes = request.code().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > uploadProperties.maxFileSizeBytes()) {
            throw new BizException(ErrorCode.UPLOAD_TOO_LARGE, "代码片段超过单文件上限");
        }

        CodeSubmission submission = newSubmission(request.projectId(), "SNIPPET");
        submission.setSnippetText(request.code());
        submission.setSnippetFilename(path);
        submission.setStoragePath(null);

        SubmittedFile fileRow = new SubmittedFile();
        fileRow.setSubmissionId(submission.getId());
        fileRow.setFilePath(path);
        fileRow.setFileName(Path.of(path).getFileName().toString());
        applyMetadata(fileRow, metadata);
        fileRow.setLineCount(FileHashUtil.countLines(request.code()));
        fileRow.setSizeBytes((long) bytes.length);
        fileRow.setContentHash(FileHashUtil.sha256Hex(bytes));
        fileRow.setCreatedAt(LocalDateTime.now());

        submission.setFileCount(1);
        submission.setJavaFileCount(Boolean.TRUE.equals(fileRow.getIsJava()) ? 1 : 0);
        submission.setTotalSize((long) bytes.length);
        submission.setStatus("READY");
        submissionMapper.updateById(submission);
        fileMapper.insert(fileRow);

        return toVO(submission, List.of(fileRow));
    }

    @Transactional
    public void discard(Long userId, Long submissionId) {
        CodeSubmission submission = submissionMapper.lockById(submissionId);
        if (submission == null) {
            return;
        }
        projectService.requireOwned(userId, submission.getProjectId());
        boolean inUse = taskMapper.exists(new LambdaQueryWrapper<ReviewTask>()
                .eq(ReviewTask::getSubmissionId, submissionId));
        if (inUse) {
            throw new BizException(ErrorCode.ILLEGAL_STATE, "该提交已用于评审任务");
        }
        fileMapper.delete(new LambdaQueryWrapper<SubmittedFile>()
                .eq(SubmittedFile::getSubmissionId, submissionId));
        submissionMapper.deleteById(submissionId);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                cleanupQuietly(submissionDir(submissionId));
            }
        });
    }

    public CodeSubmission lockOwned(Long userId, Long submissionId) {
        CodeSubmission submission = submissionMapper.lockById(submissionId);
        if (submission == null) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        projectService.requireOwned(userId, submission.getProjectId());
        return submission;
    }

    public SubmissionVO detail(Long userId, Long submissionId) {
        CodeSubmission submission = requireOwned(userId, submissionId);
        List<SubmittedFile> files = fileMapper.selectList(
                new LambdaQueryWrapper<SubmittedFile>().eq(SubmittedFile::getSubmissionId, submissionId)
                        .orderByAsc(SubmittedFile::getFilePath));
        return toVO(submission, files);
    }

    public FileContentVO fileContent(Long userId, Long submissionId, Long fileId) {
        CodeSubmission submission = requireOwned(userId, submissionId);
        SubmittedFile file = fileMapper.selectById(fileId);
        if (file == null || !file.getSubmissionId().equals(submissionId)) {
            throw new BizException(ErrorCode.FILE_NOT_FOUND);
        }

        if (file.getSizeBytes() != null && file.getSizeBytes() > uploadProperties.maxFileSizeBytes()) {
            return new FileContentVO(file.getId(), file.getFilePath(), file.getLineCount(),
                    file.getSizeBytes(), true, null);
        }

        if ("BINARY".equals(file.kind()) || "SENSITIVE_FILE".equals(file.getIgnoreReason())) {
            throw new BizException(ErrorCode.FILE_NOT_FOUND, "文件不可预览");
        }
        String content;
        try {
            if ("SNIPPET".equalsIgnoreCase(submission.getSubmitType())) {
                content = submission.getSnippetText();
            } else {
                Path baseDir = submissionDir(submission.getId());
                Path target = baseDir.resolve(file.getFilePath()).normalize();
                if (!target.startsWith(baseDir)) {
                    throw new BizException(ErrorCode.FILE_NOT_FOUND);
                }
                content = FileHashUtil.readText(target);
            }
        } catch (IOException e) {
            log.error("读取文件失败 fileId={}", fileId, e);
            throw new BizException(ErrorCode.FILE_NOT_FOUND, "文件内容无法读取");
        }

        return new FileContentVO(file.getId(), file.getFilePath(), file.getLineCount(),
                file.getSizeBytes(), false, content);
    }

    /** 校验提交归属：经由项目归属判断。 */
    public CodeSubmission requireOwned(Long userId, Long submissionId) {
        CodeSubmission submission = submissionMapper.selectById(submissionId);
        if (submission == null) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        CodeProject project = projectService.requireOwned(userId, submission.getProjectId());
        if (project == null) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        return submission;
    }

    private CodeSubmission newSubmission(Long projectId, String submitType) {
        CodeSubmission submission = new CodeSubmission();
        submission.setProjectId(projectId);
        submission.setSubmitType(submitType);
        submission.setStatus("PENDING");
        submission.setFileCount(0);
        submission.setJavaFileCount(0);
        submission.setTotalSize(0L);
        submission.setCreatedAt(LocalDateTime.now());
        submissionMapper.insert(submission);
        submission.setStoragePath("submissions/" + submission.getId());
        submissionMapper.updateById(submission);
        return submission;
    }

    private List<SubmittedFile> persistFiles(Long submissionId, Path baseDir,
                                             ZipSafeExtractor.ExtractResult extracted) throws IOException {
        List<SubmittedFile> rows = new ArrayList<>();
        ProjectIgnore ignore = new ProjectIgnore(baseDir, extracted);
        for (ZipSafeExtractor.ExtractedFile f : extracted.files()) {
            Path target = baseDir.resolve(f.relativePath()).normalize();
            if (!target.startsWith(baseDir)) {
                throw new BizException(ErrorCode.ZIP_UNSAFE, "压缩包条目越出目标目录");
            }
            rows.add(buildFileRow(submissionId, baseDir, target, ignore.ignores(f.relativePath())));
        }
        return rows;
    }

    private SubmittedFile buildFileRow(Long submissionId, Path baseDir, Path target, boolean ignored)
            throws IOException {
        String relative = baseDir.relativize(target).toString().replace('\\', '/');
        String content;
        try {
            content = FileHashUtil.readText(target);
        } catch (java.nio.charset.CharacterCodingException e) {
            content = null;
        }

        SubmittedFile row = new SubmittedFile();
        row.setSubmissionId(submissionId);
        row.setFilePath(relative);
        row.setFileName(target.getFileName().toString());
        applyMetadata(row, LanguageRegistry.classify(relative, content, ignored));
        row.setSizeBytes(Files.size(target));
        row.setLineCount(FileHashUtil.countLines(content));
        row.setContentHash(FileHashUtil.sha256Hex(target));
        row.setCreatedAt(LocalDateTime.now());
        return row;
    }

    private void applyMetadata(SubmittedFile row, LanguageRegistry.Metadata metadata) {
        row.setIsJava("java".equals(metadata.language()));
        row.setLanguage(metadata.language());
        row.setFileKind(metadata.kind().name());
        row.setReviewable(metadata.reviewable());
        row.setDetectionConfidence(metadata.confidence());
        row.setIgnoreReason(metadata.ignoreReason());
    }

    private SubmissionVO finalizeSubmission(CodeSubmission submission, List<SubmittedFile> files,
                                            long totalSize) {
        long javaCount = files.stream().filter(f -> f.canReview() && f.isRuleTarget()).count();

        for (SubmittedFile row : files) {
            fileMapper.insert(row);
        }

        submission.setFileCount(files.size());
        submission.setJavaFileCount((int) javaCount);
        submission.setTotalSize(totalSize);
        submission.setStatus("READY");
        submission.setErrorMessage(null);
        submissionMapper.updateById(submission);

        List<SubmittedFile> reloaded = fileMapper.selectList(
                new LambdaQueryWrapper<SubmittedFile>().eq(SubmittedFile::getSubmissionId, submission.getId())
                        .orderByAsc(SubmittedFile::getFilePath));
        return toVO(submission, reloaded);
    }

    private void markFailed(Long submissionId, String message) {
        CodeSubmission update = new CodeSubmission();
        update.setId(submissionId);
        update.setStatus("FAILED");
        update.setErrorMessage(message == null ? "处理失败" : truncate(message, 500));
        submissionMapper.updateById(update);
    }

    private void validateZipFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "未选择文件");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        if (!name.toLowerCase().endsWith(".zip")) {
            throw new BizException(ErrorCode.UPLOAD_TYPE_UNSUPPORTED, "仅支持 .zip 压缩包");
        }
        if (file.getSize() > uploadProperties.maxTotalSizeBytes()) {
            throw new BizException(ErrorCode.UPLOAD_TOO_LARGE,
                    "压缩包超过上限 " + uploadProperties.maxTotalSizeBytes() + " 字节");
        }
    }

    private void validateFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "存在空文件");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        if (file.getSize() > uploadProperties.maxFileSizeBytes()) {
            throw new BizException(ErrorCode.UPLOAD_TOO_LARGE,
                    "单个文件超过上限：" + name);
        }
    }

    private void checkTotalSize(long totalSize) {
        if (totalSize > uploadProperties.maxTotalSizeBytes()) {
            throw new BizException(ErrorCode.UPLOAD_TOO_LARGE,
                    "上传总体积超过上限 " + uploadProperties.maxTotalSizeBytes() + " 字节");
        }
    }

    private Path submissionDir(Long submissionId) {
        return storageProperties.rootPath().resolve("submissions").resolve(String.valueOf(submissionId));
    }

    private void cleanupQuietly(Path dir) {
        try {
            if (Files.exists(dir)) {
                try (var walk = Files.walk(dir)) {
                    walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                        try {
                            Files.deleteIfExists(p);
                        } catch (IOException ignored) {
                            // 清理失败不影响主流程
                        }
                    });
                }
            }
        } catch (IOException e) {
            log.warn("清理目录失败 dir={}", dir);
        }
    }

    private String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    private SubmissionVO toVO(CodeSubmission s, List<SubmittedFile> files) {
        List<FileTreeNodeVO> tree = files.stream()
                .map(f -> new FileTreeNodeVO(f.getId(), f.getFilePath(), f.getLineCount(),
                        f.getIsJava(), f.getSizeBytes(), f.languageId(), f.kind(), f.canReview(),
                        f.getDetectionConfidence(), f.getContentHash(), f.getIgnoreReason(), f.getFileName(),
                        f.selectable() ? "NOT_PARSED" : "NOT_APPLICABLE"))
                .toList();
        return new SubmissionVO(s.getId(), s.getProjectId(), s.getSubmitType(), s.getStatus(),
                s.getFileCount(), s.getJavaFileCount(), s.getTotalSize(), s.getErrorMessage(),
                s.getCreatedAt(), tree, files.stream().filter(SubmittedFile::canReview).count());
    }
}
