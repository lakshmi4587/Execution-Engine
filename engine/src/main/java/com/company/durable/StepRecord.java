package com.company.durable;

import java.time.Instant;

public record StepRecord(
        StepStatus status,
        String outputJson,
        String errorMessage,
        Instant updatedAt
) {
}
