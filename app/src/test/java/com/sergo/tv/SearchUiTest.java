package com.sergo.tv;
import android.app.Activity;
import android.content.Intent;
import android.content.res.Resources;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ListView;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33, qualifiers="w960dp-h540dp-land")
public class SearchUiTest {
    private <T extends View> T first(View root,Class<T> cls) {
        if(cls.isInstance(root))return cls.cast(root);
        if(root instanceof ViewGroup) {
            ViewGroup g=(ViewGroup)root;
            for(int i=0;i<g.getChildCount();i++){T v=first(g.getChildAt(i),cls);if(v!=null)return v;}
        }
        return null;
    }
    private Button button(View root,String label) {
        if(root instanceof Button&&((Button)root).getText().toString().equals(label))return (Button)root;
        if(root instanceof ViewGroup){ViewGroup g=(ViewGroup)root;
            for(int i=0;i<g.getChildCount();i++){Button v=button(g.getChildAt(i),label);if(v!=null)return v;}}
        return null;
    }
    private View content(Activity a){return a.findViewById(android.R.id.content);}
    private void click(Activity a,String label) {
        Button b=button(content(a),label);assertNotNull(label,b);assertTrue(b.performClick());
    }
    @Test public void colorIsNotADrawableResource() {
        MovieActivity a=Robolectric.buildActivity(MovieActivity.class).setup().get();
        ListView list=first(content(a),ListView.class);assertNotNull(list);
        assertTrue(list.getSelector() instanceof ColorDrawable);
        try{list.setSelector(0xff355e83);fail("Raw ARGB int must not resolve as drawable");}
        catch(Resources.NotFoundException expected){}
    }
    @Test public void channelSearchOpensFiltersAndResets() {
        MainActivity a=Robolectric.buildActivity(MainActivity.class).setup().get();
        GridView grid=first(content(a),GridView.class);assertNotNull(grid);
        int original=grid.getAdapter().getCount();assertTrue(original>30);
        click(a,"Поиск");
        EditText e=first(content(a),EditText.class);assertNotNull(e);e.setText("НТВ");
        click(a,"Найти");
        int found=first(content(a),GridView.class).getAdapter().getCount();assertTrue(found>0 && found<original);
        click(a,"Изменить поиск");click(a,"Сбросить");
        assertEquals(original,first(content(a),GridView.class).getAdapter().getCount());
        click(a,"▶ Кино и сериалы");
        Intent i=shadowOf(a).getNextStartedActivity();assertNotNull(i);assertEquals(MovieActivity.class.getName(),i.getComponent().getClassName());
    }
    @Test public void movieSearchOpensFiltersAndResets() {
        MovieActivity a=Robolectric.buildActivity(MovieActivity.class).setup().get();
        ListView list=first(content(a),ListView.class);assertNotNull(list);assertEquals(1034,list.getAdapter().getCount());
        EditText e=first(content(a),EditText.class);assertNotNull(e);
        e.setText("Бриллиантовая рука");click(a,"Найти");assertEquals(1,list.getAdapter().getCount());
        click(a,"Очистить");assertEquals(1034,list.getAdapter().getCount());
        click(a,"Сериалы");list=first(content(a),ListView.class);assertEquals(398,list.getAdapter().getCount());
        first(content(a),EditText.class).setText("пёс");click(a,"Найти");assertTrue(list.getAdapter().getCount()>0);
        click(a,"Все");assertTrue(first(content(a),ListView.class).getAdapter().getCount()>0);
    }
}
