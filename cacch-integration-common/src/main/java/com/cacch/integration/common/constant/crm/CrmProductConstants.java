package com.cacch.integration.common.constant.crm;

/**
 * 勤策 CRM 商品域业务参数常量
 *
 * @author hongfu_zhou@cacch.com
 */
public final class CrmProductConstants {

    private CrmProductConstants() {
    }

    /**
     * 查询商品默认页码
     */
    public static final int DEFAULT_PAGE_NUMBER = 1;

    /**
     * 查询商品单页条数（服务端固定每页 1000 条）
     */
    public static final int DEFAULT_PAGE_SIZE = 1000;

    /**
     * 全量正常商品本地缓存时长（分钟），短时间内多个 PO 落库复用，避免重复拉取全量商品
     */
    public static final int PRODUCT_CACHE_TTL_MINUTES = 10;

    /**
     * 拉取全量商品的最大页数，防止服务端分页异常时无限循环
     */
    public static final int PRODUCT_MAX_PAGES = 20;

    /**
     * 商品状态：已删除
     */
    public static final String STATUS_DELETED = "0";
}
