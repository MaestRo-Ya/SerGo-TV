package com.sergo.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.Intent;
import android.content.ActivityNotFoundException;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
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
import android.widget.GridView;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.Toast;
import android.view.ViewGroup;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.io.File;
import java.io.Reader;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.LinkedHashMap;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;
import android.widget.TextView;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.MimeTypes;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;
import java.util.ArrayList;
import java.util.Locale;
import java.util.HashSet;
import java.util.Set;

public final class MainActivity extends Activity {
    private static final class Channel {
        final String name, url, type, standard, mark, savedKey;
        final int tone, accent, icon;
        final long playlistId;
        final boolean external, radio;
        Channel(String name, String url, String type, String standard, String mark,
                int tone, int accent, int icon, boolean external, boolean radio) {
            this(name,url,type,standard,mark,tone,accent,icon,external,radio,0);
        }
        Channel(String name, String url, String type, String standard, String mark,
                int tone, int accent, int icon, boolean external, boolean radio, long playlistId) {
            this.playlistId=playlistId;
            this.name = name; this.url = url; this.type = type; this.standard = standard;
            this.mark = mark; this.tone = tone; this.accent = accent;
            this.icon = icon; this.external = external; this.radio = radio;
            this.savedKey=TvExperience.channelKey(name,external,radio);
        }
        boolean playable() { return playlistId!=0 || !url.isEmpty(); }
    }

