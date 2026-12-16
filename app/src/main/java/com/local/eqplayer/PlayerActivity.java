package com.local.eqplayer;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class PlayerActivity extends Activity {

    private static final int REQ_FILE = 21;
    private static final int REQ_PERM = 22;

    private static final String[] PRESET_NAMES = {"平直", "人声", "低音", "摇滚", "流行"};
    private static final float[][] PRESET_GAINS = {
            {0, 0, 0, 0, 0, 0, 0, 0, 0, 0},
            {-3, -2, -1, 1, 2, 3, 3, 1, 0, -1},
            {6, 5, 3, 1, 0, -1, -1, 0, 0, 0},
            {4, 3, 1, -1, -1, 0, 2, 3, 3, 2},
            {2, 1, 0, 1, 2, 2, 1, 1, 2, 1}
    };

    private final List<Songs.Item> items = new ArrayList<>();
    private final List<String> titles = new ArrayList<>();
    private final SeekBar[] sliders = new SeekBar[EqEngine.BANDS];
    private final TextView[] valueViews = new TextView[EqEngine.BANDS];

    private ArrayAdapter<String> adapter;
    private TextView statusView;
    private TextView timeView;
    private Button playBtn;
    private int selected = -1;
    private float scale = 1f;

    private final EqEngine.Listener engineListener = new EqEngine.Listener() {
        @Override
        public void onTick(int pos, int dur) {
            timeView.setText(dur > 0 ? fmt(pos) + " / " + fmt(dur) : fmt(pos));
        }

        @Override
        public void onFinished() {
            playNext();
        }

        @Override
        public void onError(String msg) {
            statusView.setText(msg);
            Toast.makeText(PlayerActivity.this, msg, Toast.LENGTH_LONG).show();
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        scale = "car".equals(BuildConfig.FLAVOR) ? 1.20f : 1f;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(buildRoot());
        applyPreset(0);
        ensurePermissions();
        handleViewIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleViewIntent(intent);
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density * scale);
    }

    private String fmt(int ms) {
        if (ms < 0) {
            ms = 0;
        }
        int s = ms / 1000;
        return String.format("%d:%02d", s / 60, s % 60);
    }

    private TextView label(String s, float sp, boolean bold, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp * scale);
        t.setTextColor(color);
        if (bold) {
            t.setTypeface(Typeface.DEFAULT_BOLD);
        }
        t.setPadding(dp(2), dp(4), dp(2), dp(4));
        return t;
    }

    private Button button(String s) {
        Button b = new Button(this);
        b.setText(s);
        b.setTextSize(13 * scale);
        b.setAllCaps(false);
        b.setMinHeight(dp(46));
        b.setMinimumHeight(dp(46));
        return b;
    }

    private View buildRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(0xFF0E1020);

        // ---------- 左侧：曲库 ----------
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lpLeft = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 0.42f);
        lpLeft.setMargins(dp(14), dp(12), dp(6), dp(12));

        String flavor = BuildConfig.FLAVOR.toUpperCase();
        left.addView(label("10 段 EQ 播放器 · " + flavor, 18, true, 0xFFE8ECFF));
        statusView = label("选一首歌，或点「扫描曲库」", 12, false, 0xFF9AA4C0);
        left.addView(statusView);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        Button scanBtn = button("扫描曲库");
        Button fileBtn = button("选文件");
        playBtn = button("播放 / 暂停");
        LinearLayout.LayoutParams lpBtn = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lpBtn.setMargins(0, dp(4), dp(6), dp(4));
        btnRow.addView(scanBtn, lpBtn);
        LinearLayout.LayoutParams lpBtn2 = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lpBtn2.setMargins(0, dp(4), dp(6), dp(4));
        btnRow.addView(fileBtn, lpBtn2);
        LinearLayout.LayoutParams lpBtn3 = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f);
        lpBtn3.setMargins(0, dp(4), 0, dp(4));
        btnRow.addView(playBtn, lpBtn3);
        left.addView(btnRow);

        ListView list = new ListView(this);
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, titles);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> playItem(position));
        LinearLayout.LayoutParams lpList = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        lpList.setMargins(0, dp(6), 0, 0);
        left.addView(list, lpList);

        root.addView(left, lpLeft);

        // ---------- 右侧：EQ ----------
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lpRight = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 0.58f);
        lpRight.setMargins(dp(6), dp(12), dp(14), dp(12));

        right.addView(label("一键预设", 13, true, 0xFFE8ECFF));

        LinearLayout presetRow = new LinearLayout(this);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < PRESET_NAMES.length; i++) {
            final int idx = i;
            Button pb = button(PRESET_NAMES[i]);
            pb.setOnClickListener(v -> applyPreset(idx));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(0, 0, dp(5), 0);
            presetRow.addView(pb, lp);
        }
        right.addView(presetRow);

        right.addView(label("增益 ±12 dB（拖动即时生效）", 11, false, 0xFF9AA4C0));

        LinearLayout bands = new LinearLayout(this);
        bands.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < EqEngine.BANDS; i++) {
            final int idx = i;
            LinearLayout rowView = new LinearLayout(this);
            rowView.setOrientation(LinearLayout.HORIZONTAL);
            rowView.setGravity(Gravity.CENTER_VERTICAL);

            String hz = EqEngine.FREQS[i] >= 1000
                    ? String.format("%.1fk", EqEngine.FREQS[i] / 1000f)
                    : String.format("%.0f", EqEngine.FREQS[i]);
            TextView hzView = label(hz, 11, false, 0xFFCDD6F4);
            hzView.setWidth(dp(48));
            rowView.addView(hzView);

            SeekBar sb = new SeekBar(this);
            sb.setMax(240);
            sb.setProgress(120);
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                    float db = (progress - 120) / 10f;
                    EqApp.engine.setGain(idx, db);
                    valueViews[idx].setText(String.format("%+.1f", db));
                }

                @Override
                public void onStartTrackingTouch(SeekBar bar) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar bar) {
                }
            });
            sliders[i] = sb;
            LinearLayout.LayoutParams lpSb = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            rowView.addView(sb, lpSb);

            TextView valView = label("0.0", 11, false, 0xFF22D3EE);
            valView.setWidth(dp(52));
            valView.setGravity(Gravity.END);
            valueViews[i] = valView;
            rowView.addView(valView);

            bands.addView(rowView);
        }
        right.addView(bands, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        timeView = label("0:00 / 0:00", 13, true, 0xFFA78BFA);
        timeView.setGravity(Gravity.END);
        right.addView(timeView);

        root.addView(right, lpRight);

        scanBtn.setOnClickListener(v -> scanLibrary());
        fileBtn.setOnClickListener(v -> pickFile());
        playBtn.setOnClickListener(v -> {
            if (EqApp.engine.isPlaying()) {
                EqApp.engine.pause();
            } else {
                EqApp.engine.resume();
            }
            startPlaybackService();
        });

        return root;
    }

    private void applyPreset(int index) {
        if (index < 0 || index >= PRESET_GAINS.length) {
            return;
        }
        for (int i = 0; i < EqEngine.BANDS; i++) {
            sliders[i].setProgress((int) (PRESET_GAINS[index][i] * 10) + 120);
        }
        statusView.setText("预设：" + PRESET_NAMES[index]);
    }

    private void pickFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("audio/*");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_FILE);
        } catch (Exception e) {
            Toast.makeText(this, "没有可用的文件选择器", Toast.LENGTH_SHORT).show();
        }
    }

    private void scanLibrary() {
        statusView.setText("正在扫描媒体库…");
        new Thread(() -> {
            final List<Songs.Item> found = Songs.load(PlayerActivity.this);
            runOnUiThread(() -> {
                items.clear();
                items.addAll(found);
                titles.clear();
                for (Songs.Item it : items) {
                    titles.add(it.title + "  ·  " + it.artist);
                }
                adapter.notifyDataSetChanged();
                statusView.setText(found.isEmpty()
                        ? "媒体库里没有音频，可用「选文件」导入" : "共 " + found.size() + " 首");
            });
        }).start();
    }

    private void playItem(int index) {
        if (index < 0 || index >= items.size()) {
            return;
        }
        selected = index;
        Songs.Item it = items.get(index);
        playUri(it.uri, it.title, it.artist, it.durationMs);
    }

    private void playNext() {
        if (items.isEmpty()) {
            return;
        }
        playItem((selected + 1) % items.size());
    }

    private void playUri(Uri uri, String title, String artist, int durationMs) {
        EqApp.current.title = title == null ? "" : title;
        EqApp.current.artist = artist == null ? "" : artist;
        EqApp.current.uri = uri.toString();
        EqApp.current.durationMs = durationMs;
        statusView.setText("正在播放：" + EqApp.current.title);
        EqApp.engine.play(uri, 0, engineListener);
        startPlaybackService();
    }

    private void startPlaybackService() {
        Intent i = new Intent(this, PlaybackService.class).setAction(PlaybackService.ACTION_START);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(i);
            } else {
                startService(i);
            }
        } catch (Exception ignored) {
        }
    }

    private void handleViewIntent(Intent intent) {
        if (intent == null || intent.getData() == null) {
            return;
        }
        Uri uri = intent.getData();
        playUri(uri, displayName(uri), "外部文件", 0);
    }

    private String displayName(Uri uri) {
        Cursor c = null;
        try {
            c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME},
                    null, null, null);
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && !n.isEmpty()) {
                    return n;
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) {
                c.close();
            }
        }
        String p = uri.getLastPathSegment();
        return p == null ? "音频文件" : p;
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == REQ_FILE && result == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
            }
            playUri(uri, displayName(uri), "本地文件", 0);
        }
    }

    private void ensurePermissions() {
        List<String> need = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 33) {
            need.add("android.permission.READ_MEDIA_AUDIO");
            need.add("android.permission.POST_NOTIFICATIONS");
        } else {
            need.add(Manifest.permission.READ_EXTERNAL_STORAGE);
        }
        List<String> todo = new ArrayList<>();
        for (String p : need) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) {
                todo.add(p);
            }
        }
        if (!todo.isEmpty()) {
            requestPermissions(todo.toArray(new String[0]), REQ_PERM);
        }
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] granted) {
        super.onRequestPermissionsResult(request, permissions, granted);
        if (request == REQ_PERM) {
            statusView.setText("权限已处理，可点「扫描曲库」或「选文件」");
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
    }
}
