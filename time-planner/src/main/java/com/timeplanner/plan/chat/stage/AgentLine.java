package com.timeplanner.plan.chat.stage;

import java.util.Map;

/**
 * 一条 Agent 消息：content 来自 StageTexts，meta.display 仅用于「当时选了什么」的只读回显
 */
public record AgentLine(String content, Map<String, Object> meta) {

    public static AgentLine of(String content) {
        return new AgentLine(content, null);
    }

    /** 带只读回显（前端渲染成 meta.display 小胶囊，不重放控件） */
    public static AgentLine echo(String content, String display) {
        return new AgentLine(content, display == null ? null : Map.of("display", display));
    }
}
