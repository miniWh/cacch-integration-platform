package com.cacch.integration.common.event.nc;

/**
 * 用友 NC Token 获取失败事件
 *
 * <p>Service 层获取 Token 发生接口异常时发布，由告警监听器统一发送企微提醒，
 * 避免 Service 直接依赖告警通道。</p>
 *
 * @param usercode 用户编码，用于告警定位
 * @param reason   异常原因
 * @author hongfu_zhou@cacch.com
 */
public record NcTokenFetchFailedEvent(String usercode, String reason) {
}
