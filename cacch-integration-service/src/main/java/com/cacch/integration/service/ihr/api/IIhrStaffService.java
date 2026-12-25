package com.cacch.integration.service.ihr.api;

import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffBasicInfo;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffBasicResponse;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffDetailV2Response;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffBooleanResponse;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffEducationCreateV2Request;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffModificationInfo;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffUpdateBasicInfoRequest;

import java.time.LocalDate;
import java.util.List;

/**
 * IHR 员工域业务 Service 接口
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IIhrStaffService {

    /**
     * 全量拉取员工 ID 清单（内部循环翻页直到末页）
     *
     * <p>调用方无需关心分页实现，本方法一次返回合并后的完整 ID 列表。</p>
     *
     * @param staffStatus 员工状态过滤：
     *                    <ul>
     *                        <li>{@link com.cacch.integration.common.constant.ihr.IhrStaffConstants#STAFF_STATUS_IN_SERVICE} — 仅在职</li>
     *                        <li>{@link com.cacch.integration.common.constant.ihr.IhrStaffConstants#STAFF_STATUS_QUIT} — 仅离职</li>
     *                        <li>null 或空字符串 — 全部状态</li>
     *                    </ul>
     * @return 合并后的员工 ID 字符串列表；无数据时返回空列表，不会返回 null
     * @throws BizException iHR 接口返回业务失败码、HTTP 异常或重试后仍失败时抛出
     */
    List<String> fetchAllStaffIds(String staffStatus);

    /**
     * 按 staffId 查询单个员工的完整信息（完整响应，含原始报文原文）
     *
     * <p>供人员主数据治理链路使用：数据源为「员工信息详情 V2」，
     * 方法内部适配为基本信息契约（字段超集，仅 staffId 取 id、lastUpdateDate 置空），
     * {@link IhrStaffBasicResponse#getRawJson()} 携带 V2 原始响应原文，
     * 用于 stg 层贴源落库（stg_ihr_emp.raw_json）。</p>
     *
     * @param staffId 员工 ID；不得为 null 或空字符串
     * @return iHR 完整响应（非 null，含 rawJson 原文；data 可能为 null）
     * @throws BizException staffId 为空、iHR 接口返回业务失败码、重试后仍失败时抛出
     */
    IhrStaffBasicResponse fetchStaffBasicResponse(String staffId);

    /**
     * 按 staffId 查询单个员工的基本信息
     *
     * @param staffId 员工 ID；不得为 null 或空字符串
     * @return 员工基本资料；iHR 响应无 data 时返回 null
     * @throws BizException                                        staffId 为空、iHR 接口返回业务失败码、重试后仍失败时抛出
     * @throws com.cacch.integration.common.exception.BizException staffId 为空时抛出
     */
    IhrStaffBasicInfo fetchStaffBasic(String staffId);

    /**
     * 按 staffId 查询员工信息详情 V2
     *
     * <p>接口：GET {@code /openapi/thirdparty/api/staff/v1/staffs/{staffId}/superiors/detail}。
     * 鉴权失败（401/403）自动强刷 token 重试一次；业务 code 非 0 抛 BizException。</p>
     *
     * @param staffId 员工 ID；不得为 null 或空字符串
     * @return iHR 完整响应（非 null，含 rawJson 原文；data 可能为 null）
     * @throws BizException staffId 为空、iHR 接口返回业务失败码、重试后仍失败时抛出
     */
    IhrStaffDetailV2Response fetchStaffDetailV2(String staffId);

    /**
     * 拉取指定日期新增的员工 ID 全量清单（内部循环翻页直到末页）
     *
     * <p>调用方无需关心分页实现，本方法一次返回合并后的完整 ID 列表。</p>
     *
     * @param date 拉取日期（员工在 iHR 的创建时间在此日期）；传 null 默认当天
     * @return 合并后的员工 ID 字符串列表；无数据时返回空列表，不会返回 null
     * @throws BizException iHR 接口返回业务失败码、HTTP 异常或重试后仍失败时抛出
     */
    List<String> fetchAddedStaffIds(LocalDate date);

    /**
     * 拉取指定日期更新的员工变更记录全量清单（内部循环翻页直到末页）
     *
     * <p>iHR 更新接口 V2 返回 staffId + lastUpdate（秒级时间戳），
     * 用于增量同步时按时间戳升序处理，保证早变更先落库。</p>
     *
     * @param date        拉取日期（员工在 iHR 的最后修改时间在此日期及之后）；传 null 默认当天
     * @param staffStatus 员工状态过滤：
     *                    <ul>
     *                        <li>{@link com.cacch.integration.common.constant.ihr.IhrStaffConstants#STAFF_STATUS_IN_SERVICE} — 仅在职</li>
     *                        <li>{@link com.cacch.integration.common.constant.ihr.IhrStaffConstants#STAFF_STATUS_QUIT} — 仅离职</li>
     *                        <li>null — 不传 iHR 默认 IN_SERVICE</li>
     *                    </ul>
     * @return 合并后的员工变更记录列表；无数据时返回空列表，不会返回 null
     * @throws BizException iHR 接口返回业务失败码、HTTP 异常或重试后仍失败时抛出
     */
    List<IhrStaffModificationInfo> fetchModifications(LocalDate date, String staffStatus);

    /**
     * 修改员工基础信息（如紧急联系人）
     *
     * @param staffId     iHR 员工 ID
     * @param requestBody 仅包含需更新字段
     * @return iHR 响应；业务失败时抛出 {@link BizException}
     * @throws BizException staffId 为空或 iHR 返回非 0
     */
    IhrStaffBooleanResponse updateStaffBasicInfo(String staffId, IhrStaffUpdateBasicInfoRequest requestBody);

    /**
     * 创建员工教育经历 v2
     *
     * @param requestBody 含 staffId、学校、起止日期等
     * @return iHR 响应；业务失败时抛出 {@link BizException}
     * @throws BizException 必填字段缺失或 iHR 返回非 0
     */
    IhrStaffBooleanResponse createStaffEducationV2(IhrStaffEducationCreateV2Request requestBody);
}
