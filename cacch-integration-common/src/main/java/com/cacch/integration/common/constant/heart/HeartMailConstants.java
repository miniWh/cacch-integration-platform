package com.cacch.integration.common.constant.heart;

import com.cacch.integration.common.constant.redis.RedisConstants;

import java.time.LocalTime;
import java.util.Set;

/**
 * Heart 邮件拉取业务参数常量
 *
 * @author hongfu_zhou@cacch.com
 */
public final class HeartMailConstants {

    private HeartMailConstants() {
    }

    /**
     * IMAP 协议（SSL 收信）
     */
    public static final String IMAP_PROTOCOL = "imaps";

    /**
     * 默认邮件文件夹
     */
    public static final String DEFAULT_FOLDER = "INBOX";

    /**
     * 单批处理邮件数（非单轮上限，单轮会持续分批直到时间窗拉完）
     */
    public static final Integer DEFAULT_MAX_PER_ROUND = 20;

    /**
     * 缺省结束时间（当天 23:59:59）
     */
    public static final LocalTime DEFAULT_END_TIME = LocalTime.of(23, 59, 59);

    /**
     * 连接超时（毫秒）
     */
    public static final int CONNECTION_TIMEOUT_MS = 10000;

    /**
     * 读取超时（毫秒）
     */
    public static final int READ_TIMEOUT_MS = 10000;

    /**
     * 单封邮件内容下载基础预算（毫秒），覆盖正文解析与固定开销
     */
    public static final long CONTENT_BASE_TIMEOUT_MS = 60000L;

    /**
     * 单封邮件每个附件追加的下载预算（毫秒），与基础预算共同决定单封总预算
     */
    public static final long CONTENT_PER_ATTACHMENT_TIMEOUT_MS = 15000L;

    /**
     * 单封邮件内容下载总预算上限（毫秒），避免附件过多导致单封长时间占用拉取线程
     */
    public static final long CONTENT_MAX_TIMEOUT_MS = 600000L;

    /**
     * 单附件连续无进展超时（毫秒），超出判定卡死并断开连接打断阻塞读
     */
    public static final long ATTACHMENT_IDLE_TIMEOUT_MS = 60000L;

    /**
     * Message-ID 缺失时去重键前缀
     */
    public static final String MAIL_KEY_UID_PREFIX = "UID:";

    /**
     * Message-ID 与 UID 均缺失时，按内容摘要合成的去重键前缀
     */
    public static final String MAIL_KEY_HASH_PREFIX = "HASH:";

    /**
     * 拉取分布式锁 Key
     */
    public static final String PULL_LOCK_REDIS_KEY = RedisConstants.KEY_PREFIX + "heart:mail:pull:lock";

    /**
     * 拉取时间游标 Key（值：最后成功拉取窗口结束时间的 epoch millis）
     */
    public static final String PULL_CURSOR_REDIS_KEY = RedisConstants.KEY_PREFIX + "heart:mail:pull:cursor";

    /**
     * 窗口内 UID 游标 Key（值：窗口起点epoch|已处理最大UID）
     */
    public static final String PULL_UID_CURSOR_REDIS_KEY = RedisConstants.KEY_PREFIX + "heart:mail:pull:uid";

    /**
     * 拉取锁过期时间（秒），每批完成后续期
     */
    public static final long PULL_LOCK_TTL_SECONDS = 300L;

    /**
     * 拉取窗口重叠分钟数，避免边界邮件漏拉
     */
    public static final int PULL_OVERLAP_MINUTES = 10;

    /**
     * 窗内 UID 游标过期时间（秒），窗口推进后自动失效
     */
    public static final long PULL_UID_CURSOR_TTL_SECONDS = 172800L;

    /**
     * 正文单段最大字符数（超出截断）
     */
    public static final int MAX_BODY_CHARS = 1_000_000;

    /**
     * 邮件拉取最大重试次数
     */
    public static final int MAX_RETRY = 3;

    /**
     * Heart 业务发件人域名后缀（忽略大小写、含 @，因此不会命中子域与相似域名）
     */
    public static final String SENDER_DOMAIN_SUFFIX = "@heart-jp.com";

    /**
     * 发件人白名单地址（忽略大小写）
     *
     * <p>业务发件人已改为按域名后缀 {@link #SENDER_DOMAIN_SUFFIX} 识别，
     * 此处仅保留测试阶段临时放行的内部账号，上线前需移除。</p>
     */
    public static final Set<String> SENDER_WHITELIST = Set.of(
            "alex_wang@cacch.com",
            "ruilin_mao@cacch.com");

    /**
     * PO 标识关键字（主题/正文忽略大小写包含匹配）
     */
    public static final String PO_KEYWORD = "po";
}
