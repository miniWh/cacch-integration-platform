package com.cacch.integration.service.mdm.convert;

import com.cacch.integration.common.utils.mdm.MdmUtils;
import com.cacch.integration.common.utils.mdm.MdmEmpUtils;
import com.cacch.integration.entity.mdm.MdmEmpDO;
import com.cacch.integration.entity.mdm.MdmEmpOrgAssignDO;
import com.cacch.integration.entity.mdm.OdsIhrEmpDO;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffBasicInfo;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.NullValuePropertyMappingStrategy;

import java.time.LocalDate;

/**
 * 人员主数据（MDM）域 MapStruct 转换器
 *
 * @author hongfu_zhou@cacch.com
 */
@Mapper(componentModel = "spring")
public interface MdmEmpConverter {

    // ==================== null / 空串 安全辅助方法（接口 default，生成代码直接调用） ====================

    /**
     * Long departmentId → String（iHR 返回 Long，ODS 与任职表存字符串形式）
     */
    default String toOrgCode(Long departmentId) {
        return MdmEmpUtils.longToStringSafe(departmentId);
    }

    /**
     * String → LocalDate（iHR yyyy-MM-dd 格式；兼容带时分秒）
     *
     * <p>解析失败按 null 处理并打 WARN（单字段脏数据不阻断整条落库）。</p>
     */
    default LocalDate toLocalDate(String dateStr, String staffId, String fieldName) {
        return MdmEmpUtils.parseDate(dateStr, staffId, fieldName);
    }

    /**
     * String → null 安全（空串视为 NULL，防止数据库存储 '' 污染）
     */
    default String nullIfBlank(String value) {
        return MdmUtils.nullIfBlank(value);
    }

    /**
     * 复制员工主档（事件 payload 的 before 快照使用，避免后续字段更新污染旧值）
     *
     * @param source 原主档 DO
     * @return 主档副本；入参为 null 时返回 null
     */
    MdmEmpDO copyOf(MdmEmpDO source);

    // ==================== ODS 规范化 ====================

    /**
     * 构造 OdsIhrEmpDO（含额外业务参数：rowHash / verNo / dqFlag / id）
     *
     * @param basic   iHR 员工基本信息 DTO
     * @param odsId   雪花主键（由 Service 预生成）
     * @param rowHash 行变更检测哈希
     * @param verNo   数据版本号（首次 1，变更递增）
     * @param dqFlag  数据质量标记（0-正常 1-存在质量问题）
     * @return 已填充字段的规范化 DO
     */
    @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    @Mapping(target = "id", source = "odsId")
    @Mapping(target = "ihrStaffId", source = "basic.staffId")
    @Mapping(target = "ihrStaffNo", expression = "java(nullIfBlank(basic.getStaffNo()))")
    @Mapping(target = "ihrStaffName", expression = "java(nullIfBlank(basic.getStaffName()))")
    @Mapping(target = "ihrMobile", expression = "java(nullIfBlank(basic.getMobileNo()))")
    @Mapping(target = "ihrEmail", expression = "java(nullIfBlank(basic.getEmail()))")
    @Mapping(target = "ihrWorkEmail", expression = "java(nullIfBlank(basic.getWorkEmail()))")
    @Mapping(target = "ihrIdCardType", expression = "java(nullIfBlank(basic.getIdCardType()))")
    @Mapping(target = "ihrIdCard", expression = "java(nullIfBlank(basic.getIdCardNo()))")
    @Mapping(target = "ihrDeptId", expression = "java(toOrgCode(basic.getDepartmentId()))")
    @Mapping(target = "ihrDeptName", expression = "java(nullIfBlank(basic.getDepartmentName()))")
    @Mapping(target = "ihrPositionId", expression = "java(nullIfBlank(basic.getPositionId()))")
    @Mapping(target = "ihrPositionName", expression = "java(nullIfBlank(basic.getPositionName()))")
    @Mapping(target = "ihrStatus", expression = "java(nullIfBlank(basic.getStaffStatus()))")
    @Mapping(target = "ihrGender", expression = "java(nullIfBlank(basic.getSex()))")
    @Mapping(target = "ihrEducation", expression = "java(nullIfBlank(basic.getHighestEducation()))")
    @Mapping(target = "ihrBirthday", expression = "java(toLocalDate(basic.getBirthday(), basic.getStaffId(), \"birthday\"))")
    @Mapping(target = "ihrHireDate", expression = "java(toLocalDate(basic.getEnrollInDate(), basic.getStaffId(), \"enrollInDate\"))")
    @Mapping(target = "ihrLeaveDate", expression = "java(toLocalDate(basic.getLeaveDate(), basic.getStaffId(), \"leaveDate\"))")
    @Mapping(target = "ihrProbationEndDate", expression = "java(toLocalDate(basic.getProbationEndDate(), basic.getStaffId(), \"probationEndDate\"))")
    @Mapping(target = "ihrEnglishName", expression = "java(nullIfBlank(basic.getEnglishName()))")
    @Mapping(target = "ihrDirectLeaderNo", expression = "java(nullIfBlank(basic.getDirectLeaderNo()))")
    @Mapping(target = "rowHash", source = "rowHash")
    @Mapping(target = "verNo", source = "verNo")
    @Mapping(target = "dqFlag", source = "dqFlag")
    OdsIhrEmpDO toOds(IhrStaffBasicInfo basic, Long odsId, String rowHash, int verNo, int dqFlag);

