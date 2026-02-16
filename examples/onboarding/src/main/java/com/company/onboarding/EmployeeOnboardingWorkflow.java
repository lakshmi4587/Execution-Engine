package com.company.onboarding;

import com.company.durable.DurableContext;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

public class EmployeeOnboardingWorkflow {

    public void run(DurableContext ctx, OnboardingRequest request, CrashSimulator crashSimulator, Executor executor) {
        String employeeRecord = ctx.step("create-record", String.class, () -> {
            // This block simulates a non-idempotent side effect.
            System.out.println("[SideEffect] Creating employee record for " + request.employeeName());
            Thread.sleep(300);
            return "record-" + request.employeeId();
        });
        System.out.println("Create record result: " + employeeRecord);

        crashSimulator.crashIfNeeded("after-create-record");

        DurableContext laptopCtx = ctx.fork("laptop");
        DurableContext accessCtx = ctx.fork("access");

        CompletableFuture<String> laptopFuture = CompletableFuture.supplyAsync(() -> laptopCtx.step("provision-laptop", String.class, () -> {
            System.out.println("[SideEffect] Provisioning laptop for " + request.employeeName());
            Thread.sleep(600);
            return "laptop-ready";
        }), executor);

        CompletableFuture<String> accessFuture = CompletableFuture.supplyAsync(() -> accessCtx.step("provision-access", String.class, () -> {
            System.out.println("[SideEffect] Provisioning access for " + request.employeeName());
            Thread.sleep(500);
            return "access-ready";
        }), executor);

        String laptop = laptopFuture.join();
        String access = accessFuture.join();
        System.out.println("Parallel results: " + laptop + ", " + access);

        crashSimulator.crashIfNeeded("after-provision");

        String email = ctx.step("send-welcome-email", String.class, () -> {
            System.out.println("[SideEffect] Sending welcome email to " + request.employeeName());
            Thread.sleep(250);
            return "welcome-email-sent";
        });

        System.out.println("Email step result: " + email);
        System.out.println("Workflow completed for: " + request.employeeId());
    }
}
