package com.github.tvbox.osc.server;

import android.media.AudioManager;
import android.os.Build;

import com.google.gson.JsonObject;

/** 只操作媒体音量。旧版系统及音量为零时用上次非零音量恢复。 */
final class RemoteVolume {
    private static final int MUSIC = AudioManager.STREAM_MUSIC;
    private static int previous;

    static boolean accepts(String cmd) {
        return "volume".equals(cmd) || "louder".equals(cmd) || "quieter".equals(cmd) || "mute".equals(cmd);
    }

    static int target(String cmd, String value, int current, int max, int last) {
        switch (cmd) {
            case "louder": return Math.min(max, current + 1);
            case "quieter": return Math.max(0, current - 1);
            case "mute": return current > 0 ? 0 : Math.min(max, Math.max(1, last));
            case "volume":
                if (value != null && value.matches("[0-9]{1,6}")) {
                    int level = Integer.parseInt(value);
                    if (level <= max) return level;
                }
                break;
        }
        throw new IllegalArgumentException("音量超出电视支持的范围");
    }

    static void apply(AudioManager audio, String cmd, String value, JsonObject out) {
        int max = audio == null ? 0 : audio.getStreamMaxVolume(MUSIC);
        boolean fixed = max <= 0 || (Build.VERSION.SDK_INT >= 21 && audio.isVolumeFixed());
        int level = audio == null ? 0 : audio.getStreamVolume(MUSIC);
        if (accepts(cmd)) {
            if (fixed) throw new IllegalArgumentException("电视使用固定音量，请用音响或电视遥控器调节");
            boolean muted = Build.VERSION.SDK_INT >= 23 && audio.isStreamMute(MUSIC);
            if (!muted && level > 0) previous = level;
            int next = target(cmd, value, muted ? 0 : level, max, previous);
            if (Build.VERSION.SDK_INT >= 23 && "mute".equals(cmd) && (muted || level > 0)) {
                audio.adjustStreamVolume(MUSIC, muted ? AudioManager.ADJUST_UNMUTE : AudioManager.ADJUST_MUTE, 0);
                if (muted && audio.getStreamVolume(MUSIC) == 0) audio.setStreamVolume(MUSIC, next, 0);
            } else {
                audio.setStreamVolume(MUSIC, next, 0);
            }
            level = audio.getStreamVolume(MUSIC);
        }
        out.addProperty("volume", level);
        out.addProperty("maxVolume", max);
        out.addProperty("fixed", fixed);
        out.addProperty("muted", level == 0 || (Build.VERSION.SDK_INT >= 23 && audio.isStreamMute(MUSIC)));
    }
}
