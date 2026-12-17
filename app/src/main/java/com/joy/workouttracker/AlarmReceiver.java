package com.joy.workouttracker;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.os.Build;

/**
 * Fires the rest / workout timers through AlarmManager so they go off even
 * when the app has been closed, and shows a heads-up notification.
 */
public class AlarmReceiver extends BroadcastReceiver {

    private static final String CHANNEL = "timers";
    private static final long[] VIBRATION = {0, 400, 200, 400, 200, 700};

    @Override
    public void onReceive(Context ctx, Intent intent) {
        String tag = intent.getStringExtra("tag");
        if (tag == null) return;
        boolean rest = "rest".equals(tag);
        String title = rest ? "Rest over" : "60 minutes up";
        String text = rest ? "Time for your next set" : "Time to wrap up your workout";

        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        ensureChannel(nm);

        Intent open = new Intent(ctx, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent content = PendingIntent.getActivity(ctx, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, CHANNEL)
                : new Notification.Builder(ctx)
                        .setPriority(Notification.PRIORITY_HIGH)
                        .setDefaults(Notification.DEFAULT_SOUND)
                        .setVibrate(VIBRATION);
        b.setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(title)
                .setContentText(text)
                .setCategory(Notification.CATEGORY_ALARM)
                .setContentIntent(content)
                .setAutoCancel(true);
        nm.notify(id(tag), b.build());
    }

    static void schedule(Context ctx, String tag, long delayMs) {
        ctx.getSystemService(NotificationManager.class).cancel(id(tag));
        AlarmManager am = ctx.getSystemService(AlarmManager.class);
        long at = System.currentTimeMillis() + delayMs;
        PendingIntent pi = pending(ctx, tag);
        if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        } else {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        }
    }

    static void cancel(Context ctx, String tag) {
        ctx.getSystemService(AlarmManager.class).cancel(pending(ctx, tag));
        ctx.getSystemService(NotificationManager.class).cancel(id(tag));
    }

    private static PendingIntent pending(Context ctx, String tag) {
        Intent i = new Intent(ctx, AlarmReceiver.class).putExtra("tag", tag);
        return PendingIntent.getBroadcast(ctx, id(tag), i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static int id(String tag) {
        return "rest".equals(tag) ? 1 : 2;
    }

    private static void ensureChannel(NotificationManager nm) {
        if (Build.VERSION.SDK_INT < 26 || nm.getNotificationChannel(CHANNEL) != null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Workout timers",
                NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("Rest timer and 60-minute workout alerts");
        ch.enableVibration(true);
        ch.setVibrationPattern(VIBRATION);
        ch.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
        nm.createNotificationChannel(ch);
    }
}
