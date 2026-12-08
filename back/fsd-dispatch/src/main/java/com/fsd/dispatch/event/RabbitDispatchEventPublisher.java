package com.fsd.dispatch.event;

import com.fsd.dispatch.config.DispatchMessagingConfig;
import com.fsd.dispatch.config.DispatchOutboxProperties;
import com.fsd.dispatch.metrics.DispatchOutboxMetrics;
import io.micrometer.core.instrument.Timer;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Outbox 投递实现。
 *
 * <p>P1-03：`convertAndSend` 返回只代表"写进本地 channel"，不代表 Broker 收了。
 * 这里等待 publish confirm（且检查 mandatory 的不可路由退回）后才写 {@code PUBLISHED}；
 * 拒绝、不可路由、确认超时都落到既有 {@code markFailed} 重试与死信流程。
 */
@Component
public class RabbitDispatchEventPublisher implements DispatchEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(RabbitDispatchEventPublisher.class);

    private final RabbitTemplate rabbitTemplate;
    private final DispatchEventOutboxService outboxService;
    private final DispatchOutboxMetrics metrics;
    private final DispatchOutboxProperties properties;
    /** null 表示同步等待确认（旧行为，供测试/回滚开关使用）。 */
    private final ExecutorService publishExecutor;

    public RabbitDispatchEventPublisher(RabbitTemplate rabbitTemplate,
                                        DispatchEventOutboxService outboxService,
                                        DispatchOutboxMetrics metrics,
                                        DispatchOutboxProperties properties) {
        this.rabbitTemplate = rabbitTemplate;
        this.outboxService = outboxService;
        this.metrics = metrics;
        this.properties = properties;
        this.publishExecutor = properties.isAsyncPublishEnabled() ? newPublishExecutor(properties) : null;
    }

    private ExecutorService newPublishExecutor(DispatchOutboxProperties properties) {
        int threads = Math.max(1, properties.getAsyncPublishThreads());
        int capacity = Math.max(1, properties.getAsyncPublishQueueCapacity());
        return new ThreadPoolExecutor(
                threads, threads, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(capacity),
                runnable -> {
                    Thread thread = new Thread(runnable, "dispatch-outbox-publish");
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy());
    }

    @PreDestroy
    void shutdown() {
        if (publishExecutor != null) {
            publishExecutor.shutdownNow();
        }
    }

    @Override
    public void publish(String eventType, String businessKey, Object payload) {
        DispatchDomainEvent event = DispatchDomainEvent.of(eventType, businessKey, payload);
        outboxService.savePending(event);
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    dispatch(event);
                }
            });
            return;
        }
        dispatch(event);
    }

    /**
     * P1-04：确认等待放到有界后台线程池；队列满时不丢事件，只留 PENDING 给重试调度器。
     * 未开启异步时保持原行为（afterCommit 内同步等待 confirm）。
     */
    private void dispatch(DispatchDomainEvent event) {
        if (publishExecutor == null) {
            claimAndPublish(event);
            return;
        }
        try {
            publishExecutor.execute(() -> claimAndPublish(event));
        } catch (RejectedExecutionException ex) {
            log.warn("Outbox 异步队列已满，事件留给重试调度器 eventId={} type={}",
                    event.getEventId(), event.getEventType());
        }
    }

    /** 领取后投递：领取失败（重复消息/已被其他实例抢占）直接放弃发送（包可见便于测试投递场景）。 */
    void claimAndPublish(DispatchDomainEvent event) {
        String claimToken = outboxService.claimEvent(event.getEventId());
        if (claimToken == null) {
            return;
        }
        event.setOutboxClaimToken(claimToken);
        publishEvent(event);
    }

    @Override
    public void publishEvent(DispatchDomainEvent event) {
        Timer.Sample sample = metrics.startPublishTimer();
        try {
            CorrelationData correlation = newCorrelationData(event.getEventId());
            rabbitTemplate.convertAndSend(
                    DispatchMessagingConfig.DISPATCH_EXCHANGE,
                    event.getEventType(),
                    event,
                    correlation
            );
            CorrelationData.Confirm confirm = correlation.getFuture()
                    .get(properties.getConfirmTimeoutMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
            if (!confirm.isAck()) {
                outboxService.markFailed(event.getEventId(),
                        "Broker rejected publish: " + confirm.getReason(), event.getOutboxClaimToken());
                return;
            }
            ReturnedMessage returned = correlation.getReturned();
            if (returned != null) {
                outboxService.markFailed(event.getEventId(),
                        "Message unroutable: " + returned.getReplyText(), event.getOutboxClaimToken());
                return;
            }
            outboxService.markPublished(event.getEventId(), event.getOutboxClaimToken());
        } catch (java.util.concurrent.TimeoutException ex) {
            outboxService.markFailed(event.getEventId(),
                    "Broker confirm timeout after " + properties.getConfirmTimeoutMillis() + "ms",
                    event.getOutboxClaimToken());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            outboxService.markFailed(event.getEventId(),
                    "Interrupted while waiting for broker confirm", event.getOutboxClaimToken());
        } catch (java.util.concurrent.ExecutionException ex) {
            Throwable cause = ex.getCause() == null ? ex : ex.getCause();
            outboxService.markFailed(event.getEventId(),
                    "Broker confirm failed: " + cause.getMessage(), event.getOutboxClaimToken());
        } catch (Exception ex) {
            outboxService.markFailed(event.getEventId(), ex.getMessage(), event.getOutboxClaimToken());
        } finally {
            metrics.recordPublishLatency(sample);
        }
    }

    /** 测试可覆盖：返回已完成的 CorrelationData 来模拟确认/拒绝/退回。 */
    CorrelationData newCorrelationData(String eventId) {
        return new CorrelationData(eventId);
    }
}
