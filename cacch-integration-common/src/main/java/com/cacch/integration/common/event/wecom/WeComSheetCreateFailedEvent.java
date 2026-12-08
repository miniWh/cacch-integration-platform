package com.cacch.integration.common.event.wecom;

/**
 * 企微在线表格文档创建失败事件
 *
 * @param docName 文档名称
 * @param reason  失败原因
 * @author hongfu_zhou@cacch.com
 */
public record WeComSheetCreateFailedEvent(String docName, String reason) {
}
