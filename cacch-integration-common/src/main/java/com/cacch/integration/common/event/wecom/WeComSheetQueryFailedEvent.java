package com.cacch.integration.common.event.wecom;

/**
 * 企微在线表格查询失败事件
 *
 * @param docId  在线表格 docid
 * @param action 失败的查询动作，如「查询子表行列信息」
 * @param reason 失败原因
 * @author hongfu_zhou@cacch.com
 */
public record WeComSheetQueryFailedEvent(String docId, String action, String reason) {
}
