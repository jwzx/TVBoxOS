package com.github.tvbox.osc.server;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;
import android.os.Handler;
import android.os.Looper;

import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;

import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.parental.ParentalLock;
import com.github.tvbox.osc.ui.activity.DetailActivity;
import com.github.tvbox.osc.util.AppManager;

import java.io.Serializable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import fi.iki.elonen.NanoHTTPD.Response;

import static com.github.tvbox.osc.server.RemoteServer.createPlainTextResponse;

/** 电视用自己的片源解析影片，手机只指定影片和可选的剧集。 */
public final class RemoteVod {
    public static final String EXTRA = "remoteVod";

    private RemoteVod() {}

    static Response handle(Map<String, String> params, String session) {
        if (!RemotePairing.authorized(session)) {
            return createPlainTextResponse(Response.Status.FORBIDDEN, "请先配对");
        }
        Request request = Request.parse(params);
        if (request == null) {
            return createPlainTextResponse(Response.Status.BAD_REQUEST, "无效的影片或剧集，请尝试播放页地址投送");
        }
        FutureTask<Response> launch = new FutureTask<>(() -> open(request, session));
        new Handler(Looper.getMainLooper()).post(launch);
        try {
            return launch.get(3, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException error) {
            return createPlainTextResponse(Response.Status.SERVICE_UNAVAILABLE, "电视暂时无法打开影片");
        } finally {
            launch.cancel(false);
        }
        return createPlainTextResponse(Response.Status.SERVICE_UNAVAILABLE, "投送已中断");
    }

    private static Response open(Request request, String session) {
        if (!RemotePairing.authorized(session)) {
            return createPlainTextResponse(Response.Status.FORBIDDEN, "请重新配对");
        }
        AppManager manager = AppManager.getInstance();
        Activity activity = manager.isActivity() ? manager.currentActivity() : null;
        if (!(activity instanceof LifecycleOwner) || activity.isFinishing() || activity.isDestroyed()
                || !((LifecycleOwner) activity).getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) {
            return createPlainTextResponse(Response.Status.SERVICE_UNAVAILABLE, "请将电视应用切到前台");
        }
        if (ParentalLock.get(activity).enabled()) {
            return createPlainTextResponse(Response.Status.FORBIDDEN, "电视已开启家长锁，无法投送");
        }
        if (ApiConfig.get().getSource(request.sourceKey) == null) {
            return createPlainTextResponse(Response.Status.NOT_FOUND, "电视没有此片源，请先同步线路");
        }
        launch(activity, request);
        return createPlainTextResponse(Response.Status.OK, "vod-ok");
    }

    /** 手机仅接收已配对电视返回的选集信息，在本机重新解析。 */
    public static boolean resumeHere(Context context, org.json.JSONObject resume) {
        AppManager manager = AppManager.getInstance();
        Activity activity = manager.isActivity() ? manager.currentActivity() : null;
        Map<String, String> fields = new HashMap<>();
        if (resume != null) {
            for (String field : new String[]{"sourceKey", "id", "flag", "episode", "index", "position"}) {
                fields.put(field, resume.optString(field, ""));
            }
        }
        Request request = Request.parse(fields);
        String error;
        if (!(activity instanceof LifecycleOwner) || activity.isFinishing() || activity.isDestroyed()
                || !((LifecycleOwner) activity).getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) {
            error = "请先回到手机应用";
        } else if (ParentalLock.get(activity).enabled()) {
            error = "家长锁开启时无法跨设备续播";
        } else if (request == null || request.position < 0 || !request.shareable()) {
            error = "当前影片不支持跨设备续播";
        } else if (ApiConfig.get().getSource(request.sourceKey) == null) {
            error = "手机没有此片源，请检查两端线路";
        } else {
            launch(activity, request);
            return true;
        }
        Toast.makeText(context, error, Toast.LENGTH_LONG).show();
        return false;
    }

    private static void launch(Activity activity, Request request) {
        activity.startActivity(new Intent(activity, DetailActivity.class)
                .putExtra("sourceKey", request.sourceKey)
                .putExtra("id", request.id)
                .putExtra(EXTRA, request));
        if (activity instanceof DetailActivity) activity.finish();
    }

    public static final class Request implements Serializable {
        private final String sourceKey, id, flag, episode;
        private final int index;
        public final long position;

        private Request(String sourceKey, String id, String flag, String episode, int index, long position) {
            this.sourceKey = sourceKey;
            this.id = id;
            this.flag = flag;
            this.episode = episode;
            this.index = index;
            this.position = position;
        }

        static Request parse(Map<String, String> params) {
            String key = value(params, "sourceKey");
            String id = value(params, "id");
            String flag = value(params, "flag");
            String episode = value(params, "episode");
            String number = value(params, "index");
            if (key.trim().isEmpty() || key.length() > 512 || "push_agent".equals(key) || "push_fallback".equals(key)
                    || id.trim().isEmpty() || id.length() > 8192 || id.startsWith("msearch:") || id.startsWith("push://")
                    || flag.length() > 512 || episode.length() > 1024) return null;
            if (!number.isEmpty() && !number.matches("[0-9]{1,7}")) return null;
            String millis = value(params, "position");
            if (!millis.isEmpty() && (number.isEmpty() || flag.trim().isEmpty() || !millis.matches("[0-9]{1,10}"))) {
                return null;
            }
            long position = millis.isEmpty() ? -1 : Long.parseLong(millis);
            if (position > Integer.MAX_VALUE) return null;
            return new Request(key, id, flag, episode, number.isEmpty() ? -1 : Integer.parseInt(number), position);
        }

        boolean shareable() {
            for (String field : new String[]{sourceKey, id, flag, episode}) {
                String lower = field.toLowerCase(java.util.Locale.US);
                if (lower.contains("://") || lower.contains("@headers=") || lower.contains("authorization")
                        || lower.contains("cookie") || lower.contains("token=") || lower.contains("password=")
                        || lower.contains("%3a//") || lower.contains("%3a%2f%2f")
                        || lower.startsWith("data:") || lower.contains("\n") || lower.contains("\r")) return false;
            }
            return true;
        }

        private static String value(Map<String, String> params, String key) {
            String value = params.get(key);
            return value == null ? "" : value;
        }

        /** 电视已恢复历史排序。显式选集按正序换算，列表变化时仅接受唯一同名集。 */
        public boolean select(VodInfo info) {
            if (!sourceKey.equals(info.sourceKey) || !id.equals(info.id)) return false;
            String target = flag.isEmpty() ? info.playFlag : flag;
            List<VodInfo.VodSeries> list = info.seriesMap.get(target);
            if (list == null || list.isEmpty()) return false;
            int selected = index;
            if (index >= 0 && info.reverseSort) selected = list.size() - 1 - index;
            if (!episode.isEmpty()) {
                if (selected < 0 || selected >= list.size() || !episode.equals(list.get(selected).name)) {
                    selected = -1;
                    for (int i = 0; i < list.size(); i++) {
                        if (!episode.equals(list.get(i).name)) continue;
                        if (selected >= 0) return false;
                        selected = i;
                    }
                }
            } else if (index < 0) {
                selected = target.equals(info.playFlag) && info.playIndex >= 0 && info.playIndex < list.size()
                        ? info.playIndex : 0;
            }
            if (selected < 0 || selected >= list.size()) return false;
            info.playFlag = target;
            info.playIndex = selected;
            return true;
        }
    }
}
