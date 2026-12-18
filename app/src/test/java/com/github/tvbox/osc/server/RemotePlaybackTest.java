package com.github.tvbox.osc.server;

import com.google.gson.JsonObject;

public final class RemotePlaybackTest {
    public static void main(String[] args) {
        JsonObject idle = new JsonObject();
        RemotePlayback.apply(null, "state", "", "", idle);
        check(idle.get("media").getAsString().isEmpty() && !idle.get("ready").getAsBoolean());
        check(idle.get("count").getAsInt() == 0 && idle.get("index").getAsInt() == -1);
        rejected(() -> RemotePlayback.apply(null, "pause", "", "", new JsonObject()));
        check("推送".equals(RemotePlayback.label("https://example.org/film", "推送")));
        check("第1集".equals(RemotePlayback.label("第1集", "推送")));
        check(RemotePlayback.target("next", "", 0, 3) == 1);
        check(RemotePlayback.target("previous", "", 1, 3) == 0);
        check(RemotePlayback.target("episode", "299", 0, 300) == 299);
        rejected(() -> RemotePlayback.target("episode", "-1", 0, 3));
        rejected(() -> RemotePlayback.target("episode", "3", 0, 3));
        rejected(() -> RemotePlayback.target("episode", "999999999999", 0, 3));
        rejected(() -> RemotePlayback.target("next", "", 2, 3));
        rejected(() -> RemotePlayback.target("previous", "", 0, 3));
        check(RemotePlayback.position("seek", "15000", 0, 20000) == 15000);
        check(RemotePlayback.position("seek", "25000", 0, 20000) == 20000);
        check(RemotePlayback.position("skip", "15000", 18000, 20000) == 20000);
        check(RemotePlayback.position("skip", "-15000", 8000, 20000) == 0);
        rejected(() -> RemotePlayback.position("seek", "0", 10, 0));
        rejected(() -> RemotePlayback.position("seek", "-10", 0, 20));
        rejected(() -> RemotePlayback.position("skip", "30000", 0, 90000));
    }

    private static void rejected(Runnable operation) {
        try {
            operation.run();
            throw new AssertionError("应拒绝无效的遥控操作");
        } catch (IllegalArgumentException expected) {
            check(!expected.getMessage().isEmpty());
        }
    }

    private static void check(boolean passed) {
        if (!passed) throw new AssertionError();
    }
}
