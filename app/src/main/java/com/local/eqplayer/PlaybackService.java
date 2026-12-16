package com.local.eqplayer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.IBinder;

public class PlaybackService extends Service {

    public static final String ACTION_START = "com.local.eqplayer.action.START";
    public static final String ACTION_TOGGLE = "com.local.eqplayer.action.TOGGLE";
    private static final String CHANNEL_ID = "eq_playback";
    private static final int NOTIF_ID = 1001;

    private MediaSession session;

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        session = new MediaSession(this, "EQPlayer");
        session.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlay() {
                EqApp.engine.resume();
                refresh();
            }

            @Override
            public void onPause() {
                EqApp.engine.pause();
                refresh();
            }

            @Override
            public void onStop() {
                EqApp.engine.stop();
                stopSelf();
            }
        });
        session.setActive(true);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_TOGGLE.equals(action)) {
            if (EqApp.engine.isPlaying()) {
                EqApp.engine.pause();
            } else {
                EqApp.engine.resume();
            }
        }
        refresh();
        return START_STICKY;
    }

    private void refresh() {
        updateNotification();
        pushState();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "播放控制",
                        NotificationManager.IMPORTANCE_LOW);
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
        }
    }

    private int pendingFlags() {
        return PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
    }

    private void updateNotification() {
        boolean playing = EqApp.engine.isPlaying();

        Intent open = new Intent(this, PlayerActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentIntent = PendingIntent.getActivity(this, 0, open, pendingFlags());

        Intent toggle = new Intent(this, PlaybackService.class).setAction(ACTION_TOGGLE);
        PendingIntent toggleIntent = PendingIntent.getService(this, 1, toggle, pendingFlags());

        String title = EqApp.current.title == null || EqApp.current.title.isEmpty()
                ? "\u97f3\u6548\u64ad\u653e\u5668" : EqApp.current.title;
        String artist = EqApp.current.artist == null ? "" : EqApp.current.artist;

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        b.setContentTitle(title)
                .setContentText(artist)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentIntent(contentIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this,
                                playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play),
                        playing ? "\u6682\u505c" : "\u64ad\u653e",
                        toggleIntent).build());

        if (session != null) {
            b.setStyle(new Notification.MediaStyle()
                    .setMediaSession(session.getSessionToken())
                    .setShowActionsInCompactView(0));
        }

        try {
            startForeground(NOTIF_ID, b.build());
        } catch (Exception ignored) {
        }
    }

    private void pushState() {
        if (session == null) {
            return;
        }
        boolean playing = EqApp.engine.isPlaying();
        PlaybackState state = new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY
                        | PlaybackState.ACTION_PAUSE
                        | PlaybackState.ACTION_PLAY_PAUSE
                        | PlaybackState.ACTION_STOP)
                .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                        EqApp.engine.getPositionMs(), playing ? 1f : 0f)
                .build();
        session.setPlaybackState(state);

        MediaMetadata meta = new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, EqApp.current.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, EqApp.current.artist)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, EqApp.current.durationMs)
                .build();
        session.setMetadata(meta);
    }

    @Override
    public void onDestroy() {
        if (session != null) {
            session.setActive(false);
            session.release();
            session = null;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
