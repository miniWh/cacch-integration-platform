package com.cacch.integration.service.mdm.convert;

import com.cacch.integration.common.constant.mdm.MdmPositionGradeCommonConstants;
import com.cacch.integration.common.utils.mdm.MdmUtils;
import com.cacch.integration.entity.mdm.MdmPositionGradeDO;
import com.cacch.integration.entity.mdm.OdsIhrPositionGradeDO;
import com.cacch.integration.integration.ihr.client.dto.IhrPositionGrade;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.NullValuePropertyMappingStrategy;

/**
 * 职级主数据（MDM）域 MapStruct 转换器
 *
 * @author hongfu_zhou@cacch.com
 */
@Mapper(componentModel = "spring")
public interface MdmPositionGradeConverter {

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
     * Long（iHR createdDate 毫秒时间戳）→ String（ODS createdDate 字段；null 透传）
     *
     * @param value 毫秒时间戳
     * @return 字符串形式；null 时返回 null
     */
    default String toStr(Long value) {
        return value == null ? null : String.valueOf(value);
    }

    /**
     * 数据质量标记：职级名称或职级级别缺失记为 1（存在质量问题）
     *
     * @param gradeName 职级名称（可空）
     * @param gradeNum  职级级别（可空）
     * @return 0-正常 / 1-存在质量问题
     */
    default Integer toDqFlag(String gradeName, Integer gradeNum) {
        return MdmUtils.nullIfBlank(gradeName) == null || gradeNum == null ? 1 : 0;
    }

    // ==================== ODS 规范化 ====================

    /**
     * 构造 OdsIhrPositionGradeDO（含额外业务参数：id / rowHash / verNo / dqFlag）
     *
     * <p>ODS 职责：完整源系统快照，jobCategoryId / jobCategoryName 虽已被 iHR 废弃仍保留留底。</p>
     *
     * @param grade   iHR 职级实体 DTO
     * @param odsId   雪花主键（由 Service 预生成）
     * @param rowHash 行变更检测哈希（基于 ODS 侧字段构造）
     * @param verNo   数据版本号（首次 1，变更递增）
     * @return 已填充字段的规范化 DO
     */
    @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    @Mapping(target = "id", source = "odsId")
    @Mapping(target = "ihrPositionGradeUuid", source = "grade.id")
    @Mapping(target = "companyId", expression = "java(nullIfBlank(grade.getCompanyId()))")
    @Mapping(target = "positionGradeNum", source = "grade.positionGradeNum")
    @Mapping(target = "positionGradeName", expression = "java(nullIfBlank(grade.getPositionGradeName()))")
    @Mapping(target = "gradeGroupId", expression = "java(nullIfBlank(grade.getGradeGroupId()))")
    @Mapping(target = "gradeGroupName", expression = "java(nullIfBlank(grade.getGradeGroupName()))")
    @Mapping(target = "jobCategoryId", expression = "java(nullIfBlank(grade.getJobCategoryId()))")
    @Mapping(target = "jobCategoryName", expression = "java(nullIfBlank(grade.getJobCategoryName()))")
    @Mapping(target = "createdDate", expression = "java(toStr(grade.getCreatedDate()))")
    @Mapping(target = "rowHash", source = "rowHash")
    @Mapping(target = "verNo", source = "verNo")
    @Mapping(target = "dqFlag", expression = "java(toDqFlag(grade.getPositionGradeName(), grade.getPositionGradeNum()))")
    OdsIhrPositionGradeDO toOds(IhrPositionGrade grade, Long odsId, String rowHash, int verNo);

    // ==================== MDM_POSITION_GRADE 主档 ====================

    /**
     * 构造 MdmPositionGradeDO（首次建档时调用）
     *
     * <p>主档职责：纯主数据语义，id 显式忽略（防止 MapStruct 同名隐式映射把 iHR 职级 uuid
     * 填入主键），insert 时保持 null 由 MyBatis-Plus ASSIGN_ID 生成雪花主键；
     * 新建即启用。</p>
     *
     * @param grade      iHR 职级实体 DTO
     * @param srcSysCode 首次建档来源系统（如 IHR）
     * @return 已填充字段的主档 DO
     */
    @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "srcSysCode", source = "srcSysCode")
    @Mapping(target = "gradeNum", source = "grade.positionGradeNum")
    @Mapping(target = "gradeName", expression = "java(nullIfBlank(grade.getPositionGradeName()))")
    @Mapping(target = "gradeGroupId", expression = "java(nullIfBlank(grade.getGradeGroupId()))")
    @Mapping(target = "gradeGroupName", expression = "java(nullIfBlank(grade.getGradeGroupName()))")
    @Mapping(target = "gradeState", constant = MdmPositionGradeCommonConstants.GRADE_STATUS_ENABLE)
    MdmPositionGradeDO toNewMdPositionGrade(IhrPositionGrade grade, String srcSysCode);

    /**
     * 更新 MdmPositionGradeDO 可变属性（已有主档增量覆盖；srcSysCode / id 均保留不映射）
     *
     * <p>id 显式忽略：防止 MapStruct 同名隐式映射覆写已有主键，导致 updateById 指向错误行；
     * gradeState 一并置为 ENABLE —— 职级重新出现在 iHR 全量结果中即视为恢复启用。</p>
     *
     * @param grade  iHR 职级实体 DTO
     * @param target 已按 src_ref 定位的 MdmPositionGradeDO（含真实主键）
     */
    @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "gradeNum", source = "grade.positionGradeNum")
    @Mapping(target = "gradeName", expression = "java(nullIfBlank(grade.getPositionGradeName()))")
    @Mapping(target = "gradeGroupId", expression = "java(nullIfBlank(grade.getGradeGroupId()))")
    @Mapping(target = "gradeGroupName", expression = "java(nullIfBlank(grade.getGradeGroupName()))")
    @Mapping(target = "gradeState", constant = MdmPositionGradeCommonConstants.GRADE_STATUS_ENABLE)
    void updateBasicInfo(IhrPositionGrade grade, @MappingTarget MdmPositionGradeDO target);
}
