package android.content.pm;

/**
 * Hand-written Android 10 stand-in for android.content.pm.PackageManager.OnChecksumsReadyListener (API 31): YouTube Music implements or extends it, so it must exist for
 * those classes to load. Newer Android ignores it and uses its own. Not generated: keep when regenerating.
 */
public interface PackageManager$OnChecksumsReadyListener {
    void onChecksumsReady(java.util.List<android.content.pm.ApkChecksum> checksums);
}
