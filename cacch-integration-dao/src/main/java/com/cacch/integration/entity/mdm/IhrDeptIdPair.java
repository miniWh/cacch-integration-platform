package com.cacch.integration.entity.mdm;

import lombok.Data;

/**
 * iHR 部门编号投影 —— 部门主档关联的 iHR 部门 ID 与上级部门 ID
 *
 * <p>企微通讯录部门 id 与 iHR 部门 id 为同一套编号，下游接口的 id / parentid
 * 直接取本投影值，不再经过 {@code mdm_dept_target_ref} 翻译。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
public class IhrDeptIdPair {

    /**
     * iHR 部门 ID（数字字符串）
     */
    private String ihrDeptId;

    /**
     * iHR 上级部门 ID（数字字符串；根部门为 null 或 0）
     */
    private String ihrParentId;
}
