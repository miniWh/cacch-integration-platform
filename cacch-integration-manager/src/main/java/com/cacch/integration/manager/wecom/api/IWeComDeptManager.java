package com.cacch.integration.manager.wecom.api;

import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptDetailInfo;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptIdInfo;

import java.util.List;

/**
 * 企微通讯录部门编排 — 通讯录应用取 token 后查询部门
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IWeComDeptManager {

    /**
     * 获取子部门 ID 列表
     *
     * @param parentId 父部门 id；为 null 时查询全量组织架构
     * @return 子部门 ID 列表，无子部门时返回空列表
     */
    List<WeComDeptIdInfo> listDeptId(Long parentId);

    /**
     * 获取单个部门详情
     *
     * @param wecomDeptId 企微部门 id
     * @return 部门详情
     */
    WeComDeptDetailInfo getDept(long wecomDeptId);
}
