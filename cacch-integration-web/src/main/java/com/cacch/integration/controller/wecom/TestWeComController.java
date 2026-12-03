package com.cacch.integration.controller.wecom;

import com.cacch.integration.common.result.Result;
import com.cacch.integration.convert.wecom.WeComDocConverter;
import com.cacch.integration.dto.wecom.request.CreateSmartSheetDocRequest;
import com.cacch.integration.dto.wecom.vo.WeComDocVO;
import com.cacch.integration.integration.wecom.client.dto.mail.WeComMailListRequest;
import com.cacch.integration.integration.wecom.client.dto.mail.WeComMailListResponse;
import com.cacch.integration.manager.wecom.api.IWeComDocManager;
import com.cacch.integration.manager.wecom.api.IWeComMailManager;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 企业微信测试接口（仅用于联调，可单独删除）
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Validated
@RestController
@RequestMapping("/api/v1/test/wecom")
@RequiredArgsConstructor
public class TestWeComController {

    private final IWeComMailManager weComMailManager;
    private final IWeComDocManager weComDocManager;
    private final WeComDocConverter weComDocConverter;

    /**
     * 获取应用收件箱邮件列表
     *
     * @param request 查询条件，begin_time / end_time 必填
     * @return 邮件 ID 列表与翻页游标
     */
    @PostMapping("/mails/list")
    public Result<WeComMailListResponse> listMails(@RequestBody(required = false) WeComMailListRequest request) {
        log.info("收到获取收件箱邮件列表测试请求");
        return Result.success(weComMailManager.getMailList(request));
    }

    /**
     * 新建企微智能表格文档
     *
     * @param request 文档名称与管理员 userid 列表
     * @return 新建文档的 docId 与访问链接
     */
    @PostMapping("/docs/smartsheets")
    public Result<WeComDocVO> createSmartSheetDoc(@Valid @RequestBody CreateSmartSheetDocRequest request) {
        log.info("收到新建企微智能表格测试请求, docName={}", request.getDocName());
        return Result.success(weComDocConverter.toVO(
                weComDocManager.createSmartSheetDoc(request.getDocName(), request.getAdminUsers())));
    }
}
