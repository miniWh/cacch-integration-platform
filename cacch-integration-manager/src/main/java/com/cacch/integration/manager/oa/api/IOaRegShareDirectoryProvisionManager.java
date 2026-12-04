package com.cacch.integration.manager.oa.api;

import com.cacch.integration.common.dto.oa.OaRegShareDirProvisionResult;

import java.util.List;

/**
 * 共享盘目录治理编排（REQ-OA-002）
 *
 * <p>OA 期望态驱动：读取 OA 资料列表（含「需要 / 不需要」标记），
 * 按「国内登记名称（项目编号） / 资料项目」路径分组聚合后探测共享盘，
 * 按需创建缺失目录、安全删除空资料项目目录。
 *
 * @author hongfu_zhou@cacch.com
 */
public interface IOaRegShareDirectoryProvisionManager {

    /**
     * 执行一轮目录治理
     *
     * @param formMainId       可选主表 ID 过滤；null 表示按游标全量分批
     * @param domesticRegNames 可选国内登记名称集合；为空表示全量同步
     * @return 本轮统计
     */
    OaRegShareDirProvisionResult provisionDirectories(Long formMainId, List<String> domesticRegNames);
}
