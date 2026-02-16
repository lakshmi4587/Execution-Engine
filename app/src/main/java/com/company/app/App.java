package com.company.app;

import com.company.durable.DurableEngine;
import com.company.durable.DurableEngineConfig;
import com.company.durable.JdbcStepStore;
import com.company.durable.StepStore;
import com.company.durable.WorkflowRunner;
import com.company.onboarding.CrashSimulator;
import com.company.onboarding.EmployeeOnboardingWorkflow;
import com.company.onboarding.OnboardingRequest;
import com.company.onboarding.SimulatedCrashException;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class App {
    public static void main(String[] args) {
        Map<String, String> cli = parseArgs(args);

        String workflowId = cli.getOrDefault("workflow-id", "wf-001");
        String employeeId = cli.getOrDefault("employee-id", "emp-1001");
        String employeeName = cli.getOrDefault("name", "Alice");
        String crashAt = cli.get("crash-at");
        String dbUrl = firstNonBlank(
                cli.get("db-url"),
                System.getenv("DB_URL"),
                "jdbc:postgresql://localhost:5432/zeotap"
        );
        String dbUser = firstNonBlank(
                cli.get("db-user"),
                System.getenv("DB_USER"),
                "postgres"
        );
        String dbPassword = firstNonBlank(
                cli.get("db-password"),
                System.getenv("DB_PASSWORD"),
                ""
        );

        HikariConfig hikariConfig = new HikariConfig();
        hikariConfig.setJdbcUrl(dbUrl);
        hikariConfig.setUsername(dbUser);
        hikariConfig.setPassword(dbPassword);
        hikariConfig.setMaximumPoolSize(10);

        ExecutorService executor = Executors.newFixedThreadPool(4);
        try (HikariDataSource dataSource = new HikariDataSource(hikariConfig)) {

            StepStore stepStore = new JdbcStepStore(dataSource);
            DurableEngine engine = new DurableEngine(
                    stepStore,
                    new DurableEngineConfig().setZombieTimeout(Duration.ofSeconds(20))
            );

            engine.initialize();

            WorkflowRunner runner = new WorkflowRunner(engine);
            EmployeeOnboardingWorkflow workflow = new EmployeeOnboardingWorkflow();

            System.out.println("DB config: url=" + dbUrl + ", user=" + dbUser + ", passwordSet=" + !dbPassword.isBlank());
            System.out.println("Running workflow id=" + workflowId + " for " + employeeName + " (" + employeeId + ")");
            if (crashAt != null) {
                System.out.println("Crash simulation enabled at point: " + crashAt);
            }

            runner.run(workflowId, ctx -> workflow.run(
                    ctx,
                    new OnboardingRequest(employeeId, employeeName),
                    new CrashSimulator(crashAt),
                    executor
            ));

            System.out.println("Done.");
        } catch (SimulatedCrashException e) {
            System.err.println("Process terminated intentionally: " + e.getMessage());
            System.exit(42);
        } catch (Exception e) {
            System.err.println("Workflow failed: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        } finally {
            executor.shutdown();
            try {
                if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                    executor.shutdownNow();
                }
            } catch (InterruptedException e) {
                executor.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }

    private static Map<String, String> parseArgs(String[] args) {
        Map<String, String> out = new HashMap<>();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (arg.startsWith("--") && i + 1 < args.length) {
                out.put(arg.substring(2), args[++i]);
            }
        }
        return out;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "";
    }
}
