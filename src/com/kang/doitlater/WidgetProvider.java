package com.kang.doitlater;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class WidgetProvider extends AppWidgetProvider {
    public void onUpdate(Context ctx, AppWidgetManager mgr, int[] ids) {
        for (int id : ids) mgr.updateAppWidget(id, build(ctx));
    }

    public static void updateAll(Context ctx) {
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
            int[] ids = mgr.getAppWidgetIds(new ComponentName(ctx, WidgetProvider.class));
            for (int id : ids) mgr.updateAppWidget(id, build(ctx));
        } catch (Exception ignored) { }
    }

    private static RemoteViews build(Context ctx) {
        RemoteViews v = new RemoteViews(ctx.getPackageName(), R.layout.widget);
        Store s = new Store(ctx);
        int recalc = TaskLogic.recalcRestoreTimes(s.tasks);
        boolean activated = !TaskLogic.activatePeriodic(s.tasks,
                System.currentTimeMillis()).isEmpty();
        if (recalc > 0 || activated) {
            s.save();
        }
        List<Task> list = TaskLogic.filter(s.tasks, 0, null, "", System.currentTimeMillis());
        list.removeIf(t -> t.done); // 灰色等待不算待辦件數、不上小工具
        TaskLogic.sort(list, 0);
        TaskLogic.sortTiers(list);
        int theme = TaskLogic.themeColor(ctx.getSharedPreferences("settings",
                Context.MODE_PRIVATE).getInt("theme", 0));
        v.setTextViewText(R.id.widget_title, "待辦君");
        v.setTextColor(R.id.widget_title, theme);
        v.setTextColor(R.id.widget_add, theme);
        // 件數角標在右下角；沒有待辦就隱藏
        v.setTextViewText(R.id.widget_badge, String.valueOf(list.size()));
        v.setInt(R.id.widget_badge, "setBackgroundColor", theme);
        v.setViewVisibility(R.id.widget_badge,
                list.isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
        StringBuilder sb = new StringBuilder();
        SimpleDateFormat f = new SimpleDateFormat("M/d HH:mm", Locale.TAIWAN);
        int n = Math.min(5, list.size());
        for (int i = 0; i < n; i++) {
            Task t = list.get(i);
            if (i > 0) sb.append("\n");
            sb.append(TaskLogic.isUrgent(t) ? "★ " : "・").append(t.title);
            if (t.due > 0) sb.append("  ").append(f.format(new Date(t.due)));
        }
        if (n == 0) sb.append("沒有待辦工作");
        v.setTextViewText(R.id.widget_body, sb.toString());
        Intent open = new Intent(ctx, MainActivity.class);
        v.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(ctx, 7, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        Intent add = new Intent(ctx, MainActivity.class);
        add.putExtra("quickAdd", true);
        v.setOnClickPendingIntent(R.id.widget_add, PendingIntent.getActivity(ctx, 8, add,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        return v;
    }
}
