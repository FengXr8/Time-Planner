package com.timeplanner.plan.chat.stage;

import java.util.List;

/**
 * 固定话术池（严格模板口径：用户可见回复 100% 出自本类，LLM 不产出任何一句回复）
 * 只在「确定性控件回显」里使用 meta.display 展示用户已选值，不拼接模型原文。
 */
public final class StageTexts {

    private StageTexts() {
    }

    /* ------------------------------ 通用 ------------------------------ */

    public static final String GREETING =
            "你好，我来帮你把学习目标拆成一份可执行的计划。\n先选一个最接近的类型，也可以直接用自己的话描述。";

    public static final String LOCKED =
            "本次对话的文本轮数已达上限，请继续使用上方的选项完成填写。";

    public static final String CLOSED = "本次对话已结束，仅可查看历史内容。";

    public static final String BUSY = "本次对话已提交生成，正在等待结果，暂不接受新的输入。";

    public static final String BAD_REQUEST = "这一步请使用上方的选项继续；需要改摘要里的某一项，就点它右侧的「修改」。";

    /* ------------------------------ GOAL_TYPE ------------------------------ */

    public static final String GOAL_TYPE_RETRY =
            "我还没认出目标类型。可以从下面几类里选一个，或直接说「考研 / 教资 / 吉他」这类关键词。";

    public static String goalTypeOk(String label) {
        return "好的，目标类型记为「" + label + "」。接下来想考哪所学校、哪个专业（或想练到什么程度）？"
                + "说得越具体，后面的科目建议越准。";
    }

    public static String goalTypeUpdated(String label) {
        return "目标类型已更新为「" + label + "」。";
    }

    /* ------------------------------ GOAL_DETAIL ------------------------------ */

    public static final String GOAL_DETAIL_ASK =
            "想考哪所学校、哪个专业（或想练到什么程度）？说得越具体，后面的科目建议越准。";

    public static final String GOAL_DETAIL_CLARIFY =
            "这段信息还不太像学习目标，能再具体一点吗？例如：想考哪个学校、哪个专业，或想练到什么程度。";

    public static final String SUBJECTS_DEGRADED =
            "智能整理暂时不可用，请直接在下方手动填写备考科目（至少 1 项），填好点「确认科目」。";

    public static String subjectsDraft(String joined) {
        return "我按常见情况整理了一份科目初稿：\n" + joined
                + "\n请核对招生目录后，在下方增删改并确认。";
    }

    public static String detailUpdated(String detail) {
        return "目标详情已更新为「" + detail + "」。";
    }

    /* ------------------------------ SUBJECT_CONFIRM ------------------------------ */

    public static final String SUBJECT_ASK =
            "请先在下方确认备考科目：可以添加、删除或修改，至少保留 1 项后点「确认科目」。";

    public static String subjectUpdated(String joined) {
        return "备考科目已更新为：" + joined + "。";
    }

    public static String subjectOk(String joined) {
        return "备考科目已记下：" + joined + "。\n你计划在什么时候参加考试？可以说「明年12月」，也可以直接选具体日期。";
    }

    /* ------------------------------ DEADLINE ------------------------------ */

    public static final String DEADLINE_RETRY =
            "这个日期我还不能确定。可以说「2027-12-20」「2027年12月」或「明年12月」。";

    public static final String DEADLINE_PAST =
            "这个日期已经过去了，请给一个晚于今天的考试日期。";

    public static String deadlinePending(String display) {
        return "我理解为 " + display + "，请确认是否是准确的考试日期。";
    }

    public static String deadlineOk(String display) {
        return "考试日期记为 " + display + "。\n接下来是学习习惯：每周大概能稳定投入多少小时？";
    }

    public static String deadlineUpdated(String display) {
        return "考试日期已更新为 " + display + "。";
    }

    /* ------------------------------ HABIT ------------------------------ */

    public static final String HOURS_RETRY =
            "请给一个具体的小时数，例如「每周 14 小时」或「每天 2 小时」。";

    public static String hoursOutOfRange(String value) {
        return "每周 " + value + " 小时超出可安排范围（0.5~70 小时），请重新给一个数值。";
    }

    public static String hoursOk(String value) {
        return "按每周 " + value + " 小时来安排。\n你目前的基础更接近下面哪一档？";
    }

