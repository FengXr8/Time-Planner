-- 模块 D v2 第二波：教师资格证种子配置
-- 幂等：先 INSERT IGNORE 兜底建行（早期库可能未跑 seed_exam_type_config.sql），再 UPDATE 覆盖 v2 字段
-- 红线：本文件只写配置数据，不含任何代码分支；科目/模块/章节/权重/选项全部在此声明
USE time_planner;

INSERT IGNORE INTO `exam_type_config`
(`target_type`, `exam_code`, `display_name`, `required_fields`, `optional_fields`, `subject_suggestion`, `sort_order`)
VALUES
('CERT', 'CERT_TEACHER', '教师资格证', '["stage"]', '["subject"]', NULL, 30);

UPDATE `exam_type_config`
   SET `required_fields` = '["stage"]',
       `optional_fields` = '["subject"]',
       `dimensions` = '[
         {"key":"stage","label":"学段","options":["幼儿园","小学","初中","高中"],"multi":false},
         {"key":"examScope","label":"备考段","options":["笔试","面试","全流程"],"multi":false},
         {"key":"passedSubjects","label":"已过科目","options":["科目一 综合素质","科目二 教育知识与能力","科目三 学科知识与教学能力"],"multi":true},
         {"key":"intensity","label":"目标强度","options":["全过","分科求稳","保底过2科"],"multi":false}
       ]',
       `diagnosis_modules` = '[
         "职业理念","教育法律法规","教师职业道德规范","文化素养","基本能力",
         "教育基础知识和基本原理","中学课程","中学教学","中学生学习心理",
         "中学生发展心理","中学生心理辅导","中学德育","中学班级管理与教师心理"
       ]',
       `syllabus` = '{
         "科目一 综合素质": {
           "modules": [
             {"name":"职业理念","weight":15,"chapters":["教育观","学生观","教师观"]},
             {"name":"教育法律法规","weight":10,"chapters":["教育法","义务教育法","教师法","未成年人保护法","学生伤害事故处理办法"]},
             {"name":"教师职业道德规范","weight":15,"chapters":["中小学教师职业道德规范","教师职业行为规范"]},
             {"name":"文化素养","weight":12,"chapters":["历史常识","科学常识","文学常识","艺术常识"]},
             {"name":"基本能力","weight":48,"chapters":["阅读理解","逻辑推理","信息处理","写作"]}
           ]
         },
         "科目二 教育知识与能力": {
           "modules": [
             {"name":"教育基础知识和基本原理","weight":19,"chapters":["教育学基础知识","教育与社会发展","教育与人的发展","教育目的","教育制度"]},
             {"name":"中学课程","weight":8,"chapters":["课程概述","课程标准","课程改革"]},
             {"name":"中学教学","weight":18,"chapters":["教学过程","教学原则","教学方法","教学组织形式","教学评价"]},
             {"name":"中学生学习心理","weight":17,"chapters":["认知过程","学习动机","学习迁移","学习策略"]},
             {"name":"中学生发展心理","weight":9,"chapters":["认知发展","情绪情感","人格发展","身心发展规律"]},
             {"name":"中学生心理辅导","weight":6,"chapters":["心理健康标准","心理辅导方法"]},
             {"name":"中学德育","weight":16,"chapters":["品德发展规律","德育原则","德育方法","德育途径"]},
             {"name":"中学班级管理与教师心理","weight":7,"chapters":["班级管理","课堂管理","班主任工作","教师心理"]}
           ]
         },
         "科目三 学科知识与教学能力": {
           "placeholder": true,
           "hint": "学科种类多，仅提供框架：学科知识、教学设计、教学实施、教学评价；请粘贴所报学科的考试大纲或教材目录"
         }
       }',
       `dialogue_budget` = 15,
       `is_active` = 1
 WHERE `exam_code` = 'CERT_TEACHER';

-- 自检（应返回 1 行，dimensions 4 项 / diagnosis_modules 13 项 / dialogue_budget 15）
-- SELECT exam_code, JSON_LENGTH(dimensions) AS dims, JSON_LENGTH(diagnosis_modules) AS modules,
--        dialogue_budget, JSON_KEYS(syllabus) AS subjects
--   FROM exam_type_config WHERE exam_code = 'CERT_TEACHER';
