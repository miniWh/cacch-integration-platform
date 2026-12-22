package com.cacch.integration.service.mdm.api;

import com.cacch.integration.entity.mdm.IhrDeptIdPair;
import com.cacch.integration.entity.mdm.MdmDeptDO;
import com.cacch.integration.entity.mdm.MdmDeptEventDeliveryDO;

import java.util.List;

/**
 * 部门事件分发服务 — 事件源分发、投递明细状态推进与下游映射维护
 *
 * <p>所有数据库访问收敛在本服务，Manager 层只做编排，不直接操作 Mapper。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IMdmDeptEventDispatchService {

    /**
     * 分发待处理事件：为每个启用的下游生成投递明细，并把事件置为已分发
     *
     * @param limit 单轮处理事件上限
     * @return 本轮分发的事件条数
     */
    int dispatchPendingEvents(int limit);

    /**
     * 将长时间停留在 PROCESSING 的投递明细回置为 PENDING（进程崩溃兜底）
     *
     * @param staleMinutes 超时阈值（分钟）
     * @return 回置条数
     */
    int resetStaleProcessing(int staleMinutes);

    /**
     * 认领待投递明细（并发安全，父部门优先，仅认领未达最大重试次数的明细）
     *
     * @param targetSysCode 下游系统编码
     * @param limit         单轮认领条数
     * @param maxRetryCount 最大可重试次数（retry_count 未达到上限才参与认领）
     * @return 已置为 PROCESSING 的投递明细；无数据返回空列表
     */
    List<MdmDeptEventDeliveryDO> claimBatch(String targetSysCode, int limit, int maxRetryCount);

    /**
     * 标记投递成功
     *
     * @param deliveryId 投递明细 ID
     */
    void markProcessed(Long deliveryId);

    /**
     * 标记投递失败：累加重试次数，并按可重试标志与最大次数原子决定最终状态
     *
     * <p>{@code retryable=true} 且 {@code retry_count + 1 < maxRetryCount} → PENDING 待下轮重试，
     * 其余（业务失败 OR 重试耗尽）一律置 FAILED 终态。</p>
     *
     * @param deliveryId    投递明细 ID
     * @param retryable     true 表示暂时性失败可重试；false 表示业务失败直接 FAILED
     * @param maxRetryCount 最大可重试次数
     * @param error         失败原因
     */
    void markFailure(Long deliveryId, boolean retryable, int maxRetryCount, String error);

    /**
     * 抢占失败通知配额（同一投递按最小间隔去重）
     *
     * @param deliveryId           投递明细 ID
     * @param alertIntervalMinutes 最小通知间隔（分钟）
     * @return true 表示本次允许发送通知
     */
    boolean tryMarkAlerted(Long deliveryId, int alertIntervalMinutes);

    /**
     * 查询部门主档
     *
     * @param deptId 部门主档 ID
     * @return 部门主档；不存在返回 null
     */
    MdmDeptDO findDept(Long deptId);

    /**
     * 查询部门在指定下游系统的实体 ID
     *
     * @param deptId        部门主档 ID
     * @param targetSysCode 下游系统编码
     * @return 下游实体 ID；无映射返回 null
     */
    String findTargetId(Long deptId, String targetSysCode);

    /**
     * 保存（幂等写入）部门下游实体映射
     *
     * @param deptId         部门主档 ID
     * @param targetSysCode  下游系统编码
     * @param targetEntityId 下游实体 ID
     */
    void saveTargetRef(Long deptId, String targetSysCode, String targetEntityId);

    /**
     * 逻辑删除部门下游实体映射
     *
     * @param deptId        部门主档 ID
     * @param targetSysCode 下游系统编码
     */
    void removeTargetRef(Long deptId, String targetSysCode);

    /**
     * 人工重放：把不分发事件重置为待分发
     *
     * @param eventId 事件幂等键
     * @return 影响行数，1 表示重置成功
     */
    int reopenIgnoredEvent(String eventId);

    /**
     * 通用重放：清空指定部门的下游投递全链路状态，让 trigger 重新从头分发
     *
     * <p>三层联合事务：事件主表重置为 NEW、所有投递明细逻辑删除（让 UNIQUE 约束不挡重新插入）、
     * 所有下游映射逻辑删除（让 Handler 幂等收敛逻辑正确走 create 分支而非误走 update）。</p>
     *
     * @param deptId 部门主档 ID
     * @return 三层重置的影响行数之和（事件 + delivery + targetRef）
     */
    int replayByDeptId(Long deptId);

    /**
     * 查询部门主档对应的 iHR 部门编号与上级部门编号
     *
     * @param deptId 部门主档 ID
     * @return iHR 部门编号投影；无来源映射返回 null
     */
    IhrDeptIdPair findIhrDeptIdPair(Long deptId);

    /**
     * 记录下游接口请求参数
     *
     * @param deliveryId  投递明细 ID
     * @param requestJson 请求参数 JSON 文本
     */
    void recordRequest(Long deliveryId, String requestJson);

    /**
     * 记录下游接口响应参数
     *
     * @param deliveryId   投递明细 ID
     * @param responseJson 响应参数 JSON 文本
     */
    void recordResponse(Long deliveryId, String responseJson);
}
