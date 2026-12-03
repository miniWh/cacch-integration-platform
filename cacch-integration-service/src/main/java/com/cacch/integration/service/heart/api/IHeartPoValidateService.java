package com.cacch.integration.service.heart.api;

import java.util.List;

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

    /**
     * 校验指定 PO，不推进处理状态（临时测试接口使用）
     *
     * <p>与正式校验共用规则与费用/毛利计算，但不改变 {@code process_status}、不发布阻断事件；
     * 校验不通过时仅回写 {@code fail_reason} 与备注。</p>
     *
     * @param poId PO 主键
     * @return 不通过原因列表；校验通过时返回空列表
     */
    List<String> validateForTest(Long poId);
}
