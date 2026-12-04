package com.cacch.integration.service.heart.api;

import com.cacch.integration.common.dto.heart.HeartPoParseRoundResult;

/**
 * Heart 邮件 PO 解析服务
 *
 * <p>消费已入库的 {@code MAIL_RECEIVED} 邮件，逐封下载 PDF 附件并调用 AI 解析，
 * 将结构化结果落库至 PO 主表与明细表，并推进邮件状态。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IHeartPoParseService {

    /**
     * 解析待处理邮件并落库 PO 记录
     *
     * @param maxPerRound 单批最多解析邮件数，小于等于 0 时取默认值
     * @param roundId     本轮标识，用于失败告警去重
     * @return 本轮解析结果（新增 PO 数 + 失败明细）
     */
    HeartPoParseRoundResult parsePendingMails(int maxPerRound, String roundId);
}
