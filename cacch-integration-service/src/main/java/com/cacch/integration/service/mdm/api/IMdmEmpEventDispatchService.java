package com.cacch.integration.service.mdm.api;

import com.cacch.integration.entity.mdm.MdmEmpDO;
import com.cacch.integration.entity.mdm.MdmEmpEventDeliveryDO;

import java.util.List;

/**
 * 人员事件分发服务 —— 待分发事件生成待核对投递明细、人工核对状态流转、下游映射维护
 *
 * <p>当前只把拟推送参数写入 {@code request_body} 供人工核对，不调用任何下游接口。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IMdmEmpEventDispatchService {

    /**
     * 扫描待分发事件（status = NEW），为每个启用下游生成一条待核对投递明细
     *
     * <p>同一事件 + 下游唯一：已存在明细时复位为待核对并刷新拟推送参数（支持人工重放）。</p>
     *
     * @param limit 单轮事件条数
     * @return 实际分发事件数
     */
    int dispatchPendingEvents(int limit);

    /**
     * 统计待核对条数
     *
     * @param targetSysCode 下游系统编码
     * @return 待核对条数
     */
    int countPending(String targetSysCode);

    /**
     * 标记核对通过
     *
     * @param deliveryId 投递明细 ID
     */
    void markProcessed(Long deliveryId);

    /**
     * 标记核对不通过（终态）
     *
     * @param deliveryId 投递明细 ID
     * @param error      不通过原因
     */
    void markFailure(Long deliveryId, String error);

    /**
     * 查询投递明细
     *
     * @param deliveryId 投递明细 ID
     * @return 投递明细；不存在返回 null
     */
    MdmEmpEventDeliveryDO findDelivery(Long deliveryId);

    /**
     * 查询人员主档
     *
     * @param empId 人员主档 ID
     * @return 人员主档；不存在返回 null
     */
    MdmEmpDO findEmp(Long empId);

    /**
     * 查询人员当前主任职所属部门对应的 iHR 部门 ID（即企微部门 id）
     *
     * @param deptId 部门主档 ID
     * @return iHR 部门 ID；未找到返回 null
     */
    String findIhrDeptId(Long deptId);

    /**
     * 回写下游实体映射
     *
     * @param empId          人员主档 ID
     * @param targetSysCode  下游系统编码
     * @param targetEntityId 下游实体 ID（企微成员 userid，取工号）
     */
    void saveTargetRef(Long empId, String targetSysCode, String targetEntityId);

    /**
     * 人工重放：把不分发事件重置为待分发（IGNORED → NEW）
     *
     * @param eventId 事件幂等键
     * @return 影响行数，1 表示重置成功
     */
    int reopenIgnoredEvent(String eventId);

    /**
     * 人工恢复：把指定人员核对不通过的明细重置为待核对
     *
     * @param empId 人员主档 ID
     * @return 重置条数
     */
    int requeueFailedByEmpId(Long empId);

    /**
     * 查询待推送明细（按创建时间升序）
     *
     * @param targetSysCode 下游系统编码
     * @param limit         单轮条数
     * @return 待推送明细
     */
    List<MdmEmpEventDeliveryDO> findPendingBatch(String targetSysCode, int limit);

    /**
     * 领取待推送明细：置为推送中
     *
     * @param deliveryId 投递明细 ID
     * @return true 表示领取成功
     */
    boolean markProcessing(Long deliveryId);

    /**
     * 记录下游响应报文
     *
     * @param deliveryId   投递明细 ID
     * @param responseBody 响应 JSON 文本
     */
    void saveResponse(Long deliveryId, String responseBody);

    /**
     * 查询人员当前主任职的部门主档 ID
     *
     * <p>优先取当前有效主任职；员工已离职时降级取最近一段主任职，保证仍可拿到部门。</p>
     *
     * @param empId 人员主档 ID
     * @return 部门主档 ID；从未有主任职返回 null
     */
    Long findPrincipalDeptId(Long empId);

    /**
     * 决定推送到企微的实际动作
     *
     * <p>事件类型为离职时直接删除；其余事件在「无当前有效主任职但存在历史任职」时
     * 视为员工已离职，同样按删除处理，避免对已离职人员执行更新。</p>
     *
     * @param eventType 事件类型（HIRE / LEAVE / REHIRE / TRANSFER / UPDATE）
     * @param empId     人员主档 ID
     * @return CREATE / UPDATE / DELETE
     */
    String resolvePushAction(String eventType, Long empId);

    /**
     * 查询部门主档对应的企微部门 ID
     *
     * @param deptId 部门主档 ID
     * @return 企微部门 ID；未映射返回 null
     */
    String findWeComDeptId(Long deptId);
}
