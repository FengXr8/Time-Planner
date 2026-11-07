package com.timeplanner.plan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.timeplanner.plan.chat.entity.PlanChatMessage;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface PlanChatMessageMapper extends BaseMapper<PlanChatMessage> {

    /** 幂等预检 / 重放：会话内唯一（uk_session_client_msg） */
    @Select("SELECT * FROM plan_chat_message WHERE session_id = #{sessionId} AND client_msg_id = #{clientMsgId} LIMIT 1")
    PlanChatMessage selectByClientMsgId(@Param("sessionId") Long sessionId,
                                        @Param("clientMsgId") String clientMsgId);

    @Select("SELECT * FROM plan_chat_message WHERE session_id = #{sessionId} ORDER BY id ASC")
    List<PlanChatMessage> selectBySession(@Param("sessionId") Long sessionId);
}
