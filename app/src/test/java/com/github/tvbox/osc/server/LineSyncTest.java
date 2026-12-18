package com.github.tvbox.osc.server;

import com.github.tvbox.osc.util.HistoryHelper;
import com.github.tvbox.osc.util.LineHistory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;

public final class LineSyncTest {
    public static void main(String[] args) {
        String current = "https://example.org/a?x=1&y=2";
        String other = "http://192.168.1.5:8080/b";
        String old = "https://example.org/old";
        LineHistory.Entry first = new LineHistory.Entry("当前", current, "ignored");
        LineHistory.Entry second = new LineHistory.Entry("备用", other, "ignored");
        String payload = LineSync.encode(current, null, Arrays.asList(second, first, second,
                new LineHistory.Entry("本地", "file:///local", "")));
        check(!payload.contains("ignored"));
        ArrayList<String> decoded = LineSync.decode(payload);
        check(decoded.equals(Arrays.asList("当前\t" + current, "备用\t" + other)));
        String all = LineSync.encodeList(current, Arrays.asList("备用\t" + other, "当前\t" + current,
                "重复\t" + other, "本地\tfile:///local"));
        check(LineSync.decode(all).equals(decoded));
        check(LineSync.decode(LineSync.encodeList(current, Collections.emptyList())).size() == 1);
        String localName = HistoryHelper.buildApiLine("电视", other);
        ArrayList<String> merged = LineSync.merge(Collections.singletonList(localName), old, decoded);
        check(merged.size() == 3 && merged.get(0).equals(localName));
        check(HistoryHelper.getApiLineUrl(merged.get(2)).equals(old));
        check(merged.equals(LineSync.merge(merged, current, decoded)));

        for (String invalid : Arrays.asList("file:///local", "clan://host/a", "http://localhost/a",
                "http://127.0.0.1/a", "http://[::1]/a", "https://user@example.org", current + ";pk;data")) {
            check(LineSync.encode(invalid, null, Collections.singletonList(first)) == null);
            check(LineSync.decode("[[\"a\",\"" + current + "\"],[\"b\",\"" + invalid + "\"]]") == null);
        }
        check(LineSync.decode("[[\"a\\tb\",\"" + current + "\"]]") == null);
        check(LineSync.decode("[]") == null);
        check(LineSync.decode("[null]") == null);
        check(LineSync.decode("{") == null);
    }

    private static void check(boolean passed) {
        if (!passed) throw new AssertionError();
    }
}
