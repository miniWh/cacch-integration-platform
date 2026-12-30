package com.cacch.integration.mapper.mdm;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cacch.integration.entity.mdm.MdmDeptEventDeliveryDO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 部门事件投递明细 Mapper
 *
 * <p>投递状态只有三种：{@code PENDING} 待投递、{@code PROCESSED} 投递成功、{@code FAILED} 投递失败。
 * 失败一次即为终态，不再自动重试；人工核实后把 FAILED 改回 PENDING 才会再次执行。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Mapper
public interface MdmDeptEventDeliveryMapper extends BaseMapper<MdmDeptEventDeliveryDO> {

    /**
     * 幂等写入投递明细：同一事件 + 下游唯一，已存在则复位为待投递
     *
     * <p>唯一键 {@code (event_id, target_sys_code)} 不包含 {@code is_deleted}，
     * 因此逻辑删除的历史明细仍占用唯一键；此处冲突时改为复活并重置为待投递，
     * 保证事件重发、人工重放（reopen）后能重新投递。</p>
     *
     * @param d 投递明细 DO（须含 id / eventId / deptId / targetSysCode / eventType / status）
     * @return 影响行数
     */
    @Insert("INSERT INTO mdm_dept_event_delivery "
            + "(id, event_id, dept_id, target_sys_code, event_type, status, retry_count, created_at, updated_at, is_deleted) "
            + "VALUES (#{d.id}, #{d.eventId}, #{d.deptId}, #{d.targetSysCode}, #{d.eventType}, #{d.status}, 0, NOW(), NOW(), 0) "
            + "ON CONFLICT (event_id, target_sys_code) DO UPDATE SET "
            + "status = #{d.status}, retry_count = 0, last_error = NULL, last_alert_at = NULL, "
            + "request_body = NULL, response_body = NULL, is_deleted = 0, updated_at = NOW()")
    int insertIgnore(@Param("d") MdmDeptEventDeliveryDO d);

    /**
     * 按「部门个数」查询待投递明细：同部门全部明细一次取全
     *
     * <p>先用 {@code DISTINCT ON} 取每个部门排序最靠前的一条作为排序代表，
     * 再按「事件类型优先级 → 部门层级深度 → 创建时间」取前 {@code deptLimit} 个部门，
     * 最后回捞这些部门的全部待投递明细，因此不受单部门明细条数影响。</p>
     *
     * @param target    下游系统编码
     * @param deptLimit 本轮处理部门个数；为 null 表示不限
     * @return 待投递明细（按执行顺序排列）
     */
    @Select("WITH RECURSIVE dept_depth AS ("
            + "  SELECT id, 0 AS lvl FROM mdm_dept WHERE parent_dept_id IS NULL AND is_deleted = 0"
            + "  UNION ALL"
            + "  SELECT d.id, p.lvl + 1 FROM mdm_dept d"
            + "  JOIN dept_depth p ON d.parent_dept_id = p.id"
            + "  WHERE d.is_deleted = 0 AND p.lvl < 20"
            + "), first_row AS ("
            + "  SELECT DISTINCT ON (dv.dept_id) dv.dept_id,"
            + "         CASE WHEN COALESCE(md.dept_status, '') = 'DISABLE' THEN 3"
            + "              WHEN dv.event_type = 'CREATE' THEN 1"
            + "              WHEN dv.event_type = 'UPDATE' THEN 2"
            + "              ELSE 3 END AS type_rank,"
            + "         CASE WHEN COALESCE(md.dept_status, '') = 'DISABLE' THEN -1 ELSE 1 END"
            + "              * COALESCE(dd.lvl, 0) AS lvl_key,"
            + "         dv.created_at"
            + "  FROM mdm_dept_event_delivery dv"
            + "  LEFT JOIN dept_depth dd ON dd.id = dv.dept_id"
            + "  LEFT JOIN mdm_dept md ON md.id = dv.dept_id"
            + "  WHERE dv.target_sys_code = #{target}"
            + "    AND dv.status = 'PENDING'"
            + "    AND dv.is_deleted = 0"
            + "  ORDER BY dv.dept_id, type_rank, lvl_key, dv.created_at"
            + "), picked_dept AS ("
            + "  SELECT dept_id FROM first_row ORDER BY type_rank, lvl_key, created_at LIMIT #{deptLimit}"
            + ") "
            + "SELECT dv.* FROM mdm_dept_event_delivery dv"
            + "  JOIN picked_dept pd ON pd.dept_id = dv.dept_id"
            + "  LEFT JOIN dept_depth dd ON dd.id = dv.dept_id"
            + "  LEFT JOIN mdm_dept md ON md.id = dv.dept_id"
            + "  WHERE dv.target_sys_code = #{target}"
            + "    AND dv.status = 'PENDING'"
            + "    AND dv.is_deleted = 0"
            + "  ORDER BY CASE WHEN COALESCE(md.dept_status, '') = 'DISABLE' THEN 3"
            + "                WHEN dv.event_type = 'CREATE' THEN 1"
            + "                WHEN dv.event_type = 'UPDATE' THEN 2"
            + "                ELSE 3 END,"
            + "           CASE WHEN COALESCE(md.dept_status, '') = 'DISABLE' THEN -1 ELSE 1 END"
            + "                * COALESCE(dd.lvl, 0),"
            + "           dv.created_at")
    List<MdmDeptEventDeliveryDO> selectPendingByDeptLimit(@Param("target") String target,
                                                          @Param("deptLimit") int deptLimit);

