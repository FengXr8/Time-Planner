package com.timeplanner.plan.chat.stage.handler;

import com.timeplanner.plan.chat.ChatSlotCodec;
import com.timeplanner.plan.chat.stage.ChatStage;
import com.timeplanner.plan.chat.stage.StageHandler;
import com.timeplanner.plan.chat.stage.StageTexts;
import com.timeplanner.plan.chat.stage.Turn;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * SUBJECT_CONFIRM：主通道是多选框（confirm SET_SUBJECTS），
 * 这里兜住"直接用文字增删科目"的输入（确定性解析，零 LLM）。
 */
@Component
public class SubjectConfirmHandler implements StageHandler {

    @Override
    public ChatStage stage() {
        return ChatStage.SUBJECT_CONFIRM;
    }

    @Override
    public void handle(Turn turn) {
        if (turn.text() == null || turn.text().isBlank()) {
            turn.say(StageTexts.SUBJECT_ASK);
            return;
        }
        String text = turn.text().trim();
        List<String> current = new ArrayList<>(ChatSlotCodec.subjects(turn.slots()));

        boolean removeMode = text.matches(".*(删除|删掉|去掉|移除|不要).*");
        boolean addMode = text.matches(".*(添加|新增|加一门|再加|加上|增加).*");
        boolean changed = false;

        if (removeMode) {
            List<String> kept = new ArrayList<>();
            for (String s : current) {
                if (text.contains(s)) {
                    changed = true;
                } else {
                    kept.add(s);
                }
            }
            current = kept;
        }

        if (addMode) {
            String body = text.replaceAll(".*?(?:添加|新增|加一门|再加|加上|增加)[:：]?", "");
            for (String token : body.split("[、,，/;；\\s]+")) {
                String s = token.trim();
                if (s.length() >= 2 && s.length() <= ChatSlotCodec.SUBJECT_MAX && !current.contains(s)) {
                    current.add(s);
                    changed = true;
                }
            }
        }

        if (!changed) {
            turn.say(StageTexts.SUBJECT_ASK);
            return;
        }

        if (!ChatSlotCodec.putSubjects(turn.slots(), current)) {
            turn.say(StageTexts.SUBJECT_ASK);
            return;
        }

        String joined = String.join(" / ", ChatSlotCodec.subjects(turn.slots()));
        turn.stage(ChatStage.DEADLINE);
        turn.say(turn.editing() ? StageTexts.subjectUpdated(joined) : StageTexts.subjectOk(joined), joined);
    }
}
