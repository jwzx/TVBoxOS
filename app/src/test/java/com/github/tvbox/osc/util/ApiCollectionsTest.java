package com.github.tvbox.osc.util;

import java.util.ArrayList;

public final class ApiCollectionsTest {
    public static void main(String[] args) {
        ArrayList<ApiCollections.Entry> saved = new ArrayList<>();
        ApiCollections.addDefaults(saved);
        check(saved.size() == 2);
        check(saved.get(0).url.equals(ApiCollections.GITEE));
        check(saved.get(1).url.equals(ApiCollections.GITHUB));
        check(ApiCollections.alternative(saved.get(0).url).equals(saved.get(1).url));
        check(ApiCollections.alternative(saved.get(1).url).equals(saved.get(0).url));

        saved.remove(0);
        saved.get(0).name = "My mirror";
        ApiCollections.Entry custom = new ApiCollections.Entry("Custom", "https://example.com/my.json");
        saved.add(0, custom);
        ApiCollections.addDefaults(saved);
        ApiCollections.addDefaults(saved);
        check(saved.size() == 3 && saved.get(0) == custom);
        check(saved.get(1).name.equals("My mirror"));
        check(saved.get(2).url.equals(ApiCollections.GITEE));
        check(ApiCollections.alternative(custom.url) == null);
    }

    private static void check(boolean passed) {
        if (!passed) throw new AssertionError();
    }
}