    private final ArrayList<Channel> channels = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private static final int IMPORT_FILE = 29;
    private boolean importing;
    private static final int ART_W = 176, ART_H = 100, ART_COLS = 5;
    private final Bitmap[] art = new Bitmap[39];
    private static final int ON_AIR=0, PLAYLIST=1, NO_STREAM=2, RADIO=3, FAVORITES=4;
    private final android.util.LruCache<String,Bitmap> marks=new android.util.LruCache<>(96);
    private String filter="";
    private boolean searchOpen;
    private JSONObject catalog;
    // Imports belong to the committed playlist database, never to manual preferences.
    private final Map<String,String> importedSources=new LinkedHashMap<>();
    private static final String EXTRA_KEY="playlist-channels-v1";
    private int tab = ON_AIR;
    private ExoPlayer player;
    private PlayerView video;
    private FrameLayout root;
    private LinearLayout overlay;
    private SharedPreferences preferences;
    private int current;
    private boolean watching;
    private boolean rendered;
    private Button retryButton;
    private Set<String> favorites=new HashSet<>();
    private static final String FAVORITES_KEY="favorites-v2", LAST_KEY="last-successful-v2",
        QUALITY_KEY="quality-mode-v2";
    private static final String[] QUALITY_LABELS={"Авто (до 1080p)", "Экономия (до 480p)", "Без ограничения"};
    private TvExperience.Sources sources;
    private final Runnable startupDeadline = () -> {
        if (watching && !rendered && player != null) advanceOrFail(
                "Эфир не ответил вовремя. Проверь сеть или выбери другой канал.");
    };
    private final Runnable hideTitle = () -> { if (overlay != null) overlay.setVisibility(View.GONE); };

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        preferences = getSharedPreferences("tv", MODE_PRIVATE);
        favorites=new HashSet<>(preferences.getStringSet(FAVORITES_KEY,new HashSet<String>()));
        loadArtwork();
        loadChannels();
        int previous=lastIndex();
        if (previous>=0) {
            current=previous;
            tab=naturalTab(channels.get(previous));
        }
        showChannels();
    }
    static String type(String link) {
        if (!ProviderPlaylist.isHttps(link)) return null;
        String path = Uri.parse(link).getPath();
        if (path == null) return null;
        path = path.toLowerCase(Locale.ROOT);
        if (path.endsWith(".m3u8")) return MimeTypes.APPLICATION_M3U8;
        if (path.endsWith(".mpd")) return MimeTypes.APPLICATION_MPD;
        // Extensionless and .ts streams are detected by Media3's progressive extractor.
        return null;
    }
    private static String overrideKey(String name) { return "source:" + name; }
    private boolean configurable(Channel ch) {
        return !ch.radio && !ch.external && !"Мой поток".equals(ch.name);
    }
    private void add(String name, String url, String mark, int tone, int accent) {
        String active = TvExperience.effectiveSource(preferences.getString(overrideKey(name),""),
            importedSources.get(name),url);
        int icon = channels.size() < 34 ? channels.size() : -1;
        if (ProviderPlaylist.isHttps(active) || url.isEmpty() && ProviderPlaylist.channel(name) != null)
            channels.add(new Channel(name,active,type(active),url,mark,tone,accent,icon,false,false));
    }
    private File playlistFile() { return new File(getFilesDir(),"playlist.sqlite"); }
    private SQLiteDatabase openPlaylist() {
        return SQLiteDatabase.openDatabase(playlistFile().getPath(),null,SQLiteDatabase.OPEN_READONLY);
    }
    private String sourceFor(Channel ch) {
        if (ch.playlistId==0) return ch.url;
        try (SQLiteDatabase db=openPlaylist();
             Cursor c=db.rawQuery("SELECT url FROM channels WHERE id=?",
                    new String[]{Long.toString(ch.playlistId)})) {
            return c.moveToFirst()?c.getString(0):"";
        } catch (android.database.SQLException e) { return ""; }
    }
    private void loadImportedSources() {
        importedSources.clear();
        if (!playlistFile().isFile()) return;
        try (SQLiteDatabase db=openPlaylist();
             Cursor c=db.rawQuery("SELECT name,url FROM known_sources",null)) {
            while (c.moveToNext()) importedSources.put(c.getString(0),c.getString(1));
        } catch (android.database.SQLException ignored) {
            // Pre-2.1 playlists have no known_sources table. Preserve legacy source:
            // settings because their origin cannot safely be inferred.
            importedSources.clear();
        }
    }
    private void addImported() {
        if (playlistFile().isFile()) {
            try (SQLiteDatabase db=openPlaylist();
                 Cursor c=db.rawQuery("SELECT id,name FROM channels ORDER BY id",null)) {
                while (c.moveToNext())
                    channels.add(new Channel(c.getString(1),"",null,"","▶",
                        0xff334c68,0xffabdaff,-1,true,false,c.getLong(0)));
            } catch (android.database.SQLException ignored) { }
            return;
        }
        try {
            JSONArray a = new JSONArray(preferences.getString(EXTRA_KEY,"[]"));
            for (int i=0; i<a.length() && i<5000; i++) {
                JSONArray row = a.optJSONArray(i);
                if (row == null) continue;
                String name=row.optString(0), url=row.optString(1);
                if (!name.isEmpty() && ProviderPlaylist.isHttps(url))
                    channels.add(new Channel(name,url,type(url),"","▶",0xff334c68,0xffabdaff,-1,true,false));
            }
        } catch (JSONException ignored) { }
    }
    private boolean onTab(Channel c, int t) {
        if (t == FAVORITES) return c.playable() && favorites.contains(c.savedKey);
        if (t == RADIO) return c.radio;
        if (c.radio) return false;
        if (t == NO_STREAM) return !c.playable();
        if (t == PLAYLIST) return c.external;
        return c.playable() && !c.external;
    }
    private int tabCount(int t) {
        int count=0;
        final HashSet<String> seen=t==FAVORITES?new HashSet<>():null;
        for (Channel c : channels)
            if (onTab(c,t) && (seen==null || seen.add(c.savedKey))) count++;
        return count;
    }
    private int naturalTab(Channel c) { return c.radio?RADIO:c.external?PLAYLIST:ON_AIR; }
    private int lastIndex() {
        String key=preferences.getString(LAST_KEY,"");
        if (!key.isEmpty()) {
            for (int i=0;i<channels.size();i++)
                if (channels.get(i).playable() && key.equals(channels.get(i).savedKey)) return i;
            return -1;
        }
        // Continue from the old app only if the old index is valid and playable.
        int legacy=preferences.getInt("last_channel",-1);
        return legacy>=0 && legacy<channels.size() && channels.get(legacy).playable()?legacy:-1;
    }
    private void resumeChannel() {
        int ix=lastIndex();
        if (ix>=0) { tab=naturalTab(channels.get(ix)); filter=""; open(ix); }
    }
    private void chooseTab(int next) { tab=next; filter=""; searchOpen=false; showChannels(); }
    private void toggleFavorite(int index) {
        Channel c=channels.get(index);
        if (favorites.remove(c.savedKey)) Toast.makeText(this,"Убрано из избранного",Toast.LENGTH_SHORT).show();
        else { favorites.add(c.savedKey); Toast.makeText(this,"Добавлено в избранное",Toast.LENGTH_SHORT).show(); }
        preferences.edit().putStringSet(FAVORITES_KEY,new HashSet<>(favorites)).apply();
        current=index; showChannels();
    }
    private boolean channelActions(int index) {
        Channel c=channels.get(index);
        if (!c.playable()) {
            if (configurable(c)) { editChannel(index); return true; }
            return false;
        }
        String star=favorites.contains(c.savedKey)?"Убрать из избранного":"Добавить в избранное";
        String[] items=configurable(c)?new String[]{star,"Изменить ссылку канала"}:new String[]{star};
        new AlertDialog.Builder(this).setTitle(c.name).setItems(items,(d,i)-> {
            if(i==0) toggleFavorite(index); else editChannel(index);
        }).setNegativeButton("Закрыть",null).show();
        return true;
    }
    private void settings() {
        String[] actions={"Качество видео","Ссылки каналов","Свой поток","Очистить импорт M3U"};
        new AlertDialog.Builder(this).setTitle("Настройки").setItems(actions,(d,i)-> {
            switch(i) {
                case 0: qualityMenu(); break;
                case 1: sourceMenu(); break;
                case 2: editStream(); break;
                case 3: if(tabCount(PLAYLIST)>0) clearImported();
                    else Toast.makeText(this,"Импортированный список пуст",Toast.LENGTH_SHORT).show(); break;
            }
        }).setNegativeButton("Закрыть",null).show();
    }
    private void qualityMenu() {
        int currentMode=preferences.getInt(QUALITY_KEY,TvExperience.NORMAL);
        new AlertDialog.Builder(this).setTitle("Качество видео")
            .setSingleChoiceItems(QUALITY_LABELS,currentMode,(d,which)-> {
                preferences.edit().putInt(QUALITY_KEY,which).apply();
                d.dismiss(); Toast.makeText(this,"Качество: "+QUALITY_LABELS[which],Toast.LENGTH_SHORT).show();
            }).setNegativeButton("Отмена",null).show();
    }
    private void loadArtwork() {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inScaled = false;
        Bitmap sprite = BitmapFactory.decodeResource(getResources(), R.drawable.channel_art, opts);
        if (sprite == null || sprite.getWidth() < ART_W * ART_COLS ||
                sprite.getHeight() < ART_H * ((art.length + ART_COLS - 1) / ART_COLS)) return;
        for (int i = 0; i < art.length; i++)
            art[i] = Bitmap.createBitmap(sprite, (i % ART_COLS) * ART_W,
                    (i / ART_COLS) * ART_H, ART_W, ART_H);
    }
    private void icon(TextView view, Channel ch) {
        view.setCompoundDrawables(new ChannelBadge(ch.mark, ch.tone, ch.accent, dp(58), dp(36)), null, null, null);
        view.setCompoundDrawablePadding(dp(12));
        view.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
    }
    private void loadChannels() {
        channels.clear();
        loadImportedSources();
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
        add("viju TV1000", "", "1000", 0xff124d64, 0xff97e0ff);
        add("viju TV1000 action", "", "ACTION", 0xff762e31, 0xffffb8b8);
        add("viju TV1000 русское", "", "РУС", 0xff164f71, 0xff9deaff);
        add("viju TV1000 новелла", "", "НОВ", 0xff4d2a78, 0xffdec4ff);
        add("viju TV1000 romantica", "", "ROM", 0xff762d59, 0xffffbfe3);
        add("РЕН ТВ", "https://cdn.ntv.ru/vitrina9/index.m3u8", "РЕН", 0xff844323, 0xffffcd8c);
        add("Матч ТВ", "https://cdn.ntv.ru/vitrina4/index.m3u8", "МАТЧ", 0xff735128, 0xffffe999);
        add("Пятый канал", "https://cdn.ntv.ru/vitrina8/index.m3u8", "5", 0xff6d233b, 0xffffbccd);
        add("Карусель", "https://cdn.ntv.ru/vitrina20/index.m3u8", "К", 0xff3c527c, 0xffbfdcff);
        add("ОТР", "https://cdn.ntv.ru/vitrina19/index.m3u8", "ОТР", 0xff124e72, 0xffa4deff);
        add("Домашний", "https://cdn.ntv.ru/vitrina1/index.m3u8", "Д", 0xff743657, 0xffffc6db);
        add("Пятница", "https://cdn.ntv.ru/vitrina7/index.m3u8", "ПТ", 0xff416e35, 0xffcdf3ac);
        add("Звезда", "https://tvchannelstream1.tvzvezda.ru/cdn/tvzvezda/playlist.m3u8", "ЗВ", 0xff802f3d, 0xffffd0dd);
        add("Муз-ТВ", "https://cdn.ntv.ru/vitrina5/index.m3u8", "МУЗ", 0xff633779, 0xffeec5ff);
        add("Мой поток", preferences.getString("custom_url", ""), "▶", 0xff334c68, 0xffabdaff);
        addCatalogue();
        addImported();
    }
    private JSONObject catalogue() {
        if (catalog != null) return catalog;
        try (InputStream in = getResources().openRawResource(R.raw.catalogue_data)) {
            byte[] b=new byte[4096];
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            int n;
            while ((n=in.read(b))!=-1) out.write(b,0,n);
            catalog=new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8));
        } catch (Exception e) { catalog=new JSONObject(); }
        return catalog;
    }
    private void addCatalogue() {
        JSONArray tv=catalogue().optJSONArray("television"), rs=catalogue().optJSONArray("radio");
        if (tv!=null) for (int i=0;i<tv.length();i++) {
            JSONArray r=tv.optJSONArray(i);
            if (r==null) continue;
            String name=r.optString(0), standard=r.optString(1);
            if (name.isEmpty()) continue;
            String url=TvExperience.effectiveSource(preferences.getString(overrideKey(name),""),
                importedSources.get(name),standard);
            channels.add(new Channel(name,url,type(url),standard,r.optString(2,"TV"),
                    0xff264662,0xff6dc8f5,r.optInt(4,-1),false,false));
        }
        if (rs!=null) for (int i=0;i<rs.length();i++) {
            JSONArray r=rs.optJSONArray(i);
            if (r==null) continue;
            String name=r.optString(0), url=r.optString(1), f=r.optString(2);
            if (name.isEmpty() || !ProviderPlaylist.isHttps(url)) continue;
            String mime="hls".equals(f)?MimeTypes.APPLICATION_M3U8:
                    "aac".equals(f)?MimeTypes.AUDIO_AAC:MimeTypes.AUDIO_MPEG;
            channels.add(new Channel(name,url,mime,url,r.optString(3,"FM"),
                    0xff274569,0xff8deaff,-1,false,true));
        }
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
        // PhoneWindow may not have created DecorView yet during onCreate.
        // Initialize it before asking for the insets controller.
        View decor=getWindow().getDecorView();
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController w = decor.getWindowInsetsController();
            if (w != null) {
                w.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                if (full) w.hide(WindowInsets.Type.systemBars()); else w.show(WindowInsets.Type.systemBars());
                return;
            }
        }
        decor.setSystemUiVisibility(full ?
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY : 0);
    }
    private void showChannels() {
        watching = false; release(); fullscreen(false);
        retryButton = null; overlay = null;
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(22), dp(10), dp(22), dp(6));
        page.setBackgroundColor(0xff111824);
        LinearLayout header=new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(text("SerGo TV 2.1.1",25),new LinearLayout.LayoutParams(0,dp(44),1));
        if(lastIndex()>=0) {
            Button last=button("▶ Последний канал",v->resumeChannel());
            last.setTextSize(15);
            header.addView(last,new LinearLayout.LayoutParams(-2,dp(44)));
        }
        Button cinema=button("▶ Кино и сериалы",v->startActivity(new Intent(this,MovieActivity.class)));
        cinema.setTextSize(15);header.addView(cinema,new LinearLayout.LayoutParams(-2,dp(44)));
        page.addView(header);
        LinearLayout tabs=new LinearLayout(this);
        String[] tabNames={"Эфир","★ Избранное","Antenna / M3U","Радио","Без потока"};
        int[] tabsInOrder={ON_AIR,FAVORITES,PLAYLIST,RADIO,NO_STREAM};
        for(int i=0;i<tabNames.length;i++) {
            final int pick=tabsInOrder[i];
            Button t=button(tabNames[i]+"  "+tabCount(pick),v->chooseTab(pick));
            t.setTextSize(13);
            if (pick==tab) t.setTextColor(0xff88d8ff);
            tabs.addView(t,new LinearLayout.LayoutParams(0,dp(42),1));
        }
        page.addView(tabs);
        String message=tab==RADIO ? "Российские радиостанции   •   OK слушать" : tab==PLAYLIST ? "Каналы из твоего M3U. Для добавления нажми «Импорт M3U»." :
            tab==NO_STREAM ? "Выбери канал и укажи прямую ссылку провайдера." :
            tab==FAVORITES && tabCount(FAVORITES)==0 ? "Избранное пусто. В «Эфире» или «Радио» удерживай OK на нужной плитке." :
            "OK открыть   •   Удерживай OK для избранного и настроек канала";
        TextView hint = text(filter.isEmpty()?message:message+"   •   Поиск: "+filter, 14);
        hint.setTextColor(0xffbecee3);
        page.addView(hint);
        EditText searchField=null;
        if(searchOpen) {
            LinearLayout searchRow=new LinearLayout(this);
            EditText input=new EditText(this);
            input.setSingleLine(true);
            input.setTextSize(18);
            input.setHint("Название канала");
            input.setText(filter);
            input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(80)});
            input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
            searchRow.addView(input,new LinearLayout.LayoutParams(0,dp(48),2));
            searchRow.addView(button("Найти",v->applyChannelSearch(input)),new LinearLayout.LayoutParams(0,dp(48),1));
            searchRow.addView(button("Сбросить",v->{hideSearchKeyboard(input);filter="";searchOpen=false;showChannels();}),
                    new LinearLayout.LayoutParams(0,dp(48),1));
            input.setOnEditorActionListener((v,action,event)->{
                if(action==android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH ||
                  (event!=null && event.getKeyCode()==KeyEvent.KEYCODE_ENTER && event.getAction()==KeyEvent.ACTION_UP)){
                    applyChannelSearch(input);return true;
                }
                return false;
            });
            page.addView(searchRow);
            searchField=input;
        }
        GridView grid = new GridView(this);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(dp(106));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setHorizontalSpacing(dp(8));
        grid.setVerticalSpacing(dp(8));
        grid.setPadding(dp(3), dp(7), dp(3), dp(6));
        grid.setClipToPadding(false);
        grid.setDrawSelectorOnTop(true);
        StateListDrawable selector = new StateListDrawable();
        selector.addState(new int[]{android.R.attr.state_pressed}, shape(0x22a6defa, 0xffffffff, 3));
        selector.addState(new int[]{android.R.attr.state_focused}, shape(0x00ffffff, 0xff8dd9ff, 3));
        selector.addState(new int[]{android.R.attr.state_selected}, shape(0x00ffffff, 0xff8dd9ff, 3));
        selector.addState(new int[]{}, shape(0x00000000, 0x00000000, 0));
        grid.setSelector(selector);
        final ArrayList<Integer> indices = new ArrayList<>();
        final String term=ProviderPlaylist.key(filter);
        final HashSet<String> seen=tab==FAVORITES?new HashSet<>():null;
        for (int i=0;i<channels.size();i++) {
            Channel c=channels.get(i);
            if (onTab(c,tab) && (term.isEmpty() || ProviderPlaylist.key(c.name).contains(term))
                    && (seen==null || seen.add(c.savedKey))) indices.add(i);
        }
        grid.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return indices.size(); }
            @Override public Channel getItem(int index) { return channels.get(indices.get(index)); }
            @Override public long getItemId(int index) { return index; }
            @Override public View getView(int index, View recycled, ViewGroup parent) {
                Tile tile = recycled instanceof Tile ? (Tile) recycled : new Tile();
                tile.bind(index, getItem(index)); return tile;
            }
        });
        grid.setOnItemClickListener((p,v,i,id) -> {
            int index=indices.get(i);
            Channel ch = channels.get(index);
            if (!ch.playable()) editChannel(index); else open(index);
        });
        grid.setOnItemLongClickListener((p,v,i,id) -> channelActions(indices.get(i)));
        page.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout tools = new LinearLayout(this);
        Button importButton=button("Импорт M3U", v -> importProvider());
        tools.addView(importButton,new LinearLayout.LayoutParams(0,dp(48),1));
        tools.addView(button(filter.isEmpty()?"Поиск":"Изменить поиск",v->findChannel()),
            new LinearLayout.LayoutParams(0,dp(48),1));
        tools.addView(button("Настройки",v->settings()),new LinearLayout.LayoutParams(0,dp(48),1));
        page.addView(tools);
        setContentView(page);
        if (searchField!=null) { searchField.requestFocus(); searchField.setSelection(searchField.length()); }
        else if (indices.isEmpty()) importButton.requestFocus();
        else {
            grid.requestFocus();
            grid.setSelection(Math.max(0,indices.indexOf(current)));
        }
    }
    private GradientDrawable shape(int color, int stroke, int width) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color); d.setCornerRadius(dp(8));
        if (width > 0) d.setStroke(dp(width), stroke);
        return d;
    }
    private final class Tile extends LinearLayout {
        private final ImageView logo;
        private final TextView caption, info;
        Tile() {
            super(MainActivity.this);
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER);
            setPadding(dp(7), dp(7), dp(7), dp(6));
            setBackground(shape(0xff1c2a3a,0xff364863,1));
            setLayoutParams(new android.widget.AbsListView.LayoutParams(-1,-2));
            logo = new ImageView(MainActivity.this);
            logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            addView(logo, new LayoutParams(-1,0,1));
            caption = text("", 13);
            caption.setGravity(Gravity.CENTER);
            caption.setMaxLines(2);
            caption.setEllipsize(android.text.TextUtils.TruncateAt.END);
            addView(caption, new LayoutParams(-1,-2));
            info = text("Нужен поток", 11);
            info.setTextColor(0xffffd287);
            info.setGravity(Gravity.CENTER);
            addView(info, new LayoutParams(-1,-2));
        }
        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = View.MeasureSpec.getSize(widthSpec);
            super.onMeasure(widthSpec, View.MeasureSpec.makeMeasureSpec(Math.max(width,dp(84)), View.MeasureSpec.EXACTLY));
        }
        void bind(int index, Channel ch) {
            Bitmap image = ch.icon >= 0 ? art[ch.icon] : null;
            if (image != null) logo.setImageBitmap(image);
            else {
                ChannelBadge badge = new ChannelBadge(ch.mark,ch.tone,ch.accent,dp(80),dp(50));
                // Draw fallback onto a fixed-size bitmap so ImageView can fit it consistently.
                String key=ch.mark+":"+ch.tone+":"+ch.accent;
                Bitmap mb=marks.get(key);
                if (mb==null) {
                    mb=Bitmap.createBitmap(dp(80),dp(50),Bitmap.Config.ARGB_8888);
                    badge.draw(new android.graphics.Canvas(mb));
                    marks.put(key,mb);
                }
                logo.setImageBitmap(mb);
            }
            boolean missing = !ch.playable();
            info.setVisibility(missing ? VISIBLE : GONE);
            caption.setText((favorites.contains(ch.savedKey)?"★ ":"")+ch.name);
            setContentDescription(ch.name + (missing ? ", нужна ссылка провайдера" : ""));
        }
    }
    private void findChannel() {
        searchOpen=true;
        showChannels();
    }
    private void hideSearchKeyboard(View field) {
        android.view.inputmethod.InputMethodManager ime=(android.view.inputmethod.InputMethodManager)
                getSystemService(INPUT_METHOD_SERVICE);
        if(ime!=null)ime.hideSoftInputFromWindow(field.getWindowToken(),0);
    }
    private void applyChannelSearch(EditText field) {
        filter=field.getText().toString().trim();
        hideSearchKeyboard(field);searchOpen=false;
        showChannels();
    }
    private void sourceMenu() {
        ArrayList<Channel> choices = new ArrayList<>();
        for (Channel c : channels) if (configurable(c)) choices.add(c);
        String[] names = new String[choices.size()];
        for (int i = 0; i < names.length; i++) names[i] = choices.get(i).name;
        new AlertDialog.Builder(this).setTitle("Ссылки провайдера")
                .setItems(names, (d,w) -> editChannel(channels.indexOf(choices.get(w))))
                .setNegativeButton("Закрыть", null).show();
    }
    private void editChannel(int index) {
        Channel ch = channels.get(index);
        if (!configurable(ch)) return;
        EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setHint("https://…/live.m3u8");
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        field.setText(preferences.getString(overrideKey(ch.name), ""));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(ch.name)
                .setMessage("Ручная ссылка имеет приоритет. Если её убрать, останется источник из текущего M3U или встроенный эфир.")
                .setView(field)
                .setNegativeButton("Отмена", null)
                .setNeutralButton("Удалить ручную ссылку",
                    (d,w) -> {
                        preferences.edit().remove(overrideKey(ch.name)).apply();
                        current = index; loadChannels(); showChannels();
                    })
                .setPositiveButton("Сохранить", null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String url = field.getText().toString().trim();
            if (!ProviderPlaylist.isHttps(url)) {
                field.setError("Нужен прямой HTTPS-адрес видео"); return;
            }
            preferences.edit().putString(overrideKey(ch.name),url).apply();
            current = index; loadChannels();
            if (channels.get(index).playable()) tab = ON_AIR;
            dialog.dismiss(); showChannels();
        }));
        dialog.show();
    }
    private void importProvider() {
        if (importing) return;
        new AlertDialog.Builder(this).setTitle("Импорт M3U")
            .setItems(new String[]{"Выбрать файл M3U", "Вставить HTTPS-ссылку на плейлист"}, (d, w) -> {
                if (w == 0) pickPlaylistFile(); else enterPlaylistUrl();
            }).setNegativeButton("Отмена",null).show();
    }
    private void pickPlaylistFile() {
        for (String action : new String[]{Intent.ACTION_OPEN_DOCUMENT, Intent.ACTION_GET_CONTENT}) {
            try {
                Intent i = new Intent(action);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                startActivityForResult(i, IMPORT_FILE); return;
            } catch (ActivityNotFoundException ignored) { }
        }
        new AlertDialog.Builder(this).setTitle("Нет приложения для выбора файлов")
            .setMessage("На этой приставке можно вставить HTTPS-ссылку на плейлист вместо выбора файла.")
            .setNegativeButton("Закрыть",null)
            .setPositiveButton("Вставить ссылку",(d,w)->enterPlaylistUrl()).show();
    }
    private void enterPlaylistUrl() {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("https://…");
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT |
            android.text.InputType.TYPE_TEXT_VARIATION_URI | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Ссылка на плейлист M3U")
            .setMessage("Вставь ссылку на M3U из личного кабинета, не адрес страницы с каналами.")
            .setView(input).setNegativeButton("Отмена",null).setPositiveButton("Загрузить",null).create();
        d.setOnShowListener(ignored -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String link=input.getText().toString().trim();
            if (!ProviderPlaylist.isHttps(link)) { input.setError("Нужна полная HTTPS-ссылка"); return; }
            d.dismiss(); readPlaylist(null,link);
        })); d.show();
    }
    private static ProviderPlaylist.Result parsePlaylist(File output, InputStream in,
            Map<String,String> builtins) throws IOException {
        try (SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(output,null);
             Reader reader=PlaylistInput.open(in)) {
            db.execSQL("CREATE TABLE channels (id INTEGER PRIMARY KEY, name TEXT NOT NULL, " +
                "url TEXT NOT NULL, UNIQUE(name,url))");
            db.beginTransaction();
            try (SQLiteStatement ins=db.compileStatement(
                "INSERT OR IGNORE INTO channels(name,url) VALUES(?,?)")) {
                ProviderPlaylist.Result result=ProviderPlaylist.read(reader,builtins,(name,url)->{
                    ins.bindString(1,name); ins.bindString(2,url);
                    return ins.executeInsert()!=-1;
                });
                db.execSQL("CREATE TABLE known_sources (name TEXT PRIMARY KEY, url TEXT NOT NULL)");
                try (SQLiteStatement known=db.compileStatement(
                    "INSERT INTO known_sources(name,url) VALUES(?,?)")) {
                    for (Map.Entry<String,String> entry:result.known.entrySet()) {
                        known.bindString(1,entry.getKey());
                        known.bindString(2,entry.getValue());
                        known.executeInsert();
                    }
                }
                db.setTransactionSuccessful(); return result;
            } finally { db.endTransaction(); }
        }
    }
    private static final class PlaylistError extends IOException {
        PlaylistError(String hint) { super(hint); }
    }
    private static ProviderPlaylist.Result downloadM3u(String link, File output,
            Map<String,String> builtins) throws IOException {
        for (int i=0;i<5;i++) {
            if (!ProviderPlaylist.isHttps(link)) throw new PlaylistError("Сервис перенаправляет на адрес без HTTPS.");
            URL url=new URL(link);
            HttpURLConnection c=(HttpURLConnection)url.openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(10000); c.setReadTimeout(15000);
            try {
                int status=c.getResponseCode();
                if (status==301 || status==302 || status==303 || status==307 || status==308) {
                    String next=c.getHeaderField("Location");
                    if (next==null) break;
                    link=new URL(url,next).toExternalForm(); continue;
                }
                if (status==401||status==403)
                    throw new PlaylistError("Сервис отклонил ссылку ("+status+"). Возьми свежую ссылку на M3U в личном кабинете.");
                if (status!=200) throw new PlaylistError("Сервис не отдал плейлист (код "+status+").");
                try (InputStream in=c.getInputStream()) { return parsePlaylist(output,in,builtins); }
            } finally { c.disconnect(); }
        }
        throw new PlaylistError("Слишком много перенаправлений. Проверь ссылку на M3U.");
    }
    private void clearImported() {
        if (importing) { Toast.makeText(this,"Дождись окончания импорта",Toast.LENGTH_SHORT).show(); return; }
        new AlertDialog.Builder(this).setTitle("Очистить вкладку Antenna / M3U?")
                .setMessage("Встроенные каналы и настроенные вручную ссылки останутся.")
                .setNegativeButton("Отмена",null).setPositiveButton("Очистить",(d,w)->{
                    File saved=playlistFile();
                    if (saved.exists() && !saved.delete()) { importMessage("Не удалось удалить сохранённый список."); return; }
                    preferences.edit().remove(EXTRA_KEY).apply();current=0;
                    loadChannels();showChannels();
                }).show();
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request,result,data);
        if (request != IMPORT_FILE || result != RESULT_OK || data == null || data.getData() == null) return;
        readPlaylist(data.getData(),null);
    }
    private void importMessage(String message) {
        new AlertDialog.Builder(this).setTitle("Импорт M3U").setMessage(message)
            .setPositiveButton("Понятно",null).show();
    }
    private void readPlaylist(Uri file, String link) {
        if (importing) return;
        importing=true;
        Toast.makeText(this,"Читаю плейлист…",Toast.LENGTH_SHORT).show();
        Map<String,String> builtins=new LinkedHashMap<>();
        for (Channel c : channels) if (configurable(c))
            builtins.putIfAbsent(ProviderPlaylist.key(c.name),c.name);
        new Thread(() -> {
            File stage=null;
            try {
                stage=File.createTempFile("m3u-stage-",".sqlite",getFilesDir());
                final File pending=stage;
                ProviderPlaylist.Result sources;
                if (link!=null) sources=downloadM3u(link,stage,builtins);
                else try (InputStream in=getContentResolver().openInputStream(file)) {
                    sources=parsePlaylist(stage,in,builtins);
                }
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) { pending.delete(); return; }
                    if (sources.entries==0) {
                        importing=false; pending.delete();
                        String reason=sources.hls?"Это поток одного канала, а не список. Вставь его в «Свой поток».":
                            sources.html?"Вместо M3U получена веб-страница. Скачай файл M3U в личном кабинете или скопируй именно ссылку на плейлист.":
                            sources.http>0?"Найдено HTTP-ссылок: "+sources.http+". Для импорта нужны HTTPS-ссылки. Уточни у провайдера, есть ли HTTPS-версия плейлиста.":
                            "Не найдено каналов с прямыми HTTPS-ссылками. Проверь, что выбран файл M3U со списком каналов.";
                        importMessage(reason); return;
                    }
                    String summary="Каналов во вкладке Antenna / M3U: "+sources.entries+
                        "\nИз них совпадений с каталогом: "+sources.known.size()+
                        (sources.http+sources.skipped>0?"\nПропущено неподходящих ссылок: "+(sources.http+sources.skipped):"")+
                        (sources.capped>0?"\nПоказаны первые 50 000 каналов.":"")+
                        "\nНовый список заменит предыдущий импорт.";
                    AlertDialog confirm=new AlertDialog.Builder(this).setTitle("Импорт каналов")
                            .setMessage(summary)
                            .setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(d,w) -> {
                                try { android.system.Os.rename(pending.getPath(),playlistFile().getPath()); }
                                catch (android.system.ErrnoException e) {
                                    importMessage("Не удалось сохранить новый плейлист. Старый список не изменён.");
                                    return;
                                }
                                // The staged database already has its associated channel matches.
                                preferences.edit().remove(EXTRA_KEY).apply();
                                loadChannels(); current=0; tab=PLAYLIST; filter=""; showChannels();
                            }).create();
                    confirm.setOnDismissListener(d->{ pending.delete(); importing=false; });
                    confirm.show();
                });
            } catch (Exception e) {
                if (stage!=null) stage.delete();
                String hint=e instanceof PlaylistError?e.getMessage():
                    e instanceof android.database.sqlite.SQLiteFullException?
                    "Не хватает свободного места. Освободи память приставки и повтори импорт.":
                    link!=null?"Не удалось скачать плейлист. Проверь интернет или попробуй импортировать скачанный файл.":
                    "Не удалось прочитать файл. Скачай его заново и выбери файл M3U.";
                runOnUiThread(() -> {
                    importing=false;
                    if (!isFinishing() && !isDestroyed()) importMessage(hint);
                });
            }
        }, "sergo-m3u-import").start();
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
            if (!ProviderPlaylist.isHttps(url)) { input.setError("Нужен прямой HTTPS-адрес видео"); return; }
            preferences.edit().putString("custom_url", url).apply();
            loadChannels(); dialog.dismiss();
            for (int i=0;i<channels.size();i++) if ("Мой поток".equals(channels.get(i).name) && !channels.get(i).external) { open(i); break; }
        }));
        dialog.show();
    }
    private TvExperience.Sources sourcesFor(Channel ch) {
        TvExperience.Sources list=new TvExperience.Sources();
        list.add(sourceFor(ch));
        if (configurable(ch)) list.add(importedSources.get(ch.name));
        list.add(ch.standard);
        if (ch.external && !ch.radio) {
            // Alternatives must be the same named station in the user's saved M3U.
            for (Channel item:channels) {
                if (list.count()>=TvExperience.MAX_SOURCES) break;
                if (item!=ch && item.external && item.playable() && item.savedKey.equals(ch.savedKey))
                    list.add(sourceFor(item));
            }
        }
        return list;
    }
    private void open(int index) {
        release();
        current=index; watching=true; rendered=false; retryButton=null;
        root=new FrameLayout(this); root.setBackgroundColor(Color.BLACK);
        video=new PlayerView(this); video.setUseController(false); video.setFocusable(false);
        root.addView(video,new FrameLayout.LayoutParams(-1,-1));
        overlay=new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setPadding(dp(20),dp(14),dp(20),dp(14)); overlay.setBackgroundColor(0xe6121a25);
        root.addView(overlay,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP));
        setContentView(root); fullscreen(true);
        sources=sourcesFor(channels.get(current));
        startSource();
    }
    private void startSource() {
        Channel ch=channels.get(current);
        String resolved=sources.current();
        rendered=false; retryButton=null;
        if (resolved.isEmpty()) { failure("Не удалось прочитать ссылку канала."); return; }
        showOverlay(sources.number()==1?"Подключаюсь к эфиру…":
            "Переключаюсь на запасной источник "+sources.number()+" из "+sources.count()+"…");
        ExoPlayer instance=new ExoPlayer.Builder(this).build();
        player=instance;
        instance.setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT,true);
        int[] max=TvExperience.quality(preferences.getInt(QUALITY_KEY,TvExperience.NORMAL));
        instance.setTrackSelectionParameters(instance.getTrackSelectionParameters().buildUpon()
            .setMaxVideoSize(max[0],max[1]).build());
        video.setPlayer(instance);
        instance.addListener(new Player.Listener() {
            @Override public void onPlaybackStateChanged(int state) {
                if (player!=instance) return;
                if (ch.radio && state==Player.STATE_READY && !rendered) ready(ch);
                if (state==Player.STATE_ENDED) advanceOrFail("Трансляция завершилась.");
            }
            @Override public void onRenderedFirstFrame() {
                if (player==instance && !rendered && !ch.radio) ready(ch);
            }
            @Override public void onVideoSizeChanged(androidx.media3.common.VideoSize size) {
                if (player==instance && rendered && !ch.radio && overlay!=null && overlay.isShown())
                    showOverlay(playingInfo());
            }
            @Override public void onPlayerError(PlaybackException error) {
                if (player!=instance) return;
                String reason="Не удалось открыть поток. Проверь ссылку или выбери другой канал.";
                Throwable cause=error.getCause();
                if (cause instanceof androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
                    reason=TvExperience.httpError(
                        ((androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)cause).responseCode);
                } else if (error.errorCode==PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                           error.errorCode==PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT) {
                    reason="Источник недоступен по сети. Проверь подключение к интернету.";
                } else if (error.errorCode==PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                           error.errorCode==PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED) {
                    reason="Приставка не воспроизводит формат этого эфира.";
                }
                advanceOrFail(reason);
            }
        });
        String mime=resolved.equals(ch.url)?ch.type:type(resolved);
        instance.setMediaItem(new MediaItem.Builder().setUri(resolved).setMimeType(mime).build());
        handler.postDelayed(startupDeadline,sources.count()>1?12500:25000);
        instance.prepare(); instance.play();
    }
    private String playingInfo() {
        Channel c=channels.get(current);
        if (c.radio) return "Радио в эфире  •  ↑/↓ станции  •  OK список";
        String detail="";
        if (player!=null) {
            androidx.media3.common.VideoSize s=player.getVideoSize();
            detail=TvExperience.resolution(s.width,s.height);
        }
        if (sources!=null && sources.count()>1)
            detail+=(detail.isEmpty()?"":"  •  ")+"Источник "+sources.number()+"/"+sources.count();
        return (detail.isEmpty()?"":detail+"  •  ")+"↑/↓ канал  •  → инфо  •  OK список";
    }
    private void ready(Channel ch) {
        rendered=true;
        handler.removeCallbacks(startupDeadline);
        preferences.edit().putString(LAST_KEY,ch.savedKey).putInt("last_channel",current).apply();
        showPlayingInfo();
    }
    private void showPlayingInfo() {
        showOverlay(playingInfo());
        handler.removeCallbacks(hideTitle);
        if (!channels.get(current).radio) handler.postDelayed(hideTitle,4200);
    }
    private void advanceOrFail(String reason) {
        if (!watching) return;
        releasePlayer();
        if (sources!=null && sources.advance()) {
            // A posted player change cannot outlive this screen or supersede a manual channel switch.
            TvExperience.Sources attempt=sources;
            handler.post(()->{ if(watching && sources==attempt) startSource(); });
        } else failure(reason+(sources!=null && sources.count()>1?
            " Проверено источников: "+sources.count()+".":""));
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
        if (!watching) return;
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
    private void release() { releasePlayer(); video = null; sources=null; }
    private void shift(int step) {
        int size = channels.size(), next = current;
        for (int i = 0; i < size; i++) {
            next = (next + step + size) % size;
            if (next!=current && channels.get(next).playable() && onTab(channels.get(next),tab)
                    && (tab!=FAVORITES || !channels.get(next).savedKey.equals(channels.get(current).savedKey))) {
                open(next); return;
            }
        }
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (watching && event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            switch (event.getKeyCode()) {
                case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                    if (player != null) { if (player.getPlayWhenReady()) player.pause(); else player.play(); return true; }
                    break;
                case KeyEvent.KEYCODE_CHANNEL_UP: shift(1); return true;
                case KeyEvent.KEYCODE_CHANNEL_DOWN: shift(-1); return true;
                case KeyEvent.KEYCODE_DPAD_UP: if (retryButton == null) { shift(-1); return true; } break;
                case KeyEvent.KEYCODE_DPAD_DOWN: if (retryButton == null) { shift(1); return true; } break;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                case KeyEvent.KEYCODE_INFO:
                    if (retryButton==null && rendered) { showPlayingInfo(); return true; } break;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER: if (retryButton == null) { showChannels(); return true; } break;
                default: break;
            }
        }
        return super.dispatchKeyEvent(event);
    }
    @Override public void onBackPressed() { if(watching)showChannels(); else if(searchOpen){searchOpen=false;showChannels();} else if(!filter.isEmpty()){filter="";showChannels();} else super.onBackPressed(); }
    @Override protected void onStop() {
        if (watching) showChannels();
        super.onStop();
    }
    @Override protected void onDestroy() { release(); super.onDestroy(); }
}
