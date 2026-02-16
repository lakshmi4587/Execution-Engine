package com.company.durable;

import java.util.function.Consumer;

public class WorkflowRunner {
    private final DurableEngine durableEngine;

    public WorkflowRunner(DurableEngine durableEngine) {
        this.durableEngine = durableEngine;
    }

    public void run(String workflowId, Consumer<DurableContext> workflow) {
        DurableContext context = new DurableContext(durableEngine, workflowId, "root");
        workflow.accept(context);
    }
}
