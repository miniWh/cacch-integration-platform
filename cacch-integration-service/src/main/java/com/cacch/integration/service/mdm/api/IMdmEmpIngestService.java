package com.cacch.integration.service.mdm.api;

import com.cacch.integration.common.enums.mdm.MdmIngestResultEnum;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffBasicInfo;

import java.util.Collection;
import java.util.Map;

/**
 * 人员主数据（MDM）单员工落库 Service 接口
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IMdmEmpIngestService {

    /**
     * 单员工落库（单员工事务粒度，纯 DB 操作）
     *
     * <p>处理顺序：rowHash 与质量标识比对幂等短路（未变化不写贴源）→ 引用翻译 →
     * 数据质检 → stg 贴源（幂等）→ ods upsert → mdm_emp 主档 upsert →
     * 任职拉链判定（HIRE/REHIRE/LEAVE/TRANSFER/UPDATE）→ mdm_emp_event 幂等插入。</p>
     *
     * <p>幂等与质检规则：
     * <ul>
     *     <li>rowHash 与 dqFlag 均未变化：跳过后续所有处理（不写 stg 贴源层）</li>
     *     <li>数据质量异常：主档、来源映射、任职行照常写入，仅停发变更事件</li>
     *     <li>离职无离职日期：按正常数据处理（非质量问题项）</li>
     *     <li>事件幂等键 = SHA-256(empId:eventType:idBasis)，落库时 idBasis 为 rowHash，补发时为批次号</li>
     * </ul></p>
     *
     * @param basic      iHR 员工基本信息（非 null）
     * @param rawJson    iHR 原始响应报文原文（贴源用，可为 null）
     * @param etlBatchNo ETL 批次号（本轮拉取唯一）
     * @return 落库结果（已落库 / 无变化跳过）
     * @throws com.cacch.integration.common.exception.BizException DB 写入失败等不可恢复错误时抛出（事务回滚）
     */
    MdmIngestResultEnum ingestOne(IhrStaffBasicInfo basic, String rawJson, String etlBatchNo);

    /**
     * 轮末质量回填与恢复补发（全量同步批次结束后调用）
     *
     * <p>处理顺序：回填任职行缺失的部门/岗位内部主键 → 按落库同一口径全量复算
     * mdm_emp.dq_flag/dq_reason → 对比复算前后的停发集合，对恢复正常的员工补发事件
     * （首次发布按在职状态取 HIRE/LEAVE + HIGH，否则 UPDATE + NORMAL，幂等键以批次号为基准）
     * → 取停发样例供告警使用。</p>
     *
     * <p>告警口径：停发数量与样例排除「离职日期早于 2024-01-31（不含当日）且状态为 QUIT」的历史离职人员，
     * 该类人员 dq_flag 仍保持 1（事件继续停发，不触发质量恢复补发），仅不再重复告警。</p>
     *
     * @param etlBatchNo ETL 批次号（本轮拉取唯一，用于补发事件幂等键）
     * @return 回填数量、恢复补发数量、需告警的停发数量与停发样例
     */
    EmpBackfillResult backfillQuality(String etlBatchNo);

    /**
     * 批量查询员工上一快照的部门 ID（ods_ihr_emp.ihr_dept_id）
     *
     * <p>供员工同步 Manager 在落库前汇总"变更前部门"集合做部门保障。
     * 内部分片 IN 查询（500/片）；无快照或快照部门为空的员工不含于返回 Map。</p>
     *
     * @param staffIds 员工 ID 集合；null 或空时返回空 Map
     * @return staffId → 上一快照 ihr_dept_id；无快照的员工不含 key
     */
    Map<String, String> findPrevDeptIdByStaffIds(Collection<String> staffIds);

    /**
     * 批量查询员工上一快照的职位 ID（ods_ihr_emp.ihr_position_id）
     *
     * <p>供员工同步 Manager 在落库前汇总"变更前职位"集合做岗位保障
     * （调岗场景新旧岗位同时回源更新）。内部分片 IN 查询（500/片）；
     * 无快照或快照职位为空的员工不含于返回 Map。</p>
     *
     * @param staffIds 员工 ID 集合；null 或空时返回空 Map
     * @return staffId → 上一快照 ihr_position_id（iHR 职位 uuid）；无快照的员工不含 key
     */
    Map<String, String> findPrevPositionIdByStaffIds(Collection<String> staffIds);

    /**
     * 轮末质量回填结果
     *
     * @param refilledCount 任职行内部引用回填数量
     * @param restoredCount 质量恢复并补发事件的员工数量
     * @param blockedCount  复算后仍需告警的停发事件员工数量（已排除 2024-01-31 前离职人员）
     * @param blockedSample 停发样例（最多 5 条，供告警展示，已排除 2024-01-31 前离职人员）
     */
    record EmpBackfillResult(int refilledCount, int restoredCount, int blockedCount, String blockedSample) {
    }
}
