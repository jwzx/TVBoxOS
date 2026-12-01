package com.github.tvbox.osc.util;

public enum InterfaceMode {
    AUTO,
    PHONE,
    TV;

    static InterfaceMode fromPreference(String value) {
        if (PHONE.name().equals(value)) return PHONE;
        if (TV.name().equals(value)) return TV;
        return AUTO;
    }

    boolean usesMobileLayout(boolean autoDetected) {
        return this == PHONE || (this == AUTO && autoDetected);
    }

    boolean usesTvControls(boolean autoDetected) {
        return this == TV || (this == AUTO && autoDetected);
    }
}
