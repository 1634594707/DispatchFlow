package com.fsd.dispatch.vo;

import java.util.List;

public record ExceptionBatchResult(long successCount, List<Item> items) {
    public record Item(Long exceptionId, String status, String message) {}
}
