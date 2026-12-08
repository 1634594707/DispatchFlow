package com.fsd.dispatch.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Retry and dead-letter policy for the dispatch event outbox. */
@Data
@Component
@ConfigurationProperties(prefix = "fsd.dispatch.outbox")
public class DispatchOutboxProperties {

    private int maxRetries = 5;

    private long leaseSeconds = 60L;

    /** 等待 Broker publish confirm 的上限（毫秒）。超时按本次投递失败处理，进入既有重试流程。 */
    private long confirmTimeoutMillis = 5_000L;

    /**
     * P1-04：把"等待 Broker 确认"移到有界后台线程池。
     *
     * <p>实测 1.5 s 的 Broker 确认延迟会把下单 HTTP 从 ~300 ms 抬到 3.3 s（acceptanceMs 1524），
     * 因为 afterCommit 同步等 confirm。开启后事务提交即返回，未确认事件留在 Outbox，
     * 由 confirm 回调或重试调度器收敛。默认值在 application.yml 里打开；单元测试构造的属性对象
     * 仍是 false，避免异步时序破坏既有断言。</p>
     */
    private boolean asyncPublishEnabled = false;

    private int asyncPublishThreads = 2;

    private int asyncPublishQueueCapacity = 1024;
}
