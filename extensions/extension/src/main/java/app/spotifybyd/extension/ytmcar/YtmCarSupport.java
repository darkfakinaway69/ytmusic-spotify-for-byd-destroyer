package app.spotifybyd.extension.ytmcar;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Settings;
import android.util.Log;

/**
 * Runtime side of "MicroG-RE support" for YouTube Music (Android Automotive): says what is missing when MicroG-RE
 * (ReVanced GmsCore) is not installed or turned off. Ported from google-maps-automotive-for-byd-destroyer's MapsSupport.
 */
@SuppressWarnings("unused")
public final class YtmCarSupport {
    private static final String TAG = "YtmCarMicroG";
    public static final String MICROG = "app.revanced.android.gms";

    private static boolean checked;

    private YtmCarSupport() {
    }

    /** Injection point: the sign-in screen opening. Once per process. */
    public static void checkMicroG(Activity activity) {
        if (checked || activity == null) return;
        checked = true;
        try {
            PackageManager packages = activity.getPackageManager();
            boolean installed;
            boolean enabled = true;
            try {
                enabled = packages.getApplicationInfo(MICROG, 0).enabled;
                installed = true;
            } catch (PackageManager.NameNotFoundException missing) {
                installed = false;
            }
            if (!installed) {
                show(activity, "MicroG-RE is not installed",
                        "YouTube Music needs MicroG-RE (" + MICROG + ") to sign in. Install MicroG-RE, then open "
                                + "YouTube Music sign-in again.", null);
            } else if (!enabled) {
                show(activity, "MicroG-RE is turned off",
                        "YouTube Music needs MicroG-RE to sign in. Turn MicroG-RE on in Settings > Apps.",
                        new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", MICROG, null))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            }
        } catch (Throwable error) {
            Log.w(TAG, "MicroG-RE check", error);
        }
    }

    private static void show(Activity activity, String title, String message, Intent action) {
        Log.w(TAG, title + ": " + message);
        activity.runOnUiThread(() -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            AlertDialog.Builder dialog = new AlertDialog.Builder(activity)
                    .setTitle(title)
                    .setMessage(message)
                    .setNegativeButton(android.R.string.ok, null);
            if (action != null) {
                dialog.setPositiveButton("Open settings", (d, which) -> {
                    try {
                        activity.startActivity(action);
                    } catch (ActivityNotFoundException ignored) {
                        // No settings screen on this head unit.
                    }
                });
            }
            dialog.show();
        });
    }
}
