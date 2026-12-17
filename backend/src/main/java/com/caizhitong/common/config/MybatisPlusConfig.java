package com.caizhitong.common.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.baomidou.mybatisplus.extension.parser.JsqlParserGlobal;
import com.baomidou.mybatisplus.extension.parser.cache.JdkSerialCaffeineJsqlParseCache;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.BlockAttackInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.apache.ibatis.reflection.MetaObject;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.time.OffsetDateTime;

/** MyBatis-Plus: 分页、乐观锁、防全表更新删除; 自动填充 created_at/updated_at。 */
@Configuration
public class MybatisPlusConfig {

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        // 分页/防全表更新插件会对每条 SQL 调用 JSqlParser 解析(压测火焰图热点)。SQL 文本是参数化的,
        // 同一语句文本恒定, 因此启用解析结果缓存(Caffeine, 序列化副本防止插件改写污染缓存)。
        JsqlParserGlobal.setJsqlParseCache(new JdkSerialCaffeineJsqlParseCache(
                c -> c.maximumSize(1024).expireAfterAccess(Duration.ofHours(1))));
        MybatisPlusInterceptor i = new MybatisPlusInterceptor();
        PaginationInnerInterceptor page = new PaginationInnerInterceptor(DbType.POSTGRE_SQL);
        page.setMaxLimit(1000L);
        i.addInnerInterceptor(page);
        i.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
        i.addInnerInterceptor(new BlockAttackInnerInterceptor());
        return i;
    }

    @Bean
    public MetaObjectHandler metaObjectHandler() {
        return new MetaObjectHandler() {
            @Override
            public void insertFill(MetaObject m) {
                OffsetDateTime now = OffsetDateTime.now();
                strictInsertFill(m, "createdAt", OffsetDateTime.class, now);
                strictInsertFill(m, "updatedAt", OffsetDateTime.class, now);
            }

            @Override
            public void updateFill(MetaObject m) {
                setFieldValByName("updatedAt", OffsetDateTime.now(), m);
            }
        };
    }
}
