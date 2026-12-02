package com.cacch.integration.controller.nc;

import com.cacch.integration.common.result.Result;
import com.cacch.integration.service.nc.api.INcTokenService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 用友 NC 测试接口（仅用于联调，可整体删除）
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/test/nc")
@RequiredArgsConstructor
public class TestNcController {

    private final INcTokenService ncTokenService;

    /**
     * 按用户编码获取 Token
     *
     * @param usercode 用户编码
     * @return NC 返回的访问令牌
     */
    @PostMapping("/token")
    public Result<String> getToken(@RequestParam(value = "usercode", required = false) String usercode) {
        log.info("【NcToken】收到获取 Token 测试请求, usercode={}", usercode);
        return Result.success(ncTokenService.getToken(usercode));
    }
}
