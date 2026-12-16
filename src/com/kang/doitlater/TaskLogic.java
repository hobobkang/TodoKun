package com.kang.doitlater;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class TaskLogic {
    // 類型功能已移除，畫面不再顯示或篩選；type 欄位只為舊資料／備份相容保留，
    // 讀入原值、存檔寫回，不遺失。舊版撥打(1)／傳訊(2)／回覆(4)仍把聯絡資訊併入備註。
    public static final int TYPE_GENERAL = 0;
    public static final int TYPE_READ = 3;

    /** 有網址就顯示卡片「閱讀」按鈕，不再看舊類型欄位。 */
    public static boolean hasUrl(Task t) {
        return t != null && t.url != null && !t.url.trim().isEmpty();
    }

    /** 分享進來的文字建立待辦：網址自動擷取，標題用主旨或第一行。空白回傳 null。 */
    public static Task sharedTask(String text, String subject, long now) {
        if (text == null || text.trim().isEmpty()) return null;
        Task t = new Task();
        t.url = extractUrl(text);
        String title = subject != null && !subject.trim().isEmpty()
                ? subject.trim() : text.trim().split("\n")[0].trim();
        t.title = title.length() > 40 ? title.substring(0, 40) : title;
        t.note = text.trim();
        t.created = now;
        return t;
    }

    /** 舊版撥打／傳訊／回覆待辦：標題保留，聯絡人與電話併入備註，不遺失。 */
    public static boolean migrateLegacyContactTask(Task t) {
        if (t == null || t.type == TYPE_GENERAL || t.type == TYPE_READ) return false;
        StringBuilder extra = new StringBuilder();
        if (t.contactName != null && !t.contactName.trim().isEmpty())
            extra.append("聯絡人：").append(t.contactName.trim());
        if (t.phone != null && !t.phone.trim().isEmpty()) {
            if (extra.length() > 0) extra.append("\n");
            extra.append("電話：").append(t.phone.trim());
        }
        if (extra.length() > 0) {
            String note = t.note == null ? "" : t.note.trim();
            t.note = note.isEmpty() ? extra.toString() : note + "\n" + extra;
        }
        t.type = TYPE_GENERAL;
        t.contactName = "";
        t.phone = "";
        return true;
    }
    public static final String SHOPPING_FOLDER = "採買清單";
    // 採買新增：第一欄（標題）直接叫「待買清單」並預設寫上（可改），
    // 第二欄（備註）才是要採買的項目；一般待辦欄位名稱維持標題／備註。
    public static final String SHOPPING_DEFAULT_TITLE = "待買清單";

    /** 編輯畫面第一欄提示：採買時是「待買清單」，一般待辦是「標題」。 */
    public static String titleHint(boolean shopping) {
        return shopping ? SHOPPING_DEFAULT_TITLE : "標題";
    }

    /** 編輯畫面第二欄提示：採買時是採買項目（可多行），一般待辦是「備註」。 */
    public static String noteHint(boolean shopping) {
        return shopping ? "採買項目（要買的東西，可多行）" : "備註";
    }

    /** 從「＋採買清單」新增的預設事項：標題預填「待買清單」，項目寫在備註。 */
    public static Task newShoppingTask() {
        Task t = new Task();
        t.folder = SHOPPING_FOLDER;
        t.type = TYPE_GENERAL;
        t.title = SHOPPING_DEFAULT_TITLE;
        return t;
    }

    /** 確保清單存在（已存在就用同一個，不重複建），回傳它在清單列表的位置。 */
    public static int ensureFolder(List<String> folders, String name) {
        int i = folders.indexOf(name);
        if (i >= 0) return i;
        folders.add(name);
        return folders.size() - 1;
    }

    // 內建清單只能改名、不能刪除；使用者新增的清單才可刪除。
    // 判定以建立來源標記（builtinFolders）為準，不看目前名稱：
    // 內建清單改名後標記跟著改名，仍不可刪；使用者自己新增同名清單不帶標記，可刪。
    public static final String[] BUILTIN_FOLDERS = {"個人", "工作", SHOPPING_FOLDER};

    public static boolean isBuiltinFolder(String name, List<String> builtinFolders) {
        return name != null && builtinFolders != null && builtinFolders.contains(name);
    }

    public static boolean canDeleteFolder(String name, List<String> builtinFolders) {
        return name != null && !isBuiltinFolder(name, builtinFolders);
    }

    /** 舊資料沒有來源標記：已存在的個人／工作／採買清單辨識為內建，其他視為新增。 */
    public static List<String> legacyBuiltinFolders(List<String> folders) {
        List<String> out = new ArrayList<>();
        if (folders != null) for (String f : folders) {
            for (String b : BUILTIN_FOLDERS) if (b.equals(f) && !out.contains(f)) out.add(f);
        }
        return out;
    }

    /** 內建清單改名：標記跟著改，改名後仍不可刪。 */
    public static void renameBuiltinFolder(List<String> builtinFolders, String oldName, String newName) {
        if (builtinFolders == null) return;
        int i = builtinFolders.indexOf(oldName);
        if (i >= 0) builtinFolders.set(i, newName);
    }

    /** 確保內建清單存在並帶標記（如採買清單自動建立時）。 */
    public static int ensureBuiltinFolder(List<String> folders, List<String> builtinFolders, String name) {
        int i = ensureFolder(folders, name);
        if (builtinFolders != null && !builtinFolders.contains(name)) builtinFolders.add(name);
        return i;
    }

    /**
     * 刪除使用者新增的清單：事項移到第一個清單，不刪除事項。
     * 內建清單或只剩一個清單時不刪，回傳 false。
     */
    public static boolean deleteFolder(List<String> folders, List<String> builtinFolders,
                                       List<Task> tasks, String name) {
        return deleteFolder(folders, builtinFolders, tasks, name, null);
    }

    public static boolean deleteFolder(List<String> folders, List<String> builtinFolders,
                                       List<Task> tasks, String name,
                                       Map<String, Integer> folderColors) {
        if (folders == null || folders.size() <= 1 || !folders.contains(name)
                || !canDeleteFolder(name, builtinFolders)) return false;
        folders.remove(name);
        if (folderColors != null) folderColors.remove(name);
        String fallback = folders.get(0);
        if (tasks != null) for (Task t : tasks) if (name.equals(t.folder)) t.folder = fallback;
        return true;
    }

    /** 新增清單（已存在不重複建）；回傳是否真的新增，呼叫端據此即時刷新畫面。 */
    public static boolean addFolder(List<String> folders, String name) {
        if (folders == null || name == null) return false;
        String n = name.trim();
        if (n.isEmpty() || folders.contains(n)) return false;
        folders.add(n);
        return true;
    }

    // 重要性只分一般／重要。儲存值沿用舊編號（1=一般、2=重要），
    // 舊版低(0)與一般(1)都視為一般、舊版高(2)視為重要，備份還原不遺失。
    public static final int IMPORTANCE_NORMAL = 1;
    public static final int IMPORTANCE_URGENT = 2;
    public static final String[] IMPORTANCE = {"一般", "重要"};
    public static final int[] IMPORTANCE_VALUES = {IMPORTANCE_NORMAL, IMPORTANCE_URGENT};
    public static int normalizeImportance(int importance) {
        return importance >= IMPORTANCE_URGENT ? IMPORTANCE_URGENT : IMPORTANCE_NORMAL;
    }
    public static String importanceName(int importance) {
        return normalizeImportance(importance) == IMPORTANCE_URGENT ? "重要" : "一般";
    }
    /** 編輯畫面下拉位置：0=一般、1=重要（舊低也落在一般）。 */
    public static int importanceSelection(int importance) {
        return normalizeImportance(importance) == IMPORTANCE_URGENT ? 1 : 0;
    }
    public static final String[] REPEATS = {"不重複", "每天", "每個工作天", "每週", "每月", "每年"};

    // 已完成事項顯示方式
    public static final int DONE_HIDE = 0;        // 隱藏（切到已完成檢視仍看得到）
    public static final int DONE_GRAY_BOTTOM = 1; // 灰色移到最下方（一般事項加刪除線，週期事項不加）
    public static final int DONE_DEFAULT = DONE_GRAY_BOTTOM;

    // 主題顏色（全 App 共用；儲存索引固定不變，排序只改設定頁顯示順序，
    // 已選顏色與備份還原的 theme 索引都不受影響）
    // 儲存索引：0=綠（原淺藍）、1=藍、2=紫、3=橘、4=灰
    public static final int[] THEME_COLORS = {0xFF2F9E5F, 0xFF5B8DEF, 0xFF7A6FF0, 0xFFD96C4F, 0xFF4F4F4F};
    public static final String[] THEME_NAMES = {"綠", "藍", "紫", "橘", "灰"};
    // 設定頁顯示順序：藍、綠、橘、紫、灰
    public static final int[] THEME_DISPLAY_ORDER = {1, 0, 3, 2, 4};
    public static int themeColor(int idx) {
        return THEME_COLORS[((idx % THEME_COLORS.length) + THEME_COLORS.length) % THEME_COLORS.length];
    }

    // 清單配色（卡片左側色條；第一色改綠色，與藍紫色拉開差距）
    // 前 8 色是舊版預設配色（順序不變，舊資料預設色不變），後面是改色色票多給的選擇。
    public static final int[] FOLDER_COLORS = {
            0xFF2F9E5F, 0xFF7A6FF0, 0xFFD96C4F, 0xFFC65D8F,
            0xFFC98A2B, 0xFF4F5FA8, 0xFF9A6B4F, 0xFF5A6B7A,
            0xFF3E7CB1, 0xFF2A9D8F};
    // 預設配色只用前 8 色輪替，與舊版完全相同
    private static final int DEFAULT_FOLDER_COLOR_COUNT = 8;

    /** 依清單在清單列表中的位置配色，同一清單永遠同色；不在列表裡用名稱雜湊。 */
    public static int folderColor(String folder, List<String> folders) {
        int i = folders == null ? -1 : folders.indexOf(folder);
        if (i < 0) i = Math.abs(folder == null ? 0 : folder.hashCode());
        return FOLDER_COLORS[i % DEFAULT_FOLDER_COLOR_COUNT];
    }

    /** 使用者自選顏色優先，沒選過用預設配色。 */
    public static int folderColor(String folder, List<String> folders,
                                  Map<String, Integer> folderColors) {
        if (folderColors != null && folder != null) {
            Integer c = folderColors.get(folder);
            if (c != null && isFolderColor(c)) return c;
        }
        return folderColor(folder, folders);
    }

    public static boolean isFolderColor(int color) {
        for (int c : FOLDER_COLORS) if (c == color) return true;
        return false;
    }

    /** 設定清單顏色；只接受色票上的顏色。 */
    public static boolean setFolderColor(Map<String, Integer> folderColors,
                                         String folder, int color) {
        if (folderColors == null || folder == null || folder.isEmpty()
                || !isFolderColor(color)) return false;
        folderColors.put(folder, color);
        return true;
    }

    /** 清單改名時自選顏色跟著改名。 */
    public static void renameFolderColor(Map<String, Integer> folderColors,
                                         String oldName, String newName) {
        if (folderColors == null || oldName == null || newName == null) return;
        Integer c = folderColors.remove(oldName);
        if (c != null) folderColors.put(newName, c);
    }

    /** 重要性顏色：重要=紅、一般=藍（舊低視為一般）。 */
    public static int importanceColor(int importance) {
        return normalizeImportance(importance) == IMPORTANCE_URGENT
                ? 0xFFD64545 : 0xFF3E7CB1;
    }


    public static long nextOccurrence(long from, int repeat) {
        if (from <= 0 || repeat == 0) return 0;
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(from);
        switch (repeat) {
            case 1: c.add(Calendar.DAY_OF_YEAR, 1); break;
            case 2:
                do { c.add(Calendar.DAY_OF_YEAR, 1); }
                while (c.get(Calendar.DAY_OF_WEEK) == Calendar.SATURDAY
                        || c.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY);
                break;
            case 3: c.add(Calendar.WEEK_OF_YEAR, 1); break;
            case 4: c.add(Calendar.MONTH, 1); break;
            case 5: c.add(Calendar.YEAR, 1); break;
            default: return 0;
        }
        return c.getTimeInMillis();
    }

    public static final long WEEK_MS = 7L * 86400000L;
    public static final long TWO_DAYS_MS = 2L * 86400000L;

    /** 清單卡片要顯示的備註：設定關閉、沒有備註或只有空白時回傳空字串。 */
    public static String noteForCard(String note, boolean showNotes) {
        if (!showNotes || note == null) return "";
        return note.trim();
    }

    public static boolean isUrgent(Task t) { return normalizeImportance(t.importance) == IMPORTANCE_URGENT; }
    public static boolean isPeriodic(Task t) { return t.repeat > 0; }
    /** 週期事項已勾選完成、灰色等待下一期恢復的狀態。 */
    public static boolean isWaiting(Task t) { return t.done && t.repeatRestoreAt > 0; }

    /** 實際跳通知的時間：有設提醒用提醒，沒設提醒但有到期就到期時跳，避免設了時間卻無聲沒通知。 */
    public static long effectiveReminder(Task t) {
        if (t == null) return 0;
        return t.reminder > 0 ? t.reminder : t.due;
    }

    /** 鬧鐘排程方式：有精確權限用精確鬧鐘；沒有就用鬧鐘等級（setAlarmClock），
        不能用一般鬧鐘，否則手機休眠（Doze）會延後到開軟體才補跳。 */
    public static final int ALARM_EXACT_IDLE = 1;
    public static final int ALARM_CLOCK = 2;
    public static int alarmMode(boolean exactAllowed) {
        return exactAllowed ? ALARM_EXACT_IDLE : ALARM_CLOCK;
    }

    /** 錯過補跳窗口：24 小時內錯過的提醒開啟軟體/開機時補跳，更舊的不補（避免舊待辦一次噴一堆）。 */
    public static final long MISSED_WINDOW_MS = 24L * 3600 * 1000;

    /** 提醒時間已到、還沒跳過、且在補跳窗口內。 */
    public static boolean missedReminder(Task t, long now) {
        if (t == null || t.done) return false;
        long eff = effectiveReminder(t);
        return eff > 0 && eff <= now && t.reminderFiredAt < eff
                && now - eff <= MISSED_WINDOW_MS;
    }

    /** 提醒時間已過超過補跳窗口且沒跳過：靜默標記已處理，不再補跳。 */
    public static boolean staleReminder(Task t, long now) {
        if (t == null || t.done) return false;
        long eff = effectiveReminder(t);
        return eff > 0 && eff <= now && t.reminderFiredAt < eff
                && now - eff > MISSED_WINDOW_MS;
    }
    /** 刪除線只給一般已完成事項；週期事項完成後灰色但不加刪除線。 */
    public static boolean useStrikethrough(Task t) { return t.done && !isPeriodic(t); }
    /** 重要未完成標題紅字；已完成／等待中灰字。 */
    public static int titleColor(Task t) {
        if (t.done) return 0xFF9AA8B5;
        return isUrgent(t) ? importanceColor(IMPORTANCE_URGENT) : 0xFF1A2A3A;
    }

    /**
     * 恢復白色的提前量：每週／每個工作天到期前兩天；每月／每年到期前一週；
     * 每天週期太短，維持勾選後立刻進入下一期白色（提前量一週）。
     */
    public static long restoreLeadMs(int repeat) {
        if (repeat == 2 || repeat == 3) return TWO_DAYS_MS;
        return WEEK_MS;
    }

    /**
     * 下一期恢復白色的時間：依週期提前量（每週／工作天前兩天、每月／每年前一週，
     * 含剛好那一刻）。沒有到期日時以提醒／週期基準時間為準；提醒若比恢復時間還早，
     * 提前到提醒前一分鐘恢復，提醒才不會被灰色狀態吃掉。
     */
    public static long restoreTime(long nextDue, long nextReminder, long nextBase, int repeat) {
        long when = nextDue > 0 ? nextDue : (nextReminder > 0 ? nextReminder : nextBase);
        long at = when - restoreLeadMs(repeat);
        if (nextReminder > 0 && nextReminder <= at) at = nextReminder - 60000L;
        return at;
    }

    /**
     * 依目前規則重算灰色等待中的恢復時間（舊版排的鬧鐘也要跟著改）。
     * 只重算有到期／提醒時間的（可確定推算、重複呼叫不會漂移）；
     * 回傳有變動的筆數，呼叫端要存檔並重排鬧鐘。
     */
    public static int recalcRestoreTimes(List<Task> tasks) {
        int changed = 0;
        if (tasks != null) for (Task t : tasks) {
            if (isWaiting(t) && (t.due > 0 || t.reminder > 0)) {
                long at = restoreTime(t.due, t.reminder, 0, t.repeat);
                if (at != t.repeatRestoreAt) { t.repeatRestoreAt = at; changed++; }
            }
        }
        return changed;
    }

    private static void clearCyclePrev(Task t) {
        t.repeatRestoreAt = 0;
        t.prevDue = -1;
        t.prevReminder = -1;
        t.prevRepeatLeft = -2;
    }

    /**
     * 勾選完成。週期事項若還有下一期：同一筆推進到下一期（不另外產生新的一筆，
     * 不會重複），done=true 灰色沉底，到期前自動恢復白色（每週／工作天前兩天、每月／每年前一週）；
     * 若恢復時間已經到了（每天、或太晚才勾選），立刻恢復白色。
     * 沒有下一期（不重複／次數用完／超過截止）就是一般完成。
     * 回傳 true 表示進入灰色等待。
     */
    public static boolean complete(Task t, long now) {
        if (t.done) return isWaiting(t);
        t.done = true;
        t.completedAt = now;
        clearCyclePrev(t);
        if (!isPeriodic(t) || t.repeatLeft == 0) return false;
        long base = t.due > 0 ? t.due : (t.reminder > 0 ? t.reminder : t.created);
        long nd = nextOccurrence(base, t.repeat);
        if (nd == 0) return false;
        if (t.repeatUntil > 0 && nd > t.repeatUntil) return false;
        t.prevDue = t.due;
        t.prevReminder = t.reminder;
        t.prevRepeatLeft = t.repeatLeft;
        long delta = nd - base;
        if (t.due > 0) t.due = t.due + delta;
        if (t.reminder > 0) t.reminder = t.reminder + delta;
        if (t.repeatLeft > 0) t.repeatLeft = t.repeatLeft - 1;
        t.repeatRestoreAt = restoreTime(t.due, t.reminder, nd, t.repeat);
        if (t.repeatRestoreAt <= now) {
            activate(t);
            return false;
        }
        return true;
    }

    /** 取消勾選。灰色等待中取消：還原上一期的到期／提醒／剩餘次數。 */
    public static void uncomplete(Task t) {
        if (isWaiting(t)) {
            if (t.prevDue >= 0) t.due = t.prevDue;
            if (t.prevReminder >= 0) t.reminder = t.prevReminder;
            if (t.prevRepeatLeft != -2) t.repeatLeft = t.prevRepeatLeft;
        }
        t.done = false;
        t.completedAt = 0;
        clearCyclePrev(t);
    }

    private static void activate(Task t) {
        t.done = false;
        t.completedAt = 0;
        clearCyclePrev(t);
    }

    /** 到恢復時間的週期事項自動變回未完成白色；回傳被恢復的清單。 */
    public static List<Task> activatePeriodic(List<Task> tasks, long now) {
        List<Task> out = new ArrayList<>();
        if (tasks != null) for (Task t : tasks) {
            if (isWaiting(t) && now >= t.repeatRestoreAt) {
                activate(t);
                out.add(t);
            }
        }
        return out;
    }

    /** 最近一個未來的恢復時間，沒有回傳 0。 */
    public static long nextRestoreAt(List<Task> tasks, long now) {
        long best = 0;
        if (tasks != null) for (Task t : tasks) {
            if (isWaiting(t) && t.repeatRestoreAt > now
                    && (best == 0 || t.repeatRestoreAt < best)) best = t.repeatRestoreAt;
        }
        return best;
    }

    /**
     * 排序分區（區內維持原排序，穩定分割）：
     * 0 重要未完成置頂（週期重要也置頂）→ 1 一般未完成 → 2 週期未完成
     * → 3 週期灰色等待 → 4 其他已完成。
     */
    public static int tier(Task t) {
        if (!t.done) {
            if (isUrgent(t)) return 0;
            return isPeriodic(t) ? 2 : 1;
        }
        return isWaiting(t) ? 3 : 4;
    }

    public static void sortTiers(List<Task> list) {
        List<List<Task>> buckets = new ArrayList<>();
        for (int i = 0; i < 5; i++) buckets.add(new ArrayList<Task>());
        for (Task t : list) buckets.get(tier(t)).add(t);
        list.clear();
        for (List<Task> b : buckets) list.addAll(b);
    }

    public static boolean isToday(long ms, long now) {
        if (ms <= 0) return false;
        Calendar a = Calendar.getInstance(); a.setTimeInMillis(ms);
        Calendar b = Calendar.getInstance(); b.setTimeInMillis(now);
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }

    public static boolean isOverdue(Task t, long now) {
        return !t.done && t.due > 0 && t.due < now && !isToday(t.due, now);
    }

    /** 統計頁計數。週期灰色等待不算待辦、也不算完成，算在所有工作裡。 */
    public static class Stats {
        public int open;    // 待辦工作：未完成（不含週期灰色等待）
        public int done;    // 完成工作：已完成且不在週期等待
        public int waiting; // 週期灰色等待下一期恢復
        public int all;     // 所有工作 = open + done + waiting
        public int[] folderCounts; // 各清單所有工作件數（含已完成與週期等待）
    }

    public static Stats stats(List<Task> tasks, List<String> folders) {
        Stats s = new Stats();
        s.folderCounts = new int[folders == null ? 0 : folders.size()];
        if (tasks != null) for (Task t : tasks) {
            if (t == null) continue;
            s.all++;
            if (!t.done) s.open++;
            else if (isWaiting(t)) s.waiting++;
            else s.done++;
            if (folders != null) {
                int i = folders.indexOf(t.folder);
                if (i >= 0) s.folderCounts[i]++;
            }
        }
        return s;
    }

    /** 可清除的已完成：一般已完成；週期灰色等待下一期不算已完成，不能清。 */
    public static boolean isClearableDone(Task t) {
        return t != null && t.done && !isWaiting(t);
    }

    public static int clearableDoneCount(List<Task> tasks) {
        int n = 0;
        if (tasks != null) for (Task t : tasks) if (isClearableDone(t)) n++;
        return n;
    }

    /** 清除所有一般已完成事項（週期灰色等待保留），回傳清除件數。 */
    public static int clearCompleted(List<Task> tasks) {
        if (tasks == null) return 0;
        int before = tasks.size();
        tasks.removeIf(TaskLogic::isClearableDone);
        return before - tasks.size();
    }

    /**
     * 卡片下方 meta：只留有用資訊（重要性、到期、提醒、週期、恢復日期），
     * 不寫清單名稱（已用顏色區隔）。日期字串由畫面格式化後傳入。
     */
    public static List<String> metaParts(Task t, String due, String reminder,
                                         String restore, boolean overdue) {
        List<String> parts = new ArrayList<>();
        if (isUrgent(t)) parts.add("重要");
        if (t.due > 0) parts.add("到期 " + due + (overdue ? "（已逾期）" : ""));
        if (t.reminder > 0 && !t.done) parts.add("提醒 " + reminder);
        if (t.repeat > 0) parts.add(REPEATS[t.repeat]);
        if (isWaiting(t)) parts.add(restore + " 恢復");
        return parts;
    }

    /**
     * view: 0全部未完成 1今天 2近期(7天內含逾期) 3已完成 4所有工作（含已完成與週期等待）
     * folder: null=全部; query 可空
     */
    public static List<Task> filter(List<Task> all, int view, String folder,
                                    String query, long now) {
        return filter(all, view, folder, query, now, DONE_HIDE);
    }

    /** doneMode: DONE_HIDE 隱藏已完成；DONE_GRAY_BOTTOM 一併列出（排序後用 sortDoneLast 移到最下方）。 */
    public static List<Task> filter(List<Task> all, int view, String folder,
                                    String query, long now, int doneMode) {
        List<Task> out = new ArrayList<>();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.TAIWAN);
        for (Task t : all) {
            if (view == 3) { if (!t.done) continue; }
            else if (view == 4) { /* 所有工作：待辦、已完成、週期等待全列 */ }
            // 週期灰色等待不算一般已完成：隱藏模式也留著，才能看見並取消勾選
            else if (t.done && !isWaiting(t) && doneMode != DONE_GRAY_BOTTOM) continue;
            if (view == 1 && !isToday(t.due, now) && !isToday(t.reminder, now)) continue;
            if (view == 2) {
                long when = t.due > 0 ? t.due : t.reminder;
                if (when <= 0 || when > now + 7L * 86400000L) continue;
            }
            if (folder != null && !folder.equals(t.folder)) continue;
            if (!q.isEmpty()) {
                String hay = (t.title + " " + t.note + " " + t.contactName + " " + t.url)
                        .toLowerCase(Locale.TAIWAN);
                if (!hay.contains(q)) continue;
            }
            out.add(t);
        }
        return out;
    }

    /** sort: 0到期舊到新 1到期新到舊 2標題a-z 3標題z-a 4重要優先 5一般優先 */
    public static void sort(List<Task> list, final int sort) {
        Collections.sort(list, new Comparator<Task>() {
            public int compare(Task a, Task b) {
                switch (sort) {
                    case 1: return cmpDue(b, a);
                    case 2: return a.title.compareToIgnoreCase(b.title);
                    case 3: return b.title.compareToIgnoreCase(a.title);
                    case 4: {
                        int c = Integer.compare(normalizeImportance(b.importance),
                                normalizeImportance(a.importance));
                        return c != 0 ? c : cmpDue(a, b);
                    }
                    case 5: {
                        int c = Integer.compare(normalizeImportance(a.importance),
                                normalizeImportance(b.importance));
                        return c != 0 ? c : cmpDue(a, b);
                    }
                    default: return cmpDue(a, b);
                }
            }
        });
    }

    /** 已完成移到最下方，未完成與已完成各自維持原排序（穩定分割）。 */
    public static void sortDoneLast(List<Task> list) {
        List<Task> open = new ArrayList<>(), done = new ArrayList<>();
        for (Task t : list) (t.done ? done : open).add(t);
        list.clear();
        list.addAll(open);
        list.addAll(done);
    }

    private static int cmpDue(Task a, Task b) {
        long da = a.due > 0 ? a.due : Long.MAX_VALUE;
        long db = b.due > 0 ? b.due : Long.MAX_VALUE;
        int c = Long.compare(da, db);
        if (c != 0) return c;
        c = Integer.compare(normalizeImportance(b.importance), normalizeImportance(a.importance));
        return c != 0 ? c : Long.compare(a.created, b.created);
    }

    public static String extractUrl(String text) {
        if (text == null) return "";
        int i = text.indexOf("http://");
        int j = text.indexOf("https://");
        int s = i < 0 ? j : (j < 0 ? i : Math.min(i, j));
        if (s < 0) return "";
        int e = s;
        while (e < text.length() && !Character.isWhitespace(text.charAt(e))) e++;
        return text.substring(s, e);
    }
}
