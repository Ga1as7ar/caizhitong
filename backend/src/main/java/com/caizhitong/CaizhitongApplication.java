package com.caizhitong;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 材智通 —— 智慧材料库数字化管理系统 启动类。
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@MapperScan(basePackages = "com.caizhitong", annotationClass = org.apache.ibatis.annotations.Mapper.class)
@EnableAsync
@EnableCaching
@EnableScheduling
public class CaizhitongApplication {
    public static void main(String[] args) {
        SpringApplication.run(CaizhitongApplication.class, args);
    }
}
