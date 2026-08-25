package com.aireader.v1;

public class EmotionProfile {
    public final float rate;
    public final float pitch;
    public final float volume;
    public final long pauseMs;
    public final String label;

    public EmotionProfile(float rate, float pitch, float volume, long pauseMs, String label) {
        this.rate = rate;
        this.pitch = pitch;
        this.volume = volume;
        this.pauseMs = pauseMs;
        this.label = label;
    }
}
