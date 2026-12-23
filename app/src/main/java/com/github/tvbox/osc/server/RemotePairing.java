package com.github.tvbox.osc.server;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Collections;
import com.google.gson.JsonObject;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public final class RemotePairing {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static String pin;
    private static String session;
    private static long pinDeadline;
    private static int attempts;
    private static boolean allowTrust;
    private static long generation;
    private static volatile DeviceTrust devices;
    private static final Map<String, String> sessions = new HashMap<>();
    private static final Map<String, Long> deadlines = new HashMap<>();
    private static final Map<String, Challenge> challenges = new LinkedHashMap<>();
    private static final long LEASE = TimeUnit.HOURS.toNanos(12);

    static synchronized void init(DeviceTrust store) {
        revoke();
        devices = store;
    }

    public static DeviceTrust devices() { return devices; }

    public static synchronized Map<String, DeviceTrust.Peer> phones() {
        return devices == null ? Collections.emptyMap() : devices.phones();
    }

    public static synchronized String issuePhone() {
        String code = issue();
        allowTrust = true;
        return code;
    }

    private RemotePairing() {}

    public static synchronized String issue() {
        allowTrust = false;
        pin = String.format(Locale.US, "%06d", RANDOM.nextInt(1000000));
        pinDeadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(5);
        attempts = 5;
        return pin;
    }

    public static synchronized void close(String code) {
        if (pin != null && pin.equals(code)) pin = null;
    }

    static synchronized String pair(String code) {
        if (!consume(code)) return null;
        session = UUID.randomUUID().toString();
        return session;
    }

    private static boolean consume(String code) {
        if (pin == null || System.nanoTime() - pinDeadline >= 0 || attempts <= 0) return false;
        attempts--;
        if (!pin.equals(code)) return false;
        pin = null;
        return true;
    }

    static synchronized boolean authorized(String value) {
        if (temporary(value)) return true;
        Long limit = deadlines.get(value);
        if (limit == null || System.nanoTime() - limit >= 0) return false;
        deadlines.put(value, System.nanoTime() + LEASE);
        return true;
    }

    static synchronized boolean temporary(String value) {
        return session != null && session.equals(value);
    }

    static synchronized boolean disconnect(String value) {
        if (!authorized(value)) return false;
        if (temporary(value)) session = null;
        else {
            deadlines.remove(value);
            sessions.values().remove(value);
        }
        return true;
    }

    public static synchronized void revokeTemporary() {
        pin = null;
        session = null;
    }

    public static synchronized boolean hasTemporary() { return session != null; }

    public static synchronized void revoke() {
        generation++;
        revokeTemporary();
        sessions.clear();
        deadlines.clear();
        challenges.clear();
    }

    public static synchronized boolean removePhone(String id) {
        if (devices == null) {
            if (id != null) return false;
            revoke();
            return true;
        }
        if (id == null) {
            // 临时连接只存在于内存中，存储故障也必须能立即断开。
            revoke();
            return devices.phones().isEmpty() || devices.phone(null, null);
        } else {
            if (!devices.phone(id, null)) return false;
            deadlines.remove(sessions.remove(id));
            java.util.Iterator<Challenge> pending = challenges.values().iterator();
            while (pending.hasNext()) if (id.equals(pending.next().phone)) pending.remove();
        }
        return true;
    }

    static synchronized boolean forget(String value) {
        if (!authorized(value)) return false;
        for (Map.Entry<String, String> entry : sessions.entrySet()) {
            if (entry.getValue().equals(value)) return removePhone(entry.getKey());
        }
        return false;
    }

    private static final class Challenge {
        final String phone;
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
        Challenge(String phone) { this.phone = phone; }
    }

    private static JsonObject grant(String id, String key) {
        deadlines.remove(sessions.put(id, key));
        deadlines.put(key, System.nanoTime() + LEASE);
        JsonObject result = new JsonObject();
        result.addProperty("session", key);
        return result;
    }

    private static JsonObject temporaryGrant() {
        session = UUID.randomUUID().toString();
        JsonObject result = new JsonObject();
        result.addProperty("session", session);
        return result;
    }

    // 仅「手机连接」页面发出的码允许长期配对。浏览器、旧客户端仍使用单独的临时会话。
    static JsonObject enroll(Map<String, String> fields) {
        String pub = fields.get("phoneKey");
        long started;
        DeviceTrust.Peer previous;
        synchronized (RemotePairing.class) {
            if (!consume(fields.get("code"))) return null;
            if (!allowTrust || pub == null || devices == null) return temporaryGrant();
            started = generation;
            previous = pub.length() > 512 ? null : devices.phones().get(DeviceTrust.fingerprint(pub));
        }
        try {
            DeviceTrust.parseKey(pub);
            String tvKey;
            try {
                tvKey = devices.key();
            } catch (Exception | LinkageError unavailable) {
                synchronized (RemotePairing.class) {
                    return generation == started ? temporaryGrant() : null;
                }
            }
            String label = fields.get("phoneName");
            if (label == null || label.isEmpty() || label.length() > 48) label = "手机";
            DeviceTrust.Peer phone = new DeviceTrust.Peer(pub, label.replaceAll("[\\p{C}]", ""), "");
            synchronized (RemotePairing.class) {
                if (generation != started || devices.phones().get(phone.id) != previous) return null;
                if (previous == null && devices.phones().size() >= DeviceTrust.MAX_PEERS) return null;
                if (!devices.phone(phone.id, phone)) return temporaryGrant();
                JsonObject result = grant(phone.id, UUID.randomUUID().toString());
                result.addProperty("tvKey", tvKey);
                return result;
            }
        } catch (Exception | LinkageError unavailable) {
            return null;
        }
    }

    static synchronized JsonObject hello(String phone) {
        JsonObject data = new JsonObject();
        if (devices == null || devices.id().isEmpty()) return data;
        data.addProperty("tv", devices.id());
        if (phone == null || !devices.phones().containsKey(phone)) return data;
        String nonce = UUID.randomUUID().toString();
        if (challenges.size() >= 64) challenges.remove(challenges.keySet().iterator().next());
        challenges.put(nonce, new Challenge(phone));
        data.addProperty("nonce", nonce);
        return data;
    }

    static JsonObject resume(Map<String, String> fields) {
        String nonce = fields.get("nonce");
        String client = fields.get("client");
        DeviceTrust.Peer phone;
        long started;
        synchronized (RemotePairing.class) {
            Challenge challenge = challenges.remove(nonce);
            if (challenge == null || System.nanoTime() - challenge.deadline >= 0
                    || client == null || !client.matches("[0-9a-f-]{36}")) return null;
            phone = devices.phones().get(challenge.phone);
            started = generation;
        }
        if (phone == null) return null;
        try {
            String message = devices.id() + ":" + phone.id + ":" + nonce + ":" + client;
            if (!DeviceTrust.verify(phone.key, "phone:" + message, fields.get("proof"))) return null;
            String key = UUID.randomUUID().toString();
            String proof = devices.sign("tv:" + message + ":" + key);
            synchronized (RemotePairing.class) {
                if (generation != started || devices.phones().get(phone.id) != phone) return null;
                JsonObject result = grant(phone.id, key);
                result.addProperty("proof", proof);
                return result;
            }
        } catch (Exception | LinkageError invalid) {
            return null;
        }
    }
}
