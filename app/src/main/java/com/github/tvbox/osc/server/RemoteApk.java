package com.github.tvbox.osc.server;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.lifecycle.LifecycleOwner;

import com.github.tvbox.osc.update.ApkUpdate;
import com.github.tvbox.osc.update.AppUpdate;
import com.github.tvbox.osc.util.AppManager;
import com.google.gson.JsonObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.URLDecoder;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import fi.iki.elonen.NanoHTTPD.IHTTPSession;
import fi.iki.elonen.NanoHTTPD.Response;
import okhttp3.Dns;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;

import static com.github.tvbox.osc.server.RemoteCollections.*;

final class RemoteApk {
    private static final String CACHE_DIR = "remote-install";
    private static final String CACHED_APK = "[a-f0-9-]{36}\\.apk";
    private static final long LIMIT = 300L * 1024 * 1024;
    private static final AtomicBoolean BUSY = new AtomicBoolean();
    private static volatile RemoteApk transferring, ready;
    private static volatile boolean legacyInstallerOpen;
    private final String owner;
    private final String id = UUID.randomUUID().toString();
    private File file;
    private volatile long received, total;
    private volatile JsonObject info;

    private RemoteApk(Context context, String owner) throws IOException {
        this.owner = owner;
        File directory = new File(context.getCacheDir(), CACHE_DIR);
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException();
        file = new File(directory, "incoming.apk");
        // 仅复用本模块生成的过期缓存。安装器拿到的是每次唯一的 URI。
        File[] cached = directory.listFiles();
        if (cached == null) throw new IOException();
        for (File old : cached) {
            if (old.getName().matches(CACHED_APK) && (ready == null || !old.equals(ready.file))) {
                if (!old.renameTo(file)) throw new IOException();
            }
        }
        clearStaging(file);
    }

    private static void clearStaging(File staging) throws IOException {
        if (staging.exists() && Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            restrictFile(staging);
        }
        try (FileOutputStream stream = new FileOutputStream(staging)) {
            stream.getChannel().truncate(0);
        }
    }

    static Response handle(Context context, String path, IHTTPSession request) {
        Map<String, String> headers = request.getHeaders();
        String key = headers.get("x-tvbox-session");
        if (!"1".equals(headers.get("x-tvbox-request")) || !RemotePairing.authorized(key)) return denied();
        if (path.equals("/apk/status")) {
            RemoteApk job = transferring;
            RemoteApk last = ready;
            JsonObject data = new JsonObject();
            if (job != null && job.owner.equals(key)) {
                data.addProperty("received", job.received);
                data.addProperty("total", job.total);
            }
            if (last != null && last.owner.equals(key) && last.file.isFile()) data.add("apk", last.info);
            return response(Response.Status.OK, data);
        }
        if (!BUSY.compareAndSet(false, true)) return fail("电视正在处理安装包，请稍后重试");
        RemoteApk job = null;
        try {
            if (legacyInstallerOpen) return fail("请先在电视上关闭当前安装界面");
            if (path.equals("/apk/install")) {
                if (ready == null || !ready.owner.equals(key) || ready.info == null
                        || !ready.id.equals(headers.get("x-apk-id")) || !ready.file.isFile())
                    return fail("安装包已失效，请重新推送");
                return ready.install();
            }
            boolean upload = path.equals("/apk/upload");
            if (!upload && !path.equals("/apk/download")) return fail("未知操作");
            job = new RemoteApk(context, key);
            transferring = job;
            if (upload) {
                String size = headers.get("content-length");
                if (size == null || !size.matches("[0-9]{1,10}") || headers.containsKey("transfer-encoding"))
                    return fail("无法识别上传大小");
                job.copy(request.getInputStream(), Long.parseLong(size));
            } else {
                String url = headers.get("x-apk-url");
                if (url == null || url.length() > 8192) return fail("请输入 HTTPS 下载直链");
                job.download(URLDecoder.decode(url, "UTF-8"));
            }
            if (!RemotePairing.authorized(key)) return denied();
            job.inspect(context.getPackageManager());
            if (!RemotePairing.authorized(key)) return denied();
            File target = new File(job.file.getParentFile(), job.id + ".apk");
            if (!job.file.renameTo(target)) throw new IOException();
            File staging = job.file;
            RemoteApk previous = ready;
            job.file = target;
            ready = job;
            if (previous != null && previous.file.renameTo(staging)) {
                // 已发布新包，回收失败时留到下次传输再处理。
                try { clearStaging(staging); } catch (IOException ignored) {}
            }
            return response(Response.Status.OK, job.info);
        } catch (IllegalArgumentException e) {
            if (!RemotePairing.authorized(key)) return denied();
            return fail("仅支持有效的单个 APK 或公网 HTTPS 直链");
        } catch (javax.net.ssl.SSLException | java.security.GeneralSecurityException e) {
            if (!RemotePairing.authorized(key)) return denied();
            return fail("电视无法建立安全连接，请检查系统时间，或在手机上下载 APK 后上传");
        } catch (IOException e) {
            if (!RemotePairing.authorized(key)) return denied();
            return fail("传输失败，请检查下载直链、网络和电视剩余空间");
        } catch (Exception e) {
            return fail("无法处理安装包，请重新推送");
        } finally {
            transferring = null;
            if (job != null && job != ready) job.file.delete();
            BUSY.set(false);
        }
    }

