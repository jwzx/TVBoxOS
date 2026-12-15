package com.github.tvbox.osc.ui.dialog;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.util.DisplayMetrics;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.github.tvbox.osc.R;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.LineHistory;
import com.github.tvbox.osc.util.LineRecovery;
import com.orhanobut.hawk.Hawk;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class LineHistoryDialog extends BaseDialog {
    public interface Listener {
        void select(LineHistory.Entry entry);
    }

    private final LinearLayout rows;
    private final SimpleDateFormat date = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA);

    public LineHistoryDialog(Context context, Listener listener, Runnable onRestored) {
        super(context, R.style.CustomDialogStyleDim);
        setContentView(R.layout.dialog_line_history);
        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        getWindow().setLayout(Math.min((int) (metrics.widthPixels * 0.94f), (int) (680 * metrics.density)),
                (int) (metrics.heightPixels * 0.85f));
        findViewById(R.id.line_close).setOnClickListener(v -> dismiss());
        View restore = findViewById(R.id.line_restore);
        restore.setVisibility(LineRecovery.previous() == null ? View.GONE : View.VISIBLE);
        restore.setOnClickListener(v -> {
            if (LineRecovery.restore()) {
                dismiss();
                onRestored.run();
            } else {
                Toast.makeText(context, "回退失败，请手动选择线路", Toast.LENGTH_SHORT).show();
            }
        });
        rows = findViewById(R.id.line_entries);
        String current = Hawk.get(HawkConfig.API_URL, "");
        for (LineHistory.Entry entry : LineHistory.entries()) {
            View row = LayoutInflater.from(context).inflate(R.layout.item_line_history, rows, false);
            text(row, R.id.line_name, entry.name.isEmpty() ? entry.url : entry.name);
            text(row, R.id.line_url, entry.url);
            text(row, R.id.line_source, "所属多仓  " + entry.source);
            text(row, R.id.line_date, "最后使用  " + date.format(new Date(entry.usedAt)));
            row.findViewById(R.id.line_copy).setOnClickListener(v -> copy(entry.url));
            TextView select = row.findViewById(R.id.line_switch);
            if (current.equals(entry.url)) {
                select.setText("当前使用");
                select.setFocusable(false);
                select.setEnabled(false);
                select.setAlpha(0.65f);
            } else {
                select.setOnClickListener(v -> {
                    dismiss();
                    listener.select(entry);
                });
            }
            row.findViewById(R.id.line_delete).setOnClickListener(v -> remove(row, entry.url));
            rows.addView(row);
        }
        focusOrShowEmpty(0);
    }

    private void text(View row, int id, String value) {
        ((TextView) row.findViewById(id)).setText(value);
    }

    private void copy(String url) {
        try {
            ClipboardManager clipboard = (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
            clipboard.setPrimaryClip(ClipData.newPlainText("线路地址", url));
            Toast.makeText(getContext(), "线路地址已复制", Toast.LENGTH_SHORT).show();
        } catch (RuntimeException e) {
            Toast.makeText(getContext(), "无法使用系统剪贴板", Toast.LENGTH_SHORT).show();
        }
    }

    private void remove(View row, String url) {
        if (!LineHistory.remove(url)) {
            Toast.makeText(getContext(), "删除失败", Toast.LENGTH_SHORT).show();
            return;
        }
        int index = rows.indexOfChild(row);
        rows.removeView(row);
        focusOrShowEmpty(index);
    }

    private void focusOrShowEmpty(int index) {
        if (rows.getChildCount() == 0) {
            TextView empty = new TextView(getContext());
            empty.setText("暂无线路历史，使用多仓线路后会在这里显示");
            empty.setTextColor(getContext().getResources().getColor(R.color.dialog_text_primary));
            rows.addView(empty);
            findViewById(R.id.line_close).requestFocus();
        } else {
            rows.getChildAt(Math.min(index, rows.getChildCount() - 1)).findViewById(R.id.line_copy).requestFocus();
        }
    }
}