    // ==================== MDM_EMP 主档 ====================

    /**
     * 构造 MdmEmpDO（首次建档时调用；id 由 MyBatis-Plus ASSIGN_ID 自动填充）
     *
     * @param basic         iHR 员工基本信息 DTO
     * @param firstHireDate 首次入职日期（Service 解析好传入）
     */
    @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    @Mapping(target = "firstHireDate", source = "firstHireDate")
    @Mapping(target = "empNo", expression = "java(nullIfBlank(basic.getStaffNo()))")
    @Mapping(target = "empName", expression = "java(nullIfBlank(basic.getStaffName()))")
    @Mapping(target = "gender", expression = "java(nullIfBlank(basic.getSex()))")
    @Mapping(target = "birthday", expression = "java(toLocalDate(basic.getBirthday(), basic.getStaffId(), \"birthday\"))")
    @Mapping(target = "mobile", expression = "java(nullIfBlank(basic.getMobileNo()))")
    @Mapping(target = "personalEmail", expression = "java(nullIfBlank(basic.getEmail()))")
    @Mapping(target = "workEmail", expression = "java(nullIfBlank(basic.getWorkEmail()))")
    @Mapping(target = "education", expression = "java(nullIfBlank(basic.getHighestEducation()))")
    @Mapping(target = "idCardType", expression = "java(nullIfBlank(basic.getIdCardType()))")
    @Mapping(target = "idCard", expression = "java(nullIfBlank(basic.getIdCardNo()))")
    @Mapping(target = "probationEndDate", expression = "java(toLocalDate(basic.getProbationEndDate(), basic.getStaffId(), \"probationEndDate\"))")
    @Mapping(target = "leaveDate", expression = "java(toLocalDate(basic.getLeaveDate(), basic.getStaffId(), \"leaveDate\"))")
    @Mapping(target = "englishName", expression = "java(nullIfBlank(basic.getEnglishName()))")
    @Mapping(target = "directLeaderNo", expression = "java(nullIfBlank(basic.getDirectLeaderNo()))")
    MdmEmpDO toNewMdEmp(IhrStaffBasicInfo basic, LocalDate firstHireDate);

