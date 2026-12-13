package com.agentreview.service;

import com.agentreview.entity.SysConfig;
import com.agentreview.mapper.SysConfigMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;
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

    public SysConfigService(SysConfigMapper configMapper) {
        this.configMapper = configMapper;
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

    public String aiModeUnavailableReason() {
        return aiModeAvailable() ? null : "未配置环境变量 GLM_API_KEY，AI 模式不可用";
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

    public record ProviderOption(Provider provider, String credential, boolean configured) {}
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
        return new ModelSettings(selectedModel(userId), Arrays.stream(Provider.values())
                .map(p -> new ProviderOption(p, p.credential(), p.configured())).toList());
    }

    public ModelSettings saveModel(Long userId, ModelChoice choice) {
        if (choice.provider() == null || choice.model() == null
                || !choice.model().matches("[A-Za-z0-9][A-Za-z0-9._:/-]{0,119}")) {
            throw new BizException(ErrorCode.PARAM_INVALID, "请选择提供方并填写有效的模型 ID");
        }
        configMapper.savePreference("review_model." + userId, choice.snapshot(), userId);
        return modelSettings(userId);
    }

    public void requireConfigured(ModelChoice model) {
        if (!model.provider().configured()) {
            throw new BizException(ErrorCode.MODE_UNAVAILABLE, "请配置环境变量 " + model.provider().credential());
        }
    }
}
