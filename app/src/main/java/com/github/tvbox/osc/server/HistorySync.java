package com.github.tvbox.osc.server;

import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.cache.CacheManager;
import com.github.tvbox.osc.cache.VodRecord;
import com.github.tvbox.osc.cache.VodRecordDao;
import com.github.tvbox.osc.data.AppDataManager;
import com.github.tvbox.osc.event.RefreshEvent;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.HistoryHelper;
import com.github.tvbox.osc.util.MD5;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.orhanobut.hawk.Hawk;

import org.greenrobot.eventbus.EventBus;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 只交换点播标识、显示名称和播放位置。数据库 JSON、图片地址和播放器配置只留在本机。 */
public final class HistorySync {
    private static final Gson JSON = new Gson();
    private static final int LIMIT = 192 * 1024;
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor();
    private static volatile VodInfo active;

    private HistorySync() {}

    public static void active(VodInfo info) { active = info; }

    public static void inactive(VodInfo info) {
        if (active == info) active = null;
    }

    /** 与 PlayFragment 的缓存键保持一致，索引按该记录自己的排序方向保存。 */
    static String progressKey(VodInfo info) {
        return info.sourceKey + info.id + info.playFlag + info.playIndex + info.playNote;
    }

    private static boolean sameVideo(VodInfo a, VodInfo b) {
        return a != null && b != null && a.sourceKey.equals(b.sourceKey) && a.id.equals(b.id);
    }

    static boolean sameEpisode(VodInfo a, VodInfo b) {
        return sameVideo(a, b) && a.playFlag.equals(b.playFlag) && a.playIndex == b.playIndex
                && a.playNote.equals(b.playNote);
    }

    public static void checkpoint(VodInfo info, long position) {
        if (info == null || info.sourceKey == null || info.id == null || info.seriesMap == null
                || info.playFlag == null || position < 0 || position > Integer.MAX_VALUE) return;
        List<VodInfo.VodSeries> list = info.seriesMap.get(info.playFlag);
        if (list == null || info.playIndex < 0 || info.playIndex >= list.size()) return;
        VodInfo point = new VodInfo();
        point.sourceKey = info.sourceKey;
        point.id = info.id;
        point.playIndex = info.playIndex;
        point.playFlag = info.playFlag;
        point.playNote = list.get(info.playIndex).name;
        if (point.playNote == null) return;
        long time = System.currentTimeMillis();
        WRITER.execute(() -> {
            try {
                AppDataManager.get().runInTransaction(() -> {
                    VodRecordDao dao = AppDataManager.get().getVodRecordDao();
                    VodRecord local = dao.getVodRecord(point.sourceKey, point.id);
                    // 快照可能排在换集、删除或其他设备的新进度之后。后台任务不能重建已删记录。
                    if (local == null || local.updateTime > time || !sameEpisode(point, read(local))) return;
                    CacheManager.save(MD5.string2MD5(progressKey(point)), position);
                    local.updateTime = time;
                    dao.insert(local);
                });
            } catch (RuntimeException unavailable) {
                android.util.Log.w("HistorySync", "播放进度暂未写入");
            }
        });
    }

    private static VodInfo read(VodRecord record) {
        try {
            return JSON.fromJson(record.dataJson, VodInfo.class);
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    private static long saved(VodInfo info) {
        Object cache = CacheManager.getCache(MD5.string2MD5(progressKey(info)));
        if (cache instanceof Long) return (Long) cache;
        if (cache instanceof String) {
            try { return Long.parseLong((String) cache); }
            catch (NumberFormatException ignored) { return 0; }
        }
        return 0;
    }

    public static JsonArray exportRecent() {
        JsonArray rows = new JsonArray();
        int cap = HistoryHelper.getHisNum(Hawk.get(HawkConfig.HISTORY_NUM, 0));
        AppDataManager.get().runInTransaction(() -> {
            int bytes = 2;
            for (VodRecord record : AppDataManager.get().getVodRecordDao().getAll(cap)) {
                VodInfo info = read(record);
                if (info == null || !infoMatches(record, info)) continue;
                try {
                    JsonObject row = encode(info, record.updateTime, saved(info));
                    bytes += size(row) + 1;
                    if (bytes > LIMIT) break;
                    rows.add(row);
                } catch (IllegalArgumentException unsafe) {
                    // 不支持跨设备的记录只在原设备保留。
                }
            }
        });
        return rows;
    }

    private static boolean infoMatches(VodRecord record, VodInfo info) {
        return record.sourceKey != null && record.sourceKey.equals(info.sourceKey)
                && record.vodId != null && record.vodId.equals(info.id);
    }

    static JsonObject encode(VodInfo info, long updated, long position) {
        JsonObject row = new JsonObject();
        row.addProperty("sourceKey", info.sourceKey);
        row.addProperty("id", info.id);
        row.addProperty("name", info.name);
        row.addProperty("flag", info.playFlag);
        row.addProperty("episode", info.playNote);
        row.addProperty("index", info.playIndex);
        row.addProperty("reverse", info.reverseSort);
        row.addProperty("updated", updated);
        row.addProperty("position", position);
        new Entry(row);
        return row;
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("播放历史格式无效或设备时间不一致");
    }

    private static String text(JsonObject row, String field, int limit) {
        JsonElement element = row.get(field);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) throw invalid();
        String value = element.getAsString();
        String lower = value.toLowerCase(Locale.ROOT);
        if (value.length() > limit || value.trim().isEmpty() || lower.contains("://") || lower.contains("%2f")
                || lower.contains("token=") || lower.contains("cookie:") || lower.contains("authorization:")
                || lower.contains("@headers=") || lower.startsWith("data:") || lower.startsWith("magnet:")
                || lower.startsWith("push:") || lower.startsWith("msearch:")) throw invalid();
        for (int i = 0; i < value.length(); i++) if (Character.isISOControl(value.charAt(i))) throw invalid();
        return value;
    }

    private static long number(JsonObject row, String key, long max) {
        JsonElement element = row.get(key);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()
                || !element.getAsString().matches("[0-9]{1,14}")) throw invalid();
        long value = element.getAsLong();
        if (value > max) throw invalid();
        return value;
    }

