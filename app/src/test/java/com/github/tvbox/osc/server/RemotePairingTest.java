package com.github.tvbox.osc.server;

public final class RemotePairingTest {
    public static void main(String[] args) {
        check(!RemotePairing.authorized(null));
        String pin = RemotePairing.issue();
        check(pin.matches("[0-9]{6}"));
        RemotePairing.close(pin);
        check(RemotePairing.pair(pin) == null);
        pin = RemotePairing.issue();
        for (int i = 0; i < 5; i++) check(RemotePairing.pair("bad") == null);
        check(RemotePairing.pair(pin) == null);
        pin = RemotePairing.issue();
        String first = RemotePairing.pair(pin);
        check(RemotePairing.authorized(first));
        check(RemotePairing.pair(pin) == null);
        String second = RemotePairing.pair(RemotePairing.issue());
        check(!RemotePairing.authorized(first) && RemotePairing.authorized(second));
        check(!RemotePairing.disconnect(first) && RemotePairing.authorized(second));
        String nextPin = RemotePairing.issue();
        check(RemotePairing.disconnect(second) && !RemotePairing.authorized(second));
        String next = RemotePairing.pair(nextPin);
        check(RemotePairing.authorized(next));
        String pending = RemotePairing.issue();
        RemotePairing.revoke();
        check(!RemotePairing.authorized(next) && RemotePairing.pair(pending) == null);
    }

    private static void check(boolean passed) {
        if (!passed) throw new AssertionError();
    }
}
