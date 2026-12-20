package android.app;

/**
 * Hand-written Android 10 stand-in for android.app.AppOpsManager.OnOpActiveChangedListener (API 30): YouTube Music implements or extends it, so it must exist for
 * those classes to load. Newer Android ignores it and uses its own. Not generated: keep when regenerating.
 */
public interface AppOpsManager$OnOpActiveChangedListener {
    void onOpActiveChanged(String op, int uid, String packageName, boolean active);
}
