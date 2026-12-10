package com.cacch.integration.service.heart.api;

import com.cacch.integration.common.dto.heart.HeartOrderCreateResult;
import com.cacch.integration.common.dto.heart.HeartSheetOrderRow;
import com.cacch.integration.common.exception.BizException;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Heart 订单提交服务接口
 *
 * <p>负责「待建订单」在线表格数据落库、处理认领与建单前的 CRM 字段补全。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IHeartOrderCommitService {

    /**
     * 将同一 PO 的在线表格行落库
     *
     * <p>主表每个 PO 一行、子表每条明细一行；已存在时仅覆盖表格来源列，
     * 已补全的 CRM 字段（港口/目的地对象、信用余额、BOM 版本、附件、商品ID）保持不变。</p>
     *
     * @param rows 同一 PO 的全部明细行，按表格行序排列
     * @return PO 主键
     * @throws BizException 表格行为空或 PO 号为空
     */
    Long upsertFromSheet(List<HeartSheetOrderRow> rows);

    /**
     * 认领 PO 的处理权
     *
     * <p>仅当 PO 未被认领或认领已超时（{@code CREATE_CLAIM_TIMEOUT_MINUTES}）时认领成功，
     * 用于避免同一订单被多个定时任务重复处理。</p>
     *
     * @param poId       PO 主键
     * @param claimToken 认领令牌，本轮唯一
     * @return 认领成功返回 {@code true}
     */
    boolean tryClaim(Long poId, String claimToken);

    /**
     * 补全 CRM 建单所需字段并调用新增合同接口，同时维护订单状态
     *
     * <p>依次执行：港口/目的地 → 信用余额 → BOM → 附件 → 建单；
     * 开始时置为「建单处理」，成功置为「已建单」并记录建单时间，失败置为「建单失败」并记录原因。</p>
     *
     * @param roundId    轮次标识，用于告警去重
     * @param poId       PO 主键
     * @param claimToken 认领令牌，状态变更仅在认领仍归属本令牌时生效
     * @param orderTime  建单时间
     * @return 建单结果
     */
    HeartOrderCreateResult completeAndCreate(String roundId, Long poId, String claimToken, LocalDateTime orderTime);

    /**
     * 释放 PO 的处理认领
     *
     * @param poId       PO 主键
     * @param claimToken 认领令牌
     */
    void releaseClaim(Long poId, String claimToken);

    /**
     * 按 PO 号查询 PO 主键
     *
     * @param poNo PO 号
     * @return PO 主键，不存在时返回 {@code null}
     */
    Long findPoId(String poNo);
}
