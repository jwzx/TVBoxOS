package com.github.tvbox.osc.ui.dialog;

import android.app.Activity;
import android.content.Context;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;

import com.github.tvbox.osc.R;
import com.github.tvbox.osc.base.BaseActivity;
import com.github.tvbox.osc.event.RefreshEvent;
import com.github.tvbox.osc.server.ControlManager;
import com.github.tvbox.osc.server.RemotePairing;
import com.github.tvbox.osc.ui.adapter.ApiHistoryDialogAdapter;
import com.github.tvbox.osc.ui.tv.QRCodeGen;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.HistoryHelper;
import com.github.tvbox.osc.util.LineRecovery;
import com.hjq.permissions.OnPermissionCallback;
import com.hjq.permissions.Permission;
import com.hjq.permissions.XXPermissions;
import com.orhanobut.hawk.Hawk;

import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

import me.jessyan.autosize.utils.AutoSizeUtils;

/**
 * 描述
 *
 * @author pj567
 * @since 2020/12/27
 */
public class ApiDialog extends BaseDialog {
    private static final String PRESET_VOD_URL = "http://fty.888484.xyz/tv";
    private static final String PRESET_LIVE_URL = "https://live.zbds.top/tv/iptv4.txt";

    private ImageView ivQRCode;
    private TextView tvAddress;
    private String pairCode;
    private EditText inputApi;
    private EditText inputApiLive;
    private View inputConfirm;

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void refresh(RefreshEvent event) {
        if (event.type == RefreshEvent.TYPE_API_URL_CHANGE) {
            String live = inputApiLive.getText().toString().trim();
            if (live.isEmpty() || live.equals(inputApi.getText().toString().trim())) {
                inputApiLive.setText((String) event.obj);
            }
            inputApi.setText((String) event.obj);
        } else if (event.type == RefreshEvent.TYPE_LIVE_API_URL_CHANGE) {
            inputApiLive.setText((String) event.obj);
        }
    }

