package com.cacch.integration.common.event.heart;

/**
 * Heart 待建订单表格回写失败事件
 *
 * <p>订单提交过程中回写「待建订单」或搬移「已建订单」失败时发布，
 * 由 Manager 监听器转换为企微告警，需人工核对表格与库内数据。</p>
 *
 * @param roundId 轮次标识，用于告警去重
 * @param poNo    PO 号，整轮失败时可为 {@code null}
 * @param stage   失败阶段
 * @param reason  失败原因
 * @author hongfu_zhou@cacch.com
 */
public record HeartPoSheetWriteFailedEvent(String roundId, String poNo, String stage, String reason) {
}
