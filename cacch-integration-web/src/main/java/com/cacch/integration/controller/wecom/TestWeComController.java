package com.cacch.integration.controller.wecom;

import com.cacch.integration.common.result.Result;
import com.cacch.integration.convert.wecom.SheetConverter;
import com.cacch.integration.convert.wecom.WeComDocConverter;
import com.cacch.integration.dto.wecom.request.CreateSheetDocRequest;
import com.cacch.integration.dto.wecom.request.CreateSmartSheetDocRequest;
import com.cacch.integration.dto.wecom.request.DeleteSheetRowsRequest;
import com.cacch.integration.dto.wecom.vo.SheetGridDataVO;
import com.cacch.integration.dto.wecom.vo.SheetInfoVO;
import com.cacch.integration.dto.wecom.vo.WeComDocVO;
import com.cacch.integration.integration.wecom.client.dto.mail.WeComMailListRequest;
import com.cacch.integration.integration.wecom.client.dto.mail.WeComMailListResponse;
import com.cacch.integration.manager.wecom.api.IWeComDocManager;
import com.cacch.integration.manager.wecom.api.IWeComMailManager;
import com.cacch.integration.manager.wecom.api.IWeComSheetManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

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
    private final IWeComSheetManager weComSheetManager;
    private final SheetConverter sheetConverter;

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
        return Result.success(weComDocConverter.toVO(weComDocManager.createSmartSheetDoc(request.getDocName(), request.getAdminUsers())));
    }

    /**
     * 新建企微在线表格文档
     *
     * @param request 文档名称与管理员 userid 列表
     * @return 新建文档的 docId 与访问链接
     */
    @PostMapping("/docs/sheets")
    public Result<WeComDocVO> createSheetDoc(@Valid @RequestBody CreateSheetDocRequest request) {
        log.info("收到新建企微在线表格测试请求, docName={}", request.getDocName());
        return Result.success(weComDocConverter.toVO(weComDocManager.createSheetDoc(request.getDocName(), request.getAdminUsers())));
    }

    /**
     * 查询传统在线表格子表行列信息
     *
     * @param docId 在线表格 docid（链接 /sheet/{docid} 中的 docid）
     * @return 子表属性列表
     */
    @GetMapping("/sheets/{docId}/properties")
    public Result<List<SheetInfoVO>> getSheetProperties(@PathVariable @NotBlank String docId) {
        log.info("收到查询在线表格子表行列信息测试请求, docId={}", docId);
        return Result.success(sheetConverter.toInfoVOList(weComSheetManager.getSheetProperties(docId)));
    }

    /**
     * 查询传统在线表格区域数据
     *
     * @param docId   在线表格 docid
     * @param sheetId 子表 ID
     * @param range   查询范围，A1 表示法（如 A1:C10）
     * @return 区域内各行单元格取值
     */
    @GetMapping("/sheets/{docId}/data")
    public Result<SheetGridDataVO> getSheetRangeData(
            @PathVariable @NotBlank String docId,
            @RequestParam @NotBlank String sheetId,
            @RequestParam @NotBlank String range) {
        log.info("收到查询在线表格区域数据测试请求, docId={}, sheetId={}, range={}", docId, sheetId, range);
        return Result.success(sheetConverter.toGridDataVO(weComSheetManager.getSheetRangeData(docId, sheetId, range)));
    }

    /**
     * 删除在线表格行（物理删除，仅用于联调）
     *
     * @param request 文档 ID、子表 ID 与待删除行段（起始行 0 基 + 行数）
     * @return 成功时无数据；失败由 GlobalExceptionHandler 返回企微原始 errcode/errmsg
     */
    @PostMapping("/sheets/rows/delete")
    public Result<Void> deleteSheetRows(@Valid @RequestBody DeleteSheetRowsRequest request) {
        log.info("收到删除在线表格行测试请求, docId={}, sheetId={}, 行段数={}",
                request.getDocId(), request.getSheetId(), request.getRowRanges().size());
        List<int[]> ranges = request.getRowRanges().stream()
                .map(range -> new int[]{range.getStartRow(), range.getRowCount()})
                .toList();
        weComSheetManager.deleteRows(request.getDocId(), request.getSheetId(), ranges);
        return Result.success();
    }
}
