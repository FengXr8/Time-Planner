package com.timeplanner.plan.chat;

import com.timeplanner.annotation.RequirePermission;
import com.timeplanner.common.Result;
import com.timeplanner.plan.chat.dto.ChatConfirmRequest;
import com.timeplanner.plan.chat.dto.ChatSendRequest;
import com.timeplanner.plan.chat.dto.ChatSessionVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 模块 D 对话层接口（《B1 方案》§5）
 * 权限复用 plan:create / plan:view，不新增权限码；归属一律取 JWT 中的 userId。
 */
@RestController
@RequestMapping("/api/plan-chat/sessions")
public class ChatSessionController {

    private final PlanChatService chatService;

    public ChatSessionController(PlanChatService chatService) {
        this.chatService = chatService;
    }

    /** 创建会话：返回第一问 + 空槽位快照；未结束会话达上限返回 409 + 会话列表 */
    @PostMapping
    @RequirePermission("plan:create")
    public Result<ChatSessionVO> create(@RequestAttribute("currentUserId") Long userId) {
        return Result.ok(chatService.create(userId));
    }

    /** 恢复会话：消息全量 + stage/slots/planId/planStatus（联查实时）+ degraded */
    @GetMapping("/{id}")
    @RequirePermission("plan:view")
    public Result<ChatSessionVO> get(@RequestAttribute("currentUserId") Long userId,
                                     @PathVariable Long id) {
        return Result.ok(chatService.get(userId, id));
    }

    /** 一轮文本：clientMsgId 幂等；CAS 冲突 409 + 快照 */
    @PostMapping("/{id}/messages")
    @RequirePermission("plan:create")
    public Result<ChatSessionVO> send(@RequestAttribute("currentUserId") Long userId,
                                      @PathVariable Long id,
                                      @Valid @RequestBody ChatSendRequest req) {
        return Result.ok(chatService.send(userId, id, req));
    }

    /** 确定性控件提交：expectVersion 做 CAS，写槽位为幂等赋值语义 */
    @PostMapping("/{id}/confirm")
    @RequirePermission("plan:create")
    public Result<ChatSessionVO> confirm(@RequestAttribute("currentUserId") Long userId,
                                         @PathVariable Long id,
                                         @Valid @RequestBody ChatConfirmRequest req) {
        return Result.ok(chatService.confirm(userId, id, req));
    }

    /** 提交生成：数据库级幂等（uk_chat_session），FAILED 重试复用同一 planId */
    @PostMapping("/{id}/generate")
    @RequirePermission("plan:create")
    public Result<ChatSessionVO> generate(@RequestAttribute("currentUserId") Long userId,
                                          @PathVariable Long id) {
        return Result.ok(chatService.generate(userId, id));
    }

    /** 关闭会话：数据不删；生成中允许（异步照常完成） */
    @DeleteMapping("/{id}")
    @RequirePermission("plan:create")
    public Result<ChatSessionVO> close(@RequestAttribute("currentUserId") Long userId,
                                       @PathVariable Long id) {
        return Result.ok(chatService.close(userId, id));
    }
}
