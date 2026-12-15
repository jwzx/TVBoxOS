package com.github.tvbox.osc.util;

import androidx.annotation.Keep;

import com.orhanobut.hawk.Hawk;

import java.util.ArrayList;

/** 保存切换前的完整配置，独立于只记录点播地址的线路历史。 */
public final class LineRecovery {
    private LineRecovery() {}

    @Keep
    public static final class Snapshot {
        public String api;
        public String live;
        public String source;
        public ArrayList<String> lines;

        public String label() {
            for (String line : lines) {
                if (api.equals(HistoryHelper.getApiLineUrl(line))) {
                    String name = HistoryHelper.getApiLineName(line);
                    if (!name.isEmpty()) return name;
                }
            }
            return api;
        }
    }

    private static Snapshot current() {
        Snapshot state = new Snapshot();
        state.api = Hawk.get(HawkConfig.API_URL, "");
        state.live = Hawk.get(HawkConfig.LIVE_API_URL, "");
        state.source = Hawk.get(HawkConfig.API_LINE_SOURCE, "");
        state.lines = Hawk.get(HawkConfig.API_LINE_LIST, new ArrayList<String>());
        return state;
    }

    public static boolean beforeChange(String next) {
        Snapshot state = current();
        if (state.api.isEmpty() || state.api.equals(next)) return true;
        return Hawk.put(HawkConfig.PREVIOUS_LINE, state);
    }

    public static boolean activate(String api, String source, ArrayList<String> lines) {
        Snapshot old = current();
        boolean changed = !api.equals(old.api) || !source.equals(old.source);
        if (changed && !old.api.isEmpty() && !Hawk.put(HawkConfig.PREVIOUS_LINE, old)) return false;
        Snapshot next = new Snapshot();
        next.api = api;
        next.source = source;
        next.lines = lines;
        next.live = old.live.isEmpty() || old.live.equals(old.api) || old.live.equals(old.source)
                ? api : old.live;
        if (!apply(next)) {
            apply(old);
            return false;
        }
        if (!next.live.equals(old.live)) HistoryHelper.setLiveApiHistory(next.live);
        return true;
    }

    public static Snapshot previous() {
        Snapshot state = Hawk.get(HawkConfig.PREVIOUS_LINE);
        if (state == null || state.api == null || state.live == null || state.source == null
                || state.lines == null || state.api.isEmpty()
                || (state.api.equals(Hawk.get(HawkConfig.API_URL, ""))
                && state.source.equals(Hawk.get(HawkConfig.API_LINE_SOURCE, "")))) {
            return null;
        }
        return state;
    }

    private static boolean apply(Snapshot state) {
        return Hawk.put(HawkConfig.API_LINE_SOURCE, state.source)
                && Hawk.put(HawkConfig.API_LINE_LIST, state.lines)
                && Hawk.put(HawkConfig.LIVE_API_URL, state.live)
                && Hawk.put(HawkConfig.API_URL, state.api);
    }

    public static boolean restore() {
        Snapshot previous = previous();
        if (previous == null) return false;
        Snapshot original = current();
        if (!apply(previous)) {
            apply(original);
            return false;
        }
        LineHistory.record(LineHistory.find(previous.api));
        return true;
    }
}
