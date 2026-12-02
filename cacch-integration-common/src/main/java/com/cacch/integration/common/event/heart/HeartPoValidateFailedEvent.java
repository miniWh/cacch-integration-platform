package com.cacch.integration.common.event.heart;

/**
 * Heart 单条 PO 规则校验异常事件
 *
 * <p>单条 PO 校验抛出异常时发布，保留待校验状态等待下一轮重试；
 * 由告警监听器统一发送企微提醒，避免异常仅停留在日志中。</p>
 *
 * @param roundId 轮次标识，用于告警去重
 * @param poNo    PO 单号
 * @param reason  异常原因
 * @author hongfu_zhou@cacch.com
 */
public record HeartPoValidateFailedEvent(String roundId, String poNo, String reason) {
}
