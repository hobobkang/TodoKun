package com.kang.doitlater;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class Store {
    public List<Task> tasks = new ArrayList<>();
    public List<String> folders = new ArrayList<>();
    // 內建清單（只能改名、不能刪除）的來源標記，存目前名稱，改名時同步更新
    public List<String> builtinFolders = new ArrayList<>();
    // 使用者自選清單顏色（清單名 -> 顏色）；沒選過的清單不在這裡，用預設配色
    public Map<String, Integer> folderColors = new LinkedHashMap<>();
    public long nextId = 1;

    private final File file;
    private final Context appCtx;

    public Store(Context ctx) {
        appCtx = ctx.getApplicationContext();
        file = new File(ctx.getFilesDir(), "tasks.json");
        load();
    }

    private Store(File f) { file = f; appCtx = null; }

    public static Store fromJson(String json) throws Exception {
        Store s = new Store((File) null);
        s.parse(json);
        return s;
    }

    private void load() {
        for (String b : TaskLogic.BUILTIN_FOLDERS) { folders.add(b); builtinFolders.add(b); }
        try {
            if (file != null && file.exists()) {
                byte[] buf = new byte[(int) file.length()];
                FileInputStream in = new FileInputStream(file);
                int off = 0, r;
                while ((r = in.read(buf, off, buf.length - off)) > 0) off += r;
                in.close();
                parse(new String(buf, 0, off, StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) { }
    }

    private void parse(String json) throws Exception {
        JSONObject o = new JSONObject(json);
        nextId = o.optLong("nextId", 1);
        JSONArray fa = o.optJSONArray("folders");
        if (fa != null && fa.length() > 0) {
            folders.clear();
            for (int i = 0; i < fa.length(); i++) folders.add(fa.getString(i));
        }
        JSONArray ba = o.optJSONArray("builtinFolders");
        builtinFolders.clear();
        if (ba != null) {
            // 新版備份帶來源標記：只認仍存在的清單
            for (int i = 0; i < ba.length(); i++) {
                String b = ba.optString(i);
                if (folders.contains(b) && !builtinFolders.contains(b)) builtinFolders.add(b);
            }
        } else {
            // 舊資料／舊備份沒有標記：個人／工作／採買清單辨識為內建
            builtinFolders.addAll(TaskLogic.legacyBuiltinFolders(folders));
        }
        folderColors.clear();
        JSONObject fc = o.optJSONObject("folderColors");
        if (fc != null) {
            Iterator<String> keys = fc.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                int c = fc.optInt(k, 0);
                // 只認仍存在的清單與色票上的顏色，舊備份沒有這欄就全用預設色
                if (folders.contains(k) && TaskLogic.isFolderColor(c)) folderColors.put(k, c);
            }
        }
        tasks.clear();
        JSONArray ta = o.optJSONArray("tasks");
        if (ta != null) {
            for (int i = 0; i < ta.length(); i++) {
                JSONObject j = ta.getJSONObject(i);
                Task t = new Task();
                t.id = j.optLong("id");
                t.title = j.optString("title");
                t.note = j.optString("note");
                t.folder = j.optString("folder", "個人");
                t.type = j.optInt("type");
                t.contactName = j.optString("contactName");
                t.phone = j.optString("phone");
                t.url = j.optString("url");
                t.importance = TaskLogic.normalizeImportance(j.optInt("importance", 1));
                t.due = j.optLong("due");
                t.reminder = j.optLong("reminder");
                t.repeat = j.optInt("repeat");
                t.repeatLeft = j.optInt("repeatLeft", -1);
                t.repeatUntil = j.optLong("repeatUntil");
                t.done = j.optBoolean("done");
                t.created = j.optLong("created");
                t.completedAt = j.optLong("completedAt");
                t.repeatRestoreAt = j.optLong("repeatRestoreAt");
                t.prevDue = j.optLong("prevDue", -1);
                t.prevReminder = j.optLong("prevReminder", -1);
                t.prevRepeatLeft = j.optInt("prevRepeatLeft", -2);
                t.reminderFiredAt = j.optLong("reminderFiredAt");
                TaskLogic.migrateLegacyContactTask(t);
                tasks.add(t);
                if (t.id >= nextId) nextId = t.id + 1;
            }
        }
    }

    public String toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("nextId", nextId);
            JSONArray fa = new JSONArray();
            for (String f : folders) fa.put(f);
            o.put("folders", fa);
            JSONArray ba = new JSONArray();
            for (String b : builtinFolders) if (folders.contains(b)) ba.put(b);
            o.put("builtinFolders", ba);
            JSONObject fc = new JSONObject();
            for (Map.Entry<String, Integer> e : folderColors.entrySet())
                if (folders.contains(e.getKey())) fc.put(e.getKey(), e.getValue().intValue());
            o.put("folderColors", fc);
            JSONArray ta = new JSONArray();
            for (Task t : tasks) {
                JSONObject j = new JSONObject();
                j.put("id", t.id); j.put("title", t.title); j.put("note", t.note);
                j.put("folder", t.folder); j.put("type", t.type);
                j.put("contactName", t.contactName); j.put("phone", t.phone); j.put("url", t.url);
                j.put("importance", TaskLogic.normalizeImportance(t.importance)); j.put("due", t.due); j.put("reminder", t.reminder);
                j.put("reminder", t.reminder); j.put("repeat", t.repeat);
                j.put("repeatLeft", t.repeatLeft); j.put("repeatUntil", t.repeatUntil);
                j.put("done", t.done); j.put("created", t.created); j.put("completedAt", t.completedAt);
                j.put("repeatRestoreAt", t.repeatRestoreAt); j.put("prevDue", t.prevDue);
                j.put("prevReminder", t.prevReminder); j.put("prevRepeatLeft", t.prevRepeatLeft);
                j.put("reminderFiredAt", t.reminderFiredAt);
                ta.put(j);
            }
            o.put("tasks", ta);
            return o.toString();
        } catch (Exception e) { return "{}"; }
    }

    public synchronized void save() {
        if (file == null) return;
        try {
            File tmp = new File(file.getParentFile(), "tasks.json.tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            out.write(toJson().getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
            out.close();
            if (!tmp.renameTo(file)) {
                FileOutputStream o2 = new FileOutputStream(file);
                o2.write(toJson().getBytes(StandardCharsets.UTF_8));
                o2.close();
            }
        } catch (Exception ignored) { }
        if (appCtx != null) { Badge.update(appCtx); CloudBackup.schedule(appCtx); }
    }

    public Task byId(long id) {
        for (Task t : tasks) if (t.id == id) return t;
        return null;
    }
}
