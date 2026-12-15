package com.github.tvbox.osc.util;

import java.util.ArrayList;

public final class LineHistoryTest {
    public static void main(String[] args) {
        ArrayList<LineHistory.Entry> items = new ArrayList<>();
        for (int i = 0; i <= 30; i++) {
            LineHistory.prepend(items, new LineHistory.Entry("line", "url" + i, "source"));
        }
        check(items.size() == 30 && items.get(29).url.equals("url1"));
        LineHistory.prepend(items, new LineHistory.Entry("updated", "url1", "other"));
        check(items.size() == 30 && items.get(1).url.equals("url30"));
        check(items.get(0).source.equals("other") && items.get(0).name.equals("updated"));
        check(items.get(0).usedAt > 0);
        LineHistory.removeByUrl(items, "url1");
        LineHistory.removeByUrl(items, "url1");
        check(items.size() == 29 && items.get(0).url.equals("url30"));
    }

    private static void check(boolean passed) {
        if (!passed) throw new AssertionError();
    }
}
