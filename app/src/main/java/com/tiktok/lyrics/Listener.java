package com.tiktok.lyrics;

import android.app.Notification;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.util.LinkedHashMap;

/**
 * Granting this app "Notification access" lets it see what other music apps are playing.
 * Only media notifications are kept; everything else is ignored.
 */
public class Listener extends NotificationListenerService {
    /** Media notifications showing right now, by key. Main thread only, like every callback here. */
    static final LinkedHashMap<String, StatusBarNotification> MEDIA =
            new LinkedHashMap<String, StatusBarNotification>();
    static boolean connected;
    static Runnable changed;

    @Override
    public void onListenerConnected() {
        connected = true;
        MEDIA.clear();
        try {
            for (StatusBarNotification n : getActiveNotifications()) keep(n);
        } catch (RuntimeException e) {
            android.util.Log.w("Lyrics", "active notifications: " + e);
        }
        ping();
    }

    @Override
    public void onListenerDisconnected() {
        connected = false;
        MEDIA.clear();
        ping();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification n) {
        if (keep(n)) ping();
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification n) {
        if (MEDIA.remove(n.getKey()) != null) ping();
    }

    private static boolean keep(StatusBarNotification n) {
        Notification x = n.getNotification();
        if (x.extras == null) return false;
        String style = x.extras.getString(Notification.EXTRA_TEMPLATE);
        if (x.extras.get(Notification.EXTRA_MEDIA_SESSION) == null
                && !Notification.CATEGORY_TRANSPORT.equals(x.category)
                && (style == null || !style.contains("MediaStyle")))
            return MEDIA.remove(n.getKey()) != null;
        MEDIA.put(n.getKey(), n);
        return true;
    }

    private static void ping() {
        if (changed != null) changed.run();
    }
}
