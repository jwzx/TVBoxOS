package com.github.tvbox.osc.player.thirdparty;

public final class TvSessionsTest {
    public static void main(String[] args) {
        TvSessions sessions = new TvSessions();
        String a = "192.168.1.2:9978", b = "192.168.1.2:9979";
        sessions.remember(a, "first");
        sessions.remember(b, "second");
        check("first".equals(sessions.get(a)));
        check(sessions.get("192.168.2.2:9978") == null);
        check("second".equals(sessions.get(b)));
        sessions.expire(a);
        check(sessions.expired(a) && sessions.get(a) == null);
        check(!sessions.expired(b) && "second".equals(sessions.get(b)));
        sessions.remember(a, "renewed");
        check(!sessions.expired(a));
        sessions.remember(b, null);
        check(sessions.get(b) == null);
        check("renewed".equals(sessions.get(a)));
        sessions.remember(b, "second");
        java.util.Map<String, String> closing = sessions.drain();
        check(closing.size() == 2 && "renewed".equals(closing.get(a)) && "second".equals(closing.get(b)));
        check(sessions.drain().isEmpty());
        check(sessions.get(a) == null && sessions.get(b) == null);
        check(new TvSessions().get(a) == null);
    }

    private static void check(boolean passed) {
        if (!passed) throw new AssertionError();
    }
}
