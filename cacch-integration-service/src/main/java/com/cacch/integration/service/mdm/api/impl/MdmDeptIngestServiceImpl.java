package com.cacch.integration.service.mdm.api.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.cacch.integration.common.constant.mdm.MdmCommonConstants;
import com.cacch.integration.common.constant.mdm.MdmDeptCommonConstants;
import com.cacch.integration.common.constant.mdm.MdmDeptLogConstants;
import com.cacch.integration.common.constant.mdm.MdmEventConstants;
import com.cacch.integration.common.enums.mdm.MdmIngestResultEnum;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.common.utils.mdm.MdmUtils;
import com.cacch.integration.entity.mdm.MdmDeptDO;
import com.cacch.integration.entity.mdm.MdmDeptEventDO;
import com.cacch.integration.entity.mdm.MdmDeptSrcRefDO;
import com.cacch.integration.entity.mdm.OdsIhrDeptDO;
import com.cacch.integration.entity.mdm.StgIhrDeptDO;
import com.cacch.integration.integration.ihr.client.dto.IhrDepartment;
import com.cacch.integration.mapper.mdm.MdmDeptEventMapper;
import com.cacch.integration.mapper.mdm.MdmDeptMapper;
import com.cacch.integration.mapper.mdm.MdmDeptSrcRefMapper;
import com.cacch.integration.mapper.mdm.OdsIhrDeptMapper;
import com.cacch.integration.mapper.mdm.StgIhrDeptMapper;
import com.cacch.integration.service.mdm.api.IMdmDeptIngestService;
import com.cacch.integration.service.mdm.convert.MdmDeptConverter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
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
 * 部门主数据（MDM）单部门落库 Service 实现
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MdmDeptIngestServiceImpl implements IMdmDeptIngestService {

    private static final String BIZ = MdmDeptLogConstants.LOG_BIZ;

    /**
     * rowHash / eventId 构造用字段分隔符
     */
    private static final String FIELD_SEP = "|";

    /**
     * 数据质量问题原因分隔符
     */
    private static final String DQ_REASON_SEP = "；";

    /**
     * 告警样例条目分隔符
     */
    private static final String SAMPLE_SEP = "; ";

    /**
     * 告警样例空值占位符（避免告警正文出现裸 null）
     */
    private static final String EMPTY_TEXT = "空";

    /**
     * 静态 ObjectMapper —— 仅用于事件 payload 序列化
     */
    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private final StgIhrDeptMapper stgIhrDeptMapper;
    private final OdsIhrDeptMapper odsIhrDeptMapper;
    private final MdmDeptMapper mdmDeptMapper;
    private final MdmDeptEventMapper mdmDeptEventMapper;
    private final MdmDeptSrcRefMapper mdmDeptSrcRefMapper;
    private final MdmDeptConverter mdmDeptConverter;

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRED, timeout = 30)
    public MdmIngestResultEnum ingestOne(IhrDepartment dept, String rawJson, String etlBatchNo) {
        String deptUuid = dept.getUuid();

        // 1. 定位已有记录 —— ods 行哈希用于变更短路，mdm 主档用于质量标识比对
        String rowHash = buildRowHash(dept);
        OdsIhrDeptDO existing = odsIhrDeptMapper.selectOne(new LambdaQueryWrapper<OdsIhrDeptDO>()
                .eq(OdsIhrDeptDO::getIhrDeptUuid, deptUuid)
                .last("LIMIT 1"));
        MdmDeptSrcRefDO srcRef = mdmDeptSrcRefMapper.selectByBusinessKey(
                MdmCommonConstants.SRC_SYS_CODE_IHR, MdmDeptCommonConstants.SRC_ENTITY_TYPE_DEPT, deptUuid);
        MdmDeptDO mdDept = srcRef == null ? null : mdmDeptMapper.selectById(srcRef.getDeptId());

        // 2. 源标识翻译（主档只存主数据侧引用）与数据质量判定
        Long parentDeptId = resolveParentDeptId(dept.getParentDepartmentCode());
        Long principalEmpId = resolvePrincipalEmpId(dept.getPrincipalStaffId());
        String dqReason = judgeQuality(dept, parentDeptId, principalEmpId);
        int dqFlag = dqReason == null ? MdmDeptCommonConstants.DQ_FLAG_NORMAL : MdmDeptCommonConstants.DQ_FLAG_ABNORMAL;

        // 3. 未变化且质量判定一致则幂等短路（不写贴源层，避免每轮同步产生重复 stg 数据）
        if (existing != null && rowHash.equals(existing.getRowHash())
                && mdDept != null && Integer.valueOf(dqFlag).equals(mdDept.getDqFlag())) {
            log.info("【{}】ods 数据与质量标识均无变化, 幂等跳过后续处理（含贴源）, ihrDeptUuid={}, batchNo={}", BIZ, deptUuid, etlBatchNo);
            return MdmIngestResultEnum.SKIPPED_UNCHANGED;
        }

        // 4. stg 贴源（仅变更数据进入；同批次重复报文幂等吞掉）
        StgIhrDeptDO stg = new StgIhrDeptDO();
        stg.setId(IdWorker.getId());
        stg.setEtlBatchNo(etlBatchNo);
        stg.setIhrDeptUuid(deptUuid);
        stg.setRawJson(rawJson);
        stg.setHttpStatus(HttpStatus.OK.value());
        stgIhrDeptMapper.insertIgnore(stg);

        // 5. ods 规范化 upsert（verNo 递增；ods 侧 dqFlag 恒 0，质检门禁只作用于主档与事件）
        OdsIhrDeptDO ods = mdmDeptConverter.toOds(dept, IdWorker.getId(), rowHash,
                existing == null || existing.getVerNo() == null ? 1 : existing.getVerNo() + 1);
        odsIhrDeptMapper.upsert(ods);

        // 6. mdm_dept 主档 upsert（经 src_ref 定位唯一部门；上级部门/负责人存主数据侧雪花 ID）
        // 更新前留存主档快照，供事件 payload 的 before 使用（新建时为空）
        Map<String, Object> before = toSnapshot(mdDept);
        boolean mdExisted = mdDept != null;
        String eventType;
        String changeLevel;
        if (mdDept == null) {
            mdDept = mdmDeptConverter.toNewMdDept(dept, MdmCommonConstants.SRC_SYS_CODE_IHR);
            applyDerivedFields(mdDept, parentDeptId, principalEmpId, dqFlag, dqReason);
            mdmDeptMapper.insert(mdDept);
            eventType = MdmEventConstants.EVENT_TYPE_CREATE;
            changeLevel = MdmEventConstants.CHANGE_LEVEL_HIGH;
            log.info("【{}】新建部门主档, deptId={}, ihrDeptUuid={}, batchNo={}", BIZ, mdDept.getId(), deptUuid, etlBatchNo);
        } else {
            mdmDeptConverter.updateBasicInfo(dept, mdDept);
            applyDerivedFields(mdDept, parentDeptId, principalEmpId, dqFlag, dqReason);
            mdmDeptMapper.updateById(mdDept);
            eventType = MdmEventConstants.EVENT_TYPE_UPDATE;
            changeLevel = MdmEventConstants.CHANGE_LEVEL_NORMAL;
        }

        // 6.1 src_ref 幂等插入（主档建立后立即建立来源映射，保证后续定位与多源追溯可查）
        mdmDeptSrcRefMapper.insertIgnore(IdWorker.getId(), mdDept.getId(),
                MdmCommonConstants.SRC_SYS_CODE_IHR, MdmDeptCommonConstants.SRC_ENTITY_TYPE_DEPT, deptUuid);

        // 6.2 时间对齐：主档更新时间改用数据库事务时间，与贴源/规范化/事件同事务 NOW() 严格相等
        mdmDeptMapper.touchUpdatedAt(mdDept.getId());

        // 7. 事件发布门禁：质量不达标只停发事件，主档与来源映射照常写入
        if (dqFlag == MdmDeptCommonConstants.DQ_FLAG_NORMAL) {
            insertEvent(mdDept, before, false, deptUuid, eventType, changeLevel, etlBatchNo, rowHash);
        } else {
            log.info("【{}】数据质量不达标, 停发变更事件, deptId={}, ihrDeptUuid={}, reason={}, batchNo={}",
                    BIZ, mdDept.getId(), deptUuid, dqReason, etlBatchNo);
        }

        log.info("【{}】单部门落库完成, ihrDeptUuid={}, deptId={}, eventType={}, dqFlag={}, mdExisted={}, batchNo={}",
                BIZ, deptUuid, mdDept.getId(), eventType, dqFlag, mdExisted, etlBatchNo);
        return MdmIngestResultEnum.INGESTED;
    }

    /**
     * 停用比对 —— mdm_dept 中不在 iHR 存活集合内的部门置停用并写 DISABLE/HIGH 事件
     *
     * <p>经 src_ref（IHR / DEPT）反查各主档行的 iHR uuid 后与存活集比对：
     * 无 iHR 映射的部门不受本轮停用比对管辖（多源保护）；
     * uuid 不在存活集且状态非 DISABLE 的置 {@code dept_status='DISABLE'} 并写事件
     * （eventId = SHA-256(deptUuid:DISABLE:etlBatchNo)，同批次幂等）；
     * 已停用的跳过并汇总计数。</p>
     *
     * @param aliveDeptUuids 本轮 iHR 全量拉取到的部门 uuid 集合
     * @param etlBatchNo     ETL 批次号（事件幂等键组成部分）
     * @return 本轮实际停用的部门数量
     */
    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRED, timeout = 30)
    public int disableMissing(Collection<String> aliveDeptUuids, String etlBatchNo) {
        if (CollectionUtils.isEmpty(aliveDeptUuids)) {
            log.info("【{}】存活部门集合为空, 跳过停用比对, reason=防止误停用全量, batchNo={}", BIZ, etlBatchNo);
            return 0;
        }
        Map<Long, String> uuidByDeptId = loadIhrUuidMap();
        List<MdmDeptDO> mdmList = mdmDeptMapper.selectList(null);
        int disabled = 0;
        int alreadyDisabled = 0;
        for (MdmDeptDO mdDept : mdmList) {
            String deptUuid = uuidByDeptId.get(mdDept.getId());
            if (deptUuid == null) {
                log.info("【{}】部门无 iHR 来源映射, 跳过停用比对, deptId={}, deptCode={}", BIZ, mdDept.getId(), mdDept.getDeptCode());
                continue;
            }
            if (aliveDeptUuids.contains(deptUuid)) {
                continue;
            }
            if (MdmDeptCommonConstants.DEPT_STATUS_DISABLED.equals(mdDept.getDeptStatus())) {
                alreadyDisabled++;
                continue;
            }
            // 停用前留存主档快照，供事件 payload 的 before 使用
            Map<String, Object> before = toSnapshot(mdDept);
            mdDept.setDeptStatus(MdmDeptCommonConstants.DEPT_STATUS_DISABLED);
            mdmDeptMapper.updateById(mdDept);
            insertEvent(mdDept, before, false, deptUuid, MdmEventConstants.EVENT_TYPE_DISABLE,
                    MdmEventConstants.CHANGE_LEVEL_HIGH, etlBatchNo, etlBatchNo);
            disabled++;
            log.info("【{}】部门停用完成, deptId={}, ihrDeptUuid={}, deptCode={}, batchNo={}", BIZ, mdDept.getId(), deptUuid, mdDept.getDeptCode(), etlBatchNo);
        }
        log.info("【{}】停用比对完成, 停用数={}, 既往已停用数={}, 存活集大小={}, batchNo={}", BIZ, disabled, alreadyDisabled, aliveDeptUuids.size(), etlBatchNo);
        return disabled;
    }

    /**
     * 引用回填与数据质量门禁复算（全量同步轮末执行）
     *
     * <p>先按 ods 源快照补齐主档为空的上级部门 / 负责人引用，再按落库同一口径
     * 重算质量标识，最后对「质量由异常转正常」的部门补发事件：</p>
     * <ul>
     *     <li>该部门此前无任何事件（从未发布过）→ CREATE/HIGH</li>
     *     <li>该部门此前有事件（曾发布过）→ UPDATE/NORMAL</li>
     * </ul>
     * <p>补发事件幂等键的 idBasis 采用批次号，与落库场景的 rowHash 区分，
     * 保证同一批数据恢复后仍能补发；由正常转异常的部门只停发事件，等待人工修正。</p>
     *
     * @param etlBatchNo ETL 批次号（补发事件幂等键组成部分）
     * @return 回填与门禁结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRED, timeout = 30)
    public DeptBackfillResult backfillReferences(String etlBatchNo) {
        int cleared = mdmDeptMapper.clearDanglingPrincipal();
        int refilled = mdmDeptMapper.backfillReferences();
        List<Long> blockedBefore = mdmDeptMapper.selectDeptIdsByDqFlag(MdmDeptCommonConstants.DQ_FLAG_ABNORMAL);
        int judged = mdmDeptMapper.refreshQualityFlags();
        List<Long> blockedAfter = mdmDeptMapper.selectDeptIdsByDqFlag(MdmDeptCommonConstants.DQ_FLAG_ABNORMAL);
        int restored = reissueRestoredEvents(blockedBefore, blockedAfter, etlBatchNo);
        String blockedSample = buildBlockedSample();
        log.info("【{}】引用回填与质量门禁完成, 清理悬空负责人={}, 回填数={}, 判定变更数={}, 恢复补发数={}, 停发数={}, batchNo={}",
                BIZ, cleared, refilled, judged, restored, blockedAfter.size(), etlBatchNo);
        return new DeptBackfillResult(refilled, restored, blockedAfter.size(), blockedSample);
    }

    /**
     * 加载 iHR 域 src_ref 映射（deptId → iHR uuid，自动过滤逻辑删除）
     *
     * @return deptId → iHR 部门 uuid 映射；无映射时返回空 Map
     */
    private Map<Long, String> loadIhrUuidMap() {
        List<MdmDeptSrcRefDO> refs = mdmDeptSrcRefMapper.selectList(new LambdaQueryWrapper<MdmDeptSrcRefDO>()
                .eq(MdmDeptSrcRefDO::getSrcSysCode, MdmCommonConstants.SRC_SYS_CODE_IHR)
                .eq(MdmDeptSrcRefDO::getSrcEntityType, MdmDeptCommonConstants.SRC_ENTITY_TYPE_DEPT));
        Map<Long, String> map = new HashMap<>(refs.size() * 2);
        for (MdmDeptSrcRefDO ref : refs) {
            map.put(ref.getDeptId(), ref.getSrcEntityId());
        }
        return map;
    }

    /**
     * 部门主数据一致性核对（mdm_dept 与 ods_ihr_dept 双向 uuid 差集，纯查询无事务）
     *
     * <p>mdm 侧 uuid 集合取自 iHR 域 src_ref（多源映射），ods 侧取自
     * ods_ihr_dept.ihr_dept_uuid；双向差集为空视为一致。</p>
     */
    @Override
    public DeptVerifyResult verifyWithOds() {
        Map<Long, String> uuidByDeptId = loadIhrUuidMap();
        List<OdsIhrDeptDO> odsList = odsIhrDeptMapper.selectList(null);

        Set<String> mdmUuids = new HashSet<>(uuidByDeptId.values());
        Set<String> odsUuids = new HashSet<>();
        for (OdsIhrDeptDO ods : odsList) {
            odsUuids.add(ods.getIhrDeptUuid());
        }

        List<String> missingInMdm = new ArrayList<>(odsUuids);
        missingInMdm.removeAll(mdmUuids);
        List<String> missingInOds = new ArrayList<>(mdmUuids);
        missingInOds.removeAll(odsUuids);
        return new DeptVerifyResult(uuidByDeptId.size(), odsList.size(), missingInMdm, missingInOds);
    }

    /**
     * 翻译上级部门：iHR {@code parentDepartmentCode} → {@code mdm_dept.id}
     *
     * <p>根部门（上级编码为空）翻译结果为空且不算质量问题；有编码但查不到
     * 视为质量问题（由质量门禁停发事件）。</p>
     *
     * @param parentDepartmentCode iHR 上级部门编码
     * @return 上级部门主数据 ID；根部门或翻译不到时返回 null
     */
    private Long resolveParentDeptId(String parentDepartmentCode) {
        if (!StringUtils.hasText(parentDepartmentCode)) {
            return null;
        }
        return mdmDeptMapper.selectLatestIdByDeptCode(parentDepartmentCode);
    }

    /**
     * 翻译部门负责人：iHR {@code staffId} → 员工来源映射 → {@code mdm_emp.id}
     *
     * @param principalStaffId iHR 负责人 staffId
     * @return 员工主数据 ID；未配置负责人或翻译不到时返回 null
     */
    private Long resolvePrincipalEmpId(String principalStaffId) {
        if (!StringUtils.hasText(principalStaffId)) {
            return null;
        }
        return mdmDeptMapper.selectEmpIdBySrcEntity(MdmCommonConstants.SRC_SYS_CODE_IHR,
                MdmCommonConstants.SRC_ENTITY_TYPE_STAFF, principalStaffId);
    }

    /**
     * 数据质量判定 —— 返回空表示可正常发布事件
     *
     * <p>判定口径：编码/名称/状态非法为硬异常；上级部门编码、负责人 staffId
     * 有值但翻译不到同样视为硬异常（下游按 id 引用会断链）；为空视为软异常，
     * 允许发布。</p>
     *
     * <p>根部门（iHR 部门ID 为 0）整体跳过质量校验，直接判为正常。</p>
     *
     * @param dept           iHR 部门实体
     * @param parentDeptId   翻译后的上级部门 ID
     * @param principalEmpId 翻译后的负责人 ID
     * @return 质量原因（多个以「；」分隔）；正常时返回 null
     */
    private String judgeQuality(IhrDepartment dept, Long parentDeptId, Long principalEmpId) {
        if (MdmDeptCommonConstants.IHR_ROOT_DEPT_ID.equals(dept.getId())) {
            return null;
        }
        List<String> reasons = new ArrayList<>();
        if (!StringUtils.hasText(dept.getDepartmentCode())) {
            reasons.add("部门编码为空");
        }
        if (!StringUtils.hasText(dept.getName())) {
            reasons.add("部门名称为空");
        }
        String deptStatus = dept.getDepartmentStatus();
        if (!MdmDeptCommonConstants.DEPT_STATUS_ENABLED.equals(deptStatus)
                && !MdmDeptCommonConstants.DEPT_STATUS_DISABLED.equals(deptStatus)) {
            reasons.add("部门状态非法(值=" + (deptStatus == null ? "空" : deptStatus) + ")");
        }
        if (StringUtils.hasText(dept.getParentDepartmentCode()) && parentDeptId == null) {
            reasons.add("上级部门编码无法翻译(" + dept.getParentDepartmentCode() + ")");
        }
        if (StringUtils.hasText(dept.getPrincipalStaffId()) && principalEmpId == null) {
            reasons.add("负责人无法翻译(" + dept.getPrincipalStaffId() + ")");
        }
        return reasons.isEmpty() ? null : String.join(DQ_REASON_SEP, reasons);
    }

    /**
     * 写入主档派生字段（引用 ID 与质量标识，均由本轮 iHR 数据实时翻译 / 判定）
     *
     * @param mdDept         待落库的部门主档
     * @param parentDeptId   上级部门 ID
     * @param principalEmpId 负责人 ID
     * @param dqFlag         数据质量标识
     * @param dqReason       质量问题原因
     */
    private void applyDerivedFields(MdmDeptDO mdDept, Long parentDeptId, Long principalEmpId,
                                    int dqFlag, String dqReason) {
        mdDept.setParentDeptId(parentDeptId);
        mdDept.setPrincipalEmpId(principalEmpId);
        mdDept.setDqFlag(dqFlag);
        mdDept.setDqReason(dqReason);
    }

    /**
     * 对质量恢复的部门补发变更事件
     *
     * @param blockedBefore 复算前停发的部门 ID 集合
     * @param blockedAfter  复算后停发的部门 ID 集合
     * @param etlBatchNo    ETL 批次号（补发事件幂等键基础串）
     * @return 成功补发事件的部门数量
     */
    private int reissueRestoredEvents(List<Long> blockedBefore, List<Long> blockedAfter, String etlBatchNo) {
        if (blockedBefore.isEmpty()) {
            return 0;
        }
        Set<Long> stillBlocked = new HashSet<>(blockedAfter);
        Map<Long, String> uuidByDeptId = loadIhrUuidMap();
        int restored = 0;
        for (Long deptId : blockedBefore) {
            if (stillBlocked.contains(deptId)) {
                continue;
            }
            String deptUuid = uuidByDeptId.get(deptId);
            MdmDeptDO mdDept = mdmDeptMapper.selectById(deptId);
            if (mdDept == null || deptUuid == null) {
                log.info("【{}】质量恢复部门缺少主档或 iHR 来源映射, 跳过补发事件, deptId={}, ihrDeptUuid={}",
                        BIZ, deptId, deptUuid);
                continue;
            }
            boolean firstPublish = mdmDeptEventMapper.countByDeptId(deptId) == 0;
            String eventType = firstPublish ? MdmEventConstants.EVENT_TYPE_CREATE : MdmEventConstants.EVENT_TYPE_UPDATE;
            String changeLevel = firstPublish ? MdmEventConstants.CHANGE_LEVEL_HIGH : MdmEventConstants.CHANGE_LEVEL_NORMAL;
            insertEvent(mdDept, toSnapshot(mdDept), true, deptUuid, eventType, changeLevel, etlBatchNo, etlBatchNo);
            restored++;
            log.info("【{}】质量恢复补发事件, deptId={}, ihrDeptUuid={}, eventType={}, batchNo={}",
                    BIZ, deptId, deptUuid, eventType, etlBatchNo);
        }
        return restored;
    }

    /**
     * 构造停发部门告警样例（每条含主数据 ID、iHR 源侧标识、部门编码 / 名称与原因，
     * 最多 {@link MdmDeptCommonConstants#DQ_SAMPLE_LIMIT} 条）
     *
     * <p>空值统一显示为「空」，避免出现裸 null 无法定位记录。</p>
     *
     * @return 样例串；无停发部门时返回空串
     */
    private String buildBlockedSample() {
        List<MdmDeptDO> samples = mdmDeptMapper.selectByDqFlag(MdmDeptCommonConstants.DQ_FLAG_ABNORMAL,
                MdmDeptCommonConstants.DQ_SAMPLE_LIMIT);
        if (samples.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (MdmDeptDO mdDept : samples) {
            if (!builder.isEmpty()) {
                builder.append(SAMPLE_SEP);
            }
            builder.append("deptId=").append(textOf(mdDept.getId()))
                    .append(", ihrDeptId=").append(textOf(mdDept.getIhrDeptId()))
                    .append(", ihrUuid=").append(textOf(mdDept.getIhrDeptUuid()))
                    .append(", deptCode=").append(textOf(mdDept.getDeptCode()))
                    .append(", deptName=").append(textOf(mdDept.getDeptName()))
                    .append(", parentDeptId=").append(textOf(mdDept.getParentDeptId()))
                    .append(", reason=").append(textOf(mdDept.getDqReason()));
        }
        return builder.toString();
    }

    /**
     * 告警样本文本化（null 或空串统一返回「空」）
     *
     * @param value 待文本化字段值
     * @return 文本值；null 或空串返回 {@link #EMPTY_TEXT}
     */
    private String textOf(Object value) {
        return value == null || String.valueOf(value).isEmpty() ? EMPTY_TEXT : String.valueOf(value);
    }

    /**
     * 写入变更事件（幂等键冲突时重置为待消费）
     *
     * <p>eventId = SHA-256(deptUuid:eventType:idBasis)：落库场景 idBasis 为 rowHash
     * （内容不变的事件重复产生时命中同一条）；停用与质量恢复补发场景 idBasis 为 etlBatchNo
     * （同批次同部门仅一条）。命中已有事件时重置 status=PENDING，保证恢复后能被重新消费。</p>
     *
     * <p>payload 与岗位 / 职级 / 职务域一致，为 {@code meta + before + after} 审计快照：
     * meta 含定位键与补发标识，before / after 为业务字段有序快照（新建时 before 为 null，
     * 质量恢复补发时 before 与 after 相同）。</p>
     *
     * @param mdDept      部门主档 DO（已落库，含 id）
     * @param before      变更前业务字段快照（新建场景传 null）
     * @param reissue     是否为质量恢复补发事件（true 表示内容未变、仅补发）
     * @param deptUuid    iHR 部门 uuid（来源标识，经入参传递——主档本体不再存储）
     * @param eventType   事件类型（CREATE / UPDATE / DISABLE）
     * @param changeLevel 变更级别（HIGH / NORMAL）
     * @param etlBatchNo  ETL 批次号
     * @param idBasis     事件幂等键基础串（落库场景传 rowHash，停用 / 补发场景传 etlBatchNo）
     */
    private void insertEvent(MdmDeptDO mdDept, Map<String, Object> before, boolean reissue,
                             String deptUuid, String eventType, String changeLevel,
                             String etlBatchNo, String idBasis) {
        Long deptId = mdDept.getId();
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("deptId", deptId);
        meta.put("deptUuid", deptUuid);
        meta.put("etlBatchNo", etlBatchNo);
        meta.put("reissue", reissue);

        Map<String, Object> payloadMap = new LinkedHashMap<>();
        payloadMap.put("meta", meta);
        payloadMap.put("before", before);
        payloadMap.put("after", toSnapshot(mdDept));

        String payload;
        try {
            payload = MAPPER.writeValueAsString(payloadMap);
        } catch (Exception e) {
            log.error("【{}】事件 payload 序列化失败, deptId={}, eventType={}", BIZ, deptId, eventType, e);
            throw new BizException(ResultCode.SYSTEM_ERROR, "事件 payload 序列化失败");
        }

        String eventId = MdmUtils.sha256Hex(deptUuid + ":" + eventType + ":" + idBasis);
        MdmDeptEventDO event = new MdmDeptEventDO();
        event.setId(IdWorker.getId());
        event.setEventId(eventId);
        event.setEventType(eventType);
        event.setChangeLevel(changeLevel);
        event.setDeptId(deptId);
        event.setDeptCode(mdDept.getDeptCode());
        event.setPayload(payload);
        event.setEtlBatchNo(etlBatchNo);
        event.setStatus(MdmEventConstants.EVENT_STATUS_NEW);
        mdmDeptEventMapper.upsertPending(event);
    }

    /**
     * 构造主档审计快照（事件 payload 的 before / after 使用）
     *
     * <p>仅纳入业务字段，剔除 id / 技术时间戳 / 逻辑删除标记 / 质量治理标记等
     * 无审计价值字段；字段顺序固定，便于人工比对。</p>
     *
     * @param mdDept 部门主档 DO（可为 null）
     * @return 业务字段有序快照；入参为 null 时返回 null
     */
    private Map<String, Object> toSnapshot(MdmDeptDO mdDept) {
        if (mdDept == null) {
            return null;
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("deptCode", mdDept.getDeptCode());
        snapshot.put("deptName", mdDept.getDeptName());
        snapshot.put("parentDeptId", mdDept.getParentDeptId());
        snapshot.put("deptType", mdDept.getDeptType());
        snapshot.put("deptStatus", mdDept.getDeptStatus());
        snapshot.put("principalEmpId", mdDept.getPrincipalEmpId());
        snapshot.put("sequence", mdDept.getSequence());
        return snapshot;
    }

    /**
     * 构造行哈希 —— SHA-256(名称|上级部门ID|上级部门编码|类型|部门编码|门店编号|
     * 负责人|状态|排序号|是否虚拟)
     *
     * <p>覆盖部门档案的关键字段集合，任一变化即视为行变更；
     * null 统一按空串参与拼接，保证哈希稳定；
     * 排除 lastUpdate / createdDate 等 iHR 侧技术时间戳，避免无业务含义的哈希漂移。
     * 数据质量标识不参与哈希，由落库短路条件单独比对。</p>
     *
     * @param dept iHR 部门实体
     * @return 64 位小写 hex 行哈希
     */
    private String buildRowHash(IhrDepartment dept) {
        String joined = String.join(FIELD_SEP,
                MdmUtils.nullToEmpty(dept.getName()),
                MdmUtils.nullToEmpty(dept.getParentId()),
                MdmUtils.nullToEmpty(dept.getParentDepartmentCode()),
                MdmUtils.nullToEmpty(dept.getType()),
                MdmUtils.nullToEmpty(dept.getDepartmentCode()),
                MdmUtils.nullToEmpty(dept.getStoreNumber()),
                MdmUtils.nullToEmpty(dept.getPrincipalStaffId()),
                MdmUtils.nullToEmpty(dept.getDepartmentStatus()),
                dept.getSequence() == null ? "" : String.valueOf(dept.getSequence()),
                dept.getVirtual() == null ? "" : String.valueOf(dept.getVirtual()));
        return MdmUtils.sha256Hex(joined);
    }
}
