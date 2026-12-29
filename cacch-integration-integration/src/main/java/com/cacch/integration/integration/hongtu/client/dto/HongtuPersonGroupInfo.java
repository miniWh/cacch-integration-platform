package com.cacch.integration.integration.hongtu.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

/**
 * 鸿图（旷视）人员所属组信息
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class HongtuPersonGroupInfo {

    /**
     * 组 uuid
     */
    private String uuid;

    /**
     * 组名
     */
    private String name;
}
