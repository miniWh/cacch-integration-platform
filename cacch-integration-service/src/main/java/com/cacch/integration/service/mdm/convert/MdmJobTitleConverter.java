package com.cacch.integration.service.mdm.convert;

import com.cacch.integration.common.constant.mdm.MdmJobTitleCommonConstants;
import com.cacch.integration.common.utils.mdm.MdmUtils;
import com.cacch.integration.entity.mdm.MdmJobTitleDO;
import com.cacch.integration.entity.mdm.OdsIhrJobTitleDO;
import com.cacch.integration.integration.ihr.client.dto.IhrJobTitle;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.NullValuePropertyMappingStrategy;

/**
 * 职务主数据（MDM）域 MapStruct 转换器
 *
 * @author hongfu_zhou@cacch.com
 */
@Mapper(componentModel = "spring")
public interface MdmJobTitleConverter {

    // ==================== null / 空串 安全辅助方法（接口 default，生成代码直接调用） ====================

    /**
     * String → null 安全（空串视为 NULL，防止数据库存储 '' 污染）
     *
     * @param value 原值（可为空串）
     * @return 空串或纯空白返回 null；否则返回原值
     */
    default String nullIfBlank(String value) {
        return MdmUtils.nullIfBlank(value);
    }

    /**
     * Long（iHR createdDate / updateDate 毫秒时间戳）→ String（ODS 字段；null 透传）
     *
     * @param value 毫秒时间戳
     * @return 字符串形式；null 时返回 null
     */
    default String toStr(Long value) {
        return value == null ? null : String.valueOf(value);
    }

    // ==================== ODS 规范化 ====================

    /**
     * 构造 OdsIhrJobTitleDO（含额外业务参数：id / rowHash / verNo）
     *
     * <p>ODS 职责：完整源系统快照；positonGradeList 不落 ODS，原文仅保留在贴源层 raw_json。</p>
     *
     * @param jobTitle iHR 职务实体 DTO
     * @param odsId    雪花主键（由 Service 预生成）
     * @param rowHash  行变更检测哈希（基于 ODS 侧字段构造）
     * @param verNo    数据版本号（首次 1，变更递增）
     * @return 已填充字段的规范化 DO
     */
    @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    @Mapping(target = "id", source = "odsId")
    @Mapping(target = "ihrJobTitleUuid", source = "jobTitle.id")
    @Mapping(target = "companyId", expression = "java(nullIfBlank(jobTitle.getCompanyId()))")
    @Mapping(target = "jobTitleName", expression = "java(nullIfBlank(jobTitle.getJobTitleName()))")
    @Mapping(target = "abbreviation", expression = "java(nullIfBlank(jobTitle.getAbbreviation()))")
    @Mapping(target = "jobTitleCode", expression = "java(nullIfBlank(jobTitle.getJobTitleCode()))")
    @Mapping(target = "jobCategoryId", expression = "java(nullIfBlank(jobTitle.getJobCategoryId()))")
    @Mapping(target = "jobCategoryName", expression = "java(nullIfBlank(jobTitle.getJobCategoryName()))")
    @Mapping(target = "jobCategoryCode", expression = "java(nullIfBlank(jobTitle.getJobCategoryCode()))")
    @Mapping(target = "maxPositionGradeId", expression = "java(nullIfBlank(jobTitle.getMaxPositionGradeId()))")
    @Mapping(target = "maxPositionGradeName", expression = "java(nullIfBlank(jobTitle.getMaxPositionGradeName()))")
    @Mapping(target = "minPositionGradeId", expression = "java(nullIfBlank(jobTitle.getMinPositionGradeId()))")
    @Mapping(target = "minPositionGradeName", expression = "java(nullIfBlank(jobTitle.getMinPositionGradeName()))")
    @Mapping(target = "effectiveDate", expression = "java(nullIfBlank(jobTitle.getEffectiveDate()))")
    @Mapping(target = "positionSalaryGrade", expression = "java(nullIfBlank(jobTitle.getPositionSalaryGrade()))")
    @Mapping(target = "description", expression = "java(nullIfBlank(jobTitle.getDescription()))")
    @Mapping(target = "createdDate", expression = "java(toStr(jobTitle.getCreatedDate()))")
    @Mapping(target = "updateDate", expression = "java(toStr(jobTitle.getUpdateDate()))")
    @Mapping(target = "rowHash", source = "rowHash")
    @Mapping(target = "verNo", source = "verNo")
    OdsIhrJobTitleDO toOds(IhrJobTitle jobTitle, Long odsId, String rowHash, int verNo);

    // ==================== MDM_JOB_TITLE 主档 ====================

