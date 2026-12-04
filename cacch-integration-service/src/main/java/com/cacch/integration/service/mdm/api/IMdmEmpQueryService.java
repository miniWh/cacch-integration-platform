package com.cacch.integration.service.mdm.api;

import com.cacch.integration.entity.mdm.MdmEmpDeptLevelDO;

import java.util.List;

/**
 * 人员主数据（MDM）查询 Service 接口
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IMdmEmpQueryService {

    /**
     * 按人员编号查询本人及各级部门信息（本人所在部门 → 根节点）
     *
     * @param empNo 人员编号（非空）
     * @return 每级一行的部门层级结果，按层级升序；人员不存在或无当前有效任职时返回空列表
     */
    List<MdmEmpDeptLevelDO> listDeptLevelsByEmpNo(String empNo);
}
