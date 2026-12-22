package com.cacch.integration.service.heart.api;

import com.cacch.integration.common.dto.heart.HeartMailPullResult;
import com.cacch.integration.integration.heart.client.dto.HeartMailInfo;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Heart 邮件拉取服务
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IHeartMailService {

    /**
     * 拉取指定时间区间内的邮件摘要
     *
     * @param startTime 开始时间，为空时取当天 00:00:00
     * @param endTime   结束时间，为空时取当天 23:59:59
     * @return 邮件摘要列表
     */
    List<HeartMailInfo> queryMails(LocalDateTime startTime, LocalDateTime endTime);

    /**
     * 拉取邮件并入库（含失败邮件重试）
     *
     * <p>先重试历史失败邮件，再拉取指定区间的新邮件；正文与 PDF 附件一并落库，
     * 以 {@code mail_key}（Message-ID，缺失时 UID）去重，重复邮件跳过。</p>
     *
     * <p>传入 {@code startTime} 即为手动区间模式：完全以入参为准，不读取也不推进 Redis 游标，保证区间内数据全部扫描、不跳过；
     * 未传时按时间游标增量拉取。</p>
     *
     * @param startTime 开始时间，非空时进入手动区间模式（不读游标），为空时取游标增量起点
     * @param endTime   结束时间，为空时取当天 23:59:59
     * @param roundId   本轮标识，用于失败告警去重
     * @return 执行结果（含拉取、重试、成功、失败、跳过统计与明细）
     */
    HeartMailPullResult pullAndSaveMails(LocalDateTime startTime, LocalDateTime endTime, String roundId);

    /**
     * 强制释放邮件拉取分布式锁（仅供运维/测试使用，不校验持有者）
     *
     * @return 释放前锁的剩余过期时间（毫秒）；key 不存在返回 -2，存在但无过期时间返回 -1
     */
    long forceReleasePullLock();
}
