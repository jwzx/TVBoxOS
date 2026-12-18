package com.github.tvbox.osc.ui.dialog;

public final class TvAddressTest {
    public static void main(String[] args) {
        check("192.168.1.3:9978", "192.168.1.3");
        check("10.0.0.42:9980", " http://10.0.0.42:9980/ ");
        check("172.31.0.2:9978", "172.31.0.2");
        for (String invalid : new String[]{"", "example.org", "127.0.0.1", "172.32.0.1", "10.0.1.256",
                "192.168.1.1:0", "192.168.1.1:65536", "10.0.0.1@other", "10.0.0.1/path", "8.8.8.8"}) {
            if (TvAddress.parse(invalid) != null) throw new AssertionError(invalid);
        }
    }

    private static void check(String expected, String input) {
        if (!expected.equals(TvAddress.parse(input))) throw new AssertionError(input);
    }
}
