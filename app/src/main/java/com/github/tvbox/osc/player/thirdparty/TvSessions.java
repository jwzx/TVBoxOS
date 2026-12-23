package com.github.tvbox.osc.player.thirdparty;

import java.util.HashMap;
import java.util.Map;

/** 每个地址独立授权，只存在于当前进程，绝不随设备别名保存。 */
final class TvSessions {
    private final Map<String, String> entries = new HashMap<>();

    private final java.util.Set<String> expired = new java.util.HashSet<>();

    synchronized void expire(String host) {
        entries.remove(host);
        if (host != null) expired.add(host);
    }

    synchronized boolean expired(String host) {
        return expired.contains(host);
    }

    synchronized void remember(String host, String key) {
        if (host == null || host.isEmpty()) return;
        expired.remove(host);
        if (key == null || key.isEmpty()) entries.remove(host);
        else entries.put(host, key);
    }

    synchronized String get(String host) {
        return entries.get(host);
    }

    synchronized Map<String, String> drain() {
        Map<String, String> current = new HashMap<>(entries);
        entries.clear();
        expired.clear();
        return current;
    }
}
