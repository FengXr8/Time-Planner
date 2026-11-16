package com.timeplanner.plan.chat.stage;

import com.timeplanner.plan.chat.ChatSlotCodec;
import com.timeplanner.plan.chat.entity.PlanChatSession;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 一次对话轮次的上下文（文本轮与确定性控件轮共用）
 *
 * 职责边界：
 * - 处理器只往 lines 里塞模板话术、改 slots 与 stage；
 * - LLM 调用一律经 ChatLlmService，本类只记录"是否调用/是否成功"，由 PlanChatService 计算降级 streak。
 */
public class Turn {

    private final PlanChatSession session;
    private final Map<String, Object> slots;
    private final String text;
    private final boolean llmAllowed;
    private final LocalDate today;

    private ChatStage stage;
    private final List<AgentLine> lines = new ArrayList<>();

    private boolean llmAttempted;
    private boolean llmOk;

    private int degradeStreak;
    private int degraded;

    /** GOTO_SLOT 触发的跳转不能被"改完回摘要"规则再次弹回摘要 */
    private boolean jumpSuppressed;

    /** exam_profile_json 的当前值；处理器可改写，ChatCommitService 统一提交 */
    private String examProfileJson;

    public Turn(PlanChatSession session, Map<String, Object> slots, String text,
                boolean llmAllowed, LocalDate today) {
        this.session = session;
        this.slots = slots;
        this.text = text;
        this.llmAllowed = llmAllowed;
        this.today = today;
        this.stage = ChatStage.from(session.getStage());
        this.examProfileJson = session.getExamProfileJson();
        this.degradeStreak = session.getDegradeStreak() == null ? 0 : session.getDegradeStreak();
        this.degraded = session.getDegraded() == null ? 0 : session.getDegraded();
    }

    /* ------------------------------ 只读 ------------------------------ */

    public Long userId() {
        return session.getUserId();
    }

    public Long sessionId() {
        return session.getId();
    }

    public Map<String, Object> slots() {
        return slots;
    }

    public String text() {
        return text;
    }

    public boolean hasText() {
        return text != null && !text.isBlank();
    }

    public boolean llmAllowed() {
        return llmAllowed;
    }

    public LocalDate today() {
        return today;
    }

    public ChatStage stage() {
        return stage;
    }

    public List<AgentLine> lines() {
        return lines;
    }

    public boolean llmAttempted() {
        return llmAttempted;
    }

    public boolean llmOk() {
        return llmOk;
    }

    public int degradeStreak() {
        return degradeStreak;
    }

    public int degraded() {
        return degraded;
    }

    public boolean jumpSuppressed() {
        return jumpSuppressed;
    }

    /** 是否处于"从摘要点修改进来"的编辑态（话术改用短回显） */
    public boolean editing() {
        return ChatSlotCodec.returnSummary(slots);
    }

    /* ------------------------------ 写入 ------------------------------ */

    public void stage(ChatStage next) {
        this.stage = next;
    }

    public void say(String content) {
        lines.add(AgentLine.of(content));
    }

    public void say(String content, String display) {
        lines.add(AgentLine.echo(content, display));
    }

    public void suppressJump() {
        this.jumpSuppressed = true;
    }

    public String examProfileJson() {
        return examProfileJson;
    }

    public void setExamProfileJson(String examProfileJson) {
        this.examProfileJson = examProfileJson;
    }

    /** LLM 调用结果登记：只认"成功/失败"，不区分第几次尝试 */
    public void markLlm(boolean ok) {
        this.llmAttempted = true;
        this.llmOk = this.llmOk || ok;
    }

    /** 连续降级计数：本次有调用才变动；成功清零，失败 +1；连续 2 轮置 degraded=1（不回退） */
    public void applyDegrade() {
        if (!llmAttempted) {
            return;
        }
        if (llmOk) {
            degradeStreak = 0;
            return;
        }
        degradeStreak = degradeStreak + 1;
        if (degradeStreak >= 2) {
            degraded = 1;
        }
    }
}
