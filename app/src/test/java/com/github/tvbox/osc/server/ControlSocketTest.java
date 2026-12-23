package com.github.tvbox.osc.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

/** 使用真实握手和帧传输，仅替代需要 Android 主线程的播放器。 */
public final class ControlSocketTest extends WebSocketListener {
    private final LinkedBlockingQueue<String> events = new LinkedBlockingQueue<>();

    @Override public void onOpen(WebSocket ws, Response response) { events.add("open"); }
    @Override public void onMessage(WebSocket ws, String text) { events.add(text); }
    @Override public void onFailure(WebSocket ws, Throwable error, Response response) {
        events.add(response == null ? error.toString() : String.valueOf(response.code()));
    }

    private String await() throws InterruptedException {
        String text = events.poll(4, TimeUnit.SECONDS);
        if (text == null) throw new AssertionError("遥控连接超时");
        return text;
    }

    private JsonObject reply() throws InterruptedException {
        return new JsonParser().parse(await()).getAsJsonObject();
    }

    public static void main(String[] args) throws Exception {
        AtomicInteger calls = new AtomicInteger();
        ControlSocket server = new ControlSocket((session, cmd, value, media) -> {
            calls.incrementAndGet();
            JsonObject result = new JsonObject();
            result.addProperty("cmd", cmd);
            result.addProperty("value", value);
            result.addProperty("media", media);
            result.addProperty("title", "测试影片");
            return result;
        });
        OkHttpClient client = new OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY).build();
        server.start(5000, true);
        WebSocket socket = null;
        try {
            ControlSocketTest test = new ControlSocketTest();
            Request.Builder request = new Request.Builder().url("ws://127.0.0.1:" + server.getListeningPort() + "/remote");
            client.newWebSocket(request.build(), test);
            check("403".equals(test.await()));
            String key = RemotePairing.pair(RemotePairing.issue());
            socket = client.newWebSocket(request.header("X-TVBox-Session", key).build(), test);
            check("open".equals(test.await()));
            socket.send("invalid");
            check(test.reply().has("error"));
            socket.send(okio.ByteString.of(new byte[8]));
            check(test.reply().has("error"));
            socket.send(new String(new char[513]).replace((char) 0, 'x'));
            check(test.reply().has("error"));
            String state = "{\"cmd\":\"state\",\"media\":\"\",\"value\":\"\"}";
            socket.send(state);
            socket.send("{\"cmd\":\"seek\",\"media\":\"first\",\"value\":\"15000\"}");
            check("测试影片".equals(test.reply().get("title").getAsString()));
            JsonObject seek = test.reply();
            check("seek".equals(seek.get("cmd").getAsString()) && "first".equals(seek.get("media").getAsString())
                    && seek.get("value").getAsInt() == 15000);
            RemotePairing.revoke();
            socket.send(state);
            JsonObject expired = test.reply();
            check(expired.get("terminal").getAsBoolean() && expired.get("expired").getAsBoolean());
            check(!ControlSocket.error("电视已开启家长锁", true).has("expired"));
            check(calls.get() == 2);
        } finally {
            if (socket != null) socket.cancel();
            server.stop();
            client.dispatcher().executorService().shutdownNow();
            client.connectionPool().evictAll();
            RemotePairing.revoke();
        }
    }

    private static void check(boolean passed) {
        if (!passed) throw new AssertionError();
    }
}
