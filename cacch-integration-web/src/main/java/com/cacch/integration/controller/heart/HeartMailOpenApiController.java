package com.cacch.integration.controller.heart;

import com.cacch.integration.common.dto.heart.HeartMailPullResult;
import com.cacch.integration.common.dto.heart.HeartPoParseRoundResult;
import com.cacch.integration.common.result.Result;
import com.cacch.integration.dto.heart.request.HeartOrderSubmitRequest;
import com.cacch.integration.manager.heart.api.IHeartOrderFlowManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

/**
 * Heart 邮件拉取与解析对外接口
 *
 * <p>用于按需触发邮件拉取入库与待处理邮件解析，不包含 PO 建单流程。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/heart/mails")
@RequiredArgsConstructor
public class HeartMailOpenApiController {

    private final IHeartOrderFlowManager heartOrderFlowManager;

    /**
     * 触发邮件拉取入库
     *
     * <p>传入 {@code startTime} 即为手动区间：严格按入参扫描，不读取 Redis 游标，区间内数据不会被跳过；
     * 时间范围为空时才基于 Redis 时间游标续拉。</p>
     *
     * @param request 拉取时间范围，可为空
     * @return 拉取入库结果
     */
    @PostMapping("/pull")
    public Result<HeartMailPullResult> pull(
            @RequestBody(required = false) HeartOrderSubmitRequest request) {
        LocalDateTime startTime = request == null ? null : request.getStartTime();
        LocalDateTime endTime = request == null ? null : request.getEndTime();
        return Result.success(heartOrderFlowManager.triggerMailPull(startTime, endTime));
    }

    /**
     * 触发待处理邮件解析
     *
     * @param maxPerRound 单批最多解析邮件数，可为空
     * @return 解析落库结果
     */
    @PostMapping("/parse")
    public Result<HeartPoParseRoundResult> parse(
            @RequestParam(value = "maxPerRound", required = false) Integer maxPerRound) {
        return Result.success(heartOrderFlowManager.triggerMailParse(maxPerRound));
    }
}
