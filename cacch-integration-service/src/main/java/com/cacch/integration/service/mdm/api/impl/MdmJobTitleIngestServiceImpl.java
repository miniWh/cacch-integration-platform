package com.cacch.integration.service.mdm.api.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.cacch.integration.common.constant.mdm.MdmCommonConstants;
import com.cacch.integration.common.constant.mdm.MdmEventConstants;
import com.cacch.integration.common.constant.mdm.MdmJobTitleCommonConstants;
import com.cacch.integration.common.constant.mdm.MdmJobTitleLogConstants;
import com.cacch.integration.common.enums.mdm.MdmIngestResultEnum;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.common.utils.mdm.MdmUtils;
import com.cacch.integration.entity.mdm.MdmJobTitleDO;
import com.cacch.integration.entity.mdm.MdmJobTitleEventDO;
import com.cacch.integration.entity.mdm.MdmJobTitleSrcRefDO;
import com.cacch.integration.entity.mdm.OdsIhrJobTitleDO;
import com.cacch.integration.entity.mdm.StgIhrJobTitleDO;
import com.cacch.integration.integration.ihr.client.dto.IhrJobTitle;
import com.cacch.integration.mapper.mdm.MdmJobTitleEventMapper;
import com.cacch.integration.mapper.mdm.MdmJobTitleMapper;
import com.cacch.integration.mapper.mdm.MdmJobTitleSrcRefMapper;
import com.cacch.integration.mapper.mdm.OdsIhrJobTitleMapper;
import com.cacch.integration.mapper.mdm.StgIhrJobTitleMapper;
import com.cacch.integration.service.mdm.api.IMdmJobTitleIngestService;
import com.cacch.integration.service.mdm.convert.MdmJobTitleConverter;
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
 * 职务主数据（MDM）单职务落库 Service 实现
 *
 * <p>落库链路：rowHash 幂等短路 → 贴源（stg）→ 规范化（ods）→ 主档（mdm_job_title）
 * → 来源映射（src_ref）→ 变更事件（event）；停用比对与一致性核对按全量批次执行。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MdmJobTitleIngestServiceImpl implements IMdmJobTitleIngestService {

    private static final String BIZ = MdmJobTitleLogConstants.LOG_BIZ;

    /**
     * rowHash 构造用字段分隔符
     */
    private static final String FIELD_SEP = "|";

    /**
     * 静态 ObjectMapper —— 仅用于事件 payload 序列化
     */
    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private final StgIhrJobTitleMapper stgIhrJobTitleMapper;
    private final OdsIhrJobTitleMapper odsIhrJobTitleMapper;
    private final MdmJobTitleMapper mdmJobTitleMapper;
    private final MdmJobTitleEventMapper mdmJobTitleEventMapper;
    private final MdmJobTitleSrcRefMapper mdmJobTitleSrcRefMapper;
    private final MdmJobTitleConverter mdmJobTitleConverter;

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRED, timeout = 30)
    public MdmIngestResultEnum ingestOne(IhrJobTitle jobTitle, String rawJson, String etlBatchNo) {
        String jobTitleUuid = MdmUtils.nullIfBlank(jobTitle.getId());
        if (jobTitleUuid == null) {
            throw new BizException(ResultCode.PARAM_MISSING, "iHR 职务 uuid 为空，无法写入贴源层");
        }

        // 1. rowHash 比对 —— ODS 职责是完整源系统快照，哈希基于 ODS 侧字段
        String rowHash = buildRowHash(jobTitle);
        OdsIhrJobTitleDO existing = odsIhrJobTitleMapper.selectOne(new LambdaQueryWrapper<OdsIhrJobTitleDO>()
                .eq(OdsIhrJobTitleDO::getIhrJobTitleUuid, jobTitleUuid)
                .last("LIMIT 1"));
        if (existing != null && rowHash.equals(existing.getRowHash())) {
            log.info("【{}】ods 数据无变化, 幂等跳过后续处理（含贴源）, ihrJobTitleUuid={}, batchNo={}", BIZ, jobTitleUuid, etlBatchNo);
            return MdmIngestResultEnum.SKIPPED_UNCHANGED;
        }

        // 2. 贴源层写入 —— 同批次同职务重复报文由唯一键幂等吞掉
        StgIhrJobTitleDO stg = new StgIhrJobTitleDO();
        stg.setId(IdWorker.getId());
        stg.setEtlBatchNo(etlBatchNo);
        stg.setIhrJobTitleUuid(jobTitleUuid);
        stg.setRawJson(rawJson);
        stg.setHttpStatus(HttpStatus.OK.value());
        stgIhrJobTitleMapper.insertIgnore(stg);

        // 3. ods 规范化 upsert（verNo 递增）
        OdsIhrJobTitleDO ods = mdmJobTitleConverter.toOds(jobTitle, IdWorker.getId(), rowHash,
                existing == null || existing.getVerNo() == null ? 1 : existing.getVerNo() + 1);
        odsIhrJobTitleMapper.upsert(ods);

        // 4. mdm_job_title 主档（经 src_ref 定位唯一职务；重新出现即恢复启用）
        MdmJobTitleSrcRefDO srcRef = mdmJobTitleSrcRefMapper.selectByBusinessKey(
                MdmCommonConstants.SRC_SYS_CODE_IHR,
                MdmJobTitleCommonConstants.SRC_ENTITY_TYPE_JOB_TITLE, jobTitleUuid);
        MdmJobTitleDO mdJobTitle = null;
        if (srcRef != null) {
            mdJobTitle = mdmJobTitleMapper.selectById(srcRef.getJobTitleId());
        }
        boolean mdExisted = mdJobTitle != null;
        String eventType;
        String changeLevel;
        Map<String, Object> beforeSnapshot;
        if (mdJobTitle == null) {
            mdJobTitle = mdmJobTitleConverter.toNewMdJobTitle(jobTitle, MdmCommonConstants.SRC_SYS_CODE_IHR);
            mdmJobTitleMapper.insert(mdJobTitle);
            eventType = MdmEventConstants.EVENT_TYPE_CREATE;
            changeLevel = MdmEventConstants.CHANGE_LEVEL_HIGH;
            beforeSnapshot = null;
            log.info("【{}】新建职务主档, jobTitleId={}, ihrJobTitleUuid={}, batchNo={}", BIZ, mdJobTitle.getId(), jobTitleUuid, etlBatchNo);
        } else {
            // 审计快照：必须在 updateBasicInfo 覆盖主档前捕获变更前值
            beforeSnapshot = toSnapshot(mdJobTitle);
            mdmJobTitleConverter.updateBasicInfo(jobTitle, mdJobTitle);
            mdmJobTitleMapper.updateById(mdJobTitle);
            eventType = MdmEventConstants.EVENT_TYPE_UPDATE;
            changeLevel = MdmEventConstants.CHANGE_LEVEL_NORMAL;
        }

        // 4.1 src_ref 幂等插入（主档建立后立即建立来源映射，保证后续定位与多源追溯可查）
        mdmJobTitleSrcRefMapper.insertIgnore(IdWorker.getId(), mdJobTitle.getId(),
                MdmCommonConstants.SRC_SYS_CODE_IHR,
                MdmJobTitleCommonConstants.SRC_ENTITY_TYPE_JOB_TITLE, jobTitleUuid);

        // 5. 事件幂等插入（payload 携带变更前后主档全量快照）
        insertEvent(mdJobTitle, jobTitleUuid, eventType, changeLevel, etlBatchNo, rowHash, beforeSnapshot);

        log.info("【{}】单职务落库完成, ihrJobTitleUuid={}, jobTitleId={}, eventType={}, mdExisted={}, batchNo={}",
                BIZ, jobTitleUuid, mdJobTitle.getId(), eventType, mdExisted, etlBatchNo);
        return MdmIngestResultEnum.INGESTED;
    }

    /**
     * 停用比对 —— mdm_job_title 中不在 iHR 存活集合内的职务置停用并写 DISABLE/HIGH 事件
     *
     * <p>经 src_ref（IHR / JOB_TITLE）反查各主档行的 iHR uuid 后与存活集比对：
     * 无 iHR 映射的职务不受本轮停用比对管辖（多源保护）；
     * uuid 不在存活集且状态非 DISABLE 的置 {@code job_title_state='DISABLE'} 并写事件
     * （eventId = SHA-256(jobTitleUuid:DISABLE:etlBatchNo)，同批次幂等）；
     * 已停用的跳过并汇总计数。</p>
     *
     * @param aliveJobTitleUuids 本轮 iHR 全量拉取到的职务 uuid 集合
     * @param etlBatchNo         ETL 批次号（事件幂等键组成部分）
     * @return 本轮实际停用的职务数量
     */
    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRED, timeout = 30)
    public int disableMissing(Collection<String> aliveJobTitleUuids, String etlBatchNo) {
        if (CollectionUtils.isEmpty(aliveJobTitleUuids)) {
            log.info("【{}】存活职务集合为空, 跳过停用比对, reason=防止误停用全量, batchNo={}", BIZ, etlBatchNo);
            return 0;
        }
        List<MdmJobTitleDO> jobTitleList = mdmJobTitleMapper.selectList(null);
        Map<Long, String> uuidByJobTitleId = loadIhrUuidMap(jobTitleList.stream().map(MdmJobTitleDO::getId).toList());
        int disabled = 0;
        int alreadyDisabled = 0;
        for (MdmJobTitleDO mdJobTitle : jobTitleList) {
            String jobTitleUuid = uuidByJobTitleId.get(mdJobTitle.getId());
            if (jobTitleUuid == null) {
                log.info("【{}】职务无 iHR 来源映射, 跳过停用比对, jobTitleId={}, jobTitleName={}", BIZ, mdJobTitle.getId(), mdJobTitle.getJobTitleName());
                continue;
            }
            if (aliveJobTitleUuids.contains(jobTitleUuid)) {
                continue;
            }
            if (MdmJobTitleCommonConstants.JOB_TITLE_STATUS_DISABLED.equals(mdJobTitle.getJobTitleState())) {
                alreadyDisabled++;
                continue;
            }
            // 审计快照：停用前（ENABLE）状态
            Map<String, Object> beforeSnapshot = toSnapshot(mdJobTitle);
            mdJobTitle.setJobTitleState(MdmJobTitleCommonConstants.JOB_TITLE_STATUS_DISABLED);
            mdmJobTitleMapper.updateById(mdJobTitle);
            insertEvent(mdJobTitle, jobTitleUuid, MdmEventConstants.EVENT_TYPE_DISABLE, MdmEventConstants.CHANGE_LEVEL_HIGH, etlBatchNo, etlBatchNo, beforeSnapshot);
            disabled++;
            log.info("【{}】职务停用完成, jobTitleId={}, ihrJobTitleUuid={}, jobTitleName={}, batchNo={}",
                    BIZ, mdJobTitle.getId(), jobTitleUuid, mdJobTitle.getJobTitleName(), etlBatchNo);
        }
        log.info("【{}】停用比对完成, 停用数={}, 既往已停用数={}, 存活集大小={}, batchNo={}",
                BIZ, disabled, alreadyDisabled, aliveJobTitleUuids.size(), etlBatchNo);
        return disabled;
    }

    /**
     * 职务主数据一致性核对（mdm_job_title 与 ods_ihr_job_title 双向 uuid 差集，纯查询无事务）
     *
     * <p>mdm 侧 uuid 集合取自 iHR 域 src_ref（多源映射），ods 侧取自
     * ods_ihr_job_title.ihr_job_title_uuid；双向差集为空视为一致。</p>
     */
    @Override
    public JobTitleVerifyResult verifyWithOds() {
        List<MdmJobTitleDO> jobTitleList = mdmJobTitleMapper.selectList(null);
        Map<Long, String> uuidByJobTitleId = loadIhrUuidMap(jobTitleList.stream().map(MdmJobTitleDO::getId).toList());
        List<OdsIhrJobTitleDO> odsList = odsIhrJobTitleMapper.selectList(null);

        Set<String> mdmUuids = new HashSet<>(uuidByJobTitleId.values());
        Set<String> odsUuids = new HashSet<>();
        for (OdsIhrJobTitleDO ods : odsList) {
            odsUuids.add(ods.getIhrJobTitleUuid());
        }

        List<String> missingInMdm = new ArrayList<>(odsUuids);
        missingInMdm.removeAll(mdmUuids);
        List<String> missingInOds = new ArrayList<>(mdmUuids);
        missingInOds.removeAll(odsUuids);
        return new JobTitleVerifyResult(jobTitleList.size(), odsList.size(), missingInMdm, missingInOds);
    }

    /**
     * 加载 iHR 域 src_ref 映射（jobTitleId → iHR 职务 uuid）
     *
     * @param jobTitleIds 主档 id 集合（可为空）
     * @return jobTitleId → iHR 职务 uuid 映射；无映射时返回空 Map
     */
    private Map<Long, String> loadIhrUuidMap(Collection<Long> jobTitleIds) {
        if (CollectionUtils.isEmpty(jobTitleIds)) {
            return new HashMap<>(0);
        }
        List<MdmJobTitleSrcRefDO> refs = mdmJobTitleSrcRefMapper.selectByJobTitleIds(
                MdmCommonConstants.SRC_SYS_CODE_IHR,
                MdmJobTitleCommonConstants.SRC_ENTITY_TYPE_JOB_TITLE, jobTitleIds);
        Map<Long, String> map = new HashMap<>(refs.size() * 2);
        for (MdmJobTitleSrcRefDO ref : refs) {
            map.put(ref.getJobTitleId(), ref.getSrcEntityId());
        }
        return map;
    }

    /**
     * 写入变更事件（幂等键冲突时静默吞掉）
     *
     * <p>eventId = SHA-256(jobTitleUuid:eventType:idBasis)：落库场景 idBasis 为 rowHash
     * （内容不变的事件重复产生时幂等去重）；停用场景 idBasis 为 etlBatchNo
     * （同批次同职务仅一条 DISABLE 事件）。</p>
     *
     * <p>payload 结构：{@code {meta, before, after}}，before / after 为变更前后主档全量业务字段快照，
     * 新建事件 before 为 null，供字段级审计追溯。</p>
     *
     * @param mdJobTitle   职务主档 DO（已落库，含 id）
     * @param jobTitleUuid iHR 职务 uuid（来源标识，经入参传递——主档本体不再存储）
     * @param eventType    事件类型（CREATE / UPDATE / DISABLE）
     * @param changeLevel  变更级别（HIGH / NORMAL）
     * @param etlBatchNo   ETL 批次号
     * @param idBasis      事件幂等键基础串（落库场景传 rowHash，停用场景传 etlBatchNo）
     * @param before       变更前主档快照（新建事件传 null）
     */
    private void insertEvent(MdmJobTitleDO mdJobTitle, String jobTitleUuid, String eventType, String changeLevel,
                             String etlBatchNo, String idBasis, Map<String, Object> before) {
        Long jobTitleId = mdJobTitle.getId();
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("jobTitleId", jobTitleId);
        meta.put("jobTitleUuid", jobTitleUuid);
        meta.put("etlBatchNo", etlBatchNo);

        Map<String, Object> payloadMap = new LinkedHashMap<>();
        payloadMap.put("meta", meta);
        payloadMap.put("before", before);
        payloadMap.put("after", toSnapshot(mdJobTitle));

        String payload;
        try {
            payload = MAPPER.writeValueAsString(payloadMap);
        } catch (Exception e) {
            log.error("【{}】事件 payload 序列化失败, jobTitleId={}, eventType={}", BIZ, jobTitleId, eventType, e);
            throw new BizException(ResultCode.SYSTEM_ERROR, "事件 payload 序列化失败");
        }

        String eventId = MdmUtils.sha256Hex(jobTitleUuid + ":" + eventType + ":" + idBasis);
        MdmJobTitleEventDO event = new MdmJobTitleEventDO();
        event.setId(IdWorker.getId());
        event.setEventId(eventId);
        event.setEventType(eventType);
        event.setChangeLevel(changeLevel);
        event.setJobTitleId(jobTitleId);
        event.setJobTitleName(mdJobTitle.getJobTitleName());
        event.setPayload(payload);
        event.setEtlBatchNo(etlBatchNo);
        event.setStatus(MdmEventConstants.EVENT_STATUS_PENDING);
        int rows = mdmJobTitleEventMapper.insertIgnore(event);
        if (rows == 0) {
            log.info("【{}】事件已存在, 幂等跳过, jobTitleId={}, eventType={}, eventId={}", BIZ, jobTitleId, eventType, eventId);
        }
    }

    /**
     * 构造主档审计快照（事件 payload 的 before / after 使用）
     *
     * <p>仅纳入业务字段与状态，剔除 id / 技术时间戳 / 逻辑删除标记等无审计价值字段；
     * 字段顺序固定，便于人工比对。</p>
     *
     * @param mdJobTitle 职务主档 DO（可为 null）
     * @return 业务字段有序快照；入参为 null 时返回 null
     */
    private Map<String, Object> toSnapshot(MdmJobTitleDO mdJobTitle) {
        if (mdJobTitle == null) {
            return null;
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("jobTitleName", mdJobTitle.getJobTitleName());
        snapshot.put("abbreviation", mdJobTitle.getAbbreviation());
        snapshot.put("jobTitleCode", mdJobTitle.getJobTitleCode());
        snapshot.put("jobCategoryId", mdJobTitle.getJobCategoryId());
        snapshot.put("jobCategoryName", mdJobTitle.getJobCategoryName());
        snapshot.put("jobCategoryCode", mdJobTitle.getJobCategoryCode());
        snapshot.put("maxPositionGradeId", mdJobTitle.getMaxPositionGradeId());
        snapshot.put("maxPositionGradeName", mdJobTitle.getMaxPositionGradeName());
        snapshot.put("minPositionGradeId", mdJobTitle.getMinPositionGradeId());
        snapshot.put("minPositionGradeName", mdJobTitle.getMinPositionGradeName());
        snapshot.put("effectiveDate", mdJobTitle.getEffectiveDate());
        snapshot.put("positionSalaryGrade", mdJobTitle.getPositionSalaryGrade());
        snapshot.put("description", mdJobTitle.getDescription());
        snapshot.put("jobTitleState", mdJobTitle.getJobTitleState());
        snapshot.put("srcSysCode", mdJobTitle.getSrcSysCode());
        return snapshot;
    }

    /**
     * 构造 ODS 行哈希（SHA-256）
     *
     * <p>参与字段：职务名称、简称、编码、职务分类 ID/编码、职级上下限 ID、生效日期、
     * 薪酬等级、描述、公司 ID；不包含 iHR 创建/更新时间（技术时间戳，变更时不应触发行级重建），
     * 也不包含 positonGradeList（不落 ODS）。</p>
     *
     * @param jobTitle iHR 职务实体
     * @return 64 位小写 hex 哈希
     */
    private String buildRowHash(IhrJobTitle jobTitle) {
        String joined = String.join(FIELD_SEP,
                MdmUtils.nullToEmpty(jobTitle.getJobTitleName()),
                MdmUtils.nullToEmpty(jobTitle.getAbbreviation()),
                MdmUtils.nullToEmpty(jobTitle.getJobTitleCode()),
                MdmUtils.nullToEmpty(jobTitle.getJobCategoryId()),
                MdmUtils.nullToEmpty(jobTitle.getJobCategoryCode()),
                MdmUtils.nullToEmpty(jobTitle.getMaxPositionGradeId()),
                MdmUtils.nullToEmpty(jobTitle.getMinPositionGradeId()),
                MdmUtils.nullToEmpty(jobTitle.getEffectiveDate()),
                MdmUtils.nullToEmpty(jobTitle.getPositionSalaryGrade()),
                MdmUtils.nullToEmpty(jobTitle.getDescription()),
                MdmUtils.nullToEmpty(jobTitle.getCompanyId()));
        return MdmUtils.sha256Hex(joined);
    }
}