    public ApiDialog(@NonNull @NotNull Context context) {
        super(context);
        setContentView(R.layout.dialog_api);
        setCanceledOnTouchOutside(false);
        ivQRCode = findViewById(R.id.ivQRCode);
        tvAddress = findViewById(R.id.tvAddress);
        inputApi = findViewById(R.id.input);
        inputApiLive = findViewById(R.id.inputLive);
        inputConfirm = findViewById(R.id.inputConfirm);
        if (context instanceof BaseActivity && ((BaseActivity) context).usesMobilePortraitLayout()) {
            ivQRCode.setVisibility(View.GONE);
            tvAddress.setVisibility(View.GONE);
            View fields = findViewById(R.id.api_config_fields);
            ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) fields.getLayoutParams();
            params.width = context.getResources().getDimensionPixelSize(R.dimen.vs_520);
            params.leftMargin = 0;
            params.setMarginStart(0);
            fields.setLayoutParams(params);
        }
        if (com.github.tvbox.osc.util.ScreenUtils.usesMobileLayout(context)) {
            View send = findViewById(R.id.sendLines);
            send.setVisibility(View.VISIBLE);
            send.setOnClickListener(v -> new CastDeviceDialog(context, null).show());
        }
        inputApi.setText(Hawk.get(HawkConfig.API_URL, PRESET_VOD_URL));
        inputApiLive.setText(Hawk.get(HawkConfig.LIVE_API_URL,
                Hawk.get(HawkConfig.API_URL, PRESET_LIVE_URL)));
        findViewById(R.id.inputSubmit).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) listener.onLocalConfig(false);
            }
        });
        findViewById(R.id.inputSubmitLive).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) listener.onLocalConfig(true);
            }
        });
        inputConfirm.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveAndDismiss();
            }
        });
        findViewById(R.id.apiHistory).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ArrayList<String> history = Hawk.get(HawkConfig.LIVE_API_HISTORY, new ArrayList<String>());
                if (history.isEmpty()){
                    Toast.makeText(getContext(), "直播历史为空", Toast.LENGTH_SHORT).show();
                    return;
                }
                String current = Hawk.get(HawkConfig.LIVE_API_URL, "");
                int idx = 0;
                if (history.contains(current))
                    idx = history.indexOf(current);
                ApiHistoryDialog dialog = new ApiHistoryDialog(getContext());
                dialog.setTip("直播历史配置");
                dialog.setAdapter(new ApiHistoryDialogAdapter.SelectDialogInterface() {
                    @Override
                    public void click(String value) {
                        inputApiLive.setText(value);
                        dialog.dismiss();
                    }

                    @Override
                    public void del(String value, ArrayList<String> data) {
                        Hawk.put(HawkConfig.LIVE_API_HISTORY, data);
                    }
                }, history, idx);
                dialog.show();
            }
        });
        findViewById(R.id.storagePermission).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (XXPermissions.isGranted(getContext(), Permission.Group.STORAGE)) {
                    Toast.makeText(getContext(), "已获得存储权限", Toast.LENGTH_SHORT).show();
                } else {
                    XXPermissions.with(getContext())
                            .permission(Permission.Group.STORAGE)
                            .request(new OnPermissionCallback() {
                                @Override
                                public void onGranted(List<String> permissions, boolean all) {
                                    if (all) {
                                        Toast.makeText(getContext(), "已获得存储权限", Toast.LENGTH_SHORT).show();
                                    }
                                }

                                @Override
                                public void onDenied(List<String> permissions, boolean never) {
                                    if (never) {
                                        Toast.makeText(getContext(), "获取存储权限失败,请在系统设置中开启", Toast.LENGTH_SHORT).show();
                                        XXPermissions.startPermissionActivity((Activity) getContext(), permissions);
                                    } else {
                                        Toast.makeText(getContext(), "获取存储权限失败", Toast.LENGTH_SHORT).show();
                                    }
                                }
                            });
                }
            }
        });
        inputApi.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_NEXT || isSoftKeyboardEnter(actionId, event)) {
                    inputApiLive.requestFocus();
                    inputApiLive.setSelection(inputApiLive.getText() == null ? 0 : inputApiLive.getText().length());
                    return true;
                }
                return false;
            }
        });
        inputApiLive.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_DONE || isSoftKeyboardEnter(actionId, event)) {
                    focusConfirm();
                    return true;
                }
                return false;
            }
        });
        refreshQRCode();
    }

    private boolean isSoftKeyboardEnter(int actionId, KeyEvent event) {
        return actionId == EditorInfo.IME_NULL
                && event != null
                && event.getAction() == KeyEvent.ACTION_UP
                && event.getKeyCode() == KeyEvent.KEYCODE_ENTER;
    }

    private void focusConfirm() {
        InputMethodManager imm = (InputMethodManager) inputApiLive.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(inputApiLive.getWindowToken(), 0);
        inputApiLive.clearFocus();
        inputConfirm.requestFocus();
    }

    private void refreshQRCode() {
        if (ivQRCode.getVisibility() == View.GONE) return;
        String address = ControlManager.get().getAddress(false);
        pairCode = RemotePairing.issue();
        tvAddress.setText("扫码管理配置 · 配对码 " + pairCode + "（5 分钟有效）\n退出应用后授权失效 · " + address);
        int size = AutoSizeUtils.mm2px(getContext(), 300);
        ivQRCode.setImageBitmap(QRCodeGen.generateBitmap(address + "api.html#pair=" + pairCode, size, size, 4));
    }

    @Override protected void onStop() {
        RemotePairing.close(pairCode);
        super.onStop();
    }

    private void saveAndDismiss() {
        String newApi = inputApi.getText().toString().trim();
        String newLiveApi = inputApiLive.getText().toString().trim();
        if (!LineRecovery.beforeChange(newApi)) {
            Toast.makeText(getContext(), "无法保存原线路，已取消切换", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!newApi.isEmpty()) {
            HistoryHelper.setApiHistory(newApi);
            String previousApi = Hawk.get(HawkConfig.API_URL, "");
            if (!previousApi.isEmpty() && previousApi.equals(newLiveApi)) {
                newLiveApi = newApi;
            }
        }
        if (!newLiveApi.isEmpty()) {
            HistoryHelper.setLiveApiHistory(newLiveApi);
        }
        Hawk.put(HawkConfig.LIVE_API_URL, newLiveApi);
        if (listener != null) listener.onchange(newApi);
        dismiss();
    }

    public void setOnListener(OnListener listener) {
        this.listener = listener;
    }

    public void setLocalApi(String api, boolean live) {
        if (live) {
            inputApiLive.setText(api);
        } else {
            inputApi.setText(api);
        }
    }

    OnListener listener = null;

    public interface OnListener {
        void onchange(String api);

        void onLocalConfig(boolean live);
    }
}
