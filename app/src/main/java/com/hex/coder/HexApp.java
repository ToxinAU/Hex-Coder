package com.hex.coder;

import android.app.Application;

import androidx.appcompat.app.AppCompatDelegate;

public class HexApp extends Application {

    /** 0 = follow the system, 1 = light, 2 = dark. */
    static int nightMode(int setting) {
        if (setting == 1) return AppCompatDelegate.MODE_NIGHT_NO;
        if (setting == 2) return AppCompatDelegate.MODE_NIGHT_YES;
        return AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        int theme = getSharedPreferences("hexcoder", MODE_PRIVATE).getInt("theme", 0);
        AppCompatDelegate.setDefaultNightMode(nightMode(theme));
    }
}
