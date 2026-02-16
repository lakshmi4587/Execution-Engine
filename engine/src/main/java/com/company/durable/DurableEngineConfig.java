package com.company.durable;

import java.time.Duration;

public final class DurableEngineConfig {
    private Duration zombieTimeout = Duration.ofSeconds(30);
    private int maxRetries = 5;
    private Duration retryDelay = Duration.ofMillis(100);

    public Duration getZombieTimeout() {
        return zombieTimeout;
    }

    public DurableEngineConfig setZombieTimeout(Duration zombieTimeout) {
        this.zombieTimeout = zombieTimeout;
        return this;
    }

    public int getMaxRetries() {
        return maxRetries;
    }

    public DurableEngineConfig setMaxRetries(int maxRetries) {
        this.maxRetries = maxRetries;
        return this;
    }

    public Duration getRetryDelay() {
        return retryDelay;
    }

    public DurableEngineConfig setRetryDelay(Duration retryDelay) {
        this.retryDelay = retryDelay;
        return this;
    }
}
