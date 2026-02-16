package com.company.onboarding;

public class CrashSimulator {
    private final String crashAt;

    public CrashSimulator(String crashAt) {
        this.crashAt = crashAt;
    }

    public void crashIfNeeded(String point) {
        if (crashAt != null && crashAt.equalsIgnoreCase(point)) {
            throw new SimulatedCrashException("Simulated crash at point: " + point);
        }
    }
}
