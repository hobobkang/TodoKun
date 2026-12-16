package com.kang.doitlater;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.ComponentName;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    private Store store;
    private SharedPreferences prefs;
    private LinearLayout listBox;
    private TextView countText;
    private Spinner viewSpinner, folderSpinner, sortSpinner;
    private EditText quickBox;
    private Task lastDeleted;
    private LinearLayout undoBar;
    private Task editing;
    private boolean refreshing;
    private List<String> lastFolderNames;
    private AlertDialog settingsDialog;
    private ScrollView settingsScroll;

    private static final int[] THEMES = TaskLogic.THEME_COLORS;
    private static final String[] THEME_NAMES = TaskLogic.THEME_NAMES;
    private static final String[] VIEWS = {"全部待辦", "今天", "近期", "已完成", "所有工作"};
    private static final String[] SORTS = {"到期日（舊到新）", "到期日（新到舊）", "標題（a-z）",
            "標題（z-a）", "重要性（重要優先）", "重要性（一般優先）"};

    private int theme() { return TaskLogic.themeColor(prefs.getInt("theme", 0)); }
    private boolean colorize() { return prefs.getBoolean("colorize", true); }
    private boolean showNotes() { return prefs.getBoolean("showNotes", true); }
    private int folderColor(String f) {
        return TaskLogic.folderColor(f, store.folders, store.folderColors);
    }
    private int doneMode() { return prefs.getInt("doneMode", TaskLogic.DONE_DEFAULT); }
    /** 把顏色往白色混，f=0 原色、1 全白。 */
    private static int lighten(int c, float f) {
        int r = Color.red(c), g = Color.green(c), b = Color.blue(c);
        return Color.rgb((int) (r + (255 - r) * f), (int) (g + (255 - g) * f),
                (int) (b + (255 - b) * f));
    }
    private float fontScale() { return 0.9f + prefs.getInt("fontSize", 1) * 0.15f; }
    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        prefs = getSharedPreferences("settings", MODE_PRIVATE);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        CloudBackup.setProvider(() -> BackupLogic.wrap(store.toJson(), settingsJson(),
                System.currentTimeMillis()));
        prefs.registerOnSharedPreferenceChangeListener((sp, key) -> {
            if (key != null && !key.startsWith("cloud")) CloudBackup.schedule(this);
        });
        handleIntent(getIntent());
        buildUi();
        CloudBackup.checkOnOpen(this);
        refresh();
        Reminders.scheduleAll(this);
        long openId = getIntent() == null ? -1 : getIntent().getLongExtra("openId", -1);
        if (openId > 0) {
            Task t = store.byId(openId);
            if (t != null) showReminderDialog(t);
        }
        if (getIntent() != null && getIntent().getBooleanExtra("quickAdd", false)) {
            quickBox.requestFocus();
        }
    }

    protected void onResume() {
        super.onResume();
        if (listBox != null) {
            store = new Store(this);
            refresh();
            // 回到前景就重新排鬧鐘：從權限設定回來、或鬧鐘被系統清掉時補上
            Reminders.scheduleAll(this);
        }
        Badge.update(this);
    }

    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        handleIntent(i);
        store = new Store(this);
        refresh();
    }

    private void handleIntent(Intent i) {
        if (i == null) return;
        if (Intent.ACTION_SEND.equals(i.getAction()) && "text/plain".equals(i.getType())) {
            Task t = TaskLogic.sharedTask(i.getStringExtra(Intent.EXTRA_TEXT),
                    i.getStringExtra(Intent.EXTRA_SUBJECT), System.currentTimeMillis());
            if (t != null) {
                t.id = store.nextId++;
                store.tasks.add(t);
                store.save();
                Toast.makeText(this, "已加入稍後閱讀", Toast.LENGTH_SHORT).show();
            }
        }
    }


    private TextView label(String s, float size, boolean bold, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size * fontScale());
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button btn(String s, View.OnClickListener l) { return btn(s, l, 14); }

    private Button btn(String s, View.OnClickListener l, float size) {
        Button b = new Button(this);
        b.setText(s);
        b.setTextSize(size * fontScale());
        b.setAllCaps(false);
        b.setSingleLine(true);
        b.setIncludeFontPadding(false);
        // 框跟字協調：主題預設 minHeight 48dp 太高，只改 setMinHeight 壓不下來，
        // 要連 View 的 setMinimumHeight 一起設；40dp 保留好點的觸控高度。
        b.setMinHeight(dp(40));
        b.setMinimumHeight(dp(40));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(6), dp(2), dp(6), dp(2));
        // 主題顏色全域：按鈕底色淡主題色、邊框主題色
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(lighten(theme(), 0.82f));
        bg.setCornerRadius(dp(6));
        bg.setStroke(dp(1), lighten(theme(), 0.35f));
        b.setBackground(bg);
        b.setTextColor(0xFF1A2A3A);
        if (Build.VERSION.SDK_INT >= 26) {
            b.setAutoSizeTextTypeUniformWithConfiguration(10,
                    Math.max(11, Math.round(size * fontScale())), 1,
                    TypedValue.COMPLEX_UNIT_SP);
        }
        b.setOnClickListener(l);
        return b;
    }

    private EditText compactInput(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setTextSize(14 * fontScale());
        e.setMinHeight(dp(40));
        e.setMinimumHeight(dp(40));
        e.setPadding(dp(6), dp(2), dp(6), dp(2));
        if (Build.VERSION.SDK_INT >= 21) {
            e.setBackgroundTintList(ColorStateList.valueOf(theme()));
        }
        return e;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(lighten(theme(), 0.93f));

        // 標題列（精簡）
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(12), dp(6), dp(12), dp(2));
        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.addView(label("待辦君", 19, true, theme()));
        LinearLayout sub = new LinearLayout(this);
        sub.setOrientation(LinearLayout.HORIZONTAL);
        sub.addView(label("TodoKun v1.0 ", 11.5f, false, 0xFF5A6B7A));
        TextView cl = label("(Changelog) ", 11.5f, false, theme());
        cl.setOnClickListener(v -> showAsset("changelog.txt", "Changelog"));
        sub.addView(cl);
        TextView lic = label("(授權)", 11.5f, false, theme());
        lic.setOnClickListener(v -> showAsset("license.txt", "授權"));
        sub.addView(lic);
        titleCol.addView(sub);
        head.addView(titleCol, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        head.addView(btn("統計", v -> showStats()));
        head.addView(btn("設定", v -> showSettings()));
        root.addView(head);

        // 快速新增與搜尋合併一列：同一個輸入框，新增或搜尋
        LinearLayout quick = new LinearLayout(this);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        quick.setGravity(Gravity.CENTER_VERTICAL);
        quick.setPadding(dp(10), dp(2), dp(10), dp(0));
        quickBox = compactInput("快速新增／搜尋工作…");
        quick.addView(quickBox, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        quick.addView(btn("新增", v -> {
            String q = quickBox.getText().toString().trim();
            if (q.isEmpty()) return;
            Task t = new Task();
            t.id = store.nextId++;
            t.title = q;
            t.created = System.currentTimeMillis();
            store.tasks.add(t);
            store.save();
            quickBox.setText("");
            refresh();
        }));
        quick.addView(btn("搜尋", v -> refresh()));
        root.addView(quick);

        // 三個下拉壓成兩列緊湊，件數放第二列尾
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setPadding(dp(10), 0, dp(10), 0);
        viewSpinner = spinner(VIEWS);
        folderSpinner = new Spinner(this);
        styleSpinner(folderSpinner);
        row1.addView(viewSpinner, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        row1.addView(folderSpinner, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        root.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setGravity(Gravity.CENTER_VERTICAL);
        row2.setPadding(dp(10), 0, dp(10), dp(2));
        sortSpinner = spinner(SORTS);
        sortSpinner.setSelection(prefs.getInt("sort", 0));
        row2.addView(sortSpinner, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        countText = label("", 12, false, theme());
        countText.setPadding(dp(6), 0, 0, 0);
        row2.addView(countText);
        root.addView(row2);

        undoBar = new LinearLayout(this);
        undoBar.setOrientation(LinearLayout.HORIZONTAL);
        undoBar.setGravity(Gravity.CENTER_VERTICAL);
        undoBar.setPadding(dp(12), dp(2), dp(12), dp(2));
        undoBar.setBackgroundColor(theme());
        undoBar.setVisibility(View.GONE);
        root.addView(undoBar);

        ScrollView sv = new ScrollView(this);
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        listBox.setPadding(dp(8), dp(2), dp(8), dp(8));
        sv.addView(listBox);
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setPadding(dp(10), dp(2), dp(10), dp(8));
        Button add = btn("＋新增待辦", v -> editTask(null));
        Button shop = btn("＋採買清單", v -> editShoppingItem());
        Button close = btn("關閉軟體", v -> finish());
        for (Button b : new Button[]{add, shop, close}) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            lp.leftMargin = dp(2); lp.rightMargin = dp(2);
            bottom.addView(b, lp);
        }
        root.addView(bottom);

        AdapterView.OnItemSelectedListener l = new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                prefs.edit().putInt("sort", sortSpinner.getSelectedItemPosition()).apply();
                refresh();
            }
            public void onNothingSelected(AdapterView<?> p) { }
        };
        viewSpinner.setOnItemSelectedListener(l);
        folderSpinner.setOnItemSelectedListener(l);
        sortSpinner.setOnItemSelectedListener(l);

        setContentView(root);
    }

    private void styleSpinner(Spinner sp) {
        sp.setMinimumHeight(dp(40));
        sp.setPadding(dp(4), dp(2), dp(4), dp(2));
    }

    private ArrayAdapter<String> compactAdapter(List<String> items) {
        ArrayAdapter<String> a = new ArrayAdapter<String>(this,
                android.R.layout.simple_spinner_item, items) {
            public View getView(int pos, View convert, ViewGroup parent) {
                TextView tv = (TextView) super.getView(pos, convert, parent);
                tv.setTextSize(13 * fontScale());
                tv.setSingleLine(true);
                tv.setPadding(dp(4), dp(2), dp(4), dp(2));
                return tv;
            }
        };
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        return a;
    }

    private Spinner spinner(String[] items) {
        Spinner s = new Spinner(this);
        styleSpinner(s);
        s.setAdapter(compactAdapter(java.util.Arrays.asList(items)));
        return s;
    }

    private void refreshFolders() {
        List<String> names = new ArrayList<>();
        names.add("全部清單");
        names.addAll(store.folders);
        // 清單沒變就不要重設 adapter：setAdapter 會觸發 onItemSelected，
        // 它又呼叫 refresh()，無限循環重建卡片，點擊永遠完成不了。
        if (names.equals(lastFolderNames)) return;
        // 保留目前選的清單（用名稱對，新增/改名/刪除後位置變了也不跳掉；
        // 選的清單被刪掉就回全部清單）
        Object cur = folderSpinner.getSelectedItem();
        lastFolderNames = names;
        folderSpinner.setAdapter(compactAdapter(names));
        int sel = cur == null ? 0 : names.indexOf(cur.toString());
        folderSpinner.setSelection(sel >= 0 ? sel : 0);
    }

    private void refresh() {
        if (refreshing) return;
        refreshing = true;
        try {
            refreshInner();
        } finally {
            refreshing = false;
        }
    }

    private final Runnable restoreRefresh = () -> refresh();

    private void refreshInner() {
        // 週期事項依新規則重算恢復時間（舊鬧鐘跟著改），到時間自動恢復白色
        int recalc = TaskLogic.recalcRestoreTimes(store.tasks);
        boolean activated = !TaskLogic.activatePeriodic(store.tasks,
                System.currentTimeMillis()).isEmpty();
        if (recalc > 0 || activated) {
            store.save();
            Reminders.scheduleAll(this);
        }
        refreshFolders();
        int view = viewSpinner.getSelectedItemPosition();
        int fsel = folderSpinner.getSelectedItemPosition();
        String folder = fsel <= 0 ? null : store.folders.get(fsel - 1);
        List<Task> list = TaskLogic.filter(store.tasks, view, folder,
                quickBox.getText().toString(), System.currentTimeMillis(), doneMode());
        TaskLogic.sort(list, sortSpinner.getSelectedItemPosition());
        if (view != 3) TaskLogic.sortTiers(list);
        int open = 0;
        for (Task t : list) if (!t.done) open++;
        countText.setText((view == 3 || view == 4 ? list.size() : open) + " 件");
        listBox.removeAllViews();
        if (list.isEmpty()) {
            TextView e = label(view == 3 ? "沒有已完成的工作" : view == 4 ? "沒有工作" : "沒有待辦工作", 16, false, 0xFF8A9BA8);
            e.setGravity(Gravity.CENTER);
            e.setPadding(0, dp(40), 0, 0);
            listBox.addView(e);
            return;
        }
        for (Task t : list) listBox.addView(taskCard(t));
        // 軟體開著跨過恢復時間也要自動變白
        listBox.removeCallbacks(restoreRefresh);
        long next = TaskLogic.nextRestoreAt(store.tasks, System.currentTimeMillis());
        if (next > 0) {
            long delay = Math.min(next - System.currentTimeMillis() + 500,
                    (long) Integer.MAX_VALUE);
            listBox.postDelayed(restoreRefresh, Math.max(500, delay));
        }
    }

    private String fmt(long ms) {
        if (ms <= 0) return "";
        Calendar c = Calendar.getInstance(); c.setTimeInMillis(ms);
        Calendar now = Calendar.getInstance();
        SimpleDateFormat f = c.get(Calendar.YEAR) == now.get(Calendar.YEAR)
                ? new SimpleDateFormat("M/d HH:mm", Locale.TAIWAN)
                : new SimpleDateFormat("yyyy/M/d HH:mm", Locale.TAIWAN);
        String day = TaskLogic.isToday(ms, System.currentTimeMillis()) ? "今天 " : "";
        return day + f.format(new Date(ms));
    }

    private View taskCard(final Task t) {
        boolean gray = t.done;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(6), dp(4), dp(6), dp(4));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(gray ? 0xFFF0F2F4 : Color.WHITE);
        bg.setCornerRadius(dp(8));
        // 重要事項用紅字不用紅框，框一律主題淡色
        int border = gray ? 0xFFD8DEE4 : lighten(theme(), 0.55f);
        bg.setStroke(dp(1), border);
        card.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(5);
        card.setLayoutParams(lp);

        // 左側色條＝清單顏色（已完成變灰）
        if (colorize()) {
            View bar = new View(this);
            bar.setBackgroundColor(gray ? 0xFFC4CDD5
                    : folderColor(t.folder));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(5),
                    ViewGroup.LayoutParams.MATCH_PARENT);
            blp.rightMargin = dp(6);
            card.addView(bar, blp);
        }

        CheckBox cb = new CheckBox(this);
        cb.setChecked(t.done);
        cb.setPadding(0, 0, 0, 0);
        if (Build.VERSION.SDK_INT >= 21) {
            // 勾選框跟清單顏色走（含自選色），已完成維持灰，不受主題色影響
            cb.setButtonTintList(ColorStateList.valueOf(gray ? 0xFF9AA8B5 : folderColor(t.folder)));
        }
        cb.setOnCheckedChangeListener((v, checked) -> {
            if (checked == t.done) return;
            if (checked) TaskLogic.complete(t, System.currentTimeMillis());
            else TaskLogic.uncomplete(t);
            store.save();
            Reminders.scheduleAll(this);
            refresh();
        });
        card.addView(cb);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(2), 0, dp(4), 0);
        String title = (TaskLogic.isUrgent(t) ? "★ " : "")
                + (t.title.isEmpty() ? "（無標題）" : t.title);
        TextView tv = label(title, 15, TaskLogic.isUrgent(t) && !gray,
                TaskLogic.titleColor(t));
        tv.setSingleLine(false);
        if (TaskLogic.useStrikethrough(t)) tv.setPaintFlags(tv.getPaintFlags()
                | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
        col.addView(tv);
        // 備註直接顯示在標題下方，最多 2 行，完整內容點編輯看
        String cardNote = TaskLogic.noteForCard(t.note, showNotes());
        if (!cardNote.isEmpty()) {
            TextView nv = label(cardNote, 13, false, gray ? 0xFFB0BAC3 : 0xFF5A6B7A);
            nv.setMaxLines(2);
            nv.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(nv);
        }
        // meta 只留有用資訊，不寫清單（已用顏色區隔）；沒內容就不佔一行
        java.util.List<String> meta = TaskLogic.metaParts(t, fmt(t.due), fmt(t.reminder),
                fmt(t.repeatRestoreAt),
                TaskLogic.isOverdue(t, System.currentTimeMillis()));
        if (!meta.isEmpty()) {
            TextView mv = label(android.text.TextUtils.join("・", meta), 12, false,
                    gray ? 0xFFB0BAC3 : 0xFF5A6B7A);
            mv.setSingleLine(true);
            mv.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(mv);
        }
        if (gray) col.setAlpha(0.8f);
        card.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        // 右側小按鈕同列：動作／編輯／刪除
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        if (!t.done && TaskLogic.hasUrl(t)) {
            actions.addView(btn("閱讀", v -> doAction(t), 13));
        }
        actions.addView(btn("編輯", v -> editTask(t), 13));
        actions.addView(btn("刪除", v -> deleteTask(t), 13));
        if (gray) actions.setAlpha(0.8f);
        card.addView(actions);
        card.setOnClickListener(v -> editTask(t));
        return card;
    }

    private void doAction(Task t) {
        try {
            if (TaskLogic.hasUrl(t)) {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(t.url)));
            }
        } catch (Exception e) {
            Toast.makeText(this, "找不到可以開啟的應用程式", Toast.LENGTH_SHORT).show();
        }
    }

    private void deleteTask(final Task t) {
        store.tasks.remove(t);
        lastDeleted = t;
        store.save();
        Reminders.scheduleAll(this);
        refresh();
        undoBar.removeAllViews();
        TextView msg = label("已刪除「" + t.title + "」", 14, false, Color.WHITE);
        undoBar.addView(msg, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button undo = btn("復原", v -> {
            if (lastDeleted != null) {
                store.tasks.add(lastDeleted);
                lastDeleted = null;
                store.save();
                Reminders.scheduleAll(this);
                refresh();
            }
            undoBar.setVisibility(View.GONE);
        });
        undoBar.addView(undo);
        undoBar.setVisibility(View.VISIBLE);
        undoBar.postDelayed(() -> undoBar.setVisibility(View.GONE), 6000);
    }

    /** 快速新增採買項目：預選「採買清單」（不存在就自動建立，不重複建）。 */
    private void editShoppingItem() {
        if (!store.folders.contains(TaskLogic.SHOPPING_FOLDER)) {
            TaskLogic.ensureBuiltinFolder(store.folders, store.builtinFolders,
                    TaskLogic.SHOPPING_FOLDER);
            store.save();
            refreshFolders();
        }
        // 第一欄預設寫上「待買清單」（可改），要買的項目寫在第二欄
        editTask(TaskLogic.newShoppingTask(), true);
    }

    private void editTask(final Task existing) { editTask(existing, false); }

    private void editTask(final Task existing, final boolean shopping) {
        final Task t = existing == null ? new Task() : existing.copy();
        if (existing == null && t.created == 0) t.created = System.currentTimeMillis();
        editing = t;

        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(8), dp(16), dp(8));
        sv.addView(col);

        final EditText title = new EditText(this);
        title.setHint(TaskLogic.titleHint(shopping));
        title.setText(t.title);
        col.addView(title);
        final EditText note = new EditText(this);
        note.setHint(TaskLogic.noteHint(shopping));
        note.setText(t.note);
        note.setMinLines(2);
        col.addView(note);
        // 採買新增標題已預填，直接聚焦採買項目欄打要買的東西
        if (shopping) note.requestFocus();

        col.addView(label("清單", 13, true, 0xFF5A6B7A));
        final Spinner folderSp = spinner(store.folders.toArray(new String[0]));
        int fi = store.folders.indexOf(t.folder);
        folderSp.setSelection(Math.max(0, fi));
        col.addView(folderSp);

        col.addView(label("重要性", 13, true, 0xFF5A6B7A));
        final Spinner impSp = spinner(TaskLogic.IMPORTANCE);
        impSp.setSelection(TaskLogic.importanceSelection(t.importance));
        col.addView(impSp);

        final EditText url = new EditText(this);
        url.setHint("網址");
        url.setText(t.url);
        col.addView(url);

        final TextView dueText = label("", 14, false, 0xFF1A2A3A);
        col.addView(dueText);
        LinearLayout dueRow = new LinearLayout(this);
        dueRow.addView(btn("設定到期時間", v -> pickDateTime(t.due, ms -> {
            t.due = ms; updateEditLabels(t, dueText, null);
        })));
        dueRow.addView(btn("清除到期", v -> { t.due = 0; updateEditLabels(t, dueText, null); }));
        col.addView(dueRow);

        final TextView remText = label("", 14, false, 0xFF1A2A3A);
        col.addView(remText);
        LinearLayout remRow = new LinearLayout(this);
        remRow.addView(btn("設定提醒", v -> pickDateTime(
                t.reminder > 0 ? t.reminder : System.currentTimeMillis() + 3600000, ms -> {
                    t.reminder = ms; updateEditLabels(t, null, remText);
                })));
        remRow.addView(btn("清除提醒", v -> { t.reminder = 0; updateEditLabels(t, null, remText); }));
        col.addView(remRow);
        updateEditLabels(t, dueText, remText);

        col.addView(label("重複", 13, true, 0xFF5A6B7A));
        final Spinner repSp = spinner(TaskLogic.REPEATS);
        repSp.setSelection(t.repeat);
        col.addView(repSp);
        final EditText repCount = new EditText(this);
        repCount.setHint("重複次數（留空＝無限）");
        repCount.setInputType(InputType.TYPE_CLASS_NUMBER);
        if (t.repeatLeft > 0) repCount.setText(String.valueOf(t.repeatLeft));
        col.addView(repCount);

        new AlertDialog.Builder(this)
                .setTitle(shopping ? "新增採買項目"
                        : existing == null || existing.id == 0 ? "新增待辦" : "編輯待辦")
                .setView(sv)
                .setPositiveButton("儲存", (d, w) -> {
                    t.title = title.getText().toString().trim();
                    t.note = note.getText().toString().trim();
                    t.folder = store.folders.get(folderSp.getSelectedItemPosition());
                    t.importance = TaskLogic.IMPORTANCE_VALUES[impSp.getSelectedItemPosition()];
                    t.url = url.getText().toString().trim();
                    t.repeat = repSp.getSelectedItemPosition();
                    String rc = repCount.getText().toString().trim();
                    t.repeatLeft = rc.isEmpty() ? -1 : parseInt(rc, -1);
                    if (t.title.isEmpty()) t.title = "（無標題）";
                    if (existing != null && TaskLogic.isWaiting(existing)) {
                        if (t.repeat == 0) {
                            // 改成不重複：變一般已完成，不再自動恢復
                            t.repeatRestoreAt = 0;
                            t.prevDue = -1; t.prevReminder = -1; t.prevRepeatLeft = -2;
                        } else if (t.due != existing.due || t.reminder != existing.reminder
                                || t.repeat != existing.repeat
                                || t.repeatLeft != existing.repeatLeft) {
                            // 編輯過下一期時間：依新時間重算恢復時間，
                            // 原值已不可靠，取消勾選就保留編輯後的時間
                            long base = t.due > 0 ? t.due : t.reminder;
                            t.repeatRestoreAt = TaskLogic.restoreTime(t.due, t.reminder, base, t.repeat);
                            t.prevDue = -1; t.prevReminder = -1; t.prevRepeatLeft = -2;
                            if (t.repeatRestoreAt <= System.currentTimeMillis()) {
                                TaskLogic.uncomplete(t);
                            }
                        }
                    }
                    if (existing == null || existing.id == 0) {
                        t.id = store.nextId++;
                        store.tasks.add(t);
                    } else {
                        int idx = store.tasks.indexOf(existing);
                        if (idx >= 0) store.tasks.set(idx, t);
                    }
                    store.save();
                    Reminders.scheduleAll(this);
                    if (TaskLogic.effectiveReminder(t) > System.currentTimeMillis()
                            && !Reminders.notificationsAllowed(this)) {
                        Toast.makeText(this, "通知權限沒開，提醒到時不會跳通知，"
                                + "請到設定開啟", Toast.LENGTH_LONG).show();
                    }
                    if (shopping) {
                        // 切到採買清單檢視，讓他直接看到剛新增的項目
                        refreshFolders();
                        viewSpinner.setSelection(0);
                        int si = store.folders.indexOf(TaskLogic.SHOPPING_FOLDER);
                        if (si >= 0) folderSpinner.setSelection(si + 1);
                    }
                    refresh();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private int parseInt(String s, int def) {
        try { return Integer.parseInt(s); } catch (Exception e) { return def; }
    }

    private interface TimeCb { void on(long ms); }

    private void pickDateTime(long initial, final TimeCb cb) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(initial > 0 ? initial : System.currentTimeMillis() + 3600000);
        new DatePickerDialog(this, (v, y, m, d) -> {
            Calendar c2 = Calendar.getInstance();
            c2.set(y, m, d, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), 0);
            new TimePickerDialog(this, (v2, h, min) -> {
                c2.set(Calendar.HOUR_OF_DAY, h);
                c2.set(Calendar.MINUTE, min);
                c2.set(Calendar.SECOND, 0);
                cb.on(c2.getTimeInMillis());
            }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), true).show();
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show();
    }

    private void updateEditLabels(Task t, TextView due, TextView rem) {
        if (due != null) due.setText("到期：" + (t.due > 0 ? fmt(t.due) : "未設定"));
        if (rem != null) rem.setText("提醒：" + (t.reminder > 0 ? fmt(t.reminder) : "未設定"));
    }

    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null) return;
        if (req == 20 && data.getData() != null) {
            prefs.edit().putString("ringtone", data.getData().toString()).apply();
            Toast.makeText(this, "鈴聲已設定", Toast.LENGTH_SHORT).show();
        } else if (req == 30 && data.getData() != null) {
            exportTo(data.getData());
        } else if (req == 31 && data.getData() != null) {
            importFrom(data.getData());
        } else if (req == 32 && data.getData() != null) {
            Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (Exception ignored) { }
            String name = CloudBackup.folderDisplayName(this, uri);
            prefs.edit().putString(CloudBackup.PREF_FOLDER, uri.toString())
                    .putString(CloudBackup.PREF_FOLDER_NAME, name)
                    .remove(CloudBackup.PREF_HASH).apply();
            Toast.makeText(this, "已選雲端資料夾：" + name + "，開始第一次備份",
                    Toast.LENGTH_LONG).show();
            CloudBackup.backupNow(this, true, (ok, msg) ->
                    Toast.makeText(this, ok ? "雲端備份成功" : "雲端備份失敗：" + msg,
                            Toast.LENGTH_LONG).show());
        }
    }

    /** 小米自啟動設定入口；找不到就開 App 資訊頁，讓使用者自己找。 */
    private void openAutostartSettings() {
        String[][] targets = {
                {"com.miui.securitycenter",
                 "com.miui.permcenter.autostart.AutoStartManagementActivity"},
                {"com.miui.securitycenter",
                 "com.miui.permcenter.permissions.PermissionsEditorActivity"},
        };
        for (String[] t : targets) {
            try {
                Intent i = new Intent();
                i.setComponent(new ComponentName(t[0], t[1]));
                i.putExtra("extra_pkgname", getPackageName());
                startActivity(i);
                return;
            } catch (Exception ignored) { }
        }
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
            Toast.makeText(this, "請在這裡找自啟動／省電策略，改成允許／無限制",
                    Toast.LENGTH_LONG).show();
        } catch (Exception ignored) { }
    }

    private void showReminderDialog(final Task t) {
        new AlertDialog.Builder(this)
                .setTitle(t.title)
                .setMessage(t.note.isEmpty() ? "提醒時間到了" : t.note)
                .setPositiveButton("完成", (d, w) -> {
                    TaskLogic.complete(t, System.currentTimeMillis());
                    store.save();
                    Reminders.scheduleAll(this);
                    refresh();
                })
                .setNeutralButton("稍後再提醒", (d, w) -> {
                    t.reminder = System.currentTimeMillis()
                            + prefs.getInt("snoozeMin", 10) * 60000L;
                    store.save();
                    Reminders.scheduleAll(this);
                    refresh();
                })
                .setNegativeButton("關閉", null)
                .show();
    }


    /** 統計頁面：待辦／完成／所有／各清單件數，點了跳到對應檢視。 */
    private void showStats() {
        TaskLogic.Stats st = TaskLogic.stats(store.tasks, store.folders);
        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(8), dp(16), dp(8));
        sv.addView(col);
        final AlertDialog[] holder = new AlertDialog[1];
        col.addView(statRow("待辦工作", st.open, -1, () -> jumpToView(0, -1, holder[0])));
        col.addView(statRow("完成工作", st.done, -1, () -> jumpToView(3, -1, holder[0])));
        col.addView(statRow("所有工作", st.all, -1, () -> jumpToView(4, -1, holder[0])));
        if (st.waiting > 0) {
            col.addView(statRow("週期等待恢復", st.waiting, -1,
                    () -> jumpToView(0, -1, holder[0])));
        }
        col.addView(label("週期灰色等待不算待辦，算在所有工作裡；清單件數是該清單所有工作。",
                12, false, 0xFF5A6B7A));
        TextView sec = label("清單", 14, true, theme());
        sec.setPadding(0, dp(12), 0, dp(2));
        col.addView(sec);
        for (int i = 0; i < store.folders.size(); i++) {
            final int idx = i;
            String f = store.folders.get(i);
            col.addView(statRow(f, st.folderCounts[i],
                    colorize() ? folderColor(f) : -1,
                    () -> jumpToView(4, idx, holder[0])));
        }
        Button add = btn("＋ 新增清單", v -> {
            EditText e = new EditText(this);
            e.setHint("清單名稱");
            new AlertDialog.Builder(this).setTitle("新增清單").setView(e)
                    .setPositiveButton("新增", (d, w) -> {
                        if (TaskLogic.addFolder(store.folders,
                                e.getText().toString())) {
                            store.save();
                            refresh();
                        }
                        if (holder[0] != null) holder[0].dismiss();
                        showStats();
                    }).setNegativeButton("取消", null).show();
        });
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = dp(10);
        col.addView(add, alp);
        Button clear = btn("清除已完成", v -> {
            int n = TaskLogic.clearableDoneCount(store.tasks);
            if (n == 0) {
                Toast.makeText(this, "沒有已完成的工作", Toast.LENGTH_SHORT).show();
                return;
            }
            new AlertDialog.Builder(this).setTitle("清除已完成？")
                    .setMessage("將清除 " + n + " 件已完成工作，清除後不可復原。"
                            + "週期等待恢復的事項不會被清除。")
                    .setPositiveButton("清除", (d, w) -> {
                        int removed = TaskLogic.clearCompleted(store.tasks);
                        if (removed > 0) {
                            // save() 會同步角標並排雲端自動備份；小工具與鬧鐘一併更新
                            store.save();
                            Reminders.scheduleAll(this);
                            WidgetProvider.updateAll(this);
                        }
                        if (holder[0] != null) holder[0].dismiss();
                        refresh();
                        showStats();
                        Toast.makeText(this, "已清除 " + removed + " 件已完成工作",
                                Toast.LENGTH_SHORT).show();
                    }).setNegativeButton("取消", null).show();
        });
        if (st.done == 0) {
            clear.setEnabled(false);
            clear.setAlpha(0.45f);
        }
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(8);
        col.addView(clear, clp);
        holder[0] = new AlertDialog.Builder(this).setTitle("統計").setView(sv)
                .setPositiveButton("關閉", null).show();
    }

    private View statRow(String name, int count, int dotColor, Runnable onClick) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(10), dp(8), dp(10), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(lighten(theme(), 0.90f));
        bg.setCornerRadius(dp(6));
        bg.setStroke(dp(1), lighten(theme(), 0.55f));
        r.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(5);
        r.setLayoutParams(lp);
        if (dotColor != -1) {
            TextView dot = label("● ", 15, false, dotColor);
            r.addView(dot);
        }
        r.addView(label(name, 15, false, 0xFF1A2A3A),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        r.addView(label(String.valueOf(count), 16, true, theme()));
        r.setOnClickListener(v -> onClick.run());
        return r;
    }

    /** 統計頁跳轉：folderIdx -1=全部清單；清掉搜尋字，件數才對得上。 */
    private void jumpToView(int view, int folderIdx, AlertDialog dialog) {
        if (dialog != null) dialog.dismiss();
        quickBox.setText("");
        refreshFolders();
        folderSpinner.setSelection(folderIdx < 0 ? 0 : folderIdx + 1);
        viewSpinner.setSelection(view);
        refresh();
    }

    private void showSettings() { showSettings(0); }

    /** 設定頁是開啟當下建好的畫面，清單新增/改名/刪除/改色後要重建才會即時顯示，
     *  重建時保留捲動位置，不用再往下滑找清單管理。 */
    private void reopenSettings() {
        int y = settingsScroll == null ? 0 : settingsScroll.getScrollY();
        if (settingsDialog != null) settingsDialog.dismiss();
        showSettings(y);
    }

    private void showSettings(final int scrollY) {
        ScrollView sv = new ScrollView(this);
        settingsScroll = sv;
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(8), dp(16), dp(8));
        sv.addView(col);

        col.addView(label("主題顏色", 14, true, theme()));
        LinearLayout themeRow = new LinearLayout(this);
        for (int pos = 0; pos < TaskLogic.THEME_DISPLAY_ORDER.length; pos++) {
            final int idx = TaskLogic.THEME_DISPLAY_ORDER[pos];
            Button b = btn(THEME_NAMES[idx], v -> {
                prefs.edit().putInt("theme", idx).apply();
                recreate();
            });
            b.setTextColor(THEMES[idx]);
            themeRow.addView(b, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        col.addView(themeRow);

        col.addView(label("字型大小", 14, true, theme()));
        LinearLayout fontRow = new LinearLayout(this);
        String[] fonts = {"小", "適中", "大", "最大"};
        for (int i = 0; i < fonts.length; i++) {
            final int idx = i;
            fontRow.addView(btn(fonts[i], v -> {
                prefs.edit().putInt("fontSize", idx).apply();
                recreate();
            }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        col.addView(fontRow);

        final CheckBox vib = new CheckBox(this);
        vib.setText("提醒時震動");
        vib.setChecked(prefs.getBoolean("vibrate", true));
        if (Build.VERSION.SDK_INT >= 21) {
            vib.setButtonTintList(ColorStateList.valueOf(theme()));
        }
        vib.setOnCheckedChangeListener((v, c) -> prefs.edit().putBoolean("vibrate", c).apply());
        col.addView(vib);

        col.addView(label("預設稍後提醒（分鐘）", 14, true, theme()));
        final EditText snooze = new EditText(this);
        snooze.setInputType(InputType.TYPE_CLASS_NUMBER);
        snooze.setText(String.valueOf(prefs.getInt("snoozeMin", 10)));
        col.addView(snooze);
        col.addView(btn("儲存稍後提醒時間", v -> {
            int m = parseInt(snooze.getText().toString().trim(), 10);
            prefs.edit().putInt("snoozeMin", Math.max(1, m)).apply();
            Toast.makeText(this, "已儲存", Toast.LENGTH_SHORT).show();
        }));

        col.addView(btn("選擇提醒鈴聲", v -> {
            Intent i = new Intent(android.media.RingtoneManager.ACTION_RINGTONE_PICKER);
            i.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TYPE,
                    android.media.RingtoneManager.TYPE_NOTIFICATION);
            try { startActivityForResult(i, 20); }
            catch (Exception e) { Toast.makeText(this, "找不到鈴聲選擇器", Toast.LENGTH_SHORT).show(); }
        }));

        col.addView(label("提醒通知狀態", 14, true, theme()));
        boolean notifOk = Reminders.notificationsAllowed(this);
        col.addView(label(notifOk ? "通知權限：已開啟，提醒到時會跳通知"
                        : "通知權限：未開啟，提醒到時不會跳通知，請開啟",
                12, false, notifOk ? 0xFF5A6B7A : 0xFFD32F2F));
        if (!notifOk) {
            col.addView(btn("開啟通知權限", v -> {
                if (Build.VERSION.SDK_INT >= 33) {
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
                }
                try {
                    startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
                } catch (Exception ignored) { }
            }));
        }
        boolean exactOk = Reminders.exactAlarmAllowed(this);
        col.addView(label(exactOk ? "精確提醒：已開啟，準時跳通知"
                        : "精確提醒：未開啟，已改用鬧鐘等級排程，背景也會準時跳",
                12, false, exactOk ? 0xFF5A6B7A : 0xFFD32F2F));
        if (Build.VERSION.SDK_INT >= 31 && !exactOk) {
            col.addView(btn("開啟精確提醒權限", v -> {
                try {
                    startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse("package:" + getPackageName())));
                } catch (Exception ignored) { }
            }));
        }

        boolean battOk = Reminders.batteryUnrestricted(this);
        col.addView(label(battOk ? "電池限制：已排除，背景提醒不受省電影響"
                        : "電池限制：未排除，手機休眠或省電時提醒可能被擋，請排除",
                12, false, battOk ? 0xFF5A6B7A : 0xFFD32F2F));
        if (!battOk) {
            col.addView(btn("排除電池限制", v -> {
                try {
                    startActivity(new Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:" + getPackageName())));
                } catch (Exception e) {
                    try {
                        startActivity(new Intent(
                                Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                    } catch (Exception ignored) { }
                }
            }));
        }
        col.addView(label("小米手機另外要開：設定搜尋「自啟動」開啟待辦君；"
                + "省電策略把待辦君改成「無限制」。沒開的話，關掉軟體後提醒可能不跳。",
                12, false, 0xFF5A6B7A));
        col.addView(btn("開啟自啟動設定", v -> openAutostartSettings()));


        col.addView(label("桌面提醒標記", 14, true, theme()));
        final String[] badgeNames = {"關閉", "點點", "數字"};
        final Button[] badgeBtns = new Button[badgeNames.length];
        LinearLayout badgeRow = new LinearLayout(this);
        for (int i = 0; i < badgeNames.length; i++) {
            final int idx = i;
            badgeBtns[i] = btn("", v -> {
                prefs.edit().putInt(Badge.PREF, idx).apply();
                for (int j = 0; j < badgeBtns.length; j++) {
                    badgeBtns[j].setText((j == idx ? "● " : "○ ") + badgeNames[j]);
                }
                Badge.update(this);
                if (idx != Badge.MODE_OFF && Build.VERSION.SDK_INT >= 33
                        && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
                    Toast.makeText(this, "通知權限沒開，桌面標記不會顯示",
                            Toast.LENGTH_LONG).show();
                }
            });
            badgeBtns[i].setText((Badge.mode(this) == idx ? "● " : "○ ") + badgeNames[i]);
            badgeRow.addView(badgeBtns[i], new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        col.addView(badgeRow);
        col.addView(label("有未完成待辦時，桌面圖標會出現標記。"
                + "選點點或數字是偏好，實際顯示點點還是數字由桌面決定；"
                + "若選點點卻看到數字，請到手機設定搜尋「角標」，"
                + "把圖標標記樣式改成圓點。通知權限沒開就不會顯示。",
                12, false, 0xFF5A6B7A));

        col.addView(label("已完成事項", 14, true, theme()));
        final String[] doneNames = {"隱藏", "灰色移最下方"};
        final Button[] doneBtns = new Button[doneNames.length];
        LinearLayout doneRow = new LinearLayout(this);
        for (int i = 0; i < doneNames.length; i++) {
            final int idx = i;
            doneBtns[i] = btn("", v -> {
                prefs.edit().putInt("doneMode", idx).apply();
                for (int j = 0; j < doneBtns.length; j++) {
                    doneBtns[j].setText((j == idx ? "● " : "○ ") + doneNames[j]);
                }
                refresh();
            });
            doneBtns[i].setText((doneMode() == idx ? "● " : "○ ") + doneNames[i]);
            doneRow.addView(doneBtns[i], new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        col.addView(doneRow);
        col.addView(label("隱藏時切到「已完成」檢視仍看得到；"
                + "灰色移最下方會留在清單最後面。"
                + "週期事項完成後灰色沉底、到期前自動恢復（每週／工作天前兩天、每月／每年前一週），不受此設定影響。",
                12, false, 0xFF5A6B7A));

        final CheckBox colorCb = new CheckBox(this);
        colorCb.setText("用顏色區分清單與重要性");
        colorCb.setChecked(colorize());
        if (Build.VERSION.SDK_INT >= 21) {
            colorCb.setButtonTintList(ColorStateList.valueOf(theme()));
        }
        colorCb.setOnCheckedChangeListener((v, c) -> {
            prefs.edit().putBoolean("colorize", c).apply();
            refresh();
        });
        col.addView(colorCb);
        col.addView(label("卡片左側色條是清單顏色，重要事項是紅字加星號並置頂；"
                + "週期事項排在一般事項之後。", 12, false, 0xFF5A6B7A));

        final CheckBox noteCb = new CheckBox(this);
        noteCb.setText("清單顯示備註");
        noteCb.setChecked(showNotes());
        if (Build.VERSION.SDK_INT >= 21) {
            noteCb.setButtonTintList(ColorStateList.valueOf(theme()));
        }
        noteCb.setOnCheckedChangeListener((v, c) -> {
            prefs.edit().putBoolean("showNotes", c).apply();
            refresh();
        });
        col.addView(noteCb);
        col.addView(label("備註顯示在標題下方，最多兩行；完整內容點編輯看。",
                12, false, 0xFF5A6B7A));

        col.addView(label("清單管理", 14, true, theme()));
        col.addView(label("點顏色圓點可改清單顏色。", 12, false, 0xFF5A6B7A));
        for (final String f : new ArrayList<>(store.folders)) {
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            TextView dot = label("●", 20, false, folderColor(f));
            dot.setPadding(dp(2), dp(4), dp(8), dp(4));
            dot.setOnClickListener(v -> pickFolderColor(f));
            r.addView(dot);
            TextView tv = label(f, 15, false,
                    colorize() ? folderColor(f) : 0xFF1A2A3A);
            r.addView(tv, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            r.addView(btn("改名", v -> renameFolder(f)));
            Button del = btn("刪除", v -> deleteFolder(f));
            if (!TaskLogic.canDeleteFolder(f, store.builtinFolders)) {
                // 內建清單只能改名：刪除按鈕保留但反灰不能按，版面對齊不變
                del.setEnabled(false);
                del.setAlpha(0.35f);
            }
            r.addView(del);
            col.addView(r);
        }
        col.addView(btn("新增清單", v -> {
            EditText e = new EditText(this);
            e.setHint("清單名稱");
            new AlertDialog.Builder(this).setTitle("新增清單").setView(e)
                    .setPositiveButton("新增", (d, w) -> {
                        if (TaskLogic.addFolder(store.folders,
                                e.getText().toString())) {
                            store.save();
                            refresh();
                            // 設定頁清單管理即時顯示新清單，不用關掉重開
                            reopenSettings();
                        }
                    }).setNegativeButton("取消", null).show();
        }));

        col.addView(label("雲端自動備份", 14, true, theme()));
        String cloudFolder = prefs.getString(CloudBackup.PREF_FOLDER_NAME, null);
        long lastAt = prefs.getLong(CloudBackup.PREF_LAST_AT, 0);
        String lastMsg = prefs.getString(CloudBackup.PREF_LAST_MSG, "");
        col.addView(label(cloudFolder == null
                ? "還沒選雲端資料夾。選 Google Drive／Dropbox／OneDrive 的資料夾後，"
                        + "待辦有變更會自動備份過去。"
                : "備份資料夾：" + cloudFolder
                        + (lastAt > 0 ? "\n上次備份：" + fmt(lastAt) + "（" + lastMsg + "）"
                                : "\n還沒備份過"),
                12, false, 0xFF5A6B7A));
        col.addView(btn(cloudFolder == null ? "選擇雲端資料夾" : "更換雲端資料夾", v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            try { startActivityForResult(i, 32); }
            catch (Exception e) {
                Toast.makeText(this, "這台裝置找不到資料夾選擇器，"
                        + "請改用下方匯出備份檔手動備份", Toast.LENGTH_LONG).show();
            }
        }));
        if (cloudFolder != null) {
            LinearLayout cloudRow = new LinearLayout(this);
            cloudRow.addView(btn("立即備份", v -> CloudBackup.backupNow(this, true,
                    (ok, msg) -> Toast.makeText(this,
                            ok ? "雲端備份成功" : "雲端備份失敗：" + msg,
                            Toast.LENGTH_LONG).show())),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            cloudRow.addView(btn("從雲端還原", v -> restoreFromCloud()),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            col.addView(cloudRow);
            col.addView(btn("關閉雲端自動備份", v -> {
                prefs.edit().remove(CloudBackup.PREF_FOLDER)
                        .remove(CloudBackup.PREF_FOLDER_NAME).apply();
                Toast.makeText(this, "已關閉，雲端上的備份檔不會被刪除",
                        Toast.LENGTH_LONG).show();
            }));
        }
        col.addView(label("這是自動備份與手動還原，不是即時同步："
                + "換裝置時在新裝置選同一個雲端資料夾，按「從雲端還原」即可。"
                + "雲端會保留最新一份加最近 3 份帶日期的備份。",
                12, false, 0xFF5A6B7A));

        col.addView(label("備份檔", 14, true, theme()));
        col.addView(btn("匯出備份檔", v -> {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, "doitlater-backup.json");
            try { startActivityForResult(i, 30); } catch (Exception ignored) { }
        }));
        col.addView(btn("匯入備份檔", v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.setType("*/*");
            try { startActivityForResult(i, 31); } catch (Exception ignored) { }
        }));

        col.addView(label("關於", 14, true, theme()));
        col.addView(btn("使用說明", v -> showHelp()));
        col.addView(btn("Changelog", v -> showAsset("changelog.txt", "Changelog")));
        col.addView(btn("授權", v -> showAsset("license.txt", "授權")));

        settingsDialog = new AlertDialog.Builder(this).setTitle("設定").setView(sv)
                .setPositiveButton("關閉", null).show();
        if (scrollY > 0) sv.post(() -> sv.scrollTo(0, scrollY));
    }

    /** 點清單顏色圓點：跳色票選顏色，選後圓點/卡片色條/統計圓點即時變色。 */
    private void pickFolderColor(final String folder) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(8), dp(16), dp(8));
        final AlertDialog[] holder = new AlertDialog[1];
        int current = folderColor(folder);
        LinearLayout row = null;
        for (int i = 0; i < TaskLogic.FOLDER_COLORS.length; i++) {
            if (i % 5 == 0) {
                row = new LinearLayout(this);
                col.addView(row);
            }
            final int color = TaskLogic.FOLDER_COLORS[i];
            Button b = btn("●", v -> {
                if (TaskLogic.setFolderColor(store.folderColors, folder, color)) {
                    store.save();
                    refresh();
                    if (holder[0] != null) holder[0].dismiss();
                    reopenSettings();
                }
            }, 22);
            b.setTextColor(color);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(lighten(color, 0.85f));
            bg.setCornerRadius(dp(6));
            // 目前顏色框粗一點，一眼看得出選的是哪個
            bg.setStroke(dp(color == current ? 3 : 1), color);
            b.setBackground(bg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            lp.leftMargin = dp(2); lp.rightMargin = dp(2);
            lp.topMargin = dp(2); lp.bottomMargin = dp(2);
            row.addView(b, lp);
        }
        holder[0] = new AlertDialog.Builder(this)
                .setTitle("「" + folder + "」的顏色").setView(col)
                .setNegativeButton("取消", null).show();
    }

    private void renameFolder(final String old) {
        EditText e = new EditText(this);
        e.setText(old);
        new AlertDialog.Builder(this).setTitle("重新命名清單").setView(e)
                .setPositiveButton("確定", (d, w) -> {
                    String n = e.getText().toString().trim();
                    if (n.isEmpty() || store.folders.contains(n)) return;
                    store.folders.set(store.folders.indexOf(old), n);
                    TaskLogic.renameBuiltinFolder(store.builtinFolders, old, n);
                    TaskLogic.renameFolderColor(store.folderColors, old, n);
                    for (Task t : store.tasks) if (old.equals(t.folder)) t.folder = n;
                    store.save();
                    refresh();
                    reopenSettings();
                }).setNegativeButton("取消", null).show();
    }

    private void deleteFolder(final String f) {
        if (!TaskLogic.canDeleteFolder(f, store.builtinFolders)) {
            Toast.makeText(this, "內建清單只能改名，不能刪除", Toast.LENGTH_SHORT).show();
            return;
        }
        if (store.folders.size() <= 1) {
            Toast.makeText(this, "至少保留一個清單", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this).setTitle("刪除清單？")
                .setMessage("「" + f + "」裡的工作會移到第一個清單，不會被刪除。")
                .setPositiveButton("刪除", (d, w) -> {
                    if (TaskLogic.deleteFolder(store.folders, store.builtinFolders,
                            store.tasks, f, store.folderColors)) {
                        store.save();
                        refresh();
                        reopenSettings();
                    }
                }).setNegativeButton("取消", null).show();
    }

    private String settingsJson() {
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("theme", prefs.getInt("theme", 0));
            o.put("fontSize", prefs.getInt("fontSize", 1));
            o.put("vibrate", prefs.getBoolean("vibrate", true));
            o.put("snoozeMin", prefs.getInt("snoozeMin", 10));
            o.put("ringtone", prefs.getString("ringtone", ""));
            o.put(Badge.PREF, Badge.mode(this));
            o.put("doneMode", doneMode());
            o.put("colorize", colorize());
            o.put("showNotes", showNotes());
            return o.toString();
        } catch (Exception e) { return "{}"; }
    }

    private void applySettingsJson(String json) {
        if (json == null) return;
        try {
            org.json.JSONObject o = new org.json.JSONObject(json);
            SharedPreferences.Editor e = prefs.edit();
            if (o.has("theme")) e.putInt("theme", o.optInt("theme"));
            if (o.has("fontSize")) e.putInt("fontSize", o.optInt("fontSize"));
            if (o.has("vibrate")) e.putBoolean("vibrate", o.optBoolean("vibrate"));
            if (o.has("snoozeMin")) e.putInt("snoozeMin", o.optInt("snoozeMin"));
            if (o.has("ringtone")) e.putString("ringtone", o.optString("ringtone"));
            if (o.has(Badge.PREF)) e.putInt(Badge.PREF, o.optInt(Badge.PREF));
            if (o.has("doneMode")) e.putInt("doneMode", o.optInt("doneMode"));
            if (o.has("colorize")) e.putBoolean("colorize", o.optBoolean("colorize"));
            if (o.has("showNotes")) e.putBoolean("showNotes", o.optBoolean("showNotes"));
            e.apply();
        } catch (Exception ignored) { }
    }

    private void restoreFromCloud() {
        Toast.makeText(this, "讀取雲端備份中…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String text = null;
            String err = null;
            try { text = CloudBackup.readLatest(this); }
            catch (Exception e) { err = e.getMessage(); }
            final String fText = text, fErr = err;
            runOnUiThread(() -> {
                if (fText == null) {
                    Toast.makeText(this, fErr == null
                            ? "雲端資料夾裡還沒有備份檔"
                            : "讀不到雲端備份：" + fErr, Toast.LENGTH_LONG).show();
                    return;
                }
                if (!BackupLogic.isBackup(fText)) {
                    Toast.makeText(this, "雲端備份檔格式不對，沒有還原",
                            Toast.LENGTH_LONG).show();
                    return;
                }
                Store s;
                try { s = Store.fromJson(BackupLogic.extractObject(fText, "store")); }
                catch (Exception e) {
                    Toast.makeText(this, "雲端備份檔損壞，沒有還原",
                            Toast.LENGTH_LONG).show();
                    return;
                }
                long savedAt = BackupLogic.savedAt(fText);
                new AlertDialog.Builder(this).setTitle("從雲端還原？")
                        .setMessage("會用雲端備份的 " + s.tasks.size() + " 件工作取代目前資料"
                                + (savedAt > 0 ? "（備份時間 " + fmt(savedAt) + "）" : "")
                                + "。還原前會先把目前資料自動備份一份到雲端。")
                        .setPositiveButton("還原", (d, w) ->
                                CloudBackup.backupNow(this, true, (ok, msg) -> {
                                    if (!ok) {
                                        Toast.makeText(this, "還原前備份失敗，已取消還原："
                                                + msg, Toast.LENGTH_LONG).show();
                                        return;
                                    }
                                    store.tasks = s.tasks;
                                    store.folders = s.folders;
                                    store.builtinFolders = s.builtinFolders;
                                    store.folderColors = s.folderColors;
                                    store.nextId = s.nextId;
                                    applySettingsJson(
                                            BackupLogic.extractObject(fText, "settings"));
                                    CloudBackup.markBackedUp(this, fText);
                                    store.save();
                                    Reminders.scheduleAll(this);
                                    Badge.update(this);
                                    Toast.makeText(this, "已從雲端還原",
                                            Toast.LENGTH_LONG).show();
                                    recreate();
                                }))
                        .setNegativeButton("取消", null).show();
            });
        }).start();
    }

    private void exportTo(Uri uri) {
        try {
            OutputStream out = getContentResolver().openOutputStream(uri);
            out.write(BackupLogic.wrap(store.toJson(), settingsJson(),
                    System.currentTimeMillis()).getBytes(StandardCharsets.UTF_8));
            out.close();
            Toast.makeText(this, "備份已匯出", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "匯出失敗", Toast.LENGTH_SHORT).show();
        }
    }

    private void importFrom(Uri uri) {
        try {
            InputStream in = getContentResolver().openInputStream(uri);
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            r.close();
            Store s = Store.fromJson(BackupLogic.extractObject(sb.toString(), "store"));
            new AlertDialog.Builder(this).setTitle("匯入備份？")
                    .setMessage("會用備份檔的 " + s.tasks.size() + " 件工作取代目前資料。")
                    .setPositiveButton("匯入", (d, w) -> {
                        store.tasks = s.tasks;
                        store.folders = s.folders;
                        store.builtinFolders = s.builtinFolders;
                        store.folderColors = s.folderColors;
                        store.nextId = s.nextId;
                        store.save();
                        Reminders.scheduleAll(this);
                        refresh();
                    }).setNegativeButton("取消", null).show();
        } catch (Exception e) {
            Toast.makeText(this, "匯入失敗，檔案格式不對", Toast.LENGTH_SHORT).show();
        }
    }

    private void showHelp() {
        new AlertDialog.Builder(this).setTitle("使用說明")
                .setMessage("快速新增：上方輸入標題按新增。\n\n"
                        + "稍後閱讀：在其他軟體按分享，選「待辦君」，網頁就會存進來，卡片上按閱讀打開。\n\n"
                        + "提醒：編輯工作時設定提醒時間，時間到會跳通知，可完成或稍後再提醒。\n\n"
                        + "重複工作：完成後會自動產生下一筆。\n\n"
                        + "桌面小工具：長按桌面新增「待辦君」小工具，看待辦清單。")
                .setPositiveButton("關閉", null).show();
    }

    private void showAsset(String name, String title) {
        String text = "";
        try {
            InputStream in = getAssets().open(name);
            byte[] buf = new byte[in.available()];
            int off = 0, r;
            while ((r = in.read(buf, off, buf.length - off)) > 0) off += r;
            in.close();
            text = new String(buf, 0, off, StandardCharsets.UTF_8);
        } catch (Exception ignored) { }
        ScrollView sv = new ScrollView(this);
        TextView tv = label(text, 14, false, 0xFF1A2A3A);
        tv.setPadding(dp(16), dp(12), dp(16), dp(12));
        sv.addView(tv);
        new AlertDialog.Builder(this).setTitle(title).setView(sv)
                .setPositiveButton("關閉", null).show();
    }
}
