package com.cacch.integration.common.event.hongtu;

/**
 * 鸿图（旷视）组织树查询失败事件
 *
 * <p>Service 层调用组织树查询接口发生业务失败或调用异常时发布，由告警监听器统一发送企微应用消息，
 * 避免 Service 直接依赖告警通道。</p>
 *
 * @param orgName 机构名，为空表示全量查询
 * @param reason  异常原因
 * @author hongfu_zhou@cacch.com
 */
public record HongtuOrgTreeQueryFailedEvent(String orgName, String reason) {
}
