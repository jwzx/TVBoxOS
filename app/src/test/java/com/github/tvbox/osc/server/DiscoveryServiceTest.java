package com.github.tvbox.osc.server;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 手动推进两个队列，模拟旧系统握手阻塞、弹窗关闭及迟到的回调。 */
public final class DiscoveryServiceTest {
    public static void main(String[] args) {
        ArrayDeque<Runnable> worker = new ArrayDeque<>();
        ArrayDeque<Runnable> main = new ArrayDeque<>();
        DiscoveryService<String> service = new DiscoveryService<>(worker::add, main::add);
        List<String> received = new ArrayList<>();
        DiscoveryService.Listener<String> expired = value -> received.add("expired");
        DiscoveryService.Listener<String> closed = value -> received.add("closed");
        service.request(() -> "ready", expired);
        service.cancel(expired);
        for (int i = 0; i < 50; i++) {
            service.request(() -> "duplicate", closed);
            service.cancel(closed);
        }
        service.request(() -> "duplicate", closed);
        service.request(() -> "duplicate", value -> received.add("tv:" + value));
        service.request(() -> "duplicate", value -> received.add("phone:" + value));
        check(worker.size() == 1 && received.isEmpty());
        worker.remove().run();
        check(main.size() == 1 && received.isEmpty());
        service.cancel(closed);
        main.remove().run();
        check(received.equals(Arrays.asList("tv:ready", "phone:ready")));
        service.request(() -> "duplicate", received::add);
        check(worker.isEmpty() && received.get(2).equals("ready"));

        DiscoveryService<String> retry = new DiscoveryService<>(Runnable::run, Runnable::run);
        received.clear();
        retry.request(() -> null, received::add);
        retry.request(() -> "restored", received::add);
        check(received.equals(Arrays.asList(null, "restored")));
    }

    private static void check(boolean result) {
        if (!result) throw new AssertionError();
    }
}
