package com.cacch.integration.common.enums.mdm;

import lombok.Getter;

/**
 * 主数据单条落库（ingestOne）结果枚举 —— 人员 / 部门 / 岗位子域共用
 *
 * @author hongfu_zhou@cacch.com
 */
@Getter
public enum MdmIngestResultEnum {

    /**
     * 已完成 stg/ods/主档/事件全链路落库
     */
    INGESTED("已落库并产生事件"),

    /**
     * 行哈希与质量标识均未变化，幂等短路
     */
    SKIPPED_UNCHANGED("数据无变化，幂等跳过");

    /**
     * 结果中文描述（用于跳过原因记录）
     */
    private final String desc;

    MdmIngestResultEnum(String desc) {
        this.desc = desc;
    }
}
