-- 模块 D v2 第四波：大学英语四/六级（CET）种子配置
-- 幂等：先 INSERT IGNORE 兜底建行，再 UPDATE 覆盖维度/大纲/诊断模块
-- 红线：本文件只写配置数据，代码零硬编码；exam_code 与 ExamTypeService.resolveExamCode 的返回值一致（CET_4 / CET_6）
-- 说明：四六级不声明 stage / examScope / passedSubjects —— 维度流程按配置声明逐问，未声明维度自动跳过
USE time_planner;

INSERT IGNORE INTO `exam_type_config`
(`target_type`, `exam_code`, `display_name`, `required_fields`, `optional_fields`, `subject_suggestion`, `sort_order`)
VALUES
('CERT', 'CET_4', '大学英语四级考试', '[]', '[]', '["听力","阅读","写作与翻译"]', 31),
('CERT', 'CET_6', '大学英语六级考试', '[]', '[]', '["听力","阅读","写作与翻译"]', 32);

UPDATE `exam_type_config`
   SET `display_name` = '大学英语四级考试',
       `required_fields` = '[]',
       `optional_fields` = '[]',
       `subject_suggestion` = '["听力","阅读","写作与翻译"]',
       `prompt_template_code` = 'EXAM_PLAN',
       `dimensions` = '[
         {"key":"intensity","label":"目标分数档","options":["425 险过","500 稳妥","550+ 冲高分"],"multi":false},
         {"key":"history","label":"历史成绩","options":["没考过","考过 425 以下","425~499","500~549","550+"],"multi":false}
       ]',
       `diagnosis_modules` = '["听力","阅读","写作与翻译"]',
       `syllabus` = '{
         "_meta": {
           "name": "考试说明",
           "placeholder": true,
           "hint": "710 分制，425 分及格并发放成绩单；听力 35%、阅读 35%、写作与翻译 30%。三阶段备考路径：基础期（核心词汇 + 精听跟读）→ 强化期（分题型突破：新闻/长对话/篇章听力、选词填空/长篇匹配/仔细阅读、短文写作/段落翻译）→ 冲刺期（整套计时模考 + 错题复盘）。真题使用方法：先按题型分项限时练，再整套计时模考，错题按「听力漏听点 / 阅读定位错 / 写作翻译表达」三类归因并二次重做。分模块自评锚点：没学过≈该模块正确率<50%，学过忘了≈50~70%，较熟≈70%+。"
         },
         "听力": {
           "modules": [
             {"name": "短篇新闻", "weight": 7, "chapters": ["新闻导语抓取", "数字与时间信息", "专有名词听辨"]},
             {"name": "长对话", "weight": 8, "chapters": ["场景词预判", "问答逻辑跟随", "态度与意图判断"]},
             {"name": "听力篇章", "weight": 20, "chapters": ["篇章结构预判", "细节定位", "主旨归纳"]}
           ]
         },
         "阅读": {
           "modules": [
             {"name": "选词填空", "weight": 5, "chapters": ["词性判定", "固定搭配", "上下文语义匹配"]},
             {"name": "长篇匹配", "weight": 10, "chapters": ["题干关键词提取", "段落主旨速读", "同义替换识别"]},
             {"name": "仔细阅读", "weight": 20, "chapters": ["细节题定位", "推理判断题", "主旨态度题"]}
           ]
         },
         "写作与翻译": {
           "modules": [
             {"name": "短文写作", "weight": 15, "chapters": ["议论文结构模板", "常用句式升级", "限时成文与批改"]},
             {"name": "段落翻译", "weight": 15, "chapters": ["文化类高频表达", "长句拆分与合译", "常见语法错误规避"]}
           ]
         }
       }',
       `dialogue_budget` = 12,
       `is_active` = 1
 WHERE `exam_code` = 'CET_4';

UPDATE `exam_type_config`
   SET `display_name` = '大学英语六级考试',
       `required_fields` = '[]',
       `optional_fields` = '[]',
       `subject_suggestion` = '["听力","阅读","写作与翻译"]',
       `prompt_template_code` = 'EXAM_PLAN',
       `dimensions` = '[
         {"key":"intensity","label":"目标分数档","options":["425 险过","500 稳妥","550+ 冲高分"],"multi":false},
         {"key":"history","label":"历史成绩","options":["没考过","考过 425 以下","425~499","500~549","550+"],"multi":false}
       ]',
       `diagnosis_modules` = '["听力","阅读","写作与翻译"]',
       `syllabus` = '{
         "_meta": {
           "name": "考试说明",
           "placeholder": true,
           "hint": "710 分制，425 分及格并发放成绩单；听力 35%、阅读 35%、写作与翻译 30%。六级语料难度与阅读速度要求高于四级，同分档下需更长基础期。三阶段备考路径：基础期（学术词汇 + 长难句 + 精听跟读）→ 强化期（分题型突破：讲座/长对话听力、选词填空/长篇匹配/仔细阅读、议论文写作/段落翻译）→ 冲刺期（整套计时模考 + 错题复盘）。真题使用方法：先分题型限时练，再整套计时模考，错题按「听力漏听点 / 阅读定位错 / 写作翻译表达」三类归因并二次重做。分模块自评锚点：没学过≈该模块正确率<50%，学过忘了≈50~70%，较熟≈70%+。"
         },
         "听力": {
           "modules": [
             {"name": "长对话", "weight": 8, "chapters": ["学术场景词预判", "观点与转折捕捉", "隐含态度判断"]},
             {"name": "听力篇章", "weight": 7, "chapters": ["讲座结构预判", "例证与结论定位", "细节同义替换"]},
             {"name": "讲座/讲话", "weight": 20, "chapters": ["学术话题背景铺垫", "逻辑连接词跟随", "笔记速记法"]}
           ]
         },
         "阅读": {
           "modules": [
             {"name": "选词填空", "weight": 5, "chapters": ["词性与搭配判定", "学术词汇辨析", "上下文语义闭合"]},
             {"name": "长篇匹配", "weight": 10, "chapters": ["题干抽象概念提取", "段落主旨速读", "同义改写的跨段匹配"]},
             {"name": "仔细阅读", "weight": 20, "chapters": ["长难句拆解", "推理判断与作者态度", "干扰项特征识别"]}
           ]
         },
         "写作与翻译": {
           "modules": [
             {"name": "短文写作", "weight": 15, "chapters": ["议论文论证结构", "高阶句式与衔接", "限时成文与自评"]},
             {"name": "段落翻译", "weight": 15, "chapters": ["文化与社会类表达", "长句拆分合译", "中式表达规避"]}
           ]
         }
       }',
       `dialogue_budget` = 12,
       `is_active` = 1
 WHERE `exam_code` = 'CET_6';

-- 自检（应返回 2 行：CET_4 / CET_6，dims=2 / modules=3 / dialogue_budget=12）
-- SELECT exam_code, display_name, JSON_LENGTH(dimensions) AS dims, JSON_LENGTH(diagnosis_modules) AS modules,
--        dialogue_budget, is_active FROM exam_type_config WHERE exam_code IN ('CET_4','CET_6');
