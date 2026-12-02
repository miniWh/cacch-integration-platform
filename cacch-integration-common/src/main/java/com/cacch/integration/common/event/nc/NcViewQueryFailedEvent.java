package com.cacch.integration.common.event.nc;

/**
 * 用友 NC 视图查询失败事件
 *
 * <p>Service 层查询视图发生接口异常或业务失败时发布，由告警监听器统一发送企微提醒，
 * 避免 Service 直接依赖告警通道。</p>
 *
 * @param usercode 用户编码，用于告警定位
 * @param viewname 视图名称
 * @param code     客户编码
 * @param reason   异常原因
 * @author hongfu_zhou@cacch.com
 */
public record NcViewQueryFailedEvent(String usercode, String viewname, String code, String reason) {
}
