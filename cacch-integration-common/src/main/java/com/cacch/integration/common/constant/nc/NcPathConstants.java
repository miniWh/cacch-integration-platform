package com.cacch.integration.common.constant.nc;

/**
 * 用友 NC 接口路径常量
 *
 * @author hongfu_zhou@cacch.com
 */
public final class NcPathConstants {

    private NcPathConstants() {
    }

    /**
     * 获取 Token 路径（POST）
     */
    public static final String GET_TOKEN_PATH = "/uapws/rest/apiservice/getToken";

    /**
     * 视图数据查询路径（POST），NC 各业务视图的统一查询入口
     */
    public static final String VIEW_QUERY_PATH = "/uapws/rest/uapbd/dataquerymanage/query";
}
