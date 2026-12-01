package com.github.tvbox.osc.parental;

import android.content.Context;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.StringRes;

import com.github.tvbox.osc.R;
import com.github.tvbox.osc.ui.dialog.BaseDialog;

final class ParentalKeypad {
    interface Submission {
        void submit(ParentalKeypad keypad, String value);
    }

    private final TextView valueView;
    private final TextView errorView;
    private final Button firstKey;
    private final StringBuilder value = new StringBuilder();
    private final boolean secret;
    private final int maxLength;
    private final String hint;
    private final Runnable dismiss;

    static void show(Context context, @StringRes int title, boolean secret, String hint, Submission submission) {
        BaseDialog dialog = new BaseDialog(context, R.style.CustomDialogStyleDim);
        dialog.setContentView(R.layout.activity_parental_lock);
        ParentalKeypad keypad = new ParentalKeypad(dialog.findViewById(android.R.id.content), title,
                secret, hint, dialog::dismiss, submission);
        Button cancel = dialog.findViewById(R.id.parental_keypad_cancel);
        cancel.setVisibility(View.VISIBLE);
        cancel.setOnClickListener(view -> dialog.dismiss());
        dialog.setOnKeyListener((window, keyCode, event) -> keypad.handleKey(event));
        dialog.show();
        keypad.focus();
    }

    ParentalKeypad(View root, @StringRes int title, boolean secret, String hint,
                   Runnable dismiss, Submission submission) {
        this.dismiss = dismiss;
        this.secret = secret;
        this.hint = hint;
        maxLength = secret ? 6 : 4;
        TextView titleView = root.findViewById(R.id.parental_keypad_title);
        titleView.setText(title);
        valueView = root.findViewById(R.id.parental_keypad_value);
        errorView = root.findViewById(R.id.parental_keypad_error);
        LinearLayout keys = root.findViewById(R.id.parental_keypad_keys);
        Context context = keys.getContext();
        Button initial = null;
        for (int row = 0; row < 3; row++) {
            LinearLayout line = addRow(keys);
            for (int column = 0; column < 3; column++) {
                char digit = (char) ('1' + row * 3 + column);
                Button button = addKey(line, String.valueOf(digit), () -> append(digit));
                if (initial == null) initial = button;
            }
        }
        firstKey = initial;
        LinearLayout actions = addRow(keys);
        addKey(actions, context.getString(R.string.parental_keypad_delete), this::backspace);
        addKey(actions, "0", () -> append('0'));
        addKey(actions, context.getString(R.string.parental_keypad_confirm),
                () -> submission.submit(this, value.toString()));
        renderValue();
    }

    void focus() {
        firstKey.requestFocus();
    }

    void accept() {
        value.setLength(0);
        dismiss.run();
    }

    void reject(@StringRes int message) {
        value.setLength(0);
        renderValue();
        errorView.setText(message);
        errorView.setVisibility(View.VISIBLE);
        focus();
    }

    boolean handleKey(KeyEvent event) {
        int key = event.getKeyCode();
        if (key == KeyEvent.KEYCODE_DEL) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) backspace();
            return true;
        }
        int digit = key >= KeyEvent.KEYCODE_0 && key <= KeyEvent.KEYCODE_9 ? key - KeyEvent.KEYCODE_0
                : key >= KeyEvent.KEYCODE_NUMPAD_0 && key <= KeyEvent.KEYCODE_NUMPAD_9
                ? key - KeyEvent.KEYCODE_NUMPAD_0 : -1;
        if (digit < 0) return false;
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) append((char) ('0' + digit));
        return true;
    }

    private void append(char digit) {
        if (value.length() >= maxLength) return;
        value.append(digit);
        updateValue();
    }

    private void backspace() {
        if (value.length() == 0) return;
        value.setLength(value.length() - 1);
        updateValue();
    }

    private void updateValue() {
        errorView.setVisibility(View.GONE);
        renderValue();
    }

    private void renderValue() {
        if (value.length() == 0) {
            valueView.setText(hint);
        } else if (secret) {
            valueView.setText("••••••".substring(0, value.length()));
        } else {
            valueView.setText(value.toString());
        }
    }

    private static LinearLayout addRow(LinearLayout keys) {
        LinearLayout line = new LinearLayout(keys.getContext());
        keys.addView(line, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        return line;
    }

    private static Button addKey(LinearLayout row, String label, Runnable action) {
        Context context = row.getContext();
        Button button = new Button(context);
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(0,
                context.getResources().getDimensionPixelSize(R.dimen.vs_50), 1f);
        int margin = context.getResources().getDimensionPixelSize(R.dimen.vs_5);
        layout.setMargins(margin, margin, margin, margin);
        button.setPadding(0, 0, 0, 0);
        button.setAllCaps(false);
        button.setBackgroundResource(R.drawable.button_danmu_setting);
        button.setTextColor(android.graphics.Color.WHITE);
        button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                context.getResources().getDimension(R.dimen.ts_22));
        button.setText(label);
        button.setOnClickListener(view -> action.run());
        row.addView(button, layout);
        return button;
    }
}
