package com.cacch.integration.service.mdm.api.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.cacch.integration.common.constant.mdm.MdmCommonConstants;
import com.cacch.integration.common.constant.mdm.MdmEventConstants;
import com.cacch.integration.common.constant.mdm.MdmPositionGradeCommonConstants;
import com.cacch.integration.common.constant.mdm.MdmPositionGradeLogConstants;
import com.cacch.integration.common.enums.mdm.MdmIngestResultEnum;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.common.utils.mdm.MdmUtils;
import com.cacch.integration.entity.mdm.MdmPositionGradeDO;
import com.cacch.integration.entity.mdm.MdmPositionGradeEventDO;
import com.cacch.integration.entity.mdm.MdmPositionGradeSrcRefDO;
import com.cacch.integration.entity.mdm.OdsIhrPositionGradeDO;
import com.cacch.integration.entity.mdm.StgIhrPositionGradeDO;
import com.cacch.integration.integration.ihr.client.dto.IhrPositionGrade;
import com.cacch.integration.mapper.mdm.MdmPositionGradeEventMapper;
import com.cacch.integration.mapper.mdm.MdmPositionGradeMapper;
import com.cacch.integration.mapper.mdm.MdmPositionGradeSrcRefMapper;
import com.cacch.integration.mapper.mdm.OdsIhrPositionGradeMapper;
import com.cacch.integration.mapper.mdm.StgIhrPositionGradeMapper;
import com.cacch.integration.service.mdm.api.IMdmPositionGradeIngestService;
import com.cacch.integration.service.mdm.convert.MdmPositionGradeConverter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 职级主数据（MDM）单职级落库 Service 实现
 *
 * <p>落库链路：rowHash 幂等短路 → 贴源（stg）→ 规范化（ods）→ 主档（mdm_position_grade）
 * → 来源映射（src_ref）→ 变更事件（event）；停用比对与一致性核对按全量批次执行。</p>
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

    /**
     * 静态 ObjectMapper —— 仅用于事件 payload 序列化
     */
    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private final StgIhrPositionGradeMapper stgIhrPositionGradeMapper;
    private final OdsIhrPositionGradeMapper odsIhrPositionGradeMapper;
    private final MdmPositionGradeMapper mdmPositionGradeMapper;
    private final MdmPositionGradeEventMapper mdmPositionGradeEventMapper;
    private final MdmPositionGradeSrcRefMapper mdmPositionGradeSrcRefMapper;
    private final MdmPositionGradeConverter mdmPositionGradeConverter;

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRED, timeout = 30)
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
            log.info("【{}】ods 数据无变化, 幂等跳过后续处理（含贴源）, ihrPositionGradeUuid={}, batchNo={}", BIZ, gradeUuid, etlBatchNo);
            return MdmIngestResultEnum.SKIPPED_UNCHANGED;
        }

        // 2. 贴源层写入 —— 同批次同职级重复报文由唯一键幂等吞掉
        StgIhrPositionGradeDO stg = new StgIhrPositionGradeDO();
        stg.setId(IdWorker.getId());
        stg.setEtlBatchNo(etlBatchNo);
        stg.setIhrPositionGradeUuid(gradeUuid);
        stg.setRawJson(rawJson);
        stg.setHttpStatus(HttpStatus.OK.value());
        stgIhrPositionGradeMapper.insertIgnore(stg);

        // 3. ods 规范化 upsert（verNo 递增）
        OdsIhrPositionGradeDO ods = mdmPositionGradeConverter.toOds(grade, IdWorker.getId(), rowHash,
                existing == null || existing.getVerNo() == null ? 1 : existing.getVerNo() + 1);
        odsIhrPositionGradeMapper.upsert(ods);

        // 4. mdm_position_grade 主档（经 src_ref 定位唯一职级；重新出现即恢复启用）
        MdmPositionGradeSrcRefDO srcRef = mdmPositionGradeSrcRefMapper.selectByBusinessKey(
                MdmCommonConstants.SRC_SYS_CODE_IHR,
                MdmPositionGradeCommonConstants.SRC_ENTITY_TYPE_POSITION_GRADE, gradeUuid);
        MdmPositionGradeDO mdGrade = null;
        if (srcRef != null) {
            mdGrade = mdmPositionGradeMapper.selectById(srcRef.getPositionGradeId());
        }
        boolean mdExisted = mdGrade != null;
        String eventType;
        String changeLevel;
        Map<String, Object> beforeSnapshot;
        if (mdGrade == null) {
            mdGrade = mdmPositionGradeConverter.toNewMdPositionGrade(grade, MdmCommonConstants.SRC_SYS_CODE_IHR);
            mdmPositionGradeMapper.insert(mdGrade);
            eventType = MdmEventConstants.EVENT_TYPE_CREATE;
            changeLevel = MdmEventConstants.CHANGE_LEVEL_HIGH;
            beforeSnapshot = null;
            log.info("【{}】新建职级主档, positionGradeId={}, ihrPositionGradeUuid={}, batchNo={}", BIZ, mdGrade.getId(), gradeUuid, etlBatchNo);
        } else {
            // 审计快照：必须在 updateBasicInfo 覆盖主档前捕获变更前值
            beforeSnapshot = toSnapshot(mdGrade);
            mdmPositionGradeConverter.updateBasicInfo(grade, mdGrade);
            mdmPositionGradeMapper.updateById(mdGrade);
            eventType = MdmEventConstants.EVENT_TYPE_UPDATE;
            changeLevel = MdmEventConstants.CHANGE_LEVEL_NORMAL;
        }

        // 4.1 src_ref 幂等插入（主档建立后立即建立来源映射，保证后续定位与多源追溯可查）
        mdmPositionGradeSrcRefMapper.insertIgnore(IdWorker.getId(), mdGrade.getId(),
                MdmCommonConstants.SRC_SYS_CODE_IHR,
                MdmPositionGradeCommonConstants.SRC_ENTITY_TYPE_POSITION_GRADE, gradeUuid);

        // 5. 事件幂等插入（payload 携带变更前后主档全量快照）
        insertEvent(mdGrade, gradeUuid, eventType, changeLevel, etlBatchNo, rowHash, beforeSnapshot);

        log.info("【{}】单职级落库完成, ihrPositionGradeUuid={}, positionGradeId={}, eventType={}, mdExisted={}, batchNo={}",
                BIZ, gradeUuid, mdGrade.getId(), eventType, mdExisted, etlBatchNo);
        return MdmIngestResultEnum.INGESTED;
    }

    /**
     * 停用比对 —— mdm_position_grade 中不在 iHR 存活集合内的职级置停用并写 DISABLE/HIGH 事件
     *
     * <p>经 src_ref（IHR / POSITION_GRADE）反查各主档行的 iHR uuid 后与存活集比对：
     * 无 iHR 映射的职级不受本轮停用比对管辖（多源保护）；
     * uuid 不在存活集且状态非 DISABLE 的置 {@code grade_state='DISABLE'} 并写事件
     * （eventId = SHA-256(gradeUuid:DISABLE:etlBatchNo)，同批次幂等）；
     * 已停用的跳过并汇总计数。</p>
     *
     * @param aliveGradeUuids 本轮 iHR 全量拉取到的职级 uuid 集合
     * @param etlBatchNo      ETL 批次号（事件幂等键组成部分）
     * @return 本轮实际停用的职级数量
     */
    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRED, timeout = 30)
    public int disableMissing(Collection<String> aliveGradeUuids, String etlBatchNo) {
        if (CollectionUtils.isEmpty(aliveGradeUuids)) {
            log.info("【{}】存活职级集合为空, 跳过停用比对, reason=防止误停用全量, batchNo={}", BIZ, etlBatchNo);
            return 0;
        }
        List<MdmPositionGradeDO> gradeList = mdmPositionGradeMapper.selectList(null);
        Map<Long, String> uuidByGradeId = loadIhrUuidMap(gradeList.stream().map(MdmPositionGradeDO::getId).toList());
        int disabled = 0;
        int alreadyDisabled = 0;
        for (MdmPositionGradeDO mdGrade : gradeList) {
            String gradeUuid = uuidByGradeId.get(mdGrade.getId());
            if (gradeUuid == null) {
                log.info("【{}】职级无 iHR 来源映射, 跳过停用比对, positionGradeId={}, gradeName={}", BIZ, mdGrade.getId(), mdGrade.getGradeName());
                continue;
            }
            if (aliveGradeUuids.contains(gradeUuid)) {
                continue;
            }
            if (MdmPositionGradeCommonConstants.GRADE_STATUS_DISABLED.equals(mdGrade.getGradeState())) {
                alreadyDisabled++;
                continue;
            }
            // 审计快照：停用前（ENABLE）状态
            Map<String, Object> beforeSnapshot = toSnapshot(mdGrade);
            mdGrade.setGradeState(MdmPositionGradeCommonConstants.GRADE_STATUS_DISABLED);
            mdmPositionGradeMapper.updateById(mdGrade);
            insertEvent(mdGrade, gradeUuid, MdmEventConstants.EVENT_TYPE_DISABLE, MdmEventConstants.CHANGE_LEVEL_HIGH, etlBatchNo, etlBatchNo, beforeSnapshot);
            disabled++;
            log.info("【{}】职级停用完成, positionGradeId={}, ihrPositionGradeUuid={}, gradeName={}, batchNo={}",
                    BIZ, mdGrade.getId(), gradeUuid, mdGrade.getGradeName(), etlBatchNo);
        }
        log.info("【{}】停用比对完成, 停用数={}, 既往已停用数={}, 存活集大小={}, batchNo={}",
                BIZ, disabled, alreadyDisabled, aliveGradeUuids.size(), etlBatchNo);
        return disabled;
    }

    /**
     * 职级主数据一致性核对（mdm_position_grade 与 ods_ihr_position_grade 双向 uuid 差集，纯查询无事务）
     *
     * <p>mdm 侧 uuid 集合取自 iHR 域 src_ref（多源映射），ods 侧取自
     * ods_ihr_position_grade.ihr_position_grade_uuid；双向差集为空视为一致。</p>
     */
    @Override
    public GradeVerifyResult verifyWithOds() {
        List<MdmPositionGradeDO> gradeList = mdmPositionGradeMapper.selectList(null);
        Map<Long, String> uuidByGradeId = loadIhrUuidMap(gradeList.stream().map(MdmPositionGradeDO::getId).toList());
        List<OdsIhrPositionGradeDO> odsList = odsIhrPositionGradeMapper.selectList(null);

        Set<String> mdmUuids = new HashSet<>(uuidByGradeId.values());
        Set<String> odsUuids = new HashSet<>();
        for (OdsIhrPositionGradeDO ods : odsList) {
            odsUuids.add(ods.getIhrPositionGradeUuid());
        }

        List<String> missingInMdm = new ArrayList<>(odsUuids);
        missingInMdm.removeAll(mdmUuids);
        List<String> missingInOds = new ArrayList<>(mdmUuids);
        missingInOds.removeAll(odsUuids);
        return new GradeVerifyResult(gradeList.size(), odsList.size(), missingInMdm, missingInOds);
    }

    /**
     * 加载 iHR 域 src_ref 映射（positionGradeId → iHR 职级 uuid）
     *
     * @param gradeIds 主档 id 集合（可为空）
     * @return positionGradeId → iHR 职级 uuid 映射；无映射时返回空 Map
     */
    private Map<Long, String> loadIhrUuidMap(Collection<Long> gradeIds) {
        if (CollectionUtils.isEmpty(gradeIds)) {
            return new HashMap<>(0);
        }
        List<MdmPositionGradeSrcRefDO> refs = mdmPositionGradeSrcRefMapper.selectByGradeIds(
                MdmCommonConstants.SRC_SYS_CODE_IHR,
                MdmPositionGradeCommonConstants.SRC_ENTITY_TYPE_POSITION_GRADE, gradeIds);
        Map<Long, String> map = new HashMap<>(refs.size() * 2);
        for (MdmPositionGradeSrcRefDO ref : refs) {
            map.put(ref.getPositionGradeId(), ref.getSrcEntityId());
        }
        return map;
    }

    /**
     * 写入变更事件（幂等键冲突时静默吞掉）
     *
     * <p>eventId = SHA-256(gradeUuid:eventType:idBasis)：落库场景 idBasis 为 rowHash
     * （内容不变的事件重复产生时幂等去重）；停用场景 idBasis 为 etlBatchNo
     * （同批次同职级仅一条 DISABLE 事件）。</p>
     *
     * <p>payload 结构：{@code {meta, before, after}}，before / after 为变更前后主档全量业务字段快照，
     * 新建事件 before 为 null，供字段级审计追溯。</p>
     *
     * @param mdGrade     职级主档 DO（已落库，含 id）
     * @param gradeUuid   iHR 职级 uuid（来源标识，经入参传递——主档本体不再存储）
     * @param eventType   事件类型（CREATE / UPDATE / DISABLE）
     * @param changeLevel 变更级别（HIGH / NORMAL）
     * @param etlBatchNo  ETL 批次号
     * @param idBasis     事件幂等键基础串（落库场景传 rowHash，停用场景传 etlBatchNo）
     * @param before      变更前主档快照（新建事件传 null）
     */
    private void insertEvent(MdmPositionGradeDO mdGrade, String gradeUuid, String eventType, String changeLevel,
                             String etlBatchNo, String idBasis, Map<String, Object> before) {
        Long gradeId = mdGrade.getId();
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("gradeId", gradeId);
        meta.put("gradeUuid", gradeUuid);
        meta.put("etlBatchNo", etlBatchNo);

        Map<String, Object> payloadMap = new LinkedHashMap<>();
        payloadMap.put("meta", meta);
        payloadMap.put("before", before);
        payloadMap.put("after", toSnapshot(mdGrade));

        String payload;
        try {
            payload = MAPPER.writeValueAsString(payloadMap);
        } catch (Exception e) {
            log.error("【{}】事件 payload 序列化失败, positionGradeId={}, eventType={}", BIZ, gradeId, eventType, e);
            throw new BizException(ResultCode.SYSTEM_ERROR, "事件 payload 序列化失败");
        }

        String eventId = MdmUtils.sha256Hex(gradeUuid + ":" + eventType + ":" + idBasis);
        MdmPositionGradeEventDO event = new MdmPositionGradeEventDO();
        event.setId(IdWorker.getId());
        event.setEventId(eventId);
        event.setEventType(eventType);
        event.setChangeLevel(changeLevel);
        event.setPositionGradeId(gradeId);
        event.setPositionGradeName(mdGrade.getGradeName());
        event.setPayload(payload);
        event.setEtlBatchNo(etlBatchNo);
        event.setStatus(MdmEventConstants.EVENT_STATUS_PENDING);
        int rows = mdmPositionGradeEventMapper.insertIgnore(event);
        if (rows == 0) {
            log.info("【{}】事件已存在, 幂等跳过, positionGradeId={}, eventType={}, eventId={}", BIZ, gradeId, eventType, eventId);
        }
    }

    /**
     * 构造主档审计快照（事件 payload 的 before / after 使用）
     *
     * <p>仅纳入业务字段与状态，剔除 id / 技术时间戳 / 逻辑删除标记等无审计价值字段；
     * 字段顺序固定，便于人工比对。</p>
     *
     * @param mdGrade 职级主档 DO（可为 null）
     * @return 业务字段有序快照；入参为 null 时返回 null
     */
    private Map<String, Object> toSnapshot(MdmPositionGradeDO mdGrade) {
        if (mdGrade == null) {
            return null;
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("gradeNum", mdGrade.getGradeNum());
        snapshot.put("gradeName", mdGrade.getGradeName());
        snapshot.put("gradeGroupId", mdGrade.getGradeGroupId());
        snapshot.put("gradeGroupName", mdGrade.getGradeGroupName());
        snapshot.put("gradeState", mdGrade.getGradeState());
        snapshot.put("srcSysCode", mdGrade.getSrcSysCode());
        return snapshot;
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
