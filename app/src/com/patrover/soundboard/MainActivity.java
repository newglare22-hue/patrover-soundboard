package com.patrover.soundboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.MimeTypeMap;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class MainActivity extends Activity {
    static final int REQ_PICK = 1;
    static final int RED = 0xFFE6261F, ON = 0xFFFF3B30, BG = 0xFF121212, PANEL = 0xFF1E1E1E,
            LINE = 0xFF3A3A3A, MUTE = 0xFFA3A3A3, WHITE = 0xFFF2F2F2;

    static class Sound { String id, name, file; boolean loop; }

    final List<Sound> sounds = new ArrayList<>();
    final Map<String, MediaPlayer> playing = new HashMap<>();
    boolean deleteMode = false, multi = false;
    SharedPreferences prefs;
    GridLayout grid;
    TextView emptyView;
    Button delBtn;

    // ---------- lifecycle ----------
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("board", MODE_PRIVATE);
        multi = prefs.getBoolean("multi", false);
        load();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(BG);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        buildUi();
        render();
        handleShare(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        handleShare(i);
    }

    @Override
    protected void onDestroy() {
        stopAll();
        super.onDestroy();
    }

    // ---------- UI ----------
    int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    GradientDrawable box(int fill, int stroke, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radius));
        if (stroke != 0) g.setStroke(dp(2), stroke);
        return g;
    }

    Button topButton(String label, int fill) {
        Button bt = new Button(this);
        bt.setText(label);
        bt.setAllCaps(false);
        bt.setTextColor(Color.WHITE);
        bt.setTextSize(16);
        bt.setTypeface(Typeface.DEFAULT_BOLD);
        bt.setBackground(box(fill, 0, 12));
        bt.setStateListAnimator(null);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(52), 1f);
        lp.setMargins(dp(4), 0, dp(4), 0);
        bt.setLayoutParams(lp);
        return bt;
    }

    void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setBackgroundColor(Color.BLACK);
        head.setPadding(dp(12), dp(14), dp(12), dp(12));

        TextView title = new TextView(this);
        title.setText("패트로버 사운드보드");
        title.setTextColor(WHITE);
        title.setTextSize(24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(dp(4), 0, 0, dp(10));
        head.addView(title);

        LinearLayout row = new LinearLayout(this);
        Button stopBtn = topButton("■ 모두 끄기", RED);
        Button addBtn = topButton("+ 추가", 0xFF2A2A2A);
        delBtn = topButton("− 삭제", 0xFF2A2A2A);
        stopBtn.setOnClickListener(v -> stopAll());
        addBtn.setOnClickListener(v -> pick());
        delBtn.setOnClickListener(v -> {
            deleteMode = !deleteMode;
            delBtn.setText(deleteMode ? "✓ 완료" : "− 삭제");
            delBtn.setBackground(box(deleteMode ? 0xFF555555 : 0xFF2A2A2A, 0, 12));
            render();
        });
        row.addView(stopBtn);
        row.addView(addBtn);
        row.addView(delBtn);
        head.addView(row);

        CheckBox multiBox = new CheckBox(this);
        multiBox.setText("여러 소리 동시에 재생");
        multiBox.setTextColor(MUTE);
        multiBox.setChecked(multi);
        multiBox.setPadding(dp(4), 0, 0, 0);
        multiBox.setOnCheckedChangeListener((c, on) -> {
            multi = on;
            prefs.edit().putBoolean("multi", on).apply();
        });
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, dp(44));
        mlp.topMargin = dp(6);
        head.addView(multiBox, mlp);
        root.addView(head);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(10), dp(10), dp(10), dp(24));

        emptyView = new TextView(this);
        emptyView.setTextColor(MUTE);
        emptyView.setTextSize(16);
        emptyView.setLineSpacing(0, 1.3f);
        emptyView.setPadding(dp(10), dp(30), dp(10), dp(10));
        emptyView.setText("등록된 소리가 없어요.\n\n"
                + "‘+ 추가’를 눌러 mp3 · m4a · wav · ogg · mp4 같은 음성/영상 파일을 고르세요. 여러 개를 한 번에 골라도 돼요. 영상 파일은 소리만 재생돼요.\n\n"
                + "유튜브 소리 넣는 법:\n"
                + "1. 빠른 설정에서 ‘화면 녹화’ → 소리: ‘미디어 소리’ 선택\n"
                + "2. 유튜브 영상을 재생하며 녹화\n"
                + "3. 갤러리에서 녹화 영상 → 공유 → ‘패트로버 사운드보드’\n\n"
                + "버튼을 길게 누르면 이름 바꾸기 · 반복 · 순서 변경을 할 수 있어요.");
        body.addView(emptyView);

        grid = new GridLayout(this);
        grid.setColumnCount(2);
        body.addView(grid, new LinearLayout.LayoutParams(-1, -2));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
    }

    void render() {
        grid.removeAllViews();
        emptyView.setVisibility(sounds.isEmpty() ? View.VISIBLE : View.GONE);
        for (int i = 0; i < sounds.size(); i++) {
            final Sound s = sounds.get(i);
            boolean on = playing.containsKey(s.id);

            LinearLayout pad = new LinearLayout(this);
            pad.setOrientation(LinearLayout.VERTICAL);
            pad.setPadding(dp(16), dp(14), dp(16), dp(14));
            pad.setMinimumHeight(dp(150));
            GradientDrawable bg = box(on ? ON : PANEL, deleteMode ? RED : (on ? ON : LINE), 18);
            if (deleteMode) bg.setStroke(dp(2), RED, dp(8), dp(6));
            pad.setBackground(bg);

            TextView num = new TextView(this);
            num.setText(String.valueOf(i + 1) + (s.loop ? "  · 반복" : ""));
            num.setTextColor(on ? Color.WHITE : MUTE);
            num.setTextSize(13);
            pad.addView(num);

            TextView name = new TextView(this);
            name.setText(s.name);
            name.setTextColor(Color.WHITE);
            name.setTextSize(22);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setPadding(0, dp(4), 0, 0);
            pad.addView(name, new LinearLayout.LayoutParams(-1, 0, 1f));

            TextView st = new TextView(this);
            st.setText(deleteMode ? "눌러서 삭제" : (on ? "● 재생 중 · 누르면 꺼짐" : "누르면 재생"));
            st.setTextColor(deleteMode ? 0xFFFF8A80 : (on ? Color.WHITE : MUTE));
            st.setTextSize(14);
            st.setTypeface(Typeface.DEFAULT_BOLD);
            pad.addView(st);

            pad.setClickable(true);
            pad.setOnClickListener(v -> {
                if (deleteMode) confirmDelete(s);
                else if (playing.containsKey(s.id)) stop(s.id);
                else play(s);
            });
            pad.setOnLongClickListener(v -> {
                options(s);
                return true;
            });

            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                    GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            lp.setMargins(dp(5), dp(5), dp(5), dp(5));
            grid.addView(pad, lp);
        }
    }

    // ---------- playback ----------
    File fileOf(Sound s) {
        return new File(new File(getFilesDir(), "sounds"), s.file);
    }

    void play(final Sound s) {
        if (!multi) stopAll();
        MediaPlayer mp = new MediaPlayer();
        try {
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            mp.setDataSource(fileOf(s).getPath());
            mp.setLooping(s.loop);
            mp.setOnCompletionListener(p -> {
                if (playing.get(s.id) == p) {
                    playing.remove(s.id);
                    p.release();
                    render();
                }
            });
            mp.setOnErrorListener((p, what, extra) -> {
                if (playing.get(s.id) == p) playing.remove(s.id);
                p.release();
                toast("‘" + s.name + "’ 재생 중 오류가 났어요");
                render();
                return true;
            });
            mp.prepare();
            mp.start();
            playing.put(s.id, mp);
        } catch (Exception e) {
            mp.release();
            toast("‘" + s.name + "’ 파일을 재생할 수 없어요 (" + e.getClass().getSimpleName() + ")");
        }
        render();
    }

    void stop(String id) {
        MediaPlayer mp = playing.remove(id);
        if (mp != null) {
            try { mp.stop(); } catch (Exception ignored) { }
            mp.release();
        }
        render();
    }

    void stopAll() {
        for (MediaPlayer mp : playing.values()) {
            try { mp.stop(); } catch (Exception ignored) { }
            mp.release();
        }
        playing.clear();
        if (grid != null) render();
    }

    // ---------- adding ----------
    void pick() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"audio/*", "video/*"});
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(i, REQ_PICK);
        } catch (Exception e) {
            toast("파일 선택기를 열 수 없어요");
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_PICK || res != RESULT_OK || data == null) return;
        List<Uri> uris = new ArrayList<>();
        ClipData cd = data.getClipData();
        if (cd != null) for (int i = 0; i < cd.getItemCount(); i++) uris.add(cd.getItemAt(i).getUri());
        else if (data.getData() != null) uris.add(data.getData());
        importUris(uris);
    }

    void handleShare(Intent in) {
        if (in == null) return;
        List<Uri> uris = new ArrayList<>();
        try {
            if (Intent.ACTION_SEND.equals(in.getAction())) {
                Uri u = in.getParcelableExtra(Intent.EXTRA_STREAM);
                if (u != null) uris.add(u);
            } else if (Intent.ACTION_SEND_MULTIPLE.equals(in.getAction())) {
                ArrayList<Uri> l = in.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if (l != null) uris.addAll(l);
            }
        } catch (Exception ignored) { }
        in.setAction(Intent.ACTION_MAIN); // don't import twice on rotation
        if (!uris.isEmpty()) importUris(uris);
    }

    String displayName(Uri u) {
        try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null) return n;
            }
        } catch (Exception ignored) { }
        String p = u.getLastPathSegment();
        return p == null ? "소리" : p;
    }

    void importUris(final List<Uri> uris) {
        if (uris.isEmpty()) return;
        LinearLayout pl = new LinearLayout(this);
        pl.setPadding(dp(24), dp(24), dp(24), dp(24));
        pl.setGravity(Gravity.CENTER_VERTICAL);
        pl.addView(new ProgressBar(this));
        TextView tv = new TextView(this);
        tv.setText("  파일 가져오는 중…");
        tv.setTextSize(16);
        pl.addView(tv);
        final AlertDialog wait = new AlertDialog.Builder(this).setView(pl).setCancelable(false).show();

        new Thread(() -> {
            final List<Sound> added = new ArrayList<>();
            int failed = 0;
            File dir = new File(getFilesDir(), "sounds");
            dir.mkdirs();
            for (Uri u : uris) {
                String dn = displayName(u);
                String ext = "";
                int dot = dn.lastIndexOf('.');
                if (dot > 0 && dn.length() - dot <= 6) ext = dn.substring(dot);
                else {
                    String mt = getContentResolver().getType(u);
                    String e = mt == null ? null : MimeTypeMap.getSingleton().getExtensionFromMimeType(mt);
                    if (e != null) ext = "." + e;
                }
                Sound s = new Sound();
                s.id = UUID.randomUUID().toString();
                s.file = s.id + ext;
                s.name = dot > 0 ? dn.substring(0, dot) : dn;
                if (s.name.length() > 30) s.name = s.name.substring(0, 30);
                s.loop = true;
                File out = new File(dir, s.file);
                try (InputStream is = getContentResolver().openInputStream(u);
                     OutputStream os = new FileOutputStream(out)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = is.read(buf)) > 0) os.write(buf, 0, n);
                    added.add(s);
                } catch (Exception e) {
                    out.delete();
                    failed++;
                }
            }
            final int f = failed;
            runOnUiThread(() -> {
                wait.dismiss();
                if (f > 0) toast(f + "개 파일을 가져오지 못했어요");
                if (added.size() == 1) editDialog(added.get(0), true);
                else if (!added.isEmpty()) {
                    sounds.addAll(added);
                    save();
                    render();
                    toast(added.size() + "개 소리를 추가했어요. 길게 눌러 이름을 바꿀 수 있어요");
                }
            });
        }).start();
    }

    void editDialog(final Sound s, final boolean isNew) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        final EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        et.setText(s.name);
        et.setSelectAllOnFocus(true);
        et.setHint("예: 비명소리");
        box.addView(et);
        final CheckBox loop = new CheckBox(this);
        loop.setText("끌 때까지 반복 재생");
        loop.setChecked(s.loop);
        box.addView(loop);

        new AlertDialog.Builder(this)
                .setTitle(isNew ? "소리 추가" : "소리 편집")
                .setView(box)
                .setPositiveButton("저장", (d, w) -> {
                    String n = et.getText().toString().trim();
                    s.name = n.isEmpty() ? "소리" : n;
                    s.loop = loop.isChecked();
                    if (isNew) sounds.add(s);
                    MediaPlayer mp = playing.get(s.id);
                    if (mp != null) mp.setLooping(s.loop);
                    save();
                    render();
                })
                .setNegativeButton("취소", (d, w) -> {
                    if (isNew) fileOf(s).delete();
                })
                .setCancelable(false)
                .show();
    }

    // ---------- edit / delete ----------
    void options(final Sound s) {
        final int idx = sounds.indexOf(s);
        String[] items = {"이름 · 반복 편집", "앞으로 이동", "뒤로 이동", "삭제"};
        new AlertDialog.Builder(this)
                .setTitle(s.name)
                .setItems(items, (d, w) -> {
                    if (w == 0) editDialog(s, false);
                    else if (w == 1 && idx > 0) { sounds.remove(idx); sounds.add(idx - 1, s); save(); render(); }
                    else if (w == 2 && idx < sounds.size() - 1) { sounds.remove(idx); sounds.add(idx + 1, s); save(); render(); }
                    else if (w == 3) confirmDelete(s);
                })
                .show();
    }

    void confirmDelete(final Sound s) {
        new AlertDialog.Builder(this)
                .setTitle("삭제할까요?")
                .setMessage("‘" + s.name + "’ 소리를 지웁니다.")
                .setPositiveButton("삭제", (d, w) -> {
                    stop(s.id);
                    sounds.remove(s);
                    fileOf(s).delete();
                    save();
                    render();
                })
                .setNegativeButton("취소", null)
                .show();
    }

    // ---------- storage ----------
    void load() {
        sounds.clear();
        try {
            JSONArray a = new JSONArray(prefs.getString("sounds", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Sound s = new Sound();
                s.id = o.getString("id");
                s.name = o.getString("name");
                s.file = o.getString("file");
                s.loop = o.optBoolean("loop", true);
                sounds.add(s);
            }
        } catch (Exception ignored) { }
    }

    void save() {
        JSONArray a = new JSONArray();
        try {
            for (Sound s : sounds) {
                JSONObject o = new JSONObject();
                o.put("id", s.id);
                o.put("name", s.name);
                o.put("file", s.file);
                o.put("loop", s.loop);
                a.put(o);
            }
        } catch (Exception ignored) { }
        prefs.edit().putString("sounds", a.toString()).apply();
    }

    void toast(String m) {
        Toast.makeText(this, m, Toast.LENGTH_LONG).show();
    }
}
