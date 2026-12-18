package com.github.tvbox.osc.server;

import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.ui.fragment.PlayFragment;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.List;

/** 仅在主线程且已通过遥控授权检查后调用。快照只包含显示信息，不返回播放链接和请求头。 */
public final class RemotePlayback {
    private RemotePlayback() {}

    public static void apply(PlayFragment fragment, String cmd, String value, String media, JsonObject out) {
        VodInfo info = fragment == null ? null : fragment.remoteVod();
        List<VodInfo.VodSeries> list = episodes(info);
        if (!"state".equals(cmd)) {
            if (list == null) throw new IllegalArgumentException("电视当前没有点播影片");
            if (!token(fragment, info, list).equals(media)) {
                throw new IllegalArgumentException("电视已切换影片或剧集，请刷新后重试");
            }
            switch (cmd) {
                case "handoff":
                    if (!fragment.remoteReady()) throw new IllegalArgumentException("请等待电视播放器就绪");
                    out.add("resume", handoff(info, list, fragment.getPlayer().getCurrentPosition()));
                    break;
                case "episodes":
                    JsonArray labels = new JsonArray();
                    for (int i = 0; i < list.size(); i++) labels.add(label(list.get(i).name, "第 " + (i + 1) + " 集"));
                    out.add("episodes", labels);
                    break;
                case "previous":
                case "next":
                case "episode":
                    fragment.selectEpisode(target(cmd, value, info.playIndex, list.size()));
                    break;
                case "play":
                case "pause":
                case "seek":
                case "skip":
                    if (!fragment.remoteReady()) throw new IllegalArgumentException("请等待电视播放器就绪");
                    if ("play".equals(cmd)) fragment.resumeFromMediaSession();
                    else if ("pause".equals(cmd)) fragment.pauseFromMediaSession();
                    else fragment.seekFromMediaSession(position(cmd, value,
                            fragment.getPlayer().getCurrentPosition(), fragment.getPlayer().getDuration()));
                    break;
                default:
                    throw new IllegalArgumentException("不支持的播放操作");
            }
            info = fragment.remoteVod();
            list = episodes(info);
        }
        boolean ready = list != null && fragment.remoteReady();
        out.addProperty("media", list == null ? "" : token(fragment, info, list));
        out.addProperty("title", list == null ? "" : label(info.name, "电视点播"));
        out.addProperty("episode", list == null ? "" : label(list.get(info.playIndex).name, "第 " + (info.playIndex + 1) + " 集"));
        out.addProperty("index", list == null ? -1 : info.playIndex);
        out.addProperty("count", list == null ? 0 : list.size());
        out.addProperty("ready", ready);
        out.addProperty("playing", ready && fragment.getPlayer().isPlaying());
        out.addProperty("position", ready ? Math.max(0L, fragment.getPlayer().getCurrentPosition()) : 0L);
        out.addProperty("duration", ready ? Math.max(0L, fragment.getPlayer().getDuration()) : 0L);
    }

    private static List<VodInfo.VodSeries> episodes(VodInfo info) {
        if (info == null || info.seriesMap == null) return null;
        List<VodInfo.VodSeries> list = info.seriesMap.get(info.playFlag);
        return list != null && info.playIndex >= 0 && info.playIndex < list.size() ? list : null;
    }

    private static String token(PlayFragment fragment, VodInfo info, List<VodInfo.VodSeries> list) {
        return fragment.remoteMedia() + "-" + info.playIndex + "-" + list.size() + "-" + info.reverseSort;
    }

    static JsonObject handoff(VodInfo info, List<VodInfo.VodSeries> list, long position) {
        java.util.Map<String, String> fields = new java.util.HashMap<>();
        fields.put("sourceKey", info.sourceKey);
        fields.put("id", info.id);
        fields.put("flag", info.playFlag);
        String episode = list.get(info.playIndex).name;
        fields.put("episode", episode == null ? "" : episode);
        fields.put("index", String.valueOf(info.reverseSort ? list.size() - 1 - info.playIndex : info.playIndex));
        fields.put("position", String.valueOf(position));
        RemoteVod.Request request = RemoteVod.Request.parse(fields);
        if (request == null || !request.shareable()) throw new IllegalArgumentException("当前影片无法跨设备续播");
        JsonObject result = new JsonObject();
        for (String key : fields.keySet()) result.addProperty(key, fields.get(key));
        return result;
    }

    static String label(String value, String fallback) {
        if (value == null || value.trim().isEmpty() || value.contains("://") || value.startsWith("data:")) return fallback;
        return value.length() > 120 ? value.substring(0, 120) : value;
    }

    static int target(String cmd, String value, int current, int count) {
        if ("next".equals(cmd)) {
            if (current + 1 >= count) throw new IllegalArgumentException("已经是最后一集");
            return current + 1;
        }
        if ("previous".equals(cmd)) {
            if (current <= 0) throw new IllegalArgumentException("已经是第一集");
            return current - 1;
        }
        if (value == null || !value.matches("[0-9]{1,9}")) throw new IllegalArgumentException("无效的剧集序号");
        int index = Integer.parseInt(value);
        if (index >= count) throw new IllegalArgumentException("剧集不存在");
        return index;
    }

    static long position(String cmd, String value, long current, long duration) {
        if (duration <= 0) throw new IllegalArgumentException("当前影片暂不支持拖动进度");
        if ("skip".equals(cmd)) {
            if ("-15000".equals(value)) return Math.max(0L, current - 15000L);
            if ("15000".equals(value)) return Math.min(duration, current + 15000L);
            throw new IllegalArgumentException("无效的快进或快退时长");
        }
        if (value == null || !value.matches("[0-9]{1,18}")) throw new IllegalArgumentException("无效的播放位置");
        return Math.min(duration, Long.parseLong(value));
    }
}
