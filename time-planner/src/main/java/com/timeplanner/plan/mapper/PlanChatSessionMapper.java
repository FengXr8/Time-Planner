package com.timeplanner.plan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.timeplanner.plan.chat.entity.PlanChatSession;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 对话会话 Mapper（放在已扫描的 com.timeplanner.plan.mapper 包内，
 * 避免改动 TimePlannerApplication 的 @MapperScan 白名单）
 */
public interface PlanChatSessionMapper extends BaseMapper<PlanChatSession> {

    /** generate 入口：锁会话行，串行化同一会话的生成提交（§4.3-①） */
    @Select("SELECT * FROM plan_chat_session WHERE id = #{id} FOR UPDATE")
    PlanChatSession selectByIdForUpdate(@Param("id") Long id);

    /**
     * 乐观锁更新（§4.2-④a）：版本不符返回 0 行，调用方据此回滚并返回 409。
     * 一次 SQL 同时完成 阶段/槽位/轮数/降级标记 的原子提交。
     */
    @Update("""
            UPDATE plan_chat_session
               SET stage = #{stage},
                   slots = #{slots},
                   plan_id = #{planId},
                   status = #{status},
                   degraded = #{degraded},
                   degrade_streak = #{degradeStreak},
                   msg_count = #{msgCount},
                   version = version + 1
             WHERE id = #{id} AND version = #{version}
            """)
    int casUpdate(@Param("id") Long id,
                  @Param("version") Integer version,
                  @Param("stage") String stage,
                  @Param("slots") String slots,
                  @Param("planId") Long planId,
                  @Param("status") String status,
                  @Param("degraded") Integer degraded,
                  @Param("degradeStreak") Integer degradeStreak,
                  @Param("msgCount") Integer msgCount);

    /**
     * 带 exam_profile_json 的乐观锁提交：对话轮次用这一个。
     * close/generate 仍走原 casUpdate —— UPDATE 不列该列，档案保持不变。
     */
    @Update("""
            UPDATE plan_chat_session
               SET stage = #{stage},
                   slots = #{slots},
                   exam_profile_json = #{examProfileJson},
                   plan_id = #{planId},
                   status = #{status},
                   degraded = #{degraded},
                   degrade_streak = #{degradeStreak},
                   msg_count = #{msgCount},
                   version = version + 1
             WHERE id = #{id} AND version = #{version}
            """)
    int casUpdateWithProfile(@Param("id") Long id,
                             @Param("version") Integer version,
                             @Param("stage") String stage,
                             @Param("slots") String slots,
                             @Param("examProfileJson") String examProfileJson,
                             @Param("planId") Long planId,
                             @Param("status") String status,
                             @Param("degraded") Integer degraded,
                             @Param("degradeStreak") Integer degradeStreak,
                             @Param("msgCount") Integer msgCount);

    /** 同用户未结束（收集中）会话数：上限 3 */
    @Select("SELECT COUNT(*) FROM plan_chat_session WHERE user_id = #{userId} AND status = 'OPEN'")
    int countOpen(@Param("userId") Long userId);

    @Select("SELECT * FROM plan_chat_session WHERE user_id = #{userId} AND status = 'OPEN' ORDER BY updated_at DESC")
    List<PlanChatSession> selectOpen(@Param("userId") Long userId);

    /**
     * 计划生成终态后自动关闭关联会话：只把仍在 GENERATING 的会话置 CLOSED。
     * close/generate 入口的 casUpdate 已处理 OPEN→GENERATING 等常规流转，
     * 本方法用于异步生成完成的回调闭环（前端 localStorage 不会再脏）。
     */
    @Update("""
            UPDATE plan_chat_session
               SET status = 'CLOSED', version = version + 1
             WHERE id = #{sessionId}
               AND status = 'GENERATING'
            """)
    int closeGenerating(@Param("sessionId") Long sessionId);
}
