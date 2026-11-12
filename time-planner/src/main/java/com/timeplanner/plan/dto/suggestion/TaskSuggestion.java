package com.timeplanner.plan.dto.suggestion;

public record TaskSuggestion(String subject, String title, String completionCriteria, Integer estMinutes, Integer priority) {
}
