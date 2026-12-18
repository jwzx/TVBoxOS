package com.github.tvbox.osc.server;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Handler;
import android.os.Looper;

import com.github.tvbox.osc.util.ScreenUtils;

import java.net.Inet4Address;
import java.util.ArrayDeque;

/** 仅电视发布服务。旧版 Android 同时只能解析一个 NSD 服务。 */
public final class TvDiscovery {
    private static final String TYPE = "_tvboxcast._tcp.";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayDeque<NsdServiceInfo> queue = new ArrayDeque<>();
    private NsdManager manager;
    private NsdManager.RegistrationListener registration;
    private NsdManager.DiscoveryListener discovery;
    private boolean resolving;

    public interface Listener { void found(String host); }

    void advertise(Context context, int port) {
        if (!ScreenUtils.usesTvControls(context)) return;
        manager = (NsdManager) context.getSystemService(Context.NSD_SERVICE);
        if (manager == null) return;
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
        try { manager.registerService(service, NsdManager.PROTOCOL_DNS_SD, registration); }
        catch (RuntimeException unavailable) { registration = null; }
    }

    public void browse(Context context, Listener listener) {
        manager = (NsdManager) context.getSystemService(Context.NSD_SERVICE);
        if (manager == null) return;
        discovery = new NsdManager.DiscoveryListener() {
            public void onDiscoveryStarted(String type) {}
            public void onDiscoveryStopped(String type) {}
            public void onStartDiscoveryFailed(String type, int error) {}
            public void onStopDiscoveryFailed(String type, int error) {}
            public void onServiceLost(NsdServiceInfo info) {}
            public void onServiceFound(NsdServiceInfo info) {
                main.post(() -> {
                    if (discovery != this || queue.size() >= 32) return;
                    queue.add(info);
                    resolve(listener);
                });
            }
        };
        try { manager.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, discovery); }
        catch (RuntimeException unavailable) { discovery = null; }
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
                        if (discovery == null) return;
                        if (info != null && info.getHost() instanceof Inet4Address && info.getHost().isSiteLocalAddress()) {
                            listener.found(info.getHost().getHostAddress() + ":" + info.getPort());
                        }
                        resolving = false;
                        resolve(listener);
                    });
                }
            });
        } catch (RuntimeException unavailable) {
            resolving = false;
            resolve(listener);
        }
    }

    public void close() {
        try {
            if (registration != null) manager.unregisterService(registration);
            if (discovery != null) manager.stopServiceDiscovery(discovery);
        } catch (RuntimeException alreadyStopped) {
            // 部分系统在注册失败后已释放监听器。
        }
        registration = null;
        discovery = null;
        queue.clear();
    }
}
