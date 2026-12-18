package com.agentreview.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

class SubmissionIntegrationTest extends IntegrationTestSupport {

    private static final String PASSWORD = "Passw0rd!123";

    private Long createProject(String token, String name) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of("name", name));
        MvcResult result = mockMvc.perform(post("/api/projects")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn();
        return dataOf(result).path("id").asLong();
    }

    @Test
    void discardsOnlyUnusedOwnedSubmission() throws Exception {
        String owner = registerAndLogin(uniqueUsername(), PASSWORD);
        String other = registerAndLogin(uniqueUsername(), PASSWORD);
        Long project = createProject(owner, "提交撤销");
        long unused = uploadJava(owner, project);
        mockMvc.perform(delete("/api/submissions/{id}", unused).header(HttpHeaders.AUTHORIZATION, bearer(other)))
                .andExpect(status().isForbidden());
        for (int attempt = 0; attempt < 2; attempt++) {
            mockMvc.perform(delete("/api/submissions/{id}", unused).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                    .andExpect(status().isOk());
        }
        mockMvc.perform(get("/api/submissions/{id}", unused).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isForbidden());

        long used = uploadJava(owner, project);
        mockMvc.perform(post("/api/review-tasks").header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "projectId", project, "submissionId", used, "reviewMode", "RULE"))))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/submissions/{id}", used).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isUnprocessableEntity());
        mockMvc.perform(get("/api/submissions/{id}", used).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk());
    }

    private long uploadJava(String token, Long project) throws Exception {
        var file = new MockMultipartFile("files", "Demo.java", "text/plain",
                "class Demo {}".getBytes(StandardCharsets.UTF_8));
        MvcResult response = mockMvc.perform(multipart("/api/submissions/files").file(file)
                        .param("projectId", project.toString()).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk()).andReturn();
        return dataOf(response).path("submissionId").asLong();
    }

    @Test
    @DisplayName("提交代码片段并读取文件内容")
    void shouldSubmitSnippetAndReadContent() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "片段项目");

        String code = "public class OrderService {\n    public int f(String s) {\n        return s.length();\n    }\n}";
        String body = objectMapper.writeValueAsString(Map.of(
                "projectId", projectId, "fileName", "OrderService.java", "code", code));

        MvcResult result = mockMvc.perform(post("/api/submissions/snippet")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.submitType").value("SNIPPET"))
                .andExpect(jsonPath("$.data.status").value("READY"))
                .andExpect(jsonPath("$.data.javaFileCount").value(1))
                .andReturn();

        JsonNode data = dataOf(result);
        Long submissionId = data.path("submissionId").asLong();
        Long fileId = data.path("fileTree").get(0).path("fileId").asLong();
        assertThat(data.path("fileTree").get(0).path("lineCount").asInt()).isEqualTo(5);

        mockMvc.perform(get("/api/submissions/" + submissionId + "/files/" + fileId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.contentTruncated").value(false))
                .andExpect(jsonPath("$.data.content").value(code));
    }

    @Test
    @DisplayName("片段文件名非 .java 时返回 40003")
    void shouldRejectNonJavaSnippet() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "片段项目");

        String body = objectMapper.writeValueAsString(Map.of(
                "projectId", projectId, "fileName", "notes.txt", "code", "hello"));
        mockMvc.perform(post("/api/submissions/snippet")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40003));
    }

    @Test
    @DisplayName("上传 Java 文件成功并识别为 Java")
    void shouldUploadJavaFiles() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "文件项目");

        MockMultipartFile file = new MockMultipartFile(
                "files", "Main.java", "text/plain",
                "public class Main {}".getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(multipart("/api/submissions/files")
                        .file(file)
                        .param("projectId", String.valueOf(projectId))
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.submitType").value("FILES"))
                .andExpect(jsonPath("$.data.javaFileCount").value(1));
    }

    @Test
    @DisplayName("上传 Python 与未知文件时保留路径与分类")
    void shouldClassifyNonJavaUpload() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "多语言文件项目");
        MockMultipartFile python = new MockMultipartFile(
                "files", "src/main.py", "text/plain", "print(1)".getBytes(StandardCharsets.UTF_8));
        MockMultipartFile notes = new MockMultipartFile(
                "files", "notes.txt", "text/plain", "hello".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/submissions/files")
                        .file(python).file(notes)
                        .param("projectId", String.valueOf(projectId))
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.javaFileCount").value(0))
                .andExpect(jsonPath("$.data.reviewableFileCount").value(1))
                .andExpect(jsonPath("$.data.fileTree[0].fileKind").value("UNKNOWN"))
                .andExpect(jsonPath("$.data.fileTree[1].language").value("python"))
                .andExpect(jsonPath("$.data.fileTree[1].path").value("src/main.py"));
    }

    @Test
    @DisplayName("上传正常 ZIP 成功并统计 Java 文件")
    void shouldUploadZip() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "ZIP 项目");

        byte[] zip = buildZip(Map.of(
                "src/Main.java", "public class Main {}",
                "src/Util.java", "public class Util {}",
                "README.md", "# readme",
                "app/handler.py", "print(1)",
                "ui/index.ts", "export const ready = true",
                "application.yml", "server: {}",
                "package.json", "{\"name\":\"sample\"}",
                "node_modules/pkg/index.js", "export default 1",
                ".gitignore", "local.py",
                "local.py", "print(0)"));

        MockMultipartFile file = new MockMultipartFile(
                "file", "project.zip", "application/zip", zip);

        mockMvc.perform(multipart("/api/submissions/zip")
                        .file(file)
                        .param("projectId", String.valueOf(projectId))
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.submitType").value("ZIP"))
                .andExpect(jsonPath("$.data.fileCount").value(10))
                .andExpect(jsonPath("$.data.javaFileCount").value(2))
                .andExpect(jsonPath("$.data.reviewableFileCount").value(4));
    }

    @Test
    @DisplayName("含路径穿越条目的 ZIP 被拒绝")
    void shouldRejectTraversalZip() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "恶意 ZIP 项目");

        byte[] zip = buildZip(Map.of("../escaped.java", "boom"));
        MockMultipartFile file = new MockMultipartFile(
                "file", "evil.zip", "application/zip", zip);

        mockMvc.perform(multipart("/api/submissions/zip")
                        .file(file)
                        .param("projectId", String.valueOf(projectId))
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40005));
    }

    @Test
    @DisplayName("无 Java 的混合项目可提交，但无法运行 Java 规则")
    void shouldUploadZipWithoutJavaAndRejectRuleTask() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "无 Java 项目");

        byte[] zip = buildZip(Map.of("README.md", "# readme",
                "app/handler.py", "print(1)",
                "ui/index.ts", "export const ready = true",
                "application.yml", "server: {}",
                "package.json", "{\"name\":\"sample\"}",
                "node_modules/pkg/index.js", "export default 1",
                ".gitignore", "local.py",
                "local.py", "print(0)"));
        MockMultipartFile file = new MockMultipartFile(
                "file", "nojava.zip", "application/zip", zip);

        MvcResult upload = mockMvc.perform(multipart("/api/submissions/zip")
                        .file(file)
                        .param("projectId", String.valueOf(projectId))
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reviewableFileCount").value(2))
                .andReturn();
        mockMvc.perform(post("/api/review-tasks")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("projectId", projectId,
                                "submissionId", dataOf(upload).path("submissionId").asLong(), "reviewMode", "RULE"))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value(42204));
    }

    @Test
    @DisplayName("非 .zip 后缀返回 40003")
    void shouldRejectNonZipFile() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "项目");

        MockMultipartFile file = new MockMultipartFile(
                "file", "project.tar", "application/octet-stream", new byte[]{1, 2, 3});

        mockMvc.perform(multipart("/api/submissions/zip")
                        .file(file)
                        .param("projectId", String.valueOf(projectId))
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40003));
    }

    @Test
    @DisplayName("不能访问他人提交")
    void shouldRejectOtherUsersSubmission() throws Exception {
        String tokenA = registerAndLogin(uniqueUsername(), PASSWORD);
        String tokenB = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(tokenA, "A 项目");

        String body = objectMapper.writeValueAsString(Map.of(
                "projectId", projectId, "fileName", "A.java", "code", "class A {}"));
        MvcResult result = mockMvc.perform(post("/api/submissions/snippet")
                        .header(HttpHeaders.AUTHORIZATION, bearer(tokenA))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn();
        Long submissionId = dataOf(result).path("submissionId").asLong();

        mockMvc.perform(get("/api/submissions/" + submissionId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(tokenB)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }

    @Test
    @DisplayName("不能向他人项目提交代码")
    void shouldRejectSubmitToOthersProject() throws Exception {
        String tokenA = registerAndLogin(uniqueUsername(), PASSWORD);
        String tokenB = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(tokenA, "A 项目");

        String body = objectMapper.writeValueAsString(Map.of(
                "projectId", projectId, "fileName", "A.java", "code", "class A {}"));
        mockMvc.perform(post("/api/submissions/snippet")
                        .header(HttpHeaders.AUTHORIZATION, bearer(tokenB))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }

    private byte[] buildZip(Map<String, String> entries) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipArchiveOutputStream zos = new ZipArchiveOutputStream(bos)) {
            for (Map.Entry<String, String> e : entries.entrySet()) {
                zos.putArchiveEntry(new ZipArchiveEntry(e.getKey()));
                zos.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                zos.closeArchiveEntry();
            }
        }
        return bos.toByteArray();
    }
}
