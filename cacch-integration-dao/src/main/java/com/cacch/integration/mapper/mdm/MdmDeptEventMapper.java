package com.cacch.integration.mapper.mdm;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cacch.integration.entity.mdm.MdmDeptEventDO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 部门主数据变更事件 Mapper
 *
 * @author hongfu_zhou@cacch.com
 */
@Mapper
public interface MdmDeptEventMapper extends BaseMapper<MdmDeptEventDO> {

    /**
     * 幂等写入并重置为待消费：INSERT ON CONFLICT (event_id) DO UPDATE SET status=PENDING
     *
     * <p>同一事件（deptUuid + eventType + idBasis 决定）重复产生时不再吞掉，
     * 而是把状态重置为 PENDING，保证数据质量恢复后补发的事件能被重新消费；
     * 主键 id 由 Service 层预生成（雪花）。</p>
     *
     * @param e 事件 DO（必须包含 eventId / eventType / changeLevel / deptId / status）
     */
    @Insert("INSERT INTO mdm_dept_event (id, event_id, event_type, change_level, dept_id, dept_code, payload, etl_batch_no, status, created_at, updated_at, is_deleted) " +
            "VALUES (#{e.id}, #{e.eventId}, #{e.eventType}, #{e.changeLevel}, #{e.deptId}, #{e.deptCode}, CAST(#{e.payload} AS JSONB), #{e.etlBatchNo}, #{e.status}, NOW(), NOW(), 0) " +
            "ON CONFLICT (event_id) DO UPDATE SET status = #{e.status}, updated_at = NOW()")
    void upsertPending(@Param("e") MdmDeptEventDO e);

    /**
     * 统计部门已产生的事件条数（判断补发事件用 CREATE/HIGH 还是 UPDATE/NORMAL）
     *
     * @param deptId 部门主档 ID
     * @return 事件条数（无事件返回 0）
     */
    @Select("SELECT COUNT(1) FROM mdm_dept_event WHERE is_deleted = 0 AND dept_id = #{deptId}")
    int countByDeptId(@Param("deptId") Long deptId);
}
