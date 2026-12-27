package app.spotifybyd.extension.widget;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.browse.MediaBrowser;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * YouTube Music's own player, as the widgets see it: what it plays ([now]), and their buttons. It connects to the app's
 * media browser service, like Android Auto does; that also starts the player when the app isn't running.
 */
final class Player {
    private static final String LIKE = "thumbs_up_action", SHUFFLE = "shuffle_action", REPEAT = "loop_mode_action";
    private static final long RETRY_MS = 3_000, TAP_WAITS_MS = 15_000, COVER_WAIT_MS = 1_200, STARTS_WITHIN_MS = 3_500, STUCK_MS = 1_000;

    final Now now = new Now();
    private final Context context;
    private final Handler work;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Saved saved;
    private final Runnable changed;

    /** Which connection is the current one (all threads); older ones are ignored. */
    private volatile int generation;
    private volatile MediaBrowser browser;
    private MediaController controller;
    private boolean wanted;
    private int failures;

    private MediaMetadata metadata;
    private PlaybackState state;
    private List<MediaSession.QueueItem> queue = Collections.emptyList();
    /** The song in [now], when it began without a cover, and the song that was saved. */
    private String song;
    private long coverMissingSince;
    private String savedSong;

    /** A tap on play that didn't lead to playing yet. */
    private boolean playAsked;

    private String waitingAction, waitingValue;
    private long waitingSince;

    Player(Context context, Handler work, Saved saved, Runnable changed) {
        this.context = context;
        this.work = work;
        this.saved = saved;
        this.changed = changed;
    }

    void connect() {
        wanted = true;
        if (browser == null) open();
    }

    void disconnect() {
        wanted = false;
        close();
    }

    private void open() {
        final int mine = ++generation;
        main.post(() -> {
            if (mine != generation) return;
            ComponentName service = service();
            if (service == null) {
                Log.w(MusicWidgets.TAG, "No player in " + context.getPackageName());
                return;
            }
            final MediaBrowser[] made = new MediaBrowser[1];
            made[0] = new MediaBrowser(context, service, new MediaBrowser.ConnectionCallback() {
                @Override
                public void onConnected() {
                    if (mine != generation) return;
                    MediaSession.Token token = made[0].getSessionToken();
                    work.post(() -> connected(mine, token));
                }

                @Override
                public void onConnectionSuspended() {
                    work.post(() -> lost(mine));
                }

                @Override
                public void onConnectionFailed() {
                    Log.w(MusicWidgets.TAG, "The player refused the connection");
                    work.post(() -> lost(mine));
                }
            }, null);
            browser = made[0];
            try {
                made[0].connect();
            } catch (Throwable t) {
                Log.w(MusicWidgets.TAG, "Could not connect to the player", t);
                work.post(() -> lost(mine));
            }
        });
    }

    private ComponentName service() {
        Intent i = new Intent("android.media.browse.MediaBrowserService").setPackage(context.getPackageName());
        List<ResolveInfo> found = context.getPackageManager().queryIntentServices(i, 0);
        for (ResolveInfo r : found) {
            if (r.serviceInfo != null) return new ComponentName(context.getPackageName(), r.serviceInfo.name);
        }
        return null;
    }

    private void connected(int mine, MediaSession.Token token) {
        if (mine != generation) return;
        try {
            controller = new MediaController(context, token);
            controller.registerCallback(callback, work);
            metadata = controller.getMetadata();
            state = controller.getPlaybackState();
            queue(controller.getQueue());
            failures = 0;
            Log.i(MusicWidgets.TAG, "Connected to the player");
            read();
            if (waitingAction != null && MusicWidgets.now() - waitingSince < TAP_WAITS_MS) act(waitingAction, waitingValue);
            waitingAction = null;
        } catch (Throwable t) {
            Log.w(MusicWidgets.TAG, "The player has no session", t);
            lost(mine);
        }
    }

    private void lost(int mine) {
        if (mine != generation) return;
        close();
        now.playing = false;
        changed.run();
        if (!wanted) return;
        // 3 s, then longer after each failure in a row, up to a minute.
        long delay = Math.min(RETRY_MS << Math.min(failures++, 5), 60_000);
        final int next = generation;
        work.postDelayed(() -> {
            if (wanted && next == generation) open();
        }, delay);
    }

    private void close() {
        generation++;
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
        if (b != null) main.post(() -> {
            try {
                b.disconnect();
            } catch (Throwable ignored) {
            }
        });
    }

    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override
        public void onMetadataChanged(MediaMetadata m) {
            metadata = m;
            read();
        }

        @Override
        public void onPlaybackStateChanged(PlaybackState s) {
            state = s;
            read();
        }

        @Override
        public void onQueueChanged(List<MediaSession.QueueItem> q) {
            queue(q);
            read();
        }