    /**
     * 构造 MdmJobTitleDO（首次建档时调用）
     *
     * <p>id 显式忽略（防止 MapStruct 同名隐式映射把 iHR 职务 uuid 填入主键），
     * insert 时保持 null 由 MyBatis-Plus ASSIGN_ID 生成雪花主键；新建即启用。</p>
     *
     * @param jobTitle   iHR 职务实体 DTO
     * @param srcSysCode 首次建档来源系统（如 IHR）
     * @return 已填充字段的主档 DO
     */
    @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "srcSysCode", source = "srcSysCode")
    @Mapping(target = "jobTitleName", expression = "java(nullIfBlank(jobTitle.getJobTitleName()))")
    @Mapping(target = "abbreviation", expression = "java(nullIfBlank(jobTitle.getAbbreviation()))")
    @Mapping(target = "jobTitleCode", expression = "java(nullIfBlank(jobTitle.getJobTitleCode()))")
    @Mapping(target = "jobCategoryId", expression = "java(nullIfBlank(jobTitle.getJobCategoryId()))")
    @Mapping(target = "jobCategoryName", expression = "java(nullIfBlank(jobTitle.getJobCategoryName()))")
    @Mapping(target = "jobCategoryCode", expression = "java(nullIfBlank(jobTitle.getJobCategoryCode()))")
    @Mapping(target = "maxPositionGradeId", expression = "java(nullIfBlank(jobTitle.getMaxPositionGradeId()))")
    @Mapping(target = "maxPositionGradeName", expression = "java(nullIfBlank(jobTitle.getMaxPositionGradeName()))")
    @Mapping(target = "minPositionGradeId", expression = "java(nullIfBlank(jobTitle.getMinPositionGradeId()))")
    @Mapping(target = "minPositionGradeName", expression = "java(nullIfBlank(jobTitle.getMinPositionGradeName()))")
    @Mapping(target = "effectiveDate", expression = "java(nullIfBlank(jobTitle.getEffectiveDate()))")
    @Mapping(target = "positionSalaryGrade", expression = "java(nullIfBlank(jobTitle.getPositionSalaryGrade()))")
    @Mapping(target = "description", expression = "java(nullIfBlank(jobTitle.getDescription()))")
    @Mapping(target = "jobTitleState", constant = MdmJobTitleCommonConstants.JOB_TITLE_STATUS_ENABLE)
    MdmJobTitleDO toNewMdJobTitle(IhrJobTitle jobTitle, String srcSysCode);

    /**
     * 更新 MdmJobTitleDO 可变属性（已有主档增量覆盖；srcSysCode / id 均保留不映射）
     *
     * <p>id 显式忽略：防止 MapStruct 同名隐式映射覆写已有主键，导致 updateById 指向错误行；
     * jobTitleState 一并置为 ENABLE —— 职务重新出现在 iHR 全量结果中即视为恢复启用。</p>
     *
     * @param jobTitle iHR 职务实体 DTO
     * @param target   已按 src_ref 定位的 MdmJobTitleDO（含真实主键）
     */
    @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "jobTitleName", expression = "java(nullIfBlank(jobTitle.getJobTitleName()))")
    @Mapping(target = "abbreviation", expression = "java(nullIfBlank(jobTitle.getAbbreviation()))")
    @Mapping(target = "jobTitleCode", expression = "java(nullIfBlank(jobTitle.getJobTitleCode()))")
    @Mapping(target = "jobCategoryId", expression = "java(nullIfBlank(jobTitle.getJobCategoryId()))")
    @Mapping(target = "jobCategoryName", expression = "java(nullIfBlank(jobTitle.getJobCategoryName()))")
    @Mapping(target = "jobCategoryCode", expression = "java(nullIfBlank(jobTitle.getJobCategoryCode()))")
    @Mapping(target = "maxPositionGradeId", expression = "java(nullIfBlank(jobTitle.getMaxPositionGradeId()))")
    @Mapping(target = "maxPositionGradeName", expression = "java(nullIfBlank(jobTitle.getMaxPositionGradeName()))")
    @Mapping(target = "minPositionGradeId", expression = "java(nullIfBlank(jobTitle.getMinPositionGradeId()))")
    @Mapping(target = "minPositionGradeName", expression = "java(nullIfBlank(jobTitle.getMinPositionGradeName()))")
    @Mapping(target = "effectiveDate", expression = "java(nullIfBlank(jobTitle.getEffectiveDate()))")
    @Mapping(target = "positionSalaryGrade", expression = "java(nullIfBlank(jobTitle.getPositionSalaryGrade()))")
    @Mapping(target = "description", expression = "java(nullIfBlank(jobTitle.getDescription()))")
    @Mapping(target = "jobTitleState", constant = MdmJobTitleCommonConstants.JOB_TITLE_STATUS_ENABLE)
    void updateBasicInfo(IhrJobTitle jobTitle, @MappingTarget MdmJobTitleDO target);
}
