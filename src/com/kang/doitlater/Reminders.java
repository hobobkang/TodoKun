package com.kang.doitlater;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;

public class Reminders {
    public static final String ACTION_FIRE = "com.kang.doitlater.REMINDER";
    public static final String ACTION_SNOOZE = "com.kang.doitlater.SNOOZE";
    public static final String ACTION_DONE = "com.kang.doitlater.DONE";
    public static final String ACTION_RESTORE = "com.kang.doitlater.RESTORE";
    private static final String LEGACY_CHANNEL = "reminders";

    /** Android 13+ 通知權限沒開，notify 會被系統靜默丟掉——這是提醒沒跳的常見根源。 */
    public static boolean notificationsAllowed(Context ctx) {
        return Build.VERSION.SDK_INT < 33
                || ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                        == PackageManager.PERMISSION_GRANTED;
    }

    /** Android 12+ 精確鬧鐘權限；沒有時用一般鬧鐘備援，可能延遲幾分鐘。 */
    public static boolean exactAlarmAllowed(Context ctx) {
        if (Build.VERSION.SDK_INT < 31) return true;
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        return am != null && am.canScheduleExactAlarms();
    }

    /** 是否已排除電池最佳化；沒排除時小米等手機可能在背景擋下提醒。 */
    public static boolean batteryUnrestricted(Context ctx) {
        if (Build.VERSION.SDK_INT < 23) return true;
        PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(ctx.getPackageName());
    }

    public static void scheduleAll(Context ctx) {
        Store s = new Store(ctx);
        // 依新規則重算恢復時間；到恢復時間的週期事項先變回未完成，再排提醒／恢復鬧鐘
        int recalc = TaskLogic.recalcRestoreTimes(s.tasks);
        boolean activated = !TaskLogic.activatePeriodic(s.tasks,
                System.currentTimeMillis()).isEmpty();
        long now = System.currentTimeMillis();
        java.util.List<Task> missed = new java.util.ArrayList<>();
        boolean dirty = recalc > 0 || activated;
        for (Task t : s.tasks) {
            if (TaskLogic.staleReminder(t, now)) {
                t.reminderFiredAt = TaskLogic.effectiveReminder(t);
                dirty = true;
            } else if (TaskLogic.missedReminder(t, now) && notificationsAllowed(ctx)) {
                // 錯過的提醒補跳；權限沒開時不標記，開了權限下次開啟還能補
                t.reminderFiredAt = TaskLogic.effectiveReminder(t);
                missed.add(t);
                dirty = true;
            }
        }
        if (dirty) s.save();
        for (Task t : s.tasks) schedule(ctx, t);
        for (Task t : missed) notifyTask(ctx, t);
        WidgetProvider.updateAll(ctx);
        Badge.update(ctx);
    }

