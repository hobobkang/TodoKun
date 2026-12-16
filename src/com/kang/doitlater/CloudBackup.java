package com.kang.doitlater;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 雲端自動備份：使用者選一個雲端資料夾（Drive/Dropbox/OneDrive 官方 App），
 * 變更後自動寫備份檔進去。這是自動備份＋手動還原，不是即時跨裝置同步。
 * 寫法：先寫新的 dated 檔（不動舊備份），成功後覆寫固定名稱最新檔，
 * 最後輪替刪舊 dated（保留 3 份）。任何一步失敗都記錄原因，不無聲失敗。
 */
public class CloudBackup {
    public static final String PREF_FOLDER = "cloudFolderUri";
    public static final String PREF_FOLDER_NAME = "cloudFolderName";
    public static final String PREF_LAST_AT = "cloudLastAt";
    public static final String PREF_LAST_OK = "cloudLastOk";
    public static final String PREF_LAST_MSG = "cloudLastMsg";
    public static final String PREF_HASH = "cloudHash";

    private static final Handler handler = new Handler(Looper.getMainLooper());
    private static Runnable pending;
    private static boolean running;

    public interface Callback {
        void onResult(boolean ok, String msg);
    }

    /** 內容提供者：備份當下取得最新內容（待辦＋設定包裝好的文字）。 */
    public interface ContentProvider {
        String backupText();
    }

    private static ContentProvider provider;
    public static void setProvider(ContentProvider p) { provider = p; }

