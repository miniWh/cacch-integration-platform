package com.cacch.integration.mapper.mdm;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cacch.integration.entity.mdm.MdmEmpEventDeliveryDO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 人员变更事件投递明细 Mapper
 *
 * <p>状态机：{@code PENDING} 待核对 → {@code PROCESSED} 核对通过 /
 * {@code FAILED} 核对不通过（终态，人工重置为 PENDING 后重新处理）。
 * 当前不调用下游接口，只生成拟推送参数供人工核对。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Mapper
public interface MdmEmpEventDeliveryMapper extends BaseMapper<MdmEmpEventDeliveryDO> {

    /**
     * 幂等写入投递明细：同一事件 + 下游唯一，已存在则复位为待核对并刷新拟推送参数
     *
     * <p>唯一键 {@code (event_id, target_sys_code)} 不含 {@code is_deleted}，
     * 冲突时复活并重置状态，保证事件重放（reopen）后能重新核对。</p>
     *
     * @param d 投递明细 DO（须含 id / eventId / empId / targetSysCode / eventType / status / requestBody）
     * @return 影响行数
     */
    @Insert("INSERT INTO mdm_emp_event_delivery "
            + "(id, event_id, emp_id, target_sys_code, event_type, status, retry_count, request_body, created_at, updated_at, is_deleted) "
            + "VALUES (#{d.id}, #{d.eventId}, #{d.empId}, #{d.targetSysCode}, #{d.eventType}, #{d.status}, 0, "
            + "        CAST(#{d.requestBody} AS JSONB), NOW(), NOW(), 0) "
            + "ON CONFLICT (event_id, target_sys_code) DO UPDATE SET "
            + "status = #{d.status}, retry_count = 0, last_error = NULL, last_alert_at = NULL, "
            + "request_body = EXCLUDED.request_body, response_body = NULL, is_deleted = 0, updated_at = NOW()")
    int insertIgnore(@Param("d") MdmEmpEventDeliveryDO d);

    /**
     * 统计待核对条数（轮次日志与滞留观察）
     *
     * @param target 下游系统编码
     * @return 待核对条数
     */
    @Select("SELECT COUNT(1) FROM mdm_emp_event_delivery WHERE target_sys_code = #{target} AND status = 'PENDING' AND is_deleted = 0")
    int countPending(@Param("target") String target);

    /**
     * 标记核对通过
     *
     * @param id 投递明细 ID
     */
    @Update("UPDATE mdm_emp_event_delivery SET status = 'PROCESSED', last_error = NULL, updated_at = NOW() WHERE id = #{id}")
    void markProcessed(@Param("id") Long id);

    /**
     * 标记核对不通过（终态）：累加次数并记录原因
     *
     * @param id    投递明细 ID
     * @param error 不通过原因（已截断）
     */
    @Update("UPDATE mdm_emp_event_delivery "
            + "SET retry_count = retry_count + 1, last_error = #{error}, status = 'FAILED', updated_at = NOW() "
            + "WHERE id = #{id}")
    void markFailure(@Param("id") Long id, @Param("error") String error);

    /**
     * 人工恢复：把指定人员核对不通过的明细重置为待核对
     *
     * @param empId 人员主档 ID
     * @return 影响行数
     */
    @Update("UPDATE mdm_emp_event_delivery SET status = 'PENDING', updated_at = NOW() "
            + "WHERE emp_id = #{empId} AND status = 'FAILED' AND is_deleted = 0")
    int requeueFailedByEmpId(@Param("empId") Long empId);

    /**
     * 领取待推送明细：置为推送中，供本轮调用企微
     *
     * @param id 投递明细 ID
     * @return 影响行数，1 表示领取成功
     */
    @Update("UPDATE mdm_emp_event_delivery SET status = 'PROCESSING', updated_at = NOW() "
            + "WHERE id = #{id} AND status = 'PENDING' AND is_deleted = 0")
    int markProcessing(@Param("id") Long id);

    /**
     * 查询待推送明细（按创建时间升序）
     *
     * @param target 下游系统编码
     * @param limit  单轮条数
     * @return 待推送明细
     */
    @Select("SELECT * FROM mdm_emp_event_delivery WHERE target_sys_code = #{target} "
            + "AND status = 'PENDING' AND is_deleted = 0 ORDER BY created_at, id LIMIT #{limit}")
    List<MdmEmpEventDeliveryDO> selectPendingBatch(@Param("target") String target, @Param("limit") int limit);

    /**
     * 记录下游响应报文
     *
     * @param id   投递明细 ID
     * @param body 响应 JSON 文本
     */
    @Update("UPDATE mdm_emp_event_delivery SET response_body = CAST(#{body} AS JSONB), updated_at = NOW() WHERE id = #{id}")
    void recordResponse(@Param("id") Long id, @Param("body") String body);
}
