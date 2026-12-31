package ir.mahyar.gray;

import android.app.*;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.IBinder;

public class PlayerService extends Service {
    static PlayerService me;
    static String title = "GrayMusic", artist = "";
    static Bitmap art;
    static boolean playing;
    static long pos, dur;
    static float rate = 1;
    private MediaSession session;

    static void act(String name) { MainActivity.js("nativeAction('" + name + "')"); }

    @Override public void onCreate() {
        super.onCreate();
        me = this;
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("play", "GrayMusic", NotificationManager.IMPORTANCE_LOW));
        session = new MediaSession(this, "gray");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { act("play"); }
            @Override public void onPause() { act("pause"); }
            @Override public void onSkipToNext() { act("nexttrack"); }
            @Override public void onSkipToPrevious() { act("previoustrack"); }
            @Override public void onSeekTo(long p) { MainActivity.js("a.currentTime=" + p / 1000.0); }
            @Override public void onCustomAction(String action, Bundle extras) { act(action); }
        });
        session.setActive(true);
    }

    void sync() {
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                        | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO)
                .addCustomAction("mode", "Shuffle / Repeat", android.R.drawable.ic_menu_rotate)
                .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, pos, playing ? rate : 0)
                .build());
    }

    private Notification.Action button(int icon, String action) {
        PendingIntent p = PendingIntent.getService(this, action.hashCode(),
                new Intent(this, PlayerService.class).setAction(action), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Action.Builder(Icon.createWithResource(this, icon), action, p).build();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getAction() != null) act(intent.getAction());
        session.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, dur)
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art)
                .build());
        sync();
        startForeground(1, new Notification.Builder(this, "play")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(title).setContentText(artist).setLargeIcon(art)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(button(android.R.drawable.ic_media_previous, "previoustrack"))
                .addAction(button(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play, playing ? "pause" : "play"))
                .addAction(button(android.R.drawable.ic_media_next, "nexttrack"))
                .addAction(button(android.R.drawable.ic_menu_rotate, "mode"))
                .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0, 1, 2))
                .build());
        return START_NOT_STICKY;
    }

    @Override public void onTaskRemoved(Intent i) { stopSelf(); }

    @Override public void onDestroy() {
        me = null;
        session.release();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
