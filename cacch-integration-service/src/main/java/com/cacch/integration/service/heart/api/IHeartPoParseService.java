package com.cacch.integration.service.heart.api;

import com.cacch.integration.common.dto.heart.HeartPoParseRoundResult;
import com.cacch.integration.entity.heart.HeartPoDO;
import com.cacch.integration.entity.heart.HeartPoItemDO;

import java.time.LocalDateTime;
import java.util.List;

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
     * 查询指定时间之后新增的已解析 PO，按创建时间升序
     *
     * @param createdAfter 创建时间下限（含），为空时返回空列表
     * @return 待写入表格的 PO 主表列表，无数据时返回空列表
     */
    List<HeartPoDO> listParsedPos(LocalDateTime createdAfter);

    /**
     * 按 PO 主键批量查询明细行，按 PO 主键、行号升序
     *
     * @param poIds PO 主键集合，为空时返回空列表
     * @return 明细行列表，无数据时返回空列表
     */
    List<HeartPoItemDO> listItemsByPoIds(List<Long> poIds);
}
