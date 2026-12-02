package com.cacch.integration.service.heart.api;

/**
 * Heart PO 规则校验服务
 *
 * <p>对 AI 解析落库的 PO 执行确定性校验：产品简称映射、箱数×单箱量=升数、金额一致性、
 * 目的港规范化、包干费取价与毛利率重算；通过则推进为 {@code CUSTOMER_RESOLVED}，
 * 不通过转 {@code MANUAL_REVIEW} 并记录原因。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IHeartPoValidateService {

    /**
     * 校验处于 {@code PARSED} 状态的 PO 并推进状态
     *
     * @param maxPerRound 单轮最多校验条数，小于等于 0 时使用默认值
     * @param roundId     轮次标识，用于阻断与异常告警去重
     * @return 校验通过条数
     */
    int validatePendingPos(int maxPerRound, String roundId);
}
