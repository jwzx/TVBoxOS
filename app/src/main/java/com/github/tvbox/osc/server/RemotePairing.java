package com.github.tvbox.osc.server;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public final class RemotePairing {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static String pin;
    private static String session;
    private static long pinDeadline, sessionDeadline;
    private static int attempts;

    private RemotePairing() {}

    public static synchronized String issue() {
        pin = String.format(Locale.US, "%06d", RANDOM.nextInt(1000000));
        pinDeadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(5);
        attempts = 5;
        return pin;
    }

    public static synchronized void close(String code) {
        if (pin != null && pin.equals(code)) pin = null;
    }

    static synchronized String pair(String code) {
        if (pin == null || System.nanoTime() - pinDeadline >= 0 || attempts <= 0) return null;
        attempts--;
        if (!pin.equals(code)) return null;
        pin = null;
        session = UUID.randomUUID().toString();
        sessionDeadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(30);
        return session;
    }

    static synchronized boolean authorized(String value) {
        return session != null && session.equals(value) && System.nanoTime() - sessionDeadline < 0;
    }

    public static synchronized void revoke() {
        pin = null;
        session = null;
    }
}