        @Override
        public void onSessionDestroyed() {
            lost(generation);
        }
    };

    private void queue(List<MediaSession.QueueItem> q) {
        queue = q == null ? Collections.emptyList() : new ArrayList<>(q);
    }

    private final Runnable readAgain = this::read;

    /** What the player says now, into [now]. */
    private void read() {
        work.removeCallbacks(readAgain);
        if (controller == null) return;
        int s = state == null ? PlaybackState.STATE_NONE : state.getState();
        // Between songs it is briefly loading: that counts as playing if it was.
        boolean between = s == PlaybackState.STATE_BUFFERING || s == PlaybackState.STATE_CONNECTING || s == PlaybackState.STATE_SKIPPING_TO_NEXT
                || s == PlaybackState.STATE_SKIPPING_TO_PREVIOUS || s == PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM;
        if (s == PlaybackState.STATE_PLAYING) playAsked = false;
        now.playing = s == PlaybackState.STATE_PLAYING || between && now.playing;
        actions();

        String title = text(MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        if (title == null) {
            // Nothing loaded: the last song stays, to be played again.
            now.duration = 0;
            now.position = 0;
            now.next = Collections.emptyList();
            changed.run();
            return;
        }
        String artist = text(MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        if (artist == null) artist = "";
        Bitmap cover = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (cover == null) cover = metadata.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (cover == null) cover = metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        String key = title + "\n" + artist;
        if (cover == null) {
            // The cover comes a moment after the title. Waiting for it looks better than an empty place in between.
            if (coverMissingSince == 0) coverMissingSince = MusicWidgets.now();
            long left = coverMissingSince + COVER_WAIT_MS - MusicWidgets.now();
            if (left > 0) {
                work.postDelayed(readAgain, left);
                if (!key.equals(song) && now.title != null) {
                    changed.run();
                    return;
                }
            }
        } else {
            coverMissingSince = 0;
        }
        // The song kept from last time counts as the same one, so its cover stays when there is no internet.
        boolean other = !key.equals(song) && !(song == null && title.equals(now.title) && artist.equals(now.artist));
        song = key;
        now.title = title;
        now.artist = artist;
        // The same cover comes again and again as a new picture: the first one stays, so nothing is drawn again.
        if (other || cover != null) {   // else what findCover() found stays
            if (cover == null || now.cover == null || !cover.sameAs(now.cover)) now.cover = cover;
        }
        now.duration = Math.max(0, metadata.getLong(MediaMetadata.METADATA_KEY_DURATION));
        now.next = next();
        if (cover != null && !key.equals(savedSong)) {
            savedSong = key;
            saved.song(title, artist, cover);
        }
        changed.run();
    }

    private String text(String key, String or) {
        if (metadata == null) return null;
        CharSequence s = metadata.getText(key);
        if (s == null || s.length() == 0) s = metadata.getText(or);
        return s == null || s.length() == 0 ? null : s.toString();
    }

    /** Like, shuffle and repeat: whether they are on shows in the names of their icons, in every language. */
    private void actions() {
        now.canLike = now.canShuffle = now.canRepeat = false;
        if (state == null) return;
        for (PlaybackState.CustomAction a : state.getCustomActions()) {
            String icon = "";
            try {
                icon = context.getResources().getResourceEntryName(a.getIcon());
            } catch (Throwable ignored) {
            }
            switch (a.getAction()) {
                case LIKE:
                    now.canLike = true;
                    now.liked = icon.contains("fill");
                    break;
                case SHUFFLE:
                    now.canShuffle = true;
                    now.shuffled = !icon.isEmpty() && !icon.endsWith("off");
                    break;
                case REPEAT:
                    now.canRepeat = true;
                    now.repeat = icon.isEmpty() || icon.endsWith("off") ? Now.REPEAT_OFF : icon.endsWith("one") ? Now.REPEAT_ONE : Now.REPEAT_ALL;
                    break;
                default:
            }
        }
    }

    /** The queue after the song that plays. */
    private List<Now.Item> next() {
        long playing = state == null ? -1 : state.getActiveQueueItemId();
        int from = 0;
        for (int i = 0; i < queue.size(); i++) {
            if (queue.get(i).getQueueId() == playing) from = i + 1;
        }
        List<Now.Item> out = new ArrayList<>();
        for (MediaSession.QueueItem q : queue.subList(from, queue.size())) {
            MediaDescription d = q.getDescription();
            if (d.getTitle() == null) continue;
            Now.Item item = new Now.Item();
            item.title = d.getTitle().toString();
            item.subtitle = d.getSubtitle() == null ? "" : d.getSubtitle().toString();
            item.art = d.getIconUri() == null ? null : d.getIconUri().toString();
            item.queueId = q.getQueueId();
            out.add(item);
        }
        return out;
    }

    /** A song without a cover (YouTube Music doesn't look for it again after the internet was gone): the queue has its address. */
    void findCover(Now.Covers covers) {
        if (now.cover != null || song == null || MusicWidgets.now() - coverMissingSince < COVER_WAIT_MS) return;
        for (MediaSession.QueueItem q : queue) {
            MediaDescription d = q.getDescription();
            if (d.getIconUri() == null || d.getTitle() == null || !d.getTitle().toString().equals(now.title)) continue;
            now.cover = covers.get(d.getIconUri().toString());
            return;
        }
    }

    long position() {
        if (state == null || controller == null || song == null) return 0;
        long at = Math.max(0, state.getPosition());
        if (state.getState() == PlaybackState.STATE_PLAYING && state.getLastPositionUpdateTime() > 0) {
            at += (long) ((MusicWidgets.now() - state.getLastPositionUpdateTime()) * state.getPlaybackSpeed());
        }
        return now.duration > 0 ? Math.min(at, now.duration) : at;
    }

    // ---- The buttons ----

    void tap(String action, String value) {
        if (controller != null) {
            act(action, value);
            return;
        }
        // The player isn't connected yet (YouTube Music was closed): as soon as it is.
        waitingAction = action;
        waitingValue = value;
        waitingSince = MusicWidgets.now();
        if (browser == null) open();
    }

    private void act(String action, String value) {
        MediaController.TransportControls c = controller.getTransportControls();
        try {
            switch (action == null ? "" : action) {
                case Layouts.PLAY:
                    if (now.playing) {
                        c.pause();
                        playAsked = false;
                        show(false);
                    } else {
                        play(c);
                    }
                    break;
                case Layouts.NEXT:
                    c.skipToNext();
                    break;
                case Layouts.PREVIOUS:
                    c.skipToPrevious();
                    break;
                case Layouts.LIKE:
                    c.sendCustomAction(LIKE, null);
                    break;
                case Layouts.SHUFFLE:
                    c.sendCustomAction(SHUFFLE, null);
                    break;
                case Layouts.REPEAT:
                    c.sendCustomAction(REPEAT, null);
                    break;
                case Layouts.QUEUE:
                    jump(c, value);
                    break;
                case Layouts.PICK: {
                    int space = value.indexOf(' ');
                    String video = value.substring(0, space), list = value.substring(space + 1);
                    Uri.Builder u = Uri.parse("https://music.youtube.com/watch").buildUpon();
                    if (!video.isEmpty()) u.appendQueryParameter("v", video);
                    if (!list.isEmpty()) u.appendQueryParameter("list", list);
                    c.playFromUri(u.build(), null);
                    break;
                }
                default:
            }
        } catch (Throwable t) {
            Log.w(MusicWidgets.TAG, "The button " + action + " failed", t);
        }
    }

    private void play(MediaController.TransportControls c) {
        // YouTube Music ignores "play" after a start that failed (no internet yet, right after the car starts): when the
        // last tap never got it playing, this one gets it going another way.
        final boolean stuck = playAsked;
        playAsked = true;
        c.play();
        show(true);
        final String again = now.title != null ? (now.title + " " + now.artist).trim() : null;
        work.postDelayed(() -> {
            // An empty player (after a restart) has nothing to go on with either: then the last song by its name.
            int s = state == null ? PlaybackState.STATE_NONE : state.getState();
            boolean loaded = text(MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE) != null;
            if (controller == null || again == null || !playAsked || loaded && !stuck) return;
            if (s == PlaybackState.STATE_PLAYING || s == PlaybackState.STATE_BUFFERING || s == PlaybackState.STATE_CONNECTING || inCall()) return;
            if (queue.size() > 1) {
                // The queue is still there. Its song can't be loaded again, not even by its number, but the next one can.
                Log.i(MusicWidgets.TAG, "Nothing plays: going on with the next song");
                controller.getTransportControls().skipToNext();
                return;
            }
            Log.i(MusicWidgets.TAG, "Nothing plays: looking for the last song");
            controller.getTransportControls().playFromSearch(again, new Bundle());
        }, stuck ? STUCK_MS : STARTS_WITHIN_MS);
    }

    /** During a call music can't start, and that is right. */
    private boolean inCall() {
        AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        return audio != null && audio.getMode() != AudioManager.MODE_NORMAL;
    }

    /** The button changes at once; what the player really does follows, and is looked at again if it says nothing. */
    private void show(boolean playing) {
        now.playing = playing;
        changed.run();
        work.postDelayed(() -> {
            if (controller == null) return;
            state = controller.getPlaybackState();
            if (state == null || state.getState() != PlaybackState.STATE_BUFFERING) now.playing = false;
            read();
        }, STARTS_WITHIN_MS + 2_500);
    }

    /** To a song of the queue. Its number changes with the queue, so the title is checked, and looked for if it moved. */
    private void jump(MediaController.TransportControls c, String value) {
        int space = value.indexOf(' ');
        long id = Long.parseLong(value.substring(0, space));
        String title = value.substring(space + 1);
        long found = -1;
        for (MediaSession.QueueItem q : queue) {
            if (!Objects.equals(title, String.valueOf(q.getDescription().getTitle()))) continue;
            if (found == -1 || q.getQueueId() == id) found = q.getQueueId();
        }
        if (found != -1) c.skipToQueueItem(found);
    }
}
