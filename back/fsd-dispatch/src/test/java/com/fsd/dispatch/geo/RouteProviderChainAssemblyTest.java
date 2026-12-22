package com.fsd.dispatch.geo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fsd.dispatch.config.GeoDispatchProperties;
import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.geo.local.DbRoadGraphRouteService;
import com.fsd.dispatch.geo.spi.RouteProvider;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

/**
 * 容器装配验证：不启动完整 Spring Boot（无 DB/Redis），仅验证 {@code List<RouteProvider>}
 * 注入时按 {@code @Order} 排序，以及配置选择过滤在真实容器中生效。
 */
class RouteProviderChainAssemblyTest {

    @Configuration
    static class TestConfig {

        @Bean
        @Order(10)
        RouteProvider otherStub() {
            return new StubProvider("other", true);
        }

        @Bean
        @Order(20)
        RouteProvider localStub() {
            return new StubProvider("localGraph", true);
        }

        @Bean
        GeoDispatchProperties properties() {
            return new GeoDispatchProperties();
        }

        @Bean
        RoadRouteCollisionValidator collisionValidator() {
            RoadRouteCollisionValidator validator = mock(RoadRouteCollisionValidator.class);
            when(validator.applyValidation(any(RoadRouteResult.class))).thenAnswer(inv -> inv.getArgument(0));
            return validator;
        }

        @Bean
        DbRoadGraphRouteService dbRoadGraphRouteService() {
            DbRoadGraphRouteService service = mock(DbRoadGraphRouteService.class);
            when(service.isEnabled()).thenReturn(false);
            return service;
        }

        @Bean
        ChainedRoadRouteService chain(List<RouteProvider> providers,
                                      RoadRouteCollisionValidator validator,
                                      GeoDispatchProperties properties) {
            return new ChainedRoadRouteService(providers, validator, properties);
        }
    }

    @Test
    void listInjectionOrdersByOrderAnnotation() {
        try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext(TestConfig.class)) {
            ctx.getBean(GeoDispatchProperties.class).setRouteProvider("auto");
            ChainedRoadRouteService chain = ctx.getBean(ChainedRoadRouteService.class);
            List<RouteProvider> selected = chain.selectedProviders();
            assertThat(selected).hasSize(2);
            assertThat(selected.get(0).providerName()).isEqualTo("other");
            assertThat(selected.get(1).providerName()).isEqualTo("localGraph");
            assertThat(chain.isAvailable()).isTrue();
        }
    }

    @Test
    void configuredSelectionFiltersBeansByNormalizedName() {
        try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext(TestConfig.class)) {
            GeoDispatchProperties properties = ctx.getBean(GeoDispatchProperties.class);
            properties.setRouteProvider("local-graph");
            ChainedRoadRouteService chain = ctx.getBean(ChainedRoadRouteService.class);
            List<RouteProvider> selected = chain.selectedProviders();
            assertThat(selected).hasSize(1);
            assertThat(selected.get(0).providerName()).isEqualTo("localGraph");
        }
    }

    /** 极简桩：恒可用，返回空折线，仅用于装配顺序与过滤验证。 */
    static class StubProvider implements RouteProvider {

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
        public RoadRouteResult planDrivingRoute(GeoPoint origin, GeoPoint destination) {
            return new RoadRouteResult(List.of(), 0D, RoadRouteSource.STRAIGHT_LINE);
        }
    }
}
