package com.fsd.dispatch.event;

import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.fsd.dispatch.config.DispatchMessagingConfig;
import com.fsd.dispatch.config.DispatchOutboxProperties;
import com.fsd.dispatch.metrics.DispatchOutboxMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.amqp.core.AnonymousQueue;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;

/**
 * P1-03 的真实 Broker 验收：需要在可用的 RabbitMQ 上运行。
 *
 * <p>启用方式（不设置则整类跳过，CI 不强依赖 Broker）：</p>
 * <pre>
 * FSD_RABBITMQ_HOST=127.0.0.1 FSD_RABBITMQ_PORT=5672 FSD_RABBITMQ_USERNAME=guest FSD_RABBITMQ_PASSWORD=guest \
 *   mvn -pl fsd-dispatch -Dtest=RabbitBrokerConfirmIT test
 * </pre>
 *
 * <p>覆盖：正常确认 → PUBLISHED；不可路由（mandatory return）→ 失败重试；连接不可用 → 失败重试。
 * 进程重启/租约过期/领取令牌 fencing 与死信列表由
 * {@link DispatchEventOutboxDeliveryScenariosTest} 与 Outbox Mapper 的条件更新覆盖。</p>
 */
@EnabledIfEnvironmentVariable(named = "FSD_RABBITMQ_HOST", matches = ".+")
class RabbitBrokerConfirmIT {

    private CachingConnectionFactory connectionFactory;
    private RabbitAdmin admin;
    private DispatchEventOutboxService outboxService;

    @BeforeEach
    void setUp() {
        String host = System.getenv("FSD_RABBITMQ_HOST");
        int port = Integer.parseInt(System.getenv().getOrDefault("FSD_RABBITMQ_PORT", "5672"));
        connectionFactory = connection(host, port);
        admin = new RabbitAdmin(connectionFactory);
        admin.declareExchange(new TopicExchange(DispatchMessagingConfig.DISPATCH_EXCHANGE, true, false));
        outboxService = mock(DispatchEventOutboxService.class);
    }

    @AfterEach
    void tearDown() {
        if (connectionFactory != null) {
            connectionFactory.destroy();
        }
    }

    private CachingConnectionFactory connection(String host, int port) {
        CachingConnectionFactory factory = new CachingConnectionFactory(host, port);
        factory.setUsername(System.getenv().getOrDefault("FSD_RABBITMQ_USERNAME", "guest"));
        factory.setPassword(System.getenv().getOrDefault("FSD_RABBITMQ_PASSWORD", "guest"));
        factory.setConnectionTimeout(1_500);
        factory.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);
        factory.setPublisherReturns(true);
        return factory;
    }

    private RabbitTemplate template(CachingConnectionFactory factory) {
        RabbitTemplate rabbitTemplate = new RabbitTemplate(factory);
        rabbitTemplate.setMandatory(true);
        rabbitTemplate.setMessageConverter(new Jackson2JsonMessageConverter());
        return rabbitTemplate;
    }

    private RabbitDispatchEventPublisher publisher(RabbitTemplate rabbitTemplate) {
        DispatchOutboxProperties properties = new DispatchOutboxProperties();
        properties.setConfirmTimeoutMillis(10_000);
        return new RabbitDispatchEventPublisher(rabbitTemplate, outboxService,
                new DispatchOutboxMetrics(new SimpleMeterRegistry()), properties);
    }

    private DispatchDomainEvent event(String eventType) {
        return DispatchDomainEvent.builder()
                .eventId("it-" + System.nanoTime())
                .eventType(eventType)
                .businessKey("it-task")
                .outboxClaimToken("it-lease")
                .payload(java.util.Map.of("k", "v"))
                .build();
    }

    @Test
    void brokerAckShouldMarkPublished() {
        Queue queue = new AnonymousQueue();
        admin.declareQueue(queue);
        Binding binding = BindingBuilder.bind(queue)
                .to(new TopicExchange(DispatchMessagingConfig.DISPATCH_EXCHANGE, true, false))
                .with("dispatch.test.ack");
        admin.declareBinding(binding);

        DispatchDomainEvent event = event("dispatch.test.ack");
        publisher(template(connectionFactory)).publishEvent(event);

        verify(outboxService).markPublished(event.getEventId(), "it-lease");
    }

    @Test
    void unroutableMessageShouldEnterRetry() {
        DispatchDomainEvent event = event("dispatch.test.unroutable");
        publisher(template(connectionFactory)).publishEvent(event);

        verify(outboxService).markFailed(eq(event.getEventId()), contains("unroutable"), eq("it-lease"));
        verify(outboxService, never()).markPublished(eq(event.getEventId()), eq("it-lease"));
    }

    @Test
    void unavailableBrokerShouldEnterRetry() {
        String host = System.getenv("FSD_RABBITMQ_HOST");
        // 端口 1 没有 AMQP 服务：模拟连接中断/不可用
        CachingConnectionFactory broken = connection(host, 1);
        try {
            DispatchDomainEvent event = event("dispatch.test.ack");
            publisher(template(broken)).publishEvent(event);

            verify(outboxService).markFailed(eq(event.getEventId()), org.mockito.ArgumentMatchers.anyString(), eq("it-lease"));
            verify(outboxService, never()).markPublished(eq(event.getEventId()), eq("it-lease"));
        } finally {
            broken.destroy();
        }
    }
}
