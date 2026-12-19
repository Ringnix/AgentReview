package com.agentreview.client;

import com.agentreview.common.BizException;
import com.agentreview.common.ErrorCode;
import com.agentreview.config.AiServiceProperties;
import com.fasterxml.jackson.databind.JsonNode;
import java.net.http.HttpClient;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestClientException;

/**
 * AI 服务客户端。
 *
 * <p>使用 Spring 内置的 RestClient，不手写 HTTP 客户端。
 * 共享密钥来自环境变量，不打印到日志。
 */
@Component
public class AiServiceClient {

    private static final Logger log = LoggerFactory.getLogger(AiServiceClient.class);
    private static final String SECRET_HEADER = "X-Shared-Secret";

    private final RestClient restClient;
    public AiServiceClient(AiServiceProperties properties) {
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(properties.connectTimeoutMs())).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofMillis(properties.readTimeoutMs()));
        this.restClient = RestClient.builder()
                .requestFactory(factory)
                .baseUrl(properties.baseUrl())
                .defaultHeader(SECRET_HEADER, properties.sharedSecret())
                .defaultHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    public AiDtos.AiSubmitResponse submit(AiDtos.AiSubmitRequest request) {
        try {
            AiDtos.AiSubmitResponse response = restClient.post()
                    .uri("/internal/reviews")
                    .headers(headers -> {
                        if (request.apiKey() != null) headers.set("X-Review-Api-Key", request.apiKey());
                    })
                    .body(request)
                    .retrieve()
                    .body(AiDtos.AiSubmitResponse.class);
            if (response == null) {
                throw new BizException(ErrorCode.AI_SERVICE_UNAVAILABLE, "AI 服务返回空响应");
            }
            return response;
        } catch (RestClientException e) {
            log.error("提交 AI 评审失败 taskId={} error={}", request.taskId(), e.getClass().getSimpleName());
            throw new BizException(ErrorCode.AI_SERVICE_UNAVAILABLE, "AI 服务不可用");
        }
    }

    /** 查询任务状态；任务不存在时返回 null。 */
    public AiDtos.AiTaskStatus getStatus(Long taskId) {
        try {
            return restClient.get()
                    .uri("/internal/reviews/{taskId}", taskId)
                    .retrieve()
                    .body(AiDtos.AiTaskStatus.class);
        } catch (RestClientException e) {
            log.warn("查询 AI 任务状态失败 taskId={} reason={}", taskId, e.getMessage());
            return null;
        }
    }

    public void cancel(Long taskId) {
        try {
            restClient.post()
                    .uri("/internal/reviews/{taskId}/cancel", taskId)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            log.warn("取消 AI 任务失败 taskId={} reason={}", taskId, e.getMessage());
        }
    }

    public AiDtos.AiHealth health() {
        try {
            return restClient.get()
                    .uri("/internal/health")
                    .retrieve()
                    .body(AiDtos.AiHealth.class);
        } catch (RestClientException e) {
            log.warn("AI 服务健康检查失败 reason={}", e.getMessage());
            return null;
        }
    }

    public JsonNode changeImpact(String operation, Object request) {
        return changeImpact(operation, request, null);
    }

    public JsonNode changeImpact(String operation, Object request, String apiKey) {
        try {
            JsonNode response = restClient.post()
                    .uri("/internal/change-impact/{operation}", operation)
                    .headers(headers -> {
                        if (apiKey != null) headers.set("X-Review-Api-Key", apiKey);
                    })
                    .body(request)
                    .retrieve()
                    .body(JsonNode.class);
            if (response != null) {
                return response;
            }
        } catch (RestClientResponseException error) {
            if (error.getStatusCode().value() == 404) {
                throw new BizException(ErrorCode.REPORT_NOT_FOUND, "变更报告不存在或已过期");
            }
            if (error.getStatusCode().value() == 429) {
                throw new BizException(ErrorCode.TOO_MANY_REQUESTS, "当前有变更报告正在分析，请稍后重试");
            }
            if (error.getStatusCode().value() == 422) {
                JsonNode body = error.getResponseBodyAs(JsonNode.class);
                String detail = body == null ? null : body.path("detail").textValue();
                throw new BizException(ErrorCode.PARAM_INVALID, detail == null ? "变更分析参数无效" : detail);
            }
        } catch (RestClientException error) {
            log.warn("变更分析调用失败 operation={} error={}", operation, error.getClass().getSimpleName());
        }
        throw new BizException(ErrorCode.AI_SERVICE_UNAVAILABLE, "变更分析服务暂不可用");
    }
}
