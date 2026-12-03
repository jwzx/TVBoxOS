package com.github.tvbox.osc.parental;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.widget.SwitchCompat;
import androidx.core.content.ContextCompat;

import com.github.tvbox.osc.R;
import com.github.tvbox.osc.ui.dialog.BaseDialog;

public final class ParentalLockSettings {
    private static final int DEFAULT_MINUTES = 30;

    private ParentalLockSettings() {
    }

    public static void show(Context context, Runnable onSaved) {
        ParentalLock lock = ParentalLock.get(context);
        boolean enabled = lock.enabled();
        BaseDialog dialog = new BaseDialog(context, R.style.CustomDialogStyleDim);
        dialog.setContentView(R.layout.dialog_confirm);
        TextView title = dialog.findViewById(R.id.confirmation);
        title.setText(enabled ? context.getString(R.string.parental_limit_summary, lock.minutes())
                : context.getString(R.string.parental_off_summary));

        TextView toggle = dialog.findViewById(R.id.btnConfirm);
        toggle.setText(enabled ? R.string.parental_disable : R.string.parental_enabled);
        toggle.setOnClickListener(view -> {
            dialog.dismiss();
            if (enabled) {
                ParentalKeypad.show(context, R.string.parental_verify_disable, true, "",
                        (keypad, pin) -> save(lock, keypad, 0, pin, onSaved));
            } else if (lock.hasPin()) {
                verifyThenSetTime(context, lock, R.string.parental_verify_enable, onSaved);
            } else {
                createPin(context, lock, onSaved);
            }
        });

        TextView changeTime = dialog.findViewById(R.id.btnCancel);
        changeTime.setVisibility(enabled ? View.VISIBLE : View.GONE);
        changeTime.setText(R.string.parental_change_time);
        changeTime.setOnClickListener(view -> {
            dialog.dismiss();
            verifyThenSetTime(context, lock, R.string.parental_verify_time, onSaved);
        });
        SwitchCompat chime = new SwitchCompat(context);
        chime.setText(R.string.parental_chime_enabled);
        chime.setTextColor(ContextCompat.getColorStateList(context, R.color.playback_setting_text));
        chime.setThumbTintList(ContextCompat.getColorStateList(context, R.color.parental_chime_thumb));
        chime.setTrackTintList(ContextCompat.getColorStateList(context, R.color.parental_chime_track));
        chime.setBackgroundResource(R.drawable.playback_setting_background);
        int padding = Math.round(12 * context.getResources().getDisplayMetrics().density);
        chime.setPadding(padding, 0, padding, 0);
        chime.setChecked(lock.chimeEnabled());
        chime.setFocusable(true);
        chime.setMinHeight(Math.round(48 * context.getResources().getDisplayMetrics().density));
        chime.setOnCheckedChangeListener((button, checked) -> lock.setChimeEnabled(checked));
        ((LinearLayout) title.getParent()).addView(chime, 1,
                new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));
        dialog.show();
        if (enabled) changeTime.requestFocus();
        else toggle.requestFocus();
    }

    private static void createPin(Context context, ParentalLock lock, Runnable onSaved) {
        ParentalKeypad.show(context, R.string.parental_create_pin, true, "", (keypad, pin) -> {
            if (!ParentalLock.validPin(pin)) {
                keypad.reject(R.string.parental_pin_length);
                return;
            }
            keypad.accept();
            ParentalKeypad.show(context, R.string.parental_confirm_pin, true, "", (confirmation, value) -> {
                if (!pin.equals(value)) {
                    confirmation.reject(R.string.parental_pin_mismatch);
                    return;
                }
                confirmation.accept();
                setTime(context, lock, pin, onSaved);
            });
        });
    }

    private static void verifyThenSetTime(Context context, ParentalLock lock, int title, Runnable onSaved) {
        ParentalKeypad.show(context, title, true, "", (keypad, pin) -> {
            if (!lock.verifyPin(pin)) {
                keypad.reject(R.string.parental_pin_error);
                return;
            }
            keypad.accept();
            setTime(context, lock, pin, onSaved);
        });
    }

    private static void setTime(Context context, ParentalLock lock, String pin, Runnable onSaved) {
        int initial = lock.enabled() ? lock.minutes() : DEFAULT_MINUTES;
        ParentalKeypad.show(context, R.string.parental_minutes, false, Integer.toString(initial),
                (keypad, value) -> {
                    int minutes = value.isEmpty() ? initial : Integer.parseInt(value);
                    if (minutes < 1 || minutes > 1440) {
                        keypad.reject(R.string.parental_minutes_error);
                        return;
                    }
                    save(lock, keypad, minutes, pin, onSaved);
                });
    }

    private static void save(ParentalLock lock, ParentalKeypad keypad, int minutes, String pin, Runnable onSaved) {
        if (!lock.configure(minutes, pin)) {
            keypad.reject(minutes == 0 ? R.string.parental_pin_error : R.string.parental_save_failed);
            return;
        }
        keypad.accept();
        onSaved.run();
    }
}
