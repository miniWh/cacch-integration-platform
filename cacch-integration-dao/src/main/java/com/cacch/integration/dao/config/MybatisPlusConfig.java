package com.cacch.integration.dao.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.apache.ibatis.reflection.MetaObject;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.LocalDateTime;

/**
 * MyBatis-Plus 全局配置
 *
 * <p>包含：自动填充审计字段、分页拦截器（PostgreSQL 方言）。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Configuration
@MapperScan("com.cacch.integration.mapper")
public class MybatisPlusConfig {

    /**
     * MyBatis-Plus 插件集合
     *
     * <p>注册分页拦截器，方言为 PostgreSQL。未注册此 Bean 时 {@code selectPage}
     * 不会拼接 LIMIT，会返回全量数据。</p>
     *
     * @return 插件拦截器
     */
    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.POSTGRE_SQL));
        return interceptor;
    }

    @Bean
    public MetaObjectHandler metaObjectHandler() {
        return new MetaObjectHandler() {
            @Override
            public void insertFill(MetaObject metaObject) {
                LocalDateTime now = LocalDateTime.now();
                strictInsertFill(metaObject, "createdAt", LocalDateTime.class, now);
                strictInsertFill(metaObject, "updatedAt", LocalDateTime.class, now);
            }

            @Override
            public void updateFill(MetaObject metaObject) {
                // 无条件覆盖：updateById 的实体多来自查询结果，updatedAt 已是非空旧值，
                // strictUpdateFill 会因「非空」跳过填充，导致 updated_at 永远停留在插入时刻
                this.setFieldValByName("updatedAt", LocalDateTime.now(), metaObject);
            }
        };
    }
}
