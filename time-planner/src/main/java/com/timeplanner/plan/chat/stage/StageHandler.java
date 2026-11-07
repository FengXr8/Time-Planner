package com.timeplanner.plan.chat.stage;

/**
 * 单个阶段对"用户文本"的处理（确定性控件走 ChatConfirmOps，不走这里）
 * 实现类只允许产出 StageTexts 里的话术，禁止拼接模型原文。
 */
public interface StageHandler {

    ChatStage stage();

    void handle(Turn turn);
}
