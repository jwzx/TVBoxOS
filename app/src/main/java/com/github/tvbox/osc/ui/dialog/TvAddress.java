package com.github.tvbox.osc.ui.dialog;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class TvAddress {
    private static final Pattern ADDRESS = Pattern.compile(
            "(?:http://)?([0-9]{1,3})[.]([0-9]{1,3})[.]([0-9]{1,3})[.]([0-9]{1,3})(?::([0-9]{1,5}))?/?");

    static String parse(String value) {
        Matcher match = ADDRESS.matcher(value.trim());
        if (!match.matches()) return null;
        int a = Integer.parseInt(match.group(1)), b = Integer.parseInt(match.group(2));
        int c = Integer.parseInt(match.group(3)), d = Integer.parseInt(match.group(4));
        int port = match.group(5) == null ? 9978 : Integer.parseInt(match.group(5));
        if (b > 255 || c > 255 || d > 255 || port == 0 || port > 65535) return null;
        if (a != 10 && !(a == 172 && b >= 16 && b <= 31) && !(a == 192 && b == 168)) return null;
        return a + "." + b + "." + c + "." + d + ":" + port;
    }
}
