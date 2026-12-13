package com.agentreview.mapper;

import com.agentreview.entity.SysConfig;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Insert;

@Mapper
public interface SysConfigMapper extends BaseMapper<SysConfig> {
    @Insert("""
            INSERT INTO sys_config (config_key, config_value, updated_by)
            VALUES (#{key}, #{value}, #{userId})
            ON DUPLICATE KEY UPDATE config_value = #{value}, updated_at = CURRENT_TIMESTAMP
            """)
    void savePreference(String key, String value, Long userId);
}
