package com.timeplanner.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.timeplanner.entity.User;
import org.apache.ibatis.annotations.Mapper;

/**
 * 用户表 Mapper —— 继承 BaseMapper 即拥有单表 CRUD，无需写 SQL
 */
@Mapper
public interface UserMapper extends BaseMapper<User> {
}
