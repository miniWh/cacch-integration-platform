package com.cacch.integration.manager.mdm.support;

import com.cacch.integration.entity.mdm.MdmDeptDO;
import com.cacch.integration.entity.mdm.MdmDeptEventDeliveryDO;
import com.cacch.integration.manager.mdm.support.model.TargetDispatchResult;

import java.util.List;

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

    /**
     * 投递前预检 —— 命中「下游已存在且与本地一致」的明细可自行置为已处理
     *
     * <p>默认原样返回、不做任何过滤，未实现该能力的下游行为不变。</p>
     *
     * <p>TODO(临时预检) 部门数据修复完成后删除本方法及各下游的覆盖实现。</p>
     *
     * @param batch 本轮待投递明细
     * @return 仍需投递的明细
     */
    default List<MdmDeptEventDeliveryDO> precheck(List<MdmDeptEventDeliveryDO> batch) {
        return batch;
    }
}
