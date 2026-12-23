package com.github.tvbox.osc.ui.dialog;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.WindowManager;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.lifecycle.LifecycleOwner;

import com.github.tvbox.osc.R;
import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.server.RemoteVod;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Locale;

public final class RemoteControlDialog extends BaseDialog implements RemoteClient.Listener {
    private final RemoteClient client;
    private final Lifecycle lifecycle;
    private final SeekBar seek, volume;
    private final TextView title, toggle, level, time, end, mute, error;
    private final View retry;
    private EpisodeDialog episodes;
    private HistorySyncDialog historyDialog;
    private String media = "";
    private boolean playing, connected, terminal;
    private final Slider playbackSlider = new Slider(true);
    private final Slider volumeSlider = new Slider(false);

    private final LifecycleEventObserver observer = (source, event) -> {
        if (event == Lifecycle.Event.ON_RESUME) connect();
        else if (event == Lifecycle.Event.ON_PAUSE) disconnect();
        else if (event == Lifecycle.Event.ON_DESTROY) dismiss();
    };

    public RemoteControlDialog(Context context, String host) {
        super(context, R.style.CustomDialogStyleDim);
        while (!(context instanceof Activity) && context instanceof ContextWrapper) {
            Context base = ((ContextWrapper) context).getBaseContext();
            if (base == context) break;
            context = base;
        }
        if (context instanceof Activity) setOwnerActivity((Activity) context);
        lifecycle = context instanceof LifecycleOwner ? ((LifecycleOwner) context).getLifecycle() : null;
        client = new RemoteClient(host, this);
        setContentView(R.layout.dialog_remote_control);
        ((TextView) findViewById(R.id.rcHost)).setText(host);
        title = findViewById(R.id.rcTitle);
        error = findViewById(R.id.rcError);
        retry = findViewById(R.id.rcRetry);
        toggle = findViewById(R.id.rcToggle);
        level = findViewById(R.id.rcLevel);
        mute = findViewById(R.id.rcMute);
        time = findViewById(R.id.rcTime);
        end = findViewById(R.id.rcEnd);
        seek = findViewById(R.id.rcSeek);
        volume = findViewById(R.id.rcVolume);
        seek.setOnSeekBarChangeListener(playbackSlider);
        volume.setOnSeekBarChangeListener(volumeSlider);
        findViewById(R.id.rcSwitch).setOnClickListener(v -> {
            Activity owner = getOwnerActivity();
            dismiss();
            if (owner != null && !owner.isFinishing()) CastDeviceDialog.showRemote(owner);
        });
        findViewById(R.id.rcClose).setOnClickListener(v -> dismiss());
        retry.setOnClickListener(v -> {
            disconnect();
            connect();
        });

        findViewById(R.id.rcResumeHere).setOnClickListener(v -> client.send("handoff", "", media));
        findViewById(R.id.rcHistorySync).setOnClickListener(v -> {
            if (connected && getOwnerActivity() != null) {
                historyDialog = new HistorySyncDialog(getOwnerActivity(), client.host());
                historyDialog.show();
            }
        });
        bind(R.id.rcUp, "key", "up");
        bind(R.id.rcDown, "key", "down");
        bind(R.id.rcLeft, "key", "left");
        bind(R.id.rcRight, "key", "right");
        bind(R.id.rcOk, "key", "ok");
        bind(R.id.rcBack, "key", "back");
        bind(R.id.rcHome, "key", "home");
        bind(R.id.rcMenu, "key", "menu");
        bind(R.id.rcQuieter, "quieter", "");
        bind(R.id.rcLouder, "louder", "");
        bind(R.id.rcMute, "mute", "");
        toggle.setOnClickListener(v -> client.send(playing ? "pause" : "play", "", media));
        findViewById(R.id.rcRewind).setOnClickListener(v -> client.send("skip", "-15000", media));
        findViewById(R.id.rcForward).setOnClickListener(v -> client.send("skip", "15000", media));
        findViewById(R.id.rcPrev).setOnClickListener(v -> client.send("previous", "", media));
        findViewById(R.id.rcNext).setOnClickListener(v -> client.send("next", "", media));
        findViewById(R.id.rcList).setOnClickListener(v -> client.send("episodes", "", media));
    }

    private void bind(int id, String command, String value) {
        findViewById(id).setOnClickListener(v -> client.send(command, value, ""));
    }

    @Override protected void onStart() {
        super.onStart();
        DisplayMetrics metrics = getContext().getResources().getDisplayMetrics();
        int width = Math.min(Math.round(412 * metrics.density), Math.round(metrics.widthPixels * 0.94f));
        getWindow().setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
        if (lifecycle != null) lifecycle.addObserver(observer);
        else connect();
    }

    @Override protected void onStop() {
        if (lifecycle != null) lifecycle.removeObserver(observer);
        disconnect();
        super.onStop();
    }

    private void connect() {
        if (terminal) return;
        if (com.github.tvbox.osc.parental.ParentalLock.get(getContext()).enabled()) {
            onError(getContext().getString(R.string.parental_cast_disabled), true);
            return;
        }
        retry.setVisibility(View.GONE);
        error.setVisibility(View.GONE);
        title.setText("正在连接电视…");
        controls(new JSONObject());
        client.start();
    }

    private void disconnect() {
        if (historyDialog != null) {
            historyDialog.dismiss();
            historyDialog = null;
        }
        client.stop();
        connected = false;
        playbackSlider.dragging = volumeSlider.dragging = false;
        if (episodes != null) episodes.dismiss();
    }

