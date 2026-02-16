package com.company.durable;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

class DurableEngineBehaviorTest {

    @Test
    void forkCreatesIsolatedNamespaces() {
        InMemoryStepStore store = new InMemoryStepStore();
        DurableEngine engine = new DurableEngine(store, new DurableEngineConfig());
        DurableContext root = new DurableContext(engine, "wf-1", "root");
        DurableContext a = root.fork("a");
        DurableContext b = root.fork("b");

        String v1 = a.step("s1", String.class, () -> "A");
        String v2 = b.step("s1", String.class, () -> "B");

        Assertions.assertEquals("A", v1);
        Assertions.assertEquals("B", v2);
    }

    @Test
    void rerunSkipsCompletedSteps() {
        InMemoryStepStore store = new InMemoryStepStore();
        DurableEngine engine = new DurableEngine(store, new DurableEngineConfig());
        WorkflowRunner runner = new WorkflowRunner(engine);

        AtomicInteger sideEffectCount = new AtomicInteger(0);

        runner.run("wf-skip", ctx -> {
            String v = ctx.step("create", String.class, () -> {
                sideEffectCount.incrementAndGet();
                return "ok";
            });
            Assertions.assertEquals("ok", v);
        });

        runner.run("wf-skip", ctx -> {
            String v = ctx.step("create", String.class, () -> {
                sideEffectCount.incrementAndGet();
                return "should-not-run";
            });
            Assertions.assertEquals("ok", v);
        });

        Assertions.assertEquals(1, sideEffectCount.get());
    }

    @Test
    void parallelBranchesPersistAndSkipOnResume() throws Exception {
        InMemoryStepStore store = new InMemoryStepStore();
        DurableEngine engine = new DurableEngine(store, new DurableEngineConfig());
        WorkflowRunner runner = new WorkflowRunner(engine);

        AtomicInteger laptopCount = new AtomicInteger(0);
        AtomicInteger accessCount = new AtomicInteger(0);

        runParallelWorkflow(runner, laptopCount, accessCount);
        runParallelWorkflow(runner, laptopCount, accessCount);

        Assertions.assertEquals(1, laptopCount.get());
        Assertions.assertEquals(1, accessCount.get());
    }

    @Test
    void failedStepCanRetryOnRerun() {
        InMemoryStepStore store = new InMemoryStepStore();
        DurableEngine engine = new DurableEngine(store, new DurableEngineConfig());
        WorkflowRunner runner = new WorkflowRunner(engine);

        AtomicInteger attempts = new AtomicInteger(0);

        Assertions.assertThrows(DurableExecutionException.class, () ->
                runner.run("wf-retry", ctx -> ctx.step("flaky", String.class, () -> {
                    int current = attempts.incrementAndGet();
                    if (current == 1) {
                        throw new RuntimeException("first attempt fails");
                    }
                    return "ok";
                }))
        );

        runner.run("wf-retry", ctx -> {
            String v = ctx.step("flaky", String.class, () -> {
                int current = attempts.incrementAndGet();
                if (current == 1) {
                    throw new RuntimeException("first attempt fails");
                }
                return "ok";
            });
            Assertions.assertEquals("ok", v);
        });

        Assertions.assertEquals(2, attempts.get());
    }

    @Test
    void autoStepIdWorksWithoutManualId() {
        InMemoryStepStore store = new InMemoryStepStore();
        DurableEngine engine = new DurableEngine(store, new DurableEngineConfig());
        WorkflowRunner runner = new WorkflowRunner(engine);

        AtomicInteger count = new AtomicInteger(0);

        runAutoWorkflow(runner, count);
        runAutoWorkflow(runner, count);

        Assertions.assertEquals(1, count.get());
    }

