package com.github.tvbox.osc.parental;

public final class ViewingQuotaTest {
    public static void main(String[] args) {
        ViewingQuota quota = new ViewingQuota(300, 1000, 10);
        quota.update(100, 10, true);
        quota.update(400, 10, false);
        quota.update(1000, 10, true);
        check(quota.used() == 600, "paused time does not count");
        quota.update(1399, 10, true);
        check(!quota.locked(), "remaining time is playable");
        quota.update(1400, 10, true);
        check(quota.locked(), "limit locks exactly at the boundary");
        quota.update(2000, 9, false);
        check(quota.locked(), "clock rollback does not renew allowance");
        quota.update(2200, 11, false);
        check(quota.used() == 0 && !quota.locked(), "next day renews allowance");
        quota.update(2500, 11, true);
        quota.update(2600, 11, false);
        check(quota.used() == 100, "same quota carries across playback sessions");
    }

    private static void check(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
