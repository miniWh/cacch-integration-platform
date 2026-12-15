package com.cacch.integration.mapper.mdm;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cacch.integration.entity.mdm.OdsIhrJobTitleDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * iHR 职务信息规范化 Mapper
 *
 * @author hongfu_zhou@cacch.com
 */
@Mapper
public interface OdsIhrJobTitleMapper extends BaseMapper<OdsIhrJobTitleDO> {

    /**
     * UPSERT：INSERT ON CONFLICT (ihr_job_title_uuid) DO UPDATE SET ...
     *
     * @param o 规范化 DO（必须包含 ihrJobTitleUuid / rowHash / verNo）
     * @return 受影响行数
     */
    @Update("INSERT INTO ods_ihr_job_title (id, ihr_job_title_uuid, company_id, job_title_name, abbreviation, " +
            "job_title_code, job_category_id, job_category_name, job_category_code, max_position_grade_id, " +
            "max_position_grade_name, min_position_grade_id, min_position_grade_name, effective_date, " +
            "position_salary_grade, description, created_date, update_date, row_hash, ver_no, created_at, updated_at, is_deleted) " +
            "VALUES (#{o.id}, #{o.ihrJobTitleUuid}, #{o.companyId}, #{o.jobTitleName}, #{o.abbreviation}, " +
            "#{o.jobTitleCode}, #{o.jobCategoryId}, #{o.jobCategoryName}, #{o.jobCategoryCode}, #{o.maxPositionGradeId}, " +
            "#{o.maxPositionGradeName}, #{o.minPositionGradeId}, #{o.minPositionGradeName}, #{o.effectiveDate}, " +
            "#{o.positionSalaryGrade}, #{o.description}, #{o.createdDate}, #{o.updateDate}, #{o.rowHash}, #{o.verNo}, NOW(), NOW(), 0) " +
            "ON CONFLICT (ihr_job_title_uuid) DO UPDATE SET " +
            "company_id = EXCLUDED.company_id, " +
            "job_title_name = EXCLUDED.job_title_name, " +
            "abbreviation = EXCLUDED.abbreviation, " +
            "job_title_code = EXCLUDED.job_title_code, " +
            "job_category_id = EXCLUDED.job_category_id, " +
            "job_category_name = EXCLUDED.job_category_name, " +
            "job_category_code = EXCLUDED.job_category_code, " +
            "max_position_grade_id = EXCLUDED.max_position_grade_id, " +
            "max_position_grade_name = EXCLUDED.max_position_grade_name, " +
            "min_position_grade_id = EXCLUDED.min_position_grade_id, " +
            "min_position_grade_name = EXCLUDED.min_position_grade_name, " +
            "effective_date = EXCLUDED.effective_date, " +
            "position_salary_grade = EXCLUDED.position_salary_grade, " +
            "description = EXCLUDED.description, " +
            "created_date = EXCLUDED.created_date, " +
            "update_date = EXCLUDED.update_date, " +
            "row_hash = EXCLUDED.row_hash, " +
            "ver_no = EXCLUDED.ver_no, " +
            "updated_at = NOW(), " +
            "is_deleted = 0")
    int upsert(@Param("o") OdsIhrJobTitleDO o);
}
