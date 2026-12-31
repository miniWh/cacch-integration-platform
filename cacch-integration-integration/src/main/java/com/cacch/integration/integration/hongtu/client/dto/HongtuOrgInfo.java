package com.cacch.integration.integration.hongtu.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

/**
 * 鸿图（旷视）组织节点信息
 *
 * <p>组织树按扁平列表返回，层级关系由 {@code parentUuid} 表达，最上级节点 parentUuid 为 0 或 -1。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class HongtuOrgInfo {

    /**
     * 组织 uuid
     */
    private String orgUuid;

    /**
     * 组织名称
     */
    private String orgName;

    /**
     * 父组织 uuid
     */
    private String parentUuid;

    /**
     * 组织下人员数量（仅本组织，不含子组织）
     */
    private Integer childNum;

    /**
     * 组织下人员数量（含其下所有子组织）
     */
    private Integer childTotal;
}
