package com.cacch.integration.service.ihr.api.impl;

import com.cacch.integration.common.constant.ihr.IhrStaffConstants;
import com.cacch.integration.common.constant.ihr.IhrStaffLogConstants;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.integration.ihr.client.IhrStaffClient;
import com.cacch.integration.integration.ihr.client.dto.IhrPageInfo;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffBasicInfo;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffBasicResponse;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffDetailV2;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffDetailV2Response;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffBooleanResponse;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffEducationCreateV2Request;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffUpdateBasicInfoRequest;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffIdsData;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffIdsResponse;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffModificationInfo;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffModificationsData;
import com.cacch.integration.integration.ihr.client.dto.IhrStaffModificationsResponse;
import com.cacch.integration.service.ihr.api.IIhrStaffService;
import com.cacch.integration.service.ihr.api.IIhrTokenService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * IHR 员工域业务 Service 实现
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IhrStaffServiceImpl implements IIhrStaffService {

    private static final String BIZ = IhrStaffLogConstants.LOG_BIZ;

    private final IIhrTokenService ihrTokenService;
    private final IhrStaffClient ihrStaffClient;

    @Override
    public List<String> fetchAllStaffIds(String staffStatus) {
        // 单元素数组作可变 token 引用：401 刷新后的新 token 写回 holder，跨页自动生效
        String[] tokenHolder = {ihrTokenService.getAccessToken()};

        // 第 1 页 — 同时探明总页数
        IhrStaffIdsData first = fetchStaffIdsPageData(tokenHolder, staffStatus, 1);
        if (first == null || CollectionUtils.isEmpty(first.getDataList())) {
            log.info("【{}】fetchAllStaffIds 返回空, staffStatus={}, reason=无员工数据", BIZ, staffStatus);
            return Collections.emptyList();
        }

        List<String> all = new ArrayList<>(first.getDataList());
        int totalPages = resolveTotalPages(first.getPageInfo());

        // 翻页拉取后续页（token 由 holder 自动携带最新值）
        for (int p = 2; p <= totalPages; p++) {
            IhrStaffIdsData page = fetchStaffIdsPageData(tokenHolder, staffStatus, p);
            if (page != null && !CollectionUtils.isEmpty(page.getDataList())) {
                all.addAll(page.getDataList());
            }
        }

        log.info("【{}】fetchAllStaffIds 完成, staffStatus={}, 总页数={}, 总条数={}", BIZ, staffStatus, totalPages, all.size());
        return all;
    }

    @Override
    public List<String> fetchAddedStaffIds(LocalDate date) {
        String[] tokenHolder = {ihrTokenService.getAccessToken()};

        IhrStaffIdsData first = fetchAdditionsPageData(tokenHolder, date, 1);
        if (first == null || CollectionUtils.isEmpty(first.getDataList())) {
            log.info("【{}】fetchAddedStaffIds 返回空, date={}, reason=无新增员工数据", BIZ, date);
            return Collections.emptyList();
        }

        List<String> all = new ArrayList<>(first.getDataList());
        int totalPages = resolveTotalPages(first.getPageInfo());

        for (int p = 2; p <= totalPages; p++) {
            IhrStaffIdsData page = fetchAdditionsPageData(tokenHolder, date, p);
            if (page != null && !CollectionUtils.isEmpty(page.getDataList())) {
                all.addAll(page.getDataList());
            }
        }

        log.info("【{}】fetchAddedStaffIds 完成, date={}, 总页数={}, 总条数={}", BIZ, date, totalPages, all.size());
        return all;
    }

    @Override
    public List<IhrStaffModificationInfo> fetchModifications(LocalDate date, String staffStatus) {
        String[] tokenHolder = {ihrTokenService.getAccessToken()};

        IhrStaffModificationsData first = fetchModificationsPageData(tokenHolder, date, staffStatus, 1);
        if (first == null || CollectionUtils.isEmpty(first.getDataList())) {
            log.info("【{}】fetchModifications 返回空, date={}, staffStatus={}, reason=无更新员工数据", BIZ, date, staffStatus);
            return Collections.emptyList();
        }

        List<IhrStaffModificationInfo> all = new ArrayList<>(first.getDataList());
        int totalPages = resolveTotalPages(first.getPageInfo());

        for (int p = 2; p <= totalPages; p++) {
            IhrStaffModificationsData page = fetchModificationsPageData(tokenHolder, date, staffStatus, p);
            if (page != null && !CollectionUtils.isEmpty(page.getDataList())) {
                all.addAll(page.getDataList());
            }
        }

        log.info("【{}】fetchModifications 完成, date={}, staffStatus={}, 总页数={}, 总条数={}",
                BIZ, date, staffStatus, totalPages, all.size());
        return all;
    }

    @Override
    public IhrStaffBasicInfo fetchStaffBasic(String staffId) {
        IhrStaffBasicResponse resp = fetchStaffBasicResponse(staffId);
        IhrStaffBasicInfo data = resp.getData();
        if (data == null) {
            log.info("【{}】fetchStaffBasic 返回空, staffId={}, reason=响应无 data", BIZ, staffId);
        }
        return data;
    }

    @Override
    public IhrStaffBasicResponse fetchStaffBasicResponse(String staffId) {
        IhrStaffDetailV2Response detailResp = fetchStaffDetailV2(staffId);
        IhrStaffBasicResponse resp = new IhrStaffBasicResponse();
        resp.setCode(detailResp.getCode());
        resp.setMessage(detailResp.getMessage());
        resp.setErrorResult(detailResp.getErrorResult());
        resp.setRawJson(detailResp.getRawJson());
        resp.setData(toBasicInfo(detailResp.getData()));
        return resp;
    }

    /**
     * 员工信息详情 V2 → 员工基本信息契约
     *
     * <p>数据源已切换为详情 V2（字段为基本信息接口的超集）：{@code staffId} 取 V2 的 {@code id}，
     * {@code lastUpdateDate} 置空（V2 无同义字段且链路无消费方），
     * {@code directLeaderNo} 由上级信息解析（行政汇报优先）。</p>
     *
     * @param detail 员工信息详情 V2 数据；为 null 时返回 null
     * @return 员工基本信息契约对象
     */
    private IhrStaffBasicInfo toBasicInfo(IhrStaffDetailV2 detail) {
        if (detail == null) {
            return null;
        }
        IhrStaffBasicInfo basic = new IhrStaffBasicInfo();
        basic.setStaffId(detail.getId());
        basic.setStaffNo(detail.getStaffNo());
        basic.setStaffName(detail.getStaffName());
        basic.setEnglishName(detail.getEnglishName());
        basic.setNickName(detail.getNickName());
        basic.setMobileNo(detail.getMobileNo());
        basic.setEmail(detail.getEmail());
        basic.setWorkEmail(detail.getWorkEmail());
        basic.setWorkPhone(detail.getWorkPhone());
        basic.setStaffStatus(detail.getStaffStatus());
        basic.setIdCardType(detail.getIdCardType());
        basic.setIdCardNo(detail.getIdCardNo());
        basic.setDepartmentId(detail.getDepartmentId());
        basic.setDepartmentName(detail.getDepartmentName());
        basic.setPositionId(detail.getPositionId());
        basic.setPositionName(detail.getPositionName());
        basic.setSex(detail.getSex());
        basic.setStaffImageId(detail.getStaffImageId());
        basic.setStaffType(detail.getStaffType());
        basic.setMarryStatus(detail.getMarryStatus());
        basic.setHighestEducation(detail.getHighestEducation());
        basic.setWorkPlace(detail.getWorkPlace());
        basic.setCompanySiteId(detail.getCompanySiteId());
        basic.setCompanySiteName(detail.getCompanySiteName());
        basic.setBirthday(detail.getBirthday());
        basic.setContractBeginDate(detail.getContractBeginDate());
        basic.setContractEndDate(detail.getContractEndDate());
        basic.setEnrollInDate(detail.getEnrollInDate());
        basic.setLeaveDate(detail.getLeaveDate());
        basic.setProbationEndDate(detail.getProbationEndDate());
        basic.setCreatedDate(detail.getCreatedDate());
        basic.setDirectLeaderNo(resolveDirectLeaderNo(detail.getSuperiorsInfo()));
        return basic;
    }

    /**
     * 解析直属领导：行政汇报人优先，否则取第一位上级
     *
     * <p>V2 文档未展开 {@code superiorsInfo} 子字段，按 ESB 人员同步脚本口径
     * 读取 {@code superiorId} 与 {@code reportToType}；无上级时返回 null。</p>
     *
     * @param superiorsInfo 上级信息列表，可为空
     * @return 直属领导 iHR 员工 ID
     */
    private String resolveDirectLeaderNo(List<Map<String, Object>> superiorsInfo) {
        if (CollectionUtils.isEmpty(superiorsInfo)) {
            return null;
        }
        String firstSuperiorId = null;
        for (Map<String, Object> item : superiorsInfo) {
            Object superiorId = item.get("superiorId");
            String value = superiorId == null ? null : String.valueOf(superiorId);
            if (firstSuperiorId == null) {
                firstSuperiorId = value;
            }
            if (IhrStaffConstants.REPORT_TO_TYPE_ADMIN.equals(String.valueOf(item.get("reportToType")))) {
                return value;
            }
        }
        return firstSuperiorId;
    }

    @Override
    public IhrStaffDetailV2Response fetchStaffDetailV2(String staffId) {
        if (!StringUtils.hasText(staffId)) {
            log.info("【{}】fetchStaffDetailV2 终止, reason=staffId 为空", BIZ);
            throw new BizException(ResultCode.PARAM_ERROR, "staffId 不能为空");
        }

        String accessToken = ihrTokenService.getAccessToken();
        IhrStaffDetailV2Response resp;
        try {
            resp = ihrStaffClient.fetchStaffDetailV2(accessToken, staffId);
        } catch (HttpStatusCodeException e) {
            if (e.getStatusCode() == HttpStatus.UNAUTHORIZED || e.getStatusCode() == HttpStatus.FORBIDDEN) {
                log.info("【{}】HTTP {}, 强制刷新 token 后重试, staffId={}", BIZ, e.getStatusCode().value(), staffId);
                accessToken = ihrTokenService.forceRefresh();
                resp = ihrStaffClient.fetchStaffDetailV2(accessToken, staffId);
            } else {
                log.info("【{}】HTTP 调用终止, status={}, staffId={}", BIZ, e.getStatusCode().value(), staffId);
                throw e;
            }
        } catch (RestClientException e) {
            log.info("【{}】HTTP 调用终止, staffId={}, reason={}", BIZ, staffId, e.getMessage());
            throw e;
        }

        if (resp == null || !resp.isSuccess()) {
            log.info("【{}】接口终止, staffId={}, code={}, message={}", BIZ, staffId, resp == null ? "null" : resp.getCode(), resp == null ? "空响应" : resp.getMessage());
            throw new BizException(ResultCode.INTEGRATION_ERROR, "IHR 员工信息详情V2拉取失败: staffId=" + staffId
                    + ", code=" + (resp == null ? "null" : resp.getCode()) + ", message=" + (resp == null ? "空响应" : resp.getMessage()));
        }

        if (resp.getData() == null) {
            log.info("【{}】fetchStaffDetailV2 返回空 data, staffId={}, reason=响应无 data", BIZ, staffId);
        }
        return resp;
    }

    @Override
    public IhrStaffBooleanResponse updateStaffBasicInfo(String staffId, IhrStaffUpdateBasicInfoRequest requestBody) {
        if (!StringUtils.hasText(staffId)) {
            throw new BizException(ResultCode.PARAM_ERROR, "staffId 不能为空");
        }
        if (requestBody == null) {
            throw new BizException(ResultCode.PARAM_ERROR, "requestBody 不能为空");
        }
        return callBooleanWithTokenRetry(
                token -> ihrStaffClient.updateStaffBasicInfo(token, staffId, requestBody),
                "修改员工基础信息", "staffId=" + staffId);
    }

    @Override
    public IhrStaffBooleanResponse createStaffEducationV2(IhrStaffEducationCreateV2Request requestBody) {
        if (requestBody == null || !StringUtils.hasText(requestBody.getStaffId())) {
            throw new BizException(ResultCode.PARAM_ERROR, "staffId 不能为空");
        }
        if (!StringUtils.hasText(requestBody.getSchoolName())
                || !StringUtils.hasText(requestBody.getEntryDate())
                || !StringUtils.hasText(requestBody.getGraduateDate())
                || !StringUtils.hasText(requestBody.getMajor())) {
            throw new BizException(ResultCode.PARAM_ERROR, "学校/入校/结业/专业为必填");
        }
        return callBooleanWithTokenRetry(
                token -> ihrStaffClient.createEducationV2(token, requestBody),
                "创建教育经历v2", "staffId=" + requestBody.getStaffId());
    }

    private IhrStaffBooleanResponse callBooleanWithTokenRetry(
            java.util.function.Function<String, IhrStaffBooleanResponse> call,
            String action,
            String bizKey) {
        String accessToken = ihrTokenService.getAccessToken();
        IhrStaffBooleanResponse resp;
        try {
            resp = call.apply(accessToken);
        } catch (HttpStatusCodeException e) {
            if (e.getStatusCode() == HttpStatus.UNAUTHORIZED || e.getStatusCode() == HttpStatus.FORBIDDEN) {
                log.info("【{}】HTTP {}, 强制刷新 token 后重试, action={}, {}", BIZ, e.getStatusCode().value(), action, bizKey);
                accessToken = ihrTokenService.forceRefresh();
                resp = call.apply(accessToken);
            } else {
                log.info("【{}】HTTP 调用终止, action={}, {}, status={}", BIZ, action, bizKey, e.getStatusCode().value());
                throw e;
            }
        } catch (RestClientException e) {
            log.info("【{}】HTTP 调用终止, action={}, {}, reason={}", BIZ, action, bizKey, e.getMessage());
            throw e;
        }
        if (resp == null || !resp.isSuccess()) {
            throw new BizException(ResultCode.INTEGRATION_ERROR,
                    "IHR " + action + "失败: " + bizKey
                            + ", code=" + (resp == null ? "null" : resp.getCode())
                            + ", message=" + (resp == null ? "空响应" : resp.getMessage()));
        }
        return resp;
    }

    // ==================== 单页拉取 + 401 刷新重试（3 类响应独立实现） ====================

    /**
     * 拉取全量员工 ID 清单单页 — 含 401/403 刷新 token 重试与业务失败判定
     */
    private IhrStaffIdsData fetchStaffIdsPageData(String[] tokenHolder, String staffStatus, int pageNo) {
        IhrStaffIdsResponse resp;
        try {
            resp = ihrStaffClient.fetchStaffIdsPage(tokenHolder[0], staffStatus, pageNo);
        } catch (HttpStatusCodeException e) {
            if (e.getStatusCode() == HttpStatus.UNAUTHORIZED || e.getStatusCode() == HttpStatus.FORBIDDEN) {
                log.info("【{}】HTTP {}, 强制刷新 token 后重试, pageNo={}, staffStatus={}", BIZ, e.getStatusCode().value(), pageNo, staffStatus);
                tokenHolder[0] = ihrTokenService.forceRefresh();
                resp = ihrStaffClient.fetchStaffIdsPage(tokenHolder[0], staffStatus, pageNo);
            } else {
                log.info("【{}】HTTP 调用终止, status={}, pageNo={}, staffStatus={}", BIZ, e.getStatusCode().value(), pageNo, staffStatus);
                throw e;
            }
        } catch (RestClientException e) {
            log.info("【{}】HTTP 调用终止, pageNo={}, staffStatus={}, reason={}", BIZ, pageNo, staffStatus, e.getMessage());
            throw e;
        }

        if (resp == null || !resp.isSuccess()) {
            log.info("【{}】接口终止, pageNo={}, staffStatus={}, code={}, message={}",
                    BIZ, pageNo, staffStatus, resp == null ? "null" : resp.getCode(),
                    resp == null ? "空响应" : resp.getMessage());
            throw new BizException(ResultCode.INTEGRATION_ERROR,
                    "IHR 员工ID清单拉取失败: pageNo=" + pageNo
                            + ", code=" + (resp == null ? "null" : resp.getCode())
                            + ", message=" + (resp == null ? "空响应" : resp.getMessage()));
        }
        return resp.getData();
    }

    /**
     * 拉取新增员工 ID 清单单页 — 含 401/403 刷新 token 重试与业务失败判定
     */
    private IhrStaffIdsData fetchAdditionsPageData(String[] tokenHolder, LocalDate date, int pageNo) {
        IhrStaffIdsResponse resp;
        try {
            resp = ihrStaffClient.fetchAddedStaffIdsPage(tokenHolder[0], date, pageNo);
        } catch (HttpStatusCodeException e) {
            if (e.getStatusCode() == HttpStatus.UNAUTHORIZED || e.getStatusCode() == HttpStatus.FORBIDDEN) {
                log.info("【{}】HTTP {}, 强制刷新 token 后重试, pageNo={}, date={}", BIZ, e.getStatusCode().value(), pageNo, date);
                tokenHolder[0] = ihrTokenService.forceRefresh();
                resp = ihrStaffClient.fetchAddedStaffIdsPage(tokenHolder[0], date, pageNo);
            } else {
                log.info("【{}】HTTP 调用终止, status={}, pageNo={}, date={}", BIZ, e.getStatusCode().value(), pageNo, date);
                throw e;
            }
        } catch (RestClientException e) {
            log.info("【{}】HTTP 调用终止, pageNo={}, date={}, reason={}", BIZ, pageNo, date, e.getMessage());
            throw e;
        }

        if (resp == null || !resp.isSuccess()) {
            log.info("【{}】接口终止, pageNo={}, date={}, code={}, message={}",
                    BIZ, pageNo, date, resp == null ? "null" : resp.getCode(),
                    resp == null ? "空响应" : resp.getMessage());
            throw new BizException(ResultCode.INTEGRATION_ERROR,
                    "IHR 新增员工ID清单拉取失败: pageNo=" + pageNo + ", date=" + date
                            + ", code=" + (resp == null ? "null" : resp.getCode())
                            + ", message=" + (resp == null ? "空响应" : resp.getMessage()));
        }
        return resp.getData();
    }

    /**
     * 拉取更新员工 ID 清单 V2 单页 — 含 401/403 刷新 token 重试与业务失败判定
     */
    private IhrStaffModificationsData fetchModificationsPageData(String[] tokenHolder, LocalDate date,
                                                                 String staffStatus, int pageNo) {
        IhrStaffModificationsResponse resp;
        try {
            resp = ihrStaffClient.fetchModificationsPage(tokenHolder[0], date, staffStatus, pageNo);
        } catch (HttpStatusCodeException e) {
            if (e.getStatusCode() == HttpStatus.UNAUTHORIZED || e.getStatusCode() == HttpStatus.FORBIDDEN) {
                log.info("【{}】HTTP {}, 强制刷新 token 后重试, pageNo={}, date={}, staffStatus={}",
                        BIZ, e.getStatusCode().value(), pageNo, date, staffStatus);
                tokenHolder[0] = ihrTokenService.forceRefresh();
                resp = ihrStaffClient.fetchModificationsPage(tokenHolder[0], date, staffStatus, pageNo);
            } else {
                log.info("【{}】HTTP 调用终止, status={}, pageNo={}, date={}, staffStatus={}",
                        BIZ, e.getStatusCode().value(), pageNo, date, staffStatus);
                throw e;
            }
        } catch (RestClientException e) {
            log.info("【{}】HTTP 调用终止, pageNo={}, date={}, staffStatus={}, reason={}",
                    BIZ, pageNo, date, staffStatus, e.getMessage());
            throw e;
        }

        if (resp == null || !resp.isSuccess()) {
            log.info("【{}】接口终止, pageNo={}, date={}, staffStatus={}, code={}, message={}",
                    BIZ, pageNo, date, staffStatus,
                    resp == null ? "null" : resp.getCode(),
                    resp == null ? "空响应" : resp.getMessage());
            throw new BizException(ResultCode.INTEGRATION_ERROR,
                    "IHR 更新员工ID清单V2拉取失败: pageNo=" + pageNo + ", date=" + date
                            + ", staffStatus=" + staffStatus
                            + ", code=" + (resp == null ? "null" : resp.getCode())
                            + ", message=" + (resp == null ? "空响应" : resp.getMessage()));
        }
        return resp.getData();
    }

    // ==================== 通用工具方法 ====================

    /**
     * 规范化总页数 — null 或小于 1 时兜底返回 1
     *
     * @param pageInfo 分页信息，可为 null
     * @return 不小于 1 的总页数
     */
    private int resolveTotalPages(IhrPageInfo pageInfo) {
        if (pageInfo == null || pageInfo.getTotalPages() == null || pageInfo.getTotalPages() < 1) {
            return 1;
        }
        return pageInfo.getTotalPages();
    }
}
