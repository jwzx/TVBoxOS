package com.github.tvbox.osc.update;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.util.Log;

import androidx.core.content.FileProvider;
import androidx.core.content.pm.PackageInfoCompat;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.ByteString;

public final class ApkUpdate {
    static final String LOG_TAG = "TVBoxUpdate";
    private static final String APK_NAME = "tvbox-update.apk";
    private static final ByteString ZIP_HEADER = ByteString.decodeHex("504b0304");
    private static final long MAX_BYTES = 128L * 1024 * 1024;
    private static final int MAX_REDIRECTS = 5;

    private volatile boolean canceled;
    private volatile Call activeCall;

    interface Progress {
        int UNKNOWN = -1;
        int VERIFYING = -2;

        void onProgress(int percent);
    }

    File download(Context context, String tag, String url, Progress progress) throws Exception {
        OkHttpClient client = AppUpdate.httpsClient()
                .readTimeout(30, TimeUnit.SECONDS)
                .callTimeout(10, TimeUnit.MINUTES)
                .build();
        File directory = new File(context.getCacheDir(), "app-update");
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("Cannot create update cache");
        }
        File partial = new File(directory, "download.part.apk");
        File installerPartial = null;
        try {
            downloadTo(client, HttpUrl.parse(url), partial, progress);
            checkCanceled();
            progress.onProgress(Progress.VERIFYING);
            verifyPackage(context, tag, partial);
            checkCanceled();

            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
                // Before Android 7 the system installer accepts a file URI.
                installerPartial = new File(context.getFilesDir(), "update-install.part");
                try (InputStream input = new FileInputStream(partial);
                     FileOutputStream output = new FileOutputStream(installerPartial)) {
                    copy(input, output, partial.length(), percent -> { });
                }
                if (!installerPartial.setReadable(true, false)) {
                    throw new IOException("Cannot grant legacy installer read access");
                }
                return moveTo(installerPartial, new File(context.getFilesDir(), APK_NAME));
            }
            return moveTo(partial, new File(directory, APK_NAME));
        } finally {
            // Only temporary files owned by this updater may be removed.
            partial.delete();
            if (installerPartial != null) installerPartial.delete();
        }
    }

    private void downloadTo(OkHttpClient client, HttpUrl url, File file, Progress progress) throws IOException {
        for (int redirects = 0; redirects <= MAX_REDIRECTS; redirects++) {
            if (url == null || !ReleaseVersion.isDownloadOrigin(url.scheme(), url.host(), url.port())
                    || !url.username().isEmpty() || !url.password().isEmpty()) {
                throw new IOException("Untrusted update URL");
            }
            Request request = new Request.Builder().url(url).header("Accept-Encoding", "identity").build();
            Call call = client.newCall(request);
            activeCall = call;
            try {
                checkCanceled();
                try (Response response = call.execute()) {
                    if (response.isRedirect()) {
                        String location = response.header("Location");
                        url = location == null ? null : url.resolve(location);
                        continue;
                    }
                    ResponseBody body = response.body();
                    if (response.code() != 200 || body == null || body.contentLength() > MAX_BYTES) {
                        throw new IOException("APK download is unavailable");
                    }
                    if (!body.source().rangeEquals(0, ZIP_HEADER)) {
                        throw new InvalidApkException(ApkVerifier.Result.INVALID_CONTENT);
                    }
                    try (InputStream input = body.byteStream(); FileOutputStream output = new FileOutputStream(file)) {
                        copy(input, output, body.contentLength(), progress);
                    }
                    return;
                }
            } finally {
                activeCall = null;
            }
        }
        throw new IOException("Too many APK download redirects");
    }

    private void copy(InputStream input, FileOutputStream output, long expected, Progress progress) throws IOException {
        byte[] buffer = new byte[32 * 1024];
        long total = 0;
        int lastPercent = Progress.UNKNOWN;
        int count;
        while ((count = input.read(buffer)) != -1) {
            checkCanceled();
            total += count;
            if (total > MAX_BYTES || (expected >= 0 && total > expected)) {
                throw new InvalidApkException(ApkVerifier.Result.INCOMPLETE);
            }
            output.write(buffer, 0, count);
            if (expected > 0) {
                int percent = (int) (total * 100 / expected);
                if (percent != lastPercent) {
                    lastPercent = percent;
                    progress.onProgress(percent);
                }
            }
        }
        if (total == 0 || (expected >= 0 && total != expected)) {
            throw new InvalidApkException(ApkVerifier.Result.INCOMPLETE);
        }
    }

    private static void verifyPackage(Context context, String tag, File file) throws InvalidApkException {
        ApkVerifier.Result result = ApkVerifier.verify(tag, context.getPackageName(),
                (installed, fallback) -> readPackage(context, file, installed, fallback));
        Log.i(LOG_TAG, "verify=" + result.name() + " api=" + Build.VERSION.SDK_INT + " bytes=" + file.length());
        if (result != ApkVerifier.Result.OK) throw new InvalidApkException(result);
    }

    @SuppressWarnings("deprecation")
    private static ApkVerifier.Info readPackage(Context context, File file, boolean installed, boolean fallback) {
        PackageManager manager = context.getPackageManager();
        boolean modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && !fallback;
        int flags = modern ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        String source = installed ? "installed" : "archive";
        if (fallback) Log.w(LOG_TAG, "retry=" + source + " api=" + Build.VERSION.SDK_INT);
        try {
            PackageInfo info;
            if (!installed) {
                info = manager.getPackageArchiveInfo(file.getAbsolutePath(), flags);
            } else if (fallback && Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                // 老系统没有 SigningInfo，包管理器未返回已装签名时直接解析自身 APK。
                info = manager.getPackageArchiveInfo(context.getApplicationInfo().sourceDir, flags);
            } else {
                info = manager.getPackageInfo(context.getPackageName(), flags);
            }
            if (info == null) return null;
            Signature[] signatures = modern
                    ? (info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners())
                    : info.signatures;
            String[] certificates = new String[signatures == null ? 0 : signatures.length];
            for (int i = 0; i < certificates.length; i++) {
                if (signatures[i] != null) certificates[i] = signatures[i].toCharsString();
            }
            return new ApkVerifier.Info(info.packageName, info.versionName,
                    PackageInfoCompat.getLongVersionCode(info), certificates);
        } catch (PackageManager.NameNotFoundException | RuntimeException | LinkageError failure) {
            Log.w(LOG_TAG, "read=" + source + " error=" + failure.getClass().getSimpleName());
            return null;
        }
    }

    private static File moveTo(File partial, File destination) throws IOException {
        if (!partial.renameTo(destination)) throw new IOException("Cannot prepare APK for installation");
        return destination;
    }

    public static Intent installerIntent(Context context, File apk, boolean selfUpdate) {
        Uri uri = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
                ? FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", apk)
                : Uri.fromFile(apk);
        Intent intent = new Intent(Intent.ACTION_INSTALL_PACKAGE, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        // KitKat 替换自身 APK 时可能过早恢复旧设置页。让系统安装器使用自己的任务，
        // 保留原页面以便取消后返回，不主动结束进程或提前收回安装包读取权限。
        if (selfUpdate && Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        PackageManager manager = context.getPackageManager();
        for (ResolveInfo handler : manager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)) {
            if ((handler.activityInfo.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0) {
                return intent.setClassName(handler.activityInfo.packageName, handler.activityInfo.name);
            }
        }
        throw new ActivityNotFoundException("No system package installer");
    }

    void cancel() {
        canceled = true;
        Call call = activeCall;
        if (call != null) call.cancel();
    }

    private void checkCanceled() throws IOException {
        if (canceled) throw new IOException("APK download canceled");
    }

    static final class InvalidApkException extends IOException {
        final ApkVerifier.Result reason;

        InvalidApkException(ApkVerifier.Result reason) {
            this.reason = reason;
        }
    }
}
