package com.cacch.integration.integration.sharedrive.support;

import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 共享盘 L1 目录解析与项目编号支持：{@code 国内登记名称（项目编号）}，括号中英文均可
 *
 * <p>格式：{@code {field0308 国内登记名称，可含括号}（{field0164 项目编号}）}，项目编号取<strong>最后一对</strong>括号；
 * 国内登记名称为空时允许磁盘目录形如 {@code （项目编号）}。扫描 L1 时即按 field0164 与 OA 预加载索引匹配，
 * 再进入 L2 读文件。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public final class ShareDriveIpdpDirectorySupport {

    private static final Pattern PAREN_SEGMENT = Pattern.compile("[（(]([^）)]+)[）)]");

    private ShareDriveIpdpDirectorySupport() {
    }

    /**
     * L1 目录解析结果
     *
     * @param directoryName    磁盘 L1 目录原名
     * @param registrationName 国内登记名称段（最后一对括号前的原文，可为空）
     * @param projectNo        项目编号（L1 最后一对括号内，对应 OA field0164）
     */
    public record ParsedRegistrationDirectory(String directoryName, String registrationName, String projectNo) {
    }

    private record ParenGroup(int start, int end, String content) {
    }

    /**
     * 从 L1 目录名解析国内登记名称与括号内项目编号（取最后一对括号）
     *
     * @param directoryName 共享盘 L1 目录名
     * @return 解析结果；无括号或项目编号为空时返回 null
     */
    public static ParsedRegistrationDirectory parseRegistrationDirectory(String directoryName) {
        if (!StringUtils.hasText(directoryName)) {
            return null;
        }
        String trimmed = directoryName.trim();
        List<ParenGroup> groups = findAllParenGroups(trimmed);
        if (groups.isEmpty()) {
            return null;
        }
        ParenGroup last = groups.get(groups.size() - 1);
        String projectNo = last.content().trim();
        if (!StringUtils.hasText(projectNo)) {
            return null;
        }
        String registrationName = trimmed.substring(0, last.start()).trim();
        return new ParsedRegistrationDirectory(trimmed, registrationName, projectNo);
    }

    /**
     * 判断磁盘 L1 项目编号是否在 OA field0164 允许集合内
     *
     * @param allowedNormalizedProjectNos OA field0164 规范化集合；空表示不过滤
     * @param diskProjectNo               L1 最后一对括号内文本
     * @return true 表示允许扫描该 L1
     */
    public static boolean matchesAllowedProjectNo(Set<String> allowedNormalizedProjectNos, String diskProjectNo) {
        if (allowedNormalizedProjectNos == null || allowedNormalizedProjectNos.isEmpty()) {
            return true;
        }
        if (!StringUtils.hasText(diskProjectNo)) {
            return false;
        }
        return allowedNormalizedProjectNos.contains(normalizeProjectNo(diskProjectNo));
    }

    /**
     * 按磁盘 L1 国内登记名称解析 OA 预加载的项目编号集合
     *
     * @param registrationIndex    国内登记名称（归一化）→ field0164 集合
     * @param diskRegistrationName 共享盘 L1 解析出的国内登记名称（可为空）
     * @return 允许的项目编号集合；无匹配时返回空集合
     */
    public static Set<String> resolveAllowedProjectNos(Map<String, Set<String>> registrationIndex,
                                                       String diskRegistrationName) {
        if (registrationIndex == null || registrationIndex.isEmpty()) {
            return Set.of();
        }
        String normalized = normalizeRegistrationName(diskRegistrationName);
        Set<String> exact = registrationIndex.get(normalized);
        if (exact != null) {
            return exact;
        }
        if (!StringUtils.hasText(normalized)) {
            return Set.of();
        }
        for (Map.Entry<String, Set<String>> entry : registrationIndex.entrySet()) {
            if (StringUtils.hasText(entry.getKey())
                    && ShareDrivePathNormalizer.matchesDirectoryNameLoosely(normalized, entry.getKey())) {
                return entry.getValue();
            }
        }
        return Set.of();
    }

    /**
     * 国内登记名称归一化（与目录治理写入 L1 的口径一致）
     *
     * @param registrationName OA field0308 或磁盘解析出的国内登记名称
     * @return 归一化后的名称；空输入返回空串
     */
    public static String normalizeRegistrationName(String registrationName) {
        return ShareDrivePathNormalizer.normalize(registrationName);
    }

    /**
     * 归一化 IPDP 名称用于匹配与入库（剔除 field0160 中括号段，项目编号以 field0164 为准）
     *
     * @param ipdpName OA field0160 或磁盘解析出的 IPDP 名称
     * @return 去掉全部括号段后的名称
     */
    public static String normalizeIpdpNameForMatch(String ipdpName) {
        if (!StringUtils.hasText(ipdpName)) {
            return "";
        }
        return PAREN_SEGMENT.matcher(ipdpName.trim()).replaceAll("").replaceAll("\\s+", " ").trim();
    }

    /**
     * 比对 OA field0164 与共享盘 L1 括号内编号（trim + 忽略大小写，不限制格式）
     *
     * @param oaProjectNo   OA field0164
     * @param diskProjectNo 共享盘 L1 括号内文本
     * @return true 表示一致
     */
    public static boolean matchesProjectNo(String oaProjectNo, String diskProjectNo) {
        if (!StringUtils.hasText(oaProjectNo) || !StringUtils.hasText(diskProjectNo)) {
            return false;
        }
        return normalizeProjectNo(oaProjectNo).equals(normalizeProjectNo(diskProjectNo));
    }

    /**
     * 项目编号规范化（trim + 大写）
     *
     * @param projectNo 原始项目编号
     * @return 规范化后的编号；空输入返回空串
     */
    public static String normalizeProjectNo(String projectNo) {
        if (!StringUtils.hasText(projectNo)) {
            return "";
        }
        return projectNo.trim().toUpperCase(Locale.ROOT);
    }

    private static List<ParenGroup> findAllParenGroups(String text) {
        List<ParenGroup> groups = new ArrayList<>();
        Matcher matcher = PAREN_SEGMENT.matcher(text);
        while (matcher.find()) {
            groups.add(new ParenGroup(matcher.start(), matcher.end(), matcher.group(1)));
        }
        return groups;
    }
}
