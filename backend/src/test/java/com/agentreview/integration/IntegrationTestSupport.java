package com.agentreview.integration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.agentreview.common.Result;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 集成测试基类。
 *
 * <p>约定：造数只做 INSERT，不执行 DELETE/UPDATE/TRUNCATE；用户名带随机后缀保证唯一。
 * 关闭任务自动提交，由测试显式调用执行器以获得确定性。
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "app.task.auto-submit=false")
abstract class IntegrationTestSupport {

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected ObjectMapper objectMapper;

    @Autowired
    protected com.agentreview.task.ReviewTaskExecutor taskExecutor;

    protected String uniqueUsername() {
        return "t" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    /** 注册并登录，返回 Bearer 令牌。 */
    protected String registerAndLogin(String username, String password) throws Exception {
        String registerBody = objectMapper.writeValueAsString(java.util.Map.of(
                "username", username,
                "password", password));
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .status().isOk());

        return login(username, password);
    }

    protected String login(String username, String password) throws Exception {
        String body = objectMapper.writeValueAsString(java.util.Map.of(
                "username", username,
                "password", password));
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .status().isOk())
                .andReturn();
        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString());
        return root.path("data").path("token").asText();
    }

    protected String bearer(String token) {
        return "Bearer " + token;
    }

    /** 读取响应中的 data 节点。 */
    protected JsonNode dataOf(MvcResult result) throws Exception {
        String content = result.getResponse().getContentAsString();
        Result<?> ignored = objectMapper.readValue(content, Result.class);
        return objectMapper.readTree(content).path("data");
    }

    /** 读取响应中的 code。 */
    protected int codeOf(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("code").asInt();
    }

    /** 含明显问题的样例代码：空 catch 块，规则模式必然产出问题。 */
    protected static final String SAMPLE_BAD_CODE = """
            public class OrderService {
                public int calc(int a, int b) {
                    try {
                        return a / b;
                    } catch (Exception e) {
                    }
                    return 0;
                }
            }
            """;

    protected Long newProject(String token, String name) throws Exception {
        String body = objectMapper.writeValueAsString(java.util.Map.of("name", name));
        MvcResult result = mockMvc.perform(post("/api/projects")
                        .header(org.springframework.http.HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .status().isOk())
                .andReturn();
        return dataOf(result).path("id").asLong();
    }

    protected Long newSnippetSubmission(String token, Long projectId, String fileName, String code)
            throws Exception {
        String body = objectMapper.writeValueAsString(java.util.Map.of(
                "projectId", projectId, "fileName", fileName, "code", code));
        MvcResult result = mockMvc.perform(post("/api/submissions/snippet")
                        .header(org.springframework.http.HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .status().isOk())
                .andReturn();
        return dataOf(result).path("submissionId").asLong();
    }

    protected Long newRuleTask(String token, Long projectId, Long submissionId) throws Exception {
        String body = objectMapper.writeValueAsString(java.util.Map.of(
                "projectId", projectId, "submissionId", submissionId, "reviewMode", "RULE"));
        MvcResult result = mockMvc.perform(post("/api/review-tasks")
                        .header(org.springframework.http.HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .status().isOk())
                .andReturn();
        return dataOf(result).path("taskId").asLong();
    }

    /** 建项目、提交代码、创建规则模式任务并同步执行，返回已完成的任务 ID。 */
    protected Long runRuleTask(String token, String projectName, String code) throws Exception {
        Long projectId = newProject(token, projectName);
        Long submissionId = newSnippetSubmission(token, projectId, "OrderService.java", code);
        Long taskId = newRuleTask(token, projectId, submissionId);
        taskExecutor.execute(taskId);
        return taskId;
    }
}
