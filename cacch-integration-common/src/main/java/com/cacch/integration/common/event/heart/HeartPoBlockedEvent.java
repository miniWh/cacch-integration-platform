package com.cacch.integration.common.event.heart;

/**
 * PO 建单阻断事件
 *
 * <p>建单阶段单条 PO 处理失败时发布，编排层按是否需人工复核选择告警类型。</p>
 *
 * @param roundId      本轮标识，用于告警去重
 * @param poNo         客户 PO 号
 * @param cacPoNo      本系统 PO 号
 * @param status       处理状态
 * @param message      阻断原因
 * @param manualReview 是否需人工复核
 * @author hongfu_zhou@cacch.com
 */
public record HeartPoBlockedEvent(String roundId, String poNo, String cacPoNo, String status,
                                  String message, boolean manualReview) {
}
