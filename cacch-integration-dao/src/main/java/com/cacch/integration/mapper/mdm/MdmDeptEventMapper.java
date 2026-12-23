package com.cacch.integration.mapper.mdm;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cacch.integration.entity.mdm.MdmDeptEventDO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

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

    /**
     * 查询待分发事件（status = NEW）
     *
     * @param limit 单轮上限
     * @return 待分发事件列表，按创建时间升序
     */
    @Select("SELECT * FROM mdm_dept_event WHERE status = 'NEW' AND is_deleted = 0 "
            + "ORDER BY created_at LIMIT #{limit}")
    List<MdmDeptEventDO> selectNewEvents(@Param("limit") int limit);

    /**
     * 标记事件已分发（NEW → DISPATCHED）
     *
     * <p>只改状态，不改 {@code updated_at}：该字段仅由真实数据变更（{@code upsertPending}）刷新，
     * 保证事件表时间与主档、贴源、规范化表在同一事务内严格对齐。</p>
     *
     * @param eventIds 事件幂等键列表
     */
    @Update("<script>UPDATE mdm_dept_event SET status = 'DISPATCHED' "
            + "WHERE is_deleted = 0 AND event_id IN "
            + "<foreach collection='eventIds' item='id' open='(' separator=',' close=')'>#{id}</foreach>"
            + "</script>")
    void markDispatched(@Param("eventIds") List<String> eventIds);

    /**
     * 人工重放：把不分发事件重置为待分发（IGNORED → NEW）
     *
     * <p>只改状态，不改 {@code updated_at}，避免重放动作污染数据变更时间。</p>
     *
     * @param eventId 事件幂等键
     * @return 影响行数，1 表示重置成功
     */
    @Update("UPDATE mdm_dept_event SET status = 'NEW' "
            + "WHERE event_id = #{eventId} AND status = 'IGNORED' AND is_deleted = 0")
    int reopenIgnored(@Param("eventId") String eventId);

    /**
     * 通用重放：把指定部门所有事件重置为待分发（无论原状态 DISPATCHED/IGNORED/NEW）
     *
     * <p>只改状态，不改 {@code updated_at}，避免重放动作污染数据变更时间。</p>
     *
     * @param deptId 部门主档 ID
     * @return 影响行数
     */
    @Update("UPDATE mdm_dept_event SET status = 'NEW' "
            + "WHERE dept_id = #{deptId} AND is_deleted = 0")
    int resetEventsByDeptId(@Param("deptId") Long deptId);
}
