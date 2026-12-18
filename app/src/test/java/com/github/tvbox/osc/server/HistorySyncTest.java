package com.github.tvbox.osc.server;

import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.cache.VodRecord;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

public final class HistorySyncTest {
    public static void main(String[] args) {
        VodInfo info = new VodInfo();
        info.name = "测试";
        info.id = "abc123";
        info.sourceKey = "站点";
        info.playFlag = "蓝光";
        info.playIndex = 5;
        info.playNote = "第六集";
        info.playerCfg = "private";
        info.pic = "https://example.org/poster";
        info.reverseSort = true;
        check("站点abc123蓝光5第六集".equals(HistorySync.progressKey(info)));
        JsonObject row = HistorySync.encode(info, 200, 12500);
        check(!row.toString().contains("private") && !row.toString().contains("example.org"));
        HistorySync.Entry entry = new HistorySync.Entry(row);
        check(entry.position == 12500 && entry.info.reverseSort && HistorySync.sameEpisode(entry.info, info));
        VodRecord local = new VodRecord();
        local.sourceKey = info.sourceKey;
        local.vodId = info.id;
        local.updateTime = 100;
        local.dataJson = new Gson().toJson(info);
        check(!entry.apply(local, info));
        check(entry.apply(local, null));
        check(local.updateTime == 200 && local.dataJson.contains("private") && local.dataJson.contains("example.org"));
        check(!entry.apply(local, null));
        check(!new HistorySync.Entry(HistorySync.encode(info, 150, 20000)).apply(local, null));
        VodRecord imported = new VodRecord();
        check(entry.apply(imported, null) && !imported.dataJson.contains("private"));
        JsonArray rows = new JsonArray();
        rows.add(row);
        rows.add(HistorySync.encode(info, 300, 0));
        check(HistorySync.decode(rows).get(0).position == 0);
        rows.add("malformed");
        reject(() -> HistorySync.decode(rows));
        reject(() -> HistorySync.encode(info, System.currentTimeMillis() + 3600000, 0));
        reject(() -> HistorySync.encode(info, 150, -1));
        for (String id : new String[]{"push://a", "msearch:title", "https://example.org", "a?token=test",
                "https%3A%2F%2Fhost", "id\nnext", "a\\b", "{\"token\":\"test\"}"}) {
            info.id = id;
            reject(() -> HistorySync.encode(info, 150, 0));
        }
        info.id = "abc123";
        info.sourceKey = "push_agent";
        reject(() -> HistorySync.encode(info, 150, 0));
        row.addProperty("position", 0.1);
        reject(() -> new HistorySync.Entry(row));
        row.addProperty("position", 0);
        row.addProperty("headers", "private");
        reject(() -> new HistorySync.Entry(row));
    }

    private static void reject(Runnable test) {
        try {
            test.run();
            throw new AssertionError("应拒绝异常历史");
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage() != null);
        }
    }

    private static void check(boolean passed) {
        if (!passed) throw new AssertionError();
    }
}
