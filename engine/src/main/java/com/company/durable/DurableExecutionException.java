package com.company.durable;

public class DurableExecutionException extends RuntimeException {
    public DurableExecutionException(String message, Throwable cause) {
        super(message, cause);
    }

    public DurableExecutionException(String message) {
        super(message);
    }
}
