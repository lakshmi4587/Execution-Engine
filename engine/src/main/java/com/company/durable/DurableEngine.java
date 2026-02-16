package com.company.durable;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.function.Supplier;

public class DurableEngine {
    private final StepStore stepStore;
    private final DurableEngineConfig config;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public DurableEngine(StepStore stepStore, DurableEngineConfig config) {
        this.stepStore = stepStore;
        this.config = config;
    }

    public void initialize() {
        stepStore.initialize();
    }

    public <T> T executeStep(String workflowId, String stepKey, Class<T> type, Callable<T> fn) {
        StepAcquireResult acquire = withRetry(
                () -> stepStore.acquireStep(workflowId, stepKey, config.getZombieTimeout()),
                "acquire step " + stepKey
        );

        if (acquire.decision() == StepAcquireResult.Decision.CACHED) {
            return deserialize(acquire.outputJson(), type);
        }

        if (acquire.decision() == StepAcquireResult.Decision.BLOCKED) {
            throw new StepInProgressException(stepKey);
        }

        try {
            T value = fn.call();
            withRetry(
                    () -> {
                        stepStore.markCompleted(workflowId, stepKey, serialize(value));
                        return null;
                    },
                    "mark completed " + stepKey
            );
            return value;
        } catch (Exception e) {
            withRetry(
                    () -> {
                        stepStore.markFailed(workflowId, stepKey, e.getMessage());
                        return null;
                    },
                    "mark failed " + stepKey
            );
            throw new DurableExecutionException("Step execution failed: " + stepKey, e);
        }
    }

    private <T> T deserialize(String json, Class<T> type) {
        if (type == Void.class) {
            return null;
        }
        try {
            return objectMapper.readValue(json, type);
        } catch (Exception e) {
            throw new DurableExecutionException("Failed to deserialize step result", e);
        }
    }

    private String serialize(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new DurableExecutionException("Failed to serialize step result", e);
        }
    }

    private <T> T withRetry(Supplier<T> fn, String operation) {
        int max = Math.max(1, config.getMaxRetries());
        Duration delay = config.getRetryDelay();
        RuntimeException last = null;

        for (int attempt = 1; attempt <= max; attempt++) {
            try {
                return fn.get();
            } catch (RuntimeException e) {
                last = e;
                if (attempt == max) {
                    break;
                }
                sleep(delay);
            }
        }

        throw new DurableExecutionException("Operation failed after retries: " + operation, last);
    }

    private void sleep(Duration delay) {
        try {
            Thread.sleep(delay.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DurableExecutionException("Retry sleep interrupted", e);
        }
    }
}
