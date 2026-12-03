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

    /**
     * 解析本地固定路径 PDF 样本并落库，供临时测试接口使用
     *
     * <p>不读取邮箱、不调用 CRM：按 PO 号命中时覆盖主表字段与明细（明细按行号原地覆盖，多余行物理删除），
     * 未命中时新增为 {@code PARSED}；重复调用不推进处理状态。</p>
     *
     * @param filePath 本地 PDF 绝对路径
     * @return 落库后的 PO 主键
     * @throws IllegalStateException 读取文件失败或 PO 号未识别时抛出
     */
    Long parseLocalPdf(String filePath);
}
