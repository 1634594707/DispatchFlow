package com.fsd.dispatch.event;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fsd.dispatch.config.DispatchOutboxProperties;
import com.fsd.dispatch.metrics.DispatchOutboxMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

/**
 * P1-03：Outbox 的 PUBLISHED 必须建立在 Broker 确认之上。
 * 覆盖：正常确认、Broker 拒绝（nack）、mandatory 不可路由退回、确认超时、发送异常。
 */
@ExtendWith(MockitoExtension.class)
class RabbitDispatchEventPublisherTest {

    @Mock
    private RabbitTemplate rabbitTemplate;

    @Mock
    private DispatchEventOutboxService outboxService;

    private DispatchOutboxProperties properties() {
        DispatchOutboxProperties properties = new DispatchOutboxProperties();
        properties.setConfirmTimeoutMillis(200);
        return properties;
    }

    private RabbitDispatchEventPublisher publisher(ConfirmBehavior behavior) {
        return new RabbitDispatchEventPublisher(rabbitTemplate, outboxService,
                new DispatchOutboxMetrics(new SimpleMeterRegistry()), properties()) {
            @Override
            CorrelationData newCorrelationData(String eventId) {
                CorrelationData data = new CorrelationData(eventId);
                behavior.apply(data);
                return data;
            }
        };
    }

    private DispatchDomainEvent event() {
        return DispatchDomainEvent.builder()
                .eventId("evt-1")
                .outboxClaimToken("lease-1")
                .eventType("dispatch.task.created")
                .businessKey("task-1")
                .build();
    }

    @Test
    void publishEventShouldMarkPublishedOnlyAfterBrokerAck() {
        publisher(data -> data.getFuture().complete(new CorrelationData.Confirm(true, null)))
                .publishEvent(event());

        verify(rabbitTemplate).convertAndSend(anyString(), anyString(), any(Object.class), any(CorrelationData.class));
        verify(outboxService).markPublished("evt-1", "lease-1");
    }

    /** P1-04：开启异步后调用线程只负责落 Outbox，确认由后台线程完成。 */
    @Test
    void asyncPublishShouldReturnBeforeBrokerConfirmButEventuallyPublish() {
        DispatchOutboxProperties properties = properties();
        properties.setAsyncPublishEnabled(true);
        when(outboxService.claimEvent(anyString())).thenReturn("lease-async");
        RabbitDispatchEventPublisher publisher = new RabbitDispatchEventPublisher(
                rabbitTemplate, outboxService, new DispatchOutboxMetrics(new SimpleMeterRegistry()), properties) {
            @Override
            CorrelationData newCorrelationData(String eventId) {
                CorrelationData data = new CorrelationData(eventId);
                data.getFuture().complete(new CorrelationData.Confirm(true, null));
                return data;
            }
        };

        publisher.publish("TASK_ASSIGNED", "task-async", Map.of("k", "v"));

        verify(outboxService).savePending(any(DispatchDomainEvent.class));
        verify(outboxService, timeout(2000)).markPublished(anyString(), eq("lease-async"));
    }

    @Test
    void brokerNackShouldEnterRetryInsteadOfPublished() {
        publisher(data -> data.getFuture().complete(new CorrelationData.Confirm(false, "rejected")))
                .publishEvent(event());

        verify(outboxService).markFailed(eq("evt-1"), contains("rejected"), eq("lease-1"));
        verify(outboxService, never()).markPublished(anyString(), anyString());
    }

    @Test
    void unroutableReturnShouldEnterRetryInsteadOfPublished() {
        publisher(data -> {
            Message message = new Message(new byte[0]);
            data.setReturned(new ReturnedMessage(message, 312, "NO_ROUTE", "fsd.dispatch.exchange", "dispatch.unknown"));
            data.getFuture().complete(new CorrelationData.Confirm(true, null));
        }).publishEvent(event());

        verify(outboxService).markFailed(eq("evt-1"), contains("NO_ROUTE"), eq("lease-1"));
        verify(outboxService, never()).markPublished(anyString(), anyString());
    }

    @Test
    void confirmTimeoutShouldEnterRetry() {
        // 不完成 future：模拟 Broker 一直不确认
        publisher(data -> { }).publishEvent(event());

        verify(outboxService).markFailed(eq("evt-1"), contains("timeout"), eq("lease-1"));
        verify(outboxService, never()).markPublished(anyString(), anyString());
    }

    @Test
    void sendFailureShouldEnterRetry() {
        doThrow(new RuntimeException("broker down"))
                .when(rabbitTemplate).convertAndSend(anyString(), anyString(), any(Object.class), any(CorrelationData.class));

        publisher(data -> data.getFuture().complete(new CorrelationData.Confirm(true, null)))
                .publishEvent(event());

        verify(outboxService).markFailed("evt-1", "broker down", "lease-1");
        verify(outboxService, never()).markPublished(anyString(), anyString());
    }

    @FunctionalInterface
    private interface ConfirmBehavior {
        void apply(CorrelationData data);
    }
}
