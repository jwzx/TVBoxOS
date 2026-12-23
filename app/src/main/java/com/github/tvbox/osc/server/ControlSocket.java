package com.github.tvbox.osc.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;

import fi.iki.elonen.NanoWSD;

/** 只处理 /remote 的升级请求，复用现有 HTTP 监听端口。 */
final class ControlSocket extends NanoWSD {
    interface Handler {
        JsonObject execute(String session, String command, String value, String media);
    }

    private final Handler handler;

    ControlSocket(Handler handler) {
        super("127.0.0.1", 0);
        this.handler = handler;
    }

    @Override public Response serve(IHTTPSession request) {
        if (request.getMethod() != Method.GET || !"/remote".equals(request.getUri())
                || !isWebsocketRequested(request)) {
            return newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "需要遥控连接");
        }
        if (!RemotePairing.authorized(request.getHeaders().get("x-tvbox-session"))) {
            return newFixedLengthResponse(Response.Status.FORBIDDEN, MIME_PLAINTEXT, "请重新配对");
        }
        return super.serve(request);
    }

    @Override protected WebSocket openWebSocket(IHTTPSession request) {
        final String session = request.getHeaders().get("x-tvbox-session");
        return new WebSocket(request) {
            @Override protected void onOpen() {}
            @Override protected void onClose(WebSocketFrame.CloseCode code, String reason, boolean remote) {}
            @Override protected void onPong(WebSocketFrame pong) {}
            @Override protected void onException(IOException error) {}

            @Override protected void onMessage(WebSocketFrame frame) {
                try {
                    JsonObject reply = process(session, frame);
                    send(reply.toString());
                    if (reply.has("terminal") && reply.get("terminal").getAsBoolean()) {
                        close(WebSocketFrame.CloseCode.NormalClosure, "end", false);
                    }
                } catch (IOException disconnected) {
                    // 客户端离开后，由 NanoWSD 的读循环释放连接。
                }
            }
        };
    }

    private JsonObject process(String session, WebSocketFrame frame) {
        if (!RemotePairing.authorized(session)) return expired();
        if (frame.getOpCode() != WebSocketFrame.OpCode.Text || frame.getBinaryPayload().length > 512) {
            return error("遥控消息无效", false);
        }
        String cmd, value, media;
        try {
            JsonObject message = new JsonParser().parse(frame.getTextPayload()).getAsJsonObject();
            cmd = field(message, "cmd", 16);
            value = field(message, "value", 20);
            media = field(message, "media", 128);
        } catch (RuntimeException invalid) {
            return error("遥控参数无效", false);
        }
        return handler.execute(session, cmd, value, media);
    }

    private static String field(JsonObject message, String field, int limit) {
        if (!message.getAsJsonPrimitive(field).isString()) throw new IllegalArgumentException();
        String value = message.get(field).getAsString();
        if (value.length() > limit) throw new IllegalArgumentException();
        return value;
    }

    static JsonObject expired() {
        JsonObject reply = error("授权已过期，请重新配对", true);
        reply.addProperty("expired", true);
        return reply;
    }

    static JsonObject error(String text, boolean terminal) {
        JsonObject reply = new JsonObject();
        reply.addProperty("error", text);
        reply.addProperty("terminal", terminal);
        return reply;
    }
}
