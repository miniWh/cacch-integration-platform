package com.cacch.integration.common.utils.heart;

import com.cacch.integration.common.constant.heart.HeartMailConstants;
import org.springframework.util.StringUtils;

import java.util.Locale;

/**
 * Heart 邮件判定工具
 *
 * <p>统一发件人域与 PO 关键字判定规则，供邮件拉取（按需下载附件）与入库（置处理状态）两侧复用。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public final class HeartMailMatchUtils {

    private HeartMailMatchUtils() {
    }

    /**
     * 判断是否为 Heart PO 邮件
     *
     * <p>发件人命中域名后缀或白名单，且邮件主题包含 PO 关键字。</p>
     *
     * @param from    原始发件人（如 {@code Heart <ycho@heart-jp.com>}）
     * @param subject 邮件主题
     * @return 是否 Heart PO 邮件
     */
    public static boolean isPoMail(String from, String subject) {
        return isHeartSender(from) && containsPoKeyword(subject);
    }

    /**
     * 判断发件人是否属于 Heart 业务
     *
     * <p>按后缀 {@link HeartMailConstants#SENDER_DOMAIN_SUFFIX} 匹配，忽略大小写；
     * 含 {@code @} 且要求整段后缀，因此 {@code @mail.heart-jp.com} 等子域不命中。</p>
     *
     * @param from 原始发件人
     * @return 是否命中
     */
    public static boolean isHeartSender(String from) {
        String sender = extractAddress(from);
        return sender != null && (matchesSenderDomain(sender)
                || HeartMailConstants.SENDER_WHITELIST.stream().anyMatch(address -> address.equalsIgnoreCase(sender)));
    }

    /**
     * 判断邮件主题是否包含 PO 标识
     *
     * <p>忽略大小写做包含匹配，PO 前后允许出现字母（如 {@code POC123}、{@code XPO}）。</p>
     *
     * @param subject 邮件主题
     * @return 是否包含 PO 标识
     */
    public static boolean containsPoKeyword(String subject) {
        return StringUtils.hasText(subject) && subject.toLowerCase(Locale.ROOT).contains(HeartMailConstants.PO_KEYWORD);
    }

    /**
     * 判断发件人地址是否属于 Heart 业务域名
     *
     * @param address 邮箱地址
     * @return 是否命中
     */
    private static boolean matchesSenderDomain(String address) {
        return address.toLowerCase(Locale.ROOT).endsWith(HeartMailConstants.SENDER_DOMAIN_SUFFIX);
    }

    /**
     * 从 From 头中提取邮箱地址
     *
     * <p>兼容 {@code Heart <ycho@heart-jp.com>} 与纯地址两种格式。</p>
     *
     * @param from 原始发件人
     * @return 邮箱地址；无法提取时返回 null
     */
    private static String extractAddress(String from) {
        if (!StringUtils.hasText(from)) {
            return null;
        }
        String value = from.trim();
        int left = value.lastIndexOf('<');
        int right = value.lastIndexOf('>');
        if (left >= 0 && right > left) {
            value = value.substring(left + 1, right).trim();
        }
        return value.isEmpty() ? null : value;
    }
}
