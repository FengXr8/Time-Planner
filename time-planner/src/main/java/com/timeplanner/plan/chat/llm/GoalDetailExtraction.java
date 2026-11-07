package com.timeplanner.plan.chat.llm;

/** 参与点②：目标详情抽取（titleSuggestion 只作初稿，用户可在摘要改） */
public record GoalDetailExtraction(String goalDetail, String titleSuggestion,
                                   boolean needClarify, String clarification) {
}
