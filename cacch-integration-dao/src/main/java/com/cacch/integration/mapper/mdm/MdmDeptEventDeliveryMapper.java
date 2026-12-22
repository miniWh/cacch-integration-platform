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
 * @author hongfu_zhou@cacch.com
 */
@Mapper
public interface MdmDeptEventDeliveryMapper extends BaseMapper<MdmDeptEventDeliveryDO> {

    /**
     * 幂等写入投递明细：同一事件 + 下游唯一，已存在则复位为待投递
     *
     * <p>唯一键 {@code (event_id, target_sys_code)} 不包含 {@code is_deleted}，
     * 因此逻辑删除的历史明细仍占用唯一键；此处冲突时改为复活并重置为待投递，
     * 保证事件重发、人工重放（reopen）后能重新投递。正在投递中（PROCESSING）
     * 的明细不回置，避免覆盖在途执行结果。</p>
     *
     * @param d 投递明细 DO（须含 id / eventId / deptId / targetSysCode / eventType / status）
     * @return 影响行数（1 表示插入或复位成功，0 表示在途投递未重置）
     */
    @Insert("INSERT INTO mdm_dept_event_delivery "
            + "(id, event_id, dept_id, target_sys_code, event_type, status, retry_count, created_at, updated_at, is_deleted) "
            + "VALUES (#{d.id}, #{d.eventId}, #{d.deptId}, #{d.targetSysCode}, #{d.eventType}, #{d.status}, 0, NOW(), NOW(), 0) "
            + "ON CONFLICT (event_id, target_sys_code) DO UPDATE SET "
            + "status = #{d.status}, retry_count = 0, last_error = NULL, last_alert_at = NULL, "
            + "request_body = NULL, response_body = NULL, is_deleted = 0, updated_at = NOW() "
            + "WHERE mdm_dept_event_delivery.status <> 'PROCESSING'")
    int insertIgnore(@Param("d") MdmDeptEventDeliveryDO d);

    /**
     * 认领待投递明细：按「事件类型优先级 → 部门层级深度 → 创建时间」排序
     *
     * <p>仅认领未达最大重试次数的明细；使用 {@code FOR UPDATE SKIP LOCKED} 保证多实例并发安全；
     * 递归 CTE 计算部门层级深度，父部门优先被认领；{@code p.lvl < 20} 防止脏数据成环导致无限递归。</p>
     *
     * @param target   下游系统编码
     * @param limit    单轮认领条数
     * @param maxRetry 最大可重试次数（retry_count 未达到上限才参与认领）
     * @return 已置为 PROCESSING 的投递明细
     */
    @Select("WITH RECURSIVE dept_depth AS ("
            + "  SELECT id, 0 AS lvl FROM mdm_dept WHERE parent_dept_id IS NULL AND is_deleted = 0"
            + "  UNION ALL"
            + "  SELECT d.id, p.lvl + 1 FROM mdm_dept d"
            + "  JOIN dept_depth p ON d.parent_dept_id = p.id"
            + "  WHERE d.is_deleted = 0 AND p.lvl < 20"
            + "), picked AS ("
            + "  SELECT dv.id FROM mdm_dept_event_delivery dv"
            + "  LEFT JOIN dept_depth dd ON dd.id = dv.dept_id"
            + "  WHERE dv.target_sys_code = #{target}"
            + "    AND dv.status IN ('PENDING', 'FAILED')"
            + "    AND dv.is_deleted = 0"
            + "    AND dv.retry_count < #{maxRetry}"
            + "  ORDER BY CASE dv.event_type WHEN 'CREATE' THEN 1 WHEN 'UPDATE' THEN 2 ELSE 3 END,"
            + "           COALESCE(dd.lvl, 0), dv.created_at"
            + "  LIMIT #{limit}"
            + "  FOR UPDATE OF dv SKIP LOCKED"
            + ") "
            + "UPDATE mdm_dept_event_delivery dv SET status = 'PROCESSING', updated_at = NOW() "
            + "FROM picked WHERE dv.id = picked.id "
            + "RETURNING dv.*")
    List<MdmDeptEventDeliveryDO> claimPendingBatch(@Param("target") String target,
                                                   @Param("limit") int limit,
                                                   @Param("maxRetry") int maxRetry);

    /**
     * 超时回置：将长时间停留在 PROCESSING 的明细恢复为 PENDING（进程崩溃兜底）
     *
     * @param minutes 超时阈值（分钟）
     * @return 回置条数
     */
    @Update("UPDATE mdm_dept_event_delivery SET status = 'PENDING', updated_at = NOW() "
            + "WHERE status = 'PROCESSING' AND is_deleted = 0 "
            + "  AND updated_at < NOW() - (#{minutes} || ' minutes')::interval")
    int resetStaleProcessing(@Param("minutes") int minutes);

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
     * 标记投递失败：累加重试次数并按可重试标志与最大次数原子决定最终状态
     *
     * <p>单条 SQL 内同时执行「累加 retry_count + 比较上限 + 设 status」，避免并发竞态；
     * 规则：{@code retryable=true} 且 {@code retry_count + 1 < maxRetry} → PENDING 下轮重试，
     * 其余（业务失败 OR 重试耗尽）一律置 FAILED 终态。</p>
     *
     * @param id        投递明细 ID
     * @param retryable 是否可重试（false 表示业务失败，直接 FAILED）
     * @param maxRetry  最大可重试次数
     * @param error     失败原因（已截断）
     */
    @Update("UPDATE mdm_dept_event_delivery "
            + "SET "
            + "  retry_count = retry_count + 1, "
            + "  last_error  = #{error}, "
            + "  status      = CASE "
            + "                  WHEN #{retryable} = TRUE AND retry_count + 1 < #{maxRetry} "
            + "                    THEN 'PENDING' "
            + "                  ELSE 'FAILED' "
            + "                END, "
            + "  updated_at  = NOW() "
            + "WHERE id = #{id}")
    void markFailure(@Param("id") Long id,
                     @Param("retryable") boolean retryable,
                     @Param("maxRetry") int maxRetry,
                     @Param("error") String error);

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
     * 记录下游接口请求参数（观察期只留档，不发起调用）
     *
     * @param id          投递明细 ID
     * @param requestJson 请求参数 JSON 文本
     */
    @Update("UPDATE mdm_dept_event_delivery "
            + "SET request_body = CAST(#{requestJson} AS JSONB), updated_at = NOW() "
            + "WHERE id = #{id}")
    void recordRequest(@Param("id") Long id, @Param("requestJson") String requestJson);

    /**
     * 记录下游接口响应参数（恢复真实调用后回填）
     *
     * @param id           投递明细 ID
     * @param responseJson 响应参数 JSON 文本
     */
    @Update("UPDATE mdm_dept_event_delivery "
            + "SET response_body = CAST(#{responseJson} AS JSONB), updated_at = NOW() "
            + "WHERE id = #{id}")
    void recordResponse(@Param("id") Long id, @Param("responseJson") String responseJson);

    /**
     * 通用重放：逻辑删除指定部门所有投递明细（让 insertIgnore 能重新插入）
     *
     * @param deptId 部门主档 ID
     * @return 影响行数
     */
    @Update("UPDATE mdm_dept_event_delivery SET is_deleted = 1, updated_at = NOW() "
            + "WHERE dept_id = #{deptId} AND is_deleted = 0")
    int logicDeleteByDeptId(@Param("deptId") Long deptId);
}
