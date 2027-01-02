package app.spotifybyd.extension.widget;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;

import java.util.HashSet;
import java.util.Set;

/** BYD Destroyer Launcher's colours, for the widgets on its pages; other launchers' widgets keep their own. */
final class LauncherLook {
    /** Sent by the launcher when its colours may have changed. */
    static final String CHANGED = "com.gil.byd.destroyer.launcher.COLORS";
    private static final Uri LOOK = Uri.parse("content://com.gil.byd.destroyer.launcher.look");
    /** How long its colours count: a launcher that tells this app when they change ({@code tells}) is hardly asked again, an older one now and then. */
    private static final long KEEP_MS = 10_000, KEEP_TOLD_MS = 600_000;

    private Look day, night;
    private final Set<Integer> widgets = new HashSet<>();
    private long asked;
    private boolean tells;

    /** Whether any widget here is on BYD Destroyer Launcher, so has colours that may change. */
    boolean shares() {
        return !widgets.isEmpty();
    }

    /** In how many ms its colours are worth asking for again. */
    long keeps() {
        return tells ? KEEP_TOLD_MS : KEEP_MS;
    }

    void forget() {
        asked = 0;
    }

    /** Asks the launcher if it's time to; true when its colours, or the widgets that share them, aren't the same any more. May wait for the launcher. */
    boolean changed(Context context) {
        if (asked != 0 && SystemClock.elapsedRealtime() - asked < keeps()) return false;
        Look dayBefore = day, nightBefore = night;
        Set<Integer> before = new HashSet<>(widgets);
        asked = SystemClock.elapsedRealtime();
        ask(context);
        return !before.equals(widgets) || !same(dayBefore, day) || !same(nightBefore, night);
    }

    private static boolean same(Look a, Look b) {
        return a == b || a != null && b != null && a.hash() == b.hash();
    }

    /** May wait for the launcher: not on the main thread. */
    Look of(Context context, int widget, boolean dark) {
        long now = SystemClock.elapsedRealtime();
        if (asked == 0 || now - asked >= keeps()) {
            asked = now;
            ask(context);
        }
        Look shared = widgets.contains(widget) ? dark ? night : day : null;
        return shared != null ? shared : dark ? Look.NIGHT : Look.DAY;
    }

    private void ask(Context context) {
        widgets.clear();
        tells = false;
        try {
            Bundle b = context.getContentResolver().call(LOOK, "colors", null, null);
            if (b == null) return;
            tells = b.getBoolean("tells");
            int[] ids = b.getIntArray("widgets");
            day = read(b.getBundle("day"));
            night = read(b.getBundle("night"));
            if (ids != null && day != null && night != null) for (int id : ids) widgets.add(id);
        } catch (Throwable ignored) {
            // Another launcher.
        }
    }

    private static Look read(Bundle b) {
        if (b == null) return null;
        for (String role : new String[]{"frame", "tile", "secondary_container", "primary", "on_primary", "on_surface", "on_surface_variant"}) {
            if (!b.containsKey(role)) return null;
        }
        return new Look(b.getInt("frame"), b.getInt("tile"), b.getInt("secondary_container"), b.getInt("primary"),
                b.getInt("on_primary"), b.getInt("on_surface"), b.getInt("on_surface_variant"));
    }
}
