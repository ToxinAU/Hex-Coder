package com.hex.coder;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;

import androidx.activity.result.ActivityResultLauncher;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

/** Access to shared storage, so projects can live in normal device folders. */
final class StorageAccess {

    private StorageAccess() {
    }

    static boolean has(Activity activity) {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        return ContextCompat.checkSelfPermission(activity, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** Asks for access: a permission dialog, or the "All files access" settings page. */
    static void request(Activity activity, ActivityResultLauncher<String[]> permissionLauncher) {
        if (Build.VERSION.SDK_INT >= 30) {
            new AlertDialog.Builder(activity)
                    .setTitle("Allow file access")
                    .setMessage("To open folders from your phone, turn on \"All files access\" "
                            + "for Hex Coder, then come back and tap again.")
                    .setPositiveButton("Open settings", (d, w) -> {
                        Intent intent = new Intent("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION",
                                Uri.parse("package:" + activity.getPackageName()));
                        try {
                            activity.startActivity(intent);
                        } catch (RuntimeException e) {
                            activity.startActivity(new Intent(
                                    "android.settings.MANAGE_ALL_FILES_ACCESS_PERMISSION"));
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        } else {
            permissionLauncher.launch(new String[]{
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE});
        }
    }
}
