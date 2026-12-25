package com.cacch.integration.integration.ihr.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * IHR「获取员工信息详情V2」接口完整响应
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class IhrStaffDetailV2Response extends IhrBaseResponse {

    /**
     * 员工详细信息
     */
    private IhrStaffDetailV2 data;

    /**
     * 原始响应报文
     *
     * <p>非 iHR 返回字段，由 {@code IhrStaffClient} 在反序列化后回填；
     * 加 {@code @JsonIgnore} 避免本对象被再次序列化时把原文嵌进外层报文。</p>
     */
    @JsonIgnore
    private String rawJson;
}
