package com.agentreview.mapper;

import com.agentreview.entity.CodeSubmission;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface CodeSubmissionMapper extends BaseMapper<CodeSubmission> {
    @Select("SELECT * FROM code_submission WHERE id = #{id} FOR UPDATE")
    CodeSubmission lockById(@Param("id") Long id);
}