    public static void schedule(Context ctx, Task t) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = pending(ctx, t.id);
        am.cancel(pi);
        PendingIntent rp = pendingRestore(ctx, t.id);
        am.cancel(rp);
        long now = System.currentTimeMillis();
        if (TaskLogic.isWaiting(t)) {
            // 灰色等待中：排恢復鬧鐘，到恢復時間自動變回未完成並排提醒
            if (t.repeatRestoreAt > now) setAlarm(ctx, am, t.repeatRestoreAt, rp);
            return;
        }
        if (t.done) return;
        long eff = TaskLogic.effectiveReminder(t);
        if (eff <= now) return; // 已到的由 scheduleAll 補跳處理，不在這裡靜默丟掉
        setAlarm(ctx, am, eff, pi);
    }

    private static void setAlarm(Context ctx, AlarmManager am, long at, PendingIntent pi) {
        // 背景準時跳的關鍵：精確鬧鐘用 AllowWhileIdle 穿過休眠；
        // 沒精確權限時改用鬧鐘等級 setAlarmClock（系統當鬧鐘處理，不被休眠延後），
        // 不可用 setAndAllowWhileIdle 一般鬧鐘——休眠時會被延後，變成開軟體才補跳。
        try {
            if (Build.VERSION.SDK_INT >= 23) {
                boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
                if (TaskLogic.alarmMode(exact) == TaskLogic.ALARM_EXACT_IDLE) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                } else {
                    Intent show = new Intent(ctx, MainActivity.class);
                    PendingIntent showPi = PendingIntent.getActivity(ctx, 900001, show,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                    am.setAlarmClock(new AlarmManager.AlarmClockInfo(at, showPi), pi);
                }
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, at, pi);
            }
        } catch (Exception e) {
            try { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi); }
            catch (Exception ignored) { }
        }
    }

    private static PendingIntent pendingRestore(Context ctx, long id) {
        Intent i = new Intent(ctx, Receiver.class);
        i.setAction(ACTION_RESTORE);
        i.putExtra("id", id);
        return PendingIntent.getBroadcast(ctx, (int) ((id & 0x3fffffff) + 400000), i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent pending(Context ctx, long id) {
        Intent i = new Intent(ctx, Receiver.class);
        i.setAction(ACTION_FIRE);
        i.putExtra("id", id);
        return PendingIntent.getBroadcast(ctx, (int) (id & 0x3fffffff), i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** 開機/改時間重排：exported=true 才收得到系統廣播（protected broadcast）。 */
    public static class BootReceiver extends BroadcastReceiver {
        public void onReceive(Context ctx, Intent intent) {
            scheduleAll(ctx);
        }
    }

    public static class Receiver extends BroadcastReceiver {
        public void onReceive(Context ctx, Intent intent) {
            String action = intent.getAction();
            long id = intent.getLongExtra("id", -1);
            if (ACTION_RESTORE.equals(action)) {
                scheduleAll(ctx);
                return;
            }
            Store s = new Store(ctx);
            Task t = s.byId(id);
            if (t == null) return;
            if (ACTION_SNOOZE.equals(action)) {
                int mins = prefs(ctx).getInt("snoozeMin", 10);
                t.reminder = System.currentTimeMillis() + mins * 60000L;
                s.save();
                schedule(ctx, t);
                cancelNotif(ctx, id);
            } else if (ACTION_DONE.equals(action)) {
                TaskLogic.complete(t, System.currentTimeMillis());
                s.save();
                scheduleAll(ctx);
                cancelNotif(ctx, id);
            } else {
                if (t.done) return;
                if (notificationsAllowed(ctx)) {
                    t.reminderFiredAt = TaskLogic.effectiveReminder(t);
                    s.save();
                    notifyTask(ctx, t);
                }
                // 權限沒開：不標記已跳，下次開啟軟體補跳（24 小時窗口內）
            }
        }
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    private static void cancelNotif(Context ctx, long id) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel((int) (id & 0x3fffffff));
    }

    private static String channelId(String ring, boolean vibrate) {
        int h = (ring == null ? "" : ring).hashCode() & 0xffffff;
        return "reminders2_" + (vibrate ? "v" : "s") + h;
    }

    public static void notifyTask(Context ctx, Task t) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        SharedPreferences p = prefs(ctx);
        String ring = p.getString("ringtone", "");
        Uri sound = ring == null || ring.isEmpty()
                ? RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                : Uri.parse(ring);
        boolean vibrate = p.getBoolean("vibrate", true);
        String channel = channelId(ring, vibrate);
        if (Build.VERSION.SDK_INT >= 26) {
            // 頻道建立後聲音/震動改不了，舊 "reminders" 頻道沒帶聲音震動設定，
            // 換新頻道 id 並把鈴聲/震動寫進頻道（Android 8+ 以頻道為準）
            NotificationChannel ch = new NotificationChannel(channel, "工作提醒",
                    NotificationManager.IMPORTANCE_HIGH);
            ch.setSound(sound, new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            ch.enableVibration(vibrate);
            if (vibrate) ch.setVibrationPattern(new long[]{0, 250, 150, 250});
            ch.setShowBadge(true);
            nm.createNotificationChannel(ch);
            String prev = p.getString("remChannel", "");
            if (!prev.isEmpty() && !prev.equals(channel)) nm.deleteNotificationChannel(prev);
            nm.deleteNotificationChannel(LEGACY_CHANNEL);
            if (!channel.equals(prev)) p.edit().putString("remChannel", channel).apply();
        }

        Intent open = new Intent(ctx, MainActivity.class);
        open.putExtra("openId", t.id);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(ctx, (int) (t.id & 0x3fffffff), open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, channel)
                : new Notification.Builder(ctx);
        b.setColor(TaskLogic.themeColor(p.getInt("theme", 0)));
        b.setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(t.title.isEmpty() ? "待辦提醒" : t.title)
                .setContentText(t.note.isEmpty() ? "提醒時間到了" : t.note)
                .setContentIntent(openPi)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setPriority(Notification.PRIORITY_HIGH)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setWhen(TaskLogic.effectiveReminder(t))
                .setShowWhen(true)
                .setSound(sound);
        if (vibrate) b.setVibrate(new long[]{0, 250, 150, 250});

        Intent snooze = new Intent(ctx, Receiver.class);
        snooze.setAction(ACTION_SNOOZE); snooze.putExtra("id", t.id);
        b.addAction(0, "稍後再提醒", PendingIntent.getBroadcast(ctx,
                (int) ((t.id & 0x3fffffff) + 100000), snooze,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        Intent done = new Intent(ctx, Receiver.class);
        done.setAction(ACTION_DONE); done.putExtra("id", t.id);
        b.addAction(0, "完成", PendingIntent.getBroadcast(ctx,
                (int) ((t.id & 0x3fffffff) + 200000), done,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));

        try { nm.notify((int) (t.id & 0x3fffffff), b.build()); } catch (Exception ignored) { }
    }
}
