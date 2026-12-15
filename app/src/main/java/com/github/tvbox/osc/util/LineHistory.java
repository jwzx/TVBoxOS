package com.github.tvbox.osc.util;

import androidx.annotation.Keep;

import com.orhanobut.hawk.Hawk;

import java.util.ArrayList;

public final class LineHistory {
    private LineHistory() {}

    @Keep
    public static final class Entry {
        public String name;
        public String url;
        public String source;
        public long usedAt;

        public Entry(String name, String url, String source) {
            this.name = name;
            this.url = url;
            this.source = source;
        }
    }

    public static synchronized ArrayList<Entry> entries() {
        return Hawk.get(HawkConfig.API_LINE_HISTORY, new ArrayList<Entry>());
    }

    public static Entry find(String url) {
        ArrayList<String> lines = Hawk.get(HawkConfig.API_LINE_LIST, new ArrayList<String>());
        for (String line : lines) {
            if (HistoryHelper.getApiLineUrl(line).equals(url)) {
                return new Entry(HistoryHelper.getApiLineName(line), url, Hawk.get(HawkConfig.API_LINE_SOURCE, ""));
            }
        }
        return null;
    }

    // 仅在升级后首次进入设置时补录当前线路，避免已删除的记录重新出现。
    public static synchronized void seedCurrent() {
        if (!Hawk.contains(HawkConfig.API_LINE_HISTORY)) {
            record(find(Hawk.get(HawkConfig.API_URL, "")));
        }
    }

    public static synchronized void record(Entry entry) {
        if (entry == null || entry.url.isEmpty()) return;
        ArrayList<Entry> items = entries();
        prepend(items, entry);
        Hawk.put(HawkConfig.API_LINE_HISTORY, items);
    }

    public static synchronized boolean remove(String url) {
        ArrayList<Entry> items = entries();
        removeByUrl(items, url);
        return Hawk.put(HawkConfig.API_LINE_HISTORY, items);
    }

    static void removeByUrl(ArrayList<Entry> items, String url) {
        for (int i = items.size() - 1; i >= 0; i--) {
            if (url.equals(items.get(i).url)) items.remove(i);
        }
    }

    static void prepend(ArrayList<Entry> items, Entry entry) {
        removeByUrl(items, entry.url);
        entry.usedAt = System.currentTimeMillis();
        items.add(0, entry);
        if (items.size() > 30) items.remove(30);
    }
}
