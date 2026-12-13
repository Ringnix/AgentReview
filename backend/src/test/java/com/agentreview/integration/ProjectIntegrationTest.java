package com.agentreview.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

class ProjectIntegrationTest extends IntegrationTestSupport {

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
    @DisplayName("创建项目并查询详情")
    void shouldCreateAndGetDetail() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "订单服务");

        mockMvc.perform(get("/api/projects/" + projectId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("订单服务"))
                .andExpect(jsonPath("$.data.taskCount").value(0));
    }

    @Test
    @DisplayName("项目列表分页生效且只返回自己的项目")
    void shouldListOnlyOwnProjects() throws Exception {
        String tokenA = registerAndLogin(uniqueUsername(), PASSWORD);
        String tokenB = registerAndLogin(uniqueUsername(), PASSWORD);

        createProject(tokenA, "A项目1");
        createProject(tokenA, "A项目2");
        Long bProjectId = createProject(tokenB, "B项目");

        MvcResult result = mockMvc.perform(get("/api/projects")
                        .param("current", "1").param("pageSize", "10")
                        .header(HttpHeaders.AUTHORIZATION, bearer(tokenA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();

        JsonNode data = dataOf(result);
        assertThat(data.path("total").asLong()).isEqualTo(2L);
        assertThat(data.path("records")).hasSize(2);
        assertThat(data.path("records").toString()).doesNotContain("B项目");

        mockMvc.perform(get("/api/projects/" + bProjectId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(tokenA)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }

    @Test
    @DisplayName("分页参数非法返回 40001")
    void shouldRejectInvalidPageParams() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);

        mockMvc.perform(get("/api/projects")
                        .param("current", "0").param("pageSize", "10")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        mockMvc.perform(get("/api/projects")
                        .param("current", "1").param("pageSize", "500")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    @Test
    @DisplayName("编辑项目生效")
    void shouldUpdateProject() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "旧名称");

        String body = objectMapper.writeValueAsString(Map.of(
                "name", "新名称", "description", "更新后的描述"));
        mockMvc.perform(put("/api/projects/" + projectId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("新名称"))
                .andExpect(jsonPath("$.data.description").value("更新后的描述"));
    }

    @Test
    @DisplayName("删除无关联任务的项目成功")
    void shouldDeleteProject() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "待删除项目");

        mockMvc.perform(delete("/api/projects/" + projectId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mockMvc.perform(get("/api/projects/" + projectId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }

    @Test
    @DisplayName("访问他人项目一律返回 40301，不泄露资源是否存在")
    void shouldNotLeakProjectExistence() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);

        mockMvc.perform(get("/api/projects/99999999")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }

    @Test
    @DisplayName("项目名称为空返回 40001")
    void shouldRejectBlankName() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);

        String body = objectMapper.writeValueAsString(Map.of("name", ""));
        mockMvc.perform(post("/api/projects")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    @Test
    @DisplayName("名称模糊查询生效")
    void shouldFilterByKeyword() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        createProject(token, "支付中心");
        createProject(token, "订单中心");

        MvcResult result = mockMvc.perform(get("/api/projects")
                        .param("keyword", "支付")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode data = dataOf(result);
        assertThat(data.path("total").asLong()).isEqualTo(1L);
        assertThat(data.path("records").get(0).path("name").asText()).isEqualTo("支付中心");
    }
}
