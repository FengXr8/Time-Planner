package com.timeplanner.plan.replan.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/** 原子应用一次重排预览。任务内容和排期由服务端按当前数据重新计算。 */
public record ReplanConfirmRequest(
        @NotBlank @Size(max = 64) String requestId,
        @NotNull Integer baseVersion,
        @NotBlank @Size(min = 64, max = 64) String snapshotHash,
        List<@NotNull Long> cutTaskIds
) {
}
