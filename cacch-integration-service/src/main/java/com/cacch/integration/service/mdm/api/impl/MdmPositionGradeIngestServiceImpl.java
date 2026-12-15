package com.cacch.integration.service.mdm.api.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.cacch.integration.common.constant.mdm.MdmPositionGradeLogConstants;
import com.cacch.integration.common.enums.mdm.MdmIngestResultEnum;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.common.utils.mdm.MdmUtils;
import com.cacch.integration.entity.mdm.OdsIhrPositionGradeDO;
import com.cacch.integration.entity.mdm.StgIhrPositionGradeDO;
import com.cacch.integration.integration.ihr.client.dto.IhrPositionGrade;
import com.cacch.integration.mapper.mdm.OdsIhrPositionGradeMapper;
import com.cacch.integration.mapper.mdm.StgIhrPositionGradeMapper;
import com.cacch.integration.service.mdm.api.IMdmPositionGradeIngestService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.Collection;

/**
 * 职级主数据（MDM）单职级落库 Service 实现
 *
 * <p>当前阶段仅实现「rowHash 幂等短路 + 贴源层写入」，规范化层（ods）、
 * 主档（mdm_position_grade）、事件、来源映射尚未实现，写入贴源后抛出业务异常占位，
 * 保证不会向前返回「落库成功」的假结果。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MdmPositionGradeIngestServiceImpl implements IMdmPositionGradeIngestService {

    private static final String BIZ = MdmPositionGradeLogConstants.LOG_BIZ;

    /**
     * rowHash 构造用字段分隔符
     */
    private static final String FIELD_SEP = "|";

    private final StgIhrPositionGradeMapper stgIhrPositionGradeMapper;
    private final OdsIhrPositionGradeMapper odsIhrPositionGradeMapper;

    @Override
    public MdmIngestResultEnum ingestOne(IhrPositionGrade grade, String rawJson, String etlBatchNo) {
        String gradeUuid = MdmUtils.nullIfBlank(grade.getId());
        if (gradeUuid == null) {
            throw new BizException(ResultCode.PARAM_MISSING, "iHR 职级 uuid 为空，无法写入贴源层");
        }

        // 1. rowHash 比对 —— ODS 职责是完整源系统快照，哈希基于 ODS 侧字段
        String rowHash = buildRowHash(grade);
        OdsIhrPositionGradeDO existing = odsIhrPositionGradeMapper.selectOne(new LambdaQueryWrapper<OdsIhrPositionGradeDO>()
                .eq(OdsIhrPositionGradeDO::getIhrPositionGradeUuid, gradeUuid)
                .last("LIMIT 1"));
        if (existing != null && rowHash.equals(existing.getRowHash())) {
            log.info("【{}】ods 数据无变化, 幂等跳过后续处理（含贴源）, ihrPositionGradeUuid={}, batchNo={}",
                    BIZ, gradeUuid, etlBatchNo);
            return MdmIngestResultEnum.SKIPPED_UNCHANGED;
        }

        // 2. 贴源层写入 —— 同批次同职级重复报文由唯一键幂等吞掉
        StgIhrPositionGradeDO stg = new StgIhrPositionGradeDO();
        stg.setId(IdWorker.getId());
        stg.setEtlBatchNo(etlBatchNo);
        stg.setIhrPositionGradeUuid(gradeUuid);
        stg.setRawJson(rawJson);
        stg.setHttpStatus(HttpStatus.OK.value());
        int stgRows = stgIhrPositionGradeMapper.insertIgnore(stg);
        log.info("【{}】贴源层写入完成, ihrPositionGradeUuid={}, batchNo={}, affectedRows={}, rawJsonPresent={}",
                BIZ, gradeUuid, etlBatchNo, stgRows, rawJson != null);

        // 3. TODO 规范化层 / 主档 / 事件 / 来源映射落库待后续增量实现
        throw new BizException(ResultCode.SYSTEM_ERROR,
                "职级规范化层及主档落库尚未实现, 已完成贴源写入, ihrPositionGradeUuid=" + gradeUuid);
    }

    @Override
    public int disableMissing(Collection<String> aliveGradeUuids, String etlBatchNo) {
        throw new BizException(ResultCode.SYSTEM_ERROR, "职级停用比对尚未实现");
    }

    @Override
    public GradeVerifyResult verifyWithOds() {
        throw new BizException(ResultCode.SYSTEM_ERROR, "职级主数据一致性核对尚未实现");
    }

    /**
     * 构造 ODS 行哈希（SHA-256）
     *
     * <p>参与字段：职级名称、职级级别、职级分组 ID/名称、公司 ID；
     * 不包含 iHR 创建时间（技术时间戳，变更时不应触发行级重建）。</p>
     *
     * @param grade iHR 职级实体
     * @return 64 位小写 hex 哈希
     */
    private String buildRowHash(IhrPositionGrade grade) {
        String joined = String.join(FIELD_SEP,
                MdmUtils.nullToEmpty(grade.getPositionGradeName()),
                grade.getPositionGradeNum() == null ? "" : String.valueOf(grade.getPositionGradeNum()),
                MdmUtils.nullToEmpty(grade.getGradeGroupId()),
                MdmUtils.nullToEmpty(grade.getGradeGroupName()),
                MdmUtils.nullToEmpty(grade.getCompanyId()));
        return MdmUtils.sha256Hex(joined);
    }
}
