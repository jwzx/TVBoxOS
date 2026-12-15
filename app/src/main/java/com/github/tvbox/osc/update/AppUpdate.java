package com.github.tvbox.osc.update;

import android.app.Activity;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.Lifecycle;

import com.github.tvbox.osc.BuildConfig;
import com.github.tvbox.osc.R;
import com.github.tvbox.osc.util.SSL.SSLSocketFactoryCompat;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.security.KeyStore;
import java.util.Collections;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

import okhttp3.ConnectionSpec;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSource;

public final class AppUpdate {
    private static final String API_URL = "https://gitee.com/api/v5/repos/jwzx1117/TVBoxOS/releases/latest";
    private static final long MAX_RESPONSE_BYTES = 128 * 1024;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Executor WORKER = Executors.newSingleThreadExecutor();

    // The pending UI request is owned by the main thread.
    private static WeakReference<FragmentActivity> startupRequester;
    private static WeakReference<FragmentActivity> manualRequester;
    private static boolean startupChecked;
    private static Release pendingStartupRelease;

    private AppUpdate() {
    }

    public static void checkOnStartup(FragmentActivity activity) {
        showPendingStartupUpdate(activity);
        if (!startupChecked || startupRequester != null) {
            startupChecked = true;
            check(activity, false);
        }
    }

    public static void showPendingStartupUpdate(FragmentActivity activity) {
        if (pendingStartupRelease == null || !canShowResult(activity)
                || !activity.hasWindowFocus() || activity.getSupportFragmentManager().isStateSaved()) return;
        Release release = pendingStartupRelease;
        if (AppUpdateDialog.show(activity.getSupportFragmentManager(), release.tag, release.notes, release.url)) {
            pendingStartupRelease = null;
        }
    }

    private static boolean canShowResult(FragmentActivity activity) {
        return activity != null && !activity.isFinishing() && !activity.isDestroyed()
                && activity.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED);
    }

    public static void checkManually(FragmentActivity activity) {
        toast(activity, R.string.app_update_checking);
        check(activity, true);
    }

    private static void check(FragmentActivity activity, boolean manual) {
        boolean checking = startupRequester != null || manualRequester != null;
        if (manual) {
            manualRequester = new WeakReference<>(activity);
        } else {
            startupRequester = new WeakReference<>(activity);
        }
        if (checking) return;
        WORKER.execute(() -> {
            try {
                Release release = fetchRelease();
                MAIN.post(() -> showResult(release, false));
            } catch (Exception error) {
                MAIN.post(() -> showResult(null, true));
            }
        });
    }

    private static void showResult(Release release, boolean failed) {
        FragmentActivity startupActivity = startupRequester == null ? null : startupRequester.get();
        FragmentActivity manualActivity = manualRequester == null ? null : manualRequester.get();
        if (startupRequester != null) pendingStartupRelease = release;
        startupRequester = null;
        manualRequester = null;

        if (canShowResult(manualActivity)) {
            if (failed || release == null) {
                toast(manualActivity, failed ? R.string.app_update_check_failed : R.string.app_update_current);
            } else if (AppUpdateDialog.show(manualActivity.getSupportFragmentManager(),
                    release.tag, release.notes, release.url)) {
                pendingStartupRelease = null;
            }
        }
        showPendingStartupUpdate(startupActivity);
    }

    public static OkHttpClient.Builder httpsClient() throws java.security.GeneralSecurityException {
        OkHttpClient.Builder builder = new OkHttpClient.Builder()
                .connectionSpecs(Collections.singletonList(ConnectionSpec.MODERN_TLS))
                .followRedirects(false)
                .followSslRedirects(false);

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            factory.init((KeyStore) null);
            for (TrustManager manager : factory.getTrustManagers()) {
                if (manager instanceof X509TrustManager) {
                    X509TrustManager trustManager = (X509TrustManager) manager;
                    builder.sslSocketFactory(new SSLSocketFactoryCompat(trustManager), trustManager);
                    break;
                }
            }
        }

        return builder;
    }

    private static Release fetchRelease() throws Exception {
        Request request = new Request.Builder().url(API_URL).header("Accept", "application/json").build();
        OkHttpClient client = httpsClient().callTimeout(12, TimeUnit.SECONDS).build();
        try (Response response = client.newCall(request).execute()) {
            ResponseBody body = response.body();
            if (!response.isSuccessful() || body == null) throw new IOException("Gitee release is unavailable");
            BufferedSource source = body.source();
            if (source.request(MAX_RESPONSE_BYTES + 1)) throw new IOException("Gitee release response is too large");

            JsonObject json = JsonParser.parseString(source.readUtf8()).getAsJsonObject();
            String tag = json.get("tag_name").getAsString();
            if (json.get("prerelease").getAsBoolean() || !ReleaseVersion.isNewer(tag, BuildConfig.VERSION_NAME)) {
                return null;
            }

            JsonArray assets = json.getAsJsonArray("assets");
            if (assets != null) {
                for (JsonElement element : assets) {
                    JsonObject asset = element.getAsJsonObject();
                    String name = stringOrEmpty(asset, "name");
                    String url = stringOrEmpty(asset, "browser_download_url");
                    if (ReleaseVersion.isDownloadUrl(tag, name, url)) {
                        return new Release(tag, stringOrEmpty(json, "body").trim(), url);
                    }
                }
            }
            throw new IOException("No matching signed APK for " + tag);
        }
    }

    private static String stringOrEmpty(JsonObject object, String key) {
        JsonElement element = object.get(key);
        return element == null || element.isJsonNull() ? "" : element.getAsString();
    }

    private static void toast(Activity activity, int message) {
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
    }

    private static final class Release {
        final String tag;
        final String notes;
        final String url;

        Release(String tag, String notes, String url) {
            this.tag = tag;
            this.notes = notes;
            this.url = url;
        }
    }
}
