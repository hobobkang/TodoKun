package com.kang.doitlater;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 雲端備份的純邏輯（檔名、輪替、包裝格式），桌面可測。 */
public class BackupLogic {
    public static final String LATEST_NAME = "doitlater-backup.json";
    public static final String PREFIX = "doitlater-backup-";
    public static final int KEEP_DATED = 3;

    public static String datedName(long when) {
        String ts = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date(when));
        return PREFIX + ts + ".json";
    }

    public static boolean isDatedBackup(String name) {
        return name != null && name.startsWith(PREFIX) && name.endsWith(".json")
                && name.length() == PREFIX.length() + 15 + 5;
    }

    /** 輪替：dated 備份依檔名（時間）排序，保留最新 keep 份，回傳要刪除的舊檔名。 */
    public static List<String> rotationDeletions(List<String> names, int keep) {
        List<String> dated = new ArrayList<>();
        if (names != null) {
            for (String n : names) if (isDatedBackup(n)) dated.add(n);
        }
        Collections.sort(dated);
        List<String> del = new ArrayList<>();
        while (dated.size() - del.size() > keep) del.add(dated.get(del.size()));
        return del;
    }

    /** 最新一份 dated 備份檔名，沒有回 null。 */
    public static String newestDated(List<String> names) {
        String best = null;
        if (names != null) {
            for (String n : names) {
                if (isDatedBackup(n) && (best == null || n.compareTo(best) > 0)) best = n;
            }
        }
        return best;
    }

    /** 包裝備份內容：待辦/清單（store）＋設定（settings）。 */
    public static String wrap(String storeJson, String settingsJson, long savedAt) {
        return "{\"app\":\"TodoKun\",\"backupVersion\":1,\"savedAt\":" + savedAt
                + ",\"store\":" + storeJson
                + ",\"settings\":" + (settingsJson == null ? "{}" : settingsJson) + "}";
    }

    public static boolean isBackup(String text) {
        // 改名前（DoItLater）的舊備份也要能還原
        return text != null && (text.contains("\"app\":\"TodoKun\"")
                || text.contains("\"app\":\"DoItLater\""))
                && text.contains("\"store\":") && text.contains("\"tasks\"");
    }

    /** 取出包裝裡某個物件欄位（store/settings）的 JSON 文字；舊版純 store 備份回傳全文。 */
    public static String extractObject(String text, String key) {
        if (text == null) return null;
        if (!isBackup(text)) return "store".equals(key) ? text : null;
        String marker = "\"" + key + "\":";
        int i = text.indexOf(marker);
        if (i < 0) return null;
        int start = text.indexOf('{', i + marker.length());
        if (start < 0) return null;
        int depth = 0;
        boolean inStr = false, esc = false;
        for (int p = start; p < text.length(); p++) {
            char c = text.charAt(p);
            if (inStr) {
                if (esc) esc = false;
                else if (c == '\\') esc = true;
                else if (c == '"') inStr = false;
            } else if (c == '"') inStr = true;
            else if (c == '{') depth++;
            else if (c == '}') {
                depth--;
                if (depth == 0) return text.substring(start, p + 1);
            }
        }
        return null;
    }

    public static long savedAt(String text) {
        if (text == null) return 0;
        String marker = "\"savedAt\":";
        int i = text.indexOf(marker);
        if (i < 0) return 0;
        int p = i + marker.length();
        long v = 0;
        boolean any = false;
        while (p < text.length() && Character.isDigit(text.charAt(p))) {
            v = v * 10 + (text.charAt(p) - '0');
            p++; any = true;
        }
        return any ? v : 0;
    }

    /** 內容指紋，用來判斷有沒有變更、要不要備份。 */
    public static String fingerprint(String text) {
        if (text == null) return "";
        long h = 1125899906842597L;
        for (int i = 0; i < text.length(); i++) h = h * 31 + text.charAt(i);
        return Long.toHexString(h) + "-" + text.length();
    }
}
