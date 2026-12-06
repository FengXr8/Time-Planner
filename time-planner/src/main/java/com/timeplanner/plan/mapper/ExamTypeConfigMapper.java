package com.timeplanner.plan.mapper;

import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * exam_type_config 只读查询（表很小，按次查询，不做本地缓存，避免配置改动后不生效）。
 * 放在已扫描的 com.timeplanner.plan.mapper 包内，不改 @MapperScan 白名单。
 */
public interface ExamTypeConfigMapper {

    @Select("""
            SELECT target_type, exam_code, display_name, required_fields,
                   optional_fields, subject_suggestion, prompt_template_code,
                   dimensions, diagnosis_modules, syllabus, dialogue_budget
              FROM exam_type_config
             WHERE is_active = 1
             ORDER BY target_type, sort_order
            """)
    List<Map<String, Object>> selectActive();
}