    static final class Entry {
        final VodInfo info = new VodInfo();
        final long updated, position;

        Entry(JsonObject row) {
            if (row.size() != 9) throw invalid();
            info.sourceKey = text(row, "sourceKey", 256);
            info.id = text(row, "id", 512);
            info.name = text(row, "name", 256);
            info.playFlag = text(row, "flag", 256);
            info.playNote = text(row, "episode", 256);
            if ("push_agent".equals(info.sourceKey) || "push_fallback".equals(info.sourceKey)
                    || info.id.matches(".*[/?#=&{}|\\\\].*") || info.sourceKey.matches(".*[?#=&{}|\\\\].*")) throw invalid();
            info.playIndex = (int) number(row, "index", 999999);
            JsonElement reverse = row.get("reverse");
            if (!(reverse instanceof JsonPrimitive) || !reverse.getAsJsonPrimitive().isBoolean()) throw invalid();
            info.reverseSort = reverse.getAsBoolean();
            updated = number(row, "updated", System.currentTimeMillis() + 60000L);
            if (updated == 0) throw invalid();
            position = number(row, "position", Integer.MAX_VALUE);
        }

        boolean apply(VodRecord local, VodInfo playing) {
            if (local.updateTime >= updated || sameVideo(info, playing)) return false;
            VodInfo result = local.dataJson == null ? new VodInfo() : read(local);
            if (result == null || (local.dataJson != null && !infoMatches(local, result))) return false;
            result.sourceKey = local.sourceKey = info.sourceKey;
            result.id = local.vodId = info.id;
            result.name = info.name;
            result.playFlag = info.playFlag;
            result.playNote = info.playNote;
            result.playIndex = info.playIndex;
            result.reverseSort = info.reverseSort;
            local.dataJson = JSON.toJson(result);
            local.updateTime = updated;
            return true;
        }
    }

    private static int size(JsonElement data) {
        return data.toString().getBytes(StandardCharsets.UTF_8).length;
    }

    static List<Entry> decode(JsonArray rows) {
        if (rows == null || rows.size() > 100) throw invalid();
        List<Entry> entries = new ArrayList<>();
        for (JsonElement row : rows) {
            if (!row.isJsonObject()) throw invalid();
            entries.add(new Entry(row.getAsJsonObject()));
        }
        if (size(rows) > LIMIT) throw invalid();
        Collections.sort(entries, (a, b) -> Long.compare(b.updated, a.updated));
        return entries;
    }

    public static int merge(JsonArray rows) {
        List<Entry> entries = decode(rows);
        int[] changed = {0};
        AppDataManager.get().runInTransaction(() -> {
            VodRecordDao dao = AppDataManager.get().getVodRecordDao();
            for (Entry entry : entries) {
                VodRecord local = dao.getVodRecord(entry.info.sourceKey, entry.info.id);
                if (local == null) local = new VodRecord();
                if (!entry.apply(local, active)) continue;
                dao.insert(local);
                CacheManager.save(MD5.string2MD5(progressKey(entry.info)), entry.position);
                changed[0]++;
            }
        });
        if (changed[0] > 0) EventBus.getDefault().post(new RefreshEvent(RefreshEvent.TYPE_HISTORY_REFRESH));
        return changed[0];
    }
}
