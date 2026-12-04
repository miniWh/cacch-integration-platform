package com.cacch.integration.controller.mdm;

import com.cacch.integration.common.constant.mdm.MdmEmpLogConstants;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.Result;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.convert.mdm.MdmEmpDeptLevelConverter;
import com.cacch.integration.dto.mdm.vo.MdmEmpDeptLevelVO;
import com.cacch.integration.service.mdm.api.IMdmEmpQueryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 人员主数据（MDM）查询 REST 接口
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Validated
@RestController
@RequestMapping("/api/v1/mdm/emp")
@RequiredArgsConstructor
public class MdmEmpQueryController {

    private final IMdmEmpQueryService mdmEmpQueryService;
    private final MdmEmpDeptLevelConverter mdmEmpDeptLevelConverter;

    /**
     * 按人员编号查询本人及各级部门信息
     *
     * @param empNo 人员编号（必填）
     * @return 每级一行的部门层级视图，按层级升序；人员不存在或无当前有效任职时返回空列表
     */
    @GetMapping("/dept-levels")
    public Result<List<MdmEmpDeptLevelVO>> listDeptLevels(@RequestParam(required = false) String empNo) {
        if (!StringUtils.hasText(empNo)) {
            throw new BizException(ResultCode.PARAM_MISSING, "empNo 不能为空");
        }
        log.info("【{}】收到人员部门层级查询请求，empNo={}", MdmEmpLogConstants.LOG_BIZ, empNo);
        return Result.success(mdmEmpDeptLevelConverter.toVOList(mdmEmpQueryService.listDeptLevelsByEmpNo(empNo)));
    }
}
