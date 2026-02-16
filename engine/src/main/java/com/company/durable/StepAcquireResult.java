package com.company.durable;

public record StepAcquireResult(Decision decision, String outputJson) {
    public enum Decision {
        ACQUIRED,
        CACHED,
        BLOCKED
    }

    public static StepAcquireResult acquired() {
        return new StepAcquireResult(Decision.ACQUIRED, null);
    }

    public static StepAcquireResult cached(String outputJson) {
        return new StepAcquireResult(Decision.CACHED, outputJson);
    }

    public static StepAcquireResult blocked() {
        return new StepAcquireResult(Decision.BLOCKED, null);
    }
}
