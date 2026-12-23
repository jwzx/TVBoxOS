package com.github.tvbox.osc.ui.dialog;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.widget.TextView;

import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.graphics.drawable.DrawableCompat;

import com.github.tvbox.osc.R;
import com.github.tvbox.osc.parental.ParentalLock;
import com.github.tvbox.osc.player.thirdparty.RemoteTVBox;

import org.json.JSONObject;

/** 仅在首页持有窗口焦点时检查当前电视，打开弹窗或退到后台即交还连接。 */
public final class HomeRemote implements RemoteClient.Listener {
    private final TextView button;
    private final Drawable icon;
    private RemoteClient monitor;
    private String state;

    public HomeRemote(TextView button) {
        this.button = button;
        icon = DrawableCompat.wrap(AppCompatResources.getDrawable(button.getContext(),
                R.drawable.ic_home_remote)).mutate();
        button.setOnClickListener(v -> {
            Context context = v.getContext();
            String host = RemoteTVBox.getAvalible();
            if (RemoteTVBox.paired(host) && !ParentalLock.get(context).enabled()) {
                new RemoteControlDialog(context, host).show();
            } else {
                CastDeviceDialog.showRemote(context);
            }
        });
        button.setOnLongClickListener(v -> {
            CastDeviceDialog.showRemote(v.getContext());
            return true;
        });
        display("未连接");
    }

    public void watch(boolean focused) {
        if (monitor != null) {
            monitor.stop();
            monitor = null;
        }
        if (!focused) return;
        String host = RemoteTVBox.getAvalible();
        if (ParentalLock.get(button.getContext()).enabled() || (!RemoteTVBox.paired(host)
                && (TvLink.saved(host) == null || RemoteTVBox.expired(host)))) {
            display(RemoteTVBox.expired(host) ? "需配对" : "未连接");
            return;
        }
        display("连接中");
        monitor = new RemoteClient(host, this, 10000);
        monitor.start();
    }

    @Override public void onState(JSONObject data) {
        display("已连接");
    }

    @Override public void onError(String message, boolean terminal) {
        display(terminal ? "需配对" : "重连中");
    }

    private void display(String status) {
        if (status.equals(state)) return;
        state = status;
        boolean idle = "未连接".equals(status);
        int color = button.getResources().getColor(idle ? R.color.dialog_text_hint :
                "已连接".equals(status) ? R.color.color_02F8E1 : R.color.dialog_text_primary);
        DrawableCompat.setTint(icon, color);
        button.setTextColor(color);
        button.setContentDescription("遥控器，" + status + "，长按切换电视");
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, null, null, null);
        button.setText(idle ? "遥控器" : status);
    }
}
