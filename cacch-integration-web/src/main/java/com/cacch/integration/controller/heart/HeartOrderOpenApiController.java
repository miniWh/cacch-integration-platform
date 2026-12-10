package com.cacch.integration.controller.heart;

import com.cacch.integration.common.dto.heart.HeartOrderBatchSubmitResult;
import com.cacch.integration.common.result.Result;
import com.cacch.integration.convert.heart.HeartOrderConverter;
import com.cacch.integration.dto.heart.request.HeartOrderSubmitRequest;
import com.cacch.integration.dto.heart.vo.HeartOrderBatchSubmitVO;
import com.cacch.integration.manager.heart.api.IHeartOrderCommitManager;
import com.cacch.integration.manager.heart.api.IHeartOrderFlowManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

/**
 * Heart 客户 PO 订单对外接口
 *
 * <p>邮箱、附件、CRM 等参数全部取平台配置（{@code heart.*}）。订单解析由 {@link IHeartOrderFlowManager} 编排，
 * 订单提交由 {@link IHeartOrderCommitManager} 编排，Controller 只做转发与返回体转换。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/heart/orders")
@RequiredArgsConstructor
public class HeartOrderOpenApiController {

    private final IHeartOrderFlowManager heartOrderFlowManager;

    private final IHeartOrderCommitManager heartOrderCommitManager;

    private final HeartOrderConverter heartOrderConverter;

    /**
     * 触发 Heart PO 订单解析（解析邮件并将字段写入「待建订单」在线表格，不落库）
     *
     * <p>返回整体状态与单条明细；{@code hasMore=true} 时建议立即再次调用以消化积压。</p>
     *
     * <p>时间范围仅作用于邮件拉取入库，为空时取当天 {@code 00:00:00} 至 {@code 23:59:59}。</p>
     *
     * @param request 邮件拉取时间范围，可为空
     * @return 批量解析结果
     */
    @PostMapping("/parse")
    public Result<HeartOrderBatchSubmitVO> parse(
            @RequestBody(required = false) HeartOrderSubmitRequest request) {
        LocalDateTime startTime = request == null ? null : request.getStartTime();
        LocalDateTime endTime = request == null ? null : request.getEndTime();
        HeartOrderBatchSubmitResult result = heartOrderFlowManager.parseOrder(startTime, endTime);
        return Result.success(heartOrderConverter.toBatchSubmitVO(result));
    }

    /**
     * 提交「待建订单」在线表格中已确认的订单（由外部定时任务调用）
     *
     * <p>已确认的订单落库并补全 CRM 建单所需字段后调用新增合同接口，结果回写在线表格；
     * 建单成功的订单搬移到「已建订单」子表。同一订单被多个定时任务触发时，仅持有认领的任务处理。</p>
     *
     * @return 批量提交结果（整体状态、汇总计数、单条明细）
     */
    @PostMapping("/commit")
    public Result<HeartOrderBatchSubmitVO> commit() {
        HeartOrderBatchSubmitResult result = heartOrderCommitManager.commitOrder();
        return Result.success(heartOrderConverter.toBatchSubmitVO(result));
    }
}
