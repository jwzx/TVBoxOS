package com.github.tvbox.osc.ui.dialog;

import android.app.Activity;
import android.util.DisplayMetrics;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import com.github.tvbox.osc.R;
import com.github.tvbox.osc.util.LineRecovery;

public final class StartupRecoveryDialog extends BaseDialog {
    private final TextView normal;
    private int seconds = 4;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!isShowing() || seconds <= 0) return;
            if (--seconds == 0) normal.performClick();
            else countDown();
        }
    };

    public StartupRecoveryDialog(Activity activity, Runnable proceed, Runnable settings) {
        super(activity, R.style.CustomDialogStyleDim);
        setContentView(R.layout.dialog_startup_recovery);
        setCanceledOnTouchOutside(false);
        setOnCancelListener(dialog -> activity.finish());
        DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
        getWindow().setLayout(Math.min((int) (metrics.widthPixels * 0.92f), (int) (520 * metrics.density)),
                ViewGroup.LayoutParams.WRAP_CONTENT);
        normal = findViewById(R.id.startup_continue);
        normal.setOnClickListener(v -> {
            dismiss();
            proceed.run();
        });
        findViewById(R.id.startup_safe).setOnClickListener(v -> {
            pauseCountdown();
            settings.run();
        });
        TextView restore = findViewById(R.id.startup_restore);
        LineRecovery.Snapshot previous = LineRecovery.previous();
        if (previous == null) {
            restore.setVisibility(View.GONE);
        } else {
            restore.setText("回退并启动 · " + previous.label());
            restore.setOnClickListener(v -> {
                pauseCountdown();
                if (LineRecovery.restore()) normal.performClick();
                else Toast.makeText(activity, "回退失败，请通过安全启动更换线路", Toast.LENGTH_SHORT).show();
            });
        }
    }

    @Override public void show() {
        super.show();
        normal.requestFocus();
        countDown();
    }

    private void countDown() {
        normal.setText("正常启动（" + seconds + " 秒）");
        normal.postDelayed(tick, 1000);
    }

    public void pauseCountdown() {
        seconds = 0;
        normal.removeCallbacks(tick);
        normal.setText("正常启动");
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) pauseCountdown();
        return super.dispatchKeyEvent(event);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) pauseCountdown();
        return super.dispatchTouchEvent(event);
    }

    @Override public void dismiss() {
        pauseCountdown();
        super.dismiss();
    }
}
