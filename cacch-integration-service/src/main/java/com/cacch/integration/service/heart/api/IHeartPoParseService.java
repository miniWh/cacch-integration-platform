package com.cacch.integration.service.heart.api;

import com.cacch.integration.entity.heart.HeartMailDO;
import com.cacch.integration.integration.heart.client.dto.HeartPoInfo;

import java.util.List;

/**
 * Heart 邮件 PO 解析服务
 *
 * <p>消费已入库的待处理邮件，逐封下载 PDF 附件并调用 AI 解析，
 * 返回结构化结果供上层直接写入在线表格，不再落库 PO 主表/明细表。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IHeartPoParseService {

    /**
     * 查询待解析邮件（有附件，且为已接收或解析失败且在重试次数内），按主键升序
     *
     * @param maxPerRound 单批最多返回邮件数，小于等于 0 时取默认值
     * @return 待解析邮件列表，无数据时返回空列表
     */
    List<HeartMailDO> listPendingParseMails(int maxPerRound);

    /**
     * 解析单封邮件下的全部 PDF 附件（不落库）
     *
     * <p>无 PDF 附件置 {@code SKIP}；AI 解析失败置 {@code PARSE_FAILED} 并发布失败事件；
     * 解析成功后由调用方写入在线表格并调用 {@link #markMailParsed(Long)}。</p>
     *
     * @param mail    邮件数据
     * @param roundId 本轮标识，用于失败告警去重
     * @return AI 解析结果列表，无附件或解析失败时返回空列表
     */
    List<HeartPoInfo> parseMailForSheet(HeartMailDO mail, String roundId);

    /**
     * 标记邮件为已解析（写表成功）
     *
     * @param mailId 邮件主键
     */
    void markMailParsed(Long mailId);

    /**
     * 标记邮件解析失败并累计重试次数，超过最大重试次数转人工复核，同时发布解析失败事件
     *
     * @param mail       邮件数据
     * @param roundId    本轮标识，用于失败告警去重
     * @param failReason 失败原因
     */
    void markMailParseFailed(HeartMailDO mail, String roundId, String failReason);
}
