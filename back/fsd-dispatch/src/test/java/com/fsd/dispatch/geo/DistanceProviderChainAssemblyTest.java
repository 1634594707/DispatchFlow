package com.fsd.dispatch.geo;

import static org.assertj.core.api.Assertions.assertThat;

import com.fsd.dispatch.config.GeoDispatchProperties;
import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.geo.spi.DispatchDistanceProvider;
import com.fsd.dispatch.geo.spi.DistanceMatrixResult;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

/**
 * 容器装配验证：不启动完整 Spring Boot（无 DB/Redis），仅验证 {@code List<DispatchDistanceProvider>}
 * 注入时按 {@code @Order} 排序，以及配置选择过滤在真实容器中生效。
 */
class DistanceProviderChainAssemblyTest {

    @Configuration
    static class TestConfig {

        @Bean
        @Order(10)
        DispatchDistanceProvider otherStub() {
            return new StubProvider("other", true);
        }

        @Bean
        @Order(20)
        DispatchDistanceProvider localStub() {
            return new StubProvider("local-park", true);
        }

        @Bean
        GeoDispatchProperties properties() {
            return new GeoDispatchProperties();
        }

        @Bean
        DistanceProviderChain distanceChain(List<DispatchDistanceProvider> providers,
                                            GeoDispatchProperties properties) {
            return new DistanceProviderChain(providers, properties);
        }
    }

    @Test
    void listInjectionOrdersByOrderAnnotation() {
        try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext(TestConfig.class)) {
            ctx.getBean(GeoDispatchProperties.class).setDistanceProvider("auto");
            DistanceProviderChain chain = ctx.getBean(DistanceProviderChain.class);
            List<DispatchDistanceProvider> selected = chain.selectedProviders();
            assertThat(selected).hasSize(2);
            assertThat(selected.get(0).providerName()).isEqualTo("other");
            assertThat(selected.get(1).providerName()).isEqualTo("local-park");
            assertThat(chain.anyAvailable()).isTrue();
        }
    }

    @Test
    void configuredSelectionFiltersBeans() {
        try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext(TestConfig.class)) {
            GeoDispatchProperties properties = ctx.getBean(GeoDispatchProperties.class);
            properties.setDistanceProvider("local-park");
            DistanceProviderChain chain = ctx.getBean(DistanceProviderChain.class);
            List<DispatchDistanceProvider> selected = chain.selectedProviders();
            assertThat(selected).hasSize(1);
            assertThat(selected.get(0).providerName()).isEqualTo("local-park");
        }
    }

    /** 极简桩：恒可用，返回空矩阵，仅用于装配顺序验证。 */
    static class StubProvider implements DispatchDistanceProvider {
        private final String name;
        private final boolean available;

        StubProvider(String name, boolean available) {
            this.name = name;
            this.available = available;
        }

        @Override
        public String providerName() {
            return name;
        }

        @Override
        public boolean isAvailable() {
            return available;
        }

        @Override
        public Optional<DistanceMatrixResult> batchDistance(List<GeoPoint> origins, GeoPoint destination) {
            return Optional.empty();
        }
    }
}
