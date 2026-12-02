package com.cacch.integration.service.common.redis;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Duration;

/**
 * 基于 Redis 的游标存取组件
 *
 * <p>封装时间窗游标与窗口内 UID 游标的读写及格式解析，业务层只关注游标语义。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RedisCursorStore {

    /**
     * 窗口游标分隔符
     */
    private static final String WINDOW_SEPARATOR = "|";

    private final StringRedisTemplate stringRedisTemplate;

    /**
     * 读取时间游标
     *
     * @param key 游标 Key
     * @return 游标值（epoch millis），不存在或非法时返回 {@code null}
     */
    public Long readTimeCursor(String key) {
        String value = stringRedisTemplate.opsForValue().get(key);
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            log.warn("时间游标格式非法, key={}, value={}", key, value);
            return null;
        }
    }

    /**
     * 写入时间游标
     *
     * @param key   游标 Key
     * @param value 游标值（epoch millis）
     */
    public void writeTimeCursor(String key, long value) {
        stringRedisTemplate.opsForValue().set(key, String.valueOf(value));
    }

    /**
     * 读取窗口内 UID 游标
     *
     * @param key               游标 Key
     * @param windowStartMillis 当前窗口起点（epoch millis）
     * @return 已处理的最大 UID；窗口不匹配或不存在时返回 {@code null}
     */
    public Long readWindowUid(String key, long windowStartMillis) {
        String value = stringRedisTemplate.opsForValue().get(key);
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String[] parts = value.split("\\" + WINDOW_SEPARATOR);
        if (parts.length != 2) {
            log.warn("UID 游标格式非法, key={}, value={}", key, value);
            return null;
        }
        try {
            long window = Long.parseLong(parts[0].trim());
            if (window != windowStartMillis) {
                return null;
            }
            return Long.parseLong(parts[1].trim());
        } catch (NumberFormatException e) {
            log.warn("UID 游标格式非法, key={}, value={}", key, value);
            return null;
        }
    }

    /**
     * 写入窗口内 UID 游标
     *
     * @param key               游标 Key
     * @param windowStartMillis 当前窗口起点（epoch millis）
     * @param maxUid            已处理的最大 UID
     * @param ttl               过期时间
     */
    public void writeWindowUid(String key, long windowStartMillis, long maxUid, Duration ttl) {
        stringRedisTemplate.opsForValue().set(key, windowStartMillis + WINDOW_SEPARATOR + maxUid, ttl);
    }
}
