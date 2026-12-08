package com.fsd.dispatch.infra.impl;

import com.fsd.dispatch.infra.DistributedJobLock;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

/**
 * Redis 作业锁：{@code SET key token NX PX ttl} + Lua 比对令牌后删除。
 *
 * <p>Redis 不可用时返回"未抢到"（fail-closed）：多实例下宁可停一拍写作业，
 * 也不能让两个实例同时改同一车队的状态。
 */
@Service
public class RedisDistributedJobLock implements DistributedJobLock {

    private static final Logger log = LoggerFactory.getLogger(RedisDistributedJobLock.class);
    private static final String KEY_PREFIX = "fsd:lock:job:";
    private static final DefaultRedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then "
                    + "return redis.call('del', KEYS[1]) else return 0 end", Long.class);

    private final StringRedisTemplate stringRedisTemplate;

    public RedisDistributedJobLock(StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
    }

    @Override
    public String tryAcquire(String jobName, Duration ttl) {
        String token = UUID.randomUUID().toString();
        try {
            Boolean acquired = stringRedisTemplate.opsForValue()
                    .setIfAbsent(KEY_PREFIX + jobName, token, ttl);
            return Boolean.TRUE.equals(acquired) ? token : null;
        } catch (RuntimeException ex) {
            log.warn("分布式作业锁不可用，本拍跳过 job={} —— {}", jobName, ex.getMessage());
            return null;
        }
    }

    @Override
    public void release(String jobName, String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        try {
            List<String> keys = Collections.singletonList(KEY_PREFIX + jobName);
            Long deleted = stringRedisTemplate.execute(RELEASE_SCRIPT, keys, token);
            if (deleted != null && deleted == 0L) {
                // 租约已过期并被其他实例接管：只记录，不重试删除别人的锁。
                log.debug("分布式作业锁释放时令牌已失效 job={}", jobName);
            }
        } catch (RuntimeException ex) {
            log.warn("分布式作业锁释放失败 job={} —— {}（租约到期后会自动释放）",
                    jobName, ex.getMessage());
        }
    }
}
