package com.fsd.dispatch.infra.impl;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

/**
 * P2-02：作业锁必须是"抢到才执行、抢不到跳过、Redis 故障也跳过"的 fail-closed 语义。
 */
class RedisDistributedJobLockTest {

    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> valueOps = mock(ValueOperations.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);

    @Test
    void acquireShouldReturnTokenWhenRedisGranted() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(eq("fsd:lock:job:sim-tick"), anyString(), eq(Duration.ofSeconds(5))))
                .thenReturn(true);

        String token = new RedisDistributedJobLock(redis)
                .tryAcquire("sim-tick", Duration.ofSeconds(5));

        assertNotNull(token);
    }

    @Test
    void acquireShouldReturnNullWhenAnotherInstanceHoldsTheLock() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(eq("fsd:lock:job:sim-tick"), anyString(), eq(Duration.ofSeconds(5))))
                .thenReturn(false);

        assertNull(new RedisDistributedJobLock(redis).tryAcquire("sim-tick", Duration.ofSeconds(5)));
    }

    @Test
    void acquireShouldFailClosedWhenRedisIsUnavailable() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenThrow(new RedisConnectionFailureException("redis down"));

        assertNull(new RedisDistributedJobLock(redis).tryAcquire("sim-tick", Duration.ofSeconds(5)),
                "Redis 不可用时宁可跳过写作业，也不能让两个实例同时执行");
    }

    @Test
    void releaseWithoutTokenShouldBeNoOp() {
        assertDoesNotThrow(() -> new RedisDistributedJobLock(redis).release("sim-tick", null));
    }
}
