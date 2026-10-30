package com.timeplanner.plan.dto.suggestion;

import java.util.List;

public record PhaseSuggestion(String name, String goal, List<TaskSuggestion> tasks) {
}