    private static Response fail(String message) {
        return error(Response.Status.BAD_REQUEST, message);
    }

    private static List<InetAddress> publicAddresses(String host) throws UnknownHostException {
        List<InetAddress> addresses = Dns.SYSTEM.lookup(host);
        for (InetAddress a : addresses) {
            byte[] ip = a.getAddress();
            if (a.isAnyLocalAddress() || a.isSiteLocalAddress() || a.isLoopbackAddress()
                    || a.isLinkLocalAddress() || a.isMulticastAddress()
                    || (ip.length == 16 && (ip[0] & 254) == 252)
                    || (ip.length == 4 && ip[0] == 100 && (ip[1] & 192) == 64))
                throw new UnknownHostException();
        }
        return addresses;
    }

    private void download(String value) throws IOException, java.security.GeneralSecurityException {
        HttpUrl url = HttpUrl.parse(value);
        // 与应用更新共用旧版 Android 的 TLS 适配和系统证书校验。
        OkHttpClient client = AppUpdate.httpsClient().proxy(Proxy.NO_PROXY)
                .dns(RemoteApk::publicAddresses).followRedirects(false)
                .callTimeout(5, TimeUnit.MINUTES).readTimeout(30, TimeUnit.SECONDS).build();
        for (int i = 0; i <= 5; i++) {
            if (url == null || !url.isHttps() || !url.username().isEmpty() || !url.password().isEmpty())
                throw new IllegalArgumentException();
            if (!RemotePairing.authorized(owner)) throw new IOException();
            try (okhttp3.Response result = client.newCall(new Request.Builder().url(url).build()).execute()) {
                String location = result.header("Location");
                if (result.isRedirect() && location != null) {
                    url = url.resolve(location);
                    continue;
                }
                if (result.code() != 200 || result.body() == null) throw new IOException();
                copy(result.body().byteStream(), result.body().contentLength());
                return;
            }
        }
        throw new IOException();
    }

    private void copy(InputStream input, long size) throws IOException {
        if (size == 0 || size > LIMIT) throw new IllegalArgumentException();
        total = size;
        byte[] buffer = new byte[65536];
        try (FileOutputStream stream = new FileOutputStream(file)) {
            while (size < 0 || received < size) {
                if (!RemotePairing.authorized(owner)) throw new IOException();
                int count = input.read(buffer, 0, size < 0 ? buffer.length : (int) Math.min(buffer.length, size - received));
                if (count < 0) break;
                if (received + count > LIMIT) throw new IllegalArgumentException();
                stream.write(buffer, 0, count);
                received += count;
            }
        }
        if (received == 0 || (size >= 0 && received != size)) throw new IOException();
    }

    private void inspect(PackageManager pm) {
        PackageInfo apk = pm.getPackageArchiveInfo(file.getPath(), PackageManager.GET_SIGNATURES);
        if (apk == null || apk.applicationInfo == null || apk.signatures == null || apk.signatures.length == 0)
            throw new IllegalArgumentException();
        ApplicationInfo app = apk.applicationInfo;
        app.sourceDir = app.publicSourceDir = file.getPath();
        JsonObject data = new JsonObject();
        data.addProperty("id", id);
        data.addProperty("name", app.loadLabel(pm).toString());
        data.addProperty("packageName", apk.packageName);
        data.addProperty("version", apk.versionName == null ? String.valueOf(apk.versionCode) : apk.versionName);
        data.addProperty("size", received);
        info = data;
    }

