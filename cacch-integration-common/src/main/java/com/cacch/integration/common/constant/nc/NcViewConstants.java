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
     * 客户信用余额查询固定用户编码
     */
    public static final String CREDIT_BALANCE_USERCODE = "qince";

    /**
     * 客户信用余额查询固定客户编码
     */
    public static final String CREDIT_BALANCE_CUSTOMER_CODE = "S1212000018";

    /**
     * 客户信用余额字段名（单位：元）
     */
    public static final String CREDIT_BALANCE_FIELD = "nbalancemny";

    /**
     * 默认页码
     */
    public static final int DEFAULT_PAGE_NUM = 1;

    /**
     * 默认每页数量
     */
    public static final int DEFAULT_PAGE_SIZE = 500;
}
