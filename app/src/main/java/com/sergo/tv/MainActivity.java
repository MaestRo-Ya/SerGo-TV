package com.sergo.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.MimeTypes;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;
import java.util.ArrayList;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final class Channel {
        final String name, url, type;
        Channel(String name, String url, String type) {
            this.name = name; this.url = url; this.type = type;
        }
    }

    private final ArrayList<Channel> channels = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ExoPlayer player;
    private PlayerView video;
    private FrameLayout root;
    private LinearLayout overlay;
    private SharedPreferences preferences;
    private int current;
    private boolean watching;
    private boolean rendered;
    private Button retryButton;
    private final Runnable startupDeadline = () -> {
        if (watching && !rendered && player != null) failure(
                "Видео не загрузилось за 25 секунд. Повтори или выбери другой канал.");
    };
    private final Runnable hideTitle = () -> { if (overlay != null) overlay.setVisibility(View.GONE); };

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        preferences = getSharedPreferences("tv", MODE_PRIVATE);
        loadChannels();
        current = Math.min(Math.max(preferences.getInt("last_channel", 0), 0), channels.size() - 1);
        showChannels();
    }
    private static String type(String link) {
        Uri uri = Uri.parse(link);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null ||
                uri.getUserInfo() != null || uri.getFragment() != null) return null;
        String path = uri.getPath();
        if (path == null) return null;
        path = path.toLowerCase(Locale.ROOT);
        if (path.endsWith(".m3u8")) return MimeTypes.APPLICATION_M3U8;
        if (path.endsWith(".mpd")) return MimeTypes.APPLICATION_MPD;
        return null;
    }
    private void add(String name, String url) {
        String mime = type(url);
        if (mime != null) channels.add(new Channel(name, url, mime));
    }
    private void loadChannels() {
        channels.clear();
        // Official broadcaster domains or CDNs used by the broadcasters.
        add("МИР", "https://hls-mirtv.cdnvideo.ru/mirtv-parampublish/mirtv_2500/playlist.m3u8");
        add("МИР 24", "https://hls-mirtv.cdnvideo.ru/mirtv-parampublish/mir24_2500/playlist.m3u8");
        add("РБК", "https://online-video.rbc.ru/online2/rbctv.m3u8");
        add("ТВ Центр", "https://tvc-hls.cdnvideo.ru/tvc-res/smil:vd9221.smil/playlist.m3u8");
        add("С1 Сургут", "https://sitv.ru/hls/stv.m3u8");
        add("Самара ГИС", "https://tv.samaragis.ru/new/new/tracks-v1a1/mono.m3u8");
        add("Союз", "https://hls-tvsoyuz.cdnvideo.ru/tvsoyuz/soyuz/playlist.m3u8");
        add("Мой поток", preferences.getString("custom_url", ""));
    }
    private int dp(int n) { return Math.round(getResources().getDisplayMetrics().density * n); }
    private TextView text(String label, int size) {
        TextView t = new TextView(this);
        t.setText(label); t.setTextSize(size); t.setTextColor(Color.WHITE);
        return t;
    }
    private Button button(String title, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(title); b.setAllCaps(false); b.setTextSize(18); b.setFocusable(true);
        b.setOnClickListener(click);
        return b;
    }
    private void fullscreen(boolean full) {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController w = getWindow().getInsetsController();
            if (w != null) {
                w.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                if (full) w.hide(WindowInsets.Type.systemBars()); else w.show(WindowInsets.Type.systemBars());
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(full ?
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY : 0);
        }
    }
    private void showChannels() {
        watching = false; release(); fullscreen(false);
        retryButton = null; overlay = null;
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(28),dp(14),dp(28),dp(14));
        page.setBackgroundColor(0xff121a25);
        page.addView(text("SerGo TV · Прямые эфиры", 26));
        page.addView(text("Выбери канал и нажми OK. В эфире ↑ / ↓ меняют канал, Назад открывает список.", 15));
        ScrollView scroll = new ScrollView(this);
        page.addView(scroll, new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL); scroll.addView(list);
        Button selected = null;
        for (int i=0; i<channels.size(); i++) {
            final int index = i;
            Button b = button(channels.get(i).name, v -> open(index));
            b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            list.addView(b, new LinearLayout.LayoutParams(-1,dp(48)));
            if (i == current) selected = b;
        }
        list.addView(button("Свой адрес HLS / DASH", v -> editStream()));
        setContentView(page);
        if (selected != null) selected.requestFocus();
    }
    private void editStream() {
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setHint("https://.../live.m3u8");
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT |
                android.text.InputType.TYPE_TEXT_VARIATION_URI);
        input.setText(preferences.getString("custom_url", ""));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Прямой HTTPS-поток").setView(input)
                .setNegativeButton("Отмена", null).setPositiveButton("Смотреть", null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String url = input.getText().toString().trim();
            if (type(url) == null) { input.setError("Нужна прямая ссылка HTTPS на .m3u8 или .mpd"); return; }
            preferences.edit().putString("custom_url", url).apply();
            loadChannels(); dialog.dismiss(); open(channels.size()-1);
        }));
        dialog.show();
    }
    private void open(int index) {
        release();
        current = index; watching = true; rendered = false; retryButton = null;
        preferences.edit().putInt("last_channel", current).apply();
        root = new FrameLayout(this); root.setBackgroundColor(Color.BLACK);
        video = new PlayerView(this);
        video.setUseController(false); video.setFocusable(false);
        root.addView(video, new FrameLayout.LayoutParams(-1,-1));
        overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setPadding(dp(20),dp(14),dp(20),dp(14)); overlay.setBackgroundColor(0xe6121a25);
        root.addView(overlay, new FrameLayout.LayoutParams(-1,-2,Gravity.TOP));
        setContentView(root); fullscreen(true);
        showOverlay("Подключаюсь к эфиру…");
        Channel ch = channels.get(index);
        ExoPlayer instance = new ExoPlayer.Builder(this).build();
        player = instance;
        instance.setTrackSelectionParameters(instance.getTrackSelectionParameters().buildUpon()
                .setMaxVideoSize(1280,720).build());
        video.setPlayer(instance);
        instance.addListener(new Player.Listener() {
            @Override public void onRenderedFirstFrame() {
                if (player != instance || rendered) return;
                rendered = true;
                handler.removeCallbacks(startupDeadline);
                showOverlay("↑ / ↓ канал    OK / Назад список");
                handler.removeCallbacks(hideTitle);
                handler.postDelayed(hideTitle, 2300);
            }
            @Override public void onPlayerError(PlaybackException error) {
                if (player != instance) return;
                String desc = "Эфир недоступен. Повтори или выбери другой канал.";
                Throwable cause = error.getCause();
                if (cause instanceof androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
                    int code = ((androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) cause).responseCode;
                    if (code == 403 || code == 451) desc = "Источник ограничивает доступ к эфиру.";
                } else if (error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                           error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED) {
                    desc = "Приставка не воспроизводит формат этого эфира.";
                }
                failure(desc);
            }
        });
        instance.setMediaItem(new MediaItem.Builder().setUri(ch.url).setMimeType(ch.type).build());
        handler.postDelayed(startupDeadline, 25000);
        instance.prepare();
        instance.play();
    }
    private void showOverlay(String message) {
        overlay.removeAllViews();
        overlay.addView(text(channels.get(current).name, 24));
        overlay.addView(text(message, 17));
        overlay.setVisibility(View.VISIBLE);
    }
    private void failure(String message) {
        if (!watching || player == null) return;
        releasePlayer();
        showOverlay(message);
        retryButton = button("Повторить", v -> open(current));
        overlay.addView(retryButton);
        overlay.addView(button("Список каналов", v -> showChannels()));
        retryButton.requestFocus();
    }
    private void releasePlayer() {
        handler.removeCallbacks(startupDeadline); handler.removeCallbacks(hideTitle);
        ExoPlayer old = player;
        player = null;
        if (video != null) video.setPlayer(null);
        if (old != null) old.release();
    }
    private void release() { releasePlayer(); video = null; }
    private void shift(int step) { open((current + step + channels.size()) % channels.size()); }
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (watching && event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            switch (event.getKeyCode()) {
                case KeyEvent.KEYCODE_CHANNEL_UP: shift(1); return true;
                case KeyEvent.KEYCODE_CHANNEL_DOWN: shift(-1); return true;
                case KeyEvent.KEYCODE_DPAD_UP: if (retryButton == null) { shift(-1); return true; } break;
                case KeyEvent.KEYCODE_DPAD_DOWN: if (retryButton == null) { shift(1); return true; } break;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER: if (retryButton == null) { showChannels(); return true; } break;
                default: break;
            }
        }
        return super.dispatchKeyEvent(event);
    }
    @Override public void onBackPressed() { if (watching) showChannels(); else super.onBackPressed(); }
    @Override protected void onStop() {
        if (watching) showChannels();
        super.onStop();
    }
    @Override protected void onDestroy() { release(); super.onDestroy(); }
}
