package com.github.tvbox.osc.util;

final class MobileLayoutPolicy {
    private MobileLayoutPolicy() {
    }

    static boolean usesPortrait(boolean touchscreen, boolean television, boolean telephony, int smallestWidthDp) {
        return touchscreen && !television && (telephony || smallestWidthDp < 600);
    }
}
