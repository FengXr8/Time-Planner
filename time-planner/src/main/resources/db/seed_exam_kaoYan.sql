-- 模块 D v2 第五波：考研（POSTGRAD_DEFAULT）种子配置
-- 幂等：先 INSERT IGNORE 兜底建行，再 UPDATE 覆盖维度/大纲/诊断模块
-- 红线：只写配置数据，代码零硬编码；exam_code 跟随 ExamTypeService.resolveExamCode 既有返回值（POSTGRAD → POSTGRAD_DEFAULT）
-- 说明：不声明 stage / passedSubjects —— 维度流程按配置声明逐问，未声明维度自动跳过
USE time_planner;

INSERT IGNORE INTO `exam_type_config`
(`target_type`, `exam_code`, `display_name`, `required_fields`, `optional_fields`, `subject_suggestion`, `sort_order`)
VALUES
('POSTGRAD', 'POSTGRAD_DEFAULT', '全国硕士研究生招生考试', '[]', '[]', '["政治","英语","数学","专业课"]', 40);

UPDATE `exam_type_config`
   SET `display_name` = '全国硕士研究生招生考试',
       `required_fields` = '[]',
       `optional_fields` = '[]',
       `subject_suggestion` = '["政治","英语","数学","专业课"]',
       `prompt_template_code` = 'EXAM_PLAN',
       `dimensions` = '[
         {"key":"intensity","label":"目标强度","options":["稳过国家线","冲复试线","冲高分安全区"],"multi":false},
         {"key":"mathType","label":"数学卷种","options":["不考数学","数学一","数学二","数学三"],"multi":false},
         {"key":"engType","label":"英语卷种","options":["英语一","英语二"],"multi":false},
         {"key":"majorType","label":"专业课类型","options":["统考","自命题"],"multi":false},
         {"key":"attempt","label":"备考轮次","options":["首战","二战及以上"],"multi":false}
       ]',
       `diagnosis_modules` = '["政治","英语","数学","专业课"]',
       `syllabus` = '{
         "_meta": {
           "name": "考试说明",
           "placeholder": true,
           "hint": "初试满分 500：政治 100、英语 100、数学 150（不考数学的卷种由两门专业课合计 300）、专业课 150；初试时间一般为 12 月下旬。全年三阶段路径：基础恢复（词汇 + 数学基础 + 教材通读）→ 强化分科突破（分科目分题型专项训练）→ 冲刺整卷模考（按考试时段整套计时 + 错题复盘）。整卷模考方法论：每两周一次整套计时模考，按「知识漏洞 / 计算失误 / 时间分配」三类归因，下一周期优先补知识漏洞。目标院校招生专业目录、参考书目与自命题大纲以目标院校研究生院官网为准。"
         },
         "政治": {
           "modules": [
             {"name": "马原", "weight": 24, "chapters": ["唯物论与辩证法", "认识论", "政治经济学", "科学社会主义"]},
             {"name": "毛中特", "weight": 30, "chapters": ["新民主主义革命理论", "社会主义改造", "中国特色社会主义理论体系"]},
             {"name": "史纲", "weight": 14, "chapters": ["近代史主线", "党史重要会议", "历史事件因果"]},
             {"name": "思修法基", "weight": 16, "chapters": ["人生观价值观", "道德规范", "法治思维"]},
             {"name": "时政", "weight": 16, "chapters": ["年度重大会议", "重要讲话", "热点专题"]}
           ]
         },
         "英语": {
           "modules": [
             {"name": "完形填空", "weight": 10, "chapters": ["逻辑衔接", "固定搭配"]},
             {"name": "阅读理解", "weight": 40, "chapters": ["长难句拆解", "细节定位", "推理与态度题", "真题精读"]},
             {"name": "新题型", "weight": 10, "chapters": ["七选五", "排序与匹配"]},
             {"name": "翻译", "weight": 10, "chapters": ["长句拆分", "表达准确与通顺"]},
             {"name": "写作", "weight": 30, "chapters": ["大小作文框架", "模板改造", "限时成文与批改"]}
           ]
         },
         "数学": {
           "modules": [
             {"name": "高等数学", "weight": 80, "chapters": ["极限与连续", "一元微分学", "一元积分学", "多元微分学", "重积分与曲线曲面积分", "级数与微分方程（数一/数三范围）"]},
             {"name": "线性代数", "weight": 35, "chapters": ["行列式与矩阵", "向量组与方程组", "特征值与二次型"]},
             {"name": "概率论与数理统计", "weight": 35, "chapters": ["随机变量及其分布", "数字特征", "参数估计与假设检验（数一/数三范围）"]}
           ]
         },
         "专业课": {
           "placeholder": true,
           "hint": "专业课 150 分。统考（如 408）按数据结构、计算机组成原理、操作系统、计算机网络四门框架推进；自命题请粘贴目标院校的考试大纲与参考书目，未获取真题时专业课只安排教材通读与知识框架整理，不编造真题与考点"
         }
       }',
       `dialogue_budget` = 14,
       `is_active` = 1
 WHERE `exam_code` = 'POSTGRAD_DEFAULT';

-- 自检（应返回 1 行：dims=5 / modules=4 / dialogue_budget=14）
-- SELECT exam_code, display_name, JSON_LENGTH(dimensions) AS dims, JSON_LENGTH(diagnosis_modules) AS modules,
--        dialogue_budget, is_active FROM exam_type_config WHERE exam_code = 'POSTGRAD_DEFAULT';
