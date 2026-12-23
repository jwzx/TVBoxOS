package com.github.tvbox.osc.player.thirdparty;

import com.github.tvbox.osc.server.DeviceTrust;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** 配对与重连的网络请求均在工作线程执行。首次配对后仅发送一次性签名。 */
public final class PairProtocol {
    public interface Transport {
        JsonObject post(Map<String, String> fields) throws IOException;
    }

    public enum State { CONNECTED, NEW, REVOKED, OFFLINE, WRONG_DEVICE }

    public static final class Result {
        public final State state;
        public final DeviceTrust.Peer peer;
        public final String session;

        public Result(State state, DeviceTrust.Peer peer, String session) {
            this.state = state;
            this.peer = peer;
            this.session = session;
        }
    }

    private PairProtocol() {}

    public static Result pair(DeviceTrust local, String host, String name, String code, Transport transport)
            throws Exception {
        Map<String, String> fields = new HashMap<>();
        fields.put("op", "pair");
        fields.put("code", code);
        if (local != null) {
            try {
                fields.put("phoneKey", local.key());
                fields.put("phoneName", name == null ? "手机" : name);
            } catch (java.security.GeneralSecurityException | IOException | RuntimeException | LinkageError unavailable) {
                // 本机无法保存身份时仍可用原有的一次性配对流程。
                local = null;
            }
        }
        JsonObject data = transport.post(fields);
        if (data == null || !data.has("session")) return new Result(State.NEW, null, null);
        String session = session(data);
        DeviceTrust.Peer tv = null;
        if (local != null && data.has("tvKey")) {
            String key = data.get("tvKey").getAsString();
            DeviceTrust.parseKey(key);
            tv = new DeviceTrust.Peer(key, "", host);
        }
        return new Result(State.CONNECTED, tv, session);
    }

    public static Result resume(DeviceTrust local, String expected, Transport transport) throws Exception {
        return new Attempt().resume(local, expected, transport);
    }

    /** 并行探测多个地址，同一时间只允许一个地址续签。失败时允许候选地址接手。 */
    public static final class Attempt {
        private boolean completed;

        public Result resume(DeviceTrust local, String expected, Transport transport) throws Exception {
            JsonObject identity = transport.post(java.util.Collections.singletonMap("op", "hello"));
            if (identity == null || !identity.has("tv")) return new Result(State.NEW, null, null);
            String tv = identity.get("tv").getAsString();
            if (expected != null && !expected.equals(tv)) return new Result(State.WRONG_DEVICE, null, null);
            DeviceTrust.Peer peer = local.televisions().get(tv);
            if (peer == null) return new Result(State.NEW, null, null);
            synchronized (this) {
                if (completed) throw new IOException();
                Result result = authenticate(local, peer, transport);
                completed = result.state == State.CONNECTED || result.state == State.REVOKED;
                return result;
            }
        }
    }

    private static Result authenticate(DeviceTrust local, DeviceTrust.Peer peer, Transport transport) throws Exception {
        String tv = peer.id;
        Map<String, String> fields = new HashMap<>();
        fields.put("op", "hello");
        fields.put("phone", local.id());
        JsonObject hello = transport.post(fields);
        if (hello == null || !hello.has("tv") || !tv.equals(hello.get("tv").getAsString()))
            return new Result(State.WRONG_DEVICE, null, null);
        if (!hello.has("nonce")) return new Result(State.REVOKED, peer, null);
        String nonce = hello.get("nonce").getAsString();
        if (!UUID.fromString(nonce).toString().equals(nonce)) throw new IOException();
        String client = UUID.randomUUID().toString();
        String message = tv + ":" + local.id() + ":" + nonce + ":" + client;
        fields.clear();
        fields.put("op", "resume");
        fields.put("nonce", nonce);
        fields.put("client", client);
        fields.put("proof", local.sign("phone:" + message));
        JsonObject reply = transport.post(fields);
        if (reply == null || !reply.has("session")) throw new IOException();
        String key = session(reply);
        if (!DeviceTrust.verify(peer.key, "tv:" + message + ":" + key, reply.get("proof").getAsString()))
            throw new IOException();
        return new Result(State.CONNECTED, peer, key);
    }

    private static String session(JsonObject data) throws IOException {
        String key = data.get("session").getAsString();
        if (!UUID.fromString(key).toString().equals(key)) throw new IOException();
        return key;
    }
}
