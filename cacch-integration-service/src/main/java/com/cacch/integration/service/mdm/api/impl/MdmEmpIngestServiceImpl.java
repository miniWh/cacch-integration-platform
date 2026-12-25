package com.cacch.integration.service.mdm.api.impl;

import com.cacch.integration.common.utils.mdm.MdmUtils;
import com.cacch.integration.common.constant.mdm.MdmEventConstants;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.cacch.integration.common.constant.ihr.IhrStaffConstants;
import com.cacch.integration.common.constant.mdm.MdmCommonConstants;
import com.cacch.integration.common.constant.mdm.MdmEmpCommonConstants;
import com.cacch.integration.common.constant.mdm.MdmEmpOrgAssignConstants;
import com.cacch.integration.common.constant.mdm.MdmEmpEventConstants;
import com.cacch.integration.common.constant.mdm.MdmEmpLogConstants;
import com.cacch.integration.common.constant.mdm.MdmPositionCommonConstants;
import com.cacch.integration.common.enums.mdm.MdmIngestResultEnum;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.common.utils.mdm.MdmEmpUtils;
import com.cacch.integration.entity.mdm.MdmEmpDO;
import com.cacch.integration.entity.mdm.MdmEmpEventDO;
import com.cacch.integration.entity.mdm.MdmEmpOrgAssignDO;
import com.cacch.integration.entity.mdm.MdmDeptDO;
import com.cacch.integration.entity.mdm.MdmEmpSrcRefDO;
import com.cacch.integration.entity.mdm.MdmPositionDO;
import com.cacch.integration.entity.mdm.MdmPositionSrcRefDO;
import com.cacch.integration.entity.mdm.OdsIhrDeptDO;
import com.cacch.integration.entity.mdm.OdsIhrEmpDO;
import com.cacch.integration.entity.mdm.StgIhrEmpDO;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffBasicInfo;
import com.cacch.integration.mapper.mdm.MdmDeptMapper;
import com.cacch.integration.mapper.mdm.MdmEmpEventMapper;
import com.cacch.integration.mapper.mdm.MdmEmpMapper;
import com.cacch.integration.mapper.mdm.MdmEmpOrgAssignMapper;
import com.cacch.integration.mapper.mdm.MdmEmpSrcRefMapper;
import com.cacch.integration.mapper.mdm.MdmPositionMapper;
import com.cacch.integration.mapper.mdm.MdmPositionSrcRefMapper;
import com.cacch.integration.mapper.mdm.OdsIhrDeptMapper;
import com.cacch.integration.mapper.mdm.OdsIhrEmpMapper;
import com.cacch.integration.mapper.mdm.StgIhrEmpMapper;
import com.cacch.integration.service.mdm.api.IMdmEmpIngestService;
import com.cacch.integration.service.mdm.convert.MdmEmpConverter;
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

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 人员主数据（MDM）单员工落库 Service 实现
 *
 * <p>单员工事务粒度（纯 DB 操作，无 HTTP / Redis），由 Manager 编排调用。
 * 链路：引用翻译 → 数据质检 → rowHash 与 dqFlag 幂等短路 → stg 贴源 → ods upsert →
 * src_ref 匹配主档（src_sys_code + src_entity_id）→ mdm_emp upsert →
 * src_ref insertIgnore → 任职拉链 → mdm_emp_event（质量异常时停发）。</p>
 *
 * <p>轮末 {@link #backfillQuality(String)} 回填任职引用、复算质量标识，
 * 并对质量恢复正常的员工补发事件。</p>
 *
 * <p>主键策略：手写 SQL（stg / ods / mdm_emp_event / src_ref）由本类调用
 * {@link IdWorker#getId()} 预生成雪花主键；走 BaseMapper 的
 * mdm_emp / mdm_emp_org_assign 由 ASSIGN_ID 自动填充。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MdmEmpIngestServiceImpl implements IMdmEmpIngestService {

    private static final String BIZ = MdmEmpLogConstants.LOG_BIZ;

    /**
     * rowHash / payload 构造用字段分隔符
     */
    private static final String FIELD_SEP = "|";

    /**
     * 数据质量问题原因分隔符
     */
    private static final String DQ_REASON_SEP = "；";

    /**
     * src_ref 匹配：来源系统编码与实体类型（IHR 员工域）
     */
    private static final String SRC_ENTITY_TYPE_STAFF = "STAFF";

    /**
     * 上一快照部门批量查询的 IN 分片大小
     */
    private static final int FIND_PREV_CHUNK_SIZE = 500;

    /**
     * 静态 ObjectMapper —— 仅用于事件 payload 序列化
     */
    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private final StgIhrEmpMapper stgIhrEmpMapper;
    private final OdsIhrEmpMapper odsIhrEmpMapper;
    private final OdsIhrDeptMapper odsIhrDeptMapper;
    private final MdmEmpMapper mdEmpMapper;
    private final MdmEmpOrgAssignMapper mdEmpOrgAssignMapper;
    private final MdmEmpEventMapper sysEventMapper;
    private final MdmEmpSrcRefMapper mdEmpSrcRefMapper;
    private final MdmDeptMapper mdDeptMapper;
    private final MdmPositionSrcRefMapper mdPositionSrcRefMapper;
    private final MdmPositionMapper mdPositionMapper;
    private final MdmEmpConverter mdmEmpConverter;

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRED, timeout = 30)
    public MdmIngestResultEnum ingestOne(IhrStaffBasicInfo basic, String rawJson, String etlBatchNo) {
        String staffId = basic.getStaffId();

        // 1. 行哈希 + 引用翻译 + 数据质检（质检结论参与幂等短路判断）
        String rowHash = buildRowHash(basic);
        OdsIhrEmpDO existing = odsIhrEmpMapper.selectOne(new LambdaQueryWrapper<OdsIhrEmpDO>()
                .eq(OdsIhrEmpDO::getIhrStaffId, staffId)
                .last("LIMIT 1"));
        OrgReference orgRef = resolveOrgReference(basic.getDepartmentId(), staffId);
        PositionReference positionRef = resolvePositionReference(basic.getPositionId(), staffId);
        String dqReason = judgeQuality(basic, orgRef, positionRef);
        int dqFlag = StringUtils.hasText(dqReason) ? MdmEmpCommonConstants.DQ_FLAG_ABNORMAL : MdmEmpCommonConstants.DQ_FLAG_NORMAL;

        // 2. src_ref 匹配主档（质量标识需与主档当前值比对，故先于短路查询）
        MdmEmpSrcRefDO srcRef = mdEmpSrcRefMapper.selectByBusinessKey(
                MdmCommonConstants.SRC_SYS_CODE_IHR, SRC_ENTITY_TYPE_STAFF, staffId);
        MdmEmpDO mdEmp = srcRef == null ? null : mdEmpMapper.selectById(srcRef.getEmpId());

        // 3. 幂等短路 —— 内容与质量标识均未变化（不写贴源层，避免日度全量产生重复 stg 数据）
        if (existing != null && rowHash.equals(existing.getRowHash())
                && mdEmp != null && Objects.equals(mdEmp.getDqFlag(), dqFlag)) {
            log.info("【{}】ods 数据与质量标识均无变化, 幂等跳过后续处理（含贴源）, ihrStaffId={}, batchNo={}", BIZ, staffId, etlBatchNo);
            return MdmIngestResultEnum.SKIPPED_UNCHANGED;
        }
        if (dqFlag == MdmEmpCommonConstants.DQ_FLAG_ABNORMAL) {
            log.warn("【{}】数据质量异常, 主档照常落库并停发变更事件, ihrStaffId={}, staffNo={}, reason={}", BIZ, staffId, basic.getStaffNo(), dqReason);
        }

        // 4. stg 贴源（仅变更数据进入；同批次重复报文幂等吞掉）
        StgIhrEmpDO stg = new StgIhrEmpDO();
        stg.setId(IdWorker.getId());
        stg.setEtlBatchNo(etlBatchNo);
        stg.setIhrStaffId(staffId);
        stg.setRawJson(rawJson);
        stg.setHttpStatus(HttpStatus.OK.value());
        stgIhrEmpMapper.insertIgnore(stg);

        // 5. ods 规范化 upsert（verNo 递增）
        OdsIhrEmpDO ods = mdmEmpConverter.toOds(basic, IdWorker.getId(), rowHash,
                existing == null || existing.getVerNo() == null ? 1 : existing.getVerNo() + 1, dqFlag);
        odsIhrEmpMapper.upsert(ods);

        // 6. mdm_emp 主档 upsert（落库即带质量标识，供事件门禁与轮末复算使用）
        boolean mdExisted = mdEmp != null;
        // 直属领导：优先换成上级工号；上级未入库时暂存 staffId，由轮末回填
        String directLeaderValue = resolveDirectLeaderValue(basic.getDirectLeaderNo());
        // 事件 payload 的 before 快照：主档字段取落库前旧值
        MdmEmpDO beforeEmp = mdExisted ? mdmEmpConverter.copyOf(mdEmp) : null;
        LocalDate enrollInDate = MdmEmpUtils.parseDate(basic.getEnrollInDate(), staffId, "enrollInDate");
        LocalDate probationEndDate = MdmEmpUtils.parseDate(basic.getProbationEndDate(), staffId, "probationEndDate");
        LocalDate leaveDate = MdmEmpUtils.parseDate(basic.getLeaveDate(), staffId, "leaveDate");

        if (mdEmp == null) {
            mdEmp = mdmEmpConverter.toNewMdEmp(basic, enrollInDate);
            mdEmp.setDirectLeaderNo(directLeaderValue);
            applyDerivedFields(mdEmp, dqFlag, dqReason);
            mdEmpMapper.insert(mdEmp);
            log.info("【{}】新建主档, empId={}, ihrStaffId={}, dqFlag={}, batchNo={}", BIZ, mdEmp.getId(), staffId, dqFlag, etlBatchNo);
        } else {
            mdmEmpConverter.updateBasicInfo(basic, mdEmp);
            mdEmp.setDirectLeaderNo(directLeaderValue);
            applyDerivedFields(mdEmp, dqFlag, dqReason);
            mdEmpMapper.updateById(mdEmp);
        }

        // 7. src_ref 幂等插入（主档建立后立即建立映射，保证后续全链路可查）
        mdEmpSrcRefMapper.insertIgnore(IdWorker.getId(), mdEmp.getId(), MdmCommonConstants.SRC_SYS_CODE_IHR, SRC_ENTITY_TYPE_STAFF, staffId);

        // 8. 任职拉链判定 + 事件产生（质量异常时事件在 insertEvent 内停发）
        String eventType = resolveAssignAndEvent(mdEmp, beforeEmp, basic, orgRef, positionRef, enrollInDate,
                probationEndDate, leaveDate, mdExisted, etlBatchNo, rowHash, dqFlag);

        log.info("【{}】单员工落库完成, ihrStaffId={}, empId={}, eventType={}, mdExisted={}, dqFlag={}, batchNo={}",
                BIZ, staffId, mdEmp.getId(), eventType, mdExisted, dqFlag, etlBatchNo);
        return MdmIngestResultEnum.INGESTED;
    }

    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRED, timeout = 30)
    public EmpBackfillResult backfillQuality(String etlBatchNo) {
        // 1. 回填任职行缺失的内部引用主键（部门 / 岗位晚到场景）
        int refilled = mdEmpOrgAssignMapper.backfillReferences();

        // 1.1 回填直属领导工号（上级晚于下级入库时，staffId 换成上级工号）
        int leaderRefilled = mdEmpMapper.backfillDirectLeaderNo();

        // 2. 复算前停发集合
        List<Long> blockedBefore = mdEmpMapper.selectIdsByDqFlag(MdmEmpCommonConstants.DQ_FLAG_ABNORMAL);

        // 3. 全量复算质量标识
        int refreshed = mdEmpMapper.refreshQualityFlags();

        // 4. 复算后停发集合 → 差集即质量恢复者
        List<Long> blockedAfter = mdEmpMapper.selectIdsByDqFlag(MdmEmpCommonConstants.DQ_FLAG_ABNORMAL);
        int reissued = reissueRestoredEvents(blockedBefore, blockedAfter, etlBatchNo);

        // 5. 需告警的停发人员数（排除 2024-01-31 前离职人员：其 dqFlag 保持 1，事件继续停发）
        int alertBlocked = mdEmpMapper.countAlertableBlocked(MdmEmpCommonConstants.DQ_FLAG_ABNORMAL, MdmEmpCommonConstants.DQ_ALERT_EXEMPT_QUIT_BEFORE);
        String blockedSample = buildBlockedSample();
        log.info("【{}】轮末质量回填完成, batchNo={}, 引用回填={}, 领导回填={}, 质量变更={}, 恢复补发={}, 停发总数={}, 需告警停发={}",
                BIZ, etlBatchNo, refilled, leaderRefilled, refreshed, reissued, blockedAfter.size(), alertBlocked);
        return new EmpBackfillResult(refilled, reissued, alertBlocked, blockedSample);
    }

    /**
     * 解析主档直属领导值：优先返回上级工号，查不到时保留 iHR staffId
     *
     * <p>上级可能晚于下级入库，写入阶段反查不到工号时暂存 staffId，
     * 由 {@link #backfillQuality(String)} 轮末统一换成工号。</p>
     *
     * @param superiorStaffId 上级 iHR 员工 ID，可为空
     * @return 上级工号；上级未入库或入参为空时返回原 staffId（入参为空返回 null）
     */
    private String resolveDirectLeaderValue(String superiorStaffId) {
        if (!StringUtils.hasText(superiorStaffId)) {
            return null;
        }
        MdmEmpSrcRefDO leaderRef = mdEmpSrcRefMapper.selectByBusinessKey(MdmCommonConstants.SRC_SYS_CODE_IHR, SRC_ENTITY_TYPE_STAFF, superiorStaffId);
        if (leaderRef == null || leaderRef.getEmpId() == null) {
            return superiorStaffId;
        }
        MdmEmpDO leader = mdEmpMapper.selectById(leaderRef.getEmpId());
        return leader == null || !StringUtils.hasText(leader.getEmpNo()) ? superiorStaffId : leader.getEmpNo();
    }

    /**
     * 批量查询员工上一快照的部门 ID（分片 IN 查询，500/片）
     */
    @Override
    public Map<String, String> findPrevDeptIdByStaffIds(Collection<String> staffIds) {
        if (CollectionUtils.isEmpty(staffIds)) {
            return Map.of();
        }
        Map<String, String> result = new HashMap<>();
        List<String> ids = new ArrayList<>(staffIds);
        for (int from = 0; from < ids.size(); from += FIND_PREV_CHUNK_SIZE) {
            List<String> chunk = ids.subList(from, Math.min(from + FIND_PREV_CHUNK_SIZE, ids.size()));
            List<OdsIhrEmpDO> rows = odsIhrEmpMapper.selectList(new LambdaQueryWrapper<OdsIhrEmpDO>()
                    .in(OdsIhrEmpDO::getIhrStaffId, chunk)
                    .isNotNull(OdsIhrEmpDO::getIhrDeptId));
            for (OdsIhrEmpDO row : rows) {
                if (StringUtils.hasText(row.getIhrDeptId())) {
                    result.put(row.getIhrStaffId(), row.getIhrDeptId());
                }
            }
        }
        log.info("【{}】批量查询员工上一快照部门完成, 查询员工数={}, 命中部门数={}", BIZ, staffIds.size(), result.size());
        return result;
    }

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
    @Override
    public Map<String, String> findPrevPositionIdByStaffIds(Collection<String> staffIds) {
        if (CollectionUtils.isEmpty(staffIds)) {
            return Map.of();
        }
        Map<String, String> result = new HashMap<>();
        List<String> ids = new ArrayList<>(staffIds);
        for (int from = 0; from < ids.size(); from += FIND_PREV_CHUNK_SIZE) {
            List<String> chunk = ids.subList(from, Math.min(from + FIND_PREV_CHUNK_SIZE, ids.size()));
            List<OdsIhrEmpDO> rows = odsIhrEmpMapper.selectList(new LambdaQueryWrapper<OdsIhrEmpDO>()
                    .in(OdsIhrEmpDO::getIhrStaffId, chunk)
                    .isNotNull(OdsIhrEmpDO::getIhrPositionId));
            for (OdsIhrEmpDO row : rows) {
                if (StringUtils.hasText(row.getIhrPositionId())) {
                    result.put(row.getIhrStaffId(), row.getIhrPositionId());
                }
            }
        }
        log.info("【{}】批量查询员工上一快照职位完成, 查询员工数={}, 命中职位数={}", BIZ, staffIds.size(), result.size());
        return result;
    }

    /**
     * 任职拉链判定（关旧 / 开新 / 更新）并写入变更事件
     *
     * <p>判定规则（按当前有效行 validTo IS NULL）：
     * <ul>
     *     <li>无有效行且离职 + 存在已关链行 → 离职后属性修正：不开新任职行，UPDATE（NORMAL）</li>
     *     <li>无有效行且离职 + 无已关链行 → 首次同步已离职：开完整封口行（validFrom=入职日 / validTo=离职日），LEAVE（HIGH）</li>
     *     <li>无有效行且在职 → 新开任职；主档已存在为 REHIRE，否则 HIRE（HIGH）</li>
     *     <li>有有效行 + 离职 → 关链（validTo=离职日期，状态 ENDED），LEAVE（HIGH）</li>
     *     <li>有有效行 + 部门或职位变更 → 旧行关链（validTo=当天调岗生效日）+ 新开行（validFrom=当天），TRANSFER（NORMAL）</li>
     *     <li>其余属性变更 → 更新当前行组织/职位名，UPDATE（NORMAL）</li>
     * </ul></p>
     *
     * @param mdEmp            主档 DO（已落库，含 id）
     * @param basic            iHR 员工基本信息
     * @param orgRef           解析后的组织引用（部门编码 + 部门内部主键）
     * @param positionRef      解析后的职位引用（岗位内部主键 + 职位编码）
     * @param enrollInDate     解析后的入职日期（可为 null）
     * @param probationEndDate 解析后的试用结束日期（可为 null）
     * @param leaveDate        解析后的离职日期（可为 null）
     * @param mdExisted        主档是否已存在（区分 HIRE / REHIRE）
     * @param etlBatchNo       ETL 批次号
     * @param rowHash          行哈希（事件幂等键组成部分）
     * @param dqFlag           质量标识（1-停发事件）
     * @return 事件类型（HIRE / REHIRE / LEAVE / TRANSFER / UPDATE）
     */
    private String resolveAssignAndEvent(MdmEmpDO mdEmp, MdmEmpDO beforeEmp, IhrStaffBasicInfo basic,
                                         OrgReference orgRef, PositionReference positionRef,
                                         LocalDate enrollInDate, LocalDate probationEndDate, LocalDate leaveDate,
                                         boolean mdExisted, String etlBatchNo, String rowHash, int dqFlag) {
        String staffId = basic.getStaffId();
        Long empId = mdEmp.getId();
        String orgCode = orgRef.orgCode();
        String orgName = MdmUtils.nullIfBlank(basic.getDepartmentName());
        String positionCode = positionRef.positionCode();
        String positionName = MdmUtils.nullIfBlank(basic.getPositionName());
        boolean quit = IhrStaffConstants.STAFF_STATUS_QUIT.equals(basic.getStaffStatus());

        MdmEmpOrgAssignDO active = mdEmpOrgAssignMapper.selectOne(new LambdaQueryWrapper<MdmEmpOrgAssignDO>()
                .eq(MdmEmpOrgAssignDO::getEmpId, empId)
                .isNull(MdmEmpOrgAssignDO::getValidTo)
                .last("LIMIT 1"));

        String eventType;
        if (active == null && quit) {
            // 无当前有效行 + 离职状态：补查最近一条已关链行，区分属性修正与首次同步
            MdmEmpOrgAssignDO lastEnded = mdEmpOrgAssignMapper.selectOne(new LambdaQueryWrapper<MdmEmpOrgAssignDO>()
                    .eq(MdmEmpOrgAssignDO::getEmpId, empId)
                    .isNotNull(MdmEmpOrgAssignDO::getValidTo)
                    .orderByDesc(MdmEmpOrgAssignDO::getValidTo)
                    .last("LIMIT 1"));
            if (lastEnded != null) {
                // 离职后属性修正：不开新任职行（避免误判 REHIRE 与矛盾行），仅发 UPDATE 事件
                log.info("【{}】离职员工属性修正, 不新开任职行, ihrStaffId={}, empId={}, batchNo={}", BIZ, staffId, empId, etlBatchNo);
                eventType = MdmEventConstants.EVENT_TYPE_UPDATE;
                insertEvent(mdEmp, eventType, MdmEventConstants.CHANGE_LEVEL_NORMAL,
                        toSnapshot(beforeEmp, lastEnded), toSnapshot(mdEmp, lastEnded), etlBatchNo, rowHash, dqFlag);
            } else {
                // 首次同步即离职：开一行完整封口的任职行（validFrom=入职日, validTo=离职日）
                MdmEmpOrgAssignDO newAssign =
                        insertAssign(empId, basic, orgRef, positionRef, enrollInDate, probationEndDate, leaveDate, leaveDate);
                eventType = MdmEmpEventConstants.EVENT_TYPE_LEAVE;
                insertEvent(mdEmp, eventType, MdmEventConstants.CHANGE_LEVEL_HIGH,
                        null, toSnapshot(mdEmp, newAssign), etlBatchNo, rowHash, dqFlag);
            }
        } else if (active == null) {
            // 新开任职（首次建档或再入职）
            MdmEmpOrgAssignDO newAssign =
                    insertAssign(empId, basic, orgRef, positionRef, enrollInDate, probationEndDate, leaveDate, null);
            eventType = mdExisted ? MdmEmpEventConstants.EVENT_TYPE_REHIRE : MdmEmpEventConstants.EVENT_TYPE_HIRE;
            insertEvent(mdEmp, eventType, MdmEventConstants.CHANGE_LEVEL_HIGH,
                    toSnapshot(beforeEmp, null), toSnapshot(mdEmp, newAssign), etlBatchNo, rowHash, dqFlag);
        } else if (quit) {
            // 离职关链；离职日期缺失时保留有效行（validTo 语义为 NULL=当前有效）
            Map<String, Object> before = toSnapshot(beforeEmp, active);
            if (leaveDate != null) {
                active.setValidTo(leaveDate);
                active.setAssignStatus(MdmEmpOrgAssignConstants.ASSIGN_STATUS_ENDED);
                mdEmpOrgAssignMapper.updateById(active);
            } else {
                log.info("【{}】离职但无离职日期, 任职行暂不关链, ihrStaffId={}, empId={}", BIZ, staffId, empId);
            }
            eventType = MdmEmpEventConstants.EVENT_TYPE_LEAVE;
            insertEvent(mdEmp, eventType, MdmEventConstants.CHANGE_LEVEL_HIGH,
                    before, toSnapshot(mdEmp, active), etlBatchNo, rowHash, dqFlag);
        } else if (!Objects.equals(active.getOrgCode(), orgCode)
                || !Objects.equals(active.getPositionCode(), positionCode)) {
            // 调岗：以当天为调岗生效日，旧行关链 + 新开行（iHR 无调岗日期字段，SCD2 以批次日为界）
            Map<String, Object> before = toSnapshot(beforeEmp, active);
            LocalDate transferDate = LocalDate.now();
            active.setValidTo(transferDate);
            active.setAssignStatus(MdmEmpOrgAssignConstants.ASSIGN_STATUS_ENDED);
            mdEmpOrgAssignMapper.updateById(active);
            MdmEmpOrgAssignDO newAssign =
                    insertAssign(empId, basic, orgRef, positionRef, transferDate, probationEndDate, leaveDate, null);
            eventType = MdmEmpEventConstants.EVENT_TYPE_TRANSFER;
            insertEvent(mdEmp, eventType, MdmEventConstants.CHANGE_LEVEL_NORMAL, before, toSnapshot(mdEmp, newAssign), etlBatchNo, rowHash, dqFlag);
        } else {
            // 属性更新：刷新当前行的组织/职位名称与内部引用
            Map<String, Object> before = toSnapshot(beforeEmp, active);
            active.setOrgName(orgName);
            active.setPositionName(positionName);
            if (orgRef.deptId() != null) {
                active.setDeptId(orgRef.deptId());
            }
            if (positionRef.positionId() != null) {
                active.setPositionId(positionRef.positionId());
            }
            active.setAssignStatus(deriveAssignStatus(basic.getStaffStatus(), enrollInDate, probationEndDate, leaveDate));
            mdEmpOrgAssignMapper.updateById(active);
            eventType = MdmEventConstants.EVENT_TYPE_UPDATE;
            insertEvent(mdEmp, eventType, MdmEventConstants.CHANGE_LEVEL_NORMAL,
                    before, toSnapshot(mdEmp, active), etlBatchNo, rowHash, dqFlag);
        }
        return eventType;
    }

    /**
     * 新开任职行（validTo 为 NULL 表示当前有效；封口场景显式传入 validTo）
     *
     * @param empId            关联 mdm_emp.id
     * @param basic            iHR 员工基本信息（Converter 复用 departmentName / positionId / positionName）
     * @param orgRef           解析后的组织引用（部门编码 + 部门内部主键）
     * @param positionRef      解析后的职位引用（岗位内部主键 + 职位编码）
     * @param validFrom        任职生效起始日（入职场景=入职日期；调岗场景=调岗生效日）
     * @param probationEndDate 解析后的试用结束日期
     * @param leaveDate        解析后的离职日期
     * @param validTo          任职生效截止日；null 表示当前有效（首次同步已离职场景传离职日形成完整封口行）
     * @return 新开的任职行（主键已回填，供事件 after 快照使用）
     */
    private MdmEmpOrgAssignDO insertAssign(Long empId, IhrStaffBasicInfo basic, OrgReference orgRef,
                                           PositionReference positionRef, LocalDate validFrom,
                                           LocalDate probationEndDate, LocalDate leaveDate, LocalDate validTo) {
        MdmEmpOrgAssignDO assign = mdmEmpConverter.toAssign(basic, empId, orgRef.orgCode(), orgRef.deptId(),
                positionRef.positionId(), positionRef.positionCode(),
                deriveAssignStatus(basic.getStaffStatus(), validFrom, probationEndDate, leaveDate),
                MdmEmpOrgAssignConstants.PRINCIPAL_FLAG_YES, validFrom, validTo);
        mdEmpOrgAssignMapper.insert(assign);
        return assign;
    }

    /**
     * 解析任职组织引用 —— iHR departmentId 优先映射为部门编码
     * （ods_ihr_dept.ihr_dept_id → department_code），再按编码回查部门主档内部主键。
     *
     * <p>映射缺失（部门主数据未同步或 iHR 新增滞后）时回退部门 ID 字符串并打 INFO 提示，
     * 不阻断员工落库；部门主档尚未建立的场景 deptId 为 null，由轮末回填补齐。</p>
     *
     * @param departmentId iHR 部门 ID（Long，可为 null）
     * @param staffId      员工 ID（日志定位用）
     * @return 组织引用（编码回退部门 ID；内部主键可为 null；resolved 表示是否翻译成功）
     */
    private OrgReference resolveOrgReference(Long departmentId, String staffId) {
        String ihrDeptId = MdmEmpUtils.longToStringSafe(departmentId);
        if (!StringUtils.hasText(ihrDeptId)) {
            return new OrgReference(null, null);
        }
        OdsIhrDeptDO odsDept = odsIhrDeptMapper.selectOne(new LambdaQueryWrapper<OdsIhrDeptDO>()
                .eq(OdsIhrDeptDO::getIhrDeptId, ihrDeptId)
                .last("LIMIT 1"));
        if (odsDept != null && StringUtils.hasText(odsDept.getDepartmentCode())) {
            String orgCode = odsDept.getDepartmentCode();
            return new OrgReference(orgCode, selectLatestDeptId(orgCode));
        }
        log.info("【{}】部门编码映射缺失, 回退部门ID, ihrStaffId={}, ihrDeptId={}", BIZ, staffId, ihrDeptId);
        return new OrgReference(ihrDeptId, null);
    }

    /**
     * 按部门编码取部门主档 ID（部门晚到场景返回 null，由轮末回填补齐）。
     *
     * @param orgCode 部门编码
     * @return 部门主档 ID（可为 null）
     */
    private Long selectLatestDeptId(String orgCode) {
        MdmDeptDO dept = mdDeptMapper.selectOne(new LambdaQueryWrapper<MdmDeptDO>()
                .eq(MdmDeptDO::getDeptCode, orgCode)
                .orderByDesc(MdmDeptDO::getId)
                .last("LIMIT 1"));
        return dept == null ? null : dept.getId();
    }

    /**
     * 解析职位引用 —— iHR 岗位 ID 经岗位来源映射定位岗位主档，取内部主键与业务编码。
     *
     * <p>映射缺失（岗位主数据未同步或 iHR 新增滞后）时内部主键留空、编码回退 iHR 岗位 ID 并打 INFO 提示，
     * 不阻断员工落库；该场景计入数据质量异常（停发变更事件并告警），由轮末回填补齐。</p>
     *
     * @param ihrPositionId iHR 岗位 ID（可为 null）
     * @param staffId       员工 ID（日志定位用）
     * @return 职位引用（内部主键可为 null；编码回退 iHR 岗位 ID）
     */
    private PositionReference resolvePositionReference(String ihrPositionId, String staffId) {
        String ihrPosition = MdmUtils.nullIfBlank(ihrPositionId);
        if (!StringUtils.hasText(ihrPosition)) {
            return new PositionReference(null, null);
        }
        MdmPositionSrcRefDO positionRef = mdPositionSrcRefMapper.selectByBusinessKey(
                MdmCommonConstants.SRC_SYS_CODE_IHR, MdmPositionCommonConstants.SRC_ENTITY_TYPE_POSITION, ihrPosition);
        if (positionRef == null) {
            log.info("【{}】iHR 岗位未建立主档映射, 岗位内部主键留空并回退岗位ID, ihrStaffId={}, ihrPositionId={}", BIZ, staffId, ihrPosition);
            return new PositionReference(null, ihrPosition);
        }
        MdmPositionDO position = mdPositionMapper.selectById(positionRef.getPositionId());
        if (position == null || !StringUtils.hasText(position.getPositionCode())) {
            log.info("【{}】岗位主档不存在或职位编码为空, 岗位内部主键留空并回退岗位ID, ihrStaffId={}, ihrPositionId={}", BIZ, staffId, ihrPosition);
            return new PositionReference(null, ihrPosition);
        }
        return new PositionReference(position.getId(), position.getPositionCode());
    }

    /**
     * 数据质检 —— 返回拼接后的异常原因串，空串表示质量正常。
     *
     * <p>离职但无离职日期按正常处理，不作为质量问题项。</p>
     *
     * @param basic       iHR 员工基本信息
     * @param orgRef      解析后的组织引用
     * @param positionRef 解析后的职位引用
     * @return 异常原因串（空串表示正常）
     */
    private String judgeQuality(IhrStaffBasicInfo basic, OrgReference orgRef, PositionReference positionRef) {
        List<String> reasons = new ArrayList<>();
        if (!StringUtils.hasText(basic.getStaffNo())) {
            reasons.add("工号为空");
        }
        if (!StringUtils.hasText(basic.getStaffName())) {
            reasons.add("姓名为空");
        }
        if (!StringUtils.hasText(basic.getIdCardNo())) {
            reasons.add("证件号缺失");
        }
        if (!StringUtils.hasText(basic.getStaffStatus())) {
            reasons.add("源数据缺失");
        } else if (!IhrStaffConstants.STAFF_STATUS_IN_SERVICE.equals(basic.getStaffStatus())
                && !IhrStaffConstants.STAFF_STATUS_QUIT.equals(basic.getStaffStatus())) {
            reasons.add("员工状态非法(" + basic.getStaffStatus() + ")");
        }
        if (IhrStaffConstants.STAFF_STATUS_IN_SERVICE.equals(basic.getStaffStatus())
                && !StringUtils.hasText(basic.getEnrollInDate())) {
            reasons.add("在职无入职日期");
        }
        if (StringUtils.hasText(MdmEmpUtils.longToStringSafe(basic.getDepartmentId())) && orgRef.deptId() == null) {
            reasons.add("部门无法翻译(" + basic.getDepartmentId() + ")");
        }
        if (StringUtils.hasText(basic.getPositionId()) && positionRef.positionId() == null) {
            reasons.add("岗位无法翻译(" + basic.getPositionId() + ")");
        }
        return String.join(DQ_REASON_SEP, reasons);
    }

    /**
     * 写入派生字段（质量标识与质量原因）。
     *
     * @param mdEmp    员工主档 DO
     * @param dqFlag   质量标识（0-正常，1-异常）
     * @param dqReason 异常原因串（正常时置空）
     */
    private void applyDerivedFields(MdmEmpDO mdEmp, int dqFlag, String dqReason) {
        mdEmp.setDqFlag(dqFlag);
        mdEmp.setDqReason(StringUtils.hasText(dqReason) ? dqReason : null);
    }

    /**
     * 写入变更事件（质量异常时停发；幂等键冲突时静默吞掉）
     *
     * <p>eventId = SHA-256(empId:eventType:rowHash)：内容不变的事件重复产生时
     * 幂等去重，真实内容变化（rowHash 变化）则生成新事件。</p>
     *
     * @param mdEmp       员工主档 DO（落库后）
     * @param eventType   事件类型
     * @param changeLevel 变更级别（HIGH / NORMAL）
     * @param before      变更前业务字段快照（新建场景传 null）
     * @param after       变更后业务字段快照
     * @param etlBatchNo  ETL 批次号
     * @param rowHash     行哈希（首发事件幂等键组成部分）
     * @param dqFlag      质量标识（1-停发事件）
     */
    private void insertEvent(MdmEmpDO mdEmp, String eventType, String changeLevel,
                             Map<String, Object> before, Map<String, Object> after,
                             String etlBatchNo, String rowHash, int dqFlag) {
        if (dqFlag == MdmEmpCommonConstants.DQ_FLAG_ABNORMAL) {
            log.info("【{}】数据质量异常, 停发变更事件, empId={}, eventType={}, batchNo={}",
                    BIZ, mdEmp.getId(), eventType, etlBatchNo);
            return;
        }
        persistEvent(mdEmp.getId(), mdEmp.getEmpNo(), loadStaffIdByEmpId(mdEmp.getId()), eventType, changeLevel,
                before, after, false, etlBatchNo, rowHash);
    }

    /**
     * 事件落库（幂等键冲突时静默吞掉）。
     *
     * <p>payload 结构：{@code {"meta":{...},"before":{...},"after":{...}}}，
     * 与部门域保持一致，记录变更前后业务快照。</p>
     *
     * @param empId       员工主档 ID
     * @param empNo       工号
     * @param ihrStaffId  iHR 员工 ID
     * @param eventType   事件类型
     * @param changeLevel 变更级别
     * @param before      变更前业务字段快照（新建场景为 null）
     * @param after       变更后业务字段快照
     * @param reissue     是否质量恢复补发
     * @param etlBatchNo  ETL 批次号
     * @param idBasis     幂等键依据（首发用 rowHash，补发用 etlBatchNo）
     */
    private void persistEvent(Long empId, String empNo, String ihrStaffId, String eventType, String changeLevel,
                              Map<String, Object> before, Map<String, Object> after, boolean reissue,
                              String etlBatchNo, String idBasis) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("empId", empId);
        meta.put("ihrStaffId", ihrStaffId);
        meta.put("etlBatchNo", etlBatchNo);
        meta.put("reissue", reissue);

        Map<String, Object> payloadMap = new LinkedHashMap<>();
        payloadMap.put("meta", meta);
        payloadMap.put("before", before);
        payloadMap.put("after", after);

        String payload;
        try {
            payload = MAPPER.writeValueAsString(payloadMap);
        } catch (Exception e) {
            log.error("【{}】事件 payload 序列化失败, empId={}, eventType={}", BIZ, empId, eventType, e);
            throw new BizException(ResultCode.SYSTEM_ERROR, "事件 payload 序列化失败");
        }

        String eventId = MdmUtils.sha256Hex(empId + ":" + eventType + ":" + idBasis);
        MdmEmpEventDO event = new MdmEmpEventDO();
        event.setId(IdWorker.getId());
        event.setEventId(eventId);
        event.setEventType(eventType);
        event.setChangeLevel(changeLevel);
        event.setEmpId(empId);
        event.setEmpNo(empNo);
        event.setPayload(payload);
        event.setEtlBatchNo(etlBatchNo);
        event.setStatus(MdmEventConstants.EVENT_STATUS_NEW);
        int rows = sysEventMapper.insertIgnore(event);
        if (rows == 0) {
            log.info("【{}】事件已存在, 幂等跳过, empId={}, eventType={}, eventId={}", BIZ, empId, eventType, eventId);
        }
    }

    /**
     * 构造事件 payload 的业务字段快照（before / after 共用同一字段集与顺序）
     *
     * <p>仅保留业务字段，剔除 id / created_at / updated_at / is_deleted / dq_flag / dq_reason；
     * 任职行不存在时任职字段全部写 null，保证 before / after 结构一致。</p>
     *
     * @param mdEmp  员工主档 DO（为 null 时返回 null，表示新建场景无变更前快照）
     * @param assign 任职行 DO（可为 null）
     * @return 有序业务字段快照
     */
    private Map<String, Object> toSnapshot(MdmEmpDO mdEmp, MdmEmpOrgAssignDO assign) {
        if (mdEmp == null) {
            return null;
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("empNo", mdEmp.getEmpNo());
        snapshot.put("empName", mdEmp.getEmpName());
        snapshot.put("gender", mdEmp.getGender());
        snapshot.put("birthday", dateToString(mdEmp.getBirthday()));
        snapshot.put("mobile", mdEmp.getMobile());
        snapshot.put("personalEmail", mdEmp.getPersonalEmail());
        snapshot.put("workEmail", mdEmp.getWorkEmail());
        snapshot.put("education", mdEmp.getEducation());
        snapshot.put("idCardType", mdEmp.getIdCardType());
        snapshot.put("idCard", mdEmp.getIdCard());
        snapshot.put("firstHireDate", dateToString(mdEmp.getFirstHireDate()));
        snapshot.put("probationEndDate", dateToString(mdEmp.getProbationEndDate()));
        snapshot.put("leaveDate", dateToString(mdEmp.getLeaveDate()));
        snapshot.put("englishName", mdEmp.getEnglishName());
        snapshot.put("directLeaderNo", mdEmp.getDirectLeaderNo());
        snapshot.put("orgCode", assign == null ? null : assign.getOrgCode());
        snapshot.put("orgName", assign == null ? null : assign.getOrgName());
        snapshot.put("deptId", assign == null ? null : assign.getDeptId());
        snapshot.put("positionCode", assign == null ? null : assign.getPositionCode());
        snapshot.put("positionName", assign == null ? null : assign.getPositionName());
        snapshot.put("positionId", assign == null ? null : assign.getPositionId());
        snapshot.put("assignStatus", assign == null ? null : assign.getAssignStatus());
        snapshot.put("principalFlag", assign == null ? null : assign.getPrincipalFlag());
        snapshot.put("validFrom", assign == null ? null : dateToString(assign.getValidFrom()));
        snapshot.put("validTo", assign == null ? null : dateToString(assign.getValidTo()));
        return snapshot;
    }

    /**
     * LocalDate → 字符串（null 安全）
     *
     * @param value 日期
     * @return ISO 日期字符串；入参为 null 时返回 null
     */
    private String dateToString(LocalDate value) {
        return value == null ? null : value.toString();
    }

    /**
     * 质量恢复补发事件 —— 首发事件（无历史事件）按在职/离职取 HIRE / LEAVE + HIGH，
     * 否则按 UPDATE + NORMAL；幂等键依据用批次号，保证同一批次重复执行结果一致。
     *
     * @param blockedBefore 复算前停发员工主键列表
     * @param blockedAfter  复算后停发员工主键列表
     * @param etlBatchNo    ETL 批次号（补发事件幂等键组成部分）
     * @return 实际补发事件数
     */
    private int reissueRestoredEvents(List<Long> blockedBefore, List<Long> blockedAfter, String etlBatchNo) {
        if (blockedBefore.isEmpty()) {
            return 0;
        }
        Set<Long> stillBlocked = new HashSet<>(blockedAfter);
        int reissued = 0;
        for (Long empId : blockedBefore) {
            if (stillBlocked.contains(empId)) {
                continue;
            }
            MdmEmpDO mdEmp = mdEmpMapper.selectById(empId);
            String staffId = loadStaffIdByEmpId(empId);
            MdmEmpOrgAssignDO latest = selectLatestAssign(empId);
            if (mdEmp == null || !StringUtils.hasText(staffId) || latest == null) {
                log.info("【{}】质量恢复员工缺少主档/来源映射/任职行, 跳过补发事件, empId={}, ihrStaffId={}",
                        BIZ, empId, staffId);
                continue;
            }
            boolean quit = mdEmp.getLeaveDate() != null;
            boolean firstPublish = sysEventMapper.countByEmpId(empId) == 0;
            String eventType;
            String changeLevel;
            if (firstPublish) {
                eventType = quit ? MdmEmpEventConstants.EVENT_TYPE_LEAVE : MdmEmpEventConstants.EVENT_TYPE_HIRE;
                changeLevel = MdmEventConstants.CHANGE_LEVEL_HIGH;
            } else {
                eventType = MdmEventConstants.EVENT_TYPE_UPDATE;
                changeLevel = MdmEventConstants.CHANGE_LEVEL_NORMAL;
            }
            // 质量恢复补发：数据已修正且无变更差异，before / after 取同一份最新快照
            Map<String, Object> snapshot = toSnapshot(mdEmp, latest);
            persistEvent(empId, mdEmp.getEmpNo(), staffId, eventType, changeLevel,
                    snapshot, snapshot, true, etlBatchNo, etlBatchNo);
            reissued++;
            log.info("【{}】质量恢复补发事件, empId={}, ihrStaffId={}, eventType={}, batchNo={}",
                    BIZ, empId, staffId, eventType, etlBatchNo);
        }
        return reissued;
    }

    /**
     * 按员工主档 ID 反查 iHR 员工标识。
     *
     * @param empId 员工主档 ID
     * @return iHR 员工标识（无映射时为 null）
     */
    private String loadStaffIdByEmpId(Long empId) {
        MdmEmpSrcRefDO srcRef = mdEmpSrcRefMapper.selectOne(new LambdaQueryWrapper<MdmEmpSrcRefDO>()
                .eq(MdmEmpSrcRefDO::getEmpId, empId)
                .eq(MdmEmpSrcRefDO::getSrcSysCode, MdmCommonConstants.SRC_SYS_CODE_IHR)
                .eq(MdmEmpSrcRefDO::getSrcEntityType, SRC_ENTITY_TYPE_STAFF)
                .last("LIMIT 1"));
        return srcRef == null ? null : srcRef.getSrcEntityId();
    }

    /**
     * 查询员工当前有效/最近一条任职行。
     *
     * @param empId 员工主档 ID
     * @return 任职行（无任职记录时为 null）
     */
    private MdmEmpOrgAssignDO selectLatestAssign(Long empId) {
        return mdEmpOrgAssignMapper.selectOne(new LambdaQueryWrapper<MdmEmpOrgAssignDO>()
                .eq(MdmEmpOrgAssignDO::getEmpId, empId)
                .orderByDesc(MdmEmpOrgAssignDO::getValidFrom)
                .orderByDesc(MdmEmpOrgAssignDO::getId)
                .last("LIMIT 1"));
    }

    /**
     * 构造停发事件样例（每条含主数据 ID、iHR 源侧标识、工号 / 姓名与原因，
     * 最多 {@link MdmEmpCommonConstants#DQ_SAMPLE_LIMIT} 条；排除 2024-01-31 前离职人员）
     *
     * <p>空值统一显示为「空」，避免出现裸 null 无法定位记录。</p>
     *
     * @return 样例串；无停发员工时返回空串
     */
    private String buildBlockedSample() {
        List<MdmEmpDO> samples = mdEmpMapper.selectAlertableBlocked(MdmEmpCommonConstants.DQ_FLAG_ABNORMAL,
                MdmEmpCommonConstants.DQ_ALERT_EXEMPT_QUIT_BEFORE, MdmEmpCommonConstants.DQ_SAMPLE_LIMIT);
        if (samples.isEmpty()) {
            return "";
        }
        return samples.stream()
                .map(emp -> "empId=" + emp.getId()
                        + ", ihrStaffId=" + blankToEmpty(loadStaffIdByEmpId(emp.getId()))
                        + ", 工号=" + blankToEmpty(emp.getEmpNo())
                        + ", 姓名=" + blankToEmpty(emp.getEmpName())
                        + ", 原因=" + blankToEmpty(emp.getDqReason()))
                .collect(Collectors.joining("; "));
    }

    /**
     * 空值占位（告警文案用）
     *
     * @param value 原始值
     * @return 非空原值，空值返回「空」
     */
    private static String blankToEmpty(String value) {
        return StringUtils.hasText(value) ? value : "空";
    }

    /**
     * 构造行哈希 —— SHA-256(工号|姓名|手机号|个人邮箱|工作邮箱|性别|生日|学历|证件类型|
     * 部门|职位|状态|入职|离职|英文名|直属领导)
     *
     * <p>覆盖「人属性 + 任职 + 状态 + 证件」的关键字段集合，任一变化即视为行变更；
     * null 统一按空串参与拼接，保证哈希稳定。</p>
     */
    private String buildRowHash(IhrStaffBasicInfo basic) {
        String joined = String.join(FIELD_SEP,
                MdmUtils.nullToEmpty(basic.getStaffNo()),
                MdmUtils.nullToEmpty(basic.getStaffName()),
                MdmUtils.nullToEmpty(basic.getMobileNo()),
                MdmUtils.nullToEmpty(basic.getEmail()),
                MdmUtils.nullToEmpty(basic.getWorkEmail()),
                MdmUtils.nullToEmpty(basic.getSex()),
                MdmUtils.nullToEmpty(basic.getBirthday()),
                MdmUtils.nullToEmpty(basic.getHighestEducation()),
                MdmUtils.nullToEmpty(basic.getIdCardType()),
                basic.getDepartmentId() == null ? "" : String.valueOf(basic.getDepartmentId()),
                MdmUtils.nullToEmpty(basic.getPositionId()),
                MdmUtils.nullToEmpty(basic.getStaffStatus()),
                MdmUtils.nullToEmpty(basic.getEnrollInDate()),
                MdmUtils.nullToEmpty(basic.getLeaveDate()),
                MdmUtils.nullToEmpty(basic.getEnglishName()),
                MdmUtils.nullToEmpty(basic.getDirectLeaderNo()));
        return MdmUtils.sha256Hex(joined);
    }

    /**
     * 派生任职状态（MDM 域专有业务规则，保留 Service 内部）
     *
     * <p>规则（按当天判断）：已过离职日期 → ENDED；入职日期晚于当天 →
     * PENDING_ONBOARD；当天不晚于试用结束日期 → PROBATION；否则 ACTIVE。</p>
     */
    private String deriveAssignStatus(String staffStatus, LocalDate enrollInDate,
                                      LocalDate probationEndDate, LocalDate leaveDate) {
        LocalDate today = LocalDate.now();
        if (IhrStaffConstants.STAFF_STATUS_QUIT.equals(staffStatus)
                && leaveDate != null && leaveDate.isBefore(today)) {
            return MdmEmpOrgAssignConstants.ASSIGN_STATUS_ENDED;
        }
        if (enrollInDate != null && enrollInDate.isAfter(today)) {
            return MdmEmpOrgAssignConstants.ASSIGN_STATUS_PENDING_ONBOARD;
        }
        if (probationEndDate != null && !today.isAfter(probationEndDate)) {
            return MdmEmpOrgAssignConstants.ASSIGN_STATUS_PROBATION;
        }
        return MdmEmpOrgAssignConstants.ASSIGN_STATUS_ACTIVE;
    }

    /**
     * 组织引用（部门编码 + 部门内部主键）
     *
     * @param orgCode 部门编码（翻译失败时回退部门 ID 字符串）
     * @param deptId  部门主档 ID（部门主数据未建立时为 null，由轮末回填补齐）
     */
    private record OrgReference(String orgCode, Long deptId) {
    }

    /**
     * 职位引用（岗位内部主键 + 职位编码）
     *
     * @param positionId   岗位主档 ID（翻译失败时为 null，由轮末回填补齐）
     * @param positionCode 职位编码（mdm_position.position_code；翻译失败时回退 iHR 岗位 ID）
     */
    private record PositionReference(Long positionId, String positionCode) {
    }
}
