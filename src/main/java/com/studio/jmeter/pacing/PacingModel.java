package com.studio.jmeter.pacing;

/**
 * Pure Little's Law workload and dynamic pacing calculator.
 *
 * <pre>
 *   Little's Law (closed workload):
 *     N = X * T_cycle
 *     T_cycle = N / X
 *     T_cycle_min = R + T_think
 *     P_gap = max(0, T_cycle - (R + T_think))
 * </pre>
 */
public final class PacingModel {
    private PacingModel() { }

    public enum ThroughputUnit {
        ITERATIONS_PER_SEC("Iterations / sec (TPS)"),
        ITERATIONS_PER_MIN("Iterations / min (TPM)"),
        ITERATIONS_PER_HOUR("Iterations / hr (TPH)"),
        HITS_PER_SEC("Sampler Hits / sec");

        public final String label;
        ThroughputUnit(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    public enum PacingMode {
        DYNAMIC_FLOW_CONTROL("Dynamic Iteration Pacing (Flow Control Action + Groovy)"),
        CONSTANT_THROUGHPUT("Constant Throughput Timer (Target RPM)"),
        PRECISE_THROUGHPUT("Precise Throughput Timer (Poisson Arrivals)");

        public final String label;
        PacingMode(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    public static final class Input {
        public final double targetThroughput;
        public final ThroughputUnit unit;
        public final int threads;
        public final long responseTimeMs;
        public final long thinkTimeMs;
        public final int enabledSamplers;
        public final double jitterPercent;

        public Input(double targetThroughput, ThroughputUnit unit, int threads,
                     long responseTimeMs, long thinkTimeMs, int enabledSamplers, double jitterPercent) {
            this.targetThroughput = Math.max(0.0, targetThroughput);
            this.unit = unit == null ? ThroughputUnit.ITERATIONS_PER_SEC : unit;
            this.threads = Math.max(0, threads);
            this.responseTimeMs = Math.max(0L, responseTimeMs);
            this.thinkTimeMs = Math.max(0L, thinkTimeMs);
            this.enabledSamplers = Math.max(1, enabledSamplers);
            this.jitterPercent = Math.max(0.0, Math.min(50.0, jitterPercent));
        }
    }

    public static final class Result {
        public final double iterationsPerSec;
        public final double hitsPerSec;
        public final long minCycleMs;
        public final long targetCycleMs;
        public final long pacingGapMs;
        public final long jitterMinCycleMs;
        public final long jitterMaxCycleMs;
        public final boolean feasible;
        public final int minRequiredThreads;
        public final double maxAchievableIterPerSec;
        public final int suggestedRampUpSec;
        public final double constantThroughputRpm;
        public final String summaryStatus;

        Result(double iterationsPerSec, double hitsPerSec, long minCycleMs, long targetCycleMs,
               long pacingGapMs, long jitterMinCycleMs, long jitterMaxCycleMs, boolean feasible,
               int minRequiredThreads, double maxAchievableIterPerSec, int suggestedRampUpSec,
               double constantThroughputRpm, String summaryStatus) {
            this.iterationsPerSec = iterationsPerSec;
            this.hitsPerSec = hitsPerSec;
            this.minCycleMs = minCycleMs;
            this.targetCycleMs = targetCycleMs;
            this.pacingGapMs = pacingGapMs;
            this.jitterMinCycleMs = jitterMinCycleMs;
            this.jitterMaxCycleMs = jitterMaxCycleMs;
            this.feasible = feasible;
            this.minRequiredThreads = minRequiredThreads;
            this.maxAchievableIterPerSec = maxAchievableIterPerSec;
            this.suggestedRampUpSec = suggestedRampUpSec;
            this.constantThroughputRpm = constantThroughputRpm;
            this.summaryStatus = summaryStatus;
        }
    }

    public static double toIterationsPerSec(double value, ThroughputUnit unit, int enabledSamplers) {
        if (value <= 0.0) return 0.0;
        switch (unit) {
            case ITERATIONS_PER_MIN: return value / 60.0;
            case ITERATIONS_PER_HOUR: return value / 3600.0;
            case HITS_PER_SEC: return value / Math.max(1, enabledSamplers);
            case ITERATIONS_PER_SEC:
            default:
                return value;
        }
    }

    public static Result calculate(Input in) {
        double iterPerSec = toIterationsPerSec(in.targetThroughput, in.unit, in.enabledSamplers);
        double hitsPerSec = iterPerSec * in.enabledSamplers;
        long minCycleMs = in.responseTimeMs + in.thinkTimeMs;

        if (iterPerSec <= 0.0 || in.threads <= 0) {
            return new Result(iterPerSec, hitsPerSec, minCycleMs, 0L, 0L, 0L, 0L, false,
                    1, 0.0, 1, 0.0,
                    "Enter a positive Target Throughput and Thread count.");
        }

        long targetCycleMs = Math.round((in.threads / iterPerSec) * 1000.0);
        long gapMs = Math.max(0L, targetCycleMs - minCycleMs);

        long jitterMin = Math.max(minCycleMs, Math.round(targetCycleMs * (1.0 - in.jitterPercent / 100.0)));
        long jitterMax = Math.max(jitterMin, Math.round(targetCycleMs * (1.0 + in.jitterPercent / 100.0)));

        double minThreadsExact = iterPerSec * (minCycleMs / 1000.0);
        int minRequiredThreads = Math.max(1, (int) Math.ceil(minThreadsExact - 1e-9));
        double maxIterPerSec = minCycleMs > 0 ? (in.threads / (minCycleMs / 1000.0)) : Double.POSITIVE_INFINITY;
        double rpm = iterPerSec * in.enabledSamplers * 60.0;
        int suggestedRampUp = Math.max(1, Math.min(300, (int) Math.ceil(in.threads / 2.0)));

        boolean feasible = targetCycleMs >= minCycleMs;
        String status;
        if (feasible) {
            status = String.format("Feasible: Target cycle %d ms (Response %d ms + Think %d ms + Dynamic Pacing wait ~%d ms)",
                    targetCycleMs, in.responseTimeMs, in.thinkTimeMs, gapMs);
        } else {
            status = String.format(
                    "Under-provisioned! %d thread(s) can reach at most %.2f iter/s (cycle %d ms < min %d ms). Increase Threads to >= %d.",
                    in.threads, maxIterPerSec, targetCycleMs, minCycleMs, minRequiredThreads);
        }

        return new Result(iterPerSec, hitsPerSec, minCycleMs, targetCycleMs, gapMs,
                jitterMin, jitterMax, feasible, minRequiredThreads, maxIterPerSec,
                suggestedRampUp, rpm, status);
    }

    /**
     * Little's Law calculation from Total Volume &amp; Duration (matching Performance Engineering Suite).
     * When {@code usersOrZero <= 0}, automatically solves for the minimum required Users first.
     */
    public static Result calculateFromVolume(int usersOrZero, double totalVolume, double durationSec,
                                             double responseTimeSec, double thinkTimeSec,
                                             int enabledSamplers, double jitterPercent) {
        long respMs = Math.max(0L, Math.round(responseTimeSec * 1000.0));
        long thinkMs = Math.max(0L, Math.round(thinkTimeSec * 1000.0));
        long minCycleMs = respMs + thinkMs;

        if (totalVolume <= 0.0 || durationSec <= 0.0) {
            return new Result(0.0, 0.0, minCycleMs, 0L, 0L, 0L, 0L, false,
                    1, 0.0, 1, 0.0,
                    "Enter a positive Total Volume and Duration (seconds).");
        }

        double iterPerSec = totalVolume / durationSec;
        int effectiveUsers = usersOrZero;
        if (effectiveUsers <= 0) {
            double exactUsers = iterPerSec * Math.max(0.001, minCycleMs / 1000.0);
            effectiveUsers = Math.max(1, (int) Math.ceil(exactUsers - 1e-9));
        }
        return calculate(new Input(iterPerSec, ThroughputUnit.ITERATIONS_PER_SEC,
                effectiveUsers, respMs, thinkMs, enabledSamplers, jitterPercent));
    }
}
