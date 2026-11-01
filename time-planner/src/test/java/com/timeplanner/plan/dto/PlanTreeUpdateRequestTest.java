package com.timeplanner.plan.dto;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * PlanTreeUpdateRequest 参数校验（模块 E 联调补充）
 * 用注解校验器直接验证，不依赖 Spring 上下文
 */
class PlanTreeUpdateRequestTest {

    private static final Validator VALIDATOR =
            Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    @DisplayName("截止日期早于今天：校验拒绝")
    void pastDeadlineRejected() {
        PlanTreeUpdateRequest req = validRequest();
        req.setDeadline(LocalDate.now().minusDays(1));

        assertThat(VALIDATOR.validate(req)).isNotEmpty();
    }

    @Test
    @DisplayName("截止日期为今天：校验拒绝")
    void todayDeadlineRejected() {
        PlanTreeUpdateRequest req = validRequest();
        req.setDeadline(LocalDate.now());

        assertThat(VALIDATOR.validate(req)).isNotEmpty();
    }

    @Test
    @DisplayName("截止日期为明天：校验通过")
    void tomorrowDeadlineAccepted() {
        PlanTreeUpdateRequest req = validRequest();
        req.setDeadline(LocalDate.now().plusDays(1));

        assertThat(VALIDATOR.validate(req)).isEmpty();
    }

    @Test
    @DisplayName("每周投入超过 70 小时：校验拒绝")
    void weeklyHoursTooLarge() {
        PlanTreeUpdateRequest req = validRequest();
        req.setWeeklyHours(new BigDecimal("100"));

        assertThat(VALIDATOR.validate(req)).isNotEmpty();
    }

    private PlanTreeUpdateRequest validRequest() {
        PlanTreeUpdateRequest req = new PlanTreeUpdateRequest();
        PlanTreeUpdateRequest.Task task = new PlanTreeUpdateRequest.Task();
        task.setSubject("数学");
        task.setTitle("第一章");
        task.setEstMinutes(60);
        task.setPriority(1);
        PlanTreeUpdateRequest.Phase phase = new PlanTreeUpdateRequest.Phase();
        phase.setName("基础阶段");
        phase.setTasks(List.of(task));
        req.setPhases(List.of(phase));
        return req;
    }
}
