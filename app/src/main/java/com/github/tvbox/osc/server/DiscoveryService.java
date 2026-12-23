package com.github.tvbox.osc.server;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

/** 主线程管理订阅。即使系统初始化一直不返回，也只占一个后台任务。 */
final class DiscoveryService<T> {
    interface Factory<T> { T create(); }
    interface Listener<T> { void ready(T service); }

    private final Executor worker;
    private final Executor main;
    private final List<Listener<T>> waiting = new ArrayList<>();
    private boolean loading;
    private T service;

    DiscoveryService(Executor worker, Executor main) {
        this.worker = worker;
        this.main = main;
    }

    void request(Factory<T> factory, Listener<T> listener) {
        if (service != null) {
            listener.ready(service);
            return;
        }
        waiting.add(listener);
        if (loading) return;
        loading = true;
        worker.execute(() -> {
            T result = factory.create();
            main.execute(() -> complete(result));
        });
    }

    void cancel(Listener<T> listener) {
        waiting.remove(listener);
    }

    private void complete(T result) {
        loading = false;
        service = result;
        List<Listener<T>> callbacks = new ArrayList<>(waiting);
        waiting.clear();
        for (Listener<T> callback : callbacks) callback.ready(result);
    }
}
