package com.agentreview.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.agentreview.common.BizException;
import com.agentreview.common.ErrorCode;
import com.agentreview.config.UploadProperties;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ZipSafeExtractorTest {

    private static final UploadProperties DEFAULT_PROPS =
            new UploadProperties(50, 262144L, 10485760L, 52428800L, 2000);

    private final ZipSafeExtractor extractor = new ZipSafeExtractor(DEFAULT_PROPS);

    @Test
    @DisplayName("正常压缩包可以解压并统计文件")
    void shouldExtractNormalZip(@TempDir Path tempDir) throws IOException {
        Path zip = createZip(tempDir.resolve("ok.zip"), List.of(
                new Entry("src/Main.java", "public class Main {}"),
                new Entry("src/Util.java", "public class Util {}")));

        ZipSafeExtractor.ExtractResult result = extractor.extract(zip, tempDir.resolve("out"));

        assertThat(result.files()).hasSize(2);
        assertThat(result.totalBytes()).isPositive();
        assertThat(Files.exists(tempDir.resolve("out/src/Main.java"))).isTrue();
    }

    @Test
    @DisplayName("包含路径穿越条目的压缩包被整体拒绝")
    void shouldRejectPathTraversal(@TempDir Path tempDir) throws IOException {
        Path zip = createZip(tempDir.resolve("evil.zip"), List.of(
                new Entry("../escaped.txt", "boom")));

        assertThatThrownBy(() -> extractor.extract(zip, tempDir.resolve("out")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.ZIP_UNSAFE);

        assertThat(Files.exists(tempDir.resolve("escaped.txt"))).isFalse();
    }

    @Test
    @DisplayName("包含绝对路径条目的压缩包被拒绝")
    void shouldRejectAbsolutePath(@TempDir Path tempDir) throws IOException {
        Path zip = createZip(tempDir.resolve("abs.zip"), List.of(
                new Entry("/etc/passwd", "boom")));

        assertThatThrownBy(() -> extractor.extract(zip, tempDir.resolve("out")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.ZIP_UNSAFE);
    }

    @Test
    @DisplayName("单文件超过上限时拒绝")
    void shouldRejectOversizedFile(@TempDir Path tempDir) throws IOException {
        UploadProperties strict = new UploadProperties(50, 16L, 10485760L, 52428800L, 2000);
        ZipSafeExtractor strictExtractor = new ZipSafeExtractor(strict);
        Path zip = createZip(tempDir.resolve("big.zip"), List.of(
                new Entry("Big.java", "x".repeat(1024))));

        assertThatThrownBy(() -> strictExtractor.extract(zip, tempDir.resolve("out")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.UPLOAD_TOO_LARGE);
    }

    @Test
    @DisplayName("条目数超过上限时拒绝")
    void shouldRejectTooManyEntries(@TempDir Path tempDir) throws IOException {
        UploadProperties strict = new UploadProperties(50, 262144L, 10485760L, 52428800L, 1);
        ZipSafeExtractor strictExtractor = new ZipSafeExtractor(strict);
        Path zip = createZip(tempDir.resolve("many.zip"), List.of(
                new Entry("A.java", "a"),
                new Entry("B.java", "b")));

        assertThatThrownBy(() -> strictExtractor.extract(zip, tempDir.resolve("out")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.UPLOAD_TOO_LARGE);
    }

    @Test
    @DisplayName("解压后总体积超过上限时拒绝（压缩炸弹防护）")
    void shouldRejectZipBomb(@TempDir Path tempDir) throws IOException {
        UploadProperties strict = new UploadProperties(50, 262144L, 10485760L, 32L, 2000);
        ZipSafeExtractor strictExtractor = new ZipSafeExtractor(strict);
        Path zip = createZip(tempDir.resolve("bomb.zip"), List.of(
                new Entry("A.java", "x".repeat(64)),
                new Entry("B.java", "y".repeat(64))));

        assertThatThrownBy(() -> strictExtractor.extract(zip, tempDir.resolve("out")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.UPLOAD_TOO_LARGE);
    }

    @Test
    @DisplayName("空压缩包被拒绝")
    void shouldRejectEmptyZip(@TempDir Path tempDir) throws IOException {
        Path zip = createZip(tempDir.resolve("empty.zip"), List.of());

        assertThatThrownBy(() -> extractor.extract(zip, tempDir.resolve("out")))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.ZIP_UNSAFE);
    }

    @Test
    @DisplayName("路径安全判断：正常相对路径通过")
    void shouldAcceptSafePath(@TempDir Path tempDir) {
        assertThat(ZipSafeExtractor.isInside(tempDir, "src/Main.java")).isTrue();
        assertThat(ZipSafeExtractor.isInside(tempDir, "Main.java")).isTrue();
    }

    @Test
    @DisplayName("路径安全判断：穿越与绝对路径不通过")
    void shouldRejectUnsafePath(@TempDir Path tempDir) {
        assertThat(ZipSafeExtractor.isInside(tempDir, "../escape.txt")).isFalse();
        assertThat(ZipSafeExtractor.isInside(tempDir, "a/../../escape.txt")).isFalse();
        assertThat(ZipSafeExtractor.isInside(tempDir, "/etc/passwd")).isFalse();
    }

    @Test
    @DisplayName("目录条目不计入文件列表")
    void shouldSkipDirectoryEntries(@TempDir Path tempDir) throws IOException {
        Path zip = tempDir.resolve("dir.zip");
        try (OutputStream fos = Files.newOutputStream(zip);
             ZipArchiveOutputStream zos = new ZipArchiveOutputStream(fos)) {
            zos.putArchiveEntry(new ZipArchiveEntry("src/"));
            zos.closeArchiveEntry();
            zos.putArchiveEntry(new ZipArchiveEntry("src/Main.java"));
            zos.write("public class Main {}".getBytes(StandardCharsets.UTF_8));
            zos.closeArchiveEntry();
        }

        ZipSafeExtractor.ExtractResult result = extractor.extract(zip, tempDir.resolve("out"));

        assertThat(result.files()).hasSize(1);
        assertThat(result.files().get(0).relativePath()).isEqualTo("src/Main.java");
    }

    @Test
    void rejectsUnixSymlinkFromCentralDirectory(@TempDir Path tempDir) throws IOException {
        Path zip = tempDir.resolve("link.zip");
        try (var out = new ZipArchiveOutputStream(zip)) {
            ZipArchiveEntry link = new ZipArchiveEntry("src/local.py");
            link.setUnixMode(0120777);
            out.putArchiveEntry(link);
            out.write("sample.py".getBytes(StandardCharsets.UTF_8));
            out.closeArchiveEntry();
        }
        assertThatThrownBy(() -> extractor.extract(zip, tempDir.resolve("out")))
                .isInstanceOf(BizException.class)
                .extracting(error -> ((BizException) error).getErrorCode())
                .isEqualTo(ErrorCode.ZIP_UNSAFE);
        assertThat(tempDir.resolve("out/src/local.py")).doesNotExist();
    }

    @Test
    void rejectsDuplicatePathsInsteadOfOverwriting(@TempDir Path tempDir) throws IOException {
        Path zip = createZip(tempDir.resolve("duplicate.zip"),
                List.of(new Entry("src/main.py", "first"), new Entry("src/main.py", "second")));
        assertThatThrownBy(() -> extractor.extract(zip, tempDir.resolve("out")))
                .isInstanceOf(BizException.class)
                .extracting(error -> ((BizException) error).getErrorCode())
                .isEqualTo(ErrorCode.ZIP_UNSAFE);
        assertThat(Files.readString(tempDir.resolve("out/src/main.py"))).isEqualTo("first");
    }

    private record Entry(String name, String content) {
    }

    private Path createZip(Path zipPath, List<Entry> entries) throws IOException {
        try (OutputStream fos = Files.newOutputStream(zipPath);
             ZipArchiveOutputStream zos = new ZipArchiveOutputStream(fos)) {
            for (Entry entry : entries) {
                ZipArchiveEntry archiveEntry = new ZipArchiveEntry(entry.name());
                zos.putArchiveEntry(archiveEntry);
                zos.write(entry.content().getBytes(StandardCharsets.UTF_8));
                zos.closeArchiveEntry();
            }
        }
        return zipPath;
    }
}
