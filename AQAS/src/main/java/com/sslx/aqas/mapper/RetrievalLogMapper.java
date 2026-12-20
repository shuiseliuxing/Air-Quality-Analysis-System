package com.sslx.aqas.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sslx.aqas.entity.RetrievalLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface RetrievalLogMapper extends BaseMapper<RetrievalLog> {

    @Select("SELECT date(created_at) AS date, COUNT(*) AS count " +
            "FROM retrieval_log WHERE created_at >= #{start} " +
            "GROUP BY date(created_at) ORDER BY 1")
    List<Map<String, Object>> countDaily(@Param("start") LocalDateTime start);

    @Select("SELECT t.kid AS \"knowledgeId\", kb.title AS title, COUNT(*) AS count " +
            "FROM (SELECT unnest(knowledge_ids) AS kid FROM retrieval_log WHERE created_at >= #{start}) t " +
            "JOIN knowledge_base kb ON kb.id = t.kid " +
            "GROUP BY t.kid, kb.title ORDER BY count DESC LIMIT #{limit}")
    List<Map<String, Object>> topKnowledge(@Param("start") LocalDateTime start, @Param("limit") int limit);

    @Select("SELECT COUNT(*) FROM retrieval_log WHERE created_at >= #{start}")
    long countTotal(@Param("start") LocalDateTime start);

    @Select("SELECT COUNT(*) FROM retrieval_log WHERE created_at >= #{start} " +
            "AND (knowledge_ids IS NULL OR COALESCE(array_length(knowledge_ids, 1), 0) = 0)")
    long countZeroHits(@Param("start") LocalDateTime start);
}