package com.github.tvbox.osc.util;

public final class MobileLayoutPolicyTest {
    public static void main(String[] args) {
        check(MobileLayoutPolicy.usesPortrait(true, false, false, 360), "touch handset");
        check(!MobileLayoutPolicy.usesPortrait(true, true, true, 360), "television mode wins");
        check(!MobileLayoutPolicy.usesPortrait(false, false, false, 360), "box without touch");
        check(MobileLayoutPolicy.usesPortrait(true, false, true, 617), "large handset");
        check(!MobileLayoutPolicy.usesPortrait(true, false, false, 600), "large display keeps wide layout");
        check(MobileLayoutPolicy.usesPortrait(true, false, false, 0), "undefined width on older devices");

        check(InterfaceMode.fromPreference(null) == InterfaceMode.AUTO, "default mode on older installs");
        check(InterfaceMode.fromPreference("invalid") == InterfaceMode.AUTO, "invalid mode falls back to auto");
        check(InterfaceMode.fromPreference("PHONE") == InterfaceMode.PHONE, "restore saved phone mode");
        check(InterfaceMode.fromPreference("TV") == InterfaceMode.TV, "restore saved TV mode");
        check(InterfaceMode.AUTO.usesMobileLayout(true), "auto preserves mobile layout");
        check(!InterfaceMode.AUTO.usesMobileLayout(false), "auto preserves TV layout");
        check(InterfaceMode.PHONE.usesMobileLayout(false), "phone mode overrides television classification");
        check(!InterfaceMode.TV.usesMobileLayout(true), "TV mode overrides mobile classification");
        check(InterfaceMode.AUTO.usesTvControls(true), "auto preserves TV controls");
        check(!InterfaceMode.AUTO.usesTvControls(false), "auto preserves touch controls");
        check(!InterfaceMode.PHONE.usesTvControls(true), "phone mode enables touch controls on a TV");
        check(InterfaceMode.TV.usesTvControls(false), "TV mode enables remote controls on a phone");
    }

    private static void check(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
