package com.github.tvbox.osc.ui.dialog;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import com.github.tvbox.osc.base.App;
import com.github.tvbox.osc.parental.ParentalLock;
import com.github.tvbox.osc.player.thirdparty.PairProtocol;
import com.github.tvbox.osc.player.thirdparty.PairProtocol.State;
import com.github.tvbox.osc.player.thirdparty.RemoteTVBox;
import com.github.tvbox.osc.server.DeviceTrust;
import com.github.tvbox.osc.server.RemotePairing;
import com.github.tvbox.osc.server.TvDiscovery;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.FormBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/** 一次前台连接尝试。仅验证通过的地址才能替换已保存的地址。 */
final class TvLink {
    interface Callback { void finish(State state, String host); }
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService WORK = Executors.newFixedThreadPool(3);
    private static final OkHttpClient HTTP = new OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY)
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .connectTimeout(3, TimeUnit.SECONDS).callTimeout(12, TimeUnit.SECONDS).build();

    private final DeviceTrust local = RemotePairing.devices();
    private final Set<String> tried = new HashSet<>();
    private final Set<Call> calls = new HashSet<>();
    private final Callback callback;
    private final PairProtocol.Attempt attempt = new PairProtocol.Attempt();
    private volatile boolean cancelled;
    private TvDiscovery discovery;
    private final Runnable timeout = () -> finish(State.OFFLINE, null);

    TvLink(Callback callback) { this.callback = callback; }

    static DeviceTrust.Peer saved(String host) {
        DeviceTrust store = RemotePairing.devices();
        return store == null ? null : store.at(host);
    }

    static SharedPreferences aliases() {
        return App.getInstance().getSharedPreferences("tvbox.devices", Context.MODE_PRIVATE);
    }

    void pair(String host, String code) {
        request(host, null, code);
    }

    void connect(String host, boolean find) {
        // 手动输入的是明确地址。自动连接和点击已保存设备则必须匹配原电视。
        DeviceTrust.Peer peer = find ? saved(host) : null;
        if (peer != null) {
            discovery = new TvDiscovery();
            MAIN.postDelayed(timeout, 12000);
            discovery.browse(App.getInstance(), candidate -> request(candidate, peer.id, null));
        }
        request(host, peer == null ? null : peer.id, null);
    }

    private void request(String host, String expected, String code) {
        if (cancelled || tried.size() > DeviceTrust.MAX_PEERS || !tried.add(host)) return;
        if (host == null || !host.equals(TvAddress.parse(host))) {
            failed(host);
            return;
        }
        WORK.execute(() -> {
            if (cancelled) return;
            try {
                PairProtocol.Transport transport = params -> post(host, params);
                PairProtocol.Result result = code != null
                        ? PairProtocol.pair(local, host, android.os.Build.MODEL, code, transport)
                        : attempt.resume(local, expected, transport);
                MAIN.post(() -> accept(host, expected, code != null, result));
            } catch (Exception | LinkageError unavailable) {
                MAIN.post(() -> failed(host));
            }
        });
    }

    private JsonObject post(String host, Map<String, String> params) throws IOException {
        FormBody.Builder form = new FormBody.Builder();
        for (Map.Entry<String, String> item : params.entrySet()) form.add(item.getKey(), item.getValue());
        Call call = HTTP.newCall(new Request.Builder().url("http://" + host + "/manage")
                .header("X-TVBox-Request", "1").post(form.build()).build());
        synchronized (calls) {
            if (cancelled) throw new IOException();
            calls.add(call);
        }
        try (Response response = call.execute()) {
            if (response.code() == 403) return null;
            if (!response.isSuccessful()) throw new IOException();
            return new JsonParser().parse(response.peekBody(8192).string()).getAsJsonObject();
        } finally {
            synchronized (calls) { calls.remove(call); }
        }
    }

    private void failed(String host) {
        if (cancelled) return;
        if (discovery == null) {
            finish(State.OFFLINE, host);
        }
    }

    private void accept(String host, String expected, boolean pairing, PairProtocol.Result result) {
        if (cancelled) return;
        if (ParentalLock.get(App.getInstance()).enabled()) {
            finish(State.OFFLINE, host);
            return;
        }
        if (result.state == State.WRONG_DEVICE || (result.state == State.NEW && expected != null)) {
            if (discovery == null) finish(State.WRONG_DEVICE, host);
            return;
        }
        if (result.state != State.CONNECTED) {
            if (result.state == State.REVOKED && result.peer != null) RemoteTVBox.expire(result.peer.host);
            finish(result.state, host);
            return;
        }
        DeviceTrust.Peer peer = result.peer;
        if (peer != null) {
            DeviceTrust.Peer old = local.televisions().get(peer.id);
            if (!pairing && old != peer) { finish(State.OFFLINE, host); return; }
            if (old == null || !host.equals(old.host)) {
                String name = old == null ? aliases().getString(host, "") : old.name;
                if (!local.television(peer.id, new DeviceTrust.Peer(peer.key, name, host))) {
                    finish(State.OFFLINE, host);
                    return;
                }
                if (old != null) {
                    RemoteTVBox.remember(old.host, null);
                    if (old.host.equals(RemoteTVBox.getAvalible())) RemoteTVBox.setAvalible(host);
                }
                aliases().edit().remove(host).apply();
            }
        } else {
            // 旧版电视可能复用了已配对设备的地址。临时会话不能继承原设备的身份。
            DeviceTrust.Peer displaced = saved(host);
            if (displaced != null && !local.television(displaced.id,
                    new DeviceTrust.Peer(displaced.key, displaced.name, displaced.id))) {
                finish(State.OFFLINE, host);
                return;
            }
            if (!aliases().contains(host)) aliases().edit().putString(host, "").apply();
        }
        RemoteTVBox.remember(host, result.session);
        finish(State.CONNECTED, host);
    }

    private void finish(State state, String host) {
        if (cancelled) return;
        cancel();
        callback.finish(state, host);
    }

    void cancel() {
        cancelled = true;
        MAIN.removeCallbacks(timeout);
        if (discovery != null) discovery.close();
        synchronized (calls) { for (Call call : calls) call.cancel(); }
    }
}
