package com.cacch.integration.mapper.mdm;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cacch.integration.entity.mdm.MdmPositionGradeEventDO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 职级主数据变更事件 Mapper
 *
 * @author hongfu_zhou@cacch.com
 */
@Mapper
public interface MdmPositionGradeEventMapper extends BaseMapper<MdmPositionGradeEventDO> {

    /**
     * 幂等插入：INSERT ON CONFLICT (event_id) DO NOTHING
     *
     * <p>同一事件（gradeUuid + eventType + rowHash/etlBatchNo 决定）重复产生时
     * 直接吞掉（返回 0 行）；主键 id 由 Service 层预生成（雪花）。</p>
     *
     * @param e 事件 DO（必须包含 eventId / eventType / changeLevel / positionGradeId）
     * @return 受影响行数（冲突时 0）
     */
    @Insert("INSERT INTO mdm_position_grade_event (id, event_id, event_type, change_level, position_grade_id, position_grade_name, payload, etl_batch_no, status, created_at, updated_at, is_deleted) " +
            "VALUES (#{e.id}, #{e.eventId}, #{e.eventType}, #{e.changeLevel}, #{e.positionGradeId}, #{e.positionGradeName}, CAST(#{e.payload} AS JSONB), #{e.etlBatchNo}, #{e.status}, NOW(), NOW(), 0) " +
            "ON CONFLICT (event_id) DO NOTHING")
    int insertIgnore(@Param("e") MdmPositionGradeEventDO e);
}
