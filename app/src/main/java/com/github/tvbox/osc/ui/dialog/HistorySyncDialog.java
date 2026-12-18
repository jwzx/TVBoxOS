package com.github.tvbox.osc.ui.dialog;

import android.app.Activity;
import android.os.AsyncTask;
import android.view.View;
import android.widget.TextView;

import com.github.tvbox.osc.R;
import com.github.tvbox.osc.parental.ParentalLock;
import com.github.tvbox.osc.player.thirdparty.RemoteTVBox;
import com.github.tvbox.osc.server.HistorySync;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Response;

/** 只在用户确认后双向合并，断线重连不自动重发历史。 */
final class HistorySyncDialog extends BaseDialog {
    private final Activity owner;
    private final String host;
    private final TextView message, confirm;
    private volatile boolean closed;
    private Call pending;

    HistorySyncDialog(Activity owner, String host) {
        super(owner);
        this.owner = owner;
        this.host = host;
        setOwnerActivity(owner);
        setContentView(R.layout.dialog_connect_tv);
        findViewById(R.id.castAddress).setVisibility(View.GONE);
        ((TextView) findViewById(R.id.castHeading)).setText("双向同步播放历史");
        message = findViewById(R.id.castStatus);
        confirm = findViewById(R.id.castPrimary);
        findViewById(R.id.castBack).setOnClickListener(v -> dismiss());
        message.setText("正在读取手机历史…");
    }

    @Override protected void onStart() {
        super.onStart();
        AsyncTask.THREAD_POOL_EXECUTOR.execute(() -> {
            try {
                JsonArray rows = HistorySync.exportRecent();
                String payload = rows.toString();
                owner.runOnUiThread(() -> {
                    if (closed) return;
                    message.setText("目标电视  " + host + "\n手机可发送 " + rows.size() + " 条点播历史，同时接收电视历史。"
                            + "同片源同影片保留较新记录，跳过正在播放的影片。历史页按各自设置保留最近记录。"
                            + "\n将明文传输片名、标识、剧集、时间和进度，仅在可信网络同步。");
                    confirm.setVisibility(View.VISIBLE);
                    confirm.setText("确认同步");
                    confirm.setOnClickListener(v -> exchange(payload));
                });
            } catch (RuntimeException error) { finish("无法读取手机历史"); }
        });
    }

    private void exchange(String payload) {
        if (pending != null) return;
        confirm.setVisibility(View.GONE);
        if (!RemoteTVBox.paired(host) || ParentalLock.get(owner).enabled()) {
            finish("请确认设备授权和家长锁设置");
            return;
        }
        Map<String, String> fields = new HashMap<>();
        fields.put("op", "history");
        fields.put("payload", payload);
        message.setText("正在合并两端历史…");
        pending = RemoteTVBox.send(host, fields, new Callback() {
            @Override public void onFailure(Call call, IOException error) {
                finish("连接中断，两端可能尚未同步完成。重新连接后可再次同步。");
            }

            @Override public void onResponse(Call call, Response response) {
                try (Response ignored = response) {
                    if (closed) return;
                    if (response.code() == 403 || !RemoteTVBox.paired(host)) {
                        finish("电视授权已失效，请重新配对");
                        return;
                    }
                    JsonObject result = new JsonParser().parse(response.peekBody(256 * 1024).string()).getAsJsonObject();
                    if (!response.isSuccessful()) {
                        finish(result.has("error") ? result.get("error").getAsString() : "请检查电视应用版本");
                        return;
                    }
                    int tv = result.get("changed").getAsInt();
                    if (closed) return;
                    if (ParentalLock.get(owner).enabled()) {
                        finish("手机已开启家长锁，未导入电视历史");
                        return;
                    }
                    int phone = HistorySync.merge(result.getAsJsonArray("rows"));
                    finish("同步完成，手机更新 " + phone + " 条，电视更新 " + tv + " 条。");
                } catch (IOException | RuntimeException error) {
                    finish("手机未完成合并，请检查两端版本和系统时间后重试。");
                }
            }
        });
    }

    private void finish(String text) {
        owner.runOnUiThread(() -> {
            if (!closed) message.setText(text);
        });
    }

    @Override protected void onStop() {
        closed = true;
        if (pending != null) pending.cancel();
        super.onStop();
    }
}
