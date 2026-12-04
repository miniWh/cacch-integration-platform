package com.cacch.integration.integration.oa.support;

import com.cacch.integration.integration.oa.client.dto.OaRegReportItemRow;
import com.cacch.integration.integration.sharedrive.client.dto.ShareDriveScannedItem;
import com.cacch.integration.integration.sharedrive.support.ShareDriveIpdpDirectorySupport;
import com.cacch.integration.integration.sharedrive.support.ShareDrivePathNormalizer;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 共享盘目录与 OA 资料列表行匹配
 *
 * <p>新两级目录布局下，按 OA {@code field0308 国内登记名称} + {@code field0164 项目编号} + 资料项目匹配；
 * 多条候选时再按主表游标批次消歧。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public final class OaRegReportItemMatcher {

    private OaRegReportItemMatcher() {
    }

    /**
     * 按共享盘两级目录名反查 OA 资料行
     *
     * @param candidates 候选 OA 资料行（须已按主表批次预过滤）
     * @param scanned    共享盘扫描结果
     * @param formMainId 可选主表 ID；非空时仅匹配该主表
     * @return 匹配的 OA 行；无匹配时返回 null
     */
    public static OaRegReportItemRow match(List<OaRegReportItemRow> candidates,
                                           ShareDriveScannedItem scanned,
                                           String formMainId) {
        return match(candidates, scanned, formMainId, List.of());
    }

    /**
     * 按共享盘两级目录名反查 OA 资料行（支持主表游标批次消歧）
     *
     * @param candidates      候选 OA 资料行
     * @param scanned         共享盘扫描结果
     * @param formMainId      可选主表 ID；非空时仅匹配该主表
     * @param hintFormMainIds 主表游标批次 ID，用于多条命中时的消歧
     * @return 匹配的 OA 行；无匹配或无法消歧时返回 null
     */
    public static OaRegReportItemRow match(List<OaRegReportItemRow> candidates,
                                           ShareDriveScannedItem scanned,
                                           String formMainId,
                                           List<String> hintFormMainIds) {
        if (candidates == null || candidates.isEmpty() || scanned == null) {
            return null;
        }
        List<OaRegReportItemRow> matchedRows = collectMatchedRows(candidates, scanned, formMainId);
        if (matchedRows.isEmpty()) {
            return null;
        }
        if (matchedRows.size() == 1) {
            return matchedRows.getFirst();
        }
        return disambiguate(matchedRows, scanned, hintFormMainIds);
    }

    /**
     * 判断候选行中是否存在多条不同 subRowId 的歧义匹配
     *
     * @param candidates 候选 OA 资料行
     * @param scanned    共享盘扫描结果
     * @param formMainId 可选主表 ID
     * @return true 表示存在歧义匹配
     */
    public static boolean hasAmbiguousMatch(List<OaRegReportItemRow> candidates,
                                            ShareDriveScannedItem scanned,
                                            String formMainId) {
        if (candidates == null || candidates.isEmpty() || scanned == null) {
            return false;
        }
        Set<String> subRowIds = new HashSet<>();
        for (OaRegReportItemRow row : candidates) {
            if (matchSingleRow(row, scanned, formMainId)) {
                subRowIds.add(row.subRowId());
            }
        }
        return subRowIds.size() > 1;
    }

    private static List<OaRegReportItemRow> collectMatchedRows(List<OaRegReportItemRow> candidates,
                                                               ShareDriveScannedItem scanned,
                                                               String formMainId) {
        List<OaRegReportItemRow> matchedRows = new ArrayList<>();
        for (OaRegReportItemRow row : candidates) {
            if (matchSingleRow(row, scanned, formMainId)) {
                matchedRows.add(row);
            }
        }
        return matchedRows;
    }

    private static OaRegReportItemRow disambiguate(List<OaRegReportItemRow> matchedRows,
                                                   ShareDriveScannedItem scanned,
                                                   List<String> hintFormMainIds) {
        List<OaRegReportItemRow> byProjectNo = filterByOaProjectNo(matchedRows, scanned);
        if (byProjectNo.size() == 1) {
            return byProjectNo.getFirst();
        }

        List<OaRegReportItemRow> pool = !byProjectNo.isEmpty() ? byProjectNo : matchedRows;

        List<OaRegReportItemRow> exact = filterExactRegistrationAndItem(pool, scanned);
        if (exact.size() == 1) {
            return exact.getFirst();
        }
        if (!exact.isEmpty()) {
            pool = exact;
        }

        List<OaRegReportItemRow> hinted = filterByHintFormMainIds(pool, hintFormMainIds);
        if (hinted.size() == 1) {
            return hinted.getFirst();
        }
        if (!hinted.isEmpty()) {
            pool = hinted;
        }

        Set<String> distinctFormMainIds = new HashSet<>();
        for (OaRegReportItemRow row : pool) {
            if (StringUtils.hasText(row.formMainId())) {
                distinctFormMainIds.add(row.formMainId());
            }
        }
        if (distinctFormMainIds.size() == 1) {
            return pool.getFirst();
        }
        return null;
    }

    private static List<OaRegReportItemRow> filterByOaProjectNo(List<OaRegReportItemRow> rows,
                                                                ShareDriveScannedItem scanned) {
        if (!StringUtils.hasText(scanned.projectNo())) {
            return List.of();
        }
        return rows.stream()
                .filter(row -> ShareDriveIpdpDirectorySupport.matchesProjectNo(
                        row.ipdpProjectNo(), scanned.projectNo()))
                .toList();
    }

    private static List<OaRegReportItemRow> filterExactRegistrationAndItem(List<OaRegReportItemRow> rows,
                                                                           ShareDriveScannedItem scanned) {
        String diskRegistrationName = ShareDriveIpdpDirectorySupport.normalizeRegistrationName(
                scanned.registrationName());
        return rows.stream()
                .filter(row -> ShareDrivePathNormalizer.matchesDirectoryName(
                        ShareDriveIpdpDirectorySupport.normalizeRegistrationName(row.domesticRegName()),
                        diskRegistrationName))
                .filter(row -> matchesL2Directory(row, scanned.itemName()))
                .toList();
    }

    private static List<OaRegReportItemRow> filterByHintFormMainIds(List<OaRegReportItemRow> rows,
                                                                    List<String> hintFormMainIds) {
        if (hintFormMainIds == null || hintFormMainIds.isEmpty()) {
            return List.of();
        }
        Set<String> hints = new HashSet<>(hintFormMainIds);
        return rows.stream()
                .filter(row -> StringUtils.hasText(row.formMainId()) && hints.contains(row.formMainId()))
                .toList();
    }

    private static boolean matchSingleRow(OaRegReportItemRow row,
                                          ShareDriveScannedItem scanned,
                                          String formMainId) {
        if (StringUtils.hasText(formMainId) && !OaIdSupport.equalsId(formMainId, row.formMainId())) {
            return false;
        }
        return matchesRegistrationName(row.domesticRegName(), scanned.registrationName())
                && ShareDriveIpdpDirectorySupport.matchesProjectNo(row.ipdpProjectNo(), scanned.projectNo())
                && matchesL2Directory(row, scanned.itemName());
    }

    /**
     * 匹配 L1 国内登记名称：OA field0308 为空时不限制
     */
    private static boolean matchesRegistrationName(String oaRegistrationName, String diskRegistrationName) {
        if (!StringUtils.hasText(oaRegistrationName)) {
            return true;
        }
        return ShareDrivePathNormalizer.matchesDirectoryNameLoosely(
                ShareDriveIpdpDirectorySupport.normalizeRegistrationName(oaRegistrationName),
                ShareDriveIpdpDirectorySupport.normalizeRegistrationName(diskRegistrationName));
    }

    /**
     * 匹配 L2 目录名：优先 {@code {field0212}、{field0214}}，兼容历史无序号前缀目录
     */
    private static boolean matchesL2Directory(OaRegReportItemRow row, String diskItemName) {
        String expected = OaRegReportPathSupport.formatL3DirectoryName(row.itemSeq(), row.itemName());
        if (ShareDrivePathNormalizer.matchesDirectoryNameLoosely(expected, diskItemName)) {
            return true;
        }
        return ShareDrivePathNormalizer.matchesDirectoryNameLoosely(row.itemName(), diskItemName);
    }
}
