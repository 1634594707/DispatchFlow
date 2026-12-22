package com.fsd.dispatch.geo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fsd.dispatch.config.GeoDispatchProperties;
import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.geo.spi.RouteProvider;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 链式路由降级测试：首 provider 不可用时落到下一跳；全部不可用时直线兜底。
 */
class ChainedRoadRouteServiceDegradeTest {

    private GeoPoint point(String lng, String lat) {
        return new GeoPoint(new BigDecimal(lng), new BigDecimal(lat));
    }

    private RoadRouteCollisionValidator passthroughValidator() {
        RoadRouteCollisionValidator validator = mock(RoadRouteCollisionValidator.class);
        when(validator.applyValidation(any(RoadRouteResult.class))).thenAnswer(inv -> inv.getArgument(0));
        return validator;
    }

    @Test
    void shouldFallBackToNextProviderWhenFirstUnavailable() {
        GeoPoint a = point("121.06", "31.91");
        GeoPoint mid = point("121.065", "31.915");
        GeoPoint b = point("121.07", "31.92");
        RoadRouteResult localResult = new RoadRouteResult(List.of(a, mid, b), 120D, RoadRouteSource.LOCAL_GRAPH);

        RouteProvider unavailable = new StubProvider("other", false, null);
        RouteProvider local = new StubProvider("localGraph", true, localResult);

        ChainedRoadRouteService chain = new ChainedRoadRouteService(
                List.of(unavailable, local), passthroughValidator(), new GeoDispatchProperties());

        RoadRouteResult out = chain.planDrivingRoute(a, b);
        assertThat(out.source()).isEqualTo(RoadRouteSource.LOCAL_GRAPH);
    }

    @Test
    void shouldReturnStraightLineWhenNoProviderAvailable() {
        GeoPoint a = point("121.06", "31.91");
        GeoPoint b = point("121.07", "31.92");

        RouteProvider off1 = new StubProvider("other", false, null);
        RouteProvider off2 = new StubProvider("localGraph", false, null);

        ChainedRoadRouteService chain = new ChainedRoadRouteService(
                List.of(off1, off2), passthroughValidator(), new GeoDispatchProperties());

        RoadRouteResult out = chain.planDrivingRoute(a, b);
        assertThat(out.source()).isEqualTo(RoadRouteSource.STRAIGHT_LINE);
        assertThat(out.polyline()).isEmpty();
    }

    private static final class StubProvider implements RouteProvider {

        private final String name;
        private final boolean available;
        private final RoadRouteResult result;

        private StubProvider(String name, boolean available, RoadRouteResult result) {
            this.name = name;
            this.available = available;
            this.result = result;
        }

        @Override
        public boolean isAvailable() {
            return available;
        }

        @Override
        public RoadRouteResult planDrivingRoute(GeoPoint origin, GeoPoint destination) {
            return result;
        }

        @Override
        public String providerName() {
            return name;
        }
    }
}
