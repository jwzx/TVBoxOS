package com.github.tvbox.osc.server;

import com.github.tvbox.osc.bean.VodInfo;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

public final class RemoteVodTest {
    public static void main(String[] args) {
        Map<String, String> params = new HashMap<>();
        check(RemoteVod.Request.parse(params) == null);
        params.put("sourceKey", "source");
        params.put("id", "msearch:film");
        check(RemoteVod.Request.parse(params) == null);
        params.put("id", "push://film");
        check(RemoteVod.Request.parse(params) == null);
        params.put("id", "film");

        VodInfo info = new VodInfo();
        info.id = "film";
        info.sourceKey = "source";
        info.seriesMap = new LinkedHashMap<>();
        info.seriesMap.put("A", Arrays.asList(new VodInfo.VodSeries("1", "a"), new VodInfo.VodSeries("2", "b")));
        info.seriesMap.put("B", Arrays.asList(new VodInfo.VodSeries("1", "c"), new VodInfo.VodSeries("2", "d")));
        info.playFlag = "A";
        info.playIndex = 1;
        check(RemoteVod.Request.parse(params).select(info) && info.playIndex == 1);

        params.put("flag", "B");
        params.put("index", "0");
        info.reverseSort = true;
        info.reverse();
        check(RemoteVod.Request.parse(params).select(info) && info.playIndex == 1 && "B".equals(info.playFlag));
        params.put("episode", "2");
        check(RemoteVod.Request.parse(params).select(info) && info.playIndex == 0);

        params.put("episode", "3");
        check(!RemoteVod.Request.parse(params).select(info));
        params.remove("episode");
        params.put("index", "2");
        check(!RemoteVod.Request.parse(params).select(info));
        params.put("index", "-1");
        check(RemoteVod.Request.parse(params) == null);
        params.remove("index");
        params.put("flag", "missing");
        check(!RemoteVod.Request.parse(params).select(info) && "B".equals(info.playFlag));
        params.put("flag", "B");
        params.put("episode", "2");
        info.seriesMap.get("B").get(1).name = "2";
        check(!RemoteVod.Request.parse(params).select(info));
        params.put("index", "0");
        check(RemoteVod.Request.parse(params).select(info) && info.playIndex == 1);
        check(RemoteVod.Request.parse(params).position == -1);
        params.put("position", "0");
        check(RemoteVod.Request.parse(params).position == 0);
        params.put("position", "315000");
        RemoteVod.Request resume = RemoteVod.Request.parse(params);
        check(resume.select(info) && resume.position == 315000 && info.playIndex == 1);
        com.google.gson.JsonObject payload = RemotePlayback.handoff(info, info.seriesMap.get("B"), resume.position);
        check(payload.size() == 6 && payload.get("position").getAsLong() == 315000);
        check(payload.get("index").getAsInt() == 0 && "2".equals(payload.get("episode").getAsString()));
        params.remove("index");
        check(RemoteVod.Request.parse(params) == null);
        params.put("index", "0");
        params.remove("flag");
        check(RemoteVod.Request.parse(params) == null);
        params.put("flag", "B");
        for (String invalid : Arrays.asList("-1", "3.5", "2147483648", "99999999999999999999")) {
            params.put("position", invalid);
            check(RemoteVod.Request.parse(params) == null);
        }
        params.put("position", "15000");
        for (String address : Arrays.asList("https://example.org/a", "a?token=sample", "https%3A%2F%2Fexample.org")) {
            params.put("id", address);
            check(!RemoteVod.Request.parse(params).shareable());
        }
    }

    private static void check(boolean passed) {
        if (!passed) throw new AssertionError();
    }
}
