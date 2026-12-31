package com.cacch.integration.controller.hongtu;

import com.cacch.integration.common.result.Result;
import com.cacch.integration.integration.hongtu.client.dto.HongtuOrgInfo;
import com.cacch.integration.integration.hongtu.client.dto.HongtuOrgTreeQueryRequest;
import com.cacch.integration.integration.hongtu.client.dto.HongtuPersonInfo;
import com.cacch.integration.integration.hongtu.client.dto.HongtuPersonQueryRequest;
import com.cacch.integration.service.hongtu.api.IHongtuOrgService;
import com.cacch.integration.service.hongtu.api.IHongtuPersonService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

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

    private final IHongtuOrgService hongtuOrgService;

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

    /**
     * 测试端点：查询组织树（扁平列表）
     *
     * @param request 查询请求，orgName 可为空；为空查询全量组织树
     * @return 组织节点列表
     */
    @PostMapping("/org/tree")
    public Result<List<HongtuOrgInfo>> queryOrgTree(@RequestBody(required = false) HongtuOrgTreeQueryRequest request) {
        String orgName = request == null ? null : request.getOrgName();
        log.info("【Hongtu】收到组织树查询测试请求, orgName={}", orgName);
        return Result.success(hongtuOrgService.queryOrgTree(orgName));
    }
}
