package app.spotifybyd.extension.cluster;

import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.MediaMetadata;
import android.media.browse.MediaBrowser;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;

/**
 * "Song on the BYD instrument cluster": shows the song Spotify or YouTube Music plays, its state and its progress on
 * the BYD instrument cluster. Ported from BYD Multi Patcher's direct cluster relay (MIT, see NOTICE), which found BYD's API and values.
 * <p>
 * Runs in the music app's own process: it connects to the app's own player (Spotify's SpotifyMediaBrowserService,
 * YouTube Music's MusicBrowserService, found as the app's media browser service), follows its media session, and sends the title, play / pause / stop and the progress (0-100 %) to BYD's
 * BYDAutoInstrumentDevice, as BYD's own Spotify did (music source 18). Nothing is sent outside the car.
 * <p>
 * Logcat tag: {@code SpotifyBydCluster}.
 */
public final class ClusterRelay {
    private static final String TAG = "SpotifyBydCluster";
    private static final String SERVICE = "com.spotify.mediabrowserservice.mediabrowserservice.SpotifyMediaBrowserService";
    private static final String BYD_DEVICE = "android.hardware.bydauto.instrument.BYDAutoInstrumentDevice";
    private static final String OEM_PACKAGE = "com.byd.data.collect";
    private static final long CONNECT_RETRY_MS = 3_000L;
    private static final long PROGRESS_TICK_MS = 1_000L;
    private static final int BYD_MUSIC_PLAY = 1, BYD_MUSIC_PAUSE = 2, BYD_MUSIC_STOP = 3;

    private static ClusterRelay instance;

    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private MediaBrowser browser;
    private MediaController controller;
    private int generation;

