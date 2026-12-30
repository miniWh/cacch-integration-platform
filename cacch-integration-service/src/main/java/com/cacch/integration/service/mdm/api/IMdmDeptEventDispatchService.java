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
     * 按「部门个数」查询待投递明细，同一部门的全部明细一次取全
     *
     * <p>部门顺序为「事件类型优先级 → 部门层级深度 → 创建时间」，
     * 取到前 {@code deptLimit} 个部门后回捞其全部待投递明细。</p>
     *
     * @param targetSysCode 下游系统编码
     * @param deptLimit     本轮处理部门个数上限
     * @return 待投递明细（按执行顺序排列）；无数据返回空列表
     */
    List<MdmDeptEventDeliveryDO> findPendingBatchByDept(String targetSysCode, Integer deptLimit);

    /**
     * 查询待投递部门 ID，部门排序口径与明细查询一致
     *
     * @param targetSysCode 下游系统编码
     * @param deptLimit     部门个数上限
     * @return 待投递部门 ID（按分发顺序排列）；无数据返回空列表
     */
    List<Long> findPendingDeptIds(String targetSysCode, Integer deptLimit);

    /**
     * 标记投递成功
     *
     * @param deliveryId 投递明细 ID
     */
    void markProcessed(Long deliveryId);

    /**
     * 标记投递失败（终态）：累加失败次数并记录原因，不自动重试
     *
     * <p>失败一次即结束，需人工核实后调用 {@link #requeueFailedByDeptId(Long)} 恢复为待投递。</p>
     *
     * @param deliveryId 投递明细 ID
     * @param error      失败原因（超长会被截断）
     */
    void markFailure(Long deliveryId, String error);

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
     * 人工恢复：把指定部门投递失败的明细重置为待投递
     *
     * <p>只重置企微下游且状态为 {@code FAILED} 的明细，投递记录本身保留不清理；
     * 下一轮 trigger 会重新执行该部门。</p>
     *
     * @param deptId 部门主档 ID
     * @return 重置为待投递的明细条数
     */
    int requeueFailedByDeptId(Long deptId);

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
