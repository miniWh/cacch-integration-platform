package com.cacch.integration.mapper.mdm;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cacch.integration.entity.mdm.MdmEmpEventDO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 人员主数据变更事件 Mapper
 *
 * @author hongfu_zhou@cacch.com
 */
@Mapper
public interface MdmEmpEventMapper extends BaseMapper<MdmEmpEventDO> {

    /**
     * 幂等插入：INSERT ON CONFLICT (event_id) DO NOTHING
     *
     * <p>同一事件（empId + eventType + rowHash 决定）重复产生时
     * 直接吞掉（返回 0 行）；主键 id 由 Service 层预生成（雪花）。</p>
     *
     * @param e 事件 DO（必须包含 eventId / eventType / changeLevel / empId）
     * @return 受影响行数（冲突时 0）
     */
    @Insert("INSERT INTO mdm_emp_event (id, event_id, event_type, change_level, emp_id, emp_no, payload, etl_batch_no, status, created_at, updated_at, is_deleted) " +
            "VALUES (#{e.id}, #{e.eventId}, #{e.eventType}, #{e.changeLevel}, #{e.empId}, #{e.empNo}, CAST(#{e.payload} AS JSONB), #{e.etlBatchNo}, #{e.status}, NOW(), NOW(), 0) " +
            "ON CONFLICT (event_id) DO NOTHING")
    int insertIgnore(@Param("e") MdmEmpEventDO e);

    /**
     * 统计人员已发布事件数（判定首次发布 / 后续更新）
     *
     * @param empId 人员主档主键
     * @return 事件条数
     */
    @Select("SELECT COUNT(1) FROM mdm_emp_event WHERE emp_id = #{empId} AND is_deleted = 0")
    int countByEmpId(@Param("empId") Long empId);

    /**
     * 查询待分发事件（status = NEW）
     *
     * @param limit 单轮上限
     * @return 待分发事件列表，按创建时间升序
     */
    @Select("SELECT * FROM mdm_emp_event WHERE status = 'NEW' AND is_deleted = 0 ORDER BY created_at LIMIT #{limit}")
    List<MdmEmpEventDO> selectNewEvents(@Param("limit") int limit);

    /**
     * 标记事件已分发（NEW → DISPATCHED）
     *
     * <p>只改状态，不改 {@code updated_at}：该字段仅由真实数据变更（insertIgnore）刷新，
     * 保证事件表时间与主档、贴源、规范化表在同一事务内严格对齐。</p>
     *
     * @param eventIds 事件幂等键列表
     */
    @Update("<script>UPDATE mdm_emp_event SET status = 'DISPATCHED' "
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
    @Update("UPDATE mdm_emp_event SET status = 'NEW' WHERE event_id = #{eventId} AND status = 'IGNORED' AND is_deleted = 0")
    int reopenIgnored(@Param("eventId") String eventId);
}
