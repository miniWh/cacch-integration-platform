package com.cacch.integration.common.event.wecom;

/**
 * 企微智能表格创建失败事件
 *
 * <p>Service 层调用企微新建智能表格文档接口异常时发布，由告警监听器统一发送企微提醒，
 * 避免 Service 直接依赖告警通道。</p>
 *
 * @param docName 文档名称，用于告警定位
 * @param reason  异常原因
 * @author hongfu_zhou@cacch.com
 */
public record WeComSmartSheetCreateFailedEvent(String docName, String reason) {
}
