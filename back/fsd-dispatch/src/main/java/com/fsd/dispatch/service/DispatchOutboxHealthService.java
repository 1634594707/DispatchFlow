package com.fsd.dispatch.service;

public interface DispatchOutboxHealthService {

    OutboxCounts counts();

    record OutboxCounts(long pending, long failed) {
    }
}
