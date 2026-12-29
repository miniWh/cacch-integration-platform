package com.cacch.integration.common.config.mdm;

import com.cacch.integration.common.constant.mdm.MdmDeptDispatchConstants;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.CollectionUtils;

import java.util.List;

/**
 * 部门事件分发配置 —— 对应 {@code mdm.event-dispatch.*}
 *
 * <p>使用构造器绑定，禁止注解式注入与可变 Setter。配置键沿用历史前缀
 * {@code mdm.event-dispatch}，与人员分发的 {@code mdm.emp-dispatch} 相互独立。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@ConfigurationProperties(prefix = "mdm.event-dispatch")
public class MdmDeptDispatchProperties {

    /**
     * 是否启用分发任务
     */
    private final Boolean enabled;

    /**
     * 是否预演模式：true 时只比对下游现状并记录结论，不调用下游写接口
     */
    private final Boolean dryRun;

    /**
     * 单轮每个下游的待投递条数
     */
    private final Integer batchSize;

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
     * @param dryRun               是否预演模式
     * @param batchSize            单轮待投递条数
     * @param alertIntervalMinutes 失败通知最小间隔（分钟）
     * @param targets              下游系统编码列表
     */
    public MdmDeptDispatchProperties(Boolean enabled,
                                     Boolean dryRun,
                                     Integer batchSize,
                                     Integer alertIntervalMinutes,
                                     List<String> targets) {
        this.enabled = enabled;
        this.dryRun = dryRun;
        this.batchSize = batchSize;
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
     * 是否预演模式（缺省 false）
     *
     * @return true 表示只比对不调用下游写接口
     */
    public boolean isDryRun() {
        return Boolean.TRUE.equals(dryRun);
    }

    /**
     * 单轮待投递条数（缺省 50）
     *
     * @return 单轮条数
     */
    public int getBatchSize() {
        return batchSize == null || batchSize <= 0 ? MdmDeptDispatchConstants.DEFAULT_BATCH_SIZE : batchSize;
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
        return CollectionUtils.isEmpty(targets) ? List.of(MdmDeptDispatchConstants.TARGET_SYS_WECOM) : List.copyOf(targets);
    }
}
