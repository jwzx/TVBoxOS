package com.github.tvbox.osc.ui.dialog;

/** 单个遥控器独立计时，关闭或退到后台后不再安排重连。 */
final class ReconnectPolicy {
    private boolean active;
    private int seconds;

    void start() {
        active = true;
        seconds = 1;
    }

    boolean active() {
        return active;
    }

    void stop() {
        active = false;
    }

    void received() {
        seconds = 1;
    }

    int nextSeconds() {
        if (!active) return 0;
        int delay = seconds;
        seconds = Math.min(30, seconds * 2);
        return delay;
    }
}
