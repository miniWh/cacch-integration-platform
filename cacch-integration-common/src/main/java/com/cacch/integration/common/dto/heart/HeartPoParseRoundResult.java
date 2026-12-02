package com.cacch.integration.common.dto.heart;

import lombok.Getter;

import java.util.ArrayList;
import java.util.List;

/**
 * Heart 邮件解析轮次结果
 *
 * <p>除新增 PO 计数外，回传单封解析失败明细，供编排层逐条发送企微告警。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Getter
public class HeartPoParseRoundResult {

    /**
     * 本轮扫描的待解析邮件数
     */
    private final int processed;

    /**
     * 本轮新增 PO 条数
     */
    private final int created;

    /**
     * 解析失败明细
     */
    private final List<HeartPoParseFailure> failures = new ArrayList<>();

    /**
     * 构造解析轮次结果
     *
     * @param processed 本轮扫描的待解析邮件数
     * @param created   本轮新增 PO 条数
     */
    public HeartPoParseRoundResult(int processed, int created) {
        this.processed = processed;
        this.created = created;
    }

    /**
     * 记录一条解析失败明细
     *
     * @param failure 失败明细
     */
    public void addFailure(HeartPoParseFailure failure) {
        failures.add(failure);
    }
}
