package com.fsd.dispatch.infra;

import java.time.Duration;

/**
 * 多实例下的定时写作业互斥锁（P2-02）。
 *
 * <p>与 {@link DispatchLockService} 的区别：后者按任务加锁、冲突时抛业务异常；
 * 这里的语义是"抢不到就跳过这一拍"，用于 {@code @Scheduled} 写作业的实例归属。
 * 锁实现必须保证"租约到期自动释放 + 只允许持有者释放"，避免进程崩溃后永久占锁。
 */
public interface DistributedJobLock {

    /**
     * 尝试获取作业锁。
     *
     * @param jobName 作业名（同一作业的所有实例必须一致）
     * @param ttl     租约；持有者崩溃后最长等这么久由其他实例接管
     * @return 抢到返回持有令牌，未抢到返回 {@code null}
     */
    String tryAcquire(String jobName, Duration ttl);

    /** 释放锁；令牌不匹配（租约已过期并被别人接管）时不得删除。 */
    void release(String jobName, String token);
}
