package com.github.tvbox.osc.analytics;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.util.Log;
import android.widget.Toast;

import com.baidu.mobstat.StatService;
import com.github.tvbox.osc.BuildConfig;
import com.github.tvbox.osc.R;
import com.github.tvbox.osc.util.ScreenUtils;

import java.lang.ref.WeakReference;

import xyz.doikki.videoplayer.player.VideoView;

public final class UsageAnalytics {
    private static final String PREFERENCES = "usage_analytics";
    private static final String CONSENT = "baidu_analytics_consent";
    private static boolean started;
    private static WeakReference<AlertDialog> consentPrompt = new WeakReference<>(null);

    private UsageAnalytics() {
    }

    public static boolean isConfigured() {
        return !BuildConfig.BAIDU_ANALYTICS_APP_KEY.isEmpty();
    }

    private static boolean hasConsent(Context context) {
        return isConfigured() && context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .getBoolean(CONSENT, false);
    }

    // Called from activity or player callbacks on the main thread.
    public static void start(Context context) {
        if (started || !hasConsent(context)) return;
        Context app = context.getApplicationContext();
        try {
            StatService.init(app, BuildConfig.BAIDU_ANALYTICS_APP_KEY, "gitee");
            StatService.setAuthorizedState(app, true);
            StatService.start(app);
            started = true;
            StatService.onEvent(app, "app_start", device(context));
        } catch (RuntimeException | LinkageError error) {
            Log.w("UsageAnalytics", "Could not start usage analytics", error);
        }
    }

    public static void search(Context context) {
        event(context, "search");
    }

    private static void event(Context context, String name) {
        if (context == null || !hasConsent(context)) return;
        start(context);
        if (!started) return;
        try {
            StatService.onEvent(context.getApplicationContext(), name, device(context));
        } catch (RuntimeException | LinkageError error) {
            Log.w("UsageAnalytics", "Could not record usage event", error);
        }
    }

    private static String device(Context context) {
        return ScreenUtils.isTv(context) ? "tv" : "mobile";
    }

    public static boolean requestConsent(Activity activity, Runnable action) {
        if (!isConfigured() || activity == null || !canContinue(activity)
                || activity.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).contains(CONSENT)) {
            return false;
        }
        AlertDialog existing = consentPrompt.get();
        if (existing != null && existing.isShowing()) {
            if (existing.getOwnerActivity() == activity) return true;
            existing.dismiss();
        }
        AlertDialog prompt = consentDialog(activity)
                .setNegativeButton(R.string.analytics_continue, (dialog, which) -> completeChoice(activity, false, action))
                .setPositiveButton(R.string.analytics_enable, (dialog, which) -> completeChoice(activity, true, action))
                .setOnCancelListener(dialog -> completeChoice(activity, false, action))
                .create();
        prompt.setOwnerActivity(activity);
        prompt.setCanceledOnTouchOutside(false);
        consentPrompt = new WeakReference<>(prompt);
        showWithPolicyLink(activity, prompt);
        return true;
    }

    private static boolean canContinue(Activity activity) {
        return !activity.isFinishing()
                && (Build.VERSION.SDK_INT < Build.VERSION_CODES.JELLY_BEAN_MR1 || !activity.isDestroyed());
    }

    private static void completeChoice(Activity activity, boolean allowed, Runnable action) {
        if (!canContinue(activity)) return;
        setConsent(activity, allowed);
        action.run();
    }

    public static void showSettings(Activity activity) {
        if (!isConfigured()) return;
        AlertDialog dialog = consentDialog(activity)
                .setNegativeButton(R.string.analytics_disable, (prompt, which) -> setConsent(activity, false))
                .setPositiveButton(R.string.analytics_enable, (prompt, which) -> setConsent(activity, true))
                .create();
        showWithPolicyLink(activity, dialog);
    }

    private static AlertDialog.Builder consentDialog(Activity activity) {
        return new AlertDialog.Builder(activity)
                .setTitle(R.string.analytics_title)
                .setMessage(R.string.analytics_description)
                .setNeutralButton(R.string.analytics_policy, null);
    }

    private static void showWithPolicyLink(Activity activity, AlertDialog dialog) {
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view -> {
            try {
                activity.startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://tongji.baidu.com/web/help/article?id=330&type=0")));
            } catch (RuntimeException error) {
                Toast.makeText(activity, R.string.about_browser_unavailable, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private static void setConsent(Context context, boolean allowed) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .edit().putBoolean(CONSENT, allowed).apply();
        if (allowed) {
            start(context);
        } else if (started) {
            started = false;
            try {
                StatService.setAuthorizedState(context.getApplicationContext(), false);
            } catch (RuntimeException | LinkageError error) {
                Log.w("UsageAnalytics", "Could not update SDK authorization", error);
            }
        }
    }

    public static final class Playback {
        private boolean awaitingResult;

        public void onStateChanged(Context context, int state) {
            if (state == VideoView.STATE_PREPARING) {
                awaitingResult = context != null && hasConsent(context);
            } else if (state == VideoView.STATE_IDLE || state == VideoView.STATE_PLAYBACK_COMPLETED) {
                awaitingResult = false;
            } else if (awaitingResult && (state == VideoView.STATE_PLAYING || state == VideoView.STATE_ERROR)) {
                awaitingResult = false;
                event(context, state == VideoView.STATE_PLAYING ? "playback_success" : "playback_failure");
            }
        }
    }
}
