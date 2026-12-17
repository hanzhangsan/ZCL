package com.zcl.performance;

public final class ThermalRegression {
    public static void main(String[] args) {
        ThermalPolicy policy = new ThermalPolicy();
        check(policy.update(3, 0) == 3);
        check(policy.update(0, 1000) == 3);
        check(policy.update(0, 60999) == 3);
        check(policy.update(1, 61000) == 1);
        check(policy.update(0, 62000) == 1);
        check(policy.update(2, 63000) == 2);
        check(policy.update(0, 64000) == 2);
        check(policy.update(0, 124000) == 0);
        check(ThermalPolicy.target("fast", 0, 3) == 30);
        check(ThermalPolicy.target("save", 0, 2) == 30);
        check(ThermalPolicy.target("legacy", 0, 3) == 0);
        check(ThermalPolicy.target("custom", 999, 0) == 240);
        check(PerformanceSnapshot.from(null, 0, Float.NaN, 0, 0).presentNs() == -1);
    }
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("Thermal regression");
    }
}
