package com.timeplanner.plan.replan.dto;

import com.timeplanner.plan.dispatch.dto.DelayedTaskVO;

import java.time.LocalDate;
import java.util.List;

/**
 * 重排预览响应（POST /api/plans/{id}/replan/preview，只读不落库）
 *
 * baseVersion + snapshotHash 是确认契约：confirm 时携带，服务端 FOR UPDATE 锁后重算 hash 比对，
 * 不一致返回 409 业务码（方案 §7）。
 *
 * cuttable 仅含优先级 2/3 可裁剪项；delayed 为优先级 1 未排入项（不可裁剪，显著提示）。
 * 默认不勾选任何裁剪项，用户在预览中主动确认整次重排（方案 §6/§7）。
 */
public record ReplanPreviewVO(
        int baseVersion,
        String snapshotHash,
        ReplanStatsVO stats,
        int candidateCount,               // 待重排任务数（候选集大小）
        List<PlacementVO> placements,     // 新排期（含 status: DISPENSED/DELAYED）
        List<CuttableTaskVO> cuttable,    // 可裁剪项（P2/P3，用户勾选）
        List<DelayedTaskVO> delayed,      // 优先级 1 未排入（不可裁剪）
        DiffSummary diff,                 // 原排期 vs 新排期差异摘要
        List<LocalDate> overCapacityDays, // 超容量日（禁独占后实际负荷 > cap 的日期）
        boolean goalAtRisk,               // 核心任务(P1)是否有延期，可能影响目标达成
        String goalRiskText,              // 目标风险提示文案
        String warning
) {

    /**
     * 新排期条目：status=DISPENSED（已排入）/ DELAYED（优先级1未排入）
     * reason：变更原因 KEPT（保留原日期）/ MOVED（移动）/ REJOINED（重新加入）/ DELAYED（延期）/ CUT（裁剪）
     * fromDate：原下发日期（MOVED/REJOINED 时展示"原日期→新日期"）
     */
    public record PlacementVO(
            Long taskId,
            String title,
            String subject,
            Integer estMinutes,
            Integer priority,
            LocalDate date,
            String status,
            String reason,
            LocalDate fromDate
    ) {
    }

    /** 可裁剪条目（P2/P3），用户在预览勾选 cutTaskIds 后随 confirm 提交 */
    public record CuttableTaskVO(
            Long taskId,
            String title,
            Integer priority,
            Integer estMinutes
    ) {
    }

    /** 差异摘要：原排期 vs 新排期 */
    public record DiffSummary(
            int keptDate,     // 保留原日期
            int moved,        // 移动到新日期
            int rejoined,     // 重新加入（原 DELAYED/逾期，新版本排入）
            int cut,          // 裁剪（建议，未确认前不落库）
            int delayed,      // 延期（优先级1未排入）
            int doneKept,     // 已完成保留
            int skipped       // 已跳过（不复活）
    ) {
    }
}
