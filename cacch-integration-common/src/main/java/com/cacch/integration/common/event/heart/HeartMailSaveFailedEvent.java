package com.cacch.integration.common.event.heart;

/**
 * 邮件入库失败事件
 *
 * <p>由邮件拉取服务在单轮入库结束后发布，编排层统一转换企微告警，
 * 避免 Service 直接依赖告警通道。</p>
 *
 * @param roundId 本轮标识，用于告警去重
 * @param mailKey 邮件去重键
 * @param subject 邮件主题
 * @param reason  失败原因
 * @author hongfu_zhou@cacch.com
 */
public record HeartMailSaveFailedEvent(String roundId, String mailKey, String subject, String reason) {
}
