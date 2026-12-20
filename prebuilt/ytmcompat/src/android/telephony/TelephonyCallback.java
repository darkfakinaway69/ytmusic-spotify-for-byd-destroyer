package android.telephony;

/**
 * Hand-written Android 10 stand-in for android.telephony.TelephonyCallback (API 31): YouTube Music implements or extends it, so it must exist for
 * those classes to load. Newer Android ignores it and uses its own. Not generated: keep when regenerating.
 */
public class TelephonyCallback {
    public TelephonyCallback() {
    }

    public interface DisplayInfoListener {
        void onDisplayInfoChanged(android.telephony.TelephonyDisplayInfo telephonyDisplayInfo);
    }
}
