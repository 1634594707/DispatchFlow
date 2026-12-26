package com.fsd.dispatch.geo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fsd.dispatch.config.GeoDispatchProperties;
import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.geo.spi.CoordinateBasis;
import com.fsd.dispatch.geo.spi.DispatchDistanceProvider;
import com.fsd.dispatch.geo.spi.DistanceMatrixResult;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * 距离链编排测试：auto 逐级降级、配置选择过滤、全部失败返回 empty。
 */
class DistanceProviderChainTest {

    private GeoPoint dest() {
        return new GeoPoint(new BigDecimal("121.07"), new BigDecimal("31.92"));
    }

    private DispatchDistanceProvider provider(String name, boolean available,
                                              Optional<DistanceMatrixResult> matrix) {
        DispatchDistanceProvider p = mock(DispatchDistanceProvider.class);
        when(p.providerName()).thenReturn(name);
        when(p.isAvailable()).thenReturn(available);
        when(p.batchDistance(anyList(), any(GeoPoint.class))).thenReturn(matrix);
        return p;
    }

    private DistanceProviderChain chain(List<DispatchDistanceProvider> providers, String selected) {
        GeoDispatchProperties properties = new GeoDispatchProperties();
        properties.setDistanceProvider(selected);
        return new DistanceProviderChain(providers, properties);
    }

    @Test
    void autoUsesFirstAvailableAndSkipsSecond() {
        DispatchDistanceProvider other = provider("other", true,
                Optional.of(new DistanceMatrixResult(List.of(2000D), "other", CoordinateBasis.GCJ02)));
        DispatchDistanceProvider local = provider("local-park", true,
                Optional.of(new DistanceMatrixResult(List.of(1000D), "local-park", CoordinateBasis.GCJ02)));

        DistanceProviderChain chain = chain(List.of(other, local), "auto");
        Optional<DistanceMatrixResult> result = chain.firstAvailable(List.of(), dest());

        assertThat(result).isPresent();
        assertThat(result.get().providerName()).isEqualTo("other");
        verify(local, never()).batchDistance(anyList(), any(GeoPoint.class));
    }

    @Test
    void autoFallsBackWhenFirstUnavailable() {
        DispatchDistanceProvider other = provider("other", false, Optional.empty());
        DispatchDistanceProvider local = provider("local-park", true,
                Optional.of(new DistanceMatrixResult(List.of(1000D), "local-park", CoordinateBasis.GCJ02)));

        DistanceProviderChain chain = chain(List.of(other, local), "auto");
        Optional<DistanceMatrixResult> result = chain.firstAvailable(List.of(), dest());

        assertThat(result).isPresent();
        assertThat(result.get().providerName()).isEqualTo("local-park");
        verify(other, never()).batchDistance(anyList(), any(GeoPoint.class));
    }

    @Test
    void autoFallsBackWhenFirstReturnsEmpty() {
        DispatchDistanceProvider other = provider("other", true, Optional.empty());
        DispatchDistanceProvider local = provider("local-park", true,
                Optional.of(new DistanceMatrixResult(List.of(1000D), "local-park", CoordinateBasis.GCJ02)));

        DistanceProviderChain chain = chain(List.of(other, local), "auto");
        Optional<DistanceMatrixResult> result = chain.firstAvailable(List.of(), dest());

        assertThat(result).isPresent();
        assertThat(result.get().providerName()).isEqualTo("local-park");
    }

    @Test
    void autoFallsBackWhenFirstProviderThrows() {
        DispatchDistanceProvider other = provider("other", true, Optional.empty());
        when(other.batchDistance(anyList(), any(GeoPoint.class)))
                .thenThrow(new IllegalStateException("provider failure"));
        DispatchDistanceProvider local = provider("local-park", true,
                Optional.of(new DistanceMatrixResult(List.of(1000D), "local-park", CoordinateBasis.GCJ02)));

        DistanceProviderChain chain = chain(List.of(other, local), "auto");
        Optional<DistanceMatrixResult> result = chain.firstAvailable(List.of(), dest());

        assertThat(result).isPresent();
        assertThat(result.get().providerName()).isEqualTo("local-park");
    }

    @Test
    void configuredAmapOnlySkipsLocal() {
        DispatchDistanceProvider other = provider("other", true,
                Optional.of(new DistanceMatrixResult(List.of(2000D), "other", CoordinateBasis.GCJ02)));
        DispatchDistanceProvider local = provider("local-park", true,
                Optional.of(new DistanceMatrixResult(List.of(1000D), "local-park", CoordinateBasis.GCJ02)));

        DistanceProviderChain chain = chain(List.of(other, local), "other");
        Optional<DistanceMatrixResult> result = chain.firstAvailable(List.of(), dest());

        assertThat(result).isPresent();
        assertThat(result.get().providerName()).isEqualTo("other");
        verify(local, never()).batchDistance(anyList(), any(GeoPoint.class));
        assertThat(chain.anyAvailable()).isTrue();
    }

    @Test
    void configuredLocalParkOnlySkipsAmap() {
        DispatchDistanceProvider other = provider("other", true,
                Optional.of(new DistanceMatrixResult(List.of(2000D), "other", CoordinateBasis.GCJ02)));
        DispatchDistanceProvider local = provider("local-park", true,
                Optional.of(new DistanceMatrixResult(List.of(1000D), "local-park", CoordinateBasis.GCJ02)));

        DistanceProviderChain chain = chain(List.of(other, local), "local-park");
        Optional<DistanceMatrixResult> result = chain.firstAvailable(List.of(), dest());

        assertThat(result).isPresent();
        assertThat(result.get().providerName()).isEqualTo("local-park");
        verify(other, never()).batchDistance(anyList(), any(GeoPoint.class));
    }

    @Test
    void allUnavailableReturnsEmpty() {
        DispatchDistanceProvider other = provider("other", false, Optional.empty());
        DispatchDistanceProvider local = provider("local-park", false, Optional.empty());

        DistanceProviderChain chain = chain(List.of(other, local), "auto");
        assertThat(chain.anyAvailable()).isFalse();
        assertThat(chain.firstAvailable(List.of(), dest())).isEmpty();
    }

    @Test
    void unknownSelectionMatchesNothing() {
        DispatchDistanceProvider other = provider("other", true,
                Optional.of(new DistanceMatrixResult(List.of(2000D), "other", CoordinateBasis.GCJ02)));

        DistanceProviderChain chain = chain(List.of(other), "no-such-provider");
        assertThat(chain.selectedProviders()).isEmpty();
        assertThat(chain.anyAvailable()).isFalse();
        assertThat(chain.firstAvailable(List.of(), dest())).isEmpty();
    }

    @Test
    void providerNameNormalizesSeparatorsAndCase() {
        DispatchDistanceProvider local = provider("localPark", true,
                Optional.of(new DistanceMatrixResult(List.of(1000D), "localPark", CoordinateBasis.GCJ02)));

        for (String token : List.of("local-park", "local_park", "Local Park", "LOCALPARK")) {
            DistanceProviderChain chain = chain(List.of(local), token);
            assertThat(chain.selectedProviders()).hasSize(1);
            assertThat(chain.selectedProviders().get(0).providerName()).isEqualTo("localPark");
        }
    }
}
