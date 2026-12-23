package com.github.tvbox.osc.server;

import java.util.Map;

import fi.iki.elonen.NanoHTTPD;

/**
 * @author pj567
 * @date :2021/1/5
 * @description: 响应按键和输入
 */

public class InputRequestProcess implements RequestProcess {
    private RemoteServer remoteServer;

    public InputRequestProcess(RemoteServer remoteServer) {
        this.remoteServer = remoteServer;
    }

    @Override
    public boolean isRequest(NanoHTTPD.IHTTPSession session, String fileName) {
        if (session.getMethod() == NanoHTTPD.Method.POST) {
            switch (fileName) {
                case "/action":
                    return true;
            }
        }
        return false;
    }

    @Override
    public NanoHTTPD.Response doResponse(NanoHTTPD.IHTTPSession session, String fileName, Map<String, String> params, Map<String, String> files) {
        DataReceiver mDataReceiver = remoteServer.getDataReceiver();
        switch (fileName) {
            case "/action":
                if (params.get("do") != null && mDataReceiver != null) {
                    String action = params.get("do");
                    String key = session.getHeaders().get("x-tvbox-session");
                    if (!RemotePairing.authorized(key)) {
                        return RemoteServer.createPlainTextResponse(NanoHTTPD.Response.Status.FORBIDDEN, "请先配对");
                    }

                    if ("vod".equals(action)) return RemoteVod.handle(params, key);
                    if (!RemotePairing.temporary(key) && !"push".equals(action) && !"search".equals(action))
                        return RemoteCollections.denied();
                    switch (action) {
                        case "search": {
                            String word = params.get("word");
                            if (word == null || word.trim().isEmpty()) {
                                return RemoteServer.createPlainTextResponse(NanoHTTPD.Response.Status.BAD_REQUEST, "请输入搜索词");
                            }
                            mDataReceiver.onTextReceived(word.trim());
                            break;
                        }
                        case "api": {
                            mDataReceiver.onApiReceived(params.get("url").trim());
                            break;
                        }
                        case "liveApi": {
                            mDataReceiver.onLiveApiReceived(params.get("url").trim());
                            break;
                        }
                        case "danmuApi": {
                            mDataReceiver.onDanmuApiReceived(params.get("url").trim());
                            break;
                        }
                        case "push": {
                            if (remoteServer.castLocked()) {
                                return RemoteServer.createPlainTextResponse(NanoHTTPD.Response.Status.FORBIDDEN, "电视已开启家长锁");
                            }
                            String url = params.get("url");
                            if (url == null || url.trim().isEmpty()) {
                                return RemoteServer.createPlainTextResponse(NanoHTTPD.Response.Status.BAD_REQUEST, "请输入播放地址");
                            }
                            mDataReceiver.onPushReceived(url.trim());
                            break;
                        }
                    }
                }
                return RemoteServer.createPlainTextResponse(NanoHTTPD.Response.Status.OK, "ok");
            default:
                return RemoteServer.createPlainTextResponse(NanoHTTPD.Response.Status.NOT_FOUND, "Error 404, file not found.");
        }
    }
}