    private Response install() throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        Response[] result = new Response[1];
        long deadline = android.os.SystemClock.elapsedRealtime() + 4500;
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                AppManager manager = AppManager.getInstance();
                Activity activity = manager.isActivity() ? manager.currentActivity() : null;
                if (!RemotePairing.authorized(owner) || ready != this) {
                    result[0] = denied();
                } else if (!(activity instanceof LifecycleOwner) || activity.isFinishing()
                        || !((LifecycleOwner) activity).getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)
                        || android.os.SystemClock.elapsedRealtime() >= deadline) {
                    result[0] = fail("请将电视上的 TVBox 切回前台，再点重新发起安装");
                } else {
                    openInstaller(activity, ((LifecycleOwner) activity).getLifecycle());
                    result[0] = response(Response.Status.OK, new JsonObject());
                }
            } catch (RuntimeException e) {
                result[0] = fail("无法打开安装界面，请检查电视的安装权限和系统安装器");
            } finally {
                done.countDown();
            }
        });
        return done.await(5, TimeUnit.SECONDS) ? result[0] : fail("电视响应超时，请核对电视界面");
    }

    private static void restrictFile(File apk) {
        if (!apk.setReadable(false, false) || !apk.setReadable(true, true)) {
            throw new SecurityException("Cannot restore private APK permissions");
        }
    }

    private void openInstaller(Activity activity, Lifecycle lifecycle) {
        boolean selfUpdate = activity.getPackageName().equals(info.get("packageName").getAsString());
        Intent intent = ApkUpdate.installerIntent(activity, file, selfUpdate);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            activity.startActivity(intent);
            return;
        }
        // 旧安装器只接收 file://。允许穿过专用目录，不允许列出文件或修改 APK。
        File directory = file.getParentFile();
        LifecycleEventObserver observer = new LifecycleEventObserver() {
            private boolean paused;

            @Override
            public void onStateChanged(LifecycleOwner source, Lifecycle.Event event) {
                if (event == Lifecycle.Event.ON_PAUSE) paused = true;
                if (event == Lifecycle.Event.ON_DESTROY || (paused && event == Lifecycle.Event.ON_RESUME)) {
                    lifecycle.removeObserver(this);
                    closeLegacyAccess(directory);
                }
            }
        };
        legacyInstallerOpen = true;
        try {
            if (!directory.setExecutable(true, false) || !file.setReadable(true, false)) {
                throw new SecurityException("Cannot grant legacy installer read access");
            }
            lifecycle.addObserver(observer);
            activity.startActivity(intent);
        } catch (RuntimeException failure) {
            lifecycle.removeObserver(observer);
            closeLegacyAccess(directory);
            throw failure;
        }
    }

    // 安装期间被强停时不会收到生命周期回调。在启动服务前收回上次遗留的访问权限。
    static void restoreLegacyPrivacy(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) return;
        File directory = new File(context.getCacheDir(), CACHE_DIR);
        if (!directory.isDirectory()) return;
        restrictDirectory(directory);
        File[] cached = directory.listFiles();
        if (cached == null) return;
        for (File apk : cached) {
            if (apk.getName().matches(CACHED_APK)) restrictCachedApk(apk);
        }
    }

    private static void restrictDirectory(File directory) {
        if (!directory.setExecutable(false, false) || !directory.setExecutable(true, true)) {
            android.util.Log.w("RemoteApk", "无法恢复安装缓存目录权限");
        }
    }

    private static void restrictCachedApk(File file) {
        try {
            restrictFile(file);
        } catch (SecurityException e) {
            if (file.exists()) android.util.Log.w("RemoteApk", "无法恢复安装包权限");
        }
    }

    private void closeLegacyAccess(File directory) {
        try {
            restrictDirectory(directory);
            restrictCachedApk(file);
        } finally {
            legacyInstallerOpen = false;
        }
    }
}
