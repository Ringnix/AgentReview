package com.agentreview.service;

import com.agentreview.entity.SysConfig;
import com.agentreview.mapper.SysConfigMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.agentreview.common.BizException;
import com.agentreview.common.ErrorCode;
import java.util.Arrays;
import java.util.List;

/**
 * 系统非敏感配置读取。
 *
 * <p>本服务只读写 {@code sys_config} 表，该表严禁存储任何密钥或密码。
 */
@Service
public class SysConfigService {

    public static final String KEY_DEFAULT_REVIEW_MODE = "default_review_mode";
    public static final String KEY_GLM_MODEL = "glm_model";

    private final SysConfigMapper configMapper;

    private final ReviewCredentialStore credentials;

    public SysConfigService(SysConfigMapper configMapper, ReviewCredentialStore credentials) {
        this.configMapper = configMapper;
        this.credentials = credentials;
    }

    public String getValue(String key) {
        SysConfig config = configMapper.selectOne(
                new LambdaQueryWrapper<SysConfig>().eq(SysConfig::getConfigKey, key));
        return config == null ? null : config.getConfigValue();
    }

    public String getValue(String key, String defaultValue) {
        String value = getValue(key);
        return value == null || value.isBlank() ? defaultValue : value;
    }

    /** 系统默认评审模式：RULE 或 AI。 */
    public String defaultReviewMode() {
        String mode = getValue(KEY_DEFAULT_REVIEW_MODE, "AI");
        return "RULE".equalsIgnoreCase(mode) ? "RULE" : "AI";
    }

    /**
     * AI 模式是否可用：取决于环境变量 GLM_API_KEY 是否已配置。
     *
     * <p>只返回布尔值，绝不返回密钥本身或其片段。
     */
    public boolean aiModeAvailable() {
        String key = System.getenv("GLM_API_KEY");
        return key != null && !key.isBlank();
    }

    public enum Provider {
        GLM, DEEPSEEK, OPENAI;

        public String credential() { return name() + "_API_KEY"; }

        public boolean configured() {
            String key = System.getenv(credential());
            return key != null && !key.isBlank();
        }
    }

    public record ModelChoice(Provider provider, String model) {
        public String snapshot() { return provider.name() + ":" + model; }
    }

    public record ModelUpdate(Provider provider, String model,
                              @JsonProperty(access = JsonProperty.Access.WRITE_ONLY) String apiKey,
                              boolean removeApiKey) {
        @Override
        public String toString() { return "ModelUpdate[provider=" + provider + ", model=" + model + "]"; }
    }

    public record ProviderOption(Provider provider, String credential, boolean configured, boolean personalKey) {}
    public record ModelSettings(ModelChoice selected, List<ProviderOption> providers) {}

    public ModelChoice readChoice(String snapshot) {
        if (snapshot == null) {
            return new ModelChoice(Provider.GLM, System.getenv().getOrDefault(
                    "GLM_MODEL", getValue(KEY_GLM_MODEL, "glm-4-flash")));
        }
        String[] parts = snapshot.split(":", 2);
        return new ModelChoice(Provider.valueOf(parts[0]), parts[1]);
    }

    public ModelChoice selectedModel(Long userId) {
        return readChoice(getValue("review_model." + userId));
    }

    public ModelSettings modelSettings(Long userId) {
        var saved = credentials.providers(userId);
        return new ModelSettings(selectedModel(userId), Arrays.stream(Provider.values())
                .map(p -> new ProviderOption(p, p.credential(), saved.contains(p.name()) || p.configured(),
                        saved.contains(p.name()))).toList());
    }

    @Transactional
    public ModelSettings saveModel(Long userId, ModelUpdate update) {
        var choice = new ModelChoice(update.provider(), update.model());
        if (choice.provider() == null || choice.model() == null
                || !choice.model().matches("[A-Za-z0-9][A-Za-z0-9._:/-]{0,119}")) {
            throw new BizException(ErrorCode.PARAM_INVALID, "请选择提供方并填写有效的模型 ID");
        }
        String apiKey = update.apiKey() == null ? "" : update.apiKey().strip();
        if (!apiKey.isEmpty() && (update.removeApiKey() || !apiKey.matches("[!-~]{1,2048}"))) {
            throw new BizException(ErrorCode.PARAM_INVALID, "请输入有效的 API Key，或选择移除已保存的密钥");
        }
        configMapper.savePreference("review_model." + userId, choice.snapshot(), userId);
        if (update.removeApiKey()) {
            credentials.remove(userId, choice.provider().name());
        } else if (!apiKey.isEmpty()) {
            credentials.save(userId, choice.provider().name(), apiKey);
        }
        return modelSettings(userId);
    }

    public boolean configured(Long userId, Provider provider) {
        return credentials.contains(userId, provider.name()) || provider.configured();
    }

    public String personalApiKey(Long userId, String snapshot) {
        return snapshot == null ? null : credentials.read(userId, readChoice(snapshot).provider().name());
    }

    public void requireConfigured(Long userId, ModelChoice model) {
        if (!configured(userId, model.provider())) {
            throw new BizException(ErrorCode.MODE_UNAVAILABLE, "请在系统设置中为当前提供方填写 API Key");
        }
    }
}
