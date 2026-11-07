package com.timeplanner.plan.chat.stage.handler;

import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageHandler;
import com.timeplanner.plan.chat.stage.StageTexts;
import com.timeplanner.plan.chat.stage.Turn;
import org.springframework.stereotype.Component;

/**
 * SUBJECT_INFER：同步瞬时阶段（推断在 GOAL_DETAIL 的同一请求内完成，一般不落库）。
 * 保留处理器是为了旧数据/异常中断后仍能自愈：直接把用户引到科目确认。
 */
@Component
public class SubjectInferHandler implements StageHandler {

    @Override
    public ChatStage stage() {
        return ChatStage.SUBJECT_INFER;
    }

    @Override
    public void handle(Turn turn) {
        turn.stage(ChatStage.SUBJECT_CONFIRM);
        turn.say(StageTexts.SUBJECT_ASK);
    }
}
