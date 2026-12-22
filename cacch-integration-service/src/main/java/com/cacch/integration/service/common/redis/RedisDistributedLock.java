package com.cacch.integration.service.common.redis;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * 基于 Redis 的分布式锁
 *
 * <p>加锁使用 {@code SET NX PX}，续期与释放通过 Lua 脚本校验持有令牌，
 * 避免锁过期后被其他实例持有时误删或误续期。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RedisDistributedLock {

    /**
     * 令牌匹配则续期，否则不做任何操作
     */
    private static final RedisScript<Long> RENEW_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('pexpire', KEYS[1], ARGV[2]) else return 0 end",
            Long.class);

    /**
     * 令牌匹配则删除，否则不做任何操作
     */
    private static final RedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
            Long.class);

    private final StringRedisTemplate stringRedisTemplate;

    /**
     * 尝试获取锁
     *
     * @param key   锁 Key
     * @param token 持有者令牌
     * @param ttl   锁过期时间
     * @return 是否获取成功
     */
    public boolean tryLock(String key, String token, Duration ttl) {
        Boolean acquired = stringRedisTemplate.opsForValue().setIfAbsent(key, token, ttl);
        return Boolean.TRUE.equals(acquired);
    }

    /**
     * 续期锁（仅持有者令牌匹配时生效）
     *
     * @param key   锁 Key
     * @param token 持有者令牌
     * @param ttl   新的过期时间
     */
    public void renew(String key, String token, Duration ttl) {
        stringRedisTemplate.execute(RENEW_SCRIPT, java.util.List.of(key), token, String.valueOf(ttl.toMillis()));
    }

    /**
     * 释放锁（仅持有者令牌匹配时生效）
     *
     * @param key   锁 Key
     * @param token 持有者令牌
     */
    public void unlock(String key, String token) {
        stringRedisTemplate.execute(RELEASE_SCRIPT, java.util.List.of(key), token);
    }

    /**
     * 读取锁剩余过期时间
     *
     * @param key 锁 Key
     * @return 剩余毫秒；key 不存在返回 -2，存在但无过期时间返回 -1
     */
    public long remainTtlMillis(String key) {
        Long ttl = stringRedisTemplate.getExpire(key, TimeUnit.MILLISECONDS);
        return ttl == null ? -2L : ttl;
    }

    /**
     * 强制删除锁（不校验持有令牌，仅供运维/测试端点使用）
     *
     * @param key 锁 Key
     * @return 是否删除成功（key 不存在时返回 false）
     */
    public boolean forceUnlock(String key) {
        return Boolean.TRUE.equals(stringRedisTemplate.delete(key));
    }
}
