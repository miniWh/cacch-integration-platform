package com.cacch.integration.common.constant.nc;

/**
 * 用友 NC 业务参数常量
 *
 * @author hongfu_zhou@cacch.com
 */
public final class NcConstants {

    private NcConstants() {
    }

    /**
     * NC 接口成功返回码（响应字段 code）
     */
    public static final String SUCCESS_CODE = "200";

    /**
     * NC 接口成功状态标识（响应字段 success）
     */
    public static final String SUCCESS_FLAG_TRUE = "true";

    /**
     * Token 默认缓存分钟数（NC 未返回有效期，按经验值缓存，可通过配置覆盖）
     */
    public static final int DEFAULT_TOKEN_CACHE_MINUTES = 20;
}
