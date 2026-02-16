# Native Durable Execution Engine (Java + PostgreSQL)

This repository implements a durable workflow engine in native Java code, backed by PostgreSQL.

## Deliverables

1. `engine/`
- Core durable engine (`DurableContext`, `DurableEngine`, `StepStore`, `JdbcStepStore`, `WorkflowRunner`).

2. `examples/onboarding/`
- Employee onboarding workflow:
- Step 1: Create Record (sequential)
- Step 2: Provision Laptop (parallel)
- Step 3: Provision Access (parallel)
- Step 4: Send Welcome Email (sequential)

3. `app/`
- CLI entrypoint (`App.java`) that:
- starts workflow
- supports crash simulation (`--crash-at`)
- resumes workflow by re-running with same `--workflow-id`

4. `README.md`
- Documents sequence tracking for loops/conditionals and thread safety.

5. `Prompts.txt`
- Contains AI prompts used during development.

## Core API

Manual step id:

```java
ctx.step("create-record", String.class, () -> createRecord());
```

Bonus automatic id (no manual step name required):

```java
ctx.step(String.class, () -> createRecord());
```

## Sequence Tracking (Loops, Conditionals, Parallel)

Each step key is:

```text
{namespace}:{sequence}:{id}
```

Examples:
- `root:1:create-record`
- `root/laptop:1:provision-laptop`

How it works:
- Each `DurableContext` has an internal atomic sequence counter.
- `ctx.fork("branch")` creates isolated namespaces for parallel branches.
- In loops/conditionals, sequence advances deterministically along the executed path.
- On rerun with same `workflow_id`, the same logical step keys map to persisted rows.

## Durability and Correctness

`durable_steps` table stores:
- `workflow_id`
- `step_key`
- `status` (`IN_PROGRESS`, `COMPLETED`, `FAILED`)
- serialized `output_json`
- timestamps (`created_at`, `updated_at`)

Before executing a step, engine checks storage:
- if `COMPLETED`, returns cached output (side effect not re-run)
- if available/reclaimed, executes and commits result
- if fresh `IN_PROGRESS`, blocks duplicate execution

## Concurrency and Thread Safety

- Parallel workflow logic uses `CompletableFuture` in onboarding example.
- Database safety is enforced by:
- row-level locks (`SELECT ... FOR UPDATE`)
- PK constraint on `(workflow_id, step_key)`
- state transition writes (`IN_PROGRESS -> COMPLETED/FAILED`)
- retry wrapper in engine for transient write/contention failures

## Zombie Step Handling

Zombie step = crash after external side effect but before DB commit.

Mitigation:
- engine records `updated_at` for each step
- if a step remains `IN_PROGRESS` beyond `zombieTimeout`, it is reclaimed and retried
- fresh `IN_PROGRESS` is treated as active and blocked

## PostgreSQL Configuration

You can pass DB config using environment variables:
- `DB_URL` (default `jdbc:postgresql://localhost:5432/postgres`)
- `DB_USER` (default `postgres`)
- `DB_PASSWORD` (default empty)

Or pass via CLI args:
- `--db-url`
- `--db-user`
- `--db-password`

The app auto-creates `durable_steps` if missing.

## Build

```bash
mvn -q clean package
```

## Run

```bash
mvn -q -f app/pom.xml exec:java "-Dexec.args=--workflow-id wf-1 --employee-id emp-77 --name Bob --db-url jdbc:postgresql://localhost:5432/yourdb --db-user postgres --db-password yourpassword"
```

## Crash + Resume Demo

1. Crash after step 1:

```bash
mvn -q -f app/pom.xml exec:java "-Dexec.args=--workflow-id wf-2 --employee-id emp-88 --name Carol --crash-at after-create-record --db-url jdbc:postgresql://localhost:5432/yourdb --db-user postgres --db-password yourpassword"
```

2. Resume:

```bash
mvn -q -f app/pom.xml exec:java "-Dexec.args=--workflow-id wf-2 --employee-id emp-88 --name Carol --db-url jdbc:postgresql://localhost:5432/yourdb --db-user postgres --db-password yourpassword"
```

Expected behavior: previously completed steps are skipped and not re-executed.

## Tests

Run tests:

```bash
mvn -q test
```

Current test coverage in `engine/src/test/java/com/company/durable/DurableEngineBehaviorTest.java`:
- namespace isolation with `fork`
- rerun skips completed steps
- parallel branches remain durable across reruns
- failed step retried successfully on rerun
- stale `IN_PROGRESS` step reclamation (zombie handling)
- automatic step-id API behavior
