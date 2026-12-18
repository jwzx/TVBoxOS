package com.github.tvbox.osc.player.thirdparty;

import android.app.Activity;
import android.text.TextUtils;

import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.OkGoHelper;
import com.orhanobut.hawk.Hawk;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.FormBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public class RemoteTVBox {

    public static boolean run(Activity activity, String url, String title, String subtitle, HashMap<String, String> headers) {
        String host = getAvalible();
        if (!paired(host)) {
            return false;
        }
        try {
            if (headers != null && headers.size() > 0) {
                url = url + "|";
                int idx = 0;
                for (String hk : headers.keySet()) {
                    url += URLEncoder.encode(hk, "UTF-8") + "=" + URLEncoder.encode(headers.get(hk), "UTF-8");
                    if (idx < headers.keySet().size() -1) {
                        url += "&";
                    }
                    idx ++;
                }
            }
            Map<String ,String> params = new HashMap<>();
            params.put("do", "push");
            params.put("url", url);
            send(host, params, new okhttp3.Callback() {
                @Override
                public void onFailure(Call call, IOException e) {
                    e.printStackTrace();
                }

                @Override
                public void onResponse(Call call, Response response) throws IOException {
                    String pushResult = response.body().string();
                    if (pushResult.equals("ok")) {

                    }
                }
            });
        } catch (Exception e) {
            e.printStackTrace();
        }

        return true;
    }

    public static String getAvalible() {
        String host = Hawk.get(HawkConfig.REMOTE_TVBOX, "");
        return TextUtils.isEmpty(host) ? null : host;
    }

    public static String getAvalibleActionUrl() {
        if (getAvalible() == null) {
            return "";
        }
        return "http://" + getAvalible() + "/action";
    }

    public static void setAvalible(String viewHost) {
        Hawk.put(HawkConfig.REMOTE_TVBOX, viewHost);
    }

    public static void post(String url, Map<String, String> params, okhttp3.Callback callback) {
        OkHttpClient base = OkGoHelper.getDefaultClient();
        OkHttpClient.Builder builder = base != null ? base.newBuilder() : new OkHttpClient.Builder().proxySelector(OkGoHelper.proxySelector()).proxyAuthenticator(OkGoHelper.proxyAuthenticator());
        builder.readTimeout(1000, TimeUnit.MILLISECONDS);
        builder.writeTimeout(1000, TimeUnit.MILLISECONDS);
        builder.connectTimeout(1000, TimeUnit.MILLISECONDS);
        OkHttpClient client = builder.build();
        FormBody.Builder formBodyBuilder = new FormBody.Builder();
        if (params != null && params.size() > 0) {
            for(Map.Entry<String, String> entry : params.entrySet()) {
                formBodyBuilder.add(entry.getKey(), entry.getValue());
            }
        }
        FormBody formBody = formBodyBuilder.build();
        client.newCall(new Request.Builder().url(url).post(formBody).build()).enqueue(callback);
    }

    private static final OkHttpClient LAN = new OkHttpClient.Builder()
            .proxy(java.net.Proxy.NO_PROXY).followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS).build();
    private static final TvSessions SESSIONS = new TvSessions();

    public static void remember(String host, String key) {
        SESSIONS.remember(host, key);
    }

    private static String sessionFor(String host) {
        return SESSIONS.get(host);
    }

    /** 主动退出先清除本机授权，并尝试通知每台电视。离线设备不阻塞退出。 */
    public static void closeSessions(Runnable exit) {
        Map<String, String> closing = SESSIONS.drain();
        if (closing.isEmpty()) {
            if (exit != null) exit.run();
            return;
        }
        android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        java.util.concurrent.atomic.AtomicInteger remaining = new java.util.concurrent.atomic.AtomicInteger(closing.size());
        Runnable finish = () -> {
            if (exit != null && remaining.getAndSet(-1) >= 0) exit.run();
        };
        if (exit != null) main.postDelayed(finish, 750);
        okhttp3.Callback callback = new okhttp3.Callback() {
            @Override public void onFailure(Call call, IOException error) { done(); }
            @Override public void onResponse(Call call, Response response) {
                response.close();
                done();
            }
            private void done() {
                if (remaining.decrementAndGet() == 0 && exit != null) main.post(finish);
            }
        };
        for (Map.Entry<String, String> entry : closing.entrySet()) {
            send(entry.getKey(), java.util.Collections.singletonMap("op", "disconnect"), entry.getValue(), callback);
        }
    }

    public static void expire(String host) {
        SESSIONS.expire(host);
    }

    public static boolean expired(String host) {
        return SESSIONS.expired(host);
    }

    public static boolean paired(String host) {
        return sessionFor(host) != null;
    }

    public static okhttp3.WebSocket connectRemote(String host, okhttp3.WebSocketListener listener) {
        String session = sessionFor(host);
        if (session == null) return null;
        Request request = new Request.Builder().url("ws://" + host + "/remote")
                .header("X-TVBox-Session", session).build();
        return LAN.newWebSocket(request, listener);
    }

    public static Call send(String host, Map<String, String> params, okhttp3.Callback callback) {
        return send(host, params, sessionFor(host), callback);
    }

    private static Call send(String host, Map<String, String> params, String session, okhttp3.Callback callback) {
        FormBody.Builder form = new FormBody.Builder();
        for (Map.Entry<String, String> entry : params.entrySet()) form.add(entry.getKey(), entry.getValue());
        String path = params.containsKey("op") ? "/manage" : "/action";
        Request.Builder request = new Request.Builder().url("http://" + host + path)
                .header("X-TVBox-Request", "1").post(form.build());
        if (!"pair".equals(params.get("op")) && session != null) request.header("X-TVBox-Session", session);
        Call call = LAN.newCall(request.build());
        call.enqueue(callback);
        return call;
    }
}