    @Test
    void staleInProgressStepIsReclaimed() {
        InMemoryStepStore store = new InMemoryStepStore();
        store.put(
                "wf-zombie",
                "root:1:zombie-step",
                new InMemoryStepStore.Entry(StepStatus.IN_PROGRESS, null, null, Instant.now().minusSeconds(60))
        );

        DurableEngine engine = new DurableEngine(
                store,
                new DurableEngineConfig().setZombieTimeout(Duration.ofSeconds(5))
        );
        WorkflowRunner runner = new WorkflowRunner(engine);

        AtomicInteger counter = new AtomicInteger(0);
        runner.run("wf-zombie", ctx -> {
            String value = ctx.step("zombie-step", String.class, () -> {
                counter.incrementAndGet();
                return "recovered";
            });
            Assertions.assertEquals("recovered", value);
        });

        Assertions.assertEquals(1, counter.get());
    }

    private void runParallelWorkflow(WorkflowRunner runner, AtomicInteger laptopCount, AtomicInteger accessCount) {
        runner.run("wf-parallel", ctx -> {
            DurableContext laptop = ctx.fork("laptop");
            DurableContext access = ctx.fork("access");

            ExecutorService executor = Executors.newFixedThreadPool(2);
            try {
                var f1 = executor.submit((Callable<String>) () -> laptop.step("provision", String.class, () -> {
                    laptopCount.incrementAndGet();
                    return "laptop-ready";
                }));

                var f2 = executor.submit((Callable<String>) () -> access.step("provision", String.class, () -> {
                    accessCount.incrementAndGet();
                    return "access-ready";
                }));

                Assertions.assertEquals("laptop-ready", f1.get());
                Assertions.assertEquals("access-ready", f2.get());
            } catch (Exception e) {
                throw new RuntimeException(e);
            } finally {
                executor.shutdown();
                try {
                    executor.awaitTermination(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeException(e);
                }
            }
        });
    }

    private void runAutoWorkflow(WorkflowRunner runner, AtomicInteger count) {
        runner.run("wf-auto", ctx -> {
            String v = ctx.step(String.class, () -> {
                count.incrementAndGet();
                return "auto";
            });
            Assertions.assertEquals("auto", v);
        });
    }

    static class InMemoryStepStore implements StepStore {
        private final Map<String, Entry> map = new ConcurrentHashMap<>();

        @Override
        public void initialize() {
        }

        @Override
        public StepAcquireResult acquireStep(String workflowId, String stepKey, Duration zombieTimeout) {
            String key = k(workflowId, stepKey);
            Instant staleBefore = Instant.now().minus(zombieTimeout);

            synchronized (this) {
                Entry existing = map.get(key);
                if (existing == null) {
                    map.put(key, new Entry(StepStatus.IN_PROGRESS, null, null, Instant.now()));
                    return StepAcquireResult.acquired();
                }

                if (existing.status == StepStatus.COMPLETED) {
                    return StepAcquireResult.cached(existing.outputJson);
                }

                if (existing.status == StepStatus.IN_PROGRESS && existing.updatedAt.isAfter(staleBefore)) {
                    return StepAcquireResult.blocked();
                }

                map.put(key, new Entry(StepStatus.IN_PROGRESS, null, null, Instant.now()));
                return StepAcquireResult.acquired();
            }
        }

        @Override
        public void markCompleted(String workflowId, String stepKey, String outputJson) {
            synchronized (this) {
                map.put(k(workflowId, stepKey), new Entry(StepStatus.COMPLETED, outputJson, null, Instant.now()));
            }
        }

        @Override
        public void markFailed(String workflowId, String stepKey, String errorMessage) {
            synchronized (this) {
                map.put(k(workflowId, stepKey), new Entry(StepStatus.FAILED, null, errorMessage, Instant.now()));
            }
        }

        void put(String workflowId, String stepKey, Entry entry) {
            map.put(k(workflowId, stepKey), entry);
        }

        private String k(String workflowId, String stepKey) {
            return workflowId + "||" + stepKey;
        }

        record Entry(StepStatus status, String outputJson, String errorMessage, Instant updatedAt) {
        }
    }
}
