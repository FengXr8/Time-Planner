package com.timeplanner.job;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.timeplanner.plan.entity.StudyPlan;
import com.timeplanner.plan.mapper.StudyPlanMapper;
import com.timeplanner.plan.service.PlanGenerateService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 学习计划生成超时兜底：扫描 GENERATING 状态超过阈值的计划，标记为 FAILED。
 *
 * 阈值基于 updated_at 而非 created_at：对话通道的 FAILED 重试与死任务接管会复用同一个计划行，
 * 若按创建时间判定，任何创建超过阈值的计划一重试就会被立即判死。状态每次进入 GENERATING 时
 * 都会显式刷新 updated_at，因此它是"本轮生成开始时间"的可靠近似。
 *
 * 默认 15 分钟，必须同时满足：大于 LLM 最坏合法链（约 7.6 分钟）、小于对话租约（20 分钟）。
 * 另加租约存活保护：generation_lease_until 未到期的计划一律跳过，避免配置调小后误杀。
 *
 * 仅清理未删除（deleted=0）的记录；标记 FAILED 复用 PlanGenerateService.markFailed，
 * 不清理阶段/任务（FAILED 计划保留生成产物供用户查看失败原因，删除由用户主动触发）。
 */
@Slf4j
@Component
public class PlanGenerationTimeoutJob {

    private final StudyPlanMapper studyPlanMapper;
    private final PlanGenerateService planGenerateService;
    private final int timeoutMinutes;

    public PlanGenerationTimeoutJob(StudyPlanMapper studyPlanMapper,
                                    PlanGenerateService planGenerateService,
                                    @Value("${timeplanner.plan.generation-timeout-minutes:15}") int timeoutMinutes) {
        this.studyPlanMapper = studyPlanMapper;
        this.planGenerateService = planGenerateService;
        this.timeoutMinutes = timeoutMinutes;
    }

    /** 每分钟扫描一次，及时清理僵尸 GENERATING 记录，避免前端轮询永久转圈 */
    @Scheduled(fixedRate = 60000)
    public void cleanupTimeout() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime threshold = now.minusMinutes(timeoutMinutes);
        List<Long> timeoutIds = studyPlanMapper.selectObjs(new QueryWrapper<StudyPlan>()
                        .select("id")
                        .eq("status", StudyPlan.STATUS_GENERATING)
                        .eq("deleted", 0)
                        .lt("updated_at", threshold)
                        .and(w -> w.isNull("generation_lease_until").or().le("generation_lease_until", now)))
                .stream().map(o -> ((Number) o).longValue()).toList();
        if (timeoutIds.isEmpty()) {
            return;
        }
        for (Long id : timeoutIds) {
            try {
                planGenerateService.markFailed(id);
                log.warn("[PlanTimeout] planId={} 生成超时（>{}min），已置 FAILED", id, timeoutMinutes);
            } catch (Exception e) {
                log.error("[PlanTimeout] planId={} 标记 FAILED 异常", id, e);
            }
        }
    }
}
