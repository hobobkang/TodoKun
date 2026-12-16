import com.kang.doitlater.Task;
import com.kang.doitlater.TaskLogic;
import com.kang.doitlater.Badge;
import com.kang.doitlater.BackupLogic;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class LogicTest {
    static int fail = 0;
    static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) fail++;
    }
    static long at(int y, int m, int d, int h) {
        Calendar c = Calendar.getInstance();
        c.set(y, m - 1, d, h, 0, 0); c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }
    public static void main(String[] a) {
        // 每天
        check("daily", TaskLogic.nextOccurrence(at(2026,12,16,9), 1) == at(2026,12,17,9));
        // 工作天: 2026-12-18 是週五 -> 下週一 12-21
        Calendar c = Calendar.getInstance(); c.setTimeInMillis(at(2026,12,18,9));
        System.out.println("2026-12-18 dow=" + c.get(Calendar.DAY_OF_WEEK));
        check("weekday skip weekend", TaskLogic.nextOccurrence(at(2026,12,18,9), 2) == at(2026,12,21,9));
        check("weekly", TaskLogic.nextOccurrence(at(2026,12,16,9), 3) == at(2026,12,23,9));
        check("monthly", TaskLogic.nextOccurrence(at(2026,12,16,9), 4) == at(2027,1,16,9));
        check("yearly", TaskLogic.nextOccurrence(at(2026,12,16,9), 5) == at(2027,12,16,9));

        // 週期完成：同一筆推進下一期灰色等待，不另外產生新的一筆
        Task t = new Task(); t.id = 1; t.title = "繳費"; t.due = at(2026,12,16,9);
        t.reminder = at(2026,12,16,8); t.repeat = 4; t.repeatLeft = 2;
        check("cycle complete waits", TaskLogic.complete(t, at(2026,12,16,10)));
        check("cycle advanced", t.done && t.due == at(2027,1,16,9)
                && t.reminder == at(2027,1,16,8) && t.repeatLeft == 1);
        check("cycle restore due-7d", t.repeatRestoreAt == at(2027,1,9,9));
        check("cycle waiting gray no strike", TaskLogic.isWaiting(t)
                && !TaskLogic.useStrikethrough(t));
        // 恢復時間前一刻仍灰色，剛好到期前一週恢復白色
        check("cycle not yet restored",
                TaskLogic.activatePeriodic(java.util.Collections.singletonList(t),
                        at(2027,1,9,9) - 1).isEmpty() && t.done);
        check("cycle restored exactly due-7d",
                TaskLogic.activatePeriodic(java.util.Collections.singletonList(t),
                        at(2027,1,9,9)).size() == 1 && !t.done && t.repeatRestoreAt == 0);
        // 灰色期間取消勾選：還原上一期
        Task u = new Task(); u.title = "月費"; u.due = at(2026,12,16,9);
        u.reminder = at(2026,12,15,9); u.repeat = 4; u.repeatLeft = 1;
        TaskLogic.complete(u, at(2026,12,16,10));
        check("cycle last waits repeatLeft0", TaskLogic.isWaiting(u) && u.repeatLeft == 0);
        TaskLogic.uncomplete(u);
        check("cycle uncheck restores prev", !u.done && u.due == at(2026,12,16,9)
                && u.reminder == at(2026,12,15,9) && u.repeatLeft == 1
                && u.repeatRestoreAt == 0);
        // 最後一期勾選完成：一般完成，不等待
        TaskLogic.complete(u, at(2026,12,16,10));
        TaskLogic.activatePeriodic(java.util.Collections.singletonList(u), at(2027,1,9,9));
        check("cycle final open", !u.done && u.repeatLeft == 0);
        check("cycle final done no wait", !TaskLogic.complete(u, at(2027,1,16,10))
                && u.done && !TaskLogic.isWaiting(u) && !TaskLogic.useStrikethrough(u));
        // 次數用完／超過截止：不等待
        Task ex = new Task(); ex.due = at(2026,12,16,9); ex.repeat = 4; ex.repeatLeft = 0;
        check("cycle exhausted no wait", !TaskLogic.complete(ex, at(2026,12,16,10)) && ex.done);
        Task un = new Task(); un.due = at(2026,12,16,9); un.repeat = 4;
        un.repeatUntil = at(2026,12,31,0);
        check("cycle until no wait", !TaskLogic.complete(un, at(2026,12,16,10)) && un.done);
        // 每週：到期日勾選後灰色等待，下一期到期前兩天恢復白色
        Task wk = new Task(); wk.due = at(2026,12,16,9); wk.repeat = 3;
        check("weekly complete waits due-2d", TaskLogic.complete(wk, at(2026,12,16,10))
                && wk.done && wk.due == at(2026,12,23,9)
                && wk.repeatRestoreAt == at(2026,12,21,9));
        check("weekly not yet restored due-2d-1ms",
                TaskLogic.activatePeriodic(java.util.Collections.singletonList(wk),
                        at(2026,12,21,9) - 1).isEmpty() && wk.done);
        check("weekly restored exactly due-2d",
                TaskLogic.activatePeriodic(java.util.Collections.singletonList(wk),
                        at(2026,12,21,9)).size() == 1 && !wk.done);
        // 每個工作天比照每週前兩天（2026-12-18 週五 -> 下一期 12-21 週一，前兩天 12-19）
        Task wd = new Task(); wd.due = at(2026,12,18,9); wd.repeat = 2;
        check("weekday complete waits due-2d", TaskLogic.complete(wd, at(2026,12,18,10))
                && wd.due == at(2026,12,21,9) && wd.repeatRestoreAt == at(2026,12,19,9));
        // 每天：週期太短，勾選後立刻白色下一期
        Task dy = new Task(); dy.due = at(2026,12,16,9); dy.repeat = 1;
        check("daily complete immediate white", !TaskLogic.complete(dy, at(2026,12,16,10))
                && !dy.done && dy.due == at(2026,12,17,9));
        // 提早勾選每週：灰色等到下一期到期前兩天
        Task ew = new Task(); ew.due = at(2026,12,23,9); ew.repeat = 3;
        check("weekly early complete waits", TaskLogic.complete(ew, at(2026,12,16,10))
                && ew.due == at(2026,12,30,9) && ew.repeatRestoreAt == at(2026,12,28,9));
        // 每月維持前一週、每年維持前一週
        check("monthly lead 7d", TaskLogic.restoreLeadMs(4) == 7L * 86400000L);
        check("yearly lead 7d", TaskLogic.restoreLeadMs(5) == 7L * 86400000L);
        check("weekly lead 2d", TaskLogic.restoreLeadMs(3) == 2L * 86400000L);
        check("weekday lead 2d", TaskLogic.restoreLeadMs(2) == 2L * 86400000L);
        // 舊版灰色等待（每週前一週排的）依新規則重算，且重複重算不漂移
        Task old = new Task(); old.due = at(2026,12,23,9); old.repeat = 3;
        old.done = true; old.repeatRestoreAt = at(2026,12,16,9);
        java.util.List<Task> oldList = java.util.Collections.singletonList(old);
        check("recalc old weekly to due-2d", TaskLogic.recalcRestoreTimes(oldList) == 1
                && old.repeatRestoreAt == at(2026,12,21,9));
        check("recalc idempotent", TaskLogic.recalcRestoreTimes(oldList) == 0
                && old.repeatRestoreAt == at(2026,12,21,9));
        // 每週提醒比前兩天還早：提前到提醒前一分鐘恢復
        Task wr = new Task(); wr.due = at(2026,12,16,9); wr.reminder = at(2026,12,14,9);
        wr.repeat = 3;
        TaskLogic.complete(wr, at(2026,12,16,10));
        check("weekly early reminder restore", wr.due == at(2026,12,23,9)
                && wr.reminder == at(2026,12,21,9)
                && wr.repeatRestoreAt == at(2026,12,21,9) - 60000L);
        // 提醒比恢復時間早：提前到提醒前一分鐘恢復，提醒不被吃掉
        Task er = new Task(); er.due = at(2027,2,16,9); er.reminder = at(2027,1,20,9);
        er.repeat = 4;
        TaskLogic.complete(er, at(2027,1,16,10));
        check("cycle early reminder restore", er.due == at(2027,3,16,9)
                && er.reminder == at(2027,2,17,9)
                && er.repeatRestoreAt == at(2027,2,17,9) - 60000L);
        // 一般事項完成：刪除線
        Task gn = new Task(); gn.title = "一般";
        check("general done strike", !TaskLogic.complete(gn, at(2026,12,16,10))
                && gn.done && TaskLogic.useStrikethrough(gn));

        long now = at(2026,12,16,12);
        List<Task> all = new ArrayList<>();
        Task a1 = new Task(); a1.title = "今天的事"; a1.due = at(2026,12,16,18); a1.folder = "工作";
        Task a2 = new Task(); a2.title = "明天的事"; a2.due = at(2026,12,17,9); a2.folder = "個人"; a2.type = TaskLogic.TYPE_READ;
        Task a3 = new Task(); a3.title = "做完了"; a3.done = true;
        Task a4 = new Task(); a4.title = "很久以後"; a4.due = at(2027,6,1,9);
        all.add(a1); all.add(a2); all.add(a3); all.add(a4);
        check("filter all", TaskLogic.filter(all, 0, null, "", now).size() == 3);
        check("filter today", TaskLogic.filter(all, 1, null, "", now).size() == 1);
        check("filter week", TaskLogic.filter(all, 2, null, "", now).size() == 2);
        check("filter done", TaskLogic.filter(all, 3, null, "", now).size() == 1);
        check("filter folder", TaskLogic.filter(all, 0, "工作", "", now).size() == 1);
        // 類型已移除：舊 type=3 的事項照常列出，不被篩掉
        check("filter ignores legacy type", TaskLogic.filter(all, 0, null, "", now).size() == 3);
        check("search", TaskLogic.filter(all, 0, null, "明天", now).size() == 1);

        List<Task> s = TaskLogic.filter(all, 0, null, "", now);
        TaskLogic.sort(s, 0);
        check("sort due asc", s.get(0).title.equals("今天的事"));
        a4.importance = 2;
        TaskLogic.sort(s, 4);
        check("sort importance", s.get(0).title.equals("很久以後"));

        check("extract url", TaskLogic.extractUrl("看這個 https://example.com/a 好")
                .equals("https://example.com/a"));
        check("overdue", TaskLogic.isOverdue(a1, at(2026,12,20,0)));

        // 桌面角標：計數=未完成總數
        check("badge count open", Badge.countOpen(all) == 3);
        check("badge count empty", Badge.countOpen(new ArrayList<Task>()) == 0);
        check("badge count null", Badge.countOpen(null) == 0);
        Task d1 = new Task(); d1.done = true;
        List<Task> doneOnly = new ArrayList<>(); doneOnly.add(d1);
        check("badge count all done zero", Badge.countOpen(doneOnly) == 0);
        // 模式切換：關閉不顯示、點點/數字有待辦才顯示、歸零取消
        check("badge off hidden", !Badge.shouldShow(Badge.MODE_OFF, 3));
        check("badge dot shows", Badge.shouldShow(Badge.MODE_DOT, 3));
        check("badge number shows", Badge.shouldShow(Badge.MODE_NUMBER, 3));
        check("badge dot zero cancels", !Badge.shouldShow(Badge.MODE_DOT, 0));
        check("badge number zero cancels", !Badge.shouldShow(Badge.MODE_NUMBER, 0));
        check("badge default dot", Badge.DEFAULT_MODE == Badge.MODE_DOT);
        // 點點與數字都送實際件數，顯示樣式由桌面決定（數字型桌面不送件數就無角標）
        check("badge dot sends count", Badge.launcherCount(Badge.MODE_DOT, 3) == 3);
        check("badge number sends count", Badge.launcherCount(Badge.MODE_NUMBER, 3) == 3);
        check("badge off sends zero", Badge.launcherCount(Badge.MODE_OFF, 3) == 0);
        check("badge dot zero sends zero", Badge.launcherCount(Badge.MODE_DOT, 0) == 0);
        check("badge number zero sends zero", Badge.launcherCount(Badge.MODE_NUMBER, 0) == 0);
        // 通知 setNumber／小米 messageCount 同樣點點與數字都帶件數
        check("badge dot notif count", Badge.notificationCount(Badge.MODE_DOT, 6) == 6);
        check("badge number notif count", Badge.notificationCount(Badge.MODE_NUMBER, 6) == 6);
        check("badge off notif no count", Badge.notificationCount(Badge.MODE_OFF, 6) == 0);
        // 切換模式先清除舊標記：順序第一個永遠是 0，點點／數字再送件數
        int[] seqDot = Badge.launcherSequence(Badge.MODE_DOT, 6);
        check("badge switch to dot clears then count",
                seqDot.length == 2 && seqDot[0] == 0 && seqDot[1] == 6);
        int[] seqNum = Badge.launcherSequence(Badge.MODE_NUMBER, 6);
        check("badge switch to number clears then count",
                seqNum.length == 2 && seqNum[0] == 0 && seqNum[1] == 6);
        int[] seqOff = Badge.launcherSequence(Badge.MODE_OFF, 6);
        check("badge switch off clears only", seqOff.length == 1 && seqOff[0] == 0);
        int[] seqZero = Badge.launcherSequence(Badge.MODE_NUMBER, 0);
        check("badge zero clears only", seqZero.length == 1 && seqZero[0] == 0);

        // 已完成顯示方式：隱藏 vs 灰色置底
        check("done hide excludes", TaskLogic.filter(all, 0, null, "", now,
                TaskLogic.DONE_HIDE).size() == 3);
        List<Task> gray = TaskLogic.filter(all, 0, null, "", now,
                TaskLogic.DONE_GRAY_BOTTOM);
        check("done gray includes", gray.size() == 4);
        TaskLogic.sort(gray, 0);
        TaskLogic.sortDoneLast(gray);
        check("done gray last", gray.get(gray.size() - 1).done
                && !gray.get(0).done);
        check("done view hide mode", TaskLogic.filter(all, 3, null, "", now,
                TaskLogic.DONE_HIDE).size() == 1);
        check("done view gray mode", TaskLogic.filter(all, 3, null, "", now,
                TaskLogic.DONE_GRAY_BOTTOM).size() == 1);
        check("done default gray", TaskLogic.DONE_DEFAULT == TaskLogic.DONE_GRAY_BOTTOM);
        // sortDoneLast 穩定：未完成維持原順序
        List<Task> mix = new ArrayList<>();
        Task m1 = new Task(); m1.title = "a";
        Task m2 = new Task(); m2.title = "b"; m2.done = true;
        Task m3 = new Task(); m3.title = "c";
        Task m4 = new Task(); m4.title = "d"; m4.done = true;
        mix.add(m1); mix.add(m2); mix.add(m3); mix.add(m4);
        TaskLogic.sortDoneLast(mix);
        check("done last stable", mix.get(0).title.equals("a") && mix.get(1).title.equals("c")
                && mix.get(2).title.equals("b") && mix.get(3).title.equals("d"));

        // 顏色對應
        List<String> folders = new ArrayList<>();
        folders.add("個人"); folders.add("工作"); folders.add("購物");
        check("folder color stable", TaskLogic.folderColor("工作", folders)
                == TaskLogic.folderColor("工作", folders));
        check("folder color distinct", TaskLogic.folderColor("個人", folders)
                != TaskLogic.folderColor("工作", folders));
        check("folder color unknown ok", TaskLogic.folderColor("沒這清單", folders) != 0);
        check("importance urgent red", TaskLogic.importanceColor(2) == 0xFFD64545);
        check("importance normal blue", TaskLogic.importanceColor(1) == 0xFF3E7CB1);
        // 重要性只分一般／重要：舊低(0)→一般、舊一般(1)→一般、舊高(2)→重要
        check("importance options only normal urgent",
                TaskLogic.IMPORTANCE.length == 2
                && TaskLogic.IMPORTANCE[0].equals("一般")
                && TaskLogic.IMPORTANCE[1].equals("重要")
                && TaskLogic.IMPORTANCE_VALUES[0] == TaskLogic.IMPORTANCE_NORMAL
                && TaskLogic.IMPORTANCE_VALUES[1] == TaskLogic.IMPORTANCE_URGENT);
        check("importance legacy low as normal",
                TaskLogic.normalizeImportance(0) == TaskLogic.IMPORTANCE_NORMAL
                && TaskLogic.importanceName(0).equals("一般")
                && TaskLogic.importanceSelection(0) == 0
                && TaskLogic.importanceColor(0) == 0xFF3E7CB1);
        check("importance legacy normal kept",
                TaskLogic.normalizeImportance(1) == TaskLogic.IMPORTANCE_NORMAL
                && TaskLogic.importanceSelection(1) == 0);
        check("importance legacy high as urgent",
                TaskLogic.normalizeImportance(2) == TaskLogic.IMPORTANCE_URGENT
                && TaskLogic.importanceName(2).equals("重要")
                && TaskLogic.importanceSelection(2) == 1);
        Task legacyLow = new Task(); legacyLow.title = "舊低"; legacyLow.importance = 0;
        Task legacyHigh = new Task(); legacyHigh.title = "舊高"; legacyHigh.importance = 2;
        check("legacy low not urgent tier", !TaskLogic.isUrgent(legacyLow)
                && TaskLogic.tier(legacyLow) == 1);
        check("legacy high urgent pinned tier", TaskLogic.isUrgent(legacyHigh)
                && TaskLogic.tier(legacyHigh) == 0
                && TaskLogic.titleColor(legacyHigh) == 0xFFD64545);
        check("theme color wrap", TaskLogic.themeColor(5) == TaskLogic.themeColor(0)
                && TaskLogic.themeColor(-1) == TaskLogic.THEME_COLORS[4]);
        // 索引 0 原淺藍改綠色：舊設定 theme=0 直接對應新綠色，且與藍色（索引 1）明顯不同
        int green = TaskLogic.themeColor(0), blue = TaskLogic.themeColor(1);
        check("theme 0 is green", ((green >> 8) & 0xFF) > ((green >> 16) & 0xFF) + 30
                && ((green >> 8) & 0xFF) > (green & 0xFF) + 30);
        int dr = ((green >> 16) & 0xFF) - ((blue >> 16) & 0xFF);
        int dg = ((green >> 8) & 0xFF) - ((blue >> 8) & 0xFF);
        int db = (green & 0xFF) - (blue & 0xFF);
        check("theme green distinct from blue", dr * dr + dg * dg + db * db > 80 * 80);
        // 顯示排序藍、綠、橘、紫、灰；儲存索引不變（舊設定/備份 theme 值意義相同，不需遷移）
        StringBuilder orderNames = new StringBuilder();
        for (int idx : TaskLogic.THEME_DISPLAY_ORDER) orderNames.append(TaskLogic.THEME_NAMES[idx]);
        check("theme display order", "藍綠橘紫灰".equals(orderNames.toString()));
        check("theme stored index stable", TaskLogic.themeColor(0) == 0xFF2F9E5F
                && TaskLogic.themeColor(1) == 0xFF5B8DEF
                && TaskLogic.themeColor(2) == 0xFF7A6FF0
                && TaskLogic.themeColor(3) == 0xFFD96C4F
                && TaskLogic.themeColor(4) == 0xFF4F4F4F);
        check("folder first color green distinct from indigo",
                TaskLogic.FOLDER_COLORS[0] == green
                        && TaskLogic.FOLDER_COLORS[0] != TaskLogic.FOLDER_COLORS[5]);
        // 除刻意改綠的主題／清單第一色外，其餘配色仍避開綠色
        boolean noGreen = true;
        int[][] palettes = {TaskLogic.THEME_COLORS, TaskLogic.FOLDER_COLORS};
        for (int[] pal : palettes) for (int i = 0; i < pal.length; i++) {
            if (i == 0) continue;
            int col = pal[i];
            int r = (col >> 16) & 0xFF, g = (col >> 8) & 0xFF, b = col & 0xFF;
            if (g > r + 30 && g > b + 30) noGreen = false;
        }
        check("palette no unintended green", noGreen);

        // 雲端備份：包裝往返（含字串裡的大括號/跳脫）
        String storeJson = "{\"nextId\":3,\"folders\":[\"個人\"],\"tasks\":[{\"id\":1,\"title\":\"a{b}\\\"c\"}]}";
        String wrapped = BackupLogic.wrap(storeJson, "{\"theme\":2}", 123456789L);
        check("backup isBackup", BackupLogic.isBackup(wrapped));
        check("backup new app name", wrapped.contains("\"app\":\"TodoKun\""));
        check("backup old app name still accepted",
                BackupLogic.isBackup(wrapped.replace("TodoKun", "DoItLater")));
        check("backup store roundtrip", storeJson.equals(BackupLogic.extractObject(wrapped, "store")));
        check("backup settings roundtrip", "{\"theme\":2}".equals(BackupLogic.extractObject(wrapped, "settings")));
        check("backup savedAt", BackupLogic.savedAt(wrapped) == 123456789L);
        check("backup old format store", storeJson.equals(BackupLogic.extractObject(storeJson, "store")));
        check("backup old format no settings", BackupLogic.extractObject(storeJson, "settings") == null);
        check("backup fingerprint stable", BackupLogic.fingerprint(storeJson).equals(BackupLogic.fingerprint(storeJson)));
        check("backup fingerprint differs", !BackupLogic.fingerprint(storeJson).equals(BackupLogic.fingerprint(storeJson + " ")));
        // 輪替保留 3 份
        java.util.List<String> names = new java.util.ArrayList<>();
        names.add(BackupLogic.LATEST_NAME);
        names.add("doitlater-backup-20261210-090000.json");
        names.add("doitlater-backup-20261211-090000.json");
        names.add("doitlater-backup-20261212-090000.json");
        names.add("doitlater-backup-20261213-090000.json");
        names.add("其他檔案.txt");
        java.util.List<String> del = BackupLogic.rotationDeletions(names, 3);
        check("backup rotation keeps 3", del.size() == 1 && del.get(0).contains("20261210"));
        check("backup rotation under keep", BackupLogic.rotationDeletions(names.subList(0, 3), 3).isEmpty());
        check("backup newest dated", "doitlater-backup-20261213-090000.json".equals(BackupLogic.newestDated(names)));
        check("backup dated name valid", BackupLogic.isDatedBackup(BackupLogic.datedName(123456789L)));
        check("backup latest not dated", !BackupLogic.isDatedBackup(BackupLogic.LATEST_NAME));

        // 分區排序：重要置頂 → 一般 → 週期 → 灰色等待 → 已完成，區內維持原排序
        Task urg = new Task(); urg.title = "重要"; urg.importance = 2;
        Task urgP = new Task(); urgP.title = "重要週期"; urgP.importance = 2; urgP.repeat = 4;
        Task gen1 = new Task(); gen1.title = "一般1";
        Task gen2 = new Task(); gen2.title = "一般2";
        Task per = new Task(); per.title = "週期"; per.repeat = 4;
        Task wait = new Task(); wait.title = "等待"; wait.repeat = 4;
        wait.due = at(2026,12,16,9);
        TaskLogic.complete(wait, at(2026,12,16,10));
        Task fin = new Task(); fin.title = "完成"; fin.done = true;
        List<Task> tiers = new ArrayList<>();
        tiers.add(fin); tiers.add(per); tiers.add(gen2); tiers.add(wait);
        tiers.add(urgP); tiers.add(gen1); tiers.add(urg);
        TaskLogic.sortTiers(tiers);
        check("tier order", tiers.get(0).title.equals("重要週期")
                && tiers.get(1).title.equals("重要")
                && tiers.get(2).title.equals("一般2")
                && tiers.get(3).title.equals("一般1")
                && tiers.get(4).title.equals("週期")
                && tiers.get(5).title.equals("等待")
                && tiers.get(6).title.equals("完成"));
        check("urgent title red", TaskLogic.titleColor(urg) == 0xFFD64545);
        check("general title dark", TaskLogic.titleColor(gen1) == 0xFF1A2A3A);
        check("waiting title gray", TaskLogic.titleColor(wait) == 0xFF9AA8B5);
        // 灰色等待：隱藏模式也顯示、角標不計、已完成檢視看得到
        List<Task> wl = new ArrayList<>(); wl.add(wait); wl.add(gen1); wl.add(fin);
        check("waiting shown in hide mode", TaskLogic.filter(wl, 0, null, "", now,
                TaskLogic.DONE_HIDE).size() == 2);
        check("waiting in done view", TaskLogic.filter(wl, 3, null, "", now,
                TaskLogic.DONE_HIDE).size() == 2);
        check("waiting not badge count", Badge.countOpen(wl) == 1);
        check("next restore at", TaskLogic.nextRestoreAt(wl, now) == wait.repeatRestoreAt);

        // 清單卡片備註：有備註才顯示，設定關閉或空白不顯示
        check("card note shown", TaskLogic.noteForCard("  買牛奶\n第二行  ", true)
                .equals("買牛奶\n第二行"));
        check("card note hidden by setting", TaskLogic.noteForCard("買牛奶", false).isEmpty());
        check("card note empty", TaskLogic.noteForCard("", true).isEmpty());
        check("card note blank", TaskLogic.noteForCard("  \n ", true).isEmpty());
        check("card note null", TaskLogic.noteForCard(null, true).isEmpty());

        // 舊版撥打／傳訊／回覆待辦轉一般工作，聯絡資訊併入備註不遺失
        for (int legacy : new int[]{1, 2, 4}) {
            Task lt = new Task(); lt.title = "舊事項"; lt.note = "原備註";
            lt.type = legacy; lt.contactName = "小明"; lt.phone = "0912";
            check("legacy migrate " + legacy, TaskLogic.migrateLegacyContactTask(lt)
                    && lt.type == TaskLogic.TYPE_GENERAL
                    && lt.title.equals("舊事項")
                    && lt.note.contains("原備註") && lt.note.contains("聯絡人：小明")
                    && lt.note.contains("電話：0912")
                    && lt.contactName.isEmpty() && lt.phone.isEmpty());
            check("legacy migrate idempotent " + legacy,
                    !TaskLogic.migrateLegacyContactTask(lt)
                    && lt.note.indexOf("小明") == lt.note.lastIndexOf("小明"));
        }
        // 舊稍後閱讀資料：type 原值保留不遺失，閱讀按鈕改看有無網址
        Task read = new Task(); read.type = TaskLogic.TYPE_READ; read.url = "https://example.com";
        check("legacy read type value kept", !TaskLogic.migrateLegacyContactTask(read)
                && read.type == TaskLogic.TYPE_READ
                && TaskLogic.hasUrl(read));
        Task noTypeUrl = new Task(); noTypeUrl.type = TaskLogic.TYPE_GENERAL;
        noTypeUrl.url = "https://example.com/a";
        check("url button ignores type", TaskLogic.hasUrl(noTypeUrl));
        Task typeNoUrl = new Task(); typeNoUrl.type = TaskLogic.TYPE_READ;
        check("no url no read button", !TaskLogic.hasUrl(typeNoUrl)
                && !TaskLogic.hasUrl(null));
        Task blankUrl = new Task(); blankUrl.url = "  ";
        check("blank url no read button", !TaskLogic.hasUrl(blankUrl));
        // 分享加入：擷取網址、主旨當標題、全文進備註；沒主旨用第一行；空白不加入
        Task shared = TaskLogic.sharedTask("看這個 https://example.com/x 好", "好文章", 123L);
        check("shared task added", shared != null
                && shared.title.equals("好文章")
                && shared.url.equals("https://example.com/x")
                && shared.note.contains("看這個") && shared.created == 123L
                && TaskLogic.hasUrl(shared));
        Task shared2 = TaskLogic.sharedTask("第一行標題\nhttps://example.com/y", null, 456L);
        check("shared task first line title", shared2 != null
                && shared2.title.equals("第一行標題")
                && shared2.url.equals("https://example.com/y"));
        check("shared blank rejected", TaskLogic.sharedTask("  ", "x", 1L) == null
                && TaskLogic.sharedTask(null, "x", 1L) == null);

        // 採買清單：已存在用同一個不重複建，不存在自動建立
        List<String> fl = new ArrayList<>(); fl.add("個人"); fl.add("採買清單");
        check("shopping folder exists reused", TaskLogic.ensureFolder(fl, "採買清單") == 1
                && fl.size() == 2);
        List<String> fl2 = new ArrayList<>(); fl2.add("個人");
        check("shopping folder created", TaskLogic.ensureFolder(fl2, TaskLogic.SHOPPING_FOLDER) == 1
                && fl2.size() == 2 && fl2.get(1).equals("採買清單"));
        check("shopping folder ensure again no dup",
                TaskLogic.ensureFolder(fl2, "採買清單") == 1 && fl2.size() == 2);
        // 採買欄位：第一欄預設「待買清單」，第二欄是採買項目；一般待辦維持標題／備註
        Task shopNew = TaskLogic.newShoppingTask();
        check("shopping default title preset",
                shopNew.title.equals("待買清單")
                && shopNew.folder.equals(TaskLogic.SHOPPING_FOLDER)
                && shopNew.type == TaskLogic.TYPE_GENERAL
                && shopNew.note.isEmpty());
        check("shopping field hints",
                TaskLogic.titleHint(true).equals("待買清單")
                && TaskLogic.noteHint(true).contains("採買項目"));
        check("normal field hints unchanged",
                TaskLogic.titleHint(false).equals("標題")
                && TaskLogic.noteHint(false).equals("備註"));
        // 舊採買資料不被改寫：既有標題／備註原樣保留，卡片備註照常顯示
        Task shopOld = new Task(); shopOld.title = "牛奶"; shopOld.note = "全聯";
        shopOld.folder = TaskLogic.SHOPPING_FOLDER;
        check("old shopping data untouched",
                shopOld.title.equals("牛奶")
                && TaskLogic.noteForCard(shopOld.note, true).equals("全聯"));


        // 統計：週期灰色等待不算待辦也不算完成，算在所有工作；清單件數含全部
        Task so1 = new Task(); so1.folder = "個人";
        Task so2 = new Task(); so2.folder = "工作"; so2.importance = 2;
        Task sd1 = new Task(); sd1.folder = "個人"; sd1.done = true;
        Task sw1 = new Task(); sw1.folder = "個人"; sw1.done = true;
        sw1.repeat = 4; sw1.repeatRestoreAt = at(2027,1,9,9);
        List<Task> statAll = new ArrayList<>();
        statAll.add(so1); statAll.add(so2); statAll.add(sd1); statAll.add(sw1);
        List<String> statFolders = new ArrayList<>();
        statFolders.add("個人"); statFolders.add("工作"); statFolders.add("採買清單");
        TaskLogic.Stats st = TaskLogic.stats(statAll, statFolders);
        check("stats open excludes waiting", st.open == 2);
        check("stats done excludes waiting", st.done == 1);
        check("stats waiting", st.waiting == 1);
        check("stats all includes waiting", st.all == 4
                && st.all == st.open + st.done + st.waiting);
        check("stats folder counts all", st.folderCounts[0] == 3
                && st.folderCounts[1] == 1 && st.folderCounts[2] == 0);
        check("stats empty", TaskLogic.stats(new ArrayList<Task>(), statFolders).all == 0);
        check("stats null tasks", TaskLogic.stats(null, statFolders).all == 0);
        // 統計跳轉檢視：所有工作(4)全列、完成(3)含等待、待辦(0)不含一般已完成
        check("view all lists everything", TaskLogic.filter(statAll, 4, null, "", now,
                TaskLogic.DONE_HIDE).size() == 4);
        check("view all folder match count", TaskLogic.filter(statAll, 4, "個人", "", now,
                TaskLogic.DONE_HIDE).size() == st.folderCounts[0]);
        check("view done count", TaskLogic.filter(statAll, 3, null, "", now,
                TaskLogic.DONE_HIDE).size() == st.done + st.waiting);
        check("view open plus waiting", TaskLogic.filter(statAll, 0, null, "", now,
                TaskLogic.DONE_HIDE).size() == st.open + st.waiting);

        // meta 不寫清單，只留重要性／到期／提醒／週期／恢復
        Task mt = new Task(); mt.folder = "個人"; mt.type = TaskLogic.TYPE_GENERAL;
        check("meta empty for plain task",
                TaskLogic.metaParts(mt, "", "", "", false).isEmpty());
        mt.importance = 0; mt.due = at(2026,12,20,9); mt.repeat = 3;
        List<String> mp = TaskLogic.metaParts(mt, "12/20 09:00", "", "", true);
        // 舊低視為一般，meta 不再寫重要性低
        check("meta keeps useful only", mp.size() == 2
                && mp.get(0).contains("到期") && mp.get(0).contains("已逾期")
                && mp.get(1).equals("每週")
                && !mp.toString().contains("重要性"));
        check("meta no folder", !mp.toString().contains("一般工作")
                && !mp.toString().contains("個人"));
        Task mu = new Task(); mu.importance = 2;
        check("meta urgent only", TaskLogic.metaParts(mu, "", "", "", false)
                .toString().equals("[重要]"));
        Task mw = new Task(); mw.done = true; mw.repeat = 4;
        mw.repeatRestoreAt = at(2027,1,9,9); mw.due = at(2027,1,16,9);
        mw.reminder = at(2027,1,15,9);
        List<String> mwp = TaskLogic.metaParts(mw, "1/16 09:00", "1/15 09:00",
                "1/9 09:00", false);
        check("meta waiting restore no reminder", mwp.toString().contains("1/9 09:00 恢復")
                && !mwp.toString().contains("提醒"));

        // 提醒排程時間：有提醒用提醒，沒提醒用到期，都沒設不排
        long rnow = at(2026,12,16,12);
        Task rt = new Task(); rt.due = at(2026,12,17,9); rt.reminder = at(2026,12,17,8);
        check("effective reminder prefers reminder",
                TaskLogic.effectiveReminder(rt) == at(2026,12,17,8));
        rt.reminder = 0;
        check("effective reminder falls back to due",
                TaskLogic.effectiveReminder(rt) == at(2026,12,17,9));
        rt.due = 0;
        check("effective reminder none", TaskLogic.effectiveReminder(rt) == 0
                && !TaskLogic.missedReminder(rt, rnow) && !TaskLogic.staleReminder(rt, rnow));
        // 錯過補跳：窗口內補、已跳過不補、未來不補、已完成不補、太舊不補只標記
        Task rm = new Task(); rm.reminder = at(2026,12,16,11);
        check("missed within window", TaskLogic.missedReminder(rm, rnow)
                && !TaskLogic.staleReminder(rm, rnow));
        rm.reminderFiredAt = rm.reminder;
        check("missed already fired no repeat", !TaskLogic.missedReminder(rm, rnow));
        rm.reminderFiredAt = 0; rm.reminder = at(2026,12,16,13);
        check("future reminder not missed", !TaskLogic.missedReminder(rm, rnow)
                && !TaskLogic.staleReminder(rm, rnow));
        rm.reminder = at(2026,12,16,11); rm.done = true;
        check("done reminder not missed", !TaskLogic.missedReminder(rm, rnow));
        rm.done = false; rm.reminder = at(2026,12,14,11);
        check("stale reminder no catch-up spam", !TaskLogic.missedReminder(rm, rnow)
                && TaskLogic.staleReminder(rm, rnow));
        rm.reminder = rnow - TaskLogic.MISSED_WINDOW_MS;
        check("missed window boundary inclusive", TaskLogic.missedReminder(rm, rnow));
        rm.reminder = rnow - TaskLogic.MISSED_WINDOW_MS - 1;
        check("missed window boundary stale", TaskLogic.staleReminder(rm, rnow));
        // 稍後再提醒/改時間後 firedAt 小於新時間，會再跳
        rm.reminder = at(2026,12,16,11); rm.reminderFiredAt = at(2026,12,16,10);
        check("snoozed reminder fires again", TaskLogic.missedReminder(rm, rnow));

        // 鬧鐘排程方式：有精確權限用精確鬧鐘，沒權限用鬧鐘等級（不可用一般鬧鐘，會被休眠延後）
        check("alarm exact when allowed",
                TaskLogic.alarmMode(true) == TaskLogic.ALARM_EXACT_IDLE);
        check("alarm clock fallback when no exact permission",
                TaskLogic.alarmMode(false) == TaskLogic.ALARM_CLOCK);

        // 清除已完成：只清一般已完成，週期灰色等待與未完成保留
        Task co = new Task(); co.title = "待辦"; co.folder = "個人";
        Task cd1 = new Task(); cd1.title = "完成1"; cd1.folder = "個人"; cd1.done = true;
        Task cd2 = new Task(); cd2.title = "週期最後一期完成"; cd2.folder = "工作";
        cd2.done = true; cd2.repeat = 3; // repeatRestoreAt=0，非等待，可清
        Task cw = new Task(); cw.title = "週期等待"; cw.folder = "個人";
        cw.done = true; cw.repeat = 4; cw.repeatRestoreAt = at(2027,1,9,9);
        List<Task> clearAll = new ArrayList<>();
        clearAll.add(co); clearAll.add(cd1); clearAll.add(cd2); clearAll.add(cw);
        check("clearable count excludes waiting and open",
                TaskLogic.clearableDoneCount(clearAll) == 2
                && TaskLogic.isClearableDone(cd1) && TaskLogic.isClearableDone(cd2)
                && !TaskLogic.isClearableDone(cw) && !TaskLogic.isClearableDone(co)
                && !TaskLogic.isClearableDone(null));
        check("clear completed removes only done",
                TaskLogic.clearCompleted(clearAll) == 2 && clearAll.size() == 2
                && clearAll.contains(co) && clearAll.contains(cw));
        TaskLogic.Stats cst = TaskLogic.stats(clearAll, statFolders);
        check("stats after clear", cst.done == 0 && cst.open == 1
                && cst.waiting == 1 && cst.all == 2);
        check("clear completed again none",
                TaskLogic.clearCompleted(clearAll) == 0 && clearAll.size() == 2);
        check("clear completed null safe",
                TaskLogic.clearCompleted(null) == 0
                && TaskLogic.clearableDoneCount(null) == 0);

        // 內建清單（個人／工作／採買清單）只能改名不能刪除，新增清單才可刪
        List<String> bf = new ArrayList<>();
        bf.add("個人"); bf.add("工作"); bf.add("採買清單"); bf.add("旅遊");
        List<String> builtin = TaskLogic.legacyBuiltinFolders(bf);
        check("legacy builtin identified", builtin.size() == 3
                && builtin.contains("個人") && builtin.contains("工作")
                && builtin.contains("採買清單") && !builtin.contains("旅遊"));
        check("builtin cannot delete", !TaskLogic.canDeleteFolder("個人", builtin)
                && !TaskLogic.canDeleteFolder("工作", builtin)
                && !TaskLogic.canDeleteFolder("採買清單", builtin));
        check("user folder can delete", TaskLogic.canDeleteFolder("旅遊", builtin));
        Task bt = new Task(); bt.folder = "個人";
        List<Task> bts = new ArrayList<>(); bts.add(bt);
        check("delete builtin refused", !TaskLogic.deleteFolder(bf, builtin, bts, "個人")
                && bf.contains("個人") && "個人".equals(bt.folder));
        // 改名後標記跟著改，仍不可刪；自己新增同名「個人」不帶標記，可刪
        bf.set(bf.indexOf("個人"), "生活");
        TaskLogic.renameBuiltinFolder(builtin, "個人", "生活");
        bt.folder = "生活";
        check("renamed builtin still cannot delete",
                !TaskLogic.canDeleteFolder("生活", builtin)
                && !TaskLogic.deleteFolder(bf, builtin, bts, "生活"));
        bf.add("個人");
        check("user-added same name can delete", TaskLogic.canDeleteFolder("個人", builtin));
        // 刪除新增清單：事項移到第一個清單
        Task ut = new Task(); ut.folder = "旅遊"; bts.add(ut);
        check("delete user folder moves tasks",
                TaskLogic.deleteFolder(bf, builtin, bts, "旅遊")
                && !bf.contains("旅遊") && bf.get(0).equals(ut.folder));
        // 採買清單自動建立時帶內建標記
        List<String> sf = new ArrayList<>(); sf.add("個人");
        List<String> sb = new ArrayList<>(); sb.add("個人");
        TaskLogic.ensureBuiltinFolder(sf, sb, "採買清單");
        check("shopping auto-created is builtin", sf.contains("採買清單")
                && !TaskLogic.canDeleteFolder("採買清單", sb));
        check("legacy builtin null safe", TaskLogic.legacyBuiltinFolders(null).isEmpty()
                && !TaskLogic.canDeleteFolder(null, builtin));

        // 新增清單即時顯示：addFolder 真的新增才回 true，呼叫端據此刷新設定頁/主畫面
        List<String> af = new ArrayList<>();
        af.add("個人"); af.add("工作"); af.add("採買清單");
        check("add folder new", TaskLogic.addFolder(af, "哈哈") && af.contains("哈哈")
                && af.size() == 4);
        check("add folder duplicate no-op", !TaskLogic.addFolder(af, "哈哈")
                && af.size() == 4);
        check("add folder blank no-op", !TaskLogic.addFolder(af, "  ")
                && !TaskLogic.addFolder(af, null) && af.size() == 4);
        check("add folder trims", TaskLogic.addFolder(af, " 旅遊 ")
                && af.contains("旅遊") && !af.contains(" 旅遊 "));

        // 清單改顏色：自選優先、沒選用舊預設（前 8 色輪替不變）
        Map<String, Integer> fcolors = new LinkedHashMap<>();
        check("folder color default unchanged",
                TaskLogic.folderColor("個人", af, fcolors) == TaskLogic.FOLDER_COLORS[0]
                && TaskLogic.folderColor("工作", af, fcolors) == TaskLogic.FOLDER_COLORS[1]
                && TaskLogic.folderColor("採買清單", af, fcolors) == TaskLogic.FOLDER_COLORS[2]
                && TaskLogic.folderColor("哈哈", af, fcolors) == TaskLogic.FOLDER_COLORS[3]);
        check("set folder color", TaskLogic.setFolderColor(fcolors, "哈哈", 0xFF3E7CB1)
                && TaskLogic.folderColor("哈哈", af, fcolors) == 0xFF3E7CB1);
        check("set folder color rejects off-palette",
                !TaskLogic.setFolderColor(fcolors, "哈哈", 0xFF123456)
                && TaskLogic.folderColor("哈哈", af, fcolors) == 0xFF3E7CB1);
        check("folder color other folders unaffected",
                TaskLogic.folderColor("個人", af, fcolors) == TaskLogic.FOLDER_COLORS[0]);
        // 改名顏色跟著走；刪除清單顏色一併移除
        af.set(af.indexOf("哈哈"), "呵呵");
        TaskLogic.renameFolderColor(fcolors, "哈哈", "呵呵");
        check("rename folder keeps color",
                TaskLogic.folderColor("呵呵", af, fcolors) == 0xFF3E7CB1
                && !fcolors.containsKey("哈哈"));
        List<Task> cts = new ArrayList<>();
        Task ct = new Task(); ct.folder = "呵呵"; cts.add(ct);
        check("delete folder removes color",
                TaskLogic.deleteFolder(af, builtin, cts, "呵呵", fcolors)
                && !fcolors.containsKey("呵呵") && af.get(0).equals(ct.folder));
        check("folder color null safe",
                TaskLogic.folderColor("個人", af, null) == TaskLogic.FOLDER_COLORS[0]
                && !TaskLogic.setFolderColor(null, "個人", 0xFF3E7CB1));
        // 備份包裝保留 folderColors（Store 存讀同一欄位，雲端/匯出共用）
        String colorStore = "{\"folders\":[\"個人\",\"哈哈\"],"
                + "\"folderColors\":{\"哈哈\":-12682063},\"tasks\":[]}";
        String colorWrapped = BackupLogic.wrap(colorStore, "{}", 999L);
        check("backup keeps folder colors",
                colorStore.equals(BackupLogic.extractObject(colorWrapped, "store")));

        System.out.println(fail == 0 ? "ALL OK" : fail + " FAILED");
        if (fail > 0) System.exit(1);
    }
}
