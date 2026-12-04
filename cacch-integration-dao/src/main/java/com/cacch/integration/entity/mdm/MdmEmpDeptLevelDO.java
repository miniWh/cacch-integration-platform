package com.cacch.integration.entity.mdm;

import lombok.Data;

/**
 * 人员部门层级查询结果 DO（非表映射，仅承载递归查询结果）
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
public class MdmEmpDeptLevelDO {

    /**
     * 人员编号
     */
    private String empNo;

    /**
     * 人员姓名
     */
    private String empName;

    /**
     * 层级：1-本人所在部门，逐级递增至根节点
     */
    private Integer levelNo;

    /**
     * 部门编号
     */
    private String deptCode;

    /**
     * 部门名称
     */
    private String deptName;

    /**
     * 部门负责人 ID（iHR staffId）
     */
    private String principalStaffId;

    /**
     * 部门负责人编号
     */
    private String leaderNo;

    /**
     * 部门负责人姓名
     */
    private String leaderName;
}
