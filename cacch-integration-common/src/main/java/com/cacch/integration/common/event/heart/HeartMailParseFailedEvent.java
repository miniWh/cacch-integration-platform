package com.cacch.integration.common.event.heart;

/**
 * 邮件解析失败事件
 *
 * <p>由 PO 解析服务在单封邮件解析失败时发布，编排层统一转换企微告警。</p>
 *
 * @param roundId 本轮标识，用于告警去重
 * @param mailKey 邮件去重键
 * @param subject 邮件主题
 * @param reason  失败原因
 * @author hongfu_zhou@cacch.com
 */
public record HeartMailParseFailedEvent(String roundId, String mailKey, String subject, String reason) {
}
