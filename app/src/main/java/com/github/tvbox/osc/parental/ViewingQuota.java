package com.github.tvbox.osc.parental;

final class ViewingQuota {
    private final long limit;
    private long used;
    private int day;
    private long updatedAt;
    private boolean playing;

    ViewingQuota(long used, long limit, int day) {
        this.used = used;
        this.limit = limit;
        this.day = day;
    }

    void update(long now, int today, boolean isPlaying) {
        if (today > day) {
            day = today;
            used = 0;
        } else if (playing) {
            used = Math.min(limit, used + Math.max(0, now - updatedAt));
        }
        playing = isPlaying;
        updatedAt = now;
    }

    long used() {
        return used;
    }

    int day() {
        return day;
    }

    boolean locked() {
        return used >= limit;
    }
}
