package com.cacch.integration.controller.heart;

import com.cacch.integration.common.constant.heart.HeartAiLogConstants;
import com.cacch.integration.common.result.Result;
import com.cacch.integration.integration.heart.client.AiPoParseClient;
import com.cacch.integration.integration.heart.client.dto.HeartAiChatTestRequest;
import com.cacch.integration.integration.heart.client.dto.HeartAiChatTestResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI 模型连通性测试联调端点（URL + 类名双隔离，联调完成后整体删除）
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/test/heart/ai")
public class TestHeartAiController {

    private static final String LOG_BIZ = HeartAiLogConstants.LOG_BIZ;

    private final AiPoParseClient aiPoParseClient;

    /**
     * 向对话补全接口发送一条纯文本消息，返回网关状态码与原始响应
     *
     * @param request 测试请求（模型 ID、提示词，可为空）
     * @return 连通性测试结果
     */
    @PostMapping("/chat")
    public Result<HeartAiChatTestResponse> chat(@RequestBody(required = false) HeartAiChatTestRequest request) {
        log.info("【{}】收到 AI 模型连通性测试请求, model={}", LOG_BIZ, request == null ? null : request.getModel());
        return Result.success(aiPoParseClient.testChat(request));
    }
}
