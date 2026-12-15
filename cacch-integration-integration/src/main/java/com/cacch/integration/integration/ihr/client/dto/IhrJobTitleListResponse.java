package com.cacch.integration.integration.ihr.client.dto;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/**
 * IHR 获取职务清单 — 响应体包装
 *
 * <p>通用字段（code / message / errorResult / isSuccess）继承自 {@link IhrBaseResponse}。
 * 注意：{@code data} 直接是 JSONArray，无分页结构，一次返回公司下全部职务。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class IhrJobTitleListResponse extends IhrBaseResponse {

    /**
     * 职务列表（直接是 JSONArray，非分页包装）
     */
    private List<IhrJobTitle> data;
}
