package com.sslx.aqas.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sslx.aqas.entity.AiCallLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface AiCallLogMapper extends BaseMapper<AiCallLog> {

    @Select("SELECT date(created_at) AS date, " +
            "COALESCE(SUM(total_tokens),0) AS \"totalTokens\", " +
            "COALESCE(SUM(prompt_tokens),0) AS \"promptTokens\", " +
            "COALESCE(SUM(completion_tokens),0) AS \"completionTokens\" " +
            "FROM ai_call_log WHERE created_at >= #{start} " +
            "GROUP BY date(created_at) ORDER BY 1")
    List<Map<String, Object>> sumTokensDaily(@Param("start") LocalDateTime start);
}