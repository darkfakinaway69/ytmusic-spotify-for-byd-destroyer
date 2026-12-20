package android.os;

/**
 * Hand-written Android 10 stand-in for android.os.OutcomeReceiver (API 31): YouTube Music implements or extends it, so it must exist for
 * those classes to load. Newer Android ignores it and uses its own. Not generated: keep when regenerating.
 */
public interface OutcomeReceiver<R, E extends Throwable> {
    void onResult(R result);

    default void onError(E error) {
    }
}
