package com.cacch.integration.manager.mdm.support;

import com.cacch.integration.common.constant.mdm.MdmCommonConstants;
import com.cacch.integration.common.dto.batch.BatchProcessResult;
import com.cacch.integration.common.enums.mdm.MdmIngestResultEnum;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * MDM 主数据「全量同步」Manager 模板基类
 *
 * <p>固化全量同步编排流程（子类不得改变顺序）：
 * 互斥（防重入）→ 生成批次号 → 拉取源系统全量 → 空清单守卫 → 逐条落库（逐条隔离失败）
 * → 轮末钩子（可选）→ 失败守卫 → 停用比对 → ods/mdm 一致性核对 → 汇总日志。</p>
 *
 * <p>双守卫语义：源系统返回空清单时跳过停用比对（防源系统异常返回空导致误停用全量）；
 * 本轮存在落库失败时跳过停用比对与核对（防个别数据失败被误判为已删除）。</p>
 *
 * <p>本类含 HTTP 拉取，不持有数据库事务；事务边界在子类 {@link #ingestOne} 对应的
 * Service 单条落库方法内。{@link #fullSync()} 为 final：本类无 AOP 代理需求，
 * 子类只需实现钩子，不得覆盖流程。</p>
 *
 * <p>关键节点（源系统拉取、逐条落库存在失败、停用比对、一致性核对）异常或出现差异时，
 * 通过 {@link MdmSyncAlerter} 推送告警；空清单仅记日志不告警。告警不影响同步结果与异常语义。</p>
 *
 * @param <S> 源系统单条数据类型（如 iHR 职级 DTO）
 * @param <V> 一致性核对结果类型
 * @param <R> 对外返回的同步结果类型
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
public abstract class AbstractMdmFullSyncManager<S, V, R> {

    /**
     * 静态 ObjectMapper —— 仅用于逐条重建 rawJson 作贴源留底
     */
    protected static final ObjectMapper MAPPER = JsonMapper.builder().build();

    /**
     * 全量同步互斥标志（防重入，按子类实例隔离）
     */
    private final AtomicBoolean running = new AtomicBoolean();

    /**
     * 触发一轮全量同步（模板方法，流程固化）
     *
     * @return 本轮同步结果
     * @throws BizException 上一轮同步仍在执行中（互斥拒绝）或源系统拉取失败（整轮终止）时抛出
     */
    public final R fullSync() {
        if (!running.compareAndSet(false, true)) {
            log.info("【{}】全量触发被拒绝, reason=上一轮同步仍在执行中", bizName());
            throw new BizException(ResultCode.REQUEST_CONFLICT, "上一轮" + bizName() + "全量同步仍在执行中，请勿重复触发");
        }
        try {
            return doFullSync();
        } finally {
            running.set(false);
        }
    }

    /**
     * 全量同步主体：拉取 → 逐条落库 → 停用比对（守卫）→ 一致性核对 → 汇总
     *
     * @return 本轮同步结果
     */
    private R doFullSync() {
        String etlBatchNo = MdmCommonConstants.buildEtlBatchNo(batchPrefix());
        log.info("【{}】开始本轮全量同步, batchNo={}", bizName(), etlBatchNo);

        List<S> items;
        try {
            items = fetchSource();
        } catch (RuntimeException e) {
            log.info("【{}】源系统拉取终止, 整轮同步失败, batchNo={}, reason={}", bizName(), etlBatchNo, e.getMessage());
            log.error("【{}】源系统拉取失败, batchNo={}", bizName(), etlBatchNo, e);
            alerter().alertSourceFetchFailure(etlBatchNo, e);
            throw e;
        }
        BatchProcessResult<String> result = new BatchProcessResult<>();
        if (CollectionUtils.isEmpty(items)) {
            log.warn("【{}】源系统返回清单为空, 本轮结束并跳过停用比对与核对, reason=需确认源系统是否存在数据, responseNull={}, batchNo={}", bizName(), items == null, etlBatchNo);
            return buildResult(etlBatchNo, result, 0, null);
        }

        Set<String> aliveUuids = new HashSet<>();
        for (S item : items) {
            String uuid = sourceUuid(item);
            if (!StringUtils.hasText(uuid)) {
                log.info("【{}】源数据 uuid 缺失, 跳过该条数据, item={}, batchNo={}", bizName(), item, etlBatchNo);
                result.recordSkip("uuid-missing", "源数据 uuid 缺失");
                continue;
            }
            aliveUuids.add(uuid);
            try {
                // 清单接口无逐条原文，重建单条 JSON 作贴源留底
                String rawJson = MAPPER.writeValueAsString(item);
                MdmIngestResultEnum ingestResult = ingestOne(item, rawJson, etlBatchNo);
                switch (ingestResult) {
                    case INGESTED -> result.recordSuccess(uuid);
                    case SKIPPED_UNCHANGED -> result.recordSkip(uuid, ingestResult.getDesc());
                    default -> {
                        log.info("【{}】未知落库结果按跳过处理, uuid={}, result={}", bizName(), uuid, ingestResult);
                        result.recordSkip(uuid, ingestResult.getDesc());
                    }
                }
            } catch (Exception e) {
                log.info("【{}】单条处理终止, uuid={}, batchNo={}, reason={}", bizName(), uuid, etlBatchNo, e.getMessage());
                log.error("【{}】单条落库失败, uuid={}", bizName(), uuid, e);
                result.recordFailure(uuid, e.getMessage());
            }
        }

        // 轮末钩子（默认空实现）：引用回填、质量门禁复算等需整批数据到齐后才能执行的收尾动作
        doAfterIngest(etlBatchNo);

        // 停用比对与一致性核对（守卫：本轮存在落库失败时整体跳过，防个别数据失败被误判为已删除）
        int disabledCount = 0;
        V verify = null;
        if (result.getFailureCount() > 0) {
            log.info("【{}】本轮存在失败数据, 跳过停用比对与一致性核对, reason=防误停用, 失败数={}, batchNo={}", bizName(), result.getFailureCount(), etlBatchNo);
            alerter().alertIngestFailure(etlBatchNo, result);
        } else {
            disabledCount = doDisableMissing(aliveUuids, etlBatchNo);
            verify = doVerifyWithOds(etlBatchNo);
            if (isConsistent(verify)) {
                log.info("【{}】ods/mdm 一致性核对通过, verify={}", bizName(), verify);
            } else {
                log.warn("【{}】ods/mdm 一致性核对存在差异, verify={}", bizName(), verify);
                alerter().alertVerifyMismatch(etlBatchNo, String.valueOf(verify));
            }
        }

        log.info("【{}】本轮全量同步完成, batchNo={}, 总数={}, 成功={}, 跳过={}, 失败={}, 停用数={}",
                bizName(), etlBatchNo, result.getTotalCount(), result.getSuccessCount(),
                result.getSkipCount(), result.getFailureCount(), disabledCount);
        return buildResult(etlBatchNo, result, disabledCount, verify);
    }

    /**
     * 执行停用比对，异常时告警并原样抛出
     *
     * @param aliveUuids 本轮存活源数据唯一标识集合
     * @param etlBatchNo ETL 批次号
     * @return 停用数量
     */
    private int doDisableMissing(Set<String> aliveUuids, String etlBatchNo) {
        try {
            return disableMissing(aliveUuids, etlBatchNo);
        } catch (RuntimeException e) {
            log.info("【{}】停用比对终止, batchNo={}, reason={}", bizName(), etlBatchNo, e.getMessage());
            log.error("【{}】停用比对失败, batchNo={}", bizName(), etlBatchNo, e);
            alerter().alertDisableMissingFailure(etlBatchNo, e);
            throw e;
        }
    }

    /**
     * 执行一致性核对，异常时告警并原样抛出
     *
     * @param etlBatchNo ETL 批次号
     * @return 核对结果
     */
    private V doVerifyWithOds(String etlBatchNo) {
        try {
            return verifyWithOds();
        } catch (RuntimeException e) {
            log.info("【{}】一致性核对终止, batchNo={}, reason={}", bizName(), etlBatchNo, e.getMessage());
            log.error("【{}】一致性核对失败, batchNo={}", bizName(), etlBatchNo, e);
            alerter().alertVerifyWithOdsFailure(etlBatchNo, e);
            throw e;
        }
    }

    /**
     * 执行轮末钩子，异常时告警但不抛出（不影响同步结果语义）
     *
     * @param etlBatchNo ETL 批次号
     */
    private void doAfterIngest(String etlBatchNo) {
        try {
            afterIngest(etlBatchNo);
        } catch (RuntimeException e) {
            log.info("【{}】轮末钩子终止, batchNo={}, reason={}", bizName(), etlBatchNo, e.getMessage());
            log.error("【{}】轮末钩子执行失败, batchNo={}", bizName(), etlBatchNo, e);
            alerter().alertBackfillFailure(etlBatchNo, e);
        }
    }

    /**
     * 轮末钩子 —— 逐条落库结束后、失败守卫与停用比对之前调用（默认空实现）
     *
     * <p>典型用途：引用回填、数据质量门禁复算等需要整批数据到齐后才能执行的收尾动作。
     * 执行异常由模板兜底（记 ERROR + 告警），不改变本轮同步结果与异常语义。</p>
     *
     * @param etlBatchNo ETL 批次号
     */
    protected void afterIngest(String etlBatchNo) {
    }

    /**
     * 同步告警组件（实现类须自行兜底异常，不得抛出）
     *
     * @return 告警组件
     */
    protected abstract MdmSyncAlerter alerter();

    /**
     * 日志前缀（业务名，如「职级主数据」）
     *
     * @return 业务名
     */
    protected abstract String bizName();

    /**
     * ETL 批次号前缀（如 GRADE）
     *
     * @return 批次号前缀
     */
    protected abstract String batchPrefix();

    /**
     * 拉取源系统全量清单（含 HTTP 调用，不在事务内）
     *
     * @return 全量清单；响应为空时返回 null，清单为空时返回空集合，二者均触发空清单守卫
     * @throws BizException 拉取失败时抛出（整轮终止）
     */
    protected abstract List<S> fetchSource();

    /**
     * 提取源数据唯一标识（iHR uuid），为空时该条数据记跳过
     *
     * @param item 源数据
     * @return 唯一标识，可为 null
     */
    protected abstract String sourceUuid(S item);

    /**
     * 单条落库（事务边界在此方法对应的 Service 实现内）
     *
     * @param item       源数据
     * @param rawJson    重建的单条原文（贴源留底）
     * @param etlBatchNo ETL 批次号
     * @return 落库结果
     */
    protected abstract MdmIngestResultEnum ingestOne(S item, String rawJson, String etlBatchNo);

    /**
     * 停用比对：将不在存活集合内的主数据置停用并写事件
     *
     * @param aliveUuids 本轮拉取到的源数据唯一标识集合
     * @param etlBatchNo ETL 批次号
     * @return 本轮实际停用数量
     */
    protected abstract int disableMissing(Set<String> aliveUuids, String etlBatchNo);

    /**
     * ods 与 mdm 一致性核对
     *
     * @return 核对结果（非 null）
     */
    protected abstract V verifyWithOds();

    /**
     * 判断核对结果是否一致（双向差集为空且两侧计数一致）
     *
     * @param verify 核对结果
     * @return true 表示一致
     */
    protected abstract boolean isConsistent(V verify);

    /**
     * 组装对外返回的同步结果
     *
     * @param etlBatchNo    ETL 批次号
     * @param ingest        逐条落库统计（明细主体为源数据唯一标识）
     * @param disabledCount 停用数量（守卫跳过时为 0）
     * @param verify        核对结果（守卫跳过时为 null）
     * @return 同步结果
     */
    protected abstract R buildResult(String etlBatchNo, BatchProcessResult<String> ingest, int disabledCount, V verify);
}
