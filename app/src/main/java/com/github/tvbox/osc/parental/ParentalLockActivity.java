package com.github.tvbox.osc.parental;

import android.media.MediaPlayer;
import android.util.Log;
import android.view.KeyEvent;
import android.view.WindowManager;

import com.github.tvbox.osc.R;
import com.github.tvbox.osc.base.BaseActivity;

public final class ParentalLockActivity extends BaseActivity {
    private static final int CHIME_PLAY_COUNT = 3;

    private ParentalKeypad keypad;
    private MediaPlayer chimePlayer;
    private int chimePlaysRemaining;
    private final Runnable checkQuota = new Runnable() {
        @Override
        public void run() {
            if (ParentalLock.get(ParentalLockActivity.this).canPlay()) finish();
            else getWindow().getDecorView().postDelayed(this, 30_000);
        }
    };

    @Override
    protected int getLayoutResID() {
        return R.layout.activity_parental_break;
    }

    @Override
    protected void init() {
        changeWallpaper(false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        keypad = new ParentalKeypad(findViewById(android.R.id.content), R.string.parental_parent_unlock,
                true, getString(R.string.parental_current_pin), this::finish, (input, pin) -> {
                    if (ParentalLock.get(this).unlock(pin)) input.accept();
                    else input.reject(R.string.parental_pin_error);
                });
        keypad.focus();
    }

    @Override
    public void changeWallpaper(boolean force) {
        // Keep the lock screen opaque without loading the playback wallpaper.
        getWindow().setBackgroundDrawableResource(R.drawable.app_bg);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (ParentalLock.get(this).canPlay()) {
            finish();
            return;
        }
        if (ParentalLock.get(this).chimeEnabled()) playChime();
        getWindow().getDecorView().postDelayed(checkQuota, 30_000);
    }

    @Override
    protected void onPause() {
        getWindow().getDecorView().removeCallbacks(checkQuota);
        stopChime();
        super.onPause();
    }

    private void playChime() {
        chimePlayer = MediaPlayer.create(this, R.raw.parental_time_up_chime);
        if (chimePlayer == null) return;

        chimePlaysRemaining = CHIME_PLAY_COUNT;
        chimePlayer.setOnCompletionListener(player -> {
            if (chimePlayer == player) startChimePass();
        });
        chimePlayer.setOnErrorListener((player, what, extra) -> {
            if (chimePlayer == player) stopChime();
            return true;
        });
        startChimePass();
    }

    private void startChimePass() {
        if (chimePlaysRemaining == 0) {
            stopChime();
            return;
        }
        chimePlaysRemaining--;
        try {
            chimePlayer.start();
        } catch (IllegalStateException error) {
            stopChime();
            Log.w("ParentalLock", "Could not play the lock-screen chime", error);
        }
    }

    private void stopChime() {
        MediaPlayer player = chimePlayer;
        chimePlayer = null;
        if (player != null) player.release();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        return (keypad != null && keypad.handleKey(event)) || super.dispatchKeyEvent(event);
    }

    @Override
    public void onBackPressed() {
        // Keep the lock in place until the parent unlocks it.
    }
}
