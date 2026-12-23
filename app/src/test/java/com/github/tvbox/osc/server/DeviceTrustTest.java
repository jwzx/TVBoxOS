package com.github.tvbox.osc.server;

import com.github.tvbox.osc.player.thirdparty.PairProtocol;
import com.github.tvbox.osc.player.thirdparty.PairProtocol.Result;
import com.github.tvbox.osc.player.thirdparty.PairProtocol.State;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

public final class DeviceTrustTest {
    private static final class Memory implements DeviceTrust.Storage {
        String data;
        boolean fail;
        public String read() { return data; }
        public void write(String text) throws IOException {
            if (fail) throw new IOException();
            data = text;
        }
    }

    private static JsonObject exchange(Map<String, String> fields) {
        switch (fields.get("op")) {
            case "pair": return RemotePairing.enroll(fields);
            case "hello": return RemotePairing.hello(fields.get("phone"));
            case "resume": return RemotePairing.resume(fields);
            default: throw new AssertionError();
        }
    }

    private static void check(boolean value) { if (!value) throw new AssertionError(); }

    public static void main(String[] args) throws Exception {
        Memory tv = new Memory(), mobile = new Memory(), otherTv = new Memory();
        DeviceTrust a = new DeviceTrust(mobile), b = new DeviceTrust(new Memory());
        RemotePairing.init(new DeviceTrust(tv));
        String home = "192.168.1.2:9978", moved = "192.168.1.6:9978";
        String pin = RemotePairing.issuePhone();
        Result first = PairProtocol.pair(a, home, "A", pin, DeviceTrustTest::exchange);
        check(first.peer != null && RemotePairing.authorized(first.session));
        check(PairProtocol.pair(a, home, "A", pin, DeviceTrustTest::exchange).state == State.NEW);
        String id = first.peer.id;
        check(a.television(id, first.peer));
        Result second = PairProtocol.pair(b, home, "B", RemotePairing.issuePhone(), DeviceTrustTest::exchange);
        check(b.television(id, second.peer));
        check(RemotePairing.phones().size() == 2 && RemotePairing.authorized(first.session));
        Result browser = PairProtocol.pair(a, home, "A", RemotePairing.issue(), DeviceTrustTest::exchange);
        check(browser.peer == null && RemotePairing.temporary(browser.session));
        check(!RemotePairing.temporary(second.session) && RemotePairing.authorized(second.session));
        check(RemotePairing.disconnect(first.session) && RemotePairing.authorized(second.session));
        check(!tv.data.contains(first.session) && !mobile.data.contains(first.session));
        RemotePairing.init(new DeviceTrust(tv));
        check(!RemotePairing.authorized(second.session) && !RemotePairing.authorized(browser.session));
        a = new DeviceTrust(mobile);
        check(a.at(home).id.equals(id) && RemotePairing.phones().size() == 2);
        PairProtocol.Attempt attempt = new PairProtocol.Attempt();
        try {
            attempt.resume(a, id, fields -> {
                if (fields.containsKey("phone")) throw new IOException();
                return exchange(fields);
            });
            throw new AssertionError();
        } catch (IOException expected) {
            check(attempt.resume(a, id, DeviceTrustTest::exchange).state == State.CONNECTED);
        }
        try {
            attempt.resume(a, id, DeviceTrustTest::exchange);
            throw new AssertionError();
        } catch (IOException expected) {
            // 同一轮只允许一次成功续签。
        }
        Map<String, String> previous = new HashMap<>();
        Result reconnected = PairProtocol.resume(a, id, fields -> {
            if ("resume".equals(fields.get("op"))) previous.putAll(fields);
            return exchange(fields);
        });
        check(RemotePairing.authorized(reconnected.session) && RemotePairing.resume(previous) == null);
        Result other = PairProtocol.resume(b, id, DeviceTrustTest::exchange);
        check(RemotePairing.authorized(other.session));
        tv.fail = true;
        check(!RemotePairing.removePhone(a.id()) && RemotePairing.authorized(reconnected.session));
        tv.fail = false;
        String phoneId = a.id();
        Result refreshed = PairProtocol.resume(b, id, fields -> {
            if ("resume".equals(fields.get("op"))) {
                check(RemotePairing.removePhone(phoneId) && !RemotePairing.authorized(reconnected.session));
                check(RemotePairing.authorized(other.session));
            }
            return exchange(fields);
        });
        check(RemotePairing.authorized(refreshed.session));
        check(PairProtocol.resume(a, id, DeviceTrustTest::exchange).state == State.REVOKED);
        check(RemotePairing.forget(refreshed.session) && !RemotePairing.authorized(refreshed.session));
        RemotePairing.init(new DeviceTrust(tv));
        check(RemotePairing.phones().isEmpty());

        RemotePairing.init(new DeviceTrust(otherTv));
        Result bedroom = PairProtocol.pair(a, moved, "A", RemotePairing.issuePhone(), DeviceTrustTest::exchange);
        check(a.television(bedroom.peer.id, bedroom.peer));
        check(PairProtocol.resume(a, id, DeviceTrustTest::exchange).state == State.WRONG_DEVICE);
        check(a.television(bedroom.peer.id, new DeviceTrust.Peer(bedroom.peer.key, "Bedroom", home)));
        check(a.at(home).id.equals(bedroom.peer.id) && a.televisions().size() == 2);
        check(a.televisions().get(id).host.equals(id));
        check(RemotePairing.removePhone(null) && !RemotePairing.authorized(bedroom.session));
        RemotePairing.init(new DeviceTrust(otherTv));
        check(PairProtocol.resume(a, bedroom.peer.id, DeviceTrustTest::exchange).state == State.REVOKED);
        Memory unavailable = new Memory();
        unavailable.fail = true;
        Result temporary = PairProtocol.pair(new DeviceTrust(unavailable), moved, "A",
                RemotePairing.issuePhone(), DeviceTrustTest::exchange);
        check(temporary.peer == null && RemotePairing.temporary(temporary.session));
        check(RemotePairing.phones().isEmpty());
        RemotePairing.init(new DeviceTrust(unavailable));
        Result fallback = PairProtocol.pair(a, moved, "A", RemotePairing.issuePhone(), DeviceTrustTest::exchange);
        check(fallback.peer == null && RemotePairing.temporary(fallback.session));
        check(RemotePairing.removePhone(null) && !RemotePairing.authorized(fallback.session));
        RemotePairing.init(null);
        Result legacy = PairProtocol.pair(a, moved, "A", RemotePairing.issuePhone(), DeviceTrustTest::exchange);
        check(RemotePairing.hasTemporary() && RemotePairing.authorized(legacy.session));
        check(RemotePairing.removePhone(null) && !RemotePairing.hasTemporary());
        check(!RemotePairing.authorized(legacy.session));
        Memory readOnly = new Memory();
        DeviceTrust ready = new DeviceTrust(readOnly);
        ready.key();
        readOnly.fail = true;
        RemotePairing.init(ready);
        Result guest = PairProtocol.pair(a, moved, "A", RemotePairing.issuePhone(), DeviceTrustTest::exchange);
        check(guest.peer == null && RemotePairing.temporary(guest.session));
        check(RemotePairing.removePhone(null) && !RemotePairing.authorized(guest.session));
    }
}
