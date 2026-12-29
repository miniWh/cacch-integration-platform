package com.cacch.integration.common.event.hongtu;

/**
 * 鸿图（旷视）人员查询失败事件
 *
 * <p>Service 层调用人员查询接口发生业务失败或调用异常时发布，由告警监听器统一发送企微提醒，
 * 避免 Service 直接依赖告警通道。</p>
 *
 * @param uuid   人员 uuid，用于告警定位
 * @param reason 异常原因
 * @author hongfu_zhou@cacch.com
 */
public record HongtuPersonQueryFailedEvent(String uuid, String reason) {
}
