package com.github.tvbox.osc.server;

import android.content.Context;
import android.content.res.Configuration;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.github.tvbox.osc.util.ScreenUtils;

import java.net.Inet4Address;
import java.util.ArrayDeque;

/** 仅电视发布服务。旧版 Android 同时只能解析一个 NSD 服务。 */
public final class TvDiscovery {
    private static final String TYPE = "_tvboxcast._tcp.";
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final DiscoveryService<NsdManager> SERVICE = new DiscoveryService<>(
            task -> new Thread(task, "TVBox-NSD").start(), main::post);
    private DiscoveryService.Listener<NsdManager> pending;
    private volatile boolean closed;
    private final Runnable timeout = () -> {
        cancelPending();
        Log.w("TvDiscovery", "设备发现服务初始化超时，仍可手动连接");
    };
    private final ArrayDeque<NsdServiceInfo> queue = new ArrayDeque<>();
    private NsdManager manager;
    private NsdManager.RegistrationListener registration;
    private NsdManager.DiscoveryListener discovery;
    private boolean resolving;

    public interface Listener { void found(String host); }

    void advertise(Context context, int port) {
        if (!ScreenUtils.usesTvControls(context)) return;
        connect(context, () -> register(port));
    }

    private static NsdManager lookup(Context app) {
        try {
            // KitKat 在持有 Context 服务缓存锁时等待 NSD 握手，隔离该锁以免阻塞其他服务。
            Context owner = Build.VERSION.SDK_INT <= Build.VERSION_CODES.KITKAT_WATCH
                    ? app.createConfigurationContext(new Configuration()) : app;
            return (NsdManager) owner.getSystemService(Context.NSD_SERVICE);
        } catch (RuntimeException | LinkageError failure) {
            Log.w("TvDiscovery", "获取设备发现服务失败：" + failure.getClass().getSimpleName());
            return null;
        }
    }

    private void connect(Context context, Runnable start) {
        Context app = context.getApplicationContext();
        main.post(() -> {
            if (closed) return;
            pending = service -> {
                main.removeCallbacks(timeout);
                pending = null;
                if (closed) return;
                if (service == null) {
                    Log.w("TvDiscovery", "自动发现不可用，仍可手动连接");
                    return;
                }
                manager = service;
                try {
                    start.run();
                } catch (RuntimeException | LinkageError failure) {
                    Log.w("TvDiscovery", "启动设备发现失败：" + failure.getClass().getSimpleName());
                    close();
                }
            };
            main.postDelayed(timeout, 10000);
            SERVICE.request(() -> lookup(app), pending);
        });
    }

    private void cancelPending() {
        main.removeCallbacks(timeout);
        if (pending != null) SERVICE.cancel(pending);
        pending = null;
    }

    private void register(int port) {
        NsdServiceInfo service = new NsdServiceInfo();
        service.setServiceName("TVBox-" + android.os.Build.MODEL);
        service.setServiceType(TYPE);
        service.setPort(port);
        registration = new NsdManager.RegistrationListener() {
            public void onServiceRegistered(NsdServiceInfo info) {}
            public void onServiceUnregistered(NsdServiceInfo info) {}
            public void onRegistrationFailed(NsdServiceInfo info, int error) {}
            public void onUnregistrationFailed(NsdServiceInfo info, int error) {}
        };
        manager.registerService(service, NsdManager.PROTOCOL_DNS_SD, registration);
    }

    public void browse(Context context, Listener listener) {
        connect(context, () -> discover(listener));
    }

    private void discover(Listener listener) {
        discovery = new NsdManager.DiscoveryListener() {
            public void onDiscoveryStarted(String type) {}
            public void onDiscoveryStopped(String type) {}
            public void onStartDiscoveryFailed(String type, int error) {}
            public void onStopDiscoveryFailed(String type, int error) {}
            public void onServiceLost(NsdServiceInfo info) {}
            public void onServiceFound(NsdServiceInfo info) {
                main.post(() -> {
                    if (closed || discovery != this || info == null || queue.size() >= 32) return;
                    queue.add(info);
                    resolve(listener);
                });
            }
        };
        manager.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, discovery);
    }

    private void resolve(Listener listener) {
        if (resolving || queue.isEmpty() || discovery == null) return;
        resolving = true;
        try {
            manager.resolveService(queue.remove(), new NsdManager.ResolveListener() {
                public void onResolveFailed(NsdServiceInfo info, int error) { finish(null); }
                public void onServiceResolved(NsdServiceInfo info) { finish(info); }
                private void finish(NsdServiceInfo info) {
                    main.post(() -> {
                        if (closed || discovery == null) return;
                        if (info != null && info.getHost() instanceof Inet4Address && info.getHost().isSiteLocalAddress()) {
                            listener.found(info.getHost().getHostAddress() + ":" + info.getPort());
                        }
                        resolving = false;
                        resolve(listener);
                    });
                }
            });
        } catch (RuntimeException | LinkageError unavailable) {
            resolving = false;
            resolve(listener);
        }
    }

    public void close() {
        closed = true;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(this::release);
        } else {
            release();
        }
    }

    private void release() {
        cancelPending();
        try {
            if (registration != null) manager.unregisterService(registration);
            if (discovery != null) manager.stopServiceDiscovery(discovery);
        } catch (RuntimeException | LinkageError alreadyStopped) {
            // 部分系统在注册失败后已释放监听器。
        }
        registration = null;
        discovery = null;
        queue.clear();
    }
}
