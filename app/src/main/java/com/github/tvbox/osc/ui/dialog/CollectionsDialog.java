package com.github.tvbox.osc.ui.dialog;

import android.app.Activity;
import android.content.Context;
import android.util.DisplayMetrics;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.github.tvbox.osc.R;
import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.server.ControlManager;
import com.github.tvbox.osc.server.RemotePairing;
import com.github.tvbox.osc.server.DeviceTrust;
import com.github.tvbox.osc.ui.tv.QRCodeGen;
import com.github.tvbox.osc.util.ApiCollections;
import com.github.tvbox.osc.util.ApiCollections.Entry;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.HistoryHelper;
import com.orhanobut.hawk.Hawk;

import java.util.ArrayList;

public final class CollectionsDialog extends BaseDialog {
    public interface Listener {
        boolean select(String source, ArrayList<String> lines, String selected);
    }

    private final Listener listener;
    private final LinearLayout rows;
    private final TextView title, hint, back;
    private final View add, editor, phone;
    private String pairCode;
    private final EditText name, url;
    private int generation;
    private boolean atList;

    private final boolean phoneOnly;
    private boolean managing;

    public static void showPhoneConnection(Activity activity) {
        new CollectionsDialog(activity, null, true).show();
    }

    public CollectionsDialog(Activity activity, Listener listener) {
        this(activity, listener, false);
    }

    private CollectionsDialog(Activity activity, Listener listener, boolean phoneOnly) {
        super(activity, R.style.CustomDialogStyleDim);
        this.phoneOnly = phoneOnly;
        this.listener = listener;
        setContentView(R.layout.dialog_collections);
        DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
        getWindow().setLayout(Math.min((int) (metrics.widthPixels * 0.94f), (int) (680 * metrics.density)),
                phoneOnly ? WindowManager.LayoutParams.WRAP_CONTENT : (int) (metrics.heightPixels * 0.86f));
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        rows = findViewById(R.id.collection_rows);
        title = findViewById(R.id.collection_title);
        hint = findViewById(R.id.collection_hint);
        back = findViewById(R.id.collection_back);
        add = findViewById(R.id.collection_add);
        phone = findViewById(R.id.collection_phone);
        phone.setOnClickListener(v -> showPairing());
        editor = findViewById(R.id.collection_editor);
        name = findViewById(R.id.collection_name);
        url = findViewById(R.id.collection_url);
        add.setOnClickListener(v -> edit(null));
        back.setOnClickListener(v -> onBackPressed());
        if (phoneOnly) showPairing();
        else showList();
    }

    @Override public void onBackPressed() {
        if (managing) showPairing();
        else if (phoneOnly || atList) dismiss();
        else showList();
    }

    private void page(String heading, String message, boolean list) {
        RemotePairing.close(pairCode);
        pairCode = null;
        generation++;
        atList = list;
        back.setNextFocusDownId(View.NO_ID);
        add.setNextFocusDownId(View.NO_ID);
        title.setText(heading);
        hint.setText(message);
        back.setText(list ? "关闭" : "返回");
        add.setVisibility(list ? View.VISIBLE : View.GONE);
        phone.setVisibility(list ? View.VISIBLE : View.GONE);
        editor.setVisibility(View.GONE);
        rows.removeAllViews();
        findViewById(R.id.collection_scroll).scrollTo(0, 0);
    }

    public void remoteChanged() {
        if (pairCode == null && !editor.isShown()) showList();
    }

    @Override protected void onStop() {
        RemotePairing.close(pairCode);
        super.onStop();
    }

