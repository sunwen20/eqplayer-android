package com.local.eqplayer;

import android.app.Application;

public class EqApp extends Application {

    public static EqEngine engine;

    public static class Track {
        public String title = "";
        public String artist = "";
        public String uri = "";
        public int durationMs = 0;
    }

    public static Track current = new Track();

    @Override
    public void onCreate() {
        super.onCreate();
        engine = new EqEngine(this);
    }
}
