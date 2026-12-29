package com.cacch.integration.controller.hongtu;

import com.cacch.integration.common.result.Result;
import com.cacch.integration.integration.hongtu.client.dto.HongtuPersonInfo;
import com.cacch.integration.integration.hongtu.client.dto.HongtuPersonQueryRequest;
import com.cacch.integration.service.hongtu.api.IHongtuPersonService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 鸿图（旷视）人员域测试接口（仅用于联调，可整体删除）
 *
 * <p>路由以 {@code /api/v1/test/hongtu} 为前缀，与正式业务端点完全隔离。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/test/hongtu")
@RequiredArgsConstructor
public class TestHongtuController {

    private final IHongtuPersonService hongtuPersonService;

    /**
     * 测试端点：根据 uuid 返回人员信息
     *
     * @param request 查询请求，uuid 必填；可为空以便空条件联调
     * @return 人员信息；鸿图无数据时 data 为空
     */
    @PostMapping("/person/query")
    public Result<HongtuPersonInfo> queryPerson(@RequestBody(required = false) HongtuPersonQueryRequest request) {
        String uuid = request == null ? null : request.getUuid();
        log.info("【Hongtu】收到人员查询测试请求, uuid={}", uuid);
        return Result.success(hongtuPersonService.queryPerson(uuid));
    }
}
