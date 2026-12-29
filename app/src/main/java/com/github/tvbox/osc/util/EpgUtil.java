package com.github.tvbox.osc.util;

import com.github.tvbox.osc.base.App;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;

public class EpgUtil {

    // 首次进入直播并查询频道时才解析，类初始化保证并发查询只加载一次。
    private static class Channels {
        static final HashMap<String, JsonObject> INDEX = loadChannels();
    }

    private static HashMap<String, JsonObject> loadChannels() {
        HashMap<String, JsonObject> channels = new HashMap<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                App.getInstance().getAssets().open("epg_data.json"), StandardCharsets.UTF_8))) {
            JsonObject doc = new Gson().fromJson(reader, JsonObject.class);
            for (JsonElement entry : doc.getAsJsonArray("epgs")) {
                JsonObject channel = entry.getAsJsonObject();
                for (String name : channel.get("name").getAsString().trim().split(",")) {
                    channels.put(name, channel);
                }
            }
        } catch (IOException | RuntimeException error) {
            android.util.Log.w("EpgUtil", "加载内置节目表失败", error);
        }
        return channels;
    }

    public static String[] getEpgInfo(String channelName) {
        try {
            JsonObject obj = Channels.INDEX.get(channelName);
            if (obj != null) {
                return new String[] {
                        obj.get("logo").getAsString(),
                        obj.get("epgid").getAsString()
                };
            }
        }catch (Exception ex) {
            ex.printStackTrace();
        }
        return null;
    }
}
