package com.cacch.integration.service.mdm.api;

import com.cacch.integration.common.enums.mdm.MdmIngestResultEnum;
import com.cacch.integration.integration.ihr.client.dto.IhrDepartment;

import java.util.Collection;
import java.util.List;

/**
 * 部门主数据（MDM）单部门落库 Service 接口
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IMdmDeptIngestService {

    /**
     * 单部门落库（单部门事务粒度，纯 DB 操作）
     *
     * <p>幂等规则：
     * <ul>
     *     <li>rowHash 与数据质量标识均未变化：跳过后续所有处理（不写 stg 贴源层）</li>
     *     <li>事件幂等键 = SHA-256(deptUuid:eventType:idBasis)，重复事件重置为待消费</li>
     *     <li>主档只存主数据侧标识：iHR parentDepartmentCode 翻译为 parentDeptId（mdm_dept.id），
     *         iHR staffId 经员工来源映射翻译为 principalEmpId（mdm_emp.id），翻译不到置空</li>
     *     <li>数据质量不达标（dqFlag=1）只停发事件，主档与来源映射照常写入</li>
     * </ul></p>
     *
     * @param dept       iHR 部门实体（非 null，须包含 uuid）
     * @param rawJson    iHR 原始响应报文原文（贴源用，可为 null）
     * @param etlBatchNo ETL 批次号（本轮拉取唯一）
     * @return 落库结果（已落库 / 无变化跳过）
     * @throws com.cacch.integration.common.exception.BizException DB 写入失败或事件 payload 序列化失败时抛出（事务回滚）
     */
    MdmIngestResultEnum ingestOne(IhrDepartment dept, String rawJson, String etlBatchNo);

    /**
     * 停用比对 —— 将 mdm_dept 中已不在 iHR 存活集合内的部门置为停用并写 DISABLE 事件
     *
     * <p>逐条处理 mdm_dept 未逻辑删除行：{@code deptUuid} 不在存活集且当前状态非 DISABLE 的，
     * 置 {@code dept_status='DISABLE'} 并写 DISABLE/HIGH 事件（eventId =
     * SHA-256(deptUuid:DISABLE:etlBatchNo)，同批次幂等）；已是停用状态的跳过。
     * 存活集为空时直接返回 0（防调用方异常场景误停用全量）。</p>
     *
     * @param aliveDeptUuids 本轮 iHR 全量拉取到的部门 uuid 集合（非空才执行比对）
     * @param etlBatchNo     ETL 批次号（事件幂等键组成部分）
     * @return 本轮实际停用的部门数量
     * @throws com.cacch.integration.common.exception.BizException DB 写入失败或事件 payload 序列化失败时抛出（事务回滚）
     */
    int disableMissing(Collection<String> aliveDeptUuids, String etlBatchNo);

    /**
     * 部门主数据一致性核对（mdm_dept 与 ods_ihr_dept 双向 uuid 差集）
     *
     * <p>全量同步完成后调用：比对两层的未逻辑删除记录数量与 uuid 集合，
     * 差集非空说明存在落库中断或数据不一致，需要人工介入。</p>
     *
     * @return 核对结果（两侧数量 + 双向缺失 uuid 列表）
     */
    DeptVerifyResult verifyWithOds();

    /**
     * 引用回填与数据质量门禁复算（全量同步轮末调用）
     *
     * <p>处理三件事：
     * <ol>
     *     <li>引用回填：按 ods 源快照补齐主档为空的上级部门 ID / 负责人 ID，
     *         解决同批次父子部门乱序到达、负责人主档晚于部门建档</li>
     *     <li>质量复算：按落库同一口径重算 {@code dq_flag} / {@code dq_reason}</li>
     *     <li>恢复补发：质量由异常转正常的部门补发变更事件（事件幂等键含批次号，
     *         重复补发不会被吞掉）；由正常转异常的只停发事件，等待人工修正</li>
     * </ol></p>
     *
     * @param etlBatchNo ETL 批次号（补发事件幂等键组成部分）
     * @return 回填与门禁结果
     * @throws com.cacch.integration.common.exception.BizException DB 写入失败或事件 payload 序列化失败时抛出（事务回滚）
     */
    DeptBackfillResult backfillReferences(String etlBatchNo);

    /**
     * 引用回填与数据质量门禁结果
     *
     * @param refilledCount 本轮补齐上级部门 / 负责人引用的记录数
     * @param restoredCount 本轮质量恢复并补发事件的记录数
     * @param blockedCount  仍处于停发状态（dqFlag=1）的记录数
     * @param blockedSample 停发明细样例（{@code deptCode(原因)}，以「; 」分隔；无停发时为空串）
     */
    record DeptBackfillResult(int refilledCount, int restoredCount, int blockedCount, String blockedSample) {
    }

    /**
     * 一致性核对结果
     *
     * @param mdmCount     mdm_dept 未逻辑删除记录数
     * @param odsCount     ods_ihr_dept 未逻辑删除记录数
     * @param missingInMdm ods 存在但 mdm 缺失的 uuid 列表（落库中断嫌疑）
     * @param missingInOds mdm 存在但 ods 缺失的 uuid 列表（数据异常嫌疑）
     */
    record DeptVerifyResult(
            int mdmCount,
            int odsCount,
            List<String> missingInMdm,
            List<String> missingInOds
    ) {
    }
}
