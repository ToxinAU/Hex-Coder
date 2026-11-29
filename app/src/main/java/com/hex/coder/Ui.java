package com.hex.coder;

import android.app.Activity;
import android.view.View;

final class Ui {

    private Ui() {
    }

    /** Wires the toolbar's back arrow (if the screen has one) to the activity's back action. */
    static void bindBack(Activity activity) {
        View back = activity.findViewById(R.id.btnBack);
        if (back != null) back.setOnClickListener(v -> activity.onBackPressed());
    }
}
