package com.timeplanner.plan.chat.stage;

import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 阶段 → 处理器注册表（构造期一次性建表，避免每次请求线性查找）
 */
@Component
public class StageHandlerRegistry {

    private final Map<ChatStage, StageHandler> handlers = new EnumMap<>(ChatStage.class);
    private final StageHandler fallback = new StageHandler() {
        @Override
        public ChatStage stage() {
            return ChatStage.IDLE;
        }

        @Override
        public void handle(Turn turn) {
            turn.say(StageTexts.GREETING);
            turn.stage(ChatStage.GOAL_TYPE);
        }
    };

    public StageHandlerRegistry(List<StageHandler> list) {
        for (StageHandler h : list) {
            handlers.put(h.stage(), h);
        }
    }

    public StageHandler get(ChatStage stage) {
        return handlers.getOrDefault(stage, fallback);
    }
}
