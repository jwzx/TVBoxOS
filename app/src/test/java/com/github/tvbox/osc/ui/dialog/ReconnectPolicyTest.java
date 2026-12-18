package com.github.tvbox.osc.ui.dialog;

public final class ReconnectPolicyTest {
    public static void main(String[] args) {
        ReconnectPolicy policy = new ReconnectPolicy();
        check(!policy.active() && policy.nextSeconds() == 0);
        policy.start();
        for (int delay : new int[]{1, 2, 4, 8, 16, 30, 30, 30}) {
            check(policy.nextSeconds() == delay);
        }
        policy.received();
        check(policy.nextSeconds() == 1);
        policy.stop();
        policy.received();
        check(!policy.active() && policy.nextSeconds() == 0);
        policy.start();
        check(policy.active() && policy.nextSeconds() == 1);
        ReconnectPolicy second = new ReconnectPolicy();
        second.start();
        check(policy.nextSeconds() == 2 && second.nextSeconds() == 1);
    }

    private static void check(boolean passed) {
        if (!passed) throw new AssertionError();
    }
}
