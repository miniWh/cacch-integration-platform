package com.cacch.integration.common.dto.heart;

import com.cacch.integration.common.dto.batch.BatchProcessResult;
import lombok.Getter;
import lombok.Setter;

/**
 * Heart 邮件拉取入库执行结果
 *
 * <p>成功 / 失败 / 跳过计数与明细由 {@link BatchProcessResult} 统一维护，
 * 本类仅补充执行层面的统计字段。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Getter
@Setter
public class HeartMailPullResult extends BatchProcessResult<HeartMailPullItem> {

    /**
     * 本轮从邮箱拉取的邮件数
     */
    private int pulled;

    /**
     * 本轮重试处理的历史失败邮件数
     */
    private int retried;

    /**
     * 本轮续拉批次数量
     */
    private int batchCount;

    /**
     * 本轮耗时（毫秒）
     */
    private long elapsedMs;

    /**
     * 本轮跳过原因，正常执行时为 null（如拉取锁被其他任务占用）
     */
    private String skipReason;

    /**
     * 跳过来自拉取锁占用时，锁的剩余过期时间（毫秒）；未跳过时为 0
     */
    private long lockRemainMillis;
}
