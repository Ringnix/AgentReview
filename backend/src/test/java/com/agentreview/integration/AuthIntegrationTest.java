package com.agentreview.integration;

import static org.assertj.core.api.Assertions.assertThat;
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

class AuthIntegrationTest extends IntegrationTestSupport {

    private static final String PASSWORD = "Passw0rd!123";

    @Test
    @DisplayName("注册后登录成功并可获取当前用户")
    void shouldRegisterLoginAndGetProfile() throws Exception {
        String username = uniqueUsername();

        String body = objectMapper.writeValueAsString(Map.of(
                "username", username, "password", PASSWORD, "displayName", "测试用户"));
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.username").value(username));

        String token = login(username, PASSWORD);
        assertThat(token).isNotBlank();

        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.username").value(username))
                .andExpect(jsonPath("$.data.role").value("USER"));
    }

    @Test
    @DisplayName("未携带令牌访问受保护接口返回 40101")
    void shouldRejectWithoutToken() throws Exception {
        mockMvc.perform(get("/api/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));
    }

    @Test
    @DisplayName("无效令牌返回 40101")
    void shouldRejectInvalidToken() throws Exception {
        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer not-a-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));
    }

    @Test
    @DisplayName("重复用户名注册返回 40901")
    void shouldRejectDuplicateUsername() throws Exception {
        String username = uniqueUsername();
        String body = objectMapper.writeValueAsString(Map.of(
                "username", username, "password", PASSWORD));

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(40901));
    }

    @Test
    @DisplayName("密码错误返回 40103，且不区分账号是否存在")
    void shouldRejectWrongPassword() throws Exception {
        String username = uniqueUsername();
        String body = objectMapper.writeValueAsString(Map.of(
                "username", username, "password", PASSWORD));
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());

        String wrongBody = objectMapper.writeValueAsString(Map.of(
                "username", username, "password", "WrongPass123"));
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(wrongBody))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40103));

        String notExistBody = objectMapper.writeValueAsString(Map.of(
                "username", uniqueUsername(), "password", PASSWORD));
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(notExistBody))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40103));
    }

    @Test
    @DisplayName("参数校验失败返回 40001")
    void shouldRejectInvalidParams() throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "username", "ab", "password", "123"));

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    @Test
    @DisplayName("修改个人资料生效")
    void shouldUpdateProfile() throws Exception {
        String username = uniqueUsername();
        String token = registerAndLogin(username, PASSWORD);

        String body = objectMapper.writeValueAsString(Map.of(
                "email", "user@example.com", "displayName", "新名字"));
        mockMvc.perform(put("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayName").value("新名字"))
                .andExpect(jsonPath("$.data.email").value("user@example.com"));
    }

    @Test
    @DisplayName("修改密码后旧密码失效、新密码可用")
    void shouldChangePassword() throws Exception {
        String username = uniqueUsername();
        String token = registerAndLogin(username, PASSWORD);
        String newPassword = "NewPassw0rd!";

        String body = objectMapper.writeValueAsString(Map.of(
                "oldPassword", PASSWORD, "newPassword", newPassword));
        mockMvc.perform(put("/api/users/me/password")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());

        String oldBody = objectMapper.writeValueAsString(Map.of(
                "username", username, "password", PASSWORD));
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(oldBody))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40103));

        assertThat(login(username, newPassword)).isNotBlank();
    }

    @Test
    @DisplayName("原密码错误时修改密码被拒绝")
    void shouldRejectChangePasswordWithWrongOldPassword() throws Exception {
        String username = uniqueUsername();
        String token = registerAndLogin(username, PASSWORD);

        String body = objectMapper.writeValueAsString(Map.of(
                "oldPassword", "WrongOld123", "newPassword", "NewPassw0rd!"));
        mockMvc.perform(put("/api/users/me/password")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40103));
    }

    @Test
    @DisplayName("退出登录后原令牌失效")
    void shouldInvalidateTokenAfterLogout() throws Exception {
        String username = uniqueUsername();
        String token = registerAndLogin(username, PASSWORD);

        mockMvc.perform(post("/api/auth/logout").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));
    }

    @Test
    @DisplayName("登录响应不包含密码哈希等敏感字段")
    void shouldNotLeakSensitiveFields() throws Exception {
        String username = uniqueUsername();
        registerAndLogin(username, PASSWORD);

        String body = objectMapper.writeValueAsString(Map.of(
                "username", username, "password", PASSWORD));
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn();

        String content = result.getResponse().getContentAsString();
        assertThat(content).doesNotContain("passwordHash").doesNotContain(PASSWORD);

        JsonNode user = objectMapper.readTree(content).path("data").path("user");
        assertThat(user.has("passwordHash")).isFalse();
    }
}
