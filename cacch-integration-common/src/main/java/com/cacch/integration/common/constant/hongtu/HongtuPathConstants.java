package com.cacch.integration.common.constant.hongtu;

/**
 * 鸿图（旷视）接口路径常量
 *
 * @author hongfu_zhou@cacch.com
 */
public final class HongtuPathConstants {

    private HongtuPathConstants() {
    }

    /**
     * 根据 uuid 返回人员信息路径（POST），参与签名计算的 uri 与此完全一致
     */
    public static final String PERSON_QUERY_PATH = "/v1/api/person/query";

    /**
     * 查询组织树路径（POST），参与签名计算的 uri 与此完全一致
     */
    public static final String ORG_TREE_PATH = "/v1/api/org/tree";
}
