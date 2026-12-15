package com.cacch.integration.mapper.mdm;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cacch.integration.entity.mdm.OdsIhrPositionGradeDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * iHR 职级信息规范化 Mapper
 *
 * @author hongfu_zhou@cacch.com
 */
@Mapper
public interface OdsIhrPositionGradeMapper extends BaseMapper<OdsIhrPositionGradeDO> {

    /**
     * UPSERT：INSERT ON CONFLICT (ihr_position_grade_uuid) DO UPDATE SET ...
     *
     * @param o 规范化 DO（必须包含 ihrPositionGradeUuid / rowHash / verNo / dqFlag）
     * @return 受影响行数
     */
    @Update("INSERT INTO ods_ihr_position_grade (id, ihr_position_grade_uuid, company_id, position_grade_num, " +
            "position_grade_name, grade_group_id, grade_group_name, job_category_id, job_category_name, " +
            "created_date, row_hash, ver_no, dq_flag, created_at, updated_at, is_deleted) " +
            "VALUES (#{o.id}, #{o.ihrPositionGradeUuid}, #{o.companyId}, #{o.positionGradeNum}, " +
            "#{o.positionGradeName}, #{o.gradeGroupId}, #{o.gradeGroupName}, #{o.jobCategoryId}, #{o.jobCategoryName}, " +
            "#{o.createdDate}, #{o.rowHash}, #{o.verNo}, #{o.dqFlag}, NOW(), NOW(), 0) " +
            "ON CONFLICT (ihr_position_grade_uuid) DO UPDATE SET " +
            "company_id = EXCLUDED.company_id, " +
            "position_grade_num = EXCLUDED.position_grade_num, " +
            "position_grade_name = EXCLUDED.position_grade_name, " +
            "grade_group_id = EXCLUDED.grade_group_id, " +
            "grade_group_name = EXCLUDED.grade_group_name, " +
            "job_category_id = EXCLUDED.job_category_id, " +
            "job_category_name = EXCLUDED.job_category_name, " +
            "created_date = EXCLUDED.created_date, " +
            "row_hash = EXCLUDED.row_hash, " +
            "ver_no = EXCLUDED.ver_no, " +
            "dq_flag = EXCLUDED.dq_flag, " +
            "updated_at = NOW(), " +
            "is_deleted = 0")
    int upsert(@Param("o") OdsIhrPositionGradeDO o);
}
