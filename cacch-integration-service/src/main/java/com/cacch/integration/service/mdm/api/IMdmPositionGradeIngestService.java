package com.cacch.integration.service.mdm.api;

import com.cacch.integration.common.enums.mdm.MdmIngestResultEnum;
import com.cacch.integration.integration.ihr.client.dto.IhrPositionGrade;

import java.util.Collection;
import java.util.List;

/**
 * 职级主数据（MDM）单职级落库 Service 接口
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IMdmPositionGradeIngestService {

    /**
     * 单职级落库（单职级事务粒度，纯 DB 操作）
     *
     * <p>幂等规则：
     * <ul>
     *     <li>rowHash 未变化：跳过后续所有处理（不写 stg 贴源层）</li>
     *     <li>ods 以 iHR 职级 uuid 唯一键 upsert，内容变更时 ver_no + 1</li>
     *     <li>事件幂等键 = SHA-256(positionGradeUuid:eventType:rowHash)，重复事件吞掉</li>
     * </ul></p>
     *
     * <p>当前阶段仅实现贴源层写入，@Transactional 待规范化层/主档落地后启用。</p>
     *
     * @param grade      iHR 职级实体（非 null，须包含 id 即职级 uuid）
     * @param rawJson    iHR 原始响应报文原文（贴源用，可为 null）
     * @param etlBatchNo ETL 批次号（本轮拉取唯一）
     * @return 落库结果（已落库 / 无变化跳过）
     * @throws com.cacch.integration.common.exception.BizException DB 写入失败或事件 payload 序列化失败时抛出（事务回滚）
     */
    MdmIngestResultEnum ingestOne(IhrPositionGrade grade, String rawJson, String etlBatchNo);

    /**
     * 停用比对 —— 将 mdm_position_grade 中已不在 iHR 存活集合内的职级置为停用并写 DISABLE 事件
     *
     * <p>经 src_ref（IHR / POSITION_GRADE）反查各主档行的 iHR uuid 后与存活集比对：
     * 无 iHR 映射的职级不受本轮管辖（多源保护）；uuid 不在存活集且状态非 DISABLE 的置
     * {@code grade_state='DISABLE'} 并写事件（eventId 同批次幂等）；已停用的跳过。
     * 存活集为空时直接返回 0（防误停用全量）。</p>
     *
     * @param aliveGradeUuids 本轮 iHR 全量拉取到的职级 uuid 集合（非空才执行比对）
     * @param etlBatchNo      ETL 批次号（事件幂等键组成部分）
     * @return 本轮实际停用的职级数量
     */
    int disableMissing(Collection<String> aliveGradeUuids, String etlBatchNo);

    /**
     * 职级主数据一致性核对（mdm_position_grade 与 ods_ihr_position_grade 双向 uuid 差集）
     *
     * @return 核对结果（两侧数量 + 双向缺失 uuid 列表）
     */
    GradeVerifyResult verifyWithOds();

    /**
     * 一致性核对结果
     *
     * @param mdmCount     mdm_position_grade 未逻辑删除记录数
     * @param odsCount     ods_ihr_position_grade 未逻辑删除记录数
     * @param missingInMdm ods 存在但 mdm 缺失的 uuid 列表（落库中断嫌疑）
     * @param missingInOds mdm 存在但 ods 缺失的 uuid 列表（数据异常嫌疑）
     */
    record GradeVerifyResult(
            int mdmCount,
            int odsCount,
            List<String> missingInMdm,
            List<String> missingInOds
    ) {
    }
}
