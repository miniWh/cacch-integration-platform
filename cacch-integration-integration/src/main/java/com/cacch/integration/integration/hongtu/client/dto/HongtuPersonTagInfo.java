package com.cacch.integration.integration.hongtu.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

/**
 * 鸿图（旷视）人员身份标签信息
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class HongtuPersonTagInfo {

    /**
     * 身份标签 uuid
     */
    private String tagUuid;

    /**
     * 身份标签名称
     */
    private String tagName;
}
