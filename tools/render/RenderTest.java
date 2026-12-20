package app.motioncues;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;
import android.view.MotionEvent;
import java.io.*;
import java.time.Duration;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import android.os.SystemClock;
import android.widget.FrameLayout;
import android.widget.TextView;
import app.motioncues.engine.DotsOverlayView;
import app.motioncues.engine.MotionEngine;
import kotlin.Unit;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application=android.app.Application.class, sdk=35, qualifiers="ru-w360dp-h800dp-normal-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class RenderTest {
    static void settle() {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));
    }

    static void capture(View v, String name) throws Exception {

        int w = v.getWidth(), h = v.getHeight();
        assertTrue(w > 0 && h > 0);
        Bitmap b = Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        File f = new File("build/ui-audit",name+".png");
        f.getParentFile().mkdirs();
        try(var out=new FileOutputStream(f)) {
            assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,out));
        }

    }

    @Test public void screens() throws Exception {

        app.motioncues.settings.SettingsRepository.INSTANCE.init(org.robolectric.RuntimeEnvironment.getApplication());
        try(var ctrl=Robolectric.buildActivity(MainActivity.class).setup()) {
            var decor = ctrl.get().getWindow().getDecorView();
            settle();
            capture(decor,"welcome");
            app.motioncues.settings.SettingsRepository.INSTANCE.update(s -> new app.motioncues.settings.DotSettings(
                s.getStrength(),s.getCustom(),s.getInvert(),false,s.getModules(),s.getLab(),s.getStyle(),false,true));
            settle();
            capture(decor,"home");
            // Tap the overlay permission action on the 360 dp layout.
            long timeMs = SystemClock.uptimeMillis();
            for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
                var tap = MotionEvent.obtain(timeMs, timeMs, action, decor.getWidth()/2f, 208f, 0);
                decor.dispatchTouchEvent(tap);
                tap.recycle();
            }
            settle();
            capture(decor,"permissions");
            var activity = ctrl.get();
            var layout = new FrameLayout(activity);
            var page = new TextView(activity);
            page.setPadding(60,120,60,100);
            page.setTextSize(18f);
            page.setLineSpacing(6f,1.1f);
            page.setText(("Поезд медленно набирал скорость. За стеклом тянулись поля и редкие рощи. " +
                "Вдали показалась река. Дорога повернула налево и пошла вдоль берега. ").repeat(10));
            page.setTextColor(0xff252728);
            page.setBackgroundColor(0xfffaf8f3);
            layout.addView(page);
            activity.setContentView(layout);
            var overlay = new DotsOverlayView(activity, () -> Unit.INSTANCE, a -> Unit.INSTANCE);
            overlay.setAlpha(.75f);
            layout.addView(overlay);
            var p = MotionEngine.INSTANCE.getProcessor();
            p.reset();
            settle();
            // Drive the Android view on a virtual 100 Hz clock. Keep the newest
            // sample current even if the host looper jumps while rendering resources.
            var choreographer = android.view.Choreographer.getInstance();
            long frame = System.nanoTime();
            long now = SystemClock.elapsedRealtimeNanos();
            long step = 10_000_000L;
            for (int i=0; i<180; i++) {
                long t=now-(179-i)*step;
                p.onGyro(0f,0f,0f,t);
                p.onAccel(i>=100 ? -2f : 0f,0f,9.81f,t);
                if(i==99) capture(layout,"rest");
                choreographer.removeFrameCallback(overlay);
                overlay.doFrame(frame + i*step);
            }
            assertTrue("lat="+p.getLat(), p.getLat() < -1f);
            assertTrue("rightward velocity="+p.getDotXdp(), p.getDotXdp() > 10);
            capture(layout,"turn");
            page.setTextColor(0xffe3e3e3);
            page.setBackgroundColor(0xff101215);
            capture(layout,"night");
            for (var style : new app.motioncues.settings.OverlayStyle[]{
                    app.motioncues.settings.OverlayStyle.HORIZON, app.motioncues.settings.OverlayStyle.MARKING}) {
                app.motioncues.settings.SettingsRepository.INSTANCE.update(s -> new app.motioncues.settings.DotSettings(
                    s.getStrength(),s.getCustom(),false,false,s.getModules(),s.getLab(),style,false,true));
                for(int k=0; k<20; k++) {
                    choreographer.removeFrameCallback(overlay);
                    frame+=step;
                    overlay.doFrame(frame+180*step);
                }
                capture(layout,style.name());
            }
            overlay.setScreenOn(false);
            layout.removeView(overlay);
        }
    }
}
