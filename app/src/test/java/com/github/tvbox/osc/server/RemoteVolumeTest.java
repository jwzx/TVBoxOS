package com.github.tvbox.osc.server;

public final class RemoteVolumeTest {
    public static void main(String[] args) {
        check(RemoteVolume.target("louder", "", 15, 15, 0) == 15);
        check(RemoteVolume.target("quieter", "", 0, 15, 0) == 0);
        check(RemoteVolume.target("quieter", "", 12, 15, 0) == 11);
        check(RemoteVolume.target("mute", "", 8, 15, 8) == 0);
        check(RemoteVolume.target("mute", "", 0, 15, 8) == 8);
        check(RemoteVolume.target("mute", "", 0, 15, 90) == 15);
        check(RemoteVolume.target("volume", "5", 8, 15, 0) == 5);
        for (String value : new String[]{"", "16", "-2", "1.5", "99999999999"}) {
            try {
                RemoteVolume.target("volume", value, 8, 15, 0);
                throw new AssertionError(value);
            } catch (IllegalArgumentException expected) {
                check(!expected.getMessage().isEmpty());
            }
        }
    }

    private static void check(boolean passed) {
        if (!passed) throw new AssertionError();
    }
}
