package com.cacch.integration.common.dto.heart;

import java.util.List;

/**
 * Heart 订单批量提交结果
 *
 * @param status       整体状态，取值见 {@code HeartOrderConstants.SUBMIT_STATUS_*}
 * @param message      整体说明
 * @param total        本轮待处理邮件数
 * @param successCount 写入成功的邮件数
 * @param failedCount  失败邮件数（待处理数减成功数）
 * @param hasMore      待处理邮件是否达到单轮上限
 * @param items        单条处理明细（当前流程无明细，固定为空列表）
 * @author hongfu_zhou@cacch.com
 */
public record HeartOrderBatchSubmitResult(String status, String message, int total,
                                          int successCount, int failedCount, boolean hasMore,
                                          List<HeartOrderItemSubmitResult> items) {
}
