package com.joy.workouttracker;

import android.accessibilityservice.AccessibilityService;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.view.accessibility.AccessibilityEvent;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

import java.util.HashSet;
import java.util.Set;

/**
 * Watches which app is in the foreground (package name only, never screen
 * content). When the chosen gym app (e.g. VivaGym) opens, it offers to start
 * today's workout — or to finish the one in progress.
 */
public class GymWatchService extends AccessibilityService {

    static final String PREFS = "gym";
    private static final String CHANNEL = "gym";
    private static final long FINISH_AFTER_MS = 20 * 60 * 1000L;
    private static final long COOLDOWN_MS = 2 * 60 * 60 * 1000L;

    private boolean inGym = false;
    private String pendingAction = null;
    private final Set<String> ignored = new HashSet<>();

    @Override
    protected void onServiceConnected() {
        ignored.add("com.android.systemui");
        ignored.add(getPackageName());
        InputMethodManager imm = getSystemService(InputMethodManager.class);
        if (imm != null) for (InputMethodInfo i : imm.getEnabledInputMethodList()) ignored.add(i.getPackageName());
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent ev) {
        if (ev.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || ev.getPackageName() == null) return;
        String pkg = ev.getPackageName().toString();
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        String target = p.getString("pkg", "");
        if (target.isEmpty()) return;

        if (pkg.equals(target)) {
            if (!inGym) {
                inGym = true;
                onGymOpened(p);
            }
        } else if (inGym && !ignored.contains(pkg)) {
            inGym = false;
            // Auto-open waits until you leave the gym app so the check-in QR stays visible.
            if (pendingAction != null && "open".equals(p.getString("mode", "notify"))) {
                startActivity(MainActivity.actionIntent(this, pendingAction).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            }
            pendingAction = null;
        }
    }

    private void onGymOpened(SharedPreferences p) {
        long now = System.currentTimeMillis();
        long active = 0;
        try { active = Long.parseLong(p.getString("active", "0")); } catch (NumberFormatException ignored) {}
        String action;
        if (active > 0) action = now - active >= FINISH_AFTER_MS ? "finish" : null;
        else action = "start";
        if (action == null) return;
        if (now - p.getLong("last_" + action, 0) < COOLDOWN_MS) return;
        p.edit().putLong("last_" + action, now).apply();

        pendingAction = action;
        if (!"open".equals(p.getString("mode", "notify"))) {
            notify(this, action);
            pendingAction = null;
        }
    }

    private static void notify(Context ctx, String action) {
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Gym auto-start", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("Prompts when you open your gym app");
            nm.createNotificationChannel(ch);
        }
        boolean start = "start".equals(action);
        PendingIntent pi = PendingIntent.getActivity(ctx, start ? 10 : 11, MainActivity.actionIntent(ctx, action),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, CHANNEL)
                : new Notification.Builder(ctx).setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL);
        b.setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(start ? "At the gym?" : "Heading out?")
                .setContentText(start ? "Tap to start today's workout" : "Tap to finish and save your workout")
                .setContentIntent(pi)
                .addAction(new Notification.Action.Builder(null, start ? "Start workout" : "Finish workout", pi).build())
                .setAutoCancel(true)
                .setTimeoutAfter(15 * 60 * 1000L);
        nm.notify(start ? 10 : 11, b.build());
    }

    @Override
    public void onInterrupt() {}
}
