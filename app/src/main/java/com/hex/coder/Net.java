package com.hex.coder;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;

final class Net {

    private Net() {
    }

    static boolean isOnline(Context context) {
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return true;
        NetworkInfo info = cm.getActiveNetworkInfo();
        return info != null && info.isConnected();
    }
}
