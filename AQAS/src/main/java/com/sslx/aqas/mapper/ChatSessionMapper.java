package com.sslx.aqas.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sslx.aqas.entity.ChatSession;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ChatSessionMapper extends BaseMapper<ChatSession> {

    @Update("UPDATE chat_session SET title = #{title}, updated_at = CURRENT_TIMESTAMP WHERE id = #{id}")
    int updateTitle(ChatSession session);

    @Update("UPDATE chat_session SET updated_at = CURRENT_TIMESTAMP WHERE id = #{id}")
    int touchUpdatedAt(Long id);
}
