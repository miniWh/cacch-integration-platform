package com.cacch.integration.dto.oa.request;

import lombok.Data;

import java.util.List;

/**
 * 共享盘目录治理触发请求（REQ-OA-002）
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
public class OaRegShareDirProvisionTriggerRequest {

    /**
     * OA 主表 ID；为空时按游标全量分批
     */
    private Long formMainId;

    /**
     * 国内登记名称集合（FIELD0308）；为空时全量同步
     */
    private List<String> domesticRegNames;
}
