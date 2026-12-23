package com.github.tvbox.osc.ui.dialog;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.InputType;
import com.github.tvbox.osc.ui.activity.DetailActivity;
import com.github.tvbox.osc.ui.fragment.PlayFragment;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.EditText;
import com.github.tvbox.osc.bean.Movie;
import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.server.LineSync;
import com.github.tvbox.osc.server.TvDiscovery;
import com.github.tvbox.osc.server.DeviceTrust;
import com.github.tvbox.osc.server.RemotePairing;
import com.github.tvbox.osc.player.thirdparty.PairProtocol.State;
import org.json.JSONArray;
import org.json.JSONObject;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.github.tvbox.osc.R;
import com.github.tvbox.osc.parental.ParentalLock;
import com.github.tvbox.osc.dlna.CastDevice;
import com.github.tvbox.osc.dlna.CastVideo;
import com.github.tvbox.osc.dlna.DLNACastManager;
import com.github.tvbox.osc.player.thirdparty.RemoteTVBox;
import com.owen.tvrecyclerview.widget.TvRecyclerView;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.io.IOException;
import java.net.URLEncoder;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import okhttp3.Call;
import okhttp3.Response;

public class CastDeviceDialog extends BaseDialog {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, CastDevice> devices = new LinkedHashMap<>();
    private final CastVideo video;
    private final DeviceAdapter adapter = new DeviceAdapter();
    private OnCastListener onCastListener;
    private TextView title;
    private ProgressBar progressBar;
    private TextView tvScanning;
    private TextView tvEmpty;
    private boolean searchFinished;
    private TvDiscovery discovery;
    private final Context hostContext;
    private final SharedPreferences savedTvs;
    private final java.util.Set<String> discovered = new java.util.HashSet<>();
    private boolean remoteOnly;

    public static void showRemote(Context context) {
        if (ParentalLock.get(context).enabled()) {
            Toast.makeText(context, R.string.parental_cast_disabled, Toast.LENGTH_SHORT).show();
            return;
        }
        CastDeviceDialog dialog = new CastDeviceDialog(context, null);
        dialog.remoteOnly = true;
        dialog.show();
    }

    private void openRemote(String host) {
        RemoteTVBox.setAvalible(host);
        new RemoteControlDialog(hostContext, host).show();
    }

    private final Map<String, String> vod = new HashMap<>();

    public static void showResult(Context context, Movie.Video item) {
        CastDeviceDialog dialog = new CastDeviceDialog(context, null);
        dialog.setVod(item.sourceKey, item.id);
        if (dialog.vod.isEmpty()) {
            Toast.makeText(context, "请进入具体影片的播放页投送地址", Toast.LENGTH_SHORT).show();
            return;
        }
        dialog.show();
    }

    public static void showDetail(Context context, VodInfo info, Runnable pause) {
        if (info == null) return;
        CastDeviceDialog dialog = new CastDeviceDialog(context, null);
        dialog.setEpisode(info.sourceKey, info);
        dialog.setOnCastListener(new OnCastListener() {
            @Override public void onCastSuccess() { pause.run(); }
            @Override public void onCastFailed() {}
        });
        if (dialog.vod.isEmpty()) {
            Toast.makeText(context, "请进入具体影片的播放页投送地址", Toast.LENGTH_SHORT).show();
            return;
        }
        dialog.show();
    }

    private void setVod(String key, String id) {
        if (key == null || id == null || key.isEmpty() || id.isEmpty()
                || "push_agent".equals(key) || "push_fallback".equals(key)
                || id.startsWith("msearch:") || id.startsWith("push://")) return;
        vod.put("do", "vod");
        vod.put("sourceKey", key);
        vod.put("id", id);
    }

    public void setEpisode(String sourceKey, VodInfo info) {
        if (info == null || info.seriesMap == null) return;
        setVod(sourceKey, info.id);
        List<VodInfo.VodSeries> list = info.seriesMap.get(info.playFlag);
        if (vod.isEmpty() || list == null || info.playIndex < 0 || info.playIndex >= list.size()) return;
        vod.put("flag", info.playFlag);
        String name = list.get(info.playIndex).name;
        if (name != null) vod.put("episode", name);
        vod.put("index", String.valueOf(info.reverseSort ? list.size() - 1 - info.playIndex : info.playIndex));
    }

