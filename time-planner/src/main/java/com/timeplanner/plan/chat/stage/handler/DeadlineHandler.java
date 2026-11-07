package com.timeplanner.plan.chat.stage.handler;

import com.timeplanner.plan.chat.ChatDateParser;
import com.timeplanner.plan.chat.ChatSlotCodec;
import com.timeplanner.plan.chat.dto.ChatPendingConfirm;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageHandler;
import com.timeplanner.plan.chat.stage.StageTexts;
import com.timeplanner.plan.chat.stage.Turn;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/**
 * DEADLINE：LLM 完全退出，日期只由 ChatDateParser 产出。
 * 解析成功不直接入槽 —— 先给确认卡片（pendingConfirm），用户点确认才写槽位；
 * 歧义/已过期一律要求重填，不做任何猜测性修正。
 */
@Component
public class DeadlineHandler implements StageHandler {

    @Override
    public ChatStage stage() {
        return ChatStage.DEADLINE;
    }

    @Override
    public void handle(Turn turn) {
        String text = turn.text() == null ? "" : turn.text().trim();
        LocalDate parsed = ChatDateParser.parse(text, turn.today());

        if (parsed == null) {
            turn.say(StageTexts.DEADLINE_RETRY);
            return;
        }
        if (!parsed.isAfter(turn.today())) {
            turn.say(StageTexts.DEADLINE_PAST);
            return;
        }

        ChatPendingConfirm pending = new ChatPendingConfirm(
                ChatPendingConfirm.KIND_DEADLINE, parsed.toString(), ChatDateParser.formatCn(parsed));
        ChatSlotCodec.setPending(turn.slots(), pending);
        turn.say(StageTexts.deadlinePending(pending.getDisplay()), pending.getDisplay());
    }
}
