package com.kang.doitlater;

public class Task {
    public long id;
    public String title = "";
    public String note = "";
    public String folder = "個人";
    public int type = 0; // 舊版類型欄位，只為舊資料／備份相容保留，畫面不再使用
    public String contactName = "";
    public String phone = "";
    public String url = "";
    public int importance = 1; // 1一般 2重要（舊版 0低讀入時轉一般、2高轉重要）
    public long due = 0;
    public long reminder = 0;
    public int repeat = 0; // 0無 1每天 2工作天 3每週 4每月 5每年
    public int repeatLeft = -1; // -1無限, >0剩餘次數(含下一次)
    public long repeatUntil = 0;
    public boolean done = false;
    public long created = 0;
    public long completedAt = 0;
    // 週期事項完成後灰色等待下一期：done=true，due/reminder 已推進到下一期，
    // repeatRestoreAt 是自動恢復白色（未完成）的時間；prev* 是上一期原值，
    // 灰色期間取消勾選時還原用（-1/-2 表示沒有可還原的原值）。
    public long repeatRestoreAt = 0;
    public long prevDue = -1;
    public long prevReminder = -1;
    // 已跳過通知的提醒時間（effectiveReminder）；同一時間只跳一次，改時間/稍後再提醒會再跳
    public long reminderFiredAt = 0;
    public int prevRepeatLeft = -2;

    public Task copy() {
        Task t = new Task();
        t.id = id; t.title = title; t.note = note; t.folder = folder; t.type = type;
        t.contactName = contactName; t.phone = phone; t.url = url; t.importance = importance;
        t.due = due; t.reminder = reminder; t.repeat = repeat; t.repeatLeft = repeatLeft;
        t.repeatUntil = repeatUntil; t.done = done; t.created = created; t.completedAt = completedAt;
        t.repeatRestoreAt = repeatRestoreAt; t.prevDue = prevDue;
        t.prevReminder = prevReminder; t.prevRepeatLeft = prevRepeatLeft;
        t.reminderFiredAt = reminderFiredAt;
        return t;
    }
}
