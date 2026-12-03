package com.timeplanner.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.timeplanner.entity.CheckinStat;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

public interface CheckinStatMapper extends BaseMapper<CheckinStat> {

    /** 某用户某月全部统计快照（打卡热力日历用），按日期升序 */
    @Select("""
            SELECT id, user_id, stat_date, total_count, done_count, skipped_count,
                   completion_rate, success, streak, created_at, updated_at
            FROM checkin_stat
            WHERE user_id = #{userId} AND stat_date BETWEEN #{start} AND #{end}
            ORDER BY stat_date
            """)
    List<CheckinStat> selectMonthStats(@Param("userId") Long userId,
                                       @Param("start") LocalDate start,
                                       @Param("end") LocalDate end);

    /** 全历史最大连续成功天数 */
    @Select("SELECT COALESCE(MAX(streak), 0) FROM checkin_stat WHERE user_id = #{userId}")
    Integer selectMaxStreakEver(@Param("userId") Long userId);
}
