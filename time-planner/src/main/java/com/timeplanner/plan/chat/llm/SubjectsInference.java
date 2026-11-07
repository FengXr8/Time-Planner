package com.timeplanner.plan.chat.llm;

import java.util.List;

/** 参与点①：科目推断输出（LLM 只给候选，入槽前由 ChatSlotCodec 逐项校验） */
public record SubjectsInference(List<String> subjects, String basis) {
}