    private void showPairing() {
        managing = false;
        String pageUrl = ControlManager.get().getAddress(false) + "collections.html";
        page(phoneOnly ? "手机连接" : "手机管理", "", false);
        pairCode = phoneOnly ? RemotePairing.issuePhone() : RemotePairing.issue();
        if (phoneOnly) {
            String address = android.net.Uri.parse(pageUrl).getAuthority();
            hint.setText("手机与电视连接同一网络，在手机首页点「遥控器」。\n"
                    + (address == null ? "请检查电视网络后刷新配对码。" : "选择这台电视，或手动输入 " + address)
                    + "\n配对码 5 分钟内有效。新版手机配对后可自动重连，仅在可信网络使用。");
            TextView code = new TextView(getContext());
            code.setText(pairCode);
            code.setTextSize(34);
            code.setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
            code.setTextColor(getContext().getResources().getColor(R.color.color_02F8E1));
            code.setGravity(android.view.Gravity.CENTER);
            rows.addView(code, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        } else {
            hint.setText("同一局域网内扫码，或打开 " + pageUrl + "\n配对码 " + pairCode
                    + "（5 分钟内有效） · 退出应用后授权失效");
            DisplayMetrics metrics = getContext().getResources().getDisplayMetrics();
            int size = Math.min((int) (metrics.widthPixels * 0.62f), (int) (metrics.heightPixels * 0.40f));
            ImageView qr = new ImageView(getContext());
            qr.setImageBitmap(QRCodeGen.generateBitmap(pageUrl + "#pair=" + pairCode, size, size, 4));
            rows.addView(qr, LinearLayout.LayoutParams.MATCH_PARENT, size);
        }
        action("刷新配对码", v -> showPairing());
        if (phoneOnly) {
            action("管理已授权手机", v -> showPhones());
        } else {
            action("断开临时授权", v -> {
                RemotePairing.revokeTemporary();
                onBackPressed();
                toast("已断开临时授权");
            });
        }
        back.requestFocus();
    }

    private void showPhones() {
        managing = true;
        java.util.Map<String, DeviceTrust.Peer> phones = RemotePairing.phones();
        page("已授权手机", phones.isEmpty() ? "暂无已授权手机，返回后可添加手机。"
                : "选择手机取消授权。再次连接需要重新输入配对码。", false);
        for (DeviceTrust.Peer phone : phones.values()) {
            String label = phone.name + " · " + phone.id.substring(0, 6);
            action(label + "    取消授权", v -> confirmRevoke(phone.id, label));
        }
        if (RemotePairing.hasTemporary()) action("断开临时授权", v -> {
            RemotePairing.revokeTemporary();
            showPhones();
            toast("已断开临时授权");
        });
        action("取消全部授权", v -> confirmRevoke(null, "全部手机及临时连接"));
        action("添加手机", v -> showPairing());
        back.requestFocus();
    }

    private void confirmRevoke(String id, String label) {
        page("取消授权", "确认取消「" + label + "」的授权？", false);
        action("确认取消授权", v -> {
            if (RemotePairing.removePhone(id)) toast("已取消授权");
            else toast("保存失败，请重试");
            showPhones();
        });
        action("保留授权", v -> showPhones()).requestFocus();
    }

    private void showList() {
        if (editor.isShown()) {
            InputMethodManager input = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (input != null) input.hideSoftInputFromWindow(editor.getWindowToken(), 0);
        }
        ArrayList<Entry> entries = ApiCollections.entries();
        page("多仓配置", entries.isEmpty() ? "还没有多仓，请添加一个多仓地址。"
                : "选择多仓查看线路。选中线路后才会切换。", true);
        String current = Hawk.get(HawkConfig.API_LINE_SOURCE, "");
        for (Entry entry : entries) {
            View row = LayoutInflater.from(getContext()).inflate(R.layout.item_collection, rows, false);
            TextView label = row.findViewById(R.id.collection_label);
            label.setText((entry.url.equals(current) ? "当前多仓 · " : "") + entry.label());
            TextView address = row.findViewById(R.id.collection_address);
            address.setText(entry.url);
            if (entry.name.isEmpty()) address.setVisibility(View.GONE);
            row.findViewById(R.id.collection_open).setOnClickListener(v -> preview(entry));
            row.findViewById(R.id.collection_edit).setOnClickListener(v -> edit(entry));
            row.findViewById(R.id.collection_remove).setOnClickListener(v -> {
                page("移除多仓", "从列表移除「" + entry.label() + "」？当前线路和历史记录会保留。", false);
                action("确认移除", button -> {
                    entries.remove(entry);
                    if (ApiCollections.save(entries)) showList();
                    else toast("移除失败");
                });
                back.requestFocus();
            });
            rows.addView(row);
        }
        action("恢复默认多仓", v -> {
            ArrayList<Entry> saved = ApiCollections.entries();
            ApiCollections.addDefaults(saved);
            if (!ApiCollections.save(saved)) { toast("恢复失败，请重试"); return; }
            showList();
            toast("默认多仓已就绪，已有配置和当前线路已保留");
        });
        if (entries.isEmpty()) {
            add.requestFocus();
        } else {
            // 标题栏下方靠右的是移除按钮，遥控器进入列表时优先落在选线操作。
            View first = rows.getChildAt(0).findViewById(R.id.collection_open);
            first.setId(View.generateViewId());
            add.setNextFocusDownId(first.getId());
            back.setNextFocusDownId(first.getId());
            first.requestFocus();
        }
    }

    private void edit(Entry previous) {
        page(previous == null ? "添加多仓" : "编辑多仓", "保存地址不会切换当前线路。", false);
        editor.setVisibility(View.VISIBLE);
        name.setText(previous == null ? "" : previous.name);
        url.setText(previous == null ? "" : previous.url);
        findViewById(R.id.collection_save).setOnClickListener(v -> {
            Entry item = new Entry(name.getText().toString(), url.getText().toString());
            if (!ApiCollections.validAddress(item.url)) {
                toast("请输入完整的多仓地址");
                url.requestFocus();
                return;
            }
            ArrayList<Entry> entries = ApiCollections.entries();
            int original = previous == null ? -1 : ApiCollections.indexOf(entries, previous.url);
            int duplicate = ApiCollections.indexOf(entries, item.url);
            if (duplicate >= 0 && duplicate != original) {
                toast("该多仓地址已存在");
                return;
            }
            if (original < 0) entries.add(0, item);
            else entries.set(original, item);
            if (ApiCollections.save(entries)) showList();
            else toast("保存失败");
        });
        name.requestFocus();
    }

    private void preview(Entry entry) {
        page(entry.label(), "正在读取线路…", false);
        back.requestFocus();
        int request = generation;
        ApiConfig.get().previewCollection(entry.url, new ApiConfig.CollectionCallback() {
            @Override public void loaded(ArrayList<String> lines, String origin) {
                if (!isShowing() || request != generation) return;
                hint.setText((origin.isEmpty() ? "" : origin + " · ") + "共 " + lines.size() + " 条线路，选择后立即应用");
                String active = Hawk.get(HawkConfig.API_URL, "");
                View selected = null;
                for (String line : lines) {
                    String target = HistoryHelper.getApiLineUrl(line);
                    String label = HistoryHelper.getApiLineName(line);
                    if (label.isEmpty()) label = target;
                    boolean current = active.equals(target) && HistoryHelper.isApiLineSource(entry.url);
                    TextView button = action(current ? "当前使用 · " + label : label, v -> {
                        if (listener.select(entry.url, lines, line)) dismiss();
                    });
                    if (current) selected = button;
                }
                (selected == null ? rows.getChildAt(0) : selected).requestFocus();
            }

            @Override public void failed(String message) {
                if (!isShowing() || request != generation) return;
                hint.setText(message);
                action("重试", v -> preview(entry)).requestFocus();
            }
        });
    }

    private TextView action(String label, View.OnClickListener click) {
        TextView button = (TextView) LayoutInflater.from(getContext()).inflate(R.layout.item_collection_action, rows, false);
        button.setText(label);
        button.setOnClickListener(click);
        rows.addView(button);
        return button;
    }

    private void toast(String message) {
        Toast.makeText(getContext(), message, Toast.LENGTH_SHORT).show();
    }
}
