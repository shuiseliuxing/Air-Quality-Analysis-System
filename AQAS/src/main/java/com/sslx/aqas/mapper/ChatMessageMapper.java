package com.sslx.aqas.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sslx.aqas.entity.ChatMessage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface ChatMessageMapper extends BaseMapper<ChatMessage> {

    @Select("<script>" +
            "SELECT DISTINCT ON (session_id) id, session_id, content, created_at " +
            "FROM chat_message " +
            "WHERE session_id IN " +
            "<foreach collection='sessionIds' item='sid' open='(' separator=',' close=')'>#{sid}</foreach> " +
            "ORDER BY session_id, created_at DESC, id DESC" +
            "</script>")
    List<ChatMessage> findLatestBySessionIds(@Param("sessionIds") List<Long> sessionIds);
}
