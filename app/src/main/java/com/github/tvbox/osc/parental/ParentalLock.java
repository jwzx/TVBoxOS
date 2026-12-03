package com.github.tvbox.osc.parental;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;

import com.github.tvbox.osc.player.MusicPlaybackService;
import com.github.tvbox.osc.player.MyVideoView;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

import xyz.doikki.videoplayer.player.VideoView;

public final class ParentalLock {
    private static ParentalLock instance;
    private static final long MINUTE_MS = 60_000L;
    private final Context appContext;
    private final SharedPreferences preferences;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Set<MyVideoView> players = Collections.newSetFromMap(new WeakHashMap<>());
    private final Runnable tick = this::refresh;
    private ViewingQuota quota;
    private Activity resumedActivity;
    private boolean lockScreenPending;
    private boolean stoppingPlayers;

    private ParentalLock(Context context) {
        appContext = context.getApplicationContext();
        preferences = appContext.getSharedPreferences("parental_lock", Context.MODE_PRIVATE);
        quota = readQuota();
    }

    public static ParentalLock get(Context context) {
        if (instance == null) instance = new ParentalLock(context);
        return instance;
    }

    public int minutes() {
        return preferences.getInt("minutes", 0);
    }

    boolean chimeEnabled() {
        return preferences.getBoolean("chime_enabled", true);
    }

    void setChimeEnabled(boolean enabled) {
        preferences.edit().putBoolean("chime_enabled", enabled).apply();
    }

    public boolean enabled() {
        return minutes() > 0;
    }

    public boolean hasPin() {
        return preferences.contains("pin_hash");
    }

    public boolean canPlay() {
        refresh();
        return !enabled() || !quota.locked();
    }

    public boolean watch(MyVideoView player) {
        players.add(player);
        return canPlay();
    }

    public void unwatch(MyVideoView player) {
        players.remove(player);
        refresh();
    }

    public void resumed(Activity activity) {
        resumedActivity = activity;
        lockScreenPending = false;
        refresh();
    }

    public void paused(Activity activity) {
        if (resumedActivity == activity) resumedActivity = null;
    }

    public void playerStateChanged() {
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    private void refresh() {
        handler.removeCallbacks(tick);
        if (!enabled() || stoppingPlayers) return;
        long before = quota.used();
        int previousDay = quota.day();
        boolean playing = false;
        for (MyVideoView player : players) {
            int state = player.getCurrentPlayState();
            if ((state == VideoView.STATE_PLAYING || state == VideoView.STATE_BUFFERED) && player.isPlaying()) {
                playing = true;
                break;
            }
        }
        quota.update(SystemClock.elapsedRealtime(), today(), playing);
        if (quota.used() != before || quota.day() != previousDay) {
            SharedPreferences.Editor change = preferences.edit().putLong("used", quota.used()).putInt("day", quota.day());
            if (quota.locked()) change.commit();
            else change.apply();
        }
        if (quota.locked()) {
            boolean hadPlayers = !players.isEmpty();
            stoppingPlayers = true;
            try {
                for (MyVideoView player : new ArrayList<>(players)) {
                    player.releaseForParentalLock();
                }
                players.clear();
                if (hadPlayers && MusicPlaybackService.isSupported(appContext)) {
                    MusicPlaybackService.stop(appContext, null);
                }
            } finally {
                stoppingPlayers = false;
            }
            showLockScreen();
        } else if (!players.isEmpty()) {
            long remaining = minutes() * MINUTE_MS - quota.used();
            handler.postDelayed(tick, playing ? Math.min(remaining, 1000) : 1000);
        }
    }

    private void showLockScreen() {
        Activity activity = resumedActivity;
        if (activity == null || activity.isFinishing() || activity instanceof ParentalLockActivity || lockScreenPending) return;
        lockScreenPending = true;
        activity.startActivity(new Intent(activity, ParentalLockActivity.class));
    }

    boolean verifyPin(String pin) {
        if (!hasPin() || !validPin(pin) || System.currentTimeMillis() < preferences.getLong("retry_after", 0)) return false;
        byte[] salt = Base64.decode(preferences.getString("pin_salt", ""), Base64.NO_WRAP);
        byte[] expected = Base64.decode(preferences.getString("pin_hash", ""), Base64.NO_WRAP);
        boolean valid = MessageDigest.isEqual(expected, hash(pin, salt));
        SharedPreferences.Editor change = preferences.edit();
        int failures = valid ? 0 : preferences.getInt("failures", 0) + 1;
        change.putInt("failures", failures);
        if (failures >= 5) change.putInt("failures", 0).putLong("retry_after", System.currentTimeMillis() + 30_000);
        change.apply();
        return valid;
    }

    static boolean validPin(String pin) {
        return pin.matches("[0-9]{6}");
    }

    boolean configure(int minutes, String pin) {
        if (hasPin() && !verifyPin(pin)) return false;
        refresh();
        SharedPreferences.Editor change = preferences.edit().putInt("minutes", minutes);
        if (!hasPin()) {
            if (!validPin(pin)) return false;
            byte[] salt = new byte[16];
            new SecureRandom().nextBytes(salt);
            change.putString("pin_salt", Base64.encodeToString(salt, Base64.NO_WRAP));
            change.putString("pin_hash", Base64.encodeToString(hash(pin, salt), Base64.NO_WRAP));
        }
        if (!change.commit()) return false;
        quota = readQuota();
        refresh();
        return true;
    }

    boolean unlock(String pin) {
        if (!verifyPin(pin)) return false;
        if (!preferences.edit().putLong("used", 0).putInt("day", quota.day()).commit()) return false;
        quota = readQuota();
        return true;
    }

    private ViewingQuota readQuota() {
        return new ViewingQuota(preferences.getLong("used", 0), minutes() * MINUTE_MS, preferences.getInt("day", today()));
    }

    private static int today() {
        Calendar date = Calendar.getInstance();
        return date.get(Calendar.YEAR) * 1000 + date.get(Calendar.DAY_OF_YEAR);
    }

    private static byte[] hash(String pin, byte[] salt) {
        PBEKeySpec spec = new PBEKeySpec(pin.toCharArray(), salt, 60_000, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException(error);
        } finally {
            spec.clearPassword();
        }
    }
}
