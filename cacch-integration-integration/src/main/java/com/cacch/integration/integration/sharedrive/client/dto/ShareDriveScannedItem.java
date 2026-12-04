package com.cacch.integration.integration.sharedrive.client.dto;

/**
 * 共享盘扫描到的资料项目目录（含最新版文件）
 *
 * <p>新两级目录布局：L1 {@code 国内登记名称（项目编号）}，L2 {@code 资料序号、资料项目名称}。</p>
 *
 * @param registrationDirectoryName L1 目录名（磁盘实际名称：国内登记名称（项目编号））
 * @param registrationName          L1 解析出的国内登记名称（对应 OA field0308，可为空）
 * @param projectNo                 L1 解析出的项目编号（对应 OA field0164）
 * @param itemName                  L2 资料项目目录名（磁盘实际名称）
 * @param directoryPath             资料项目目录 UNC 完整路径
 * @param latestFile                目录内最新版文件
 * @author hongfu_zhou@cacch.com
 */
public record ShareDriveScannedItem(
        String registrationDirectoryName,
        String registrationName,
        String projectNo,
        String itemName,
        String directoryPath,
        ShareDriveFile latestFile
) {
}