    /**
     * 更新 MdmEmpDO 基础人属性（已有主档增量覆盖）
     *
     * @param basic  iHR 员工基本信息 DTO
     * @param target 已预填业务主键的 MdmEmpDO
     */
    @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    @Mapping(target = "empNo", expression = "java(nullIfBlank(basic.getStaffNo()))")
    @Mapping(target = "empName", expression = "java(nullIfBlank(basic.getStaffName()))")
    @Mapping(target = "gender", expression = "java(nullIfBlank(basic.getSex()))")
    @Mapping(target = "birthday", expression = "java(toLocalDate(basic.getBirthday(), basic.getStaffId(), \"birthday\"))")
    @Mapping(target = "mobile", expression = "java(nullIfBlank(basic.getMobileNo()))")
    @Mapping(target = "personalEmail", expression = "java(nullIfBlank(basic.getEmail()))")
    @Mapping(target = "workEmail", expression = "java(nullIfBlank(basic.getWorkEmail()))")
    @Mapping(target = "education", expression = "java(nullIfBlank(basic.getHighestEducation()))")
    @Mapping(target = "idCardType", expression = "java(nullIfBlank(basic.getIdCardType()))")
    @Mapping(target = "idCard", expression = "java(nullIfBlank(basic.getIdCardNo()))")
    @Mapping(target = "probationEndDate", expression = "java(toLocalDate(basic.getProbationEndDate(), basic.getStaffId(), \"probationEndDate\"))")
    @Mapping(target = "leaveDate", expression = "java(toLocalDate(basic.getLeaveDate(), basic.getStaffId(), \"leaveDate\"))")
    @Mapping(target = "englishName", expression = "java(nullIfBlank(basic.getEnglishName()))")
    @Mapping(target = "directLeaderNo", expression = "java(nullIfBlank(basic.getDirectLeaderNo()))")
    void updateBasicInfo(IhrStaffBasicInfo basic, @MappingTarget MdmEmpDO target);

    // ==================== MDM_EMP_ORG_ASSIGN 任职 ====================

    /**
     * 构造 MdmEmpOrgAssignDO（empId / orgCode / assignStatus / principalFlag / validFrom / validTo
     * 由调用方显式传入；orgCode 为解析后的部门编码，映射缺失时由调用方回退）
     *
     * @param basic         iHR 员工基本信息 DTO（departmentName / positionId / positionName 复用）
     * @param empId         关联 mdm_emp.id
     * @param orgCode       组织编码（ods_ihr_dept 映射出的部门编码；映射缺失时为部门 ID 字符串）
     * @param deptId        部门内部主键（翻译失败为 null）
     * @param positionId    岗位内部主键（翻译失败为 null）
     * @param positionCode  职位编码（mdm_position.position_code；翻译失败回退 iHR 岗位ID）
     * @param assignStatus  任职状态常量
     * @param principalFlag 主任职标记
     * @param validFrom     生效起始日
     * @param validTo       生效截止日（NULL 表示当前有效）
     * @return 已填充字段的任职 DO
     */
    @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    @Mapping(target = "empId", source = "empId")
    @Mapping(target = "orgCode", source = "orgCode")
    @Mapping(target = "deptId", source = "deptId")
    @Mapping(target = "positionId", source = "positionId")
    @Mapping(target = "orgName", expression = "java(nullIfBlank(basic.getDepartmentName()))")
    @Mapping(target = "positionCode", source = "positionCode")
    @Mapping(target = "positionName", expression = "java(nullIfBlank(basic.getPositionName()))")
    @Mapping(target = "assignStatus", source = "assignStatus")
    @Mapping(target = "principalFlag", source = "principalFlag")
    @Mapping(target = "validFrom", source = "validFrom")
    @Mapping(target = "validTo", source = "validTo")
    MdmEmpOrgAssignDO toAssign(IhrStaffBasicInfo basic, Long empId, String orgCode, Long deptId, Long positionId,
                               String positionCode, String assignStatus, String principalFlag,
                               LocalDate validFrom, LocalDate validTo);
}
