package com.github.tvbox.osc.util;

import androidx.annotation.Keep;

import com.orhanobut.hawk.Hawk;

import java.util.ArrayList;

public final class ApiCollections {
    public static final String GITEE = "https://gitee.com/jwzx1117/TVBoxOS/raw/main/collection.json";
    public static final String GITHUB = "https://raw.githubusercontent.com/jwzx/TVBoxOS/main/collection.json";

    private ApiCollections() {}

    public static boolean validAddress(String url) {
        String address = url.split(";pk;", 2)[0];
        if (address.isEmpty() || url.endsWith(";pk;")) return false;
        if (address.startsWith("file://") || address.startsWith("clan://")) return address.length() > 7;
        return okhttp3.HttpUrl.parse(address) != null;
    }

    @Keep
    public static final class Entry {
        public String name;
        public String url;

        public Entry(String name, String url) {
            this.name = name.trim();
            this.url = url.trim();
        }

        public String label() {
            return name.isEmpty() ? url : name;
        }
    }

    public static synchronized ArrayList<Entry> entries() {
        ArrayList<Entry> saved = Hawk.get(HawkConfig.API_COLLECTIONS, new ArrayList<Entry>());
        // 仅在首次安装或首次升级时补齐默认仓，用户删除后不再自动添加。
        if (!Hawk.contains(HawkConfig.API_COLLECTIONS_INITIALIZED)) {
            if (!Hawk.contains(HawkConfig.API_COLLECTIONS)) {
                String current = Hawk.get(HawkConfig.API_LINE_SOURCE, "");
                if (!current.isEmpty()) saved.add(new Entry("", current));
            }
            addDefaults(saved);
            if (save(saved)) Hawk.put(HawkConfig.API_COLLECTIONS_INITIALIZED, true);
        }
        return saved;
    }

    public static void addDefaults(ArrayList<Entry> saved) {
        if (indexOf(saved, GITEE) < 0) saved.add(new Entry("默认多仓（Gitee）", GITEE));
        if (indexOf(saved, GITHUB) < 0) saved.add(new Entry("备用多仓（GitHub）", GITHUB));
    }

    public static String alternative(String source) {
        if (GITEE.equals(source)) return GITHUB;
        if (GITHUB.equals(source)) return GITEE;
        return null;
    }

    public static int indexOf(ArrayList<Entry> entries, String url) {
        for (int i = 0; i < entries.size(); i++) {
            if (url.equals(entries.get(i).url)) return i;
        }
        return -1;
    }

    public static void remember(String url) {
        ArrayList<Entry> saved = entries();
        if (indexOf(saved, url) < 0) {
            saved.add(0, new Entry("", url));
            Hawk.put(HawkConfig.API_COLLECTIONS, saved);
        }
    }

    public static boolean save(ArrayList<Entry> entries) {
        return Hawk.put(HawkConfig.API_COLLECTIONS, entries);
    }
}
