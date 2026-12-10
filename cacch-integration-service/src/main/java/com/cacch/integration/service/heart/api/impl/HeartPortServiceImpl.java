package com.cacch.integration.service.heart.api.impl;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.cacch.integration.common.constant.heart.HeartPoParseConstants;
import com.cacch.integration.common.constant.heart.HeartPoProcessStatusConstants;
import com.cacch.integration.common.constant.heart.HeartPortConstants;
import com.cacch.integration.common.constant.heart.HeartPortLogConstants;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.entity.heart.HeartPoDO;
import com.cacch.integration.integration.crm.client.dto.CrmCustomObjectQueryRequest;
import com.cacch.integration.integration.crm.client.dto.CrmCustomObjectQueryResponse;
import com.cacch.integration.integration.crm.client.dto.CrmQueryFilter;
import com.cacch.integration.integration.crm.client.dto.CrmQueryGroup;
import com.cacch.integration.mapper.heart.HeartPoMapper;
import com.cacch.integration.service.crm.api.ICrmCustomObjectService;
import com.cacch.integration.service.heart.api.IHeartPortService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Heart 客户 PO 港口解析服务实现
 *
 * <p>启运港关键字取自 PO 主表的 {@code port_of_loading}，查询勤策 {@code object_yEQGF__c} 得到对象 ID；
 * 目的港为空时改用 {@code destination_name}（目的地）作为关键字查询同一对象，
 * 命中后回写港口名称与对象 ID；目的地按 {@code destination_name} 查询 {@code object_65Zui__c} 得到对象 ID。
 * 幂等策略：已存在对象 ID 的项跳过查询；回写以「该列仍为空」为条件，
 * 并发场景下重查并复用已写入值。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HeartPortServiceImpl implements IHeartPortService {

    private final HeartPoMapper heartPoMapper;

    private final ICrmCustomObjectService crmCustomObjectService;

    @Override
    public String resolveAndSavePorts(Long poId) {
        if (poId == null) {
            log.info("【{}】港口解析终止, reason=poId为空", HeartPortLogConstants.LOG_BIZ);
            throw new BizException(ResultCode.PARAM_MISSING, "poId 不能为空");
        }
        HeartPoDO po = heartPoMapper.selectById(poId);
        if (po == null) {
            log.info("【{}】港口解析终止, reason=PO不存在, poId={}", HeartPortLogConstants.LOG_BIZ, poId);
            throw new BizException(ResultCode.PARAM_INVALID, "PO 不存在, poId=" + poId);
        }
        boolean loadingMissing = !StringUtils.hasText(po.getPortOfLoadingId());
        boolean dischargeMissing = !StringUtils.hasText(po.getPortOfDischargeId());
        boolean destinationMissing = !StringUtils.hasText(po.getDestinationId());
        if (!loadingMissing && !dischargeMissing && !destinationMissing) {
            log.info("【{}】港口与目的地解析复用已有对象ID, poId={}, loadingId={}, dischargeId={}, destinationId={}",
                    HeartPortLogConstants.LOG_BIZ, poId, po.getPortOfLoadingId(), po.getPortOfDischargeId(),
                    po.getDestinationId());
            advanceToPortResolved(poId);
            return null;
        }

        Map<String, Object> loadingRecord = loadingMissing
                ? queryObjectRecord(HeartPortConstants.OBJECT_KEY_PORT, po.getPortOfLoading(),
                HeartPortConstants.PORT_TYPE_LOADING) : null;
        String loadingId = loadingRecord == null ? null
                : toText(loadingRecord.get(HeartPortConstants.RESPONSE_FIELD_ID));
        String dischargeId = null;
        String dischargeName = null;
        if (dischargeMissing) {
            List<String> keywords = new ArrayList<>();
            boolean portTextMissing = !StringUtils.hasText(po.getPortOfDischarge());
            if (!portTextMissing) {
                keywords.add(po.getPortOfDischarge().trim());
            }
            if (StringUtils.hasText(po.getDestinationName())) {
                String destinationName = po.getDestinationName().trim();
                if (!keywords.contains(destinationName)) {
                    keywords.add(destinationName);
                }
            }
            for (int index = 0; index < keywords.size(); index++) {
                String keyword = keywords.get(index);
                if (index > 0) {
                    log.info("【{}】目的港原文未匹配, 改用目的地查询港口对象, poId={}, portOfDischarge={}, destinationName={}",
                            HeartPortLogConstants.LOG_BIZ, poId, po.getPortOfDischarge(), keyword);
                } else if (portTextMissing) {
                    log.info("【{}】目的港为空, 改用目的地查询港口对象, poId={}, destinationName={}",
                            HeartPortLogConstants.LOG_BIZ, poId, keyword);
                }
                Map<String, Object> record = queryObjectRecord(HeartPortConstants.OBJECT_KEY_PORT, keyword,
                        HeartPortConstants.PORT_TYPE_DISCHARGE);
                if (record != null) {
                    dischargeId = toText(record.get(HeartPortConstants.RESPONSE_FIELD_ID));
                    dischargeName = toText(record.get(HeartPortConstants.RESPONSE_FIELD_NAME));
                    break;
                }
            }
        }
        String destinationId = destinationMissing
                ? resolveDestinationObjectId(po.getDestinationName()) : null;

        if (loadingId != null) {
            updateLoadingPortId(poId, loadingId);
        }
        if (dischargeId != null) {
            updateDischargePort(poId, dischargeId, dischargeName);
        }
        if (destinationId != null) {
            updateDestinationId(poId, destinationId);
        }

        HeartPoDO latest = heartPoMapper.selectById(poId);
        List<String> reasons = new ArrayList<>();
        if (latest == null || !StringUtils.hasText(latest.getPortOfLoadingId())) {
            reasons.add(HeartPortConstants.REMARK_LOADING_PORT_UNMATCHED);
        }
        if (latest == null || !StringUtils.hasText(latest.getPortOfDischargeId())) {
            reasons.add(HeartPortConstants.REMARK_DISCHARGE_PORT_UNMATCHED);
        }
        if (latest == null || !StringUtils.hasText(latest.getDestinationId())) {
            reasons.add(HeartPortConstants.REMARK_DESTINATION_UNMATCHED);
        }
        if (!reasons.isEmpty()) {
            String reason = String.join(HeartPoParseConstants.WARNING_SEPARATOR, reasons);
            appendRemark(poId, reason);
            log.info("【{}】港口/目的地未匹配, 已记录备注等待重试, poId={}, reason={}",
                    HeartPortLogConstants.LOG_BIZ, poId, reason);
            return reason;
        }
        advanceToPortResolved(poId);
        log.info("【{}】港口与目的地解析完成, poId={}, loadingId={}, dischargeId={}, destinationId={}",
                HeartPortLogConstants.LOG_BIZ, poId, latest.getPortOfLoadingId(), latest.getPortOfDischargeId(),
                latest.getDestinationId());
        return null;
    }

    /**
     * 追加港口解析未匹配备注
     *
     * <p>备注已包含相同内容时跳过，保证重复执行不重复追加。</p>
     *
     * @param poId   PO 主键
     * @param reason 未匹配原因
     */
    private void appendRemark(Long poId, String reason) {
        HeartPoDO latest = heartPoMapper.selectById(poId);
        if (latest == null) {
            return;
        }
        String remark = latest.getRemark();
        if (StringUtils.hasText(remark) && remark.contains(reason)) {
            return;
        }
        String merged = StringUtils.hasText(remark)
                ? remark + HeartPoParseConstants.WARNING_SEPARATOR + reason
                : reason;
        int rows = heartPoMapper.update(null, Wrappers.<HeartPoDO>lambdaUpdate()
                .eq(HeartPoDO::getId, poId)
                .set(HeartPoDO::getRemark, merged)
                .set(HeartPoDO::getUpdatedAt, LocalDateTime.now()));
        log.info("【{}】追加港口解析备注, poId={}, rows={}, remark={}",
                HeartPortLogConstants.LOG_BIZ, poId, rows, merged);
    }

    /**
     * 三项对象 ID 均已回写后，将 PO 推进为 PORT_RESOLVED
     *
     * <p>PO 处理状态已推进（建单失败后重试再次进入）时无需重复推进；处理状态早于 SERIAL_NUMBERED 时抛出业务异常，
     * 避免状态未推进却按成功返回，导致后续步骤报出与根因不符的提示。</p>
     *
     * @param poId PO 主键
     * @throws BizException PO 处理状态早于 SERIAL_NUMBERED，无法推进到 PORT_RESOLVED
     */
    private void advanceToPortResolved(Long poId) {
        int rows = heartPoMapper.update(null, Wrappers.<HeartPoDO>lambdaUpdate()
                .eq(HeartPoDO::getId, poId)
                .eq(HeartPoDO::getProcessStatus, HeartPoProcessStatusConstants.SERIAL_NUMBERED)
                .set(HeartPoDO::getProcessStatus, HeartPoProcessStatusConstants.PORT_RESOLVED)
                .set(HeartPoDO::getUpdatedAt, LocalDateTime.now()));
        log.info("【{}】港口解析推进状态, poId={}, status={}, rows={}", HeartPortLogConstants.LOG_BIZ,
                poId, HeartPoProcessStatusConstants.PORT_RESOLVED, rows);
        if (rows > 0) {
            return;
        }
        HeartPoDO latest = heartPoMapper.selectById(poId);
        String status = latest == null ? null : latest.getProcessStatus();
        List<String> advancedStatuses = List.of(
                HeartPoProcessStatusConstants.PORT_RESOLVED,
                HeartPoProcessStatusConstants.CREDIT_RESOLVED,
                HeartPoProcessStatusConstants.CREATING,
                HeartPoProcessStatusConstants.ORDER_CREATED,
                HeartPoProcessStatusConstants.MANUAL_REVIEW);
        if (status != null && advancedStatuses.contains(status)) {
            log.info("【{}】港口解析状态已推进, 无需重复推进, poId={}, processStatus={}",
                    HeartPortLogConstants.LOG_BIZ, poId, status);
            return;
        }
        throw new BizException(ResultCode.PARAM_INVALID,
                "PO 处理状态为 " + status + ", 预期 " + HeartPoProcessStatusConstants.SERIAL_NUMBERED
                        + ", 无法推进到 " + HeartPoProcessStatusConstants.PORT_RESOLVED + ", poId=" + poId);
    }

    @Override
    public String resolvePortObjectId(String portName, String portType) {
        Map<String, Object> record = queryObjectRecord(HeartPortConstants.OBJECT_KEY_PORT, portName, portType);
        return record == null ? null : toText(record.get(HeartPortConstants.RESPONSE_FIELD_ID));
    }

    @Override
    public String resolvePortName(String portName, String portType) {
        Map<String, Object> record = queryObjectRecord(HeartPortConstants.OBJECT_KEY_PORT, portName, portType);
        return record == null ? null : toText(record.get(HeartPortConstants.RESPONSE_FIELD_NAME));
    }

    @Override
    public String resolveDestinationObjectId(String destinationName) {
        Map<String, Object> record = queryObjectRecord(HeartPortConstants.OBJECT_KEY_DESTINATION, destinationName,
                HeartPortConstants.PORT_TYPE_DESTINATION);
        return record == null ? null : toText(record.get(HeartPortConstants.RESPONSE_FIELD_ID));
    }

    /**
     * 按名称关键字查询勤策自定义对象记录
     *
     * @param objectKey 自定义对象 key
     * @param nameInput 名称关键字
     * @param typeLabel 类型标识（启运港 / 目的港 / 目的地），仅用于日志
     * @return 唯一匹配记录，未匹配时返回 {@code null}
     */
    private Map<String, Object> queryObjectRecord(String objectKey, String nameInput, String typeLabel) {
        if (!StringUtils.hasText(nameInput)) {
            log.info("【{}】{}未匹配到对象, reason=名称为空", HeartPortLogConstants.LOG_BIZ, typeLabel);
            return null;
        }
        String keyword = nameInput.trim();
        CrmCustomObjectQueryRequest request = new CrmCustomObjectQueryRequest();
        request.setObjectKey(objectKey);
        request.setPage(HeartPortConstants.DEFAULT_PAGE);
        request.setRows(HeartPortConstants.DEFAULT_ROWS);
        request.setQueryGroup(List.of(CrmQueryGroup.builder()
                .filters(List.of(CrmQueryFilter.builder()
                        .fieldKey(HeartPortConstants.FIELD_NAME)
                        .operator(HeartPortConstants.OPERATOR_LIKE)
                        .fieldValues(List.of(keyword))
                        .build()))
                .build()));

        log.info("【{}】查询{}对象ID, keyword={}", HeartPortLogConstants.LOG_BIZ, typeLabel, keyword);
        try {
            CrmCustomObjectQueryResponse response = crmCustomObjectService.queryObjectData(request);
            Map<String, Object> matched = matchRecord(response.getResponseData(), keyword, typeLabel);
            if (matched == null) {
                return null;
            }
            String id = toText(matched.get(HeartPortConstants.RESPONSE_FIELD_ID));
            if (!StringUtils.hasText(id)) {
                log.info("【{}】{}未匹配到对象, reason=匹配记录缺少id, keyword={}",
                        HeartPortLogConstants.LOG_BIZ, typeLabel, keyword);
                return null;
            }
            log.info("【{}】{}对象ID解析成功, keyword={}, id={}, name={}", HeartPortLogConstants.LOG_BIZ,
                    typeLabel, keyword, id, toText(matched.get(HeartPortConstants.RESPONSE_FIELD_NAME)));
            return matched;
        } catch (BizException e) {
            log.error("【{}】{}解析终止, keyword={}, reason={}",
                    HeartPortLogConstants.LOG_BIZ, typeLabel, keyword, e.getMessage());
            throw e;
        } catch (RestClientException e) {
            throw new BizException(ResultCode.INTEGRATION_ERROR, typeLabel + "查询调用失败: " + e.getMessage(), e);
        }
    }

    /**
     * 按「该列仍为空」为条件回写启运港对象 ID，避免覆盖并发写入值
     *
     * @param poId     PO 主键
     * @param objectId 港口对象 ID
     */
    private void updateLoadingPortId(Long poId, String objectId) {
        int rows = heartPoMapper.update(null, Wrappers.<HeartPoDO>lambdaUpdate()
                .eq(HeartPoDO::getId, poId)
                .and(w -> w.isNull(HeartPoDO::getPortOfLoadingId).or().eq(HeartPoDO::getPortOfLoadingId, ""))
                .set(HeartPoDO::getPortOfLoadingId, objectId)
                .set(HeartPoDO::getUpdatedAt, LocalDateTime.now()));
        log.info("【{}】回写{}对象ID, poId={}, objectId={}, rows={}", HeartPortLogConstants.LOG_BIZ,
                HeartPortConstants.PORT_TYPE_LOADING, poId, objectId, rows);
    }

    /**
     * 按「该列仍为空」为条件回写目的港名称与对象 ID
     *
     * @param poId     PO 主键
     * @param objectId 港口对象 ID
     * @param portName 命中的港口名称
     */
    private void updateDischargePort(Long poId, String objectId, String portName) {
        LambdaUpdateWrapper<HeartPoDO> wrapper = Wrappers.<HeartPoDO>lambdaUpdate()
                .eq(HeartPoDO::getId, poId)
                .and(w -> w.isNull(HeartPoDO::getPortOfDischargeId).or().eq(HeartPoDO::getPortOfDischargeId, ""))
                .set(HeartPoDO::getPortOfDischargeId, objectId)
                .set(HeartPoDO::getUpdatedAt, LocalDateTime.now());
        if (StringUtils.hasText(portName)) {
            wrapper.set(HeartPoDO::getPortOfDischarge, portName);
        }
        int rows = heartPoMapper.update(null, wrapper);
        log.info("【{}】回写{}对象ID, poId={}, portName={}, objectId={}, rows={}", HeartPortLogConstants.LOG_BIZ,
                HeartPortConstants.PORT_TYPE_DISCHARGE, poId, portName, objectId, rows);
    }

    /**
     * 按「该列仍为空」为条件回写目的地对象 ID，避免覆盖并发写入值
     *
     * @param poId     PO 主键
     * @param objectId 目的地对象 ID
     */
    private void updateDestinationId(Long poId, String objectId) {
        int rows = heartPoMapper.update(null, Wrappers.<HeartPoDO>lambdaUpdate()
                .eq(HeartPoDO::getId, poId)
                .and(w -> w.isNull(HeartPoDO::getDestinationId).or().eq(HeartPoDO::getDestinationId, ""))
                .set(HeartPoDO::getDestinationId, objectId)
                .set(HeartPoDO::getUpdatedAt, LocalDateTime.now()));
        log.info("【{}】回写{}对象ID, poId={}, objectId={}, rows={}", HeartPortLogConstants.LOG_BIZ,
                HeartPortConstants.PORT_TYPE_DESTINATION, poId, objectId, rows);
    }

    /**
     * 从查询结果中确定唯一匹配记录
     *
     * <p>优先取名称精确匹配（忽略大小写）；无精确匹配且结果仅一条时取该条；
     * 其余情况视为无法唯一确定，返回 {@code null}，由调用方记录备注。</p>
     *
     * @param records   查询结果
     * @param keyword   名称关键字
     * @param typeLabel 类型标识（启运港 / 目的港 / 目的地）
     * @return 唯一匹配记录，无法唯一确定时返回 {@code null}
     */
    private Map<String, Object> matchRecord(List<Map<String, Object>> records, String keyword, String typeLabel) {
        if (records == null || records.isEmpty()) {
            log.info("【{}】{}未匹配到对象, reason=未查询到匹配记录, keyword={}",
                    HeartPortLogConstants.LOG_BIZ, typeLabel, keyword);
            return null;
        }
        List<Map<String, Object>> exact = records.stream()
                .filter(record -> keyword.equalsIgnoreCase(toText(record.get(HeartPortConstants.RESPONSE_FIELD_NAME))))
                .toList();
        if (exact.size() == 1) {
            return exact.getFirst();
        }
        if (records.size() == 1) {
            return records.getFirst();
        }
        log.info("【{}】{}未匹配到对象, reason=匹配多条且无唯一精确匹配, keyword={}, count={}",
                HeartPortLogConstants.LOG_BIZ, typeLabel, keyword, records.size());
        return null;
    }

    /**
     * 提取字段文本值，兼容标量、{@code {value/label/name}} 对象与数组三种形态
     *
     * @param value 原始字段值
     * @return 文本值，无法提取时返回 null
     */
    private String toText(Object value) {
        switch (value) {
            case null -> {
                return null;
            }
            case Map<?, ?> map -> {
                for (String key : List.of("value", "label", "name")) {
                    if (map.get(key) != null) {
                        return toText(map.get(key));
                    }
                }
                return null;
            }
            case List<?> list -> {
                return list.isEmpty() ? null : toText(list.getFirst());
            }
            default -> {
            }
        }
        return String.valueOf(value);
    }
}
