package com.cacch.integration.manager.mdm.support;

import com.cacch.integration.entity.mdm.MdmDeptDO;
import com.cacch.integration.entity.mdm.MdmDeptEventDeliveryDO;
import com.cacch.integration.manager.mdm.support.model.TargetDispatchResult;

/**
 * 下游系统部门事件处理器 — 新增下游只需实现本接口并注册为 Spring Bean
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IDeptEventTargetHandler {

    /**
     * 下游系统编码，需与 {@code mdm.event-dispatch.targets} 配置一致
     *
     * @return 下游系统编码
     */
    String targetSysCode();

    /**
     * 执行单条投递
     *
     * @param dept     部门主档（非空）
     * @param delivery 投递明细
     * @return 处理结果
     */
    TargetDispatchResult dispatch(MdmDeptDO dept, MdmDeptEventDeliveryDO delivery);
}
