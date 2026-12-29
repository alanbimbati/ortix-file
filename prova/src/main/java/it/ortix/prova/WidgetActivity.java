package it.ortix.prova;

import android.app.Activity;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.os.Bundle;
import android.util.Log;
import android.util.SizeF;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.util.List;

/**
 * Una schermata iniziale in miniatura per provare i widget di Ortix File in due misure.
 * Prima serve: adb shell appwidget grantbind --package it.ortix.prova --user 0
 */
public class WidgetActivity extends Activity {
    private AppWidgetHost host;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        host = new AppWidgetHost(this, 1);
        host.deleteHost();
        AppWidgetManager manager = AppWidgetManager.getInstance(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(24, 330, 24, 24);
        for (String name : new String[]{"WidgetStato", "WidgetPreferiti", "WidgetScansione"}) {
            add(manager, page, name, 340, 130);
            add(manager, page, name, 180, 64);
        }
        setContentView(page);
    }

    private void add(AppWidgetManager manager, LinearLayout page, String name, int width, int height) {
        int id = host.allocateAppWidgetId();
        ComponentName provider = new ComponentName("it.ortix.file", "it.ortix.file.widget." + name);
        Bundle options = new Bundle();
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, width);
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, width);
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, height);
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, height);
        boolean bound = manager.bindAppWidgetIdIfAllowed(id, provider, options);
        Log.i("ProvaCentro", "widget " + name + " " + width + "x" + height + " legato=" + bound);
        if (!bound) return;
        AppWidgetHostView view = host.createView(this, id, manager.getAppWidgetInfo(id));
        view.updateAppWidgetSize(options, List.of(new SizeF(width, height)));
        float density = getResources().getDisplayMetrics().density;
        FrameLayout.LayoutParams size = new FrameLayout.LayoutParams((int) (width * density), (int) (height * density));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(size.width, size.height);
        params.bottomMargin = 20;
        page.addView(view, params);
    }

    @Override
    protected void onStart() {
        super.onStart();
        host.startListening();
    }

    @Override
    protected void onStop() {
        host.stopListening();
        super.onStop();
    }
}
