package com.cacch.integration.common.config.mdm;

import com.cacch.integration.common.constant.mdm.MdmDeptDispatchConstants;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * 部门事件分发配置 —— 对应 {@code mdm.event-dispatch.*}
 *
 * <p>使用构造器绑定，禁止注解式注入与可变 Setter。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@ConfigurationProperties(prefix = "mdm.event-dispatch")
public class MdmEventDispatchProperties {

    /**
     * 是否启用分发任务
     */
    private final Boolean enabled;

    /**
     * 单轮每个下游的认领条数
     */
    private final Integer batchSize;

    /**
     * PROCESSING 超时回置阈值（分钟）
     */
    private final Integer staleMinutes;

    /**
     * 同一投递失败通知的最小间隔（分钟）
     */
    private final Integer alertIntervalMinutes;

    /**
     * 启用的下游系统编码列表
     */
    private final List<String> targets;

    /**
     * 构造器绑定
     *
     * @param enabled              是否启用
     * @param batchSize            单轮认领条数
     * @param staleMinutes         PROCESSING 超时阈值（分钟）
     * @param alertIntervalMinutes 失败通知最小间隔（分钟）
     * @param targets              下游系统编码列表
     */
    public MdmEventDispatchProperties(Boolean enabled,
                                      Integer batchSize,
                                      Integer staleMinutes,
                                      Integer alertIntervalMinutes,
                                      List<String> targets) {
        this.enabled = enabled;
        this.batchSize = batchSize;
        this.staleMinutes = staleMinutes;
        this.alertIntervalMinutes = alertIntervalMinutes;
        this.targets = targets;
    }

    /**
     * 是否启用分发任务
     *
     * @return true 表示启用
     */
    public boolean isEnabled() {
        return Boolean.TRUE.equals(enabled);
    }

    /**
     * 单轮认领条数（缺省 50）
     *
     * @return 认领条数
     */
    public int getBatchSize() {
        return batchSize == null || batchSize <= 0 ? MdmDeptDispatchConstants.DEFAULT_BATCH_SIZE : batchSize;
    }

    /**
     * PROCESSING 超时阈值（缺省 30 分钟）
     *
     * @return 超时分钟数
     */
    public int getStaleMinutes() {
        return staleMinutes == null || staleMinutes <= 0 ? MdmDeptDispatchConstants.DEFAULT_STALE_MINUTES : staleMinutes;
    }

    /**
     * 失败通知最小间隔（缺省 30 分钟）
     *
     * @return 间隔分钟数
     */
    public int getAlertIntervalMinutes() {
        return alertIntervalMinutes == null || alertIntervalMinutes <= 0 ? MdmDeptDispatchConstants.DEFAULT_ALERT_INTERVAL_MINUTES : alertIntervalMinutes;
    }

    /**
     * 启用的下游系统编码列表（缺省仅企微）
     *
     * @return 下游系统编码列表
     */
    public List<String> getTargets() {
        return targets == null || targets.isEmpty() ? List.of(MdmDeptDispatchConstants.TARGET_SYS_WECOM) : List.copyOf(targets);
    }
}