    @Override public void onError(String message, boolean terminal) {
        this.terminal = terminal;
        connected = false;
        playbackSlider.dragging = volumeSlider.dragging = false;
        if (episodes != null) episodes.dismiss();
        error.setText(message);
        error.setVisibility(View.VISIBLE);
        retry.setVisibility(terminal ? View.GONE : View.VISIBLE);
        title.setText("遥控暂不可用");
        controls(new JSONObject());
    }

    @Override public void onState(JSONObject data) {
        if (terminal) return;
        ((TextView) findViewById(R.id.rcHost)).setText(client.host());
        JSONObject resume = data.optJSONObject("resume");
        if (resume != null && getOwnerActivity() != null && RemoteVod.resumeHere(getOwnerActivity(), resume)) {
            dismiss();
            return;
        }
        connected = true;
        error.setVisibility(View.GONE);
        retry.setVisibility(View.GONE);
        String current = data.optString("media");
        if (!media.equals(current) && episodes != null) episodes.dismiss();
        if (!media.equals(current) || !data.optBoolean("ready") || data.optLong("duration") <= 0) {
            playbackSlider.dragging = false;
        }
        if (data.optBoolean("fixed") || data.optInt("maxVolume") <= 0) volumeSlider.dragging = false;
        media = current;
        playing = data.optBoolean("playing");
        title.setText(media.isEmpty() ? "电视暂未播放点播影片"
                : data.optString("title") + " · " + data.optString("episode"));
        toggle.setText(playing ? "暂停" : "播放");
        if (!playbackSlider.dragging) {
            int duration = (int) Math.min(Integer.MAX_VALUE, Math.max(0, data.optLong("duration")));
            int position = (int) Math.min(duration, Math.max(0, data.optLong("position")));
            seek.setMax(duration);
            seek.setProgress(position);
            time.setText(clock(position));
            end.setText(clock(duration));
        }
        boolean muted = data.optBoolean("muted");
        mute.setText(muted ? "取消静音" : "静音");
        if (!volumeSlider.dragging) {
            volume.setMax(data.optInt("maxVolume"));
            volume.setProgress(data.optInt("volume"));
            level.setText(data.optBoolean("fixed") ? "电视音量由外部设备控制"
                    : muted ? "电视音量 · 已静音" : volumeText(volume));
        }
        controls(data);
        JSONArray list = data.optJSONArray("episodes");
        if (list != null && list.length() > 0) showEpisodes(data, list);
    }

    private void controls(JSONObject data) {
        boolean ready = connected && data.optBoolean("ready");
        boolean adjustable = connected && !data.optBoolean("fixed") && data.optInt("maxVolume") > 0;
        int index = data.optInt("index", -1), count = data.optInt("count");
        enable(connected, R.id.rcBack, R.id.rcHome, R.id.rcMenu, R.id.rcOk, R.id.rcUp,
                R.id.rcDown, R.id.rcLeft, R.id.rcRight);
        enable(ready, R.id.rcToggle);
        enable(ready && !media.isEmpty() && getOwnerActivity() != null, R.id.rcResumeHere);
        enable(connected && getOwnerActivity() != null, R.id.rcHistorySync);
        enable(ready && data.optLong("duration") > 0, R.id.rcSeek, R.id.rcRewind, R.id.rcForward);
        enable(adjustable, R.id.rcVolume, R.id.rcQuieter, R.id.rcLouder, R.id.rcMute);
        enable(index > 0, R.id.rcPrev);
        enable(index >= 0 && index + 1 < count, R.id.rcNext);
        enable(count > 0, R.id.rcList);
    }

    private void enable(boolean enabled, int... ids) {
        for (int id : ids) {
            View button = findViewById(id);
            button.setEnabled(enabled);
            button.setAlpha(enabled ? 1f : 0.4f);
        }
    }

    private void showEpisodes(JSONObject data, JSONArray list) {
        if (episodes != null && episodes.isShowing()) return;
        String token = media;
        ArrayList<VodInfo.VodSeries> items = new ArrayList<>();
        for (int i = 0; i < list.length(); i++) items.add(new VodInfo.VodSeries(list.optString(i), ""));
        episodes = new EpisodeDialog(getOwnerActivity() != null ? getOwnerActivity() : getContext(),
                data.optString("title"), items, data.optInt("index"), position -> {
            if (connected && token.equals(media)) client.send("episode", String.valueOf(position), token);
        });
        episodes.setOnDismissListener(dialog -> { if (dialog == episodes) episodes = null; });
        episodes.show();
    }

    private static String clock(int millis) {
        int seconds = millis / 1000;
        return (seconds < 3600 ? "" : seconds / 3600 + ":")
                + String.format(Locale.US, "%02d:%02d", seconds / 60 % 60, seconds % 60);
    }

    private static String volumeText(SeekBar bar) {
        return "电视音量 · " + bar.getProgress() + " / " + bar.getMax();
    }

    private final class Slider implements SeekBar.OnSeekBarChangeListener {
        private final boolean playback;
        private boolean dragging;
        private String token;

        Slider(boolean playback) { this.playback = playback; }

        @Override public void onStartTrackingTouch(SeekBar bar) {
            dragging = true;
            token = media;
        }

        @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
            if (!fromUser) return;
            if (playback) time.setText(clock(progress));
            else level.setText(volumeText(bar));
            // 键盘或无障碍调整不会触发触摸结束事件。
            if (!dragging && !bar.isPressed()) submit(bar, media);
        }

        @Override public void onStopTrackingTouch(SeekBar bar) {
            if (dragging) submit(bar, token);
            dragging = false;
        }

        private void submit(SeekBar bar, String before) {
            if (!connected || !bar.isEnabled() || (playback && !media.equals(before))) return;
            client.send(playback ? "seek" : "volume", String.valueOf(bar.getProgress()), playback ? before : "");
        }
    }
}
