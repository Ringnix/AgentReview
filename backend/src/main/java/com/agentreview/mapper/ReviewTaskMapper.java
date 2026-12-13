package com.agentreview.mapper;

import com.agentreview.entity.ReviewTask;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ReviewTaskMapper extends BaseMapper<ReviewTask> {
    @Select("SELECT * FROM review_task WHERE id = #{id} FOR UPDATE")
    ReviewTask lockById(Long id);
}
