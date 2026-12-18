package com.github.tvbox.osc.server;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.Window;
import android.view.View;
import android.view.ViewGroup;
import android.view.FocusFinder;

import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;

import com.github.tvbox.osc.parental.ParentalLock;
import com.github.tvbox.osc.ui.activity.DetailActivity;
import com.github.tvbox.osc.ui.activity.HomeActivity;
import com.github.tvbox.osc.ui.activity.SettingActivity;
import com.github.tvbox.osc.ui.dialog.BaseDialog;
import com.github.tvbox.osc.ui.fragment.PlayFragment;
import com.github.tvbox.osc.util.AppManager;
import com.github.tvbox.osc.util.ScreenUtils;
import com.google.gson.JsonObject;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

final class RemoteControl {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static JsonObject execute(String session, String cmd, String value, String media) {
        FutureTask<JsonObject> task = new FutureTask<>(() -> {
            if (!RemotePairing.authorized(session)) return ControlSocket.error("请重新配对", true);
            AppManager manager = AppManager.getInstance();
            Activity activity = manager.isActivity() ? manager.currentActivity() : null;
            if (!(activity instanceof LifecycleOwner) || activity.isFinishing() || activity.isDestroyed()
                    || !((LifecycleOwner) activity).getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) {
                return ControlSocket.error("请将电视应用切到前台", false);
            }
            if (!ScreenUtils.usesTvControls(activity)) return ControlSocket.error("请在接收端启用电视模式", true);
            if (ParentalLock.get(activity).enabled()) return ControlSocket.error("电视已开启家长锁", true);
            try {
                JsonObject result = new JsonObject();
                boolean key = "key".equals(cmd);
                if (key) dispatch(activity, value);
                PlayFragment player = activity instanceof DetailActivity
                        ? ((DetailActivity) activity).getPlayFragment() : null;
                RemotePlayback.apply(player, key || RemoteVolume.accepts(cmd) ? "state" : cmd, value, media, result);
                RemoteVolume.apply((AudioManager) activity.getSystemService(Context.AUDIO_SERVICE), cmd, value, result);
                return result;
            } catch (IllegalArgumentException invalid) {
                return ControlSocket.error(invalid.getMessage() == null ? "操作无效" : invalid.getMessage(), false);
            } catch (SecurityException denied) {
                return ControlSocket.error("电视系统限制了此操作", false);
            }
        });
        MAIN.post(task);
        try {
            return task.get(2, TimeUnit.SECONDS);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException error) {
            return ControlSocket.error("电视暂时无法响应，请核对播放状态", false);
        } finally {
            task.cancel(false);
        }
        return ControlSocket.error("遥控连接已停止", true);
    }

    private static void dispatch(Activity activity, String value) {
        if ("home".equals(value)) {
            if (!(activity instanceof HomeActivity)) {
                activity.startActivity(new Intent(activity, HomeActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            }
            return;
        }
        int key;
        switch (value) {
            case "up": key = KeyEvent.KEYCODE_DPAD_UP; break;
            case "down": key = KeyEvent.KEYCODE_DPAD_DOWN; break;
            case "left": key = KeyEvent.KEYCODE_DPAD_LEFT; break;
            case "right": key = KeyEvent.KEYCODE_DPAD_RIGHT; break;
            case "ok": key = KeyEvent.KEYCODE_DPAD_CENTER; break;
            case "back": key = KeyEvent.KEYCODE_BACK; break;
            case "menu": key = KeyEvent.KEYCODE_MENU; break;
            default: throw new IllegalArgumentException("不支持的按键");
        }
        BaseDialog dialog = BaseDialog.focusedDialog();
        if (activity instanceof SettingActivity && key != KeyEvent.KEYCODE_BACK) {
            throw new IllegalArgumentException("设置页请使用实体遥控器，或按返回键退出");
        }
        if (dialog == null && !activity.hasWindowFocus()) {
            throw new IllegalArgumentException("请先在电视上处理当前弹窗");
        }
        Window.Callback target = dialog != null ? dialog : activity;
        long time = SystemClock.uptimeMillis();
        boolean consumed = target.dispatchKeyEvent(new KeyEvent(time, time, KeyEvent.ACTION_DOWN, key, 0));
        // 直接分发到窗口时，未被播放器消耗的方向键还需执行系统通常在 ViewRoot 中做的焦点搜索。
        if (!consumed) moveFocus(dialog != null ? dialog.getWindow() : activity.getWindow(), key);
        target.dispatchKeyEvent(new KeyEvent(time, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, key, 0));
    }

    private static void moveFocus(Window window, int key) {
        int direction;
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_UP: direction = View.FOCUS_UP; break;
            case KeyEvent.KEYCODE_DPAD_DOWN: direction = View.FOCUS_DOWN; break;
            case KeyEvent.KEYCODE_DPAD_LEFT: direction = View.FOCUS_LEFT; break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: direction = View.FOCUS_RIGHT; break;
            default: return;
        }
        View root = window.getDecorView();
        if (!(root instanceof ViewGroup) || !root.hasWindowFocus()) return;
        View current = root.findFocus();
        View next = current == null ? FocusFinder.getInstance().findNextFocus((ViewGroup) root, null, direction)
                : current.focusSearch(direction);
        if (next != null && next != current) {
            // 窗口直接分发按键不会自动退出触摸模式，普通电视按钮此时无法获取焦点。
            if (root.isInTouchMode()) next.requestFocusFromTouch();
            else next.requestFocus(direction);
        }
    }
}
