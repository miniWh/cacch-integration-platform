package com.cacch.integration.service.heart.api;

import com.cacch.integration.common.exception.BizException;

/**
 * Heart 客户 PO 客户信用余额服务接口
 *
 * <p>建单前调用 NC 视图 {@code V_QC_cus_credit} 实时查询客户信用余额，
 * 取字段 {@code nbalancemny}（单位：元）回写 PO 主表 {@code customer_balance}，
 * 并将状态推进为 {@code CREDIT_RESOLVED}，作为建单前最后一个阻断状态。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IHeartCreditService {

    /**
     * 查询并回写指定 PO 的客户信用余额
     *
     * <p>查询无数据、余额字段缺失或无法解析为数值时抛出异常，由调用方阻断建单并回写失败原因；
     * 余额数值不做阈值判断，按 NC 实际返回（含 0 与负数）写入。</p>
     *
     * @param poId PO 主键（t_integration_crm_heart_po.id）
     * @return 跳过原因，回写成功返回 {@code null}
     * @throws BizException poId 为空（PARAM_MISSING）、PO 不存在或处理状态不在预期范围（PARAM_INVALID）、
     *                      NC 查询失败或无数据（INTEGRATION_ERROR）
     */
    String resolveAndSaveCredit(Long poId);
}
