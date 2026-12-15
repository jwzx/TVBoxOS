package com.github.tvbox.osc.server;

import android.app.Activity;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;

import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.ui.activity.HomeActivity;
import com.github.tvbox.osc.ui.activity.SettingActivity;
import com.github.tvbox.osc.util.ApiCollections;
import com.github.tvbox.osc.util.AppManager;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.HistoryHelper;
import com.github.tvbox.osc.util.LineHistory;
import com.github.tvbox.osc.util.LineRecovery;
import com.github.tvbox.osc.viewmodel.SourceViewModel;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.orhanobut.hawk.Hawk;

import org.greenrobot.eventbus.EventBus;

import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import fi.iki.elonen.NanoHTTPD;
import fi.iki.elonen.NanoHTTPD.Response;

/** 网络线程只等待响应。读写配置、校验预览和触发界面更新均在主线程执行。 */
public final class RemoteCollections {
    public static final class Changed {}
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Gson JSON = new Gson();
    private static String previewSource, previewSession;
    private static ArrayList<String> previewLines;
    private static int previewGeneration;
    private static long switchingUntil;

    private RemoteCollections() {}

    static Response handle(Map<String, String> params, String session) {
        String op = params.get("op");
        if ("pair".equals(op)) {
            String key = RemotePairing.pair(params.get("code"));
            if (key == null) return denied();
            JsonObject data = new JsonObject();
            data.addProperty("session", key);
            return response(Response.Status.OK, data);
        }
        if (!RemotePairing.authorized(session)) return denied();
        Pending pending = new Pending();
        MAIN.post(() -> {
            if (pending.finished) return;
            try {
                if (!RemotePairing.authorized(session)) pending.complete(denied());
                else execute(params, session, pending);
            } catch (RuntimeException error) {
                pending.error("操作失败，请刷新后重试");
            }
        });
        try {
            if (pending.done.await(25, TimeUnit.SECONDS)) return pending.result;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
        pending.finished = true;
        return error(Response.Status.SERVICE_UNAVAILABLE, "电视响应超时，请刷新确认状态");
    }

    private static void execute(Map<String, String> params, String session, Pending pending) {
        String op = value(params, "op");
        String url = value(params, "url");
        String source = value(params, "source");
        ArrayList<ApiCollections.Entry> saved = ApiCollections.entries();
        int index = ApiCollections.indexOf(saved, source);
        switch (op) {
            case "disconnect":
                RemotePairing.revoke();
                invalidatePreview();
                pending.ok(new JsonObject());
                return;
            case "state":
                pending.ok(state());
                return;
            case "defaults":
                ApiCollections.addDefaults(saved);
                if (!ApiCollections.save(saved)) { pending.error("恢复默认多仓失败"); return; }
                invalidatePreview();
                EventBus.getDefault().post(new Changed());
                pending.ok(state());
                return;
            case "save":
            case "remove":
                if (!source.isEmpty() && index < 0) {
                    pending.error("多仓已变更，请刷新");
                    return;
                }
                if ("remove".equals(op)) {
                    if (index < 0) { pending.error("请选择多仓"); return; }
                    saved.remove(index);
                } else {
                    String name = value(params, "name");
                    if (name.length() > 80 || url.length() > 4096 || !ApiCollections.validAddress(url)) {
                        pending.error("请输入有效的多仓地址和名称");
                        return;
                    }
                    int duplicate = ApiCollections.indexOf(saved, url);
                    if (duplicate >= 0 && duplicate != index) {
                        pending.error("该多仓地址已存在");
                        return;
                    }
                    ApiCollections.Entry entry = new ApiCollections.Entry(name, url);
                    if (index < 0) saved.add(0, entry);
                    else saved.set(index, entry);
                }
                if (!ApiCollections.save(saved)) { pending.error("多仓保存失败"); return; }
                invalidatePreview();
                EventBus.getDefault().post(new Changed());
                pending.ok(state());
                return;
            case "preview":
                if (index < 0) { pending.error("请先保存多仓"); return; }
                preview(source, session, pending);
                return;
            case "forget":
                if (!LineHistory.remove(url)) { pending.error("删除失败"); return; }
                pending.ok(state());
                return;
            case "activate":
            case "history":
            case "restore":
                switchLine(op, source, url, session, index, pending);
                return;
            default:
                pending.error("不支持的操作");
        }
    }

    private static void invalidatePreview() {
        previewGeneration++;
        previewSource = null;
        previewSession = null;
        previewLines = null;
    }

    private static void preview(String source, String session, Pending pending) {
        invalidatePreview();
        int generation = previewGeneration;
        ApiConfig.get().previewCollection(source, new ApiConfig.CollectionCallback() {
            @Override public void loaded(ArrayList<String> lines, String origin) {
                if (pending.finished) return;
                if (!RemotePairing.authorized(session)) { pending.complete(denied()); return; }
                if (generation != previewGeneration || ApiCollections.indexOf(ApiCollections.entries(), source) < 0) {
                    pending.error("多仓已变更，请重新选择");
                    return;
                }
                previewSession = session;
                previewSource = source;
                previewLines = lines;
                JsonArray items = new JsonArray();
                for (String line : lines) {
                    JsonObject item = new JsonObject();
                    item.addProperty("name", HistoryHelper.getApiLineName(line));
                    item.addProperty("url", HistoryHelper.getApiLineUrl(line));
                    items.add(item);
                }
                JsonObject result = new JsonObject();
                result.add("lines", items);
                result.addProperty("origin", origin);
                pending.ok(result);
            }
            @Override public void failed(String message) { pending.error(message); }
        });
    }

    private static void switchLine(String op, String source, String url, String session, int index, Pending pending) {
        AppManager manager = AppManager.getInstance();
        Activity activity = manager.isActivity() ? manager.currentActivity() : null;
        if (!(activity instanceof HomeActivity || activity instanceof SettingActivity)
                || activity.isFinishing() || activity.isDestroyed()
                || !(activity instanceof LifecycleOwner)
                || !((LifecycleOwner) activity).getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) {
            pending.error("请先让电视返回首页或设置页");
            return;
        }
        if (SystemClock.elapsedRealtime() < switchingUntil) {
            pending.error("电视正在切换，请稍后刷新");
            return;
        }
        String old = Hawk.get(HawkConfig.API_URL, "");
        if ("restore".equals(op)) {
            if (!LineRecovery.restore()) { pending.error("没有可回退的配置"); return; }
        } else {
            LineHistory.Entry entry = null;
            ArrayList<String> lines = new ArrayList<>();
            String owner = "";
            if ("activate".equals(op)) {
                if (index >= 0 && session.equals(previewSession) && source.equals(previewSource)) {
                    lines = previewLines;
                    owner = source;
                    for (String line : lines) {
                        if (HistoryHelper.getApiLineUrl(line).equals(url)) {
                            entry = new LineHistory.Entry(HistoryHelper.getApiLineName(line), url, owner);
                            break;
                        }
                    }
                }
            } else {
                for (LineHistory.Entry item : LineHistory.entries()) {
                    if (item.url.equals(url)) { entry = item; break; }
                }
                if (entry != null && HistoryHelper.isApiLineUrl(url)) {
                    owner = Hawk.get(HawkConfig.API_LINE_SOURCE, "");
                    lines = Hawk.get(HawkConfig.API_LINE_LIST, new ArrayList<String>());
                    entry = LineHistory.find(url);
                }
            }
            if (entry == null || url.isEmpty()) { pending.error("线路已变更，请重新选择"); return; }
            if (!LineRecovery.activate(url, owner, lines)) { pending.error("切换失败，原配置已保留"); return; }
            LineHistory.record(entry);
            if (!owner.isEmpty()) HistoryHelper.setApiHistory(owner);
        }
        invalidatePreview();
        EventBus.getDefault().post(new Changed());
        if (!old.equals(Hawk.get(HawkConfig.API_URL, ""))) {
            switchingUntil = SystemClock.elapsedRealtime() + 2000;
            MAIN.postDelayed(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                SourceViewModel.clearRuntimeCache();
                Intent home = new Intent(activity, HomeActivity.class);
                home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                activity.startActivity(home);
            }, 500);
        }
        pending.ok(state());
    }

