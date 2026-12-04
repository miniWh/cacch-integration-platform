package com.cacch.integration.service.mdm.api.impl;

import com.cacch.integration.common.constant.mdm.MdmEmpLogConstants;
import com.cacch.integration.common.constant.mdm.MdmLogConstants;
import com.cacch.integration.entity.mdm.MdmEmpDeptLevelDO;
import com.cacch.integration.mapper.mdm.MdmEmpMapper;
import com.cacch.integration.service.mdm.api.IMdmEmpQueryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.util.List;

/**
 * 人员主数据（MDM）查询 Service 实现
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MdmEmpQueryServiceImpl implements IMdmEmpQueryService {

    private final MdmEmpMapper mdmEmpMapper;

    @Override
    public List<MdmEmpDeptLevelDO> listDeptLevelsByEmpNo(String empNo) {
        String queryEmpNo = empNo.trim();
        log.info("【{}】{} 开始，empNo={}",
                MdmEmpLogConstants.LOG_BIZ, MdmLogConstants.buildAction("人员部门层级查询"), queryEmpNo);

        List<MdmEmpDeptLevelDO> levels = mdmEmpMapper.selectDeptLevelsByEmpNo(queryEmpNo);
        if (CollectionUtils.isEmpty(levels)) {
            log.info("【{}】{} 终止：人员不存在或无当前有效任职，empNo={}",
                    MdmEmpLogConstants.LOG_BIZ, MdmLogConstants.buildAction("人员部门层级查询"), queryEmpNo);
            return List.of();
        }

        log.info("【{}】{} 完成，empNo={}，层级数={}",
                MdmEmpLogConstants.LOG_BIZ, MdmLogConstants.buildAction("人员部门层级查询"), queryEmpNo, levels.size());
        return levels;
    }
}
