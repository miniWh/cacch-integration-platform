package com.cacch.integration.service.hongtu.api;

import com.cacch.integration.integration.hongtu.client.dto.HongtuOrgInfo;

import java.util.List;

/**
 * 鸿图（旷视）组织服务
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IHongtuOrgService {

    /**
     * 查询组织树（扁平列表，层级关系由 parentUuid 表达）
     *
     * @param orgName 机构名，可为空；为空查询全量组织树
     * @return 组织节点列表，无数据时返回空列表
     * @throws com.cacch.integration.common.exception.BizException 配置缺失或查询失败时抛出
     */
    List<HongtuOrgInfo> queryOrgTree(String orgName);
}