    public CastDeviceDialog(@NonNull @NotNull Context context, CastVideo video) {
        super(context);
        hostContext = context;
        savedTvs = context.getSharedPreferences("tvbox.devices", Context.MODE_PRIVATE);
        this.video = video;
        setContentView(R.layout.dialog_cast);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        title = findViewById(R.id.title);
        progressBar = findViewById(R.id.progressBar);
        tvScanning = findViewById(R.id.tvScanning);
        tvEmpty = findViewById(R.id.tvEmpty);
        TextView btnRefresh = findViewById(R.id.btnRefresh);
        TextView btnCancel = findViewById(R.id.btnCancel);
        TvRecyclerView list = findViewById(R.id.list);
        list.setAdapter(adapter);
        findViewById(R.id.castManual).setOnClickListener(v -> new ConnectDialog("").show());
        if (video == null) ((TextView) findViewById(R.id.tvCastTip)).setText(
                "打开同一网络下的电视应用，在设置中打开「手机连接」查看配对码。未发现设备时可手动输入地址。");
        btnRefresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                refreshDevices();
            }
        });
        btnCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
            }
        });
        searchDevices();
    }

    @Override
    public void dismiss() {
        if (discovery != null) discovery.close();
        if (video != null) {
            DLNACastManager.get().setDeviceListener(null);
            DLNACastManager.get().release(getContext());
        }
        handler.removeCallbacksAndMessages(null);
        super.dismiss();
    }

    public void setOnCastListener(OnCastListener listener) {
        this.onCastListener = listener;
    }

    private void searchDevices() {
        searchFinished = false;
        updateState();
        searchTvBoxDevices();
        if (video != null) searchDlnaDevices();
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                searchFinished = true;
                updateState();
            }
        }, 15000);
    }

    private void refreshDevices() {
        handler.removeCallbacksAndMessages(null);
        if (discovery != null) discovery.close();
        if (video != null) {
            DLNACastManager.get().setDeviceListener(null);
            DLNACastManager.get().release(getContext());
        }
        devices.clear();
        adapter.setData(new ArrayList<CastDevice>());
        searchDevices();
    }

    private void searchTvBoxDevices() {
        String last = RemoteTVBox.getAvalible();
        discovered.clear();
        if (last != null && last.equals(TvAddress.parse(last))) addDevice(CastDevice.tvbox(last));
        if (RemotePairing.devices() != null) {
            for (DeviceTrust.Peer tv : RemotePairing.devices().televisions().values()) {
                addDevice(CastDevice.tvbox(tv.host));
            }
        }
        for (String host : savedTvs.getAll().keySet()) {
            if (host.equals(TvAddress.parse(host))) addDevice(CastDevice.tvbox(host));
        }
        discovery = new TvDiscovery();
        discovery.browse(getContext(), host -> {
            discovered.add(host);
            addDevice(CastDevice.tvbox(host));
        });
    }

    private void searchDlnaDevices() {
        DLNACastManager.get().setDeviceListener(new DLNACastManager.DeviceListener() {
            @Override
            public void onDeviceChanged() {
                for (CastDevice device : DLNACastManager.get().getDevices()) {
                    addDevice(device);
                }
            }
        });
        DLNACastManager.get().init(getContext());
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                DLNACastManager.get().search();
            }
        }, 1000);
    }

    private void addDevice(CastDevice device) {
        devices.put(device.getType() + ":" + device.getId(), device);
        adapter.setData(new ArrayList<>(devices.values()));
        updateState();
    }

    private void updateState() {
        if (title == null) return;
        title.setText(remoteOnly ? "遥控电视" : video == null && vod.isEmpty() ? "同步线路到电视" : "投屏到设备");
        boolean hasDevice = !devices.isEmpty();
        if (progressBar != null) progressBar.setVisibility(!hasDevice && !searchFinished ? View.VISIBLE : View.GONE);
        if (tvScanning != null) tvScanning.setVisibility(!hasDevice && !searchFinished ? View.VISIBLE : View.GONE);
        if (tvEmpty != null) tvEmpty.setVisibility(!hasDevice && searchFinished ? View.VISIBLE : View.GONE);
    }

    private void castToDevice(final CastDevice device) {
        if (ParentalLock.get(getContext()).enabled()) {
            handleCastResult(false, getContext().getString(R.string.parental_cast_disabled));
            return;
        }
        if (device.getType() == CastDevice.TYPE_TVBOX) {
            if (remoteOnly && RemoteTVBox.paired(device.getId()) && TvLink.saved(device.getId()) == null) {
                dismiss();
                openRemote(device.getId());
            } else {
                new ConnectDialog(device.getId()).show();
            }
            return;
        }
        DLNACastManager.get().cast(device, video, new DLNACastManager.CastCallback() {
            @Override
            public void onResult(boolean success, String msg) {
                handleCastResult(success, msg);
            }
        });
    }

    private void manage(String host) {
        DeviceTrust.Peer peer = TvLink.saved(host);
        BaseDialog dialog = new BaseDialog(hostContext);
        dialog.setContentView(R.layout.dialog_connect_tv);
        ((TextView) dialog.findViewById(R.id.castHeading)).setText("管理电视");
        TextView status = dialog.findViewById(R.id.castStatus);
        status.setText((host.length() == 64 ? "等待重新发现" : host) + " · " + stateLabel(host)
                + (peer != null ? "\n本机编号 " + RemotePairing.devices().id().substring(0, 6)
                + " · 断开后保留配对，忘记后需重新配对。"
                : "\n临时授权在退出应用后失效。"));
        EditText name = dialog.findViewById(R.id.castAddress);
        name.setInputType(InputType.TYPE_CLASS_TEXT);
        name.setFilters(new android.text.InputFilter[]{ new android.text.InputFilter.LengthFilter(20) });
        name.setHint("例如 客厅电视");
        name.setText(peer == null ? savedTvs.getString(host, "") : peer.name);
        TextView save = dialog.findViewById(R.id.castPrimary);
        save.setVisibility(View.VISIBLE);
        save.setText("保存别名");
        save.setOnClickListener(v -> {
            String alias = name.getText().toString().trim();
            if (alias.isEmpty()) { name.setError("请输入设备名称"); return; }
            if (peer == null) savedTvs.edit().putString(host, alias).apply();
            else if (!RemotePairing.devices().television(peer.id, new DeviceTrust.Peer(peer.key, alias, host))) {
                name.setError("保存失败，请重试");
                return;
            }
            adapter.notifyDataSetChanged();
            dialog.dismiss();
        });
        if (RemoteTVBox.paired(host) || host.equals(RemoteTVBox.getAvalible())) {
            TextView disconnect = dialog.findViewById(R.id.castSecondary);
            disconnect.setText("断开连接");
            disconnect.setVisibility(View.VISIBLE);
            disconnect.setOnClickListener(v -> {
                if (RemoteTVBox.paired(host)) disconnectTv(host, false);
                if (host.equals(RemoteTVBox.getAvalible())) RemoteTVBox.setAvalible("");
                adapter.notifyDataSetChanged();
                dialog.dismiss();
            });
        }
        TextView forget = dialog.findViewById(R.id.castExtra);
        forget.setText("忘记此电视");
        forget.setVisibility(View.VISIBLE);
        forget.setOnClickListener(v -> {
            if (peer == null) {
                forgetTv(dialog, host, null, false, false);
                return;
            }
            status.setText("正在联系电视取消授权…");
            save.setVisibility(View.GONE);
            dialog.findViewById(R.id.castSecondary).setVisibility(View.GONE);
            forget.setVisibility(View.GONE);
            TvLink attempt = new TvLink((state, current) -> {
                if (!dialog.isShowing()) return;
                forgetTv(dialog, state == State.CONNECTED ? current : host, peer,
                        state == State.REVOKED, state == State.CONNECTED);
            });
            dialog.setOnDismissListener(ignored -> attempt.cancel());
            attempt.connect(host, true);
        });
        dialog.findViewById(R.id.castBack).setOnClickListener(v -> dialog.dismiss());
        dialog.show();
    }

    private void forgetTv(BaseDialog dialog, String host, DeviceTrust.Peer peer, boolean revoked, boolean verified) {
        if (peer != null && !RemotePairing.devices().television(peer.id, null)) {
            ((TextView) dialog.findViewById(R.id.castStatus)).setText("移除失败，请重试");
            return;
        }
        if ((peer == null || verified) && RemoteTVBox.paired(host)) disconnectTv(host, peer != null);
        else if (peer != null && !revoked) Toast.makeText(hostContext,
                "本机已忘记，请在电视「手机连接」中取消授权", Toast.LENGTH_LONG).show();
        RemoteTVBox.remember(host, null);
        savedTvs.edit().remove(host).apply();
        if (host.equals(RemoteTVBox.getAvalible())) RemoteTVBox.setAvalible("");
        dialog.dismiss();
        refreshDevices();
    }

    private void disconnectTv(String host, boolean forget) {
        Context app = hostContext.getApplicationContext();
        RemoteTVBox.send(host, java.util.Collections.singletonMap("op", forget ? "forget" : "disconnect"), new okhttp3.Callback() {
            @Override public void onFailure(Call call, IOException error) { notifyResult(false); }
            @Override public void onResponse(Call call, Response response) {
                try { notifyResult(response.isSuccessful()); }
                finally { response.close(); }
            }
            private void notifyResult(boolean revoked) {
                handler.post(() -> Toast.makeText(app, revoked ? (forget ? "已忘记电视并取消授权" : "已断开连接")
                        : "已在本机断开，如需取消授权请在电视端操作", Toast.LENGTH_LONG).show());
            }
        });
        RemoteTVBox.remember(host, null);
    }

    private void sendPosition(Map<String, String> fields) {
        if (!(hostContext instanceof DetailActivity) || !fields.containsKey("index")) return;
        PlayFragment player = ((DetailActivity) hostContext).getPlayFragment();
        VodInfo current = player == null ? null : player.remoteVod();
        if (current == null || !player.remoteReady() || !fields.get("sourceKey").equals(current.sourceKey)
                || !fields.get("id").equals(current.id) || !fields.get("flag").equals(current.playFlag)) return;
        List<VodInfo.VodSeries> list = current.seriesMap.get(current.playFlag);
        if (list == null || current.playIndex < 0 || current.playIndex >= list.size()) return;
        int index = current.reverseSort ? list.size() - current.playIndex - 1 : current.playIndex;
        if (!fields.get("index").equals(String.valueOf(index))
                || !android.text.TextUtils.equals(fields.get("episode"), list.get(current.playIndex).name)) return;
        long position = player.getPlayer().getCurrentPosition();
        if (position > 0 && position <= Integer.MAX_VALUE) fields.put("position", String.valueOf(position));
    }

    private final class ConnectDialog extends BaseDialog {
        private TvLink connecting;
        private final EditText address, pin;
        private final TextView message, primary, secondary, extra;
        private String host;
        private Call pending;

        ConnectDialog(String selected) {
            super(CastDeviceDialog.this.getContext());
            setContentView(R.layout.dialog_connect_tv);
            address = findViewById(R.id.castAddress);
            pin = findViewById(R.id.castPin);
            message = findViewById(R.id.castStatus);
            primary = findViewById(R.id.castPrimary);
            secondary = findViewById(R.id.castSecondary);
            extra = findViewById(R.id.castExtra);
            findViewById(R.id.castBack).setOnClickListener(v -> dismiss());
            if (selected.isEmpty()) {
                message.setText("输入电视「手机连接」显示的局域网地址和端口");
                String previous = RemoteTVBox.getAvalible();
                if (previous != null) address.setText(previous);
                button(primary, "连接", () -> {
                    String target = TvAddress.parse(address.getText().toString());
                    if (target == null) message.setText("请输入局域网 IPv4 地址，例如 192.168.1.8:9978");
                    else select(target, false);
                });
            } else select(selected);
        }

        private void button(TextView view, String text, Runnable click) {
            view.setVisibility(View.VISIBLE);
            view.setText(text);
            view.setOnClickListener(v -> {
                if (pending != null || connecting != null) return;
                if (ParentalLock.get(getContext()).enabled()) {
                    message.setText(R.string.parental_cast_disabled);
                    return;
                }
                click.run();
            });
        }

        private void select(String target) {
            select(target, true);
        }

        private void showHost(String target) {
            host = target;
            ((TextView) findViewById(R.id.castHeading)).setText(host.length() == 64 ? "已配对电视" : "电视 · " + host);
        }

        private void select(String target, boolean find) {
            showHost(target);
            address.setVisibility(View.GONE);
            if (TvLink.saved(host) == null && RemoteTVBox.paired(host)) { actions(); return; }
            if (RemotePairing.devices() == null || RemotePairing.devices().televisions().isEmpty()) {
                pair();
                return;
            }
            primary.setVisibility(View.GONE);
            secondary.setVisibility(View.GONE);
            message.setText("正在验证电视身份…");
            connecting = new TvLink((state, current) -> {
                connecting = null;
                if (!isShowing()) return;
                if (state == State.CONNECTED) connected(current);
                else if (state == State.REVOKED || state == State.NEW || state == State.WRONG_DEVICE) {
                    if (current != null) showHost(current);
                    pair();
                } else {
                    message.setText("未找到原电视，请检查网络，或核对电视地址后重新配对");
                    button(primary, "重试", () -> select(target, find));
                    if (TvAddress.parse(host) != null) button(secondary, "重新配对", this::pair);
                }
            });
            connecting.connect(host, find);
        }

        private void connected(String current) {
            showHost(current);
            RemoteTVBox.setAvalible(current);
            addDevice(CastDevice.tvbox(current));
            actions();
        }

        private void pair() {
            if (RemotePairing.devices() != null && TvLink.saved(host) == null
                    && RemotePairing.devices().televisions().size() >= DeviceTrust.MAX_PEERS) {
                message.setText("已达到配对上限，请先在管理中忘记一台电视");
                primary.setVisibility(View.GONE);
                secondary.setVisibility(View.GONE);
                return;
            }
            secondary.setVisibility(View.GONE);
            extra.setVisibility(View.GONE);
            message.setText("请核对电视地址，输入「手机连接」的 6 位配对码。配对后自动重连，仅在可信网络使用。");
            pin.setVisibility(View.VISIBLE);
            pin.requestFocus();
            button(primary, "配对", () -> {
                String code = pin.getText().toString();
                if (code.length() != 6) { message.setText("请输入 6 位配对码"); return; }
                message.setText("正在配对，请稍候…");
                connecting = new TvLink((state, current) -> {
                    connecting = null;
                    if (!isShowing()) return;
                    pin.setText("");
                    if (state == State.CONNECTED) {
                        if (TvLink.saved(current) == null) Toast.makeText(hostContext,
                                "本次为临时连接，退出后需重新配对", Toast.LENGTH_LONG).show();
                        connected(current);
                    }
                    else message.setText(state == State.NEW ? "配对码无效或设备已满，请在电视端检查"
                            : "配对失败，请检查网络并刷新电视配对码");
                });
                connecting.pair(host, code);
            });
        }

        private void actions() {
            pin.setVisibility(View.GONE);
            pin.setText("");
            extra.setVisibility(View.GONE);
            secondary.setVisibility(View.GONE);
            if (remoteOnly) {
                dismiss();
                CastDeviceDialog.this.dismiss();
                openRemote(host);
                return;
            }
            message.setText("已配对，请选择操作");
            if (vod.isEmpty() && video == null) { confirmSync(); return; }
            if (!vod.isEmpty()) button(primary, "在电视上播放", () -> {
                Map<String, String> fields = new HashMap<>(vod);
                sendPosition(fields);
                send(fields);
            });
            if (video != null) button(vod.isEmpty() ? primary : secondary, "投送播放地址", this::push);
            button(extra, "同步手机线路", this::confirmSync);
            primary.requestFocus();
        }

        private void confirmSync() {
            String payload = LineSync.exportCurrent();
            if (payload == null) {
                message.setText("请先在手机保存可用的 HTTP 或 HTTPS 点播线路");
                primary.setVisibility(View.GONE);
                secondary.setVisibility(View.GONE);
                extra.setVisibility(View.GONE);
                return;
            }
            try {
                JSONArray rows = new JSONArray(payload);
                JSONArray current = rows.getJSONArray(0);
                String domain = android.net.Uri.parse(current.getString(1)).getHost();
                message.setText("将电视切换到已保存的点播线路（" + domain + "），保留原线路。"
                        + "请让电视停留在首页或设置页。地址将通过 HTTP 明文发送，仅在可信网络操作。");
                String one = new JSONArray().put(current).toString();
                button(primary, "仅同步当前线路", () -> sync(one));
                secondary.setVisibility(View.GONE);
                extra.setVisibility(View.GONE);
                String list = LineSync.exportList(current.getString(1));
                if (list == null) {
                    message.append("\n线路列表过大，请仅同步当前线路。");
                } else {
                    int count = new JSONArray(list).length();
                    if (count > 1) button(secondary, "当前线路列表（" + count + " 条）", () -> sync(list));
                }
                if (rows.length() > 1) button(extra, "当前及历史（" + rows.length() + " 条）", () -> sync(payload));
                primary.requestFocus();
            } catch (org.json.JSONException invalid) {
                message.setText("无法读取手机线路");
            }
        }

        private void sync(String payload) {
            Map<String, String> fields = new HashMap<>();
            fields.put("op", "sync");
            fields.put("payload", payload);
            send(fields);
        }

        private void push() {
            try {
                Map<String, String> fields = new HashMap<>();
                fields.put("do", "push");
                fields.put("url", buildTvBoxUrl(video.getUrl(), video.getHeaders()));
                send(fields);
            } catch (Exception invalid) { message.setText("播放地址无效"); }
        }

        private void send(Map<String, String> fields) {
            message.setText("正在等待电视响应…");
            pending = RemoteTVBox.send(host, fields, new okhttp3.Callback() {
                public void onFailure(Call call, IOException error) {
                    result(call, 0, "无法连接电视，请核对地址并检查电视状态");
                }
                public void onResponse(Call call, Response response) {
                    try (Response ignored = response) {
                        result(call, response.code(), response.peekBody(8192).string());
                    } catch (IOException error) { onFailure(call, error); }
                }
                private void result(Call call, int status, String body) {
                    handler.post(() -> {
                        if (!isShowing() || call != pending) return;
                        pending = null;
                        receive(fields.containsKey("op") ? fields.get("op") : fields.get("do"), status, body);
                    });
                }
            });
        }

        private void receive(String op, int status, String body) {
            try {
                if (status != 200) {
                    if (status == 403 && !body.contains("家长")) {
                        RemoteTVBox.expire(host);
                        select(host);
                        return;
                    }
                    message.setText(body.startsWith("{") ? new JSONObject(body).getString("error") : body);
                } else if ("sync".equals(op)) {
                    JSONObject receipt = new JSONObject(body);
                    String text = "已同步 " + receipt.getInt("count") + " 条线路"
                            + (receipt.getBoolean("changed") ? "，请等待电视重新加载" : "");
                    if (video != null || !vod.isEmpty()) actions();
                    else {
                        primary.setVisibility(View.GONE);
                        secondary.setVisibility(View.GONE);
                        extra.setVisibility(View.GONE);
                    }
                    message.setText(text);
                } else if (("vod".equals(op) ? "vod-ok" : "ok").equals(body)) {
                    dismiss();
                    RemoteTVBox.setAvalible(host);
                    handleCastResult(true, "电视已接收，请查看电视播放状态");
                    if (com.github.tvbox.osc.util.ScreenUtils.usesMobileLayout(hostContext)) openRemote(host);
                } else message.setText("请升级电视应用或在播放页选择投送播放地址");
            } catch (org.json.JSONException | IllegalArgumentException invalid) {
                message.setText("电视响应异常，请检查应用版本");
            }
        }

        @Override protected void onStop() {
            if (connecting != null) connecting.cancel();
            connecting = null;
            if (pending != null) pending.cancel();
            pending = null;
            super.onStop();
        }
    }

    private String buildTvBoxUrl(String url, HashMap<String, String> headers) throws Exception {
        if (headers == null || headers.isEmpty()) return url;
        String json = new org.json.JSONObject(headers).toString();
        return url + "@Headers=" + URLEncoder.encode(json, "UTF-8") + "@";
    }

    private void handleCastResult(boolean success, String msg) {
        if (success) {
            Toast.makeText(getContext(), msg == null || msg.isEmpty() ? "投屏成功" : msg, Toast.LENGTH_SHORT).show();
            if (onCastListener != null) onCastListener.onCastSuccess();
            dismiss();
        } else {
            Toast.makeText(getContext(), msg == null || msg.length() == 0 ? "投屏失败" : msg, Toast.LENGTH_SHORT).show();
            if (onCastListener != null) onCastListener.onCastFailed();
        }
    }

    public interface OnCastListener {
        void onCastSuccess();

        void onCastFailed();
    }

    private String stateLabel(String host) {
        if (RemoteTVBox.expired(host)) return "需配对";
        if (RemoteTVBox.paired(host)) return host.equals(RemoteTVBox.getAvalible()) ? "已连接" : "已配对";
        if (TvLink.saved(host) != null) return discovered.contains(host) ? "已配对" : "已配对 · 未发现";
        return savedTvs.contains(host) ? "已保存" : "新设备";
    }

    private class DeviceAdapter extends RecyclerView.Adapter<DeviceAdapter.DeviceHolder> {
        private final List<CastDevice> data = new ArrayList<>();

        void setData(List<CastDevice> devices) {
            data.clear();
            data.addAll(devices);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public DeviceHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new DeviceHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_cast_device, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull DeviceHolder holder, final int position) {
            final CastDevice device = data.get(position);
            TextView name = holder.itemView.findViewById(R.id.tvDeviceName);
            TextView ip = holder.itemView.findViewById(R.id.tvDeviceIp);
            String host = device.getId();
            boolean tv = device.getType() == CastDevice.TYPE_TVBOX;
            DeviceTrust.Peer peer = tv ? TvLink.saved(host) : null;
            boolean saved = tv && (peer != null || savedTvs.contains(host) || host.equals(RemoteTVBox.getAvalible()));
            String alias = peer != null ? peer.name : tv ? savedTvs.getString(host, "") : "";
            String label = alias.isEmpty() ? (tv ? "电视盒子" : device.getName()) : alias;
            String state = tv ? stateLabel(host) : "";
            name.setText(tv ? label + " · " + state : label);
            ip.setText(tv ? (host.length() == 64 ? "地址已变更，点击重新发现" : host + (discovered.contains(host) ? " · 已发现" : "")) : "DLNA  " + host);
            View manage = holder.itemView.findViewById(R.id.manageTv);
            manage.setVisibility(saved ? View.VISIBLE : View.GONE);
            manage.setFocusable(saved);
            manage.setOnClickListener(v -> manage(host));
            holder.itemView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    castToDevice(device);
                }
            });
        }

        @Override
        public int getItemCount() {
            return data.size();
        }

        class DeviceHolder extends RecyclerView.ViewHolder {
            DeviceHolder(@NonNull View itemView) {
                super(itemView);
            }
        }
    }
}
