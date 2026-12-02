package com.cacch.integration.controller.nc;

import com.cacch.integration.common.constant.nc.NcViewConstants;
import com.cacch.integration.common.result.Result;
import com.cacch.integration.integration.nc.client.dto.NcViewQueryData;
import com.cacch.integration.service.nc.api.INcTokenService;
import com.cacch.integration.service.nc.api.INcViewQueryService;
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

    private final INcViewQueryService ncViewQueryService;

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

    /**
     * 客户信用余额查询（NC 视图查询统一接口，视图名固定为客户信用余额视图）
     *
     * @param usercode 用户编码，用于换取 token
     * @param code     客户编码，必填
     * @param pageNum  页码，为空默认 1
     * @param pageSize 每页数量，为空默认 500
     * @return 视图分页数据
     */
    @PostMapping("/credit/query")
    public Result<NcViewQueryData> queryCreditBalance(
            @RequestParam(value = "usercode", required = false) String usercode,
            @RequestParam(value = "code", required = false) String code,
            @RequestParam(value = "pageNum", required = false) Integer pageNum,
            @RequestParam(value = "pageSize", required = false) Integer pageSize) {
        log.info("【NcViewQuery】收到客户信用余额查询测试请求, usercode={}, code={}, pageNum={}, pageSize={}",
                usercode, code, pageNum, pageSize);
        return Result.success(ncViewQueryService.query(usercode,
                NcViewConstants.CREDIT_BALANCE_VIEW, code, pageNum, pageSize));
    }
}
