package com.kang.doitlater;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;

import java.util.List;

/** 桌面提醒標記：點點／數字是偏好，實際樣式由桌面決定，兩者都送實際件數。 */
public class Badge {
    public static final int MODE_OFF = 0;
    public static final int MODE_DOT = 1;
    public static final int MODE_NUMBER = 2;
    public static final int DEFAULT_MODE = MODE_DOT;
    public static final String PREF = "badgeMode";
    // 換新頻道 id：舊 "badge" 頻道是 IMPORTANCE_LOW 建立的，頻道設定建立後
    // 改不了，低重要性（靜默）通知在多數桌面不會觸發圓點。
    private static final String CHANNEL = "badge2";
    private static final String OLD_CHANNEL = "badge";
    private static final int NOTIF_ID = 0x0BAD6E;

    /** 計數定義：未完成待辦總數。 */
    public static int countOpen(List<Task> tasks) {
        int n = 0;
        if (tasks != null) for (Task t : tasks) if (t != null && !t.done) n++;
        return n;
    }

    public static boolean shouldShow(int mode, int count) {
        return mode != MODE_OFF && count > 0;
    }

    /**
     * 送給桌面角標廣播的件數。點點與數字都送實際件數：顯示成點點還是
     * 數字由桌面的圖標標記樣式決定，點點樣式的桌面收到件數會顯示圓點，
     * 數字樣式的桌面顯示件數。實機證據：Kang 桌面是數字型，點點不送
     * 件數（vc6）就完全無角標，送件數（vc5）才顯示。關閉／歸零送 0。
     */
    public static int launcherCount(int mode, int count) {
        return (mode != MODE_OFF && count > 0) ? count : 0;
    }

    /** 通知 setNumber／小米 messageCount 的件數：點點與數字都帶實際件數。 */
    public static int notificationCount(int mode, int count) {
        return launcherCount(mode, count);
    }

    /**
     * 角標廣播順序：先送 0 清掉舊標記（切換模式不殘留），
     * 點點／數字再送實際件數；關閉／歸零只送清除的 0。
     */
    public static int[] launcherSequence(int mode, int count) {
        int n = launcherCount(mode, count);
        return n > 0 ? new int[]{0, n} : new int[]{0};
    }

