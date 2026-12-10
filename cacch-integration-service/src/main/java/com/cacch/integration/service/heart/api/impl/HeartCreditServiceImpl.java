package com.cacch.integration.service.heart.api.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.cacch.integration.common.constant.heart.HeartOrderLogConstants;
import com.cacch.integration.common.constant.heart.HeartPoProcessStatusConstants;
import com.cacch.integration.common.constant.nc.NcViewConstants;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.entity.heart.HeartPoDO;
import com.cacch.integration.integration.nc.client.dto.NcViewQueryData;
import com.cacch.integration.mapper.heart.HeartPoMapper;
import com.cacch.integration.service.heart.api.IHeartCreditService;
import com.cacch.integration.service.nc.api.INcViewQueryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Heart 客户 PO 客户信用余额服务实现
 *
 * <p>复用 NC 视图查询服务（含 Token 获取与失败告警），只负责余额字段解析与 PO 回写。
 * 查询失败不吞异常，由流程编排记录 {@code fail_reason} 并发送企微告警。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HeartCreditServiceImpl implements IHeartCreditService {

    private static final String LOG_BIZ = HeartOrderLogConstants.LOG_BIZ;

    /**
     * 余额保留位数，与 customer_balance NUMERIC(18,2) 一致
     */
    private static final int BALANCE_SCALE = 2;

    private final HeartPoMapper heartPoMapper;

    private final INcViewQueryService ncViewQueryService;

    @Override
    public String resolveAndSaveCredit(Long poId) {
        if (poId == null) {
            log.info("【{}】信用余额查询终止：poId 为空", LOG_BIZ);
            throw new BizException(ResultCode.PARAM_MISSING, "poId 不能为空");
        }
        HeartPoDO po = heartPoMapper.selectById(poId);
        if (po == null) {
            log.info("【{}】信用余额查询终止：PO 不存在, poId={}", LOG_BIZ, poId);
            throw new BizException(ResultCode.PARAM_INVALID, "PO 不存在, poId=" + poId);
        }
        // 建单失败的 PO 重新处理时复用已获取的余额，避免重复调用 NC 接口
        BigDecimal balance = po.getCustomerBalance() != null ? po.getCustomerBalance() : queryCreditBalance(po);
        if (po.getCustomerBalance() != null) {
            log.info("【{}】客户信用余额复用已有值, 跳过 NC 查询, poId={}, poNo={}", LOG_BIZ, poId, po.getPoNo());
        }
        // 兼容进程中断后状态已推进到 CREDIT_RESOLVED 的重入场景，允许同状态覆盖刷新余额
        int rows = heartPoMapper.update(null, Wrappers.<HeartPoDO>lambdaUpdate()
                .eq(HeartPoDO::getId, poId)
                .in(HeartPoDO::getProcessStatus,
                        HeartPoProcessStatusConstants.PORT_RESOLVED,
                        HeartPoProcessStatusConstants.CREDIT_RESOLVED)
                .set(HeartPoDO::getCustomerBalance, balance)
                .set(HeartPoDO::getProcessStatus, HeartPoProcessStatusConstants.CREDIT_RESOLVED)
                .set(HeartPoDO::getFailReason, null)
                .set(HeartPoDO::getUpdatedAt, LocalDateTime.now()));
        if (rows == 0) {
            String expected = HeartPoProcessStatusConstants.PORT_RESOLVED + " 或 "
                    + HeartPoProcessStatusConstants.CREDIT_RESOLVED;
            log.info("【{}】信用余额回写终止：PO 处理状态不在预期范围, poId={}, poNo={}, processStatus={}, 预期状态={}",
                    LOG_BIZ, poId, po.getPoNo(), po.getProcessStatus(), expected);
            throw new BizException(ResultCode.PARAM_INVALID, "PO 处理状态为 " + po.getProcessStatus() + ", 预期 " + expected
                    + ", 无法回写信用余额, poNo=" + po.getPoNo());
        }
        log.info("【{}】客户信用余额回写完成, poId={}, poNo={}, customerBalance={}",
                LOG_BIZ, poId, po.getPoNo(), balance.toPlainString());
        return null;
    }

    /**
     * 调用 NC 视图查询客户信用余额
     *
     * @param po PO 主表，用于日志定位
     * @return 单位元的信用余额
     * @throws BizException 查询无数据、余额字段缺失或无法解析时抛出
     */
    private BigDecimal queryCreditBalance(HeartPoDO po) {
        NcViewQueryData data = ncViewQueryService.query(NcViewConstants.CREDIT_BALANCE_USERCODE,
                NcViewConstants.CREDIT_BALANCE_VIEW, NcViewConstants.CREDIT_BALANCE_CUSTOMER_CODE,
                NcViewConstants.DEFAULT_PAGE_NUM, NcViewConstants.DEFAULT_PAGE_SIZE);
        List<Map<String, Object>> records = data == null ? null : data.getRecords();
        if (CollectionUtils.isEmpty(records) || records.getFirst() == null) {
            log.info("【{}】信用余额查询无数据, 阻断建单, poId={}, poNo={}, viewname={}",
                    LOG_BIZ, po.getId(), po.getPoNo(), NcViewConstants.CREDIT_BALANCE_VIEW);
            throw new BizException(ResultCode.INTEGRATION_ERROR,
                    "NC 客户信用余额查询无数据, poNo=" + po.getPoNo());
        }
        Map<String, Object> record = records.getFirst();
        Object value = record.get(NcViewConstants.CREDIT_BALANCE_FIELD);
        if (value == null) {
            log.info("【{}】信用余额字段缺失, 阻断建单, poId={}, poNo={}, field={}, keys={}",
                    LOG_BIZ, po.getId(), po.getPoNo(), NcViewConstants.CREDIT_BALANCE_FIELD, record.keySet());
            throw new BizException(ResultCode.INTEGRATION_ERROR,
                    "NC 客户信用余额字段缺失: " + NcViewConstants.CREDIT_BALANCE_FIELD
                            + ", poNo=" + po.getPoNo());
        }
        try {
            return new BigDecimal(String.valueOf(value).trim()).setScale(BALANCE_SCALE, RoundingMode.HALF_UP);
        } catch (NumberFormatException e) {
            log.info("【{}】信用余额解析失败, 阻断建单, poId={}, poNo={}, value={}",
                    LOG_BIZ, po.getId(), po.getPoNo(), value);
            throw new BizException(ResultCode.INTEGRATION_ERROR,
                    "NC 客户信用余额解析失败: " + value + ", poNo=" + po.getPoNo());
        }
    }
}
