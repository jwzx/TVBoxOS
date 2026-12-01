package com.github.tvbox.osc.util;

public final class MobileLayoutPolicyTest {
    public static void main(String[] args) {
        check(MobileLayoutPolicy.usesPortrait(true, false, false, 360), "touch handset");
        check(!MobileLayoutPolicy.usesPortrait(true, true, true, 360), "television mode wins");
        check(!MobileLayoutPolicy.usesPortrait(false, false, false, 360), "box without touch");
        check(MobileLayoutPolicy.usesPortrait(true, false, true, 617), "large handset");
        check(!MobileLayoutPolicy.usesPortrait(true, false, false, 600), "large display keeps wide layout");
        check(MobileLayoutPolicy.usesPortrait(true, false, false, 0), "undefined width on older devices");
    }

    private static void check(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