    public static boolean enabled(Context ctx) {
        return prefs(ctx).getString(PREF_FOLDER, null) != null;
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    /** 變更後呼叫：防抖 5 秒合併一次；內容沒變不備份。 */
    public static void schedule(final Context ctx) {
        if (!enabled(ctx) || provider == null) return;
        final Context app = ctx.getApplicationContext();
        if (pending != null) handler.removeCallbacks(pending);
        pending = () -> backupNow(app, false, null);
        handler.postDelayed(pending, 5000);
    }

    /** 開啟軟體時檢查：內容與上次備份不同才備份。 */
    public static void checkOnOpen(Context ctx) {
        schedule(ctx);
    }

    public static void backupNow(final Context ctx, final boolean force, final Callback cb) {
        if (provider == null) {
            if (cb != null) cb.onResult(false, "備份尚未就緒");
            return;
        }
        final String text;
        try {
            text = provider.backupText();
        } catch (Exception e) {
            if (cb != null) cb.onResult(false, "讀取目前資料失敗");
            return;
        }
        String hash = BackupLogic.fingerprint(
                BackupLogic.extractObject(text, "store")
                        + BackupLogic.extractObject(text, "settings"));
        if (!force && hash.equals(prefs(ctx).getString(PREF_HASH, ""))) {
            if (cb != null) cb.onResult(true, "內容沒有變更，不用備份");
            return;
        }
        if (running) { schedule(ctx); return; }
        running = true;
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            String err = null;
            try {
                writeBackup(app, text);
            } catch (Exception e) {
                err = friendly(e);
            }
            running = false;
            SharedPreferences p = prefs(app);
            if (err == null) {
                p.edit().putLong(PREF_LAST_AT, System.currentTimeMillis())
                        .putBoolean(PREF_LAST_OK, true)
                        .putString(PREF_LAST_MSG, "備份成功")
                        .putString(PREF_HASH, hash).apply();
            } else {
                p.edit().putLong(PREF_LAST_AT, System.currentTimeMillis())
                        .putBoolean(PREF_LAST_OK, false)
                        .putString(PREF_LAST_MSG, err).apply();
            }
            final String fErr = err;
            if (cb != null) {
                handler.post(() -> cb.onResult(fErr == null,
                        fErr == null ? "備份成功" : fErr));
            } else if (fErr != null) {
                handler.post(() -> android.widget.Toast.makeText(app,
                        "雲端備份失敗：" + fErr, android.widget.Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private static String friendly(Exception e) {
        String m = e.getMessage();
        if (e instanceof SecurityException) return "雲端資料夾授權失效，請重新選擇資料夾";
        return "寫入雲端資料夾失敗" + (m == null ? "" : "（" + m + "）");
    }

    // ---- SAF 資料夾操作 ----

    private static Uri treeDocUri(Uri treeUri) {
        return DocumentsContract.buildDocumentUriUsingTree(treeUri,
                DocumentsContract.getTreeDocumentId(treeUri));
    }

    /** 列出資料夾內檔案：檔名 -> document Uri。 */
    private static Map<String, Uri> listFiles(Context ctx, Uri treeUri) throws Exception {
        Map<String, Uri> out = new HashMap<>();
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri,
                DocumentsContract.getTreeDocumentId(treeUri));
        Cursor cur = ctx.getContentResolver().query(children, new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null);
        if (cur == null) throw new Exception("讀不到雲端資料夾內容");
        try {
            while (cur.moveToNext()) {
                String id = cur.getString(0);
                String name = cur.getString(1);
                if (id != null && name != null) {
                    out.put(name, DocumentsContract.buildDocumentUriUsingTree(treeUri, id));
                }
            }
        } finally { cur.close(); }
        return out;
    }

    private static void writeTo(Context ctx, Uri docUri, String text) throws Exception {
        ContentResolver cr = ctx.getContentResolver();
        OutputStream out = cr.openOutputStream(docUri, "wt");
        if (out == null) throw new Exception("打不開備份檔");
        try {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.flush();
        } finally { out.close(); }
    }

    private static Uri createFile(Context ctx, Uri treeUri, String name) throws Exception {
        Uri created = DocumentsContract.createDocument(ctx.getContentResolver(),
                treeDocUri(treeUri), "application/json", name);
        if (created == null) throw new Exception("在雲端資料夾建不了備份檔");
        return created;
    }

    private static void writeBackup(Context ctx, String text) throws Exception {
        String uriStr = prefs(ctx).getString(PREF_FOLDER, null);
        if (uriStr == null) throw new Exception("還沒選雲端資料夾");
        Uri treeUri = Uri.parse(uriStr);
        Map<String, Uri> files = listFiles(ctx, treeUri);

        // 1) 先寫新的 dated 檔，失敗時舊備份完全不動
        String dated = BackupLogic.datedName(System.currentTimeMillis());
        Uri datedUri = files.get(dated);
        if (datedUri == null) datedUri = createFile(ctx, treeUri, dated);
        writeTo(ctx, datedUri, text);

        // 2) 覆寫固定名稱最新檔
        Uri latest = files.get(BackupLogic.LATEST_NAME);
        if (latest == null) latest = createFile(ctx, treeUri, BackupLogic.LATEST_NAME);
        writeTo(ctx, latest, text);

        // 3) 輪替：dated 保留最新 3 份，刪更舊的（刪失敗不算備份失敗）
        List<String> names = new ArrayList<>(files.keySet());
        if (!names.contains(dated)) names.add(dated);
        for (String del : BackupLogic.rotationDeletions(names, BackupLogic.KEEP_DATED)) {
            Uri u = files.get(del);
            if (u != null) {
                try { DocumentsContract.deleteDocument(ctx.getContentResolver(), u); }
                catch (Exception ignored) { }
            }
        }
    }

    /** 讀最新備份（固定名稱優先，沒有就用最新 dated）。回傳文字，沒有回 null。 */
    public static String readLatest(Context ctx) throws Exception {
        String uriStr = prefs(ctx).getString(PREF_FOLDER, null);
        if (uriStr == null) throw new Exception("還沒選雲端資料夾");
        Uri treeUri = Uri.parse(uriStr);
        Map<String, Uri> files = listFiles(ctx, treeUri);
        Uri target = files.get(BackupLogic.LATEST_NAME);
        if (target == null) {
            String newest = BackupLogic.newestDated(new ArrayList<>(files.keySet()));
            if (newest != null) target = files.get(newest);
        }
        if (target == null) return null;
        InputStream in = ctx.getContentResolver().openInputStream(target);
        if (in == null) throw new Exception("打不開雲端備份檔");
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) > 0) bos.write(buf, 0, r);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } finally { in.close(); }
    }

    public static String folderDisplayName(Context ctx, Uri treeUri) {
        try {
            Cursor cur = ctx.getContentResolver().query(treeDocUri(treeUri), new String[]{
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null);
            if (cur != null) {
                try {
                    if (cur.moveToFirst() && cur.getString(0) != null) return cur.getString(0);
                } finally { cur.close(); }
            }
        } catch (Exception ignored) { }
        return "雲端資料夾";
    }

    /** 還原後標記目前內容已備份，避免馬上又備份一次覆寫雲端。 */
    public static void markBackedUp(Context ctx, String text) {
        String hash = BackupLogic.fingerprint(
                BackupLogic.extractObject(text, "store")
                        + BackupLogic.extractObject(text, "settings"));
        prefs(ctx).edit().putString(PREF_HASH, hash).apply();
    }

    public static boolean safAvailable() {
        return Build.VERSION.SDK_INT >= 21;
    }
}
