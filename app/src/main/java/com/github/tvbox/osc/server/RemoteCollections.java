package com.github.tvbox.osc.server;

import android.app.Activity;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;

import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.parental.ParentalLock;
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

    public static boolean reloadingHome() {
        return SystemClock.elapsedRealtime() < switchingUntil;
    }

    static Response handle(Map<String, String> params, String session) {
        String op = params.get("op");
        if ("hello".equals(op)) return response(Response.Status.OK, RemotePairing.hello(params.get("phone")));
        if ("resume".equals(op)) {
            JsonObject data = RemotePairing.resume(params);
            return data == null ? denied() : response(Response.Status.OK, data);
        }
        if ("pair".equals(op)) {
            JsonObject data = RemotePairing.enroll(params);
            return data == null ? denied() : response(Response.Status.OK, data);
        }
        if (!RemotePairing.authorized(session)) return denied();
        if ("forget".equals(op)) return RemotePairing.forget(session)
                ? response(Response.Status.OK, new JsonObject()) : denied();
        if ("history".equals(op)) return exchangeHistory(params.get("payload"), session);
        if (!RemotePairing.temporary(session) && !"sync".equals(op) && !"disconnect".equals(op)) return denied();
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

    /** 数据库操作留在 HTTP 工作线程。先读取电视快照，再合并手机历史。 */
    private static Response exchangeHistory(String payload, String session) {
        if (payload == null || payload.length() > 192 * 1024) {
            return error(Response.Status.BAD_REQUEST, "播放历史数据过大或缺失");
        }
        java.util.concurrent.FutureTask<Boolean> allowed = new java.util.concurrent.FutureTask<>(() -> {
            AppManager manager = AppManager.getInstance();
            Activity activity = manager.isActivity() ? manager.currentActivity() : null;
            return activity instanceof LifecycleOwner && !activity.isFinishing() && !activity.isDestroyed()
                    && ((LifecycleOwner) activity).getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)
                    && com.github.tvbox.osc.util.ScreenUtils.usesTvControls(activity)
                    && !ParentalLock.get(activity).enabled();
        });
        MAIN.post(allowed);
        try {
            if (!allowed.get(2, TimeUnit.SECONDS)) {
                return error(Response.Status.BAD_REQUEST, "请将电视应用切到前台，并确认电视模式和家长锁设置");
            }
            JsonArray incoming = JSON.fromJson(payload, JsonArray.class);
            if (!RemotePairing.authorized(session)) return denied();
            JsonArray outgoing = HistorySync.exportRecent();
            if (!RemotePairing.authorized(session)) return denied();
            int changed = HistorySync.merge(incoming);
            if (!RemotePairing.authorized(session)) return denied();
            JsonObject data = new JsonObject();
            data.add("rows", outgoing);
            data.addProperty("changed", changed);
            return response(Response.Status.OK, data);
        } catch (IllegalArgumentException | com.google.gson.JsonParseException invalid) {
            return error(Response.Status.BAD_REQUEST, "历史格式无效，请检查两端版本和系统时间");
        } catch (Exception failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            return error(Response.Status.SERVICE_UNAVAILABLE, "历史同步未完成，请稍后重试");
        } finally {
            allowed.cancel(false);
        }
    }

    private static void execute(Map<String, String> params, String session, Pending pending) {
        String op = value(params, "op");
        String url = value(params, "url");
        String source = value(params, "source");
        ArrayList<ApiCollections.Entry> saved = ApiCollections.entries();
        int index = ApiCollections.indexOf(saved, source);
        switch (op) {
            case "disconnect":
                if (!RemotePairing.disconnect(session)) { pending.complete(denied()); return; }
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
            case "sync":
                switchLine(op, "", value(params, "payload"), session, -1, pending);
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
        JsonObject receipt = null;
        if ("sync".equals(op)) {
            if (ParentalLock.get(activity).enabled()) { pending.error("家长模式下无法同步线路"); return; }
            ArrayList<String> incoming = LineSync.decode(url);
            if (incoming == null) { pending.error("手机线路配置无效，请检查网络地址"); return; }
            String next = HistoryHelper.getApiLineUrl(incoming.get(0));
            ArrayList<String> existing = Hawk.get(HawkConfig.API_LINE_LIST, new ArrayList<String>());
            ArrayList<String> merged = LineSync.merge(existing, old, incoming);
            if (merged.size() > Math.max(500, existing.size())) {
                pending.error("电视线路数量已达上限，请先整理线路");
                return;
            }
            // 混合列表不归属于任一多仓，避免把手机的地址挂在电视原仓名下。
            if (!LineRecovery.activate(next, "", merged)) {
                pending.error("同步失败，原配置已保留");
                return;
            }
            LineHistory.record(LineHistory.find(next));
            receipt = new JsonObject();
            receipt.addProperty("count", incoming.size());
            receipt.addProperty("changed", !old.equals(next));
        } else if ("restore".equals(op)) {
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
        pending.ok(receipt == null ? state() : receipt);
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
