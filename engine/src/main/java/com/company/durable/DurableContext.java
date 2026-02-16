package com.company.durable;

import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicLong;

public class DurableContext {
    private final DurableEngine engine;
    private final String workflowId;
    private final String namespace;
    private final AtomicLong sequence;

    DurableContext(DurableEngine engine, String workflowId, String namespace) {
        this.engine = engine;
        this.workflowId = workflowId;
        this.namespace = namespace;
        this.sequence = new AtomicLong(1);
    }

    public DurableContext fork(String branch) {
        return new DurableContext(engine, workflowId, namespace + "/" + branch);
    }

    public <T> T step(String id, Class<T> type, Callable<T> fn) {
        Objects.requireNonNull(id, "id");
        String stepKey = buildStepKey(id);
        return engine.executeStep(workflowId, stepKey, type, fn);
    }

    @SuppressWarnings("unchecked")
    public <T> T step(String id, Callable<T> fn) {
        Objects.requireNonNull(id, "id");
        String stepKey = buildStepKey(id);
        return engine.executeStep(workflowId, stepKey, (Class<T>) Object.class, fn);
    }

    public <T> T step(Class<T> type, Callable<T> fn) {
        String autoId = autoStepId();
        String stepKey = buildStepKey(autoId);
        return engine.executeStep(workflowId, stepKey, type, fn);
    }

    @SuppressWarnings("unchecked")
    public <T> T step(Callable<T> fn) {
        String autoId = autoStepId();
        String stepKey = buildStepKey(autoId);
        return engine.executeStep(workflowId, stepKey, (Class<T>) Object.class, fn);
    }

    private String buildStepKey(String id) {
        return namespace + ":" + sequence.getAndIncrement() + ":" + id;
    }

    private String autoStepId() {
        StackTraceElement[] stack = Thread.currentThread().getStackTrace();
        String fallback = "auto-step";
        for (StackTraceElement e : stack) {
            String cls = e.getClassName();
            if (!cls.equals(Thread.class.getName()) && !cls.equals(DurableContext.class.getName())) {
                return "auto@" + cls + "#" + e.getMethodName() + ":" + e.getLineNumber();
            }
        }
        return fallback;
    }
}
