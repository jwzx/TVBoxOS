package com.github.tvbox.osc.util;

import static android.content.Context.UI_MODE_SERVICE;

import android.app.Activity;
import android.app.UiModeManager;
import android.content.Context;
import android.content.res.Configuration;
import android.content.pm.PackageManager;
import android.telephony.TelephonyManager;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import com.orhanobut.hawk.Hawk;

public class ScreenUtils {

    public static double getSqrt(Activity activity) {
        WindowManager wm = activity.getWindowManager();
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getMetrics(dm);
        double x = Math.pow(dm.widthPixels / dm.xdpi, 2);
        double y = Math.pow(dm.heightPixels / dm.ydpi, 2);
        double screenInches = Math.sqrt(x + y);// 屏幕尺寸
        return screenInches;
    }

    private static boolean checkScreenLayoutIsTv(Context context) {
        return (context.getResources().getConfiguration().screenLayout & Configuration.SCREENLAYOUT_SIZE_MASK) > Configuration.SCREENLAYOUT_SIZE_LARGE;
    }

    private static boolean checkIsPhone(Context context) {
        try {
            TelephonyManager phone = (TelephonyManager) context.getSystemService(Context.TELEPHONY_SERVICE);
            if (phone != null) return phone.getPhoneType() != TelephonyManager.PHONE_TYPE_NONE;
        } catch (RuntimeException | LinkageError unavailable) {
            android.util.Log.w("ScreenUtils", "电话服务不可用，改用设备特性判断");
        }
        return context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEPHONY);
    }

    public static InterfaceMode getInterfaceMode() {
        return InterfaceMode.fromPreference(Hawk.get(HawkConfig.INTERFACE_MODE, ""));
    }

    public static boolean usesMobileLayout(Context context) {
        InterfaceMode mode = getInterfaceMode();
        return mode.usesMobileLayout(mode == InterfaceMode.AUTO && isTouchHandheld(context));
    }

    public static boolean usesTvControls(Context context) {
        InterfaceMode mode = getInterfaceMode();
        return mode.usesTvControls(mode == InterfaceMode.AUTO && isTv(context));
    }

    private static boolean isTouchHandheld(Context context) {
        PackageManager packages = context.getPackageManager();
        Configuration config = context.getResources().getConfiguration();
        boolean television = (config.uiMode & Configuration.UI_MODE_TYPE_MASK)
                == Configuration.UI_MODE_TYPE_TELEVISION
                || (android.os.Build.VERSION.SDK_INT >= 21 && packages.hasSystemFeature(PackageManager.FEATURE_LEANBACK))
                || packages.hasSystemFeature(PackageManager.FEATURE_TELEVISION);
        return MobileLayoutPolicy.usesPortrait(packages.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN),
                television, packages.hasSystemFeature(PackageManager.FEATURE_TELEPHONY), config.smallestScreenWidthDp);
    }

    public static boolean isTv(Context context) {
        int mode = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_TYPE_MASK;
        try {
            UiModeManager manager = (UiModeManager) context.getSystemService(UI_MODE_SERVICE);
            if (manager != null) mode = manager.getCurrentModeType();
        } catch (RuntimeException | LinkageError unavailable) {
            android.util.Log.w("ScreenUtils", "界面模式服务不可用，改用系统配置判断");
        }
        return mode == Configuration.UI_MODE_TYPE_TELEVISION || (checkScreenLayoutIsTv(context) && !checkIsPhone(context));
    }


}
