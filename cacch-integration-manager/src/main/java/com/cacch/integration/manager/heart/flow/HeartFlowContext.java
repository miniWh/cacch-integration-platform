package com.cacch.integration.manager.heart.flow;

import com.cacch.integration.common.constant.heart.HeartOrderConstants;
import com.cacch.integration.common.dto.heart.HeartMailPullResult;
import com.cacch.integration.common.dto.heart.HeartOrderItemSubmitResult;
import com.cacch.integration.common.dto.heart.HeartPoParseRoundResult;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Heart 流程上下文
 *
 * <p>在同一次调用的各阶段间传递入参与阶段产出，避免阶段方法通过返回值层层组装。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Getter
public class HeartFlowContext {

    /**
     * 本轮标识，用于告警去重
     */
    private final String roundId;

    /**
     * 拉取开始时间，可为空
     */
    private final LocalDateTime startTime;

    /**
     * 拉取结束时间，可为空
     */
    private final LocalDateTime endTime;

    /**
     * 建单阶段单条处理结果
     */
    private final List<HeartOrderItemSubmitResult> submitItems = new ArrayList<>();

    /**
     * 邮件拉取入库结果
     */
    private HeartMailPullResult pullResult;

    /**
     * 邮件解析落库结果
     */
    private HeartPoParseRoundResult parseResult;

    /**
     * 建单成功条数
     */
    private int successCount;

    /**
     * 建单失败条数
     */
    private int failedCount;

    /**
     * 是否仍有待处理 PO
     */
    private boolean hasMore;

    /**
     * 构造流程上下文
     *
     * @param roundId   本轮标识
     * @param startTime 拉取开始时间，可为空
     * @param endTime   拉取结束时间，可为空
     */
    public HeartFlowContext(String roundId, LocalDateTime startTime, LocalDateTime endTime) {
        this.roundId = roundId;
        this.startTime = startTime;
        this.endTime = endTime;
    }

    /**
     * 记录邮件拉取结果
     *
     * @param pullResult 拉取结果
     */
    public void attachPullResult(HeartMailPullResult pullResult) {
        this.pullResult = pullResult;
    }

    /**
     * 记录邮件解析结果
     *
     * @param parseResult 解析结果
     */
    public void attachParseResult(HeartPoParseRoundResult parseResult) {
        this.parseResult = parseResult;
    }

    /**
     * 记录单条 PO 处理结果并累计成功/失败数
     *
     * @param item 单条处理结果
     */
    public void recordSubmitItem(HeartOrderItemSubmitResult item) {
        submitItems.add(item);
        if (HeartOrderConstants.SUBMIT_STATUS_SUCCESS.equals(item.status())) {
            successCount++;
        } else {
            failedCount++;
        }
    }

    /**
     * 标记是否仍有待处理 PO
     *
     * @param hasMore 是否仍有剩余
     */
    public void markHasMore(boolean hasMore) {
        this.hasMore = hasMore;
    }
}
