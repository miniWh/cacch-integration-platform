package com.cacch.integration.integration.sharedrive.client.dto;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 共享盘两级目录扫描条件
 *
 * @param registrationDirectoryFilter   单主表触发时仅扫描指定的 L1 目录（国内登记名称（项目编号））；空表示扫描全部
 * @param maxItems                      最多返回含有效文件的资料项目目录数
 * @param registrationAllowedProjectNos 国内登记名称（归一化）→ OA field0164 集合；空表示不过滤
 * @author hongfu_zhou@cacch.com
 */
public record ShareDriveScanRequest(
        String registrationDirectoryFilter,
        int maxItems,
        Map<String, Set<String>> registrationAllowedProjectNos
) {

    public ShareDriveScanRequest {
        if (registrationAllowedProjectNos == null || registrationAllowedProjectNos.isEmpty()) {
            registrationAllowedProjectNos = Map.of();
        } else {
            registrationAllowedProjectNos = registrationAllowedProjectNos.entrySet().stream()
                    .collect(Collectors.toUnmodifiableMap(
                            Map.Entry::getKey,
                            entry -> Set.copyOf(entry.getValue())));
        }
    }
}