    public static int mode(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE);
        int m = p.getInt(PREF, DEFAULT_MODE);
        return (m < MODE_OFF || m > MODE_NUMBER) ? DEFAULT_MODE : m;
    }

    public static void update(Context ctx) {
        try {
            int mode = mode(ctx);
            int count = countOpen(new Store(ctx).tasks);
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            // 先清掉舊數字角標再套新模式，切換點點／數字／關閉不殘留
            int[] seq = launcherSequence(mode, count);
            sendLauncherBadge(ctx, seq[0]);
            if (!shouldShow(mode, count)) {
                if (nm != null) nm.cancel(NOTIF_ID);
                return;
            }
            if (nm != null) {
                if (Build.VERSION.SDK_INT >= 26) {
                    nm.deleteNotificationChannel(OLD_CHANNEL);
                    // IMPORTANCE_DEFAULT 才會被桌面當成一般通知顯示圓點；
                    // 聲音與震動關掉，所以不會吵人。LOW 會被歸類靜默通知，
                    // 多數桌面不給圓點。
                    NotificationChannel ch = new NotificationChannel(CHANNEL, "待辦標記",
                            NotificationManager.IMPORTANCE_DEFAULT);
                    ch.setDescription("桌面圖標點點／數字用的低調通知，不出聲不震動");
                    ch.setShowBadge(true);
                    ch.setSound(null, null);
                    ch.enableVibration(false);
                    ch.enableLights(false);
                    nm.createNotificationChannel(ch);
                }
                Intent open = new Intent(ctx, MainActivity.class);
                open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                PendingIntent pi = PendingIntent.getActivity(ctx, NOTIF_ID, open,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                Notification.Builder b = Build.VERSION.SDK_INT >= 26
                        ? new Notification.Builder(ctx, CHANNEL)
                        : new Notification.Builder(ctx);
                int themeIdx = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
                        .getInt("theme", 0);
                b.setColor(TaskLogic.themeColor(themeIdx));
                b.setSmallIcon(R.mipmap.ic_launcher)
                        .setContentTitle("待辦君")
                        .setContentText("還有 " + count + " 件待辦未處理")
                        .setContentIntent(pi)
                        .setOngoing(true)
                        .setOnlyAlertOnce(true)
                        .setShowWhen(false)
                        // 點點與數字都帶實際件數，樣式由桌面決定
                        .setNumber(notificationCount(mode, count));
                if (Build.VERSION.SDK_INT >= 26) {
                    b.setBadgeIconType(Notification.BADGE_ICON_SMALL);
                } else {
                    b.setPriority(Notification.PRIORITY_DEFAULT);
                    b.setSound(null);
                    b.setVibrate(null);
                }
                Notification n = b.build();
                // 小米 messageCount：點點與數字都設實際件數
                applyXiaomiBadge(n, count);
                nm.notify(NOTIF_ID, n);
            }
            if (seq.length > 1) sendLauncherBadge(ctx, seq[1]);
        } catch (Exception ignored) { }
    }

    /** 小米桌面讀通知的 message_count。 */
    private static void applyXiaomiBadge(Notification n, int count) {
        try {
            Object extra = n.getClass().getField("extraNotification").get(n);
            if (extra != null) {
                extra.getClass().getDeclaredMethod("setMessageCount", int.class)
                        .invoke(extra, count);
            }
        } catch (Exception ignored) { }
    }

    /** 各家桌面角標廣播；不支援的桌面會忽略，至少還有通知圓點。 */
    private static void sendLauncherBadge(Context ctx, int count) {
        String pkg = ctx.getPackageName();
        String cls = MainActivity.class.getName();
        // 三星
        broadcast(ctx, new Intent("android.intent.action.BADGE_COUNT_UPDATE")
                .putExtra("badge_count", count)
                .putExtra("badge_count_package_name", pkg)
                .putExtra("badge_count_class_name", cls));
        // Sony
        broadcast(ctx, new Intent("com.sonymobile.home.action.UPDATE_BADGE")
                .putExtra("com.sonymobile.home.intent.extra.badge.ACTIVITY_NAME", cls)
                .putExtra("com.sonymobile.home.intent.extra.badge.SHOW_MESSAGE", count > 0)
                .putExtra("com.sonymobile.home.intent.extra.badge.MESSAGE", String.valueOf(count))
                .putExtra("com.sonymobile.home.intent.extra.badge.PACKAGE_NAME", pkg));
        // HTC
        broadcast(ctx, new Intent("com.htc.launcher.action.UPDATE_SHORTCUT")
                .putExtra("packagename", pkg)
                .putExtra("count", count));
        broadcast(ctx, new Intent("com.htc.launcher.action.SET_NOTIFICATION")
                .putExtra("com.htc.launcher.extra.COMPONENT", pkg + "/" + cls)
                .putExtra("com.htc.launcher.extra.COUNT", count));
        // OPPO
        broadcast(ctx, new Intent("com.oppo.unsettledevent")
                .putExtra("packageName", pkg)
                .putExtra("className", cls)
                .putExtra("number", count)
                .putExtra("upgradeNumber", count));
        // vivo
        broadcast(ctx, new Intent("launcher.action.CHANGE_APPLICATION_NOTIFICATION_NUM")
                .putExtra("packageName", pkg)
                .putExtra("className", cls)
                .putExtra("notificationNum", count));
        // 華為（content provider）
        try {
            Bundle extras = new Bundle();
            extras.putString("package", pkg);
            extras.putString("class", cls);
            extras.putInt("badgenumber", count);
            ctx.getContentResolver().call(
                    Uri.parse("content://com.huawei.android.launcher.settings/badge/"),
                    "change_badge", null, extras);
        } catch (Exception ignored) { }
    }

    private static void broadcast(Context ctx, Intent i) {
        try { ctx.sendBroadcast(i); } catch (Exception ignored) { }
    }
}
