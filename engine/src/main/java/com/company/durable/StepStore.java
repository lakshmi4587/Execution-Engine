package com.company.durable;

import java.time.Duration;

public interface StepStore {
    void initialize();

    StepAcquireResult acquireStep(String workflowId, String stepKey, Duration zombieTimeout);

    void markCompleted(String workflowId, String stepKey, String outputJson);

    void markFailed(String workflowId, String stepKey, String errorMessage);
}
