package com.timeplanner.plan.dispatch;

import com.timeplanner.entity.DailyTask;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 00:30 补发单元测试（模块 E5）
 * 只验证「幂等补齐当天缺失投影 + 单条失败不中断整批」两条核心语义。
 */
@ExtendWith(MockitoExtension.class)
class PlanDispatchServiceImplTest {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 1);

    @Mock
    private DailyTaskUpsertMapper upsertMapper;

    @InjectMocks
    private PlanDispatchServiceImpl service;

    @Test
    @DisplayName("补发：写入当天缺失投影，返回实际补入条数")
    void supplementsMissingProjections() {
        when(upsertMapper.selectMissingProjections(DATE)).thenReturn(List.of(
                projection(10L, 100L), projection(11L, 101L)));
        when(upsertMapper.upsertPlanTask(any(DailyTask.class))).thenReturn(1);

        int count = service.dispatch(DATE);

        assertThat(count).isEqualTo(2);
        ArgumentCaptor<DailyTask> captor = ArgumentCaptor.forClass(DailyTask.class);
        verify(upsertMapper, times(2)).upsertPlanTask(captor.capture());
        assertThat(captor.getAllValues()).allSatisfy(t -> {
            assertThat(t.getSource()).isEqualTo(DailyTask.SOURCE_PLAN);
            assertThat(t.getStatus()).isEqualTo(DailyTask.STATUS_TODO);
            assertThat(t.getTaskDate()).isEqualTo(DATE);
        });
    }

    @Test
    @DisplayName("补发：单条失败记日志继续，不影响其余任务")
    void continuesAfterSingleFailure() {
        DailyTask broken = projection(10L, 100L);
        DailyTask ok = projection(11L, 101L);
        when(upsertMapper.selectMissingProjections(DATE)).thenReturn(List.of(broken, ok));
        when(upsertMapper.upsertPlanTask(broken)).thenThrow(new RuntimeException("boom"));
        when(upsertMapper.upsertPlanTask(ok)).thenReturn(1);

        int count = service.dispatch(DATE);

        assertThat(count).isEqualTo(1);
    }

    private DailyTask projection(Long planTaskId, Long userId) {
        DailyTask task = new DailyTask();
        task.setUserId(userId);
        task.setPlanTaskId(planTaskId);
        task.setTaskDate(DATE);
        task.setTitle("任务" + planTaskId);
        task.setEstMinutes(60);
        task.setPriority(2);
        task.setSortOrder(200);
        return task;
    }
}
