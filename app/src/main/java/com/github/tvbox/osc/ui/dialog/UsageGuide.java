package com.github.tvbox.osc.ui.dialog;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import com.github.tvbox.osc.R;
import com.github.tvbox.osc.ui.activity.SettingActivity;

public final class UsageGuide {
    private static final String PREFERENCES = "usage_guide";
    private static final String ACKNOWLEDGED = "acknowledged";

    private UsageGuide() {
    }

    public static boolean shouldShowOnFirstLaunch(Context context) {
        if (context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .getBoolean(ACKNOWLEDGED, false)) return false;
        try {
            PackageInfo app = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return app.firstInstallTime == app.lastUpdateTime;
        } catch (PackageManager.NameNotFoundException error) {
            return false;
        }
    }

    public static AlertDialog show(Activity activity, Runnable onFirstLaunchDismissed) {
        AlertDialog guide = new AlertDialog.Builder(activity)
                .setTitle(R.string.usage_guide_title)
                .setMessage(R.string.usage_guide_content)
                .setNegativeButton(R.string.usage_guide_done, null)
                .setPositiveButton(R.string.usage_guide_configure, (dialog, which) -> {
                    if (onFirstLaunchDismissed != null) {
                        acknowledge(activity);
                        ((AlertDialog) dialog).setOnDismissListener(null);
                    }
                    SettingActivity.openSourceConfig(activity);
                })
                .create();
        guide.setCanceledOnTouchOutside(false);
        if (onFirstLaunchDismissed != null) {
            guide.setOnDismissListener(dialog -> {
                if (activity.isFinishing()) return;
                acknowledge(activity);
                onFirstLaunchDismissed.run();
            });
        }
        guide.show();
        return guide;
    }

    private static void acknowledge(Context context) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .edit().putBoolean(ACKNOWLEDGED, true).apply();
    }
}
