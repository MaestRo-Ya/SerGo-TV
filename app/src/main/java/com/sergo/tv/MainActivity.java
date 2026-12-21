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
        final String name, url, type, mark;
        final int tone, accent;
        Channel(String name, String url, String type, String mark, int tone, int accent) {
            this.name = name; this.url = url; this.type = type;
            this.mark = mark; this.tone = tone; this.accent = accent;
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
    private void add(String name, String url, String mark, int tone, int accent) {
        String mime = type(url);
        if (mime != null) channels.add(new Channel(name, url, mime, mark, tone, accent));
    }
    private void icon(TextView view, Channel ch) {
        view.setCompoundDrawables(new ChannelBadge(ch.mark, ch.tone, ch.accent, dp(58), dp(36)), null, null, null);
        view.setCompoundDrawablePadding(dp(12));
        view.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
    }
    private void loadChannels() {
        channels.clear();
        // Public direct feeds. The local badges do not depend on the streams.
        add("МИР", "https://hls-mirtv.cdnvideo.ru/mirtv-parampublish/mirtv_2500/playlist.m3u8", "МИР", 0xff135b53, 0xff8decac);
        add("МИР 24", "https://hls-mirtv.cdnvideo.ru/mirtv-parampublish/mir24_2500/playlist.m3u8", "М24", 0xff19496d, 0xff80d8f7);
        add("РБК", "https://online-video.rbc.ru/online2/rbctv.m3u8", "РБК", 0xff166044, 0xffa6edb8);
        add("ТВ Центр", "https://tvc-hls.cdnvideo.ru/tvc-res/smil:vd9221.smil/playlist.m3u8", "ТВЦ", 0xff283f81, 0xffa9bdff);
        add("С1 Сургут", "https://sitv.ru/hls/stv.m3u8", "С1", 0xff742c65, 0xffffc3ed);
        add("Самара ГИС", "https://tv.samaragis.ru/new/new/tracks-v1a1/mono.m3u8", "ГИС", 0xff146071, 0xffa4ebff);
        add("Союз", "https://hls-tvsoyuz.cdnvideo.ru/tvsoyuz/soyuz/playlist.m3u8", "СОЮЗ", 0xff614c26, 0xfffcd27a);
        add("Толк (Барнаул)", "https://live-tolknews.cdnvideo.ru/tolknews/stream/playlist.m3u8", "ТОЛК", 0xff773510, 0xffffc698);
        add("Телеканал 86", "https://sitv.ru/hls/s86.m3u8", "86", 0xff623987, 0xffdfb8ff);
        add("Тамыр", "https://bstonline.mediacdn.ru/cdn/tamyr/playlist.m3u8", "ТМР", 0xff764451, 0xffffcde6);
        add("Хузур ТВ", "https://hls-mycdn08724960135.cdnvideo.ru/mycdn08724960135/stream1/playlist.m3u8", "ХЗР", 0xff20663e, 0xffa6efbc);
        add("Россия 1", "https://live.smotrim.ru/vgtrk/0/russia1-hd/index.m3u8", "Р1", 0xff284f99, 0xfffcc0b9);
        add("Россия 24", "https://live.smotrim.ru/vgtrk/0/russia24-hd/index.m3u8", "Р24", 0xff114d8a, 0xfffcc0b9);
        add("Культура", "https://stream.smotrim.ru/hls2/russia_k/playlist_4.m3u8", "К", 0xff80304b, 0xffffcae4);
        add("360", "https://cdn-evacoder-tv.facecast.io/evacoder_hls_hi/CkxfR1xNUAJwTgtXTBZTAJli/index.m3u8", "360", 0xff12615f, 0xff9bf2e2);
        add("Енисей", "https://hls-eniseytv.cdnvideo.ru/eniseytv/stream1/playlist.m3u8", "ЕН", 0xff237159, 0xffadf1c8);
        add("НТВ", "https://cdn-dvr.ntv.ru/ntv0_hd/index.m3u8", "НТВ", 0xff116347, 0xffb7f0ac);
        add("СТС", "https://cdn.ntv.ru/vitrina14/index.m3u8", "СТС", 0xff624908, 0xffffdd6b);
        add("ТНТ", "https://cdn.ntv.ru/vitrina17/index.m3u8", "ТНТ", 0xff4d2474, 0xffeed0ff);
        add("ТВ-3", "https://cdn.ntv.ru/vitrina16/index.m3u8", "ТВ-3", 0xff254a89, 0xffa2d6ff);
        add("Мой поток", preferences.getString("custom_url", ""), "▶", 0xff334c68, 0xffabdaff);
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
            icon(b, channels.get(i));
            b.setSingleLine(true);
            b.setEllipsize(android.text.TextUtils.TruncateAt.END);
            list.addView(b, new LinearLayout.LayoutParams(-1,dp(56)));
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
        Channel ch = channels.get(current);
        TextView channelTitle = text(ch.name, 24);
        icon(channelTitle, ch);
        overlay.addView(channelTitle);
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
