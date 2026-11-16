USE time_planner;

-- subject_suggestion 一律视为"演示用常见科目提示"，不是核实过的考试科目
INSERT IGNORE INTO `exam_type_config`
(`target_type`, `exam_code`, `display_name`, `required_fields`, `optional_fields`, `subject_suggestion`, `sort_order`)
VALUES
('POSTGRAD', 'POSTGRAD_DEFAULT',  '考研',           '["school","college","major","enrollYear"]', '["examDirection"]', NULL, 10),
('CIVIL',    'CIVIL_NATIONAL',    '国家公务员考试',  '["region","positionDirection"]',            '["enrollYear"]',    '["行测","申论"]', 20),
('CIVIL',    'CIVIL_PROVINCIAL',  '省级公务员考试',  '["region","positionDirection"]',            '["enrollYear"]',    '["行测","申论"]', 21),
('CIVIL',    'CIVIL_SELECTION',   '选调生',          '["region","positionDirection"]',            '["enrollYear"]',    '["行测","申论","综合知识"]', 22),
('CERT',     'CERT_TEACHER',      '教师资格证',      '["stage"]',                                  '["subject"]',       NULL, 30),
('CERT',     'CET_4',             '英语四级',        '[]',                                         NULL,                '["听力","阅读","写作","翻译"]', 31),
('CERT',     'CET_6',             '英语六级',        '[]',                                         NULL,                '["听力","阅读","写作","翻译"]', 32),
('CERT',     'PSC',               '普通话水平测试',  '[]',                                         NULL,                '["读单字","读词语","朗读短文","命题说话"]', 33),
('CERT',     'NCRE_2',            '计算机二级',      '[]',                                         NULL,                '["MS Office","C 语言","Python","Java"]', 34),
('CERT',     'SOFT_TESTER',       '软件测评师',      '[]',                                         NULL,                '["基础知识","应用技术"]', 35),
('CERT',     'LEGAL_EXAM',        '法律职业资格考试', '[]',                                        NULL,                '["客观题一","客观题二","主观题"]', 36);