    public static String hoursUpdated(String value) {
        return "每周投入已更新为 " + value + " 小时。";
    }

    /* ------------------------------ ASSESS ------------------------------ */

    public static final String ASSESS_RETRY =
            "这一步请在下方选择最接近的一档基础水平（零基础 / 入门基础 / 中等水平 / 扎实进阶）。";

    public static String assessOk(String label) {
        return "基础水平记为「" + label + "」。\n有计划用的教材目录或考纲要点吗？粘贴进来可以拆得更细；没有也可以跳过。";
    }

    public static String assessUpdated(String label) {
        return "基础水平已更新为「" + label + "」。";
    }

    /* ------------------------------ MATERIAL ------------------------------ */

    public static String materialOk(int length) {
        return "目录收到（" + length + " 字），会用它来细化任务顺序。";
    }

    public static final String MATERIAL_SKIP = "好，跳过教材目录。";

    public static final String MATERIAL_DEFAULT_USED =
            "已按该考试的官方大纲模块预置节级目录，会用它来细化任务顺序。";

    public static final String MATERIAL_ASK =
            "可以粘贴教材目录或考纲要点，也可以点「跳过这一步」。";

    public static final String MATERIAL_OVER_LIMIT = "教材目录最多 5000 字，请精简后再提交。";

    /* ------------------------------ CET 判型追问 ------------------------------ */

    public static final String CET_AMBIGUOUS_ASK =
            "四级和六级的备考重点与分数档不同，先确认这一次主要准备哪一场？\n"
            + "直接回「四级」或「六级」，也可以写「四级，12 月考」。";

    /* ------------------------------ SUMMARY ------------------------------ */

    public static String summaryPrompt(String missingJoined) {
        if (missingJoined == null || missingJoined.isBlank()) {
            return "信息齐了，请核对下面的摘要；哪一项要改就点右侧的「修改」，确认无误后点「生成计划」。";
        }
        return "还差：" + missingJoined + "。点对应项的「修改」补齐后再生成。";
    }

    public static String titleUpdated(String title) {
        return "计划名称已更新为「" + title + "」，请继续核对摘要。";
    }

    public static final String SUMMARY_REVIEW = "请核对摘要：要改哪一项就点右侧的「修改」，确认无误后点「生成计划」。";

    /* ------------------------------ R1：目标大类 / 考试信息 ------------------------------ */

    public static final String GOAL_TYPE_SUGGEST_HINT =
            "我不太确定该归到哪一类，下面给几个候选，选一个最接近的即可。";

    public static String goalTypeRecognized(String label) {
        return "我识别为「" + label + "」。确认后继续填目标详情；不对的话可以改选其他分类。";
    }

    public static String examProfileAskInitial(String label) {
        return "目标类型记为「" + label + "」。先补充这项考试的关键信息，资料仅作整理，请以官方公告为准。";
    }

    public static String examProfileAsk(List<String> missing) {
        String joined = missing == null ? "" : missing.stream()
                .map(com.timeplanner.plan.chat.service.ExamTypeService::fieldLabel)
                .reduce((a, b) -> a + "、" + b)
                .orElse("");
        return "还差：" + joined + "。请在下方补全后保存。";
    }

    public static final String EXAM_PROFILE_SUBJECTS_ASK =
            "关键信息齐了。请按「政治｜英语一｜数学一｜专业课」的格式输入科目，可写多行。\n"
            + "以下为常见科目提示，仅供参考，请以官方公告/招生目录为准。";

    public static String examProfileConfirm(String joined) {
        return "待确认科目：" + joined + "\n"
                + "以上科目未经官方核验，仅供确认参考，请以官方公告/招生目录为准。";
    }

    public static String examSubjectsAccepted(String joined) {
        return "科目已确认：" + joined + "。\n接下来确认考试日期。";
    }

    public static final String EXAM_SUBJECTS_REJECTED = "已取消本次科目，请重新输入。";

    public static final String EXAM_PROFILE_UNSUPPORTED =
            "这个目标暂时还不在支持范围内，为避免给出不靠谱的拆分，我不能为它生成计划；请换一个目标，或直接描述技能类目标。";

