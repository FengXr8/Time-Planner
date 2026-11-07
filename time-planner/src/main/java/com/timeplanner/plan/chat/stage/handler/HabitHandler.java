package com.timeplanner.plan.chat.stage.handler;

import com.timeplanner.plan.chat.ChatSlotCodec;
import com.timeplanner.plan.chat.llm.ChatLlmService;
import com.timeplanner.plan.chat.llm.HoursExtraction;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageHandler;
import com.timeplanner.plan.chat.stage.StageTexts;
import com.timeplanner.plan.chat.stage.Turn;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * HABIT：LLM② 只抽 amount + unit，换算（每天→每周）与 0.5~70 范围判定都在代码里。
 * 超范围**不静默 clamp**，模板要求重新输入 —— 用户意图不允许被悄悄改掉。
 */
@Component
public class HabitHandler implements StageHandler {

    private static final Pattern HOURS = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(?:个)?\\s*(?:小时|钟头|h|H)");
    private static final Pattern PER_DAY = Pattern.compile("每天|每日|一天|日均");

    private final ChatLlmService llm;

    public HabitHandler(ChatLlmService llm) {
        this.llm = llm;
    }

    @Override
    public ChatStage stage() {
        return ChatStage.HABIT;
    }

    @Override
    public void handle(Turn turn) {
        String text = turn.text() == null ? "" : turn.text().trim();
        BigDecimal weekly = null;

        if (turn.llmAllowed()) {
            HoursExtraction r = llm.extractHours(turn.userId(), text);
            turn.markLlm(r != null);
            if (r != null) {
                if (r.needClarify() && r.amount() == null) {
                    turn.say(StageTexts.HOURS_RETRY);
                    return;
                }
                weekly = ChatSlotCodec.toWeekly(r.amount(), r.unit());
            }
        }
        // LLM 降级 / 未启用：确定性正则兜底，保证离线可走完全流程
        if (weekly == null) {
            weekly = ruleWeekly(text);
        }
        if (weekly == null) {
            turn.say(StageTexts.HOURS_RETRY);
            return;
        }
        if (!ChatSlotCodec.validHours(weekly)) {
            turn.say(StageTexts.hoursOutOfRange(ChatSlotCodec.hoursText(weekly)));
            return;
        }

        ChatSlotCodec.putWeeklyHours(turn.slots(), weekly);
        String shown = ChatSlotCodec.hoursText(weekly);
        turn.stage(ChatStage.ASSESS);
        turn.say(turn.editing() ? StageTexts.hoursUpdated(shown) : StageTexts.hoursOk(shown), shown);
    }

    /** "每周 14 小时" / "每天 2 小时" / "2h/天" */
    public static BigDecimal ruleWeekly(String text) {
        Matcher m = HOURS.matcher(text);
        if (!m.find()) {
            return null;
        }
        BigDecimal amount;
        try {
            amount = new BigDecimal(m.group(1));
        } catch (NumberFormatException e) {
            return null;
        }
        boolean perDay = PER_DAY.matcher(text).find() || text.contains("/天");
        return ChatSlotCodec.toWeekly(amount, perDay ? "DAY" : "WEEK");
    }
}
