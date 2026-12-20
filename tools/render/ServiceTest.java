package app.motioncues;

import android.app.Application;
import android.app.Service;
import android.content.Intent;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import app.motioncues.engine.MotionControl;
import app.motioncues.engine.MotionEngine;
import app.motioncues.engine.MotionService;
import app.motioncues.engine.OverlayController;
import app.motioncues.settings.SettingsRepository;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application=Application.class, sdk=35)
public class ServiceTest {
    Application app;
    ShadowSensorManager sensors;
    MotionEngine engine = MotionEngine.INSTANCE;

    @Before public void setup() {
        app = RuntimeEnvironment.getApplication();
        SettingsRepository.INSTANCE.init(app);
        sensors = Shadows.shadowOf(app.getSystemService(SensorManager.class));
    }

    @After public void clean() {
        engine.stop();
        OverlayController.INSTANCE.hide();
    }

    @Test public void fallbackAndNoSensors() {
        sensors.addSensor(ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER));
        assertFalse(engine.start(app));
        assertTrue(sensors.getListeners().isEmpty());
        sensors.addSensor(ShadowSensor.newInstance(Sensor.TYPE_GRAVITY));
        sensors.addSensor(ShadowSensor.newInstance(Sensor.TYPE_LINEAR_ACCELERATION));
        assertTrue(engine.start(app));
        assertFalse(engine.getProcessor().getTuning().getOwnGravity());
    }

    private void screen(boolean on) throws Exception {
        engine.setScreenOn(on);
        var latch = new CountDownLatch(1);
        engine.getExecutor().execute(latch::countDown);
        assertTrue(latch.await(3,TimeUnit.SECONDS));
        assertEquals(on, !sensors.getListeners().isEmpty());
    }

    @Test public void pauseResumeAndStop() throws Exception {
        sensors.addSensor(ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER));
        sensors.addSensor(ShadowSensor.newInstance(Sensor.TYPE_GYROSCOPE));
        assertTrue(engine.start(app));
        assertTrue(engine.getProcessor().getTuning().getOwnGravity());
        screen(false);
        screen(true);
        engine.stop();
        assertTrue(sensors.getListeners().isEmpty());
        assertFalse(engine.isRunning());
    }

    @Test public void staleActionAndPermissionLossDoNotRestartTrip() {
        ShadowSettings.setCanDrawOverlays(false);
        var controller=Robolectric.buildService(MotionService.class).create();
        try {
            var service=controller.get();
            assertEquals(Service.START_NOT_STICKY, service.onStartCommand(
                new Intent().setAction(MotionService.ACTION_REFRESH), 0, 1));
            assertEquals(Service.START_NOT_STICKY, service.onStartCommand(null,0,2));
            assertFalse(engine.isRunning());
            assertFalse(OverlayController.INSTANCE.isShown());
        } finally { controller.destroy(); }
    }

    @Test public void exitBeforeOverlayVisibilityCancelsAutoStart() {
        ShadowSettings.setCanDrawOverlays(true);
        MotionControl.INSTANCE.start(app,"test",true,null);
        assertTrue(MotionControl.INSTANCE.getStarting());
        MotionControl.INSTANCE.cancelPendingAuto(app);
        assertFalse(OverlayController.INSTANCE.isShown());
        assertFalse(MotionControl.INSTANCE.getStarting());
        assertNull(Shadows.shadowOf(app).getNextStartedService());
    }
}
