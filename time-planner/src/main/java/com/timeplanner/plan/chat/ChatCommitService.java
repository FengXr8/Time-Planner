package com.timeplanner.plan.chat;

import com.timeplanner.plan.chat.entity.PlanChatMessage;
import com.timeplanner.plan.chat.entity.PlanChatSession;
import com.timeplanner.plan.chat.stage.AgentLine;
import com.timeplanner.plan.chat.stage.Turn;
import com.timeplanner.plan.mapper.PlanChatMessageMapper;
import com.timeplanner.plan.mapper.PlanChatSessionMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 短事务原子提交（《B1 方案》§4.2-④）
 *
 * 一个事务内同时完成：CAS 会话前进 + 用户消息落库 + 全部 Agent 回复落库。
 * 任一失败整体回滚 —— 会话不前进、历史无残缺、version 未变，客户端可按原阶段安全重放。
 * LLM 调用在事务外（本类不接受任何耗时逻辑）。
 */
@Service
public class ChatCommitService {

    private final PlanChatSessionMapper sessionMapper;
    private final PlanChatMessageMapper messageMapper;

    public ChatCommitService(PlanChatSessionMapper sessionMapper, PlanChatMessageMapper messageMapper) {
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
    }

    /**
     * @param userText        用户原文；confirm 轮传 null（不产生 USER 消息）
     * @param increaseMsgCount true 仅文本轮：msg_count +1（confirm 不计轮数）
     */
    @Transactional(rollbackFor = Exception.class)
    public void commit(PlanChatSession current, Turn turn, String userText,
                       String clientMsgId, boolean increaseMsgCount) {
        int msgCount = (current.getMsgCount() == null ? 0 : current.getMsgCount()) + (increaseMsgCount ? 1 : 0);

        int rows = sessionMapper.casUpdateWithProfile(
                current.getId(),
                current.getVersion(),
                turn.stage().name(),
                ChatSlotCodec.toJson(turn.slots()),
                turn.examProfileJson(),
                current.getPlanId(),
                current.getStatus(),
                turn.degraded(),
                turn.degradeStreak(),
                msgCount);

        if (rows == 0) {
            throw new ChatApiException(409, "会话已更新，请以最新状态为准");
        }

        if (userText != null) {
            PlanChatMessage user = new PlanChatMessage();
            user.setSessionId(current.getId());
            user.setRole(PlanChatMessage.ROLE_USER);
            user.setContent(userText);
            user.setClientMsgId(clientMsgId);
            user.setStage(current.getStage());
            messageMapper.insert(user);
        }

        for (AgentLine line : turn.lines()) {
            PlanChatMessage agent = new PlanChatMessage();
            agent.setSessionId(current.getId());
            agent.setRole(PlanChatMessage.ROLE_AGENT);
            agent.setContent(line.content());
            agent.setStage(turn.stage().name());
            if (line.meta() != null) {
                agent.setMeta(ChatJson.write(line.meta()));
            }
            messageMapper.insert(agent);
        }
    }
}
