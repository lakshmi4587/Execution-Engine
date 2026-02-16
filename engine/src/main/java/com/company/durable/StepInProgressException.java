package com.company.durable;

public class StepInProgressException extends DurableExecutionException {
    public StepInProgressException(String stepKey) {
        super("Step is already in progress: " + stepKey);
    }
}