    private Object device;
    private Class<?> deviceClass;
    private boolean deviceTried;
    private boolean sourceSent;
    private String lastTitle;
    private int lastState = Integer.MIN_VALUE;
    private int lastProgress = Integer.MIN_VALUE;

    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            sync();
        }

        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            sync();
        }

        @Override
        public void onSessionDestroyed() {
            reconnectLater();
        }
    };

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            sync();
            handler.postDelayed(this, PROGRESS_TICK_MS);
        }
    };

    private ClusterRelay(Context context) {
        this.context = context;
    }

    /** Starts the relay once per process (main thread). */
    static void start(Context context) {
        if (instance != null || context == null) return;
        if (!isByd(context)) {
            Log.i(TAG, "Not a BYD head unit: no instrument cluster relay");
            return;
        }
        instance = new ClusterRelay(context);
        instance.handler.post(instance::connect);
    }

    /**
     * Injection point: the start of Spotify's onGetRoot (package, user id). Spotify serves only the apps on its list.
     * Spotify 9.2 gives no player root to itself (com.spotify.music), so Spotify itself (this relay) asks as Waze, a
     * navigation app on the list (as Maps' Live card does), which only reads the song and its state.
     */
    public static String callerName(String name, int uid) {
        return uid == Process.myUid() ? CONNECT_AS : name;
    }

    private static final String CONNECT_AS = "com.waze";

    /**
     * Injection point: the start of Spotify's player caller check (user id, package). True for Spotify itself (this
     * relay): Spotify's list checks its original signature, which a patched app no longer has.
     */
    public static boolean selfCaller(int uid) {
        return uid == Process.myUid();
    }

    /** BYD's instrument API is there (its class, or BYD's data collection app that has it). */
    private static boolean isByd(Context context) {
        try {
            Class.forName(BYD_DEVICE, false, context.getClassLoader());
            return true;
        } catch (Throwable ignored) {
        }
        try {
            context.getPackageManager().getApplicationInfo(OEM_PACKAGE, 0);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Spotify's SpotifyMediaBrowserService, else the app's own media browser service (YouTube Music's). */
    private ComponentName playerService() {
        String self = context.getPackageName();
        try {
            Class.forName(SERVICE, false, context.getClassLoader());
            return new ComponentName(self, SERVICE);
        } catch (Throwable ignored) {
        }
        try {
            Intent intent = new Intent("android.media.browse.MediaBrowserService").setPackage(self);
            List<ResolveInfo> services = context.getPackageManager().queryIntentServices(intent, 0);
            if (services != null) {
                for (ResolveInfo r : services) {
                    if (r.serviceInfo != null) return new ComponentName(self, r.serviceInfo.name);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Could not find the player", t);
        }
        return null;
    }

    /**
     * Injection point (YouTube Music): the start of its player allowlist check. True for the app itself (this relay).
     * [caller]'s toString() is the calling package's name.
     */
    public static boolean allowCaller(Object caller) {
        try {
            ClusterRelay relay = instance;
            return caller != null && relay != null && relay.context.getPackageName().equals(caller.toString());
        } catch (Throwable t) {
            return false;
        }
    }

    private void connect() {
        handler.removeCallbacksAndMessages(null);
        drop();
        final int current = ++generation;
        final MediaBrowser[] holder = new MediaBrowser[1];
        ComponentName service = playerService();
        if (service == null) {
            Log.w(TAG, "No player (media browser service) in " + context.getPackageName());
            return;
        }
        holder[0] = new MediaBrowser(context, service,
                new MediaBrowser.ConnectionCallback() {
                    @Override
                    public void onConnected() {
                        if (current != generation) return;
                        try {
                            controller = new MediaController(context, holder[0].getSessionToken());
                            controller.registerCallback(callback, handler);
                            Log.i(TAG, "Connected to Spotify's player");
                            failures = 0;
                            handler.removeCallbacks(tick);
                            handler.post(tick);
                        } catch (Throwable t) {
                            Log.w(TAG, "Spotify's player has no session", t);
                            reconnectLater();
                        }
                    }

                    @Override
                    public void onConnectionSuspended() {
                        if (current == generation) reconnectLater();
                    }

                    @Override
                    public void onConnectionFailed() {
                        if (current != generation) return;
                        Log.w(TAG, "Spotify's player refused the connection");
                        reconnectLater();
                    }
                }, null);
        browser = holder[0];
        try {
            browser.connect();
        } catch (Throwable t) {
            Log.w(TAG, "Could not connect to Spotify's player", t);
            reconnectLater();
        }
    }

    private int failures;

    private void reconnectLater() {
        generation++;
        handler.removeCallbacksAndMessages(null);
        drop();
        // 3 s, then longer after each failure in a row (up to a minute), so a refusing player isn't asked every 3 s.
        long delay = Math.min(CONNECT_RETRY_MS << Math.min(failures, 5), 60_000L);
        failures++;
        handler.postDelayed(this::connect, delay);
    }

    private void drop() {
        MediaController c = controller;
        controller = null;
        if (c != null) {
            try {
                c.unregisterCallback(callback);
            } catch (Throwable ignored) {
            }
        }
        MediaBrowser b = browser;
        browser = null;
        if (b != null) {
            try {
                b.disconnect();
            } catch (Throwable ignored) {
            }
        }
    }

    private void sync() {
        MediaController c = controller;
        if (c == null) return;
        MediaMetadata metadata = null;
        PlaybackState state = null;
        try {
            metadata = c.getMetadata();
            state = c.getPlaybackState();
        } catch (Throwable ignored) {
        }

        if (metadata != null) {
            String title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE);
            if (!TextUtils.isEmpty(title) && !title.equals(lastTitle) && device()) {
                sendSource();
                if (call("sendMusicName", new Class<?>[]{String.class}, title) != null) lastTitle = title;
            }
        }
        if (state == null) return;
        int bydState = mapState(state.getState());
        if (bydState != 0 && bydState != lastState && device()) {
            sendSource();
            if (call("sendMusicState", new Class<?>[]{int.class}, bydState) != null) lastState = bydState;
        }
        if (metadata != null) {
            long duration = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION);
            if (duration > 0L) {
                int progress = (int) Math.max(0L, Math.min(100L, position(state) * 100L / duration));
                if (progress != lastProgress && device()
                        && call("sendMusicPlaybackProgress", new Class<?>[]{int.class}, progress) != null) {
                    lastProgress = progress;
                }
            }
        }
    }

    private static long position(PlaybackState state) {
        long position = Math.max(0L, state.getPosition());
        if (state.getState() == PlaybackState.STATE_PLAYING && state.getPlaybackSpeed() != 0f) {
            long updated = state.getLastPositionUpdateTime();
            if (updated > 0L) {
                position += (long) (Math.max(0L, SystemClock.elapsedRealtime() - updated) * state.getPlaybackSpeed());
            }
        }
        return position;
    }

    private static int mapState(int state) {
        switch (state) {
            case PlaybackState.STATE_PLAYING:
                return BYD_MUSIC_PLAY;
            case PlaybackState.STATE_PAUSED:
            case PlaybackState.STATE_BUFFERING:
            case PlaybackState.STATE_CONNECTING:
                return BYD_MUSIC_PAUSE;
            case PlaybackState.STATE_NONE:
            case PlaybackState.STATE_STOPPED:
            case PlaybackState.STATE_ERROR:
                return BYD_MUSIC_STOP;
            default:
                return 0;
        }
    }

    private boolean device() {
        if (device != null && deviceClass != null) return true;
        if (deviceTried) return false;
        deviceTried = true;
        try {
            deviceClass = loadBydClass();
            Method getInstance = deviceClass.getMethod("getInstance", Context.class);
            device = getInstance.invoke(null, new InstrumentContext(context));
            if (device == null) throw new IllegalStateException("no instrument device");
            sourceSent = false;
            Log.i(TAG, "BYD instrument cluster connected");
            return true;
        } catch (Throwable t) {
            device = null;
            deviceClass = null;
            Log.w(TAG, "BYD instrument cluster unavailable: " + describe(t));
            return false;
        }
    }

    private Class<?> loadBydClass() throws Exception {
        try {
            return Class.forName(BYD_DEVICE, true, context.getClassLoader());
        } catch (ClassNotFoundException missing) {
            ApplicationInfo info = context.getPackageManager().getApplicationInfo(OEM_PACKAGE, 0);
            if ((info.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) == 0) {
                throw new SecurityException("BYD's provider package is not a system app");
            }
            Context oem = context.createPackageContext(OEM_PACKAGE,
                    Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY);
            return Class.forName(BYD_DEVICE, true, oem.getClassLoader());
        }
    }

    /**
     * The music source to set on the cluster first (BYD's MUSIC_SOURCE_* numbers, 1-26), or 0 to set none. 0 by default:
     * some clusters (BYD Destroyer 05) hide the music line for Spotify's own source (18); with none set they show the
     * song under the source set last (the radio's). The patch's "Music source" option returns its number here.
     */
    private static int musicSource() {
        return 0;
    }

    private void sendSource() {
        int source = musicSource();
        if (sourceSent || source <= 0) return;
        if (call("sendMusicSource", new Class<?>[]{int.class}, source) != null) sourceSent = true;
    }

    private Integer call(String name, Class<?>[] types, Object... args) {
        if (device == null || deviceClass == null) return null;
        try {
            Object raw = deviceClass.getMethod(name, types).invoke(device, args);
            return raw instanceof Number ? ((Number) raw).intValue() : 0;
        } catch (Throwable t) {
            Throwable cause = unwrap(t);
            Log.w(TAG, "BYD " + name + " failed: " + describe(cause));
            if (cause instanceof SecurityException) {
                // Denied for good: stop asking.
                device = null;
                deviceClass = null;
                deviceTried = true;
            }
            return null;
        }
    }

    private static Throwable unwrap(Throwable error) {
        Throwable cause = error;
        while ((cause instanceof InvocationTargetException || cause instanceof ExceptionInInitializerError)
                && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }

    private static String describe(Throwable error) {
        Throwable t = unwrap(error);
        String message = t.getMessage();
        return t.getClass().getSimpleName() + (TextUtils.isEmpty(message) ? "" : ": " + message);
    }

    /**
     * BYD's SDK checks the instrument permissions on the Context given to getInstance(). Only those client-side checks
     * pass here; BYD's service still enforces its own.
     */
    private static final class InstrumentContext extends ContextWrapper {
        InstrumentContext(Context base) {
            super(base);
        }

        private static boolean instrument(String permission) {
            return "android.permission.BYDAUTO_INSTRUMENT_COMMON".equals(permission)
                    || "android.permission.BYDAUTO_INSTRUMENT_GET".equals(permission)
                    || "android.permission.BYDAUTO_INSTRUMENT_SET".equals(permission);
        }

        @Override
        public int checkPermission(String permission, int pid, int uid) {
            return instrument(permission) ? PackageManager.PERMISSION_GRANTED : super.checkPermission(permission, pid, uid);
        }

        @Override
        public int checkCallingPermission(String permission) {
            return instrument(permission) ? PackageManager.PERMISSION_GRANTED : super.checkCallingPermission(permission);
        }

        @Override
        public int checkCallingOrSelfPermission(String permission) {
            return instrument(permission) ? PackageManager.PERMISSION_GRANTED
                    : super.checkCallingOrSelfPermission(permission);
        }

        @Override
        public int checkSelfPermission(String permission) {
            return instrument(permission) ? PackageManager.PERMISSION_GRANTED : super.checkSelfPermission(permission);
        }

        @Override
        public void enforcePermission(String permission, int pid, int uid, String message) {
            if (!instrument(permission)) super.enforcePermission(permission, pid, uid, message);
        }

        @Override
        public void enforceCallingPermission(String permission, String message) {
            if (!instrument(permission)) super.enforceCallingPermission(permission, message);
        }

        @Override
        public void enforceCallingOrSelfPermission(String permission, String message) {
            if (!instrument(permission)) super.enforceCallingOrSelfPermission(permission, message);
        }
    }
}