    /**
     * v2 白名单外目标的礼貌拒绝话术：展示当前支持列表，引导就近改选。
     * 红线：支持列表由 ExamTypeService 从激活配置读取，不在本类硬编码。
     */
    public static String unsupported(List<String> supported) {
        String list = (supported == null || supported.isEmpty())
                ? ""
                : "\n目前已支持：" + String.join("、", supported) + "（技能类目标可直接描述，不受此限制）。";
        return "抱歉，这个目标暂时还不在我的支持范围内，为避免给出不靠谱的拆分，我不能为它生成学习计划。"
                + list
                + "\n你可以换一个已支持的目标继续，或直接描述一个技能类目标。";
    }

    /* ------------------------------ v2 EXAM 专属维度（配置驱动，选项值不硬编码） ------------------------------ */

    /** 通用维度问句：label 来自 exam_type_config.dimensions 声明，选项值同样来自配置 */
    public static String examDimensionAsk(String label) {
        return "请选择你的" + (label == null ? "" : label) + "（从下方选项中选择）。";
    }

    public static String examDimensionOk(String label, String value) {
        return (label == null ? "该项" : label) + "已记为「" + value + "」。";
    }

    public static final String STAGE_ASK = "请选择你的学段。";
    public static final String EXAM_SCOPE_ASK = "请选择本次的备考段。";
    public static final String PASSED_SUBJECTS_ASK = "请勾选已经通过的科目（未通过的不要勾，可留空表示全科）。";
    public static final String INTENSITY_ASK = "请选择目标强度，并勾选想保底通过的科目。";
    public static final String EXAM_SCOPE_UNSUPPORTED =
            "面试与全流程备考的计划形态不同（试讲练习 / 结构化题库），当前版本先支持笔试。\n"
            + "请选择「笔试」继续；面试段备考规划已列入后续版本。";
    public static final String PASSED_COVERS_ALL =
            "已过科目覆盖了本次全部科目，没有需要备考的内容了。请调整已过科目的勾选（未通过的科目不要勾）。";
    public static final String MATERIAL_DEFAULT_HINT =
            "我已按该考试的官方大纲模块预置了节级目录，直接点「跳过这一步」即可使用；也可以粘贴自己的目录替换它。";
    public static final String DIAGNOSIS_ASK = "请对下面每个模块选择掌握程度，薄弱模块会在计划里前置并多排任务。";
    /** 诊断网格三态（前端按此渲染，不硬编码；顺序即由弱到强） */
    public static final List<String> DIAGNOSIS_STATES = List.of("没学过", "学过忘了", "较熟");
    public static final String DIAGNOSIS_SKIP = "这次先不做模块自评，系统会按通用难度安排。";
    public static final String DIAGNOSIS_DONE = "模块自评已记下，薄弱模块会在计划里前置。有教材目录或考纲要点吗？可以粘贴，也可以跳过。";
    public static final String EXAM_DIMENSIONS_SAVED = "考试维度已记下。";

    /** 练习频率偏好（SKILL 专属，模板占位符 {practiceFrequency}；跳过考试配置分支） */
    public static final String PRACTICE_FREQUENCY_ASK =
            "你希望怎么安排练习节奏？选一个最贴近你日常的，我会按它切分任务时长。";
    public static final List<String> PRACTICE_FREQUENCY_OPTIONS = List.of("每日", "隔日", "周末集中");

    public static String practiceFrequencyOk(String label) {
        return "好，按「" + label + "」来安排练习。";
    }

    public static final String EXAM_PROJECTION_STALE =
            "科目资料已变更，请重新确认科目后再生成。";

    public static final String ASSESS_SKIPPED =
            "这次先不填基础水平，系统会从基础内容开始安排（这不代表你零基础）。\n"
            + "有教材目录或考纲要点吗？可以粘贴，也可以跳过。";

    /* ------------------------------ GOTO / GENERATING ------------------------------ */

    public static String gotoSlot(String fieldName, String hint) {
        return "好，我们回到「" + fieldName + "」这一步重新确认。" + hint;
    }

    public static final String GENERATING = "已提交生成，正在为你拆分阶段与任务…";

    public static final String GENERATE_RETRY = "上一次生成失败了，正在按原填写结果重新生成…";

    public static final String DEADLINE_EXPIRED_ON_GENERATE =
            "填写时用的考试日期已经过去了，请重新给一个晚于今天的日期。";

    public static String missingOnGenerate(String missingJoined) {
        return "还差：" + missingJoined + "，补齐后才能生成。";
    }
}