    private static JsonObject state() {
        LineHistory.seedCurrent();
        JsonObject data = new JsonObject();
        String api = Hawk.get(HawkConfig.API_URL, "");
        LineHistory.Entry current = LineHistory.find(api);
        ArrayList<LineHistory.Entry> history = LineHistory.entries();
        // 跨仓历史切换只恢复地址，不会加载原仓的线路列表。
        if (current == null) {
            for (LineHistory.Entry item : history) {
                if (api.equals(item.url)) {
                    current = item;
                    break;
                }
            }
        }
        data.addProperty("url", api);
        data.addProperty("name", current == null ? "" : current.name);
        data.addProperty("source", Hawk.get(HawkConfig.API_LINE_SOURCE, ""));
        data.add("collections", JSON.toJsonTree(ApiCollections.entries()));
        data.add("history", JSON.toJsonTree(history));
        LineRecovery.Snapshot before = LineRecovery.previous();
        if (before != null) data.addProperty("previous", before.label());
        return data;
    }

    private static String value(Map<String, String> params, String key) {
        String value = params.get(key);
        return value == null ? "" : value.trim();
    }

    static Response denied() {
        return error(Response.Status.FORBIDDEN, "配对码无效或授权已过期，请在电视上重新打开手机管理");
    }

    static Response error(Response.Status status, String message) {
        JsonObject data = new JsonObject();
        data.addProperty("error", message);
        return response(status, data);
    }

    static Response response(Response.Status status, JsonObject data) {
        Response result = NanoHTTPD.newFixedLengthResponse(status, "application/json; charset=utf-8", data.toString());
        result.addHeader("Cache-Control", "no-store");
        return result;
    }

    private static final class Pending {
        final CountDownLatch done = new CountDownLatch(1);
        volatile boolean finished;
        Response result;

        void complete(Response response) {
            result = response;
            finished = true;
            done.countDown();
        }

        void ok(JsonObject data) { complete(response(Response.Status.OK, data)); }
        void error(String message) { complete(RemoteCollections.error(Response.Status.BAD_REQUEST, message)); }
    }
}
