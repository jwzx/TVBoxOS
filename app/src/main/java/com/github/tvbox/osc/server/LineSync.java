package com.github.tvbox.osc.server;

import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.HistoryHelper;
import com.github.tvbox.osc.util.LineHistory;
import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.orhanobut.hawk.Hawk;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import okhttp3.HttpUrl;

/** 同步当前点播和所选列表。首项为要启用的线路，不传多仓、使用时间或独立直播配置。 */
public final class LineSync {
    private static final Gson JSON = new Gson();
    private static final int MAX_ROWS = 500;
    private static final int MAX_PAYLOAD = 192 * 1024;

    private LineSync() {}

    public static String exportCurrent() {
        String current = Hawk.get(HawkConfig.API_URL, "");
        return encode(current, LineHistory.find(current), LineHistory.entries());
    }

    public static String exportList(String current) {
        return encodeList(current, Hawk.get(HawkConfig.API_LINE_LIST, new ArrayList<String>()));
    }

    static String encodeList(String current, List<String> lines) {
        List<LineHistory.Entry> entries = new ArrayList<>();
        for (String line : lines) {
            entries.add(new LineHistory.Entry(HistoryHelper.getApiLineName(line),
                    HistoryHelper.getApiLineUrl(line), ""));
        }
        return encode(current, null, entries);
    }

    static String encode(String current, LineHistory.Entry selected, List<LineHistory.Entry> history) {
        if (!networkLine(current)) return null;
        Map<String, String[]> rows = new LinkedHashMap<>();
        for (LineHistory.Entry item : history) {
            if (selected == null && current.equals(item.url)) selected = item;
        }
        rows.put(current, row(selected == null ? "" : selected.name, current));
        for (LineHistory.Entry item : history) {
            if (!rows.containsKey(item.url) && networkLine(item.url)) {
                if (rows.size() >= MAX_ROWS) return null;
                rows.put(item.url, row(item.name, item.url));
            }
        }
        String payload = JSON.toJson(rows.values());
        return payload.length() <= MAX_PAYLOAD ? payload : null;
    }

    private static String[] row(String name, String url) {
        if (name == null || name.length() > 80 || name.equals(url) || hasControl(name)) name = "";
        return new String[]{name.trim(), url};
    }

    private static boolean hasControl(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isISOControl(value.charAt(i))) return true;
        }
        return false;
    }

    private static boolean networkLine(String url) {
        if (url == null || url.length() > 4096 || hasControl(url) || !url.equals(url.trim())
                || !(url.startsWith("https://") || url.startsWith("http://"))
                || url.contains(";pk;") || url.contains("\\")) return false;
        HttpUrl parsed = HttpUrl.parse(url);
        if (parsed == null || !parsed.username().isEmpty() || !parsed.password().isEmpty()) return false;
        String host = parsed.host();
        return !host.matches("localhost\\.?|.*\\.localhost\\.?|127(\\..*)?|0(\\..*)?|::1?|[0-9]+");
    }

    static ArrayList<String> decode(String payload) {
        if (payload == null || payload.length() > MAX_PAYLOAD) return null;
        String[][] rows;
        try {
            rows = JSON.fromJson(payload, String[][].class);
        } catch (JsonParseException invalid) {
            return null;
        }
        if (rows == null || rows.length == 0 || rows.length > MAX_ROWS) return null;
        Map<String, String> lines = new LinkedHashMap<>();
        for (String[] row : rows) {
            if (row == null || row.length != 2 || row[0] == null || row[0].length() > 80
                    || hasControl(row[0]) || !networkLine(row[1])) return null;
            if (!lines.containsKey(row[1])) lines.put(row[1], HistoryHelper.buildApiLine(row[0], row[1]));
        }
        return new ArrayList<>(lines.values());
    }

    // 保留电视自定义名称及原有顺序，单独填写的旧接口也可从线路选择页切回。
    static ArrayList<String> merge(List<String> existing, String old, List<String> incoming) {
        Map<String, String> lines = new LinkedHashMap<>();
        for (String line : existing) lines.put(HistoryHelper.getApiLineUrl(line), line);
        for (String line : incoming) {
            String url = HistoryHelper.getApiLineUrl(line);
            if (!lines.containsKey(url)) lines.put(url, line);
        }
        if (!old.isEmpty() && !lines.containsKey(old)) lines.put(old, HistoryHelper.buildApiLine("", old));
        return new ArrayList<>(lines.values());
    }
}