    /**
     * 查询待投递部门 ID：部门排序口径与明细查询一致
     *
     * @param target    下游系统编码
     * @param deptLimit 部门个数上限
     * @return 待投递部门 ID（按分发顺序排列）
     */
    @Select("WITH RECURSIVE dept_depth AS ("
            + "  SELECT id, 0 AS lvl FROM mdm_dept WHERE parent_dept_id IS NULL AND is_deleted = 0"
            + "  UNION ALL"
            + "  SELECT d.id, p.lvl + 1 FROM mdm_dept d"
            + "  JOIN dept_depth p ON d.parent_dept_id = p.id"
            + "  WHERE d.is_deleted = 0 AND p.lvl < 20"
            + ") "
            + "SELECT t.dept_id FROM ("
            + "  SELECT DISTINCT ON (dv.dept_id) dv.dept_id,"
            + "         CASE WHEN COALESCE(md.dept_status, '') = 'DISABLE' THEN 3"
            + "              WHEN dv.event_type = 'CREATE' THEN 1"
            + "              WHEN dv.event_type = 'UPDATE' THEN 2"
            + "              ELSE 3 END AS type_rank,"
            + "         CASE WHEN COALESCE(md.dept_status, '') = 'DISABLE' THEN -1 ELSE 1 END"
            + "              * COALESCE(dd.lvl, 0) AS lvl_key,"
            + "         dv.created_at"
            + "  FROM mdm_dept_event_delivery dv"
            + "  LEFT JOIN dept_depth dd ON dd.id = dv.dept_id"
            + "  LEFT JOIN mdm_dept md ON md.id = dv.dept_id"
            + "  WHERE dv.target_sys_code = #{target}"
            + "    AND dv.status = 'PENDING'"
            + "    AND dv.is_deleted = 0"
            + "  ORDER BY dv.dept_id, type_rank, lvl_key, dv.created_at"
            + ") t"
            + "  ORDER BY t.type_rank, t.lvl_key, t.created_at"
            + "  LIMIT #{deptLimit}")
    List<Long> selectPendingDeptIds(@Param("target") String target, @Param("deptLimit") int deptLimit);

    /**
     * 标记投递成功
     *
     * @param id 投递明细 ID
     */
    @Update("UPDATE mdm_dept_event_delivery "
            + "SET status = 'PROCESSED', last_error = NULL, updated_at = NOW() "
            + "WHERE id = #{id}")
    void markProcessed(@Param("id") Long id);

    /**
     * 标记投递失败（终态）：累加失败次数并记录原因，不再自动重试
     *
     * @param id    投递明细 ID
     * @param error 失败原因（已截断）
     */
    @Update("UPDATE mdm_dept_event_delivery "
            + "SET retry_count = retry_count + 1, last_error = #{error}, "
            + "    status = 'FAILED', updated_at = NOW() "
            + "WHERE id = #{id}")
    void markFailure(@Param("id") Long id, @Param("error") String error);

    /**
     * 人工恢复：把指定部门失败的投递重置为待投递
     *
     * @param deptId 部门主档 ID
     * @return 影响行数
     */
    @Update("UPDATE mdm_dept_event_delivery SET status = 'PENDING', updated_at = NOW() "
            + "WHERE dept_id = #{deptId} AND target_sys_code = 'WECOM' "
            + "  AND status = 'FAILED' AND is_deleted = 0")
    int requeueFailedByDeptId(@Param("deptId") Long deptId);

    /**
     * 抢占失败通知配额（同一投递按间隔去重）
     *
     * @param id      投递明细 ID
     * @param minutes 最小通知间隔（分钟）
     * @return 影响行数，1 表示本次允许发送通知
     */
    @Update("UPDATE mdm_dept_event_delivery SET last_alert_at = NOW(), updated_at = NOW() "
            + "WHERE id = #{id} "
            + "  AND (last_alert_at IS NULL OR last_alert_at < NOW() - (#{minutes} || ' minutes')::interval)")
    int markAlerted(@Param("id") Long id, @Param("minutes") int minutes);

    /**
     * 记录下游接口请求参数
     *
     * @param id          投递明细 ID
     * @param requestJson 请求参数 JSON 文本
     */
    @Update("UPDATE mdm_dept_event_delivery "
            + "SET request_body = CAST(#{requestJson} AS JSONB), updated_at = NOW() "
            + "WHERE id = #{id}")
    void recordRequest(@Param("id") Long id, @Param("requestJson") String requestJson);

    /**
     * 记录下游接口响应参数
     *
     * @param id           投递明细 ID
     * @param responseJson 响应参数 JSON 文本
     */
    @Update("UPDATE mdm_dept_event_delivery "
            + "SET response_body = CAST(#{responseJson} AS JSONB), updated_at = NOW() "
            + "WHERE id = #{id}")
    void recordResponse(@Param("id") Long id, @Param("responseJson") String responseJson);
}
