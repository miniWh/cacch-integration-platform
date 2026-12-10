package com.cacch.integration.service.heart.api;

import com.cacch.integration.common.exception.BizException;

/**
 * Heart 客户 PO 港口与目的地解析服务接口
 *
 * <p>以 PO 上的港口名称（启运港 / 目的港）为关键字，调用勤策自定义对象
 * {@code object_yEQGF__c} 查询对应港口对象 ID；目的地按 {@code destination_name} 调用
 * {@code object_65Zui__c} 查询目的地对象 ID（为空时回退固定关键字）。查询结果分别回写
 * {@code t_integration_crm_heart_po.port_of_loading_id / port_of_discharge_id / destination_id}；
 * 已存在对象 ID 的项不再重复查询，保证重试幂等。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IHeartPortService {

    /**
     * 解析并回写指定 PO 的启运港、目的港、目的地对象 ID
     *
     * <p>名称未匹配、匹配多条或缺 id 均不抛异常，只把原因追加到 PO 备注并返回，
     * 由调度下一轮重试；三项齐全时才推进 {@code PORT_RESOLVED}。</p>
     *
     * @param poId PO 主键（t_integration_crm_heart_po.id）
     * @return 跳过原因，全部解析成功返回 {@code null}
     * @throws BizException poId 为空（PARAM_MISSING）、PO 不存在或处理状态早于 SERIAL_NUMBERED 无法推进（PARAM_INVALID）、
     *                      查询调用失败（INTEGRATION_ERROR）
     */
    String resolveAndSavePorts(Long poId);

    /**
     * 按港口名称查询勤策港口对象 ID
     *
     * @param portName 港口名称关键字（来自 PO 的启运港 / 目的港列）
     * @param portType 港口类型标识（启运港 / 目的港），仅用于日志
     * @return 港口对象 ID，未匹配时返回 {@code null}
     */
    String resolvePortObjectId(String portName, String portType);

    /**
     * 按港口名称查询勤策港口对象名称
     *
     * <p>用于在线表格展示：返回勤策港口对象中维护的名称，未匹配时返回 {@code null}。</p>
     *
     * @param portName 港口名称关键字（来自 PO 解析的目的港原文或目的地）
     * @param portType 港口类型标识（启运港 / 目的港），仅用于日志
     * @return 港口对象名称，未匹配时返回 {@code null}
     * @throws BizException 查询调用失败（INTEGRATION_ERROR）
     */
    String resolvePortName(String portName, String portType);

    /**
     * 按目的地名称查询勤策目的地对象 ID
     *
     * @param destinationName 目的地名称关键字（来自 PO 的 destination_name 列）
     * @return 目的地对象 ID，未匹配时返回 {@code null}
     */
    String resolveDestinationObjectId(String destinationName);
}
