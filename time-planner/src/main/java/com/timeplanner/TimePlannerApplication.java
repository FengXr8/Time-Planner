package com.timeplanner;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

/**
 * 基于大语言模型的个人时间管理与任务规划系统
 * 启动类 —— 工程第一步（检查点 CP-1）：本类能启动即代表骨架搭建成功
 */
@SpringBootApplication
@MapperScan({"com.timeplanner.mapper", "com.timeplanner.plan.mapper", "com.timeplanner.plan.dispatch",
        "com.timeplanner.plan.replan.mapper"})
public class TimePlannerApplication {

    public static void main(String[] args) {
        SpringApplication.run(TimePlannerApplication.class, args);
    }

    /** 分页插件（列表查询用） */
    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        return interceptor;
    }
}
