package com.timeplanner.plan.service;

import com.timeplanner.admin.dto.PromptTemplateCreateRequest;
import com.timeplanner.admin.dto.PromptTemplateUpdateRequest;
import com.timeplanner.plan.entity.PromptTemplate;
import com.timeplanner.plan.mapper.PromptTemplateMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 模块 G 提示词模板管理单元测试（Mockito，不依赖数据库）
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PromptTemplateServiceTest {

    @Mock
    private PromptTemplateMapper templateMapper;

    @InjectMocks
    private PromptTemplateService service;

    @Test
    @DisplayName("createVersion：code 无版本时 version=1 且自动激活")
    void createVersion_firstVersion_autoActivate() {
        when(templateMapper.selectList(any())).thenReturn(List.of());

        PromptTemplateCreateRequest req = new PromptTemplateCreateRequest();
        req.setCode("EXAM_PLAN");
        req.setScene("EXAM");
        req.setTemplateText("测试模板");
        req.setRemark("v1");

        PromptTemplate result = service.createVersion(req);

        assertThat(result.getCode()).isEqualTo("EXAM_PLAN");
        assertThat(result.getVersion()).isEqualTo(1);
        assertThat(result.getIsActive()).isEqualTo(1);
        verify(templateMapper).insert(any(PromptTemplate.class));
    }

    @Test
    @DisplayName("createVersion：code 已有版本时 version=max+1 且默认 inactive")
    void createVersion_subsequentVersion_inactive() {
        PromptTemplate existing = new PromptTemplate();
        existing.setCode("EXAM_PLAN");
        existing.setVersion(3);
        when(templateMapper.selectList(any())).thenReturn(List.of(existing));

        PromptTemplateCreateRequest req = new PromptTemplateCreateRequest();
        req.setCode("EXAM_PLAN");
        req.setScene("EXAM");
        req.setTemplateText("v4 模板");

        PromptTemplate result = service.createVersion(req);

        assertThat(result.getVersion()).isEqualTo(4);
        assertThat(result.getIsActive()).isEqualTo(0);
    }

    @Test
    @DisplayName("update：只更新 templateText 与 remark，不改其他字段")
    void update_onlyTextAndRemark() {
        PromptTemplateUpdateRequest req = new PromptTemplateUpdateRequest();
        req.setTemplateText("新正文");
        req.setRemark("新备注");

        service.update(99L, req);

        ArgumentCaptor<PromptTemplate> captor = ArgumentCaptor.forClass(PromptTemplate.class);
        verify(templateMapper).updateById(captor.capture());
        PromptTemplate updated = captor.getValue();
        assertThat(updated.getId()).isEqualTo(99L);
        assertThat(updated.getTemplateText()).isEqualTo("新正文");
        assertThat(updated.getRemark()).isEqualTo("新备注");
        assertThat(updated.getCode()).isNull();
        assertThat(updated.getVersion()).isNull();
        assertThat(updated.getIsActive()).isNull();
    }

    @Test
    @DisplayName("activate：先把同 code 全部置 inactive，再把目标置 active")
    void activate_mutuallyExclusive() {
        PromptTemplate target = new PromptTemplate();
        target.setId(5L);
        target.setCode("EXAM_PLAN");
        when(templateMapper.selectById(5L)).thenReturn(target);

        service.activate(5L);

        // 两次 update：第一次全 code 置 0，第二次目标置 1
        verify(templateMapper, times(2)).update(isNull(), any());
    }

    @Test
    @DisplayName("activate：目标不存在时抛 IllegalArgumentException")
    void activate_notFound_throws() {
        when(templateMapper.selectById(999L)).thenReturn(null);

        assertThatThrownBy(() -> service.activate(999L))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
