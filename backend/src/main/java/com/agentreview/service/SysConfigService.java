package com.agentreview.service;

import com.agentreview.entity.SysConfig;
import com.agentreview.mapper.SysConfigMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;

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
}
