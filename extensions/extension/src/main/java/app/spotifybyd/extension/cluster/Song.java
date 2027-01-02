package app.spotifybyd.extension.cluster;

import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.SystemClock;

/** What the player plays at one moment, in the words of the instrument cluster. */
final class Song {
    /** BYD's numbers for INSTRUMENT_MUSIC_STATE_SET. */
    static final int PLAYING = 1, PAUSED = 2, STOPPED = 3;

    /** Null when the player hasn't named a song yet. */
    final String title;
    final int state;
    /** 0-100, 0 when the length isn't known. */
    final int percent;
    /** In how many ms the percent is one higher, -1 when it isn't going to be. */
    final long nextPercentMs;

    private Song(String title, int state, double percent, double perMs) {
        this.title = title;
        this.state = state;
        this.percent = (int) percent;
        nextPercentMs = state != PLAYING || perMs <= 0 || percent >= 100 ? -1 : (long) Math.ceil((this.percent + 1 - percent) / perMs);
    }

    /**
     * The song of [player]. What it leaves out for a moment is taken from [before], the song on the cluster: the title,
     * and the state while the player is between two songs. Null when there is nothing to say.
     */
    static Song of(MediaController player, Song before) {
        PlaybackState playback;
        MediaMetadata about;
        try {
            playback = player.getPlaybackState();
            about = player.getMetadata();
        } catch (RuntimeException gone) {
            return null;
        }
        if (playback == null) return null;
        int code = playback.getState(), state;
        if (code == PlaybackState.STATE_PLAYING) state = PLAYING;
        else if (code == PlaybackState.STATE_PAUSED) state = PAUSED;
        else if (code <= PlaybackState.STATE_STOPPED || code == PlaybackState.STATE_ERROR) state = STOPPED;
        else if (before != null) state = before.state;
        else return null;

        String title = text(about, MediaMetadata.METADATA_KEY_TITLE);
        if (title == null) title = text(about, MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        if (title == null && before != null) title = before.title;
        long length = about == null ? 0 : about.getLong(MediaMetadata.METADATA_KEY_DURATION);
        return new Song(title, state, percent(playback, length), length <= 0 ? 0 : 100.0 * playback.getPlaybackSpeed() / length);
    }

    boolean sameAs(Song other) {
        return other != null && state == other.state && title.equals(other.title);
    }

    private static String text(MediaMetadata about, String key) {
        String found = about == null ? null : about.getString(key);
        return found == null || found.isEmpty() ? null : found;
    }

    /** How far the song is. The player says where it was at its last report; while playing, the time since then is added. */
    private static double percent(PlaybackState playback, long length) {
        if (length <= 0) return 0;
        double at = Math.max(playback.getPosition(), 0);
        long reported = playback.getLastPositionUpdateTime();
        if (playback.getState() == PlaybackState.STATE_PLAYING && reported > 0) {
            at += Math.max(SystemClock.elapsedRealtime() - reported, 0) * (double) playback.getPlaybackSpeed();
        }
        return Math.min(Math.max(100 * at / length, 0), 100);
    }
}
