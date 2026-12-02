package com.cacch.integration.common.constant.nc;

/**
 * 用友 NC 视图查询业务参数常量
 *
 * @author hongfu_zhou@cacch.com
 */
public final class NcViewConstants {

    private NcViewConstants() {
    }

    /**
     * 客户信用余额查询固定视图名
     *
     * <p>NC 视图查询为统一接口，本常量仅标识客户信用余额查询场景使用的视图。</p>
     */
    public static final String CREDIT_BALANCE_VIEW = "V_QC_cus_credit";

    /**
     * 默认页码
     */
    public static final int DEFAULT_PAGE_NUM = 1;

    /**
     * 默认每页数量
     */
    public static final int DEFAULT_PAGE_SIZE = 500;
}
