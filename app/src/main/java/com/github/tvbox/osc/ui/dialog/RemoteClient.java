package com.github.tvbox.osc.ui.dialog;

import android.os.Handler;
import android.os.Looper;

import com.github.tvbox.osc.player.thirdparty.RemoteTVBox;
import com.github.tvbox.osc.player.thirdparty.PairProtocol.State;
import com.google.gson.JsonObject;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayDeque;

import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

/** 每条命令对应一次电视快照。空闲时才请求进度，不重放已发送的按键。 */
final class RemoteClient {
    interface Listener {
        void onState(JSONObject data);
        void onError(String message, boolean terminal);
    }

    private String host;
    private TvLink link;
    String host() { return host; }
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ReconnectPolicy reconnect = new ReconnectPolicy();
    private WebSocket socket;
    // 仅记录按顺序等待回执的命令类型，不保存参数，不提供重发操作。
    private final ArrayDeque<String> pending = new ArrayDeque<>();
    private final Runnable refresh = () -> send("state", "", "");
    private final Runnable timeout = () -> fail("电视响应超时", false);

    private final int refreshMillis;

    RemoteClient(String host, Listener listener) {
        this(host, listener, 1000);
    }

    RemoteClient(String host, Listener listener, int refreshMillis) {
        this.refreshMillis = refreshMillis;
        this.host = host;
        this.listener = listener;
    }

    void start() {
        stop();
        reconnect.start();
        connect();
    }

    private void connect() {
        if (!reconnect.active()) return;
        if (!RemoteTVBox.paired(host) && TvLink.saved(host) != null) {
            link = new TvLink((state, address) -> {
                link = null;
                if (state == State.CONNECTED) {
                    host = address;
                    connect();
                } else if (state == State.REVOKED) {
                    fail("电视已取消授权，请重新配对", true);
                } else fail("电视暂时离线", false);
            });
            link.connect(host, true);
            return;
        }
        socket = RemoteTVBox.connectRemote(host, new WebSocketListener() {
            @Override public void onOpen(WebSocket ws, Response response) {
                main.post(() -> {
                    if (socket != ws) return;
                    main.removeCallbacks(timeout);
                    refresh.run();
                });
            }

            @Override public void onMessage(WebSocket ws, String text) {
                main.post(() -> {
                    if (socket == ws) receive(text);
                });
            }

            @Override public void onClosing(WebSocket ws, int code, String reason) {
                main.post(() -> {
                    if (socket == ws) fail("电视已断开连接", false);
                });
            }

            @Override public void onFailure(WebSocket ws, Throwable error, Response response) {
                int status = response == null ? 0 : response.code();
                main.post(() -> {
                    if (socket != ws) return;
                    if (status == 401 || status == 403) fail("授权已失效，请关闭遥控器重新配对", TvLink.saved(host) == null);
                    else if ((status == 404 || status == 200) && TvLink.saved(host) == null)
                        fail("请升级电视应用以支持遥控器", true);
                    else fail("无法连接电视，请检查网络和电视应用", false);
                });
            }
        });
        if (socket == null) fail("授权已过期，请关闭遥控器重新配对", true);
        else main.postDelayed(timeout, 6000);
    }

    void send(String cmd, String value, String media) {
        if (socket == null || pending.size() >= 8) return;
        if (!RemoteTVBox.paired(host)) {
            fail("授权已过期，请关闭遥控器重新配对", true);
            return;
        }
        main.removeCallbacks(refresh);
        JsonObject request = new JsonObject();
        request.addProperty("cmd", cmd);
        request.addProperty("value", value);
        request.addProperty("media", media);
        if (!socket.send(request.toString())) {
            fail("连接已断开", false);
        } else {
            pending.addLast(cmd);
            if (pending.size() == 1) main.postDelayed(timeout, 4500);
        }
    }

    private void receive(String text) {
        String command = pending.pollFirst();
        if (command == null) return;
        main.removeCallbacks(timeout);
        if (pending.isEmpty()) main.postDelayed(refresh, refreshMillis);
        else main.postDelayed(timeout, 4500);
        try {
            JSONObject data = new JSONObject(text);
            if (!"handoff".equals(command)) data.remove("resume");
            if (!"episodes".equals(command)) data.remove("episodes");
            // 只有收到有效回执才重置退避，避免连接一建立就中断时反复快速重连。
            if (data.optBoolean("terminal") && TvLink.saved(host) != null) {
                if (data.optBoolean("expired")) {
                    // 只有重新验证身份后，才能确定电视是否已撤销这部手机。
                    fail("正在重新验证授权", false);
                } else {
                    // 电视临时切换模式或开启家长锁，保留配对和会话。
                    closeSocket();
                    main.postDelayed(this::connect, 10000);
                    listener.onError(data.getString("error"), false);
                }
                return;
            }
            reconnect.received();
            if (data.has("error")) {
                if (data.optBoolean("terminal")) fail(data.getString("error"), true);
                else listener.onError(data.getString("error"), false);
            } else if (pending.isEmpty() || data.has("episodes") || data.has("resume")) {
                listener.onState(data);
            }
        } catch (JSONException invalid) {
            fail("电视返回的数据无效，请检查应用版本", false);
        }
    }

    private void fail(String message, boolean terminal) {
        closeSocket();
        boolean trusted = TvLink.saved(host) != null;
        if (trusted && !terminal) RemoteTVBox.remember(host, null);
        if (terminal || (!trusted && !RemoteTVBox.paired(host))) {
            reconnect.stop();
            if (terminal && RemoteTVBox.paired(host)) RemoteTVBox.expire(host);
            listener.onError(terminal ? message : "授权已过期，请关闭遥控器重新配对", true);
            return;
        }
        int seconds = reconnect.nextSeconds();
        if (seconds <= 0) return;
        main.postDelayed(this::connect, seconds * 1000L);
        listener.onError(message + "，" + seconds + " 秒后自动重连", false);
    }

    void stop() {
        reconnect.stop();
        closeSocket();
    }

    private void closeSocket() {
        if (link != null) link.cancel();
        link = null;
        main.removeCallbacksAndMessages(null);
        pending.clear();
        if (socket != null) socket.cancel();
        socket = null;
    }
}
