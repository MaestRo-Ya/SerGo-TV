package com.sergo.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.content.Context;
import android.webkit.*;
import android.widget.*;
import android.text.Editable;
import android.text.TextWatcher;
import org.json.JSONArray;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

public final class MovieActivity extends Activity {
    private static final class Film {
        final String title,year,genre,provider,url,kind,searchKey;
        Film(JSONArray a) {
            title=a.optString(0); year=a.optString(1); genre=a.optString(2);
            provider=a.optString(3); url=a.optString(4); kind=a.optString(5);
            searchKey=MovieCatalog.normalize(title+" "+year+" "+genre+" "+provider);
        }
        String detail(){return provider+"  •  "+kind+(year.isEmpty()?"":"  •  "+year)+(genre.isEmpty()?"":"  •  "+genre);}
    }
    private final ArrayList<Film> all=new ArrayList<>(), visible=new ArrayList<>();
    private int mode=0, selected=0;
    private String term="";
    private TextView count;
    private ListView list;
    private BaseAdapter adapter;
    private WebView web;
    private FrameLayout browserRoot;
    private LinearLayout browserPage;
    private View custom;
    private WebChromeClient.CustomViewCallback callback;
    private String currentUrl="";
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView label(String s,int size){
        TextView t=new TextView(this);t.setText(s);t.setTextColor(Color.WHITE);t.setTextSize(size);return t;
    }
    private Button button(String s,View.OnClickListener click){
        Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setFocusable(true);b.setTextSize(16);b.setOnClickListener(click);return b;
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if(b!=null){term=b.getString("term","");mode=b.getInt("mode");selected=b.getInt("selected");}
        try(InputStream in=getResources().openRawResource(R.raw.movie_catalog)){
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] buf=new byte[4096];int n;
            while((n=in.read(buf))!=-1)bytes.write(buf,0,n);
            JSONArray rows=new JSONArray(new String(bytes.toByteArray(),StandardCharsets.UTF_8));
            for(int i=0;i<rows.length();i++){
                JSONArray row=rows.optJSONArray(i);if(row==null)continue;
                Film f=new Film(row);if(!f.title.isEmpty()&&MovieCatalog.allowed(f.url))all.add(f);
            }
        }catch(Exception e){Toast.makeText(this,"Не удалось прочитать каталог кино",Toast.LENGTH_LONG).show();}
        showCatalogue();
    }
    @Override protected void onSaveInstanceState(Bundle b){
        b.putString("term",term);b.putInt("mode",mode);b.putInt("selected",selected);super.onSaveInstanceState(b);
    }
    private void showCatalogue(){
        closeWeb();
        LinearLayout page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(18),dp(8),dp(18),dp(8));page.setBackgroundColor(0xff111824);
        LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(button("‹ ТВ и радио",v->finish()));
        header.addView(label("   Фильмы и сериалы",24),new LinearLayout.LayoutParams(0,dp(48),1));
        header.addView(button("Онлайн-каталоги",v->providers()));
        page.addView(header);
        LinearLayout filters=new LinearLayout(this);
        EditText q=new EditText(this);q.setSingleLine(true);q.setHint("Название, год, жанр");
        q.setText(term);q.setTextSize(18);q.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(120)});
        filters.addView(q,new LinearLayout.LayoutParams(0,dp(52),2));
        filters.addView(button("Найти",v->{term=q.getText().toString();apply(true);hideKeyboard(q);list.requestFocus();}),new LinearLayout.LayoutParams(0,dp(52),1));
        filters.addView(button("Очистить",v->{q.setText("");term="";apply(true);list.requestFocus();}),new LinearLayout.LayoutParams(0,dp(52),1));
        page.addView(filters);
        LinearLayout kinds=new LinearLayout(this);String[] names={"Все","Фильмы","Сериалы"};
        for(int i=0;i<names.length;i++){
            final int m=i;Button t=button(names[i],v->{mode=m;selected=0;showCatalogue();});
            if(mode==i)t.setTextColor(0xff8dd9ff);
            kinds.addView(t,new LinearLayout.LayoutParams(0,dp(40),1));
        }
        page.addView(kinds);count=label("",14);page.addView(count);
        list=new ListView(this);list.setDividerHeight(dp(2));list.setSelector(new android.graphics.drawable.ColorDrawable(0xff355e83));
        adapter=new BaseAdapter(){
            public int getCount(){return visible.size();}
            public Object getItem(int i){return visible.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View old,ViewGroup p){
                Film f=visible.get(i);
                LinearLayout r=old instanceof LinearLayout?(LinearLayout)old:new LinearLayout(MovieActivity.this);
                r.setOrientation(LinearLayout.VERTICAL);r.setPadding(dp(15),dp(7),dp(10),dp(7));
                r.removeAllViews();TextView t=label(f.title,20);t.setMaxLines(2);r.addView(t);
                TextView d=label(f.detail(),14);d.setTextColor(0xffbad0e5);r.addView(d);return r;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((p,v,i,id)->{
            selected=i;hideKeyboard(q);Film f=visible.get(i);
            openOfficial(f.title, f.url);
        });
        q.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int st,int c,int a){}
            public void onTextChanged(CharSequence s,int st,int b,int c){term=s.toString();apply(true);}
            public void afterTextChanged(Editable e){}
        });
        q.setOnEditorActionListener((t,action,event)->{hideKeyboard(q);list.requestFocus();return true;});
        page.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        page.addView(label("Воспроизведение у правообладателя. Доступность возможна не во всех регионах.",13));
        setContentView(page);apply(false);list.requestFocus();list.setSelection(Math.min(selected,Math.max(0,visible.size()-1)));
    }
    private void hideKeyboard(View v){((InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(v.getWindowToken(),0);}
    private void apply(boolean reset){
        visible.clear();
        String[] tokens=MovieCatalog.normalize(term).split(" ");
        for(Film f:all){
            if(mode==1&&!"Фильм".equals(f.kind)||mode==2&&!"Сериал".equals(f.kind))continue;
            boolean match=true;for(String token:tokens)if(!f.searchKey.contains(token)){match=false;break;}
            if(match)visible.add(f);
        }
        count.setText("Найдено: "+visible.size()+(visible.isEmpty()?"  ·  Попробуй другое название или онлайн-каталоги":""));
        adapter.notifyDataSetChanged();if(reset){selected=0;list.setSelection(0);}
    }
    private void providers(){
        String[] names={"Мосфильм — онлайн-кинотеатр","НТВ — сериалы","Смотрим — сериалы (условия сайта)","Мосфильм на RUTUBE"};
        String[] urls={"https://www.mosfilm.ru/cinema/","https://www.ntv.ru/serial/","https://smotrim.ru/serials","https://rutube.ru/u/mosfilmofficial/videos/"};
        new AlertDialog.Builder(this).setTitle("Официальные онлайн-каталоги")
            .setItems(names,(d,i)->openOfficial(names[i],urls[i])).setNegativeButton("Закрыть",null).show();
    }
    private void external(String url){
        if(!MovieCatalog.allowed(url))return;
        try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}
        catch(Exception e){Toast.makeText(this,"На приставке не найден браузер",Toast.LENGTH_LONG).show();}
    }
    @SuppressWarnings("SetJavaScriptEnabled")
    private void openOfficial(String title,String url){
        if(!MovieCatalog.allowed(url))return;
        closeWeb();currentUrl=url;
        browserRoot=new FrameLayout(this);browserRoot.setBackgroundColor(Color.BLACK);
        browserPage=new LinearLayout(this);browserPage.setOrientation(LinearLayout.VERTICAL);
        LinearLayout toolbar=new LinearLayout(this);toolbar.setGravity(Gravity.CENTER_VERTICAL);toolbar.setBackgroundColor(0xff172637);
        toolbar.addView(button("‹ Каталог",v->showCatalogue()));
        toolbar.addView(label("  "+title,17),new LinearLayout.LayoutParams(0,dp(48),1));
        toolbar.addView(button("Обновить",v->{if(web!=null)web.reload();}));
        toolbar.addView(button("В браузере",v->external(currentUrl)));
        browserPage.addView(toolbar);
        try{ web=new WebView(this); }catch(RuntimeException e){
            Toast.makeText(this,"WebView недоступен: открываю официальный сайт",Toast.LENGTH_LONG).show();showCatalogue();external(url);return;
        }
        WebSettings w=web.getSettings();w.setJavaScriptEnabled(true);w.setDomStorageEnabled(true);
        w.setAllowFileAccess(false);w.setAllowContentAccess(false);
        w.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);w.setMediaPlaybackRequiresUserGesture(true);
        w.setSupportMultipleWindows(false);w.setJavaScriptCanOpenWindowsAutomatically(false);
        if(android.os.Build.VERSION.SDK_INT>=26)w.setSafeBrowsingEnabled(true);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){
                // Do not interfere with the provider's embedded player; block unrelated main-frame redirects.
                if(!r.isForMainFrame())return !"https".equalsIgnoreCase(r.getUrl().getScheme());
                String u=r.getUrl().toString();if(MovieCatalog.allowed(u)){currentUrl=u;return false;}
                Toast.makeText(MovieActivity.this,"Переход за пределы каталога заблокирован",Toast.LENGTH_SHORT).show();return true;
            }
            @Override public void onReceivedError(WebView v,WebResourceRequest r,WebResourceError e){
                if(r.isForMainFrame())Toast.makeText(MovieActivity.this,"Сайт недоступен. Попробуй «В браузере» или другой источник.",Toast.LENGTH_LONG).show();
            }
            @Override public void onPageFinished(WebView v,String u){if(MovieCatalog.allowed(u))currentUrl=u;}
        });
        web.setWebChromeClient(new WebChromeClient(){
            @Override public void onShowCustomView(View v,CustomViewCallback c){
                if(custom!=null){c.onCustomViewHidden();return;}
                custom=v;callback=c;browserPage.setVisibility(View.GONE);
                browserRoot.addView(v,new FrameLayout.LayoutParams(-1,-1));v.requestFocus();
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            }
            @Override public void onHideCustomView(){exitFullScreen();}
        });
        web.setFocusable(true);web.setFocusableInTouchMode(true);
        browserPage.addView(web,new LinearLayout.LayoutParams(-1,0,1));
        browserRoot.addView(browserPage,new FrameLayout.LayoutParams(-1,-1));setContentView(browserRoot);
        web.loadUrl(url);web.requestFocus();
    }
    private void exitFullScreen(){
        if(custom==null)return;
        if(browserRoot!=null)browserRoot.removeView(custom);
        custom=null;if(browserPage!=null)browserPage.setVisibility(View.VISIBLE);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        WebChromeClient.CustomViewCallback c=callback;callback=null;if(c!=null)c.onCustomViewHidden();
    }
    private void closeWeb(){
        exitFullScreen();
        if(web!=null){
            web.stopLoading();web.onPause();
            if(web.getParent() instanceof ViewGroup)((ViewGroup)web.getParent()).removeView(web);
            web.destroy();web=null;
        }
        browserRoot=null;browserPage=null;
    }
    @Override public void onBackPressed(){
        if(custom!=null){exitFullScreen();return;}
        if(web!=null){if(web.canGoBack())web.goBack();else showCatalogue();return;}
        super.onBackPressed();
    }
    @Override protected void onPause(){if(web!=null)web.onPause();super.onPause();}
    @Override protected void onResume(){super.onResume();if(web!=null)web.onResume();}
    @Override protected void onDestroy(){closeWeb();super.onDestroy();}
}
