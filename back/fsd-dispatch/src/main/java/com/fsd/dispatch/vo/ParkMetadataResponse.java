package com.fsd.dispatch.vo;

import java.math.BigDecimal;
import lombok.Builder;

@Builder
public record ParkMetadataResponse(Long parkId,
                                   String parkCode,
                                   String parkName,
                                   String scenarioCode,
                                   BigDecimal anchorLng,
                                   BigDecimal anchorLat,
                                   BigDecimal centerLng,
                                   BigDecimal centerLat,
                                   Integer parkWidthPx,
                                   Integer parkHeightPx,
                                   BigDecimal parkWidthMeters,
                                   BigDecimal parkHeightMeters,
                                   String mapProvider) {}
