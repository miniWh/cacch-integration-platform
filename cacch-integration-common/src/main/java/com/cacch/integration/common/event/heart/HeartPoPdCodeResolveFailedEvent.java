package com.cacch.integration.common.event.heart;

/**
 * Heart PO 物料编码解析失败事件
 *
 * <p>在线表格数据落库前查询 CRM 商品获取物料编码失败时发布，
 * 由 Manager 监听器转换为企微告警；本 PO 本轮提交失败，下一轮自动重试。</p>
 *
 * @param poNo   客户 PO 号
 * @param reason 失败原因
 * @author hongfu_zhou@cacch.com
 */
public record HeartPoPdCodeResolveFailedEvent(String poNo, String reason) {
}
