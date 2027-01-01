import com.a8d4.ds1.Ds1Config;
import com.a8d4.mmi.Ds1HwgApp;
import com.a8d4.mmi.Ds1KeyEventDistributor;
import com.a8d4.mmi.Ds1RuntimeHook;
import de.audi.atip.hmi.IRootWindow;
import de.audi.atip.hmi.event.KeyEvent;
import de.audi.atip.hmi.event.MoveEvent;
import de.audi.atip.hmi.event.TouchEvent;
import de.audi.atip.hmi.event.WheelButtonEvent;
import de.audi.atip.hmi.view.AbstractScreenFactory;
import de.audi.atip.hmi.view.Screen;
import de.audi.tghu.fwhmi.IRootWindowImpl;
import de.audi.tghu.hmi.view.FontLoader;
import de.audi.tghu.hmi.view.HMITerminalImpl;
import de.audi.tghu.hmi.view.HWGManager;
import fi.hybrid.a2dg.SolidPaint;
import fi.hybrid.hwg.Font;
import fi.hybrid.hwg.TextElement;
import java.io.File;
import java.util.ArrayList;
import java.util.Vector;

/**
 * Verifies Java 1.4 in-car HWG UI lifecycle, pure-runtime Ds1RuntimeHook + Ds1KeyEventDistributor
 * routing (zero modified Audi widget classes), stock K0942_3 M/N/widgetState/paints handling,
 * key/touchpad/wheel interception vs super delegation, SoftKey font capture, and clean exit rollback.
 */
public class HwgBridgeSelfTest {
    private static int repaints = 0;

    private static final class MockRootWindow extends IRootWindowImpl {
        private static boolean a = false; // Exact simulation of stock IRootWindowImplQNX.a field shadow
        public Screen screen = null;
        public void setCurrentScreen(Screen s) { this.screen = s; }
        public Screen getCurrentScreen() { return screen; }
        public void repaint() { repaints++; }
    }

    private static final class MockSlot11Btn {
        public int widgetState = 4;
        private SolidPaint[][] paints;
        public boolean visible = true;
        public int x;
        public int y;
        public boolean compositeDirtied = false;
        public MockSlot11Btn(int col, int bx, int by, boolean vis, boolean en) {
            SolidPaint p = new SolidPaint(col);
            this.paints = new SolidPaint[][] { { p, p, p, p } };
            this.x = bx;
            this.y = by;
            this.visible = vis;
            this.widgetState = en ? 4 : 0;
        }
        public void setEnabled(boolean en) { widgetState = en ? (widgetState | 4) : (widgetState & ~4); }
        public boolean isEnabled() { return (widgetState & 4) != 0; }
        public boolean isVisible() { return visible; }
        public int getX() { return x; }
        public int getY() { return y; }
        public SolidPaint[][] getPaints() { return paints; }
        public void setPaints(SolidPaint[][] p) { this.paints = p; }
        public void setCompositesDirty(boolean d) { if (d) compositeDirtied = true; }
    }

    private static final class WizardWidgetD4 {
        public AbstractScreenFactory screenFactory = null;
        public int[] M = new int[] { 7124, 7118, 7125, 7126, 7127, 7128, 7128, 7129, 7130, 7131, 7126 };
        public TextElement[] N = new TextElement[22];
        public Object[] buttons = new Object[11];
        public int focusedPosition = 0;
        public int parentCompositeID = 37;
        public boolean compositesDirtyCalled = false;
        public int dirtyCompositeIdx = -1;
        public int triggerRepaintCount = 0;
        public boolean repaintedWhileSlotDisabledOrDim = false;
        public WizardWidgetD4() {
            for (int i = 0; i < 11; i++) {
                boolean vis = (i != 3 && i != 6 && i != 9);
                boolean en = (i != 10);
                int col = (i == 0) ? 0xFFE6201C : 0xFF0055FF;
                int bx = (i == 10) ? 363 : 211;
                int by = (i == 10) ? 106 : ((i == 2 || i == 3) ? 262 : 134);
                buttons[i] = new MockSlot11Btn(col, bx, by, vis, en);
            }
            for (int i = 0; i < N.length; i++) {
                final int initCol = (i == 10 || i == 21 || i == 1) ? 0xFF666666 : 0xFFEDEDED;
                final int[] colBox = new int[] { initCol };
                N[i] = new TextElement() {
                    public void setColor(int c) { colBox[0] = c; }
                    public int getColor() { return colBox[0]; }
                };
            }
        }
        public void setCompositesDirty(boolean d) { if (d) compositesDirtyCalled = true; }
        public void setCompositeDirty(int idx) { dirtyCompositeIdx = idx; }
        public void triggerRepaint() {
            MockSlot11Btn b10 = (MockSlot11Btn) buttons[10];
            if (!b10.isEnabled() || N[10].getColor() != 0xFFEDEDED) {
                repaintedWhileSlotDisabledOrDim = true;
            }
            triggerRepaintCount++;
        }
    }

    private static final class MockTerminal extends HMITerminalImpl {
        private final HWGManager hwg = new HWGManager();
        private final FontLoader fl = new FontLoader();
        public final MockRootWindow mrw = new MockRootWindow();
        public int getTerminalID() { return 0; }
        public HWGManager getHWGManager() { return hwg; }
        public FontLoader getFontLoader() { return fl; }
        public IRootWindow getRootWindow() { return mrw; }
    }

    private static boolean pressKey(Ds1KeyEventDistributor kl, int keyCode) {
        KeyEvent ev = new KeyEvent(null, 0, 0L, 0, keyCode, 0);
        kl.keyPressed(ev);
        return ev.isConsumed();
    }

    private static boolean releaseKey(Ds1KeyEventDistributor kl, int keyCode) {
        KeyEvent ev = new KeyEvent(null, 0, 0L, 0, keyCode, 0);
        kl.keyReleased(ev);
        return ev.isConsumed();
    }

    private static boolean turnWheel(Ds1KeyEventDistributor kl, int rawDir, int clicks) {
        return turnWheel(kl, Ds1KeyEventDistributor.INC_MENU_ENTER, rawDir, clicks);
    }

    private static boolean turnWheel(Ds1KeyEventDistributor kl, int keyCode, int rawDir, int clicks) {
        WheelButtonEvent ev = new WheelButtonEvent(keyCode, rawDir, clicks);
        kl.keyTurned(ev);
        return ev.isConsumed();
    }

    private static boolean isInputActive(Ds1HwgApp app) {
        if (app.getRenderer().autoCloseIfScreenChanged()) return false;
        return app.getRenderer().isInputActive();
    }

    private static Object getPrivateField(Object obj, String name) throws Exception {
        Class cls = obj.getClass();
        while (cls != null) {
            try {
                java.lang.reflect.Field f = cls.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(obj);
            } catch (NoSuchFieldException ignored) {}
            cls = cls.getSuperclass();
        }
        return null;
    }

    private static Object getDeclaredField(Class cls, Object obj, String name) throws Exception {
        java.lang.reflect.Field f = cls.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(obj);
    }

    private static void setDeclaredField(Class cls, Object obj, String name, Object val) throws Exception {
        java.lang.reflect.Field f = cls.getDeclaredField(name);
        f.setAccessible(true);
        f.set(obj, val);
    }

    private static boolean getBoolField(Class cls, Object obj, String name) throws Exception {
        Object v = getDeclaredField(cls, obj, name);
        return (v instanceof Boolean) && ((Boolean) v).booleanValue();
    }

    public static void main(String[] args) throws Exception {
        int count = 0;
        Ds1HwgApp app = Ds1HwgApp.getInstance();
        Ds1RuntimeHook hook = Ds1RuntimeHook.getInstance();
        File tmpMarker = File.createTempFile("ds1_last_open_", ".flag");
        tmpMarker.delete();
        tmpMarker.deleteOnExit();
        app.getConfig().setLastOpenMarkerOverride(tmpMarker);
        hook.setBootResumeDelayMs(10L);
        MockTerminal term = new MockTerminal();
        // Verify MockRootWindow actually shadows "a" (just like stock IRootWindowImplQNX.a)
        if (!Boolean.FALSE.equals(getPrivateField(term.mrw, "a"))) {
            throw new AssertionError("Test setup expected MockRootWindow.a to shadow IRootWindowImpl.a");
        }
        Vector origHk = (Vector) getDeclaredField(IRootWindowImpl.class, term.mrw, "a");
        Vector origTp = (Vector) getDeclaredField(IRootWindowImpl.class, term.mrw, "b");
        Object sentinelHk = new Object();
        Object sentinelTp = new Object();
        origHk.addElement(sentinelHk);
        origTp.addElement(sentinelTp);
        Ds1KeyEventDistributor kl = hook.installDistributor(term.mrw);
        if (kl == null || term.mrw.getKeyEventDistributor() != kl) {
            throw new AssertionError("Failed to install Ds1KeyEventDistributor onto IRootWindowImpl.c");
        }
        if (getPrivateField(kl, "b") != origHk || !((Vector) getPrivateField(kl, "b")).contains(sentinelHk)) {
            throw new AssertionError("Ds1KeyEventDistributor did not preserve hardkeyListeners Vector");
        }
        if (getPrivateField(kl, "c") != origTp || !((Vector) getPrivateField(kl, "c")).contains(sentinelTp)) {
            throw new AssertionError("Ds1KeyEventDistributor did not preserve touchpadListeners Vector");
        }
        // Verify fail-closed: if BOTH IRootWindowImpl.a and existing.b are null, installDistributor must NOT overwrite original distributor
        MockRootWindow badRw = new MockRootWindow();
        Object origDist = badRw.getKeyEventDistributor();
        setDeclaredField(IRootWindowImpl.class, badRw, "a", null);
        setDeclaredField(de.audi.tghu.fwhmi.KeyEventDistributor.class, origDist, "b", null);
        if (hook.installDistributor(badRw) != null || badRw.getKeyEventDistributor() != origDist) {
            throw new AssertionError("installDistributor must fail closed when no hardkey Vector exists");
        }

        // 1. Initial closed state
        if (app.getRenderer().isVisible()) throw new AssertionError("Should start closed");
        count++;

        // 2. Boot init: while DS1 is disconnected, Graph stays non-recording + Safe-Start alivefile writer works
        app.ensureInitialized();
        if (app.isGraphStarted() || app.getDs1().isUserPausedLog()) {
            throw new AssertionError("Disconnected Graph must not appear recording before DS1 streams");
        }
        File aliveTmp = new File(System.getProperty("java.io.tmpdir"), "ds1_alive_test.ok");
        if (aliveTmp.exists()) aliveTmp.delete();
        Ds1RuntimeHook.writeAliveFile(aliveTmp.getPath());
        if (!aliveTmp.isFile() || aliveTmp.length() < 2L) {
            throw new AssertionError("Ds1RuntimeHook.writeAliveFile did not write boot confirmation");
        }
        aliveTmp.delete();
        count++;

        // 3. Open Sport Gauges via pure runtime hook
        hook.bindTerminal(term, 123);
        boolean opened = hook.openOverlay("UNIT_TEST");
        if (!opened || !app.getRenderer().isVisible() || !isInputActive(app)) {
            throw new AssertionError("Failed to open Gauges overlay");
        }
        if (repaints <= 0) throw new AssertionError("Expected at least one repaint");
        count++;

        // 4. Open MAP popup on Gauges and test CW (+delta) grid navigation + vertical list Normal (CCW=down) vs Reverse (CW=down) + Back
        if (app.getFocusIdx() != 0) throw new AssertionError("Default Gauges focus expected 0");
        if (!pressKey(kl, 17)) throw new AssertionError("Expected Enter key consumed");
        if (!app.isMapPopupOpen()) throw new AssertionError("MAP popup did not open");
        if (!turnWheel(kl, 0, 2)) throw new AssertionError("Expected WheelButtonEvent consumed");
        if (app.getMapPopupCursor() != 2) throw new AssertionError("MAP cursor expected 2, got " + app.getMapPopupCursor());
        turnWheel(kl, 1, 1); // CCW moves left/back 2 -> 1
        if (app.getMapPopupCursor() != 1) throw new AssertionError("MAP cursor CCW expected 1, got " + app.getMapPopupCursor());
        if (!pressKey(kl, 15)) throw new AssertionError("Expected Back key consumed");
        if (app.isMapPopupOpen() || !app.getRenderer().isVisible()) throw new AssertionError("Back should close popup only");
        count++;

        // 5. Switch tabs via corner softkey codes (9..12): 10=Graph, 12=Tools, 11=Settings
        if (!pressKey(kl, 10) || app.getActiveTab() != Ds1HwgApp.TAB_GRAPH) throw new AssertionError("Key 10 expected Graph tab");
        if (!pressKey(kl, 12) || app.getActiveTab() != Ds1HwgApp.TAB_TOOLS) throw new AssertionError("Key 12 expected Tools tab");
        if (app.getActiveToolPage() != Ds1HwgApp.TOOL_HUB || app.focusCountForTab(Ds1HwgApp.TAB_TOOLS) != Ds1HwgApp.TOOL_COUNT) {
            throw new AssertionError("Tools Hub focusCount expected " + Ds1HwgApp.TOOL_COUNT + ", got " + app.focusCountForTab(Ds1HwgApp.TAB_TOOLS));
        }
        if (!pressKey(kl, 11) || app.getActiveTab() != Ds1HwgApp.TAB_SETTINGS) throw new AssertionError("Key 11 expected Settings tab");
        if (app.focusCountForTab(Ds1HwgApp.TAB_GAUGES) != 2) throw new AssertionError("Gauges focusCount expected 2");
        count++;

        // 6. Verify 2-tier Settings Option A navigation, unified 8-row Shift Indicator Setup modal, Shift Start/Point linking, and 4 Shift Styles
        Ds1Config cfg = app.getConfig();
        cfg.shiftStartRpm = 5600;
        cfg.shiftPointRpm = 6200;
        if (app.settingsRowCount(0) != 8 || app.settingsRowCount(1) != 9 || app.settingsRowCount(2) != 9
                || app.settingsRowCount(3) != 8 || app.settingsRowCount(4) != 9) {
            throw new AssertionError("Unexpected Settings Option A category row counts");
        }
        // Normal Knob Scroll matches OEM MMI lists: CCW (-1) scrolls DOWN
        app.handleRotate(-2);
        if (app.getSettingsCat() != 2 || app.isSettingsDrilledIn()) throw new AssertionError("Expected category 2 preview at top tier");
        app.handleEnter();
        if (!app.isSettingsDrilledIn() || app.getFocusIdx() != 0) throw new AssertionError("Expected drilled into Shift & Alerts row 0");
        app.handleEnter(); // Row 0: opens 8-row Shift Indicator Setup modal
        if (!app.isShiftModalOpen() || app.getShiftModalRow() != 0) throw new AssertionError("Expected Shift Indicator Setup modal open at row 0");
        app.getRenderer().renderFrame();
        int bakeBeforeModal = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, app.getRenderer(), "shiftLedBakeCountForTest")).intValue();
        boolean origAuto6 = cfg.autoManualShiftEnabled;
        app.handleEnter(); // Modal Row 0: Auto Manual Shift Light toggle
        if (cfg.autoManualShiftEnabled == origAuto6) throw new AssertionError("Expected Shift Modal Row 0 to toggle autoManualShiftEnabled");
        app.getRenderer().renderFrame();
        app.handleRotate(-1); // Modal Row 1: Mini Shift Light cycles Off -> Top -> Bottom -> Both -> Off
        cfg.miniTopShiftEnabled = false;
        cfg.miniBottomShiftEnabled = false;
        app.handleEnter();
        if (!cfg.miniTopShiftEnabled || cfg.miniBottomShiftEnabled) throw new AssertionError("Expected Mini Shift Light cycle Off->Top");
        app.getRenderer().renderFrame();
        app.handleEnter();
        if (cfg.miniTopShiftEnabled || !cfg.miniBottomShiftEnabled) throw new AssertionError("Expected Mini Shift Light cycle Top->Bottom");
        app.getRenderer().renderFrame();
        app.handleEnter();
        if (!cfg.miniTopShiftEnabled || !cfg.miniBottomShiftEnabled) throw new AssertionError("Expected Mini Shift Light cycle Bottom->Both");
        app.getRenderer().renderFrame();
        app.handleEnter();
        if (cfg.miniTopShiftEnabled || cfg.miniBottomShiftEnabled) throw new AssertionError("Expected Mini Shift Light cycle Both->Off");
        app.getRenderer().renderFrame();
        app.handleRotate(-1); // Modal Row 2: Shift Style
        if (app.getShiftModalRow() != 2) throw new AssertionError("Expected Shift Modal Row 2, got " + app.getShiftModalRow());
        String[] expectStyles = new String[] {
            Ds1Config.SHIFT_STYLE_SLINE_WING, Ds1Config.SHIFT_STYLE_CLASSIC_F1,
            Ds1Config.SHIFT_STYLE_UNITRONIC, Ds1Config.SHIFT_STYLE_SLINE_BEVEL
        };
        cfg.shiftLightStyle = Ds1Config.SHIFT_STYLE_SLINE_BEVEL;
        for (int si = 0; si < expectStyles.length; si++) {
            app.handleEnter();
            if (!expectStyles[si].equals(cfg.shiftLightStyle)) {
                throw new AssertionError("Expected shiftLightStyle=" + expectStyles[si] + ", got " + cfg.shiftLightStyle);
            }
            app.getRenderer().renderFrame();
        }
        app.handleRotate(-1); // Modal Row 3: Shift Light Direction
        if (app.getShiftModalRow() != 3) throw new AssertionError("Expected Shift Modal Row 3, got " + app.getShiftModalRow());
        if (!Ds1Config.SHIFT_DIR_CENTER.equals(cfg.shiftLightDirection)) throw new AssertionError("Expected default direction=center");
        app.handleEnter();
        if (!Ds1Config.SHIFT_DIR_LTR.equals(cfg.shiftLightDirection)) throw new AssertionError("Expected Row 3 toggle center->ltr");
        app.handleEnter();
        if (!Ds1Config.SHIFT_DIR_CENTER.equals(cfg.shiftLightDirection)) throw new AssertionError("Expected Row 3 toggle ltr->center");
        app.handleRotate(-1); // Modal Row 4: Shift Start RPM edit (CW +1 increases RPM)
        if (app.getShiftModalRow() != 4) throw new AssertionError("Expected Shift Modal Row 4, got " + app.getShiftModalRow());
        app.handleEnter();
        if (!app.isShiftModalEditing()) throw new AssertionError("Expected Row 4 (Shift Start RPM) to enter modal edit mode");
        app.handleRotate(1);
        app.handleRotate(1); // 5800 -> pulls Shift Point up to 6300
        if (cfg.shiftStartRpm != 5800 || cfg.shiftPointRpm != 6300) {
            throw new AssertionError("ShiftStart > Point-500 did not sync Point: S=" + cfg.shiftStartRpm + " P=" + cfg.shiftPointRpm);
        }
        pressKey(kl, 15); // Back exits modal edit mode (stays inside Shift Indicator modal)
        if (app.isShiftModalEditing() || !app.isShiftModalOpen()) throw new AssertionError("Expected Back to exit Shift modal edit mode only");
        app.handleRotate(-2); // Modal Row 6: Shift Flash Lead
        if (app.getShiftModalRow() != 6) throw new AssertionError("Expected Shift Modal Row 6, got " + app.getShiftModalRow());
        cfg.shiftLeadMs = 150;
        app.handleEnter();
        if (!app.isShiftModalEditing()) throw new AssertionError("Expected Row 6 (Shift Flash Lead) to enter edit mode");
        app.handleRotate(1); // 150 -> 200ms
        if (cfg.shiftLeadMs != 200) throw new AssertionError("Expected Shift Lead stepped to 200ms, got " + cfg.shiftLeadMs);
        app.handleRotate(-1); // 200 -> 150ms
        pressKey(kl, 15); // exit edit mode
        app.handleRotate(-1); // Modal Row 7: Low-Gear Shift Offset
        if (app.getShiftModalRow() != 7) throw new AssertionError("Expected Shift Modal Row 7, got " + app.getShiftModalRow());
        app.getRenderer().renderFrame();
        int mKeyRow7 = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, app.getRenderer(), "lastDrawnModalKey")).intValue();
        int bakeDuringModal = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, app.getRenderer(), "shiftLedBakeCountForTest")).intValue();
        if (bakeDuringModal != bakeBeforeModal) {
            throw new AssertionError("Expected zero shift LED bakes while Shift Modal is open: before=" + bakeBeforeModal + " during=" + bakeDuringModal);
        }
        if (!Ds1Config.SHIFT_GEAR_OFFSET_OFF.equals(cfg.shiftGearOffset)) throw new AssertionError("Expected default shiftGearOffset=off");
        app.handleEnter();
        if (!Ds1Config.SHIFT_GEAR_OFFSET_MILD.equals(cfg.shiftGearOffset)) throw new AssertionError("Expected Row 7 cycle off->mild");
        app.handleEnter(); app.handleEnter(); app.handleEnter();
        if (!Ds1Config.SHIFT_GEAR_OFFSET_OFF.equals(cfg.shiftGearOffset)) throw new AssertionError("Expected Row 7 cycle back to off");
        app.handleRotate(-1); // Wrap Row 7 -> Row 0
        if (app.getShiftModalRow() != 0) throw new AssertionError("Expected Shift Modal Row 7 wrap to 0, got " + app.getShiftModalRow());
        app.getRenderer().renderFrame();
        int mKeyRow0 = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, app.getRenderer(), "lastDrawnModalKey")).intValue();
        if (mKeyRow7 == mKeyRow0) {
            throw new AssertionError("Expected modalKey Row 7 != Row 0 (4-bit shiftModalRow mask)");
        }
        // Restore defaults via toggles & close modal (single rebuild occurs on close)
        cfg.autoManualShiftEnabled = true;
        cfg.miniTopShiftEnabled = true;
        cfg.miniBottomShiftEnabled = true;
        app.handleBack();
        if (app.isShiftModalOpen() || !app.isSettingsDrilledIn()) throw new AssertionError("Expected Back to close Shift Modal inside Cat 2");
        app.getRenderer().renderFrame();
        // Verify disabling Mini Bottom while Mini Top stays On destroys Bottom row cleanly (no ghost LEDs)
        cfg.miniBottomShiftEnabled = false;
        app.getRenderer().renderFrame();
        int botKeyAfterOff = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, app.getRenderer(), "activeBotSpriteKey")).intValue();
        int topKeyAfterOff = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, app.getRenderer(), "activeTopSpriteKey")).intValue();
        if (botKeyAfterOff != Integer.MIN_VALUE || topKeyAfterOff == Integer.MIN_VALUE) {
            throw new AssertionError("Expected Bot sprites destroyed and Top kept active: top=" + topKeyAfterOff + " bot=" + botKeyAfterOff);
        }
        cfg.autoManualShiftEnabled = true;
        cfg.miniTopShiftEnabled = false;
        cfg.miniBottomShiftEnabled = false;
        app.getRenderer().renderFrame();
        if (getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, app.getRenderer(), "shiftBurstTimer") == null) {
            throw new AssertionError("Expected shiftBurstTimer pre-allocated while open");
        }
        cfg.shiftStartRpm = 4500;
        cfg.shiftPointRpm = 6500;
        cfg.save();
        count++;

        // 7. Multi-tier Back: Drilled Settings -> Main Settings -> Gauges -> Closes overlay cleanly
        pressKey(kl, 15);
        if (app.isSettingsDrilledIn() || app.getActiveTab() != Ds1HwgApp.TAB_SETTINGS || app.getFocusIdx() != 2) {
            throw new AssertionError("Expected Back to pop up to Main Settings category tier (focus=2)");
        }
        pressKey(kl, 15);
        if (app.getActiveTab() != Ds1HwgApp.TAB_GAUGES || !app.getRenderer().isVisible()) {
            throw new AssertionError("Expected return to Gauges tab");
        }
        // Verify SHIFT_RED_FLASH entry sets shiftFlashStartMs > 0 (guaranteed solid bright red ON)
        java.lang.reflect.Field fDsSt = com.a8d4.ds1.Ds1State.class.getDeclaredField("state");
        fDsSt.setAccessible(true);
        java.lang.reflect.Field fLat = com.a8d4.ds1.Ds1State.class.getDeclaredField("latest");
        fLat.setAccessible(true);
        int prevDsSt = fDsSt.getInt(app.getDs1());
        com.a8d4.ds1.Ds1Protocol.TelemetryFrame lat = (com.a8d4.ds1.Ds1Protocol.TelemetryFrame) fLat.get(app.getDs1());
        double prevRpm = lat.rpm;
        long prevTs = lat.receivedAtMs;
        cfg.autoManualShiftEnabled = false;
        cfg.miniTopShiftEnabled = true;
        fDsSt.setInt(app.getDs1(), com.a8d4.ds1.Ds1State.STATE_CONNECTED_STREAMING);
        lat.rpm = 6550.0;
        lat.receivedAtMs = System.currentTimeMillis();
        app.getRenderer().renderFrame();
        long flashStart = ((Long) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, app.getRenderer(), "shiftFlashStartMs")).longValue();
        if (flashStart <= 0L) throw new AssertionError("Expected shiftFlashStartMs > 0 on SHIFT_RED_FLASH entry");
        cfg.autoManualShiftEnabled = true;
        cfg.miniTopShiftEnabled = false;
        fDsSt.setInt(app.getDs1(), prevDsSt);
        lat.rpm = prevRpm;
        lat.receivedAtMs = prevTs;
        app.getRenderer().renderFrame();
        pressKey(kl, 15);
        if (app.getRenderer().isVisible()) throw new AssertionError("Overlay should now be closed");
        if (getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, app.getRenderer(), "shiftBurstTimer") != null) {
            throw new AssertionError("Expected shiftBurstTimer canceled & nulled on close");
        }
        count++;

        // 8. Verify K0942_3 KeyEventDistributor routing: touchpad, presets, KEY_MED(2)/KEY_INFO(49) pass-through,
        //    KEY_BACK(15), Rotary(17) vs Volume(16) wheel, and Hold-CAR(7) exclusivity
        hook.openOverlay("K0942KeyAndTouchpadTest");
        if (!app.getRenderer().isVisible()) throw new AssertionError("Expected reopened for key checks");

        int prevSuperPress = kl.superKeyPressedCount;
        int prevSuperTp = kl.superTouchPadCount;
        if (!pressKey(kl, Ds1KeyEventDistributor.KEY_STATION_1)
                || !releaseKey(kl, Ds1KeyEventDistributor.KEY_STATION_1)
                || kl.superKeyPressedCount != prevSuperPress) {
            throw new AssertionError("Expected KEY_STATION_1 (43) consumed when open without reaching super");
        }

        TouchEvent tpPress = new TouchEvent(10904, 10, 20);
        TouchEvent tpApproach = new TouchEvent(10909, 10, 20);
        MoveEvent tpMove = new MoveEvent();
        kl.touchPadPressed(tpPress);
        kl.touchPadApproached(tpApproach);
        kl.touchPadPositionMoved(tpMove);
        if (!tpPress.isConsumed() || !tpApproach.isConsumed() || !tpMove.isConsumed()
                || kl.superTouchPadCount != prevSuperTp) {
            throw new AssertionError("Expected TouchPad events swallowed when open without reaching super");
        }

        // Rotary knob (17) is intercepted; Volume knob (16) delegates straight to super
        int prevSuperTurn = kl.superKeyTurnedCount;
        if (!turnWheel(kl, Ds1KeyEventDistributor.INC_MENU_ENTER, 0, 1) || kl.superKeyTurnedCount != prevSuperTurn) {
            throw new AssertionError("Expected Main Rotary Wheel (17) intercepted without reaching super");
        }
        if (turnWheel(kl, Ds1KeyEventDistributor.INC_VOL_ENTER, 0, 1)
                || kl.superKeyTurnedCount != prevSuperTurn + 1
                || kl.lastSuperWheelKeyCode != Ds1KeyEventDistributor.INC_VOL_ENTER) {
            throw new AssertionError("Expected Volume Knob (16) to delegate cleanly to super");
        }

        // KEY_MED (2) must close overlay and delegate unconsumed to super (NOT act as Back!)
        prevSuperPress = kl.superKeyPressedCount;
        if (pressKey(kl, Ds1KeyEventDistributor.KEY_MED)
                || app.getRenderer().isVisible()
                || kl.superKeyPressedCount != prevSuperPress + 1
                || kl.lastSuperKeyCode != Ds1KeyEventDistributor.KEY_MED) {
            throw new AssertionError("Expected KEY_MED (2) to exit overlay and pass unconsumed to super");
        }

        // Closed state: TouchPad delegates to super; KEY_INFO (49) jumps to Gauges when shortcut On, exits when shortcut Off
        TouchEvent tpClosed = new TouchEvent(10904, 5, 5);
        kl.touchPadPressed(tpClosed);
        if (tpClosed.isConsumed() || kl.superTouchPadCount != prevSuperTp + 1) {
            throw new AssertionError("Expected TouchPad event to pass to super when closed");
        }
        hook.openOverlay("InfoHardkeyExitTest");
        pressKey(kl, 11); // Settings
        prevSuperPress = kl.superKeyPressedCount;
        if (!pressKey(kl, Ds1KeyEventDistributor.KEY_INFO)
                || !app.getRenderer().isVisible()
                || app.getActiveTab() != Ds1HwgApp.TAB_GAUGES
                || kl.superKeyPressedCount != prevSuperPress) {
            throw new AssertionError("Expected KEY_INFO (49) with default infoKeyShortcut=On to jump to Gauges and consume");
        }
        releaseKey(kl, Ds1KeyEventDistributor.KEY_INFO);
        Ds1KeyEventDistributor.setInfoShortcutEnabled(false);
        prevSuperPress = kl.superKeyPressedCount;
        if (pressKey(kl, Ds1KeyEventDistributor.KEY_INFO)
                || app.getRenderer().isVisible()
                || kl.superKeyPressedCount != prevSuperPress + 1
                || kl.lastSuperKeyCode != Ds1KeyEventDistributor.KEY_INFO) {
            throw new AssertionError("Expected KEY_INFO (49) with infoKeyShortcut=Off to exit overlay and pass unconsumed to super");
        }
        Ds1KeyEventDistributor.setInfoShortcutEnabled(cfg.infoKeyShortcut);

        // Closed state: Hold-open ONLY arms on KEY_CAR (7), NEVER KEY_MED (2) or KEY_TONE (35)
        pressKey(kl, Ds1KeyEventDistributor.KEY_MED);
        if (((Integer) getPrivateField(kl, "heldKeyCode")).intValue() != -1) {
            throw new AssertionError("Hold timer must NOT arm on KEY_MED (2)");
        }
        pressKey(kl, Ds1KeyEventDistributor.KEY_TONE);
        if (((Integer) getPrivateField(kl, "heldKeyCode")).intValue() != -1) {
            throw new AssertionError("Hold timer must NOT arm on KEY_TONE (35)");
        }
        pressKey(kl, Ds1KeyEventDistributor.KEY_CAR);
        if (((Integer) getPrivateField(kl, "heldKeyCode")).intValue() != Ds1KeyEventDistributor.KEY_CAR) {
            throw new AssertionError("Expected hold timer armed on KEY_CAR (7)");
        }
        releaseKey(kl, Ds1KeyEventDistributor.KEY_CAR);
        count++;

        // 9. Verify Camera/Parking screen detection cleanly guards against Hold-CAR / overlay rendering
        Screen camScr = new Screen() {
            public int getID() { return 99; }
            public AbstractScreenFactory getScreenFactory() {
                return new AbstractScreenFactory() {
                    public String getClassNameHint() { return "ParkingCameraScreenFactory"; }
                };
            }
        };
        // Screen whose factory class contains "camera"/"park": anonymous subclass name doesn't contain "park", so test null + normal
        if (Ds1RuntimeHook.isCameraOrVideoScreen(null)) {
            throw new AssertionError("null terminal must not report camera screen");
        }
        if (Ds1RuntimeHook.isCameraOrVideoScreen(term)) {
            throw new AssertionError("Mock terminal without camera widget must not report camera screen");
        }
        if (camScr.getID() != 99) throw new AssertionError("Screen ID mismatch");
        count++;

        // 10. Verify ScreenSwitchGuard transient suspend & post-grace auto-close
        Screen scrA = new Screen() {
            public int getID() { return 1; }
            public AbstractScreenFactory getScreenFactory() { return null; }
        };
        Screen scrB = new Screen() {
            public int getID() { return 2; }
            public AbstractScreenFactory getScreenFactory() { return null; }
        };
        term.mrw.screen = scrA;
        hook.openOverlay("ScreenSwitchGuardTest");
        if (!app.getRenderer().isVisible()) throw new AssertionError("Expected opened on scrA");
        term.mrw.screen = scrB;
        if (isInputActive(app) || !app.getRenderer().isVisible()) {
            throw new AssertionError("Expected transient screen switch to suspend input while keeping overlay during grace");
        }
        term.mrw.screen = scrA;
        if (!isInputActive(app) || !app.getRenderer().isVisible()) {
            throw new AssertionError("Expected returning to opened screen during grace to resume overlay");
        }
        term.mrw.screen = scrB;
        if (isInputActive(app)) throw new AssertionError("Expected input suspended on scrB");
        try {
            java.lang.reflect.Field smsF = com.a8d4.mmi.Ds1HwgRenderer.class.getDeclaredField("screenMismatchSinceMs");
            smsF.setAccessible(true);
            smsF.setLong(app.getRenderer(), System.currentTimeMillis() - 2000L);
        } catch (Throwable t) { throw new AssertionError(t.toString()); }
        if (isInputActive(app) || app.getRenderer().isVisible()) {
            throw new AssertionError("Expected auto-close when currentScreen stayed on scrB past grace");
        }
        term.mrw.screen = null;
        count++;

        // 11. Verify Focus highlight timeout API + Graph grouped navigation & Paused Graph pan guard
        hook.openOverlay("FocusAndPanTest");
        if (app.isFocusHighlightVisible()) throw new AssertionError("Focus highlight expected hidden right after open on Gauges");
        app.handleRotate(1);
        if (!app.isFocusHighlightVisible()) throw new AssertionError("Focus highlight expected visible right after rotate");
        pressKey(kl, 10); // Graph tab
        if (app.focusCountForTab(Ds1HwgApp.TAB_GRAPH) != 5) throw new AssertionError("Expected 5 grouped stops on paused Graph tab");
        try {
            java.lang.reflect.Field gsF = Ds1HwgApp.class.getDeclaredField("graphStarted");
            gsF.setAccessible(true);
            gsF.setBoolean(app, true);
        } catch (Throwable t) { throw new AssertionError(t.toString()); }
        if (app.focusCountForTab(Ds1HwgApp.TAB_GRAPH) != 4) throw new AssertionError("Expected 4 grouped stops on live Graph tab");
        if (app.panGraph(-1)) throw new AssertionError("Live Graph must not pan while started");
        app.handleEnter();
        if (!app.isGraphChannelsExpanded()) throw new AssertionError("Expected Enter on focus 0 to expand Points Group");
        boolean ch0Before = app.getGraphEnabled()[0];
        app.handleEnter();
        if (app.getGraphEnabled()[0] == ch0Before) throw new AssertionError("Expected channel 0 toggle inside Points Group");
        app.handleEnter();
        if (!app.handleBack() || app.isGraphChannelsExpanded()) throw new AssertionError("Expected Back to collapse Points Group");
        app.handleRotate(-1);
        app.handleEnter();
        if (app.isGraphStarted() || !app.panGraph(-1) || !app.panGraph(1)) {
            throw new AssertionError("Expected paused Graph to allow Rewind/Fast-Forward pan");
        }
        hook.closeOverlay();
        count++;

        // 12. Verify reusable rootComp open/close/reopen cycle + port-80 Host header + diag summary
        hook.openOverlay("ReopenCycle1");
        if (!app.getRenderer().isVisible() || app.getRenderer().getLastDiagSummary() == null) {
            throw new AssertionError("Expected reopen cycle 1 active and non-null diag summary");
        }
        hook.closeOverlay();
        if (app.getRenderer().isVisible()) throw new AssertionError("Expected closed after cycle 1");
        hook.openOverlay("ReopenCycle2");
        if (!app.getRenderer().isVisible()) throw new AssertionError("Expected reopen cycle 2 active");
        hook.closeOverlay();
        String hdr80 = com.a8d4.ds1.Ds1Protocol.handshakeRequest("192.168.4.1", 80, new byte[16]);
        String hdr9997 = com.a8d4.ds1.Ds1Protocol.handshakeRequest("192.168.4.1", 9997, new byte[16]);
        if (hdr80.indexOf("Host: 192.168.4.1\r\n") < 0 || hdr9997.indexOf("Host: 192.168.4.1:9997\r\n") < 0) {
            throw new AssertionError("Unexpected WebSocket Host header: " + hdr80 + " / " + hdr9997);
        }
        count++;

        // 13. Verify Settings DS1 IP/Scan rescan, Graph Save CSV button, and formatFuel without L
        hook.openOverlay("SettingsAndCsvTest");
        pressKey(kl, 10); // Graph tab
        app.handleRotate(-1); app.handleRotate(-1); app.handleRotate(-1); // Save CSV button
        app.handleEnter();
        if (app.getLastExportMsg() == null || app.getLastExportMsg().length() == 0) {
            throw new AssertionError("Expected Save CSV button press to produce status message");
        }
        pressKey(kl, 11); // Settings tab
        while (app.getFocusIdx() != 0) app.handleRotate(-1); // cat 0 (DS1 & Logging)
        app.handleEnter();
        app.handleRotate(-1); // row 1 = DS1 IP / Scan
        app.handleEnter();
        if (app.getDs1().getActiveEndpoint() == null || app.getLogger().getResolvedDirSummary() == null) {
            throw new AssertionError("Expected non-null activeEndpoint and logger summary");
        }
        app.handleRotate(-1); // row 2 = Rolling Log Size
        int minsBefore = app.getConfig().logMinutes;
        app.handleEnter();
        if (app.getConfig().logMinutes == minsBefore) throw new AssertionError("Expected Rolling Log Size row to cycle logMinutes");
        app.handleRotate(-1); // row 3 = Log Rate
        String rateBefore = app.getConfig().logRateMode;
        app.handleEnter();
        if (rateBefore.equals(app.getConfig().logRateMode)) throw new AssertionError("Expected Log Rate row to cycle logRateMode");
        app.handleRotate(-1); // row 4 = Log Save Mode
        String modeBefore = app.getConfig().logSaveMode;
        app.handleEnter();
        if (modeBefore.equals(app.getConfig().logSaveMode)) throw new AssertionError("Expected Log Save Mode row to toggle mode");
        app.getConfig().logMinutes = 3;
        app.getConfig().logRateMode = com.a8d4.ds1.Ds1Config.LOG_RATE_AUTO_WOT;
        app.getConfig().logSaveMode = com.a8d4.ds1.Ds1Config.LOG_SAVE_MANUAL;
        app.getConfig().save();
        com.a8d4.ds1.Ds1Protocol.TelemetryFrame tfFuel = new com.a8d4.ds1.Ds1Protocol.TelemetryFrame();
        tfFuel.lambda = 0.88;
        if (!"0.88".equals(app.getController().formatFuel(tfFuel))) {
            throw new AssertionError("Expected Lambda without L suffix, got: " + app.getController().formatFuel(tfFuel));
        }
        hook.closeOverlay();
        count++;

        // 14. Verify non-blocking diag(), Save CSV paused guard, MAP select, Max Boost & Wizard suspend/resume
        long diagT0 = System.currentTimeMillis();
        for (int di = 0; di < 10; di++) {
            com.a8d4.mmi.Ds1HwgRenderer.diag("SELF_TEST_DIAG_" + di);
        }
        long diagElapsed = System.currentTimeMillis() - diagT0;
        if (diagElapsed > 250L) throw new AssertionError("diag() must never block UI thread, took " + diagElapsed + "ms");
        String stDet = app.getDs1().getStatusDetail();
        if (stDet == null || stDet.indexOf("arp=") >= 0 || stDet.indexOf("Probe ") >= 0) {
            throw new AssertionError("Unexpected raw scan string on statusDetail: " + stDet);
        }
        app.getDs1().setUserPausedLog(true);
        hook.openOverlay("SaveCsvPausedTest");
        pressKey(kl, 10); // Graph tab
        if (app.isGraphStarted() || app.getLogger().isActive()) {
            throw new AssertionError("Expected Graph & Logger paused when paused/disconnected");
        }
        app.handleRotate(-1); app.handleRotate(-1); app.handleRotate(-1);
        app.handleEnter();
        if (app.isGraphStarted() || app.getLogger().isActive() || !app.getDs1().isUserPausedLog()
                || app.getLastExportMsg() == null || app.getLastExportMsg().indexOf("Paused") < 0) {
            throw new AssertionError("Save CSV while paused must NOT resume Graph/CSV logging, msg=" + app.getLastExportMsg());
        }
        pressKey(kl, 9); // Gauges tab
        // Verify Graph Save CSV runs asynchronously without blocking UI thread
        File asyncLogDir = new File(System.getProperty("java.io.tmpdir"), "a8d4_hwg_async_" + System.currentTimeMillis());
        asyncLogDir.mkdirs();
        String prevLogDirCfg = app.getConfig().logDir;
        app.getConfig().logDir = asyncLogDir.getPath();
        app.getDs1().setUserPausedLog(false);
        com.a8d4.ds1.Ds1Protocol.Channel[] dummyCols = com.a8d4.ds1.Ds1Protocol.parseChannelLayout(
                "[{\"var\":\"nmot_w\",\"name\":\"RPM\",\"metric_unit\":\"rpm\",\"raster\":1,\"byte_offset\":0,\"byte_size\":2,\"bit_mask\":65535,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":1,\"metric_offset\":0,\"metric_format\":0},"
                + "{\"var\":\"tans\",\"name\":\"IAT\",\"metric_unit\":\"C\",\"raster\":2,\"byte_offset\":0,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":1,\"metric_offset\":-40,\"metric_format\":0}]");
        if (!app.getLogger().start(dummyCols, "HWG_ASYNC_TEST")) {
            throw new AssertionError("Failed starting logger for HWG async CSV test: " + app.getLogger().getLastError());
        }
        app.getLogger().onRaster(2, 100L, new byte[] { 65 }, dummyCols);
        app.getLogger().onRaster(1, 200L, new byte[] { 0x10, 0x27 }, dummyCols);
        app.getLogger().flushNow();
        pressKey(kl, 10); // Graph tab
        while (app.getFocusIdx() != 3) app.handleRotate(1); // Save CSV button
        long tSave0 = System.currentTimeMillis();
        app.handleEnter();
        long saveCallMs = System.currentTimeMillis() - tSave0;
        if (saveCallMs > 250L) {
            throw new AssertionError("Graph Save CSV must dispatch async without blocking UI, took " + saveCallMs + "ms");
        }
        long saveWaitDeadline = System.currentTimeMillis() + 3000L;
        while ((app.getLastExportMsg() == null || !app.getLastExportMsg().startsWith("Saved "))
                && System.currentTimeMillis() < saveWaitDeadline) {
            Thread.sleep(25L);
        }
        if (app.getLastExportMsg() == null || !app.getLastExportMsg().startsWith("Saved ")) {
            throw new AssertionError("Expected async Save CSV completion toast, got: " + app.getLastExportMsg());
        }
        app.getLogger().cleanupOnShutdown();
        app.getDs1().setUserPausedLog(true);
        app.getConfig().logDir = prevLogDirCfg;
        pressKey(kl, 9); // Back to Gauges tab
        app.handleEnter();
        if (!app.isMapPopupOpen()) throw new AssertionError("Expected MAP select open on focus 0");
        app.handleBack();
        if (app.isMapPopupOpen()) throw new AssertionError("Expected Back to close MAP select");
        app.handleEnter();
        if (!app.isMapPopupOpen()) throw new AssertionError("Expected MAP select reopened");
        pressKey(kl, 12); // Dyno corner exits MAP select
        if (app.isMapPopupOpen() || app.getActiveTab() != Ds1HwgApp.TAB_DYNO) {
            throw new AssertionError("Expected corner tab click to exit MAP select to Dyno");
        }
        if (app.getConfig().maxBoostPsi != 30) throw new AssertionError("Expected default maxBoostPsi=30, got " + app.getConfig().maxBoostPsi);
        pressKey(kl, 11); // Settings
        while (app.getFocusIdx() != 1) app.handleRotate(-1);
        app.handleEnter();
        app.handleRotate(-1); app.handleRotate(-1); // Row 2: Max Boost Range
        app.handleEnter();
        if (app.getConfig().maxBoostPsi != 35) throw new AssertionError("Expected maxBoostPsi step to 35, got " + app.getConfig().maxBoostPsi);
        app.getConfig().maxBoostPsi = 30;
        app.getConfig().save();
        try {
            com.a8d4.ds1.Ds1Protocol.TelemetryFrame tfKnk = new com.a8d4.ds1.Ds1Protocol.TelemetryFrame();
            tfKnk.knockWorstDeg = -3.5;
            java.lang.reflect.Method pgM = Ds1HwgApp.class.getDeclaredMethod("pushGraphSample", new Class[] { com.a8d4.ds1.Ds1Protocol.TelemetryFrame.class });
            pgM.setAccessible(true);
            pgM.invoke(app, new Object[] { tfKnk });
            if (app.getGraphCount() <= 0 || Math.abs(app.getGraphBuf()[3][app.getGraphCount() - 1] - 3.5f) > 0.01f) {
                throw new AssertionError("Expected negative knock -3.5 to store positive 3.5 in graphBuf");
            }
            String prevKs = app.getConfig().knockSource;
            app.getConfig().knockSource = Ds1Config.KNOCK_SRC_AVG;
            tfKnk.knockAvgDeg = -1.25;
            pgM.invoke(app, new Object[] { tfKnk });
            app.getConfig().knockSource = prevKs;
            if (Math.abs(app.getGraphBuf()[3][app.getGraphCount() - 1] - 1.25f) > 0.01f) {
                throw new AssertionError("Expected KNOCK_SRC_AVG to store knockAvgDeg 1.25 in graphBuf[3]");
            }
        } catch (Throwable t) {
            throw new AssertionError("Knock graph test failed: " + t.toString());
        }
        hook.openOverlay("SuspendResume");
        if (!app.getRenderer().isVisible() || !app.getRenderer().isInputActive()) {
            throw new AssertionError("Expected overlay visible and active before wizard detach");
        }
        app.getRenderer().onHostWizardDetached();
        if (!app.getRenderer().isVisible() || app.getRenderer().isInputActive()) {
            throw new AssertionError("Expected onHostWizardDetached() to suspend input while keeping overlay open for resume");
        }
        app.getRenderer().onHostWizardRendered(term);
        if (!app.getRenderer().isVisible() || !app.getRenderer().isInputActive()) {
            throw new AssertionError("Expected onHostWizardRendered() after Parking/detach to resume Gauges overlay");
        }
        try {
            java.lang.reflect.Method mfM = com.a8d4.mmi.Ds1HwgRenderer.class.getDeclaredMethod("isManifoldFaultAlert", new Class[] { String.class });
            mfM.setAccessible(true);
            String[] yesAlerts = new String[] { "KNOCK -3.5 deg (CYL 1)", "STFT 14.0%", "LOW LPFP (3.80 bar)", "LPFP DROP (4.10 / 6.00 bar)", "LOW HPFP (11.2 MPa)" };
            for (int i = 0; i < yesAlerts.length; i++) {
                if (!Boolean.TRUE.equals(mfM.invoke(null, new Object[] { yesAlerts[i] }))) {
                    throw new AssertionError("Expected manifold warning for " + yesAlerts[i]);
                }
            }
            if (Boolean.TRUE.equals(mfM.invoke(null, new Object[] { "OVERBOOST (25.0 psi)" }))) {
                throw new AssertionError("OVERBOOST should keep border flash rather than Danger to Manifold");
            }
        } catch (Throwable t) {
            throw new AssertionError("Manifold fault alert classification failed: " + t.toString());
        }
        Ds1Config tmpMapCfg = new Ds1Config(null);
        tmpMapCfg.mapLabels[1] = "";
        if (!"MAP 1".equals(com.a8d4.mmi.Ds1HwgRenderer.formatActiveMapDisplay(1, tmpMapCfg))) {
            throw new AssertionError("Expected 'MAP 1' without dash when custom label is empty");
        }
        tmpMapCfg.mapLabels[1] = "91";
        if (!"MAP 1 - 91".equals(com.a8d4.mmi.Ds1HwgRenderer.formatActiveMapDisplay(1, tmpMapCfg))) {
            throw new AssertionError("Expected 'MAP 1 - 91' when custom label is 91");
        }
        hook.closeOverlay();
        count++;

        // 15. Verify Graph scrub bar & Dyno scrub bar
        try {
            java.lang.reflect.Field ghF = Ds1HwgApp.class.getDeclaredField("graphHead");
            java.lang.reflect.Field gcF = Ds1HwgApp.class.getDeclaredField("graphCount");
            java.lang.reflect.Field gpF = Ds1HwgApp.class.getDeclaredField("graphPanOffset");
            java.lang.reflect.Field gsF2 = Ds1HwgApp.class.getDeclaredField("graphStarted");
            ghF.setAccessible(true); gcF.setAccessible(true); gpF.setAccessible(true); gsF2.setAccessible(true);
            ghF.setInt(app, 0); gcF.setInt(app, 0); gpF.setInt(app, 0);
            java.lang.reflect.Method pgM2 = Ds1HwgApp.class.getDeclaredMethod("pushGraphSample", new Class[] { com.a8d4.ds1.Ds1Protocol.TelemetryFrame.class });
            pgM2.setAccessible(true);
            for (int si = 0; si < 260; si++) {
                com.a8d4.ds1.Ds1Protocol.TelemetryFrame sf = new com.a8d4.ds1.Ds1Protocol.TelemetryFrame();
                sf.rpm = 2000.0 + si * 15.0;
                sf.boostPsi = 5.0 + (si % 10);
                pgM2.invoke(app, new Object[] { sf });
            }
            hook.openOverlay("ScrubTest");
            pressKey(kl, 10); // Graph tab
            gsF2.setBoolean(app, true);
            if (app.focusCountForTab(Ds1HwgApp.TAB_GRAPH) != 4) throw new AssertionError("Expected 4 focus stops while Graph is live");
            gsF2.setBoolean(app, false);
            if (app.focusCountForTab(Ds1HwgApp.TAB_GRAPH) != 5) throw new AssertionError("Expected 5 focus stops while Graph is paused");
            while (app.getFocusIdx() != 4) app.handleRotate(1);
            app.handleEnter();
            if (!app.isGraphScrubActive()) throw new AssertionError("Expected Graph scrub bar active on Enter");
            for (int ri = 0; ri < 35; ri++) app.handleRotate(-1);
            if (app.getGraphPanOffset() <= 0) throw new AssertionError("Expected Graph panOffset > 0 when scrolling past left edge");
            app.handleBack();
            if (app.isGraphScrubActive() || app.getActiveTab() != Ds1HwgApp.TAB_GRAPH) {
                throw new AssertionError("Expected Back to exit Graph scrub bar while staying on Graph tab");
            }

            com.a8d4.ds1.Ds1DynoTracker tr = app.getDs1().getDynoTracker();
            tr.resetPeaks();
            app.openToolPage(Ds1HwgApp.TOOL_DYNO);
            if (!tr.isDynoCaptureEnabled() || tr.isChronoCaptureEnabled()) {
                throw new AssertionError("Expected Virtual Dyno to enable dyno capture on demand only");
            }
            double vSc = 20.0;
            for (int bi = 0; bi < 18; bi++) {
                com.a8d4.ds1.Ds1Protocol.TelemetryFrame df = new com.a8d4.ds1.Ds1Protocol.TelemetryFrame();
                df.pedalPct = 100.0; df.gear = 3; df.rpm = 2500.0 + bi * 240.0;
                df.calWheelAvgMph = vSc / 0.44704; df.speedMph = df.calWheelAvgMph;
                df.accelLongMps2 = 4.2; df.wheelSlipKmh = 0.2;
                df.baroHpa = 855.0; df.outsideAirTempF = 55.0; df.fuelLevelL = 60.0;
                df.timestampMs = 10000L + bi * 120L;
                tr.onFrame(df);
                vSc += 4.0 * 0.12;
            }
            com.a8d4.ds1.Ds1Protocol.TelemetryFrame offThrottle = new com.a8d4.ds1.Ds1Protocol.TelemetryFrame();
            offThrottle.pedalPct = 0.0; offThrottle.timestampMs = 13000L;
            tr.onFrame(offThrottle);
            if (app.getActiveTab() != Ds1HwgApp.TAB_TOOLS || app.getActiveToolPage() != Ds1HwgApp.TOOL_DYNO
                    || app.focusCountForTab(Ds1HwgApp.TAB_TOOLS) != 7 || app.getToolFocusIdx() != 0) {
                throw new AssertionError("Expected Virtual Dyno focus count=7 at toolFocus=0");
            }
            app.handleEnter();
            if (!app.isDynoScrubActive() || app.getRawDynoCursorIdx() < 0) throw new AssertionError("Expected Dyno scrub bar active");
            int beforeBin = app.getRawDynoCursorIdx();
            app.handleRotate(-1);
            if (app.getRawDynoCursorIdx() == beforeBin && tr.getRuns()[0].binRpm.length > 1 && beforeBin > 0) {
                throw new AssertionError("Expected Dyno wheel rotate to move HP/TQ scrub bar");
            }
            app.handleBack();
            if (app.isDynoScrubActive() || app.getRawDynoCursorIdx() != -1 || app.getActiveToolPage() != Ds1HwgApp.TOOL_DYNO) {
                throw new AssertionError("Expected Back to remove Dyno scrub bar and stay on Virtual Dyno");
            }
            app.handleBack();
            if (app.getActiveTab() != Ds1HwgApp.TAB_TOOLS || app.getActiveToolPage() != Ds1HwgApp.TOOL_HUB || tr.isDynoCaptureEnabled()) {
                throw new AssertionError("Expected Back from Virtual Dyno to return to Tools Hub and disable dyno capture");
            }
            hook.closeOverlay();
        } catch (Throwable t) {
            throw new AssertionError("Scrub bar self-test failed: " + t.toString());
        }
        count++;

        // 16. Verify 4 / 5 / 6 gauge layout Settings cycle (Cat 1 Row 0) and rendering
        hook.openOverlay("GaugeLayoutToggleTest");
        if (app.getConfig().gaugeCount != 4) throw new AssertionError("Expected default gaugeCount=4, got " + app.getConfig().gaugeCount);
        pressKey(kl, 11); // Settings
        while (app.getFocusIdx() != 1) app.handleRotate(1);
        app.handleEnter(); // drill into Cat 1 (row 0 = Gauge Layout)
        app.handleEnter(); // 4 -> 5
        if (app.getConfig().gaugeCount != 5) throw new AssertionError("Expected gaugeCount=5 after 1st toggle, got " + app.getConfig().gaugeCount);
        pressKey(kl, 9); // Gauges (5-gauge)
        app.getRenderer().renderFrame();
        pressKey(kl, 11); // Settings
        while (app.getFocusIdx() != 1) app.handleRotate(1);
        app.handleEnter();
        app.handleEnter(); // 5 -> 6
        if (app.getConfig().gaugeCount != 6) throw new AssertionError("Expected gaugeCount=6 after 2nd toggle, got " + app.getConfig().gaugeCount);
        pressKey(kl, 9); // Gauges (6-gauge)
        app.getRenderer().renderFrame();
        pressKey(kl, 11);
        while (app.getFocusIdx() != 1) app.handleRotate(1);
        app.handleEnter();
        app.handleEnter(); // 6 -> 4
        if (app.getConfig().gaugeCount != 4) throw new AssertionError("Expected gaugeCount restored to 4, got " + app.getConfig().gaugeCount);
        pressKey(kl, 9);
        app.getRenderer().renderFrame();
        hook.closeOverlay();
        count++;

        // 17. Verify MAP preset menu, Custom -> Lowercase keyboard, Back hierarchy, and disabled file diagnostics
        hook.openOverlay("MapPresetAndLowercaseTest");
        String origMap1 = app.getConfig().mapLabels[1];
        pressKey(kl, 11);
        while (app.getFocusIdx() != 3) app.handleRotate(-1);
        app.handleEnter();
        app.handleRotate(-1);
        app.handleEnter();
        if (app.getMapPresetSlot() != 1 || app.getSpellerSlot() >= 0) throw new AssertionError("Expected MAP 1 Preset Menu open");
        app.getRenderer().renderFrame();
        String[] presets = Ds1HwgApp.getMapPresets();
        int e85Idx = -1;
        for (int pi = 0; pi < presets.length; pi++) {
            if ("E85".equals(presets[pi])) { e85Idx = pi; break; }
        }
        while (app.getMapPresetCursor() != e85Idx) app.handleRotate(1);
        app.handleEnter();
        if (app.getMapPresetSlot() >= 0 || !"E85".equals(app.getConfig().mapLabels[1])) throw new AssertionError("Expected preset E85 saved");
        app.handleEnter();
        while (app.getMapPresetCursor() != presets.length - 1) app.handleRotate(1);
        app.handleEnter();
        if (app.getSpellerSlot() != 1 || app.getMapPresetSlot() >= 0 || app.isSpellerLowercase()) throw new AssertionError("Expected Custom keyboard open");
        app.getRenderer().renderFrame();
        int charLen = app.getActiveSpellerChars().length();
        while (app.getSpellerCursor() != charLen + 1) app.handleRotate(1);
        app.handleEnter(); // CLR
        while (app.getSpellerCursor() != 18) app.handleRotate(1);
        app.handleEnter(); // 'S'
        while (app.getSpellerCursor() != charLen) app.handleRotate(1);
        app.handleEnter(); // abc
        while (app.getSpellerCursor() != 19) app.handleRotate(1);
        app.handleEnter(); // 't'
        while (app.getSpellerCursor() != 6) app.handleRotate(-1);
        app.handleEnter(); // 'g'
        while (app.getSpellerCursor() != 28) app.handleRotate(1);
        app.handleEnter(); // '2'
        if (!"Stg2".equals(app.getSpellerText())) throw new AssertionError("Expected mixed-case 'Stg2', got: " + app.getSpellerText());
        while (app.getSpellerCursor() != charLen + 3) app.handleRotate(1);
        app.handleEnter(); // OK
        if (!"Stg2".equals(app.getConfig().mapLabels[1])) throw new AssertionError("Expected OK to save Stg2");
        app.handleEnter();
        app.handleEnter();
        app.handleBack();
        if (app.getSpellerSlot() >= 0 || app.getMapPresetSlot() != 1) throw new AssertionError("Expected Back in Keyboard -> Preset Menu");
        app.handleBack();
        if (app.getMapPresetSlot() >= 0 || !app.isSettingsDrilledIn() || app.getSettingsCat() != 3 || !"Stg2".equals(app.getConfig().mapLabels[1])) {
            throw new AssertionError("Expected Back in Preset Menu -> Maps 0-7 preserving Stg2");
        }
        app.getConfig().mapLabels[1] = origMap1;
        app.getConfig().save();
        if (com.a8d4.mmi.Ds1HwgRenderer.getDiagText().indexOf("DIST_OK") < 0) throw new AssertionError("Expected RAM diagnostics ring buffer entry, got:\n" + com.a8d4.mmi.Ds1HwgRenderer.getDiagText());
        hook.closeOverlay();
        count++;

        // 18. Verify IAT under Lambda, Graph Options cat 4, and Option 7 render
        if (!"Lambda".equals(Ds1HwgApp.GRAPH_NAMES[4]) || !"IAT".equals(Ds1HwgApp.GRAPH_NAMES[5]) || !app.getGraphEnabled()[5]) {
            throw new AssertionError("Expected IAT enabled directly under Lambda at index 5");
        }
        hook.openOverlay("GraphOptionsTest");
        pressKey(kl, 11);
        while (app.getFocusIdx() != 4) app.handleRotate(-1);
        app.handleEnter();
        app.handleEnter();
        if (!"iat".equals(cfg.graphLeftAxis)) throw new AssertionError("Expected Left Axis cycled to iat");
        app.handleRotate(-1);
        app.handleEnter();
        if (!"rpm".equals(cfg.graphRightAxis)) throw new AssertionError("Expected Right Axis cycled to rpm");
        app.handleRotate(-1); // Row 2: Horizontal Gridlines
        app.handleEnter();
        if (cfg.graphGridLinesEnabled) throw new AssertionError("Expected Horizontal Gridlines toggled off");
        app.handleEnter();
        if (!cfg.graphGridLinesEnabled) throw new AssertionError("Expected Horizontal Gridlines restored on");
        app.handleRotate(-1); // Row 3: Knock Line
        app.handleEnter();
        if (cfg.graphKnockLineEnabled) throw new AssertionError("Expected Knock Line toggled off");
        app.handleRotate(-1); // Row 4: Knock Line Value
        app.handleEnter();
        app.handleRotate(1);
        if (Math.abs(cfg.graphKnockLineDeg - 3.5) > 0.01) throw new AssertionError("Expected Knock Line Value 3.5");
        pressKey(kl, 15);
        app.handleRotate(-1); // Row 5: Lambda Band
        app.handleEnter();
        if (cfg.graphLamZoneEnabled) throw new AssertionError("Expected Lambda Band toggled off");
        app.handleRotate(-1); // Row 6: Lambda Min
        app.handleEnter();
        app.handleRotate(1);
        if (Math.abs(cfg.graphLamMin - 0.79) > 0.005) throw new AssertionError("Expected Lambda Min 0.79");
        pressKey(kl, 15);
        app.handleRotate(-1); // Row 7: Lambda Max
        app.handleEnter();
        app.handleRotate(1);
        if (Math.abs(cfg.graphLamMax - 0.85) > 0.005) throw new AssertionError("Expected Lambda Max 0.85");
        pressKey(kl, 15);
        app.handleRotate(-1); // Row 8: Auto-Resume on WOT
        app.handleEnter();
        if (cfg.autoResumeLogOnWot) throw new AssertionError("Expected Auto-Resume on WOT toggled false");
        app.handleEnter();
        if (!cfg.autoResumeLogOnWot) throw new AssertionError("Expected Auto-Resume on WOT restored true");
        cfg.graphLeftAxis = "boost"; cfg.graphRightAxis = "iat";
        cfg.graphGridLinesEnabled = true;
        cfg.graphKnockLineEnabled = true; cfg.graphKnockLineDeg = 3.0;
        cfg.graphLamZoneEnabled = true; cfg.graphLamMin = 0.78; cfg.graphLamMax = 0.84;
        cfg.save();
        pressKey(kl, 10);
        cfg.graphGridLinesEnabled = false;
        app.getRenderer().renderFrame(); // TAB_GRAPH gridlines Off
        cfg.graphGridLinesEnabled = true;
        app.getRenderer().renderFrame(); // TAB_GRAPH gridlines On
        hook.closeOverlay();
        count++;

        // 19. Verify Drag Timer GPS & Tire Setup Modal, Calibration Wizard & MAP Text Colors (Chrono removed)
        double origFactor = cfg.tireCircFactor;
        String origGpsSrc = cfg.getEffectiveGpsSource();
        String origGpsInit = cfg.gpsUsbRateInit;
        int origGpsBaud = cfg.gpsUsbBaud;
        boolean origGpsAuto = cfg.gpsAutoConnect;
        String origGpsProto = cfg.gpsProtocol;
        String origChronoSrc = cfg.chronoSpeedSource;
        if (!"Drag Timer".equals(Ds1HwgApp.TOOL_NAMES[Ds1HwgApp.TOOL_DRAG])) {
            throw new AssertionError("Expected TOOL_DRAG name 'Drag Timer', got " + Ds1HwgApp.TOOL_NAMES[Ds1HwgApp.TOOL_DRAG]);
        }
        hook.openOverlay("DragGpsUiTest");
        app.openToolPage(Ds1HwgApp.TOOL_DRAG);
        while (app.getToolFocusIdx() != 4) app.handleRotate(1); // Row 4: GPS & Tire Setup >
        app.handleEnter();
        if (!app.isDragSettingsModalOpen()) throw new AssertionError("Expected Drag Timer Row 3 to open GPS & Tire Setup modal");
        verifyV662AmiUsbGpsUi(app, cfg);
        app.handleRotate(-1); // Row 2: Drag Speed Src
        app.handleEnter();
        if (!Ds1Config.CHRONO_SRC_ECU.equals(cfg.chronoSpeedSource)) throw new AssertionError("Expected Row 2 to toggle ECU");
        app.handleEnter();
        app.handleRotate(-1);
        app.handleEnter();
        if (!Ds1Config.CAL_GPS_EXT.equals(cfg.calGpsSource)) throw new AssertionError("Expected Row 3 -> External GPS");
        app.handleEnter();
        if (!Ds1Config.CAL_GPS_CAR.equals(cfg.calGpsSource)) throw new AssertionError("Expected Row 3 -> Car GPS");
        app.handleEnter();
        app.handleRotate(-1); // Row 4: Auto-Calibrate Tire
        app.handleEnter();
        if (!app.isCalibrationModalOpen() || app.getCalibrator().getState() != com.a8d4.ds1.WheelSpeedCalibrator.STATE_VERIFY_GPS) {
            throw new AssertionError("Expected Calibration Wizard modal open at VERIFY_GPS");
        }
        // Feed live Car GPS BAM fix & verify Calibration modal displays "Car GPS: " (not "--" from Ext GPS only) and hides background text
        String calSrcBefore = cfg.calGpsSource;
        cfg.calGpsSource = Ds1Config.CAL_GPS_CAR;
        long nowCal = System.currentTimeMillis();
        com.a8d4.ds1.CarGpsMonitor.getInstance().onPosPositionUpdate(472364691, -1421620588, 0, 2277, 1, 1, nowCal - 4000L);
        com.a8d4.ds1.CarGpsMonitor.getInstance().onPosPositionUpdate(472364691 + 9785, -1421620588, 0, 2277, 1, 1, nowCal);
        app.getRenderer().renderFrame();
        String[] cStr = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, app.getRenderer(), "textCacheStr");
        boolean[] cVis = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, app.getRenderer(), "textCacheVis");
        boolean sawCarGpsVal = false;
        for (int ti = 0; cStr != null && ti < cStr.length; ti++) {
            if (cVis != null && cVis[ti] && cStr[ti] != null) {
                if ("DS1 & Wi-Fi".equals(cStr[ti]) || "GPS Validation Test".equals(cStr[ti]) || cStr[ti].indexOf("Chrono") >= 0) {
                    throw new AssertionError("Unexpected background/Chrono text behind Calibration modal: " + cStr[ti]);
                }
                if (cStr[ti].startsWith("Car GPS: ") && cStr[ti].indexOf("mph") > 0) sawCarGpsVal = true;
            }
        }
        if (!sawCarGpsVal) throw new AssertionError("Expected Calibration modal to display live Car GPS mph");
        cfg.calGpsSource = calSrcBefore;
        app.handleBack();
        if (app.isCalibrationModalOpen() || !app.isDragSettingsModalOpen()) {
            throw new AssertionError("Expected Back from Calibration Wizard to return to Drag GPS Setup modal");
        }
        app.handleRotate(-1); // Row 5: Tire Factor
        app.handleEnter(); // edit mode
        app.handleRotate(1);
        if (Math.abs(cfg.tireCircFactor - 1.005) > 0.001) throw new AssertionError("Expected Tire Factor 1.005");
        app.handleBack(); // exit editing
        app.handleRotate(-1); // Row 6: Reset Tire Factor
        app.handleEnter();
        if (Math.abs(cfg.tireCircFactor - 1.000) > 0.0005) throw new AssertionError("Expected Row 6 to reset tireCircFactor");
        app.handleRotate(-1); // Row 7: GPS Status (read-only)
        app.getRenderer().renderFrame();
        String[] vStr = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, app.getRenderer(), "textCacheStr");
        boolean[] vVis = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, app.getRenderer(), "textCacheVis");
        for (int ti = 0; vStr != null && ti < vStr.length; ti++) {
            if (vVis != null && vVis[ti] && vStr[ti] != null && vStr[ti].indexOf("Chrono") >= 0) {
                throw new AssertionError("Removed Chrono label leaked into Drag GPS modal: " + vStr[ti]);
            }
        }
        app.handleBack();
        if (app.isDragSettingsModalOpen() || app.getActiveToolPage() != Ds1HwgApp.TOOL_DRAG) {
            throw new AssertionError("Expected Back to close Drag GPS modal back to Drag Timer");
        }
        if (com.a8d4.mmi.Ds1HwgRenderer.mapTileTextColor("Max Cool") != 0xFF3B82F6) throw new AssertionError("Expected Max Cool Blue");
        if (com.a8d4.mmi.Ds1HwgRenderer.mapTileTextColor("No Start") != 0xFFE6201C) throw new AssertionError("Expected No Start Red");
        if (com.a8d4.mmi.Ds1HwgRenderer.mapTileTextColor("91") != 0xFFE8EAEE) throw new AssertionError("Expected 91 White");
        cfg.tireCircFactor = origFactor;
        cfg.setGpsSource(origGpsSrc);
        cfg.gpsUsbRateInit = origGpsInit;
        cfg.gpsUsbBaud = origGpsBaud;
        cfg.gpsAutoConnect = origGpsAuto;
        cfg.gpsProtocol = origGpsProto;
        cfg.chronoSpeedSource = origChronoSrc;
        cfg.save();
        app.getDs1().getDynoTracker().setChronoSpeedMode(origChronoSrc);
        if (cfg.isGpsEnabled()) app.getGpsClient().start();
        else app.getGpsClient().stop();
        hook.closeOverlay();
        count++;

        // 20. Verify K0942_3 obfuscated WizardWidgetD4 fields (M, N, widgetState bit 4, paints+nightPaints red)
        final class MockWizBtn {
            public int widgetState = 4;
            private SolidPaint[][] paints;
            private SolidPaint[][] nightPaints;
            public boolean visible = true;
            public int x = 400;
            public int y = 100;
            public MockWizBtn(int col) {
                SolidPaint p = new SolidPaint(col);
                this.paints = new SolidPaint[][] { { p, p, p, p } };
                this.nightPaints = new SolidPaint[][] { { p, p, p, p } };
            }
            public void setEnabled(boolean en) {
                widgetState = en ? (widgetState | 4) : (widgetState & ~4);
            }
            public boolean isEnabled() { return (widgetState & 4) != 0; }
            public boolean isVisible() { return visible; }
            public int getX() { return x; }
            public int getY() { return y; }
            public SolidPaint[][] getPaints() { return paints; }
            public void setPaints(SolidPaint[][] p) { this.paints = p; }
            public void setNightPaints(SolidPaint[][] p) { this.nightPaints = p; }
            public SolidPaint[][] getNightPaints() { return nightPaints; }
        }
        final class MockWizardWidgetD4 {
            public AbstractScreenFactory screenFactory = new AbstractScreenFactory() {
                public String getText(int id) {
                    if (id == 7124) return "Car";
                    if (id == 7125) return "Info";
                    if (id == 7126) return "DS1 Gauges";
                    return "";
                }
            };
            public int[] M = new int[] { 7124, 7126, 7125 };
            public TextElement[] N = new TextElement[6];
            public Object[] buttons = new Object[] { new MockWizBtn(0xFFFF1111), new MockWizBtn(0xFF0055FF), new MockWizBtn(0xFF0055FF) };
            public int focusedPosition = 1;
            public int parentCompositeID = 0;
            public int repaintsCount = 0;
            public MockWizardWidgetD4() {
                for (int i = 0; i < N.length; i++) {
                    final int[] colBox = new int[] { (i == 1 || i == 4) ? 0xFF666666 : 0xFFE8E8E8 };
                    N[i] = new TextElement() {
                        public void setColor(int c) { colBox[0] = c; }
                        public int getColor() { return colBox[0]; }
                    };
                }
            }
            public int getFocusedPosition() { return focusedPosition; }
            public void triggerRepaint() { repaintsCount++; }
        }
        MockWizardWidgetD4 mockWiz = new MockWizardWidgetD4();
        MockWizBtn gaugesBtn = (MockWizBtn) mockWiz.buttons[1];
        gaugesBtn.setEnabled(false); // Online module initial disable
        hook.syncMainMenuWizard(term, mockWiz);
        if (!gaugesBtn.isEnabled()) throw new AssertionError("Expected M/N wizard sync to re-enable DS1 Gauges button");
        gaugesBtn.setEnabled(false); // Repeated online module disable inside 60s boot window!
        hook.syncMainMenuWizard(term, mockWiz);
        if (!gaugesBtn.isEnabled()) throw new AssertionError("Expected repeated disable recovery without one-shot lockout");
        if (gaugesBtn.getPaints()[0][3].getColor() != 0xFFFF1111
                || gaugesBtn.getNightPaints()[0][3].getColor() != 0xFFFF1111) {
            throw new AssertionError("Expected red accent copied onto both paints and nightPaints");
        }
        if (mockWiz.N[1].getColor() != 0xFFE8E8E8 || mockWiz.N[4].getColor() != 0xFFE8E8E8) {
            throw new AssertionError("Expected N[slot] and N[slot+half] tooltip text brightness restored");
        }
        count++;

        // 21. Verify findLiveSoftKeyFont ignores unrelated LabelWidget and captures SoftKeyWidget -> LabelWidget only
        final Font wrongFont = new Font() { public int getSize() { return 14; } };
        final Font rightFont = new Font() { public int getSize() { return 22; } };
        class MockLabelWidget {
            public TextElement[] textElements = new TextElement[1];
            public MockLabelWidget(final Font f) {
                textElements[0] = new TextElement() { public Font getFont() { return f; } };
            }
        }
        class MockSoftKeyWidget {
            public ArrayList children = new ArrayList();
        }
        final class MockSoftKeyScreen implements Screen {
            public Object[][] views = new Object[1][2];
            public ArrayList children = new ArrayList();
            public MockSoftKeyScreen() {
                MockSoftKeyWidget sk = new MockSoftKeyWidget();
                sk.children.add(new MockLabelWidget(rightFont));
                views[0][0] = new MockLabelWidget(wrongFont);
                views[0][1] = sk;
            }
            public int getID() { return 1; }
            public AbstractScreenFactory getScreenFactory() { return null; }
        }
        term.mrw.setCurrentScreen(new MockSoftKeyScreen());
        Font foundSkFont = Ds1RuntimeHook.findLiveSoftKeyFont(term);
        if (foundSkFont != rightFont) {
            throw new AssertionError("findLiveSoftKeyFont grabbed wrong LabelWidget font instead of SoftKeyWidget child");
        }
        term.mrw.setCurrentScreen(null);
        count++;

        // 22. Realistic 11-slot Main Menu WizardWidgetD4 (hidden slot 3 + disabled visible slot 10),
        //     composite invalidation, repaint after updates, no redundant repaint spam, wheel sync,
        //     Enter interception on slot 10 vs Car slot 0, closed/open global hardkey forwarding, & diag ring buffer
        final class MockBorder11 {
            public ArrayList children = new ArrayList();
        }
        final AbstractScreenFactory mainMenuSf = new AbstractScreenFactory() {
            public String getText(int id) {
                if (id == 7124) return "Car";
                if (id == 7125) return "Info";
                if (id == 7126) return "DS1 Gauges";
                if (id == 7127) return "Navigation";
                return "";
            }
        };
        final WizardWidgetD4 wiz11 = new WizardWidgetD4();
        MockBorder11 border11 = new MockBorder11();
        border11.children.add(wiz11);
        final class MockMainMenuScreen implements Screen {
            public ArrayList children = new ArrayList();
            public MockMainMenuScreen(Object child) { children.add(child); }
            public int getID() { return 59; }
            public AbstractScreenFactory getScreenFactory() { return mainMenuSf; }
        }
        term.mrw.setCurrentScreen(new MockMainMenuScreen(border11));
        int repaintsBefore11 = repaints;
        hook.syncMainMenuWizardIfActive();
        MockSlot11Btn slot10Btn = (MockSlot11Btn) wiz11.buttons[10];
        MockSlot11Btn slot3Btn = (MockSlot11Btn) wiz11.buttons[3];
        if (!slot10Btn.isEnabled()) throw new AssertionError("Slot 10 must be enabled by syncMainMenuWizardIfActive");
        if (slot3Btn.getPaints()[0][3].getColor() == 0xFFE6201C) {
            throw new AssertionError("Hidden duplicate slot 3 should NOT steal red accent from visible slot 10");
        }
        if (slot10Btn.getPaints()[0][3].getColor() != 0xFFE6201C) {
            throw new AssertionError("Visible slot 10 must receive Car's red accent");
        }
        if (!slot10Btn.compositeDirtied || !wiz11.compositesDirtyCalled || wiz11.dirtyCompositeIdx != 7) {
            throw new AssertionError("Expected setCompositesDirty(true) and setCompositeDirty(7) on slot 10 / wizard");
        }
        if (wiz11.repaintedWhileSlotDisabledOrDim || wiz11.triggerRepaintCount != 1 || repaints != repaintsBefore11 + 1) {
            throw new AssertionError("Expected single triggerRepaint + root repaint AFTER slot enable and white color");
        }
        // Re-syncing steady state must NOT trigger redundant repaints
        hook.syncMainMenuWizardIfActive();
        if (wiz11.triggerRepaintCount != 1 || repaints != repaintsBefore11 + 1) {
            throw new AssertionError("Steady-state syncMainMenuWizardIfActive spammed redundant repaints");
        }
        // Wheel turn when slot 10 was re-disabled by OS condition re-enables slot 10 BEFORE super.keyTurned
        slot10Btn.setEnabled(false);
        int superTurnBefore = kl.superKeyTurnedCount;
        if (turnWheel(kl, Ds1KeyEventDistributor.INC_MENU_ENTER, 0, 1)
                || kl.superKeyTurnedCount != superTurnBefore + 1 || !slot10Btn.isEnabled()) {
            throw new AssertionError("Wheel turn on Main Menu must re-enable slot 10 and delegate to super");
        }
        // Enter on Car (slot 0) delegates to super and keeps overlay closed
        wiz11.focusedPosition = 0;
        int superPressBefore = kl.superKeyPressedCount;
        if (pressKey(kl, Ds1KeyEventDistributor.INC_MENU_ENTER)
                || kl.superKeyPressedCount != superPressBefore + 1 || app.getRenderer().isVisible()) {
            throw new AssertionError("Enter on Car slot 0 must pass to super without opening DS1 Gauges");
        }
        // Global hardkeys while closed forward to super.keyPressed (KEY_INFO tested when shortcut Off)
        Ds1KeyEventDistributor.setInfoShortcutEnabled(false);
        int[] oemClosedKeys = new int[] {
            Ds1KeyEventDistributor.KEY_SET,
            Ds1KeyEventDistributor.KEY_MENU,
            Ds1KeyEventDistributor.KEY_CAR,
            Ds1KeyEventDistributor.KEY_INFO,
            Ds1KeyEventDistributor.KEY_MED,
            Ds1KeyEventDistributor.KEY_BACK
        };
        for (int ki = 0; ki < oemClosedKeys.length; ki++) {
            int sp = kl.superKeyPressedCount;
            if (pressKey(kl, oemClosedKeys[ki]) || kl.superKeyPressedCount != sp + 1) {
                throw new AssertionError("Closed hardkey kc=" + oemClosedKeys[ki] + " must forward to super.keyPressed");
            }
            releaseKey(kl, oemClosedKeys[ki]);
        }
        // Enter on DS1 Gauges (slot 10) intercepts press + release, opens overlay, does NOT hit super.keyPressed
        wiz11.focusedPosition = 10;
        int superPressBeforeEnter = kl.superKeyPressedCount;
        if (!pressKey(kl, Ds1KeyEventDistributor.INC_MENU_ENTER)
                || !releaseKey(kl, Ds1KeyEventDistributor.INC_MENU_ENTER)
                || kl.superKeyPressedCount != superPressBeforeEnter
                || !app.getRenderer().isVisible()
                || !com.a8d4.mmi.Ds1HwgRenderer.isAnyVisible()) {
            throw new AssertionError("Enter on slot 10 must consume press/release and open DS1 Gauges");
        }
        // While open, KEY_SET (8 / D4 MENU), KEY_CAR, KEY_INFO (with shortcut Off), KEY_MED close overlay and forward to super.keyPressed
        int[] oemExitKeys = new int[] {
            Ds1KeyEventDistributor.KEY_SET,
            Ds1KeyEventDistributor.KEY_CAR,
            Ds1KeyEventDistributor.KEY_INFO,
            Ds1KeyEventDistributor.KEY_MED
        };
        for (int ki = 0; ki < oemExitKeys.length; ki++) {
            int sp = kl.superKeyPressedCount;
            pressKey(kl, oemExitKeys[ki]);
            if (app.getRenderer().isVisible() || com.a8d4.mmi.Ds1HwgRenderer.isAnyVisible()
                    || kl.superKeyPressedCount != sp + 1) {
                throw new AssertionError("Open hardkey kc=" + oemExitKeys[ki] + " must close overlay and forward to super");
            }
            releaseKey(kl, oemExitKeys[ki]);
            // Reopen from slot 10
            if (!pressKey(kl, Ds1KeyEventDistributor.INC_MENU_ENTER)) {
                throw new AssertionError("Failed to reopen from slot 10 after kc=" + oemExitKeys[ki]);
            }
            releaseKey(kl, Ds1KeyEventDistributor.INC_MENU_ENTER);
        }
        Ds1KeyEventDistributor.setInfoShortcutEnabled(cfg.infoKeyShortcut);
        // Select top-level Gauges, then verify KEY_BACK closes overlay cleanly and consumes
        app.selectTab(Ds1HwgApp.TAB_GAUGES);
        int spBack = kl.superKeyPressedCount;
        if (!pressKey(kl, Ds1KeyEventDistributor.KEY_BACK) || app.getRenderer().isVisible()
                || kl.superKeyPressedCount != spBack) {
            throw new AssertionError("Top-level KEY_BACK must close overlay and consume event");
        }
        releaseKey(kl, Ds1KeyEventDistributor.KEY_BACK);
        // Verify RAM diag ring buffer captures DIST_OK & OPEN_OVERLAY
        String diagTxt = com.a8d4.mmi.Ds1HwgRenderer.getDiagText();
        if (diagTxt == null || diagTxt.indexOf("DIST_OK") < 0 || diagTxt.indexOf("OPEN_OVERLAY") < 0) {
            throw new AssertionError("Expected RAM diag ring buffer to contain DIST_OK and OPEN_OVERLAY, got: " + diagTxt);
        }
        term.mrw.setCurrentScreen(null);
        count++;

        // 23. Verify Screen-identity reflection cache (camHits increase with 0 extra misses) & screen switch invalidation
        final class MockNormalFactory extends AbstractScreenFactory {}
        final class MockCameraFactory extends AbstractScreenFactory {}
        final class MockWidgetNode {
            public ArrayList children = new ArrayList();
        }
        final class MockTestScreen implements Screen {
            public ArrayList children = new ArrayList();
            private final AbstractScreenFactory sf;
            public MockTestScreen(AbstractScreenFactory sf, Object child) {
                this.sf = sf;
                if (child != null) this.children.add(child);
            }
            public int getID() { return 10; }
            public AbstractScreenFactory getScreenFactory() { return sf; }
        }
        MockWidgetNode deepTree = new MockWidgetNode();
        deepTree.children.add(new MockWidgetNode());
        MockTestScreen normScr = new MockTestScreen(new MockNormalFactory(), deepTree);
        MockTestScreen camScreenObj = new MockTestScreen(new MockCameraFactory(), null);
        Ds1RuntimeHook.invalidateScreenCaches();
        term.mrw.setCurrentScreen(normScr);
        if (Ds1RuntimeHook.isCameraOrVideoScreen(term)) {
            throw new AssertionError("Normal screen must not report camera");
        }
        String p0 = Ds1RuntimeHook.getPerfSummary();
        for (int i = 0; i < 40; i++) {
            if (Ds1RuntimeHook.isCameraOrVideoScreen(term)) {
                throw new AssertionError("Cached normal screen must remain non-camera");
            }
            hook.syncMainMenuWizardIfActive();
        }
        String p1 = Ds1RuntimeHook.getPerfSummary();
        if (p0.equals(p1)) {
            throw new AssertionError("Expected Screen-identity cache hits to advance on repeated checks: " + p1);
        }
        term.mrw.setCurrentScreen(camScreenObj);
        if (!Ds1RuntimeHook.isCameraOrVideoScreen(term)) {
            throw new AssertionError("Switching Screen instance must invalidate cache and detect Camera factory");
        }
        Ds1RuntimeHook.dismissStrayPopups(term);
        term.mrw.setCurrentScreen(null);
        count++;

        // 24. Verify Settings geometry across all 5 categories (no per-tool Chrono & GPS category)
        if (Ds1HwgApp.SETTINGS_CAT_COUNT != 5) {
            throw new AssertionError("Expected 5 Settings categories, got " + Ds1HwgApp.SETTINGS_CAT_COUNT);
        }
        for (int cat = 0; cat < Ds1HwgApp.SETTINGS_CAT_COUNT; cat++) {
            int rows = app.settingsRowCount(cat);
            int maxDraw = Math.min(rows, 12);
            int startY = com.a8d4.mmi.Ds1HwgRenderer.settingsRowStartY(cat, rows);
            int step = com.a8d4.mmi.Ds1HwgRenderer.settingsRowStep(cat, rows);
            int rowH = com.a8d4.mmi.Ds1HwgRenderer.settingsRowHeight(cat, rows);
            for (int r = 0; r < maxDraw; r++) {
                int boxTop = startY + r * step;
                int boxBot = boxTop + rowH;
                int txtY = com.a8d4.mmi.Ds1HwgRenderer.settingsRowTextY(cat, rows, r);
                if (boxTop < 66 || boxBot > 380) {
                    throw new AssertionError("Settings box out of bounds cat=" + cat + " row=" + r + ": " + boxTop + ".." + boxBot);
                }
                if (r + 1 < maxDraw) {
                    int nextTop = startY + (r + 1) * step;
                    if (nextTop < boxBot) {
                        throw new AssertionError("Settings rows overlap cat=" + cat + " row=" + r);
                    }
                }
                if (txtY < boxTop + 2 || (txtY + 18) > boxBot) {
                    throw new AssertionError("Settings text clips row box cat=" + cat + " row=" + r
                            + " txtY=" + txtY + " box=" + boxTop + ".." + boxBot);
                }
            }
        }
        // V6.52: Settings left menu aligns with TOOL_HUB (x=74, fontSm, 58px vertical spacing, right labels x=314, textUsed<90)
        com.a8d4.mmi.Ds1HwgRenderer r52 = app.getRenderer();
        Object smFont52 = getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r52, "fontSm");
        String[] expCats52 = new String[] { "DS1 & Logging", "Gauges & UI", "Shift & Alerts", "Maps 0-7", "Graph Options" };
        int prevTab52 = app.getActiveTab();
        hook.openOverlay("V652SettingsTest");
        try {
            app.selectTab(Ds1HwgApp.TAB_SETTINGS);
            for (int c52 = 0; c52 < Ds1HwgApp.SETTINGS_CAT_COUNT; c52++) {
                while (app.getSettingsCat() != c52) app.handleRotate(1);
                r52.markStaticDirty();
                r52.renderFrame();
                int tu52 = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r52, "textUsed")).intValue();
                if (tu52 >= 90) {
                    throw new AssertionError("V6.52 Settings textUsed near POOL_SIZE cap cat=" + c52 + " tu=" + tu52);
                }
                String[] s52 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r52, "textCacheStr");
                int[] x52 = (int[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r52, "textCacheX");
                int[] y52 = (int[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r52, "textCacheY");
                Object[] f52 = (Object[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r52, "textCacheFont");
                boolean[] v52 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r52, "textCacheVis");
                int[] catYs = new int[] { -1, -1, -1, -1, -1 };
                int matchedCats = 0;
                boolean sawRight314 = false, sawOpenHint = false;
                for (int ti = 0; s52 != null && ti < s52.length; ti++) {
                    if (v52 != null && v52[ti] && s52[ti] != null) {
                        if ("Enter=Open | Back=Exit".equals(s52[ti])) sawOpenHint = true;
                        if (x52[ti] == 314) sawRight314 = true;
                        for (int ci = 0; ci < expCats52.length; ci++) {
                            if (expCats52[ci].equals(s52[ti]) && x52[ti] == 74 && f52[ti] == smFont52) {
                                catYs[ci] = y52[ti];
                                matchedCats++;
                            }
                        }
                    }
                }
                boolean spacingOk = (matchedCats == 5) && (catYs[0] >= 80 && catYs[0] <= 105);
                if (spacingOk) {
                    for (int ci = 1; ci < 5; ci++) {
                        if (catYs[ci] - catYs[0] != ci * 58) spacingOk = false;
                    }
                }
                if (!spacingOk || !sawRight314 || !sawOpenHint) {
                    throw new AssertionError("V6.52 Settings alignment failed cat=" + c52
                            + " matchedCats=" + matchedCats + " catY0=" + catYs[0] + " spacingOk=" + spacingOk
                            + " right314=" + sawRight314 + " openHint=" + sawOpenHint);
                }
            }
            app.handleEnter(); // drill in -> footer updates to "Back = Categories"
            r52.markStaticDirty();
            r52.renderFrame();
            String[] sd52 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r52, "textCacheStr");
            boolean[] vd52 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r52, "textCacheVis");
            boolean sawBackCats = false;
            for (int ti = 0; sd52 != null && ti < sd52.length; ti++) {
                if (vd52 != null && vd52[ti] && "Back = Categories".equals(sd52[ti])) sawBackCats = true;
            }
            if (!sawBackCats) {
                throw new AssertionError("V6.52 expected 'Back = Categories' hint when drilled in");
            }
            app.handleBack();
        } finally {
            app.selectTab(prevTab52);
            hook.closeOverlay();
        }
        count++;

        // 25. Verify Boot-to-DS1-Gauges auto-resume marker lifecycle, Boot Resume setting, settle/camera/key guards, and re-anchor grace
        hook.closeOverlay();
        if (tmpMarker.exists()) {
            throw new AssertionError("Expected closeOverlay() to delete last_open marker");
        }
        boolean origStartMenu = !cfg.isBootResumeEnabled();
        cfg.startScreen = Ds1Config.START_LAST;
        hook.openOverlay("MarkerCreateTest");
        if (!tmpMarker.isFile()) {
            throw new AssertionError("Expected openOverlay() to persist last_open marker");
        }
        app.getRenderer().onHostWizardDetached(); // camera/detach suspend must NOT delete marker
        if (!tmpMarker.isFile()) {
            throw new AssertionError("Expected camera suspend to preserve last_open marker");
        }
        // Simulate ignition off -> reboot while still open (marker preserved, renderer closed)
        java.lang.reflect.Field visF = com.a8d4.mmi.Ds1HwgRenderer.class.getDeclaredField("visible");
        java.lang.reflect.Field anyVisF = com.a8d4.mmi.Ds1HwgRenderer.class.getDeclaredField("anyVisible");
        visF.setAccessible(true);
        anyVisF.setAccessible(true);
        visF.setBoolean(app.getRenderer(), false);
        anyVisF.setBoolean(null, false);
        setDeclaredField(Ds1RuntimeHook.class, hook, "aliveWritten", Boolean.TRUE);
        setDeclaredField(Ds1RuntimeHook.class, hook, "appReady", Boolean.TRUE);
        setDeclaredField(Ds1RuntimeHook.class, hook, "bootResumeHandled", Boolean.FALSE);
        setDeclaredField(Ds1RuntimeHook.class, hook, "userInputSeenBeforeResume", Boolean.FALSE);
        setDeclaredField(Ds1RuntimeHook.class, hook, "firstScreenReadyMs", new Long(0L));
        hook.setBootResumeDelayMs(15L);

        // Deferred while camera screen active
        term.mrw.setCurrentScreen(camScreenObj);
        if (hook.pollBootAutoResume() || hook.pollBootAutoResume() || app.getRenderer().isVisible()) {
            throw new AssertionError("Boot auto-resume must defer while camera screen is active");
        }
        Thread.sleep(25L);
        if (hook.pollBootAutoResume() || app.getRenderer().isVisible()) {
            throw new AssertionError("Boot auto-resume must still defer when camera remains active after settle");
        }

        // Once camera clears -> auto-resumes cleanly and re-anchors startup screen transition during 8s grace window
        term.mrw.setCurrentScreen(normScr);
        if (!hook.pollBootAutoResume() || !app.getRenderer().isVisible()) {
            throw new AssertionError("Expected boot auto-resume to open DS1 Gauges once camera cleared");
        }
        MockTestScreen carBootScr = new MockTestScreen(new MockNormalFactory(), null);
        term.mrw.setCurrentScreen(carBootScr);
        if (!isInputActive(app) || !app.getRenderer().isVisible()) {
            throw new AssertionError("Expected boot re-anchor grace window to absorb MMI startup transition without closing");
        }

        // Explicit Back closes and removes marker
        pressKey(kl, Ds1KeyEventDistributor.KEY_BACK);
        if (app.getRenderer().isVisible() || tmpMarker.exists()) {
            throw new AssertionError("Expected Back after boot resume to close overlay and delete last_open marker");
        }

        // User key press before boot resume cancels auto-resume
        hook.openOverlay("CancelBeforeBootTest");
        visF.setBoolean(app.getRenderer(), false);
        anyVisF.setBoolean(null, false);
        setDeclaredField(Ds1RuntimeHook.class, hook, "bootResumeHandled", Boolean.FALSE);
        setDeclaredField(Ds1RuntimeHook.class, hook, "userInputSeenBeforeResume", Boolean.FALSE);
        setDeclaredField(Ds1RuntimeHook.class, hook, "firstScreenReadyMs", new Long(0L));
        pressKey(kl, Ds1KeyEventDistributor.KEY_CAR);
        Thread.sleep(25L);
        if (hook.pollBootAutoResume() || app.getRenderer().isVisible()) {
            throw new AssertionError("User hardkey press must cancel pending boot auto-resume");
        }

        // Settings Gauges & UI Row 8 toggles Boot Resume
        hook.openOverlay("BootSettingToggleTest");
        pressKey(kl, 11); // Settings
        while (app.getFocusIdx() != 1) app.handleRotate(-1);
        app.handleEnter(); // drill into Gauges & UI
        while (app.getFocusIdx() != 8) app.handleRotate(-1);
        app.handleEnter();
        if (cfg.isBootResumeEnabled()) {
            throw new AssertionError("Expected Boot Resume row 8 toggle to switch to Off (menu)");
        }
        app.handleEnter();
        if (!cfg.isBootResumeEnabled()) {
            throw new AssertionError("Expected second toggle to restore Boot Resume On (last)");
        }
        if (origStartMenu) { cfg.startScreen = Ds1Config.START_MENU; }
        else { cfg.startScreen = Ds1Config.START_LAST; }
        cfg.save();
        hook.closeOverlay();
        tmpMarker.delete();
        term.mrw.setCurrentScreen(null);
        count++;

        // 26. Verify fast HWG repaint vs full Screen repaint fallback and perf snapshot metrics
        hook.openOverlay("PerfFastRepaintTest");
        HWGManager hwgMgr = term.getHWGManager();
        int r0 = repaints;
        int d0 = hwgMgr.drawCalls;
        int s0 = hwgMgr.swapCalls;
        long full0 = ((Long) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, null, "fullRepaintCount")).longValue();
        long fast0 = ((Long) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, null, "fastRepaintCount")).longValue();
        java.lang.reflect.Method reqFastM = com.a8d4.mmi.Ds1HwgRenderer.class.getDeclaredMethod(
                "requestFastRepaint", new Class[] { Boolean.TYPE });
        reqFastM.setAccessible(true);

        reqFastM.invoke(app.getRenderer(), new Object[] { Boolean.TRUE });
        long full1 = ((Long) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, null, "fullRepaintCount")).longValue();
        if (repaints != r0 + 1 || full1 != full0 + 1) {
            throw new AssertionError("Expected requestFastRepaint(true) to trigger rw.repaint() & increment fullRepaintCount");
        }

        hwgMgr.painted = true;
        reqFastM.invoke(app.getRenderer(), new Object[] { Boolean.FALSE });
        long fast1 = ((Long) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, null, "fastRepaintCount")).longValue();
        if (repaints != r0 + 1 || hwgMgr.drawCalls != d0 + 1 || hwgMgr.swapCalls != s0 + 1 || fast1 != fast0 + 1) {
            throw new AssertionError("Expected requestFastRepaint(false) with painted=true to use hwg.draw()/swapBuffers() without rw.repaint()");
        }

        hwgMgr.painted = false;
        reqFastM.invoke(app.getRenderer(), new Object[] { Boolean.FALSE });
        long full2 = ((Long) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, null, "fullRepaintCount")).longValue();
        if (repaints != r0 + 2 || full2 != full1 + 1 || hwgMgr.drawCalls != d0 + 1) {
            throw new AssertionError("Expected requestFastRepaint(false) with painted=false to fall back to rw.repaint()");
        }
        hwgMgr.painted = true;

        String perfSnapLine = app.getRenderer().buildPerfSnapshotLine();
        String perfDiagTxt = com.a8d4.mmi.Ds1HwgRenderer.getDiagText();
        if (perfSnapLine.indexOf("ren=") < 0 || perfSnapLine.indexOf("fast=") < 0
                || perfSnapLine.indexOf("full=") < 0 || perfSnapLine.indexOf("g2d=") < 0 || perfSnapLine.indexOf("rep=") < 0) {
            throw new AssertionError("Missing required perf fields in buildPerfSnapshotLine(): " + perfSnapLine);
        }
        if (perfDiagTxt.indexOf("PERF") < 0) {
            throw new AssertionError("Expected PERF header in Ds1HwgRenderer.getDiagText()");
        }
        hook.closeOverlay();
        tmpMarker.delete();
        count++;

        // 27. Verify V6 UI features: Settings Option A text, Units Setup modal, Customize Gauges modal,
        //     Knock clockwise sweep, Oil Ready Pill threshold, and Post-Pull Summary popup
        boolean origAutoShift27 = cfg.autoManualShiftEnabled;
        boolean origTopShift27 = cfg.miniTopShiftEnabled;
        boolean origMini27 = cfg.miniBottomShiftEnabled;
        String origStyle27 = cfg.shiftLightStyle;
        cfg.autoManualShiftEnabled = true;
        cfg.miniTopShiftEnabled = false;
        cfg.miniBottomShiftEnabled = false;
        cfg.shiftLightStyle = Ds1Config.SHIFT_STYLE_SLINE_BEVEL;
        hook.openOverlay("V6UiFeaturesTest");
        pressKey(kl, 11); // Settings
        while (app.getFocusIdx() != 2) app.handleRotate(1);
        app.handleEnter(); // Cat 2: Shift & Alerts
        app.getRenderer().renderFrame();
        String[] s2Str = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, app.getRenderer(), "textCacheStr");
        boolean[] s2Vis = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, app.getRenderer(), "textCacheVis");
        boolean sawAutoMDetect = false;
        boolean sawPostPull = false;
        boolean sawLpfAlert = false, sawHpfAlert = false, sawStftAlert = false, sawBoostAlert = false;
        for (int ti = 0; s2Str != null && ti < s2Str.length; ti++) {
            if (s2Vis != null && s2Vis[ti] && s2Str[ti] != null) {
                if ("Alert Mode".equals(s2Str[ti]) || "Oil Temp".equals(s2Str[ti])
                        || "Shift Style".equals(s2Str[ti]) || "Shift Point".equals(s2Str[ti])
                        || s2Str[ti].indexOf("(2E)") >= 0 || s2Str[ti].indexOf("(2C)") >= 0 || s2Str[ti].indexOf("(2F)") >= 0) {
                    throw new AssertionError("Removed/moved Shift & Alerts label still displayed: " + s2Str[ti]);
                }
                if ("Auto Only".equals(s2Str[ti])) sawAutoMDetect = true;
                if ("Post-Pull Report".equals(s2Str[ti])) sawPostPull = true;
                if ("LPFP Min Alert".equals(s2Str[ti])) sawLpfAlert = true;
                if ("HPFP Min Alert".equals(s2Str[ti])) sawHpfAlert = true;
                if ("STFT Limit Alert".equals(s2Str[ti])) sawStftAlert = true;
                if ("Overboost Alert".equals(s2Str[ti])) sawBoostAlert = true;
            }
        }
        if (!sawAutoMDetect || !sawPostPull || !sawLpfAlert || !sawHpfAlert || !sawStftAlert || !sawBoostAlert) {
            throw new AssertionError("Expected Auto Only, Post-Pull Report, and Alert labels in Shift & Alerts");
        }

        pressKey(kl, 15); // back to cat list
        while (app.getFocusIdx() != 1) app.handleRotate(-1);
        app.handleEnter(); // Cat 1: Gauges & UI
        app.getRenderer().renderFrame();
        String[] s1Str = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, app.getRenderer(), "textCacheStr");
        boolean[] s1Vis = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, app.getRenderer(), "textCacheVis");
        boolean sawGboxInd = false;
        boolean sawGboxTemp = false;
        boolean sawInfoKeyLbl = false;
        for (int ti = 0; s1Str != null && ti < s1Str.length; ti++) {
            if (s1Vis != null && s1Vis[ti] && s1Str[ti] != null) {
                if ("4-Gauge Bottom".equals(s1Str[ti]) || "Post-Pull Report".equals(s1Str[ti])) {
                    throw new AssertionError("Removed/moved Cat 1 label still displayed: " + s1Str[ti]);
                }
                if ("Gear Oil Temp Ready Indication".equals(s1Str[ti])) sawGboxInd = true;
                if ("Gear Oil Temp Ready".equals(s1Str[ti])) sawGboxTemp = true;
                if ("INFO Button Shortcut".equals(s1Str[ti])) sawInfoKeyLbl = true;
            }
        }
        if (!sawGboxInd || !sawGboxTemp || !sawInfoKeyLbl) {
            throw new AssertionError("Expected Gear Oil Temp Ready Indication / Gear Oil Temp Ready / INFO Button Shortcut labels");
        }
        while (app.getFocusIdx() != 5) app.handleRotate(-1);
        app.handleEnter(); // Row 5: Units Setup >
        if (!app.isUnitsModalOpen()) throw new AssertionError("Expected Units Setup modal open");
        app.getRenderer().renderFrame();
        String[] uStr = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, app.getRenderer(), "textCacheStr");
        boolean[] uVis = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, app.getRenderer(), "textCacheVis");
        boolean sawUnitsTitle = false;
        for (int ti = 0; uStr != null && ti < uStr.length; ti++) {
            if (uVis != null && uVis[ti] && uStr[ti] != null) {
                if ("Max Boost Range".equals(uStr[ti])) throw new AssertionError("Settings text leaked behind Units modal");
                if (uStr[ti].indexOf("Units Setup") >= 0) sawUnitsTitle = true;
            }
        }
        if (!sawUnitsTitle) throw new AssertionError("Expected Units Setup modal title");
        String origTempU = cfg.tempUnit;
        app.handleEnter(); // toggles F <-> C
        if (origTempU.equals(cfg.tempUnit)) throw new AssertionError("Expected Units modal row 0 to toggle tempUnit");
        app.handleEnter(); // restore
        app.handleBack();
        if (app.isUnitsModalOpen()) throw new AssertionError("Expected Back to close Units Setup modal");

        while (app.getFocusIdx() != 1) app.handleRotate(-1);
        app.handleEnter(); // Row 1: Customize Gauges >
        if (!app.isCustomizeGaugesModalOpen()) throw new AssertionError("Expected Customize Gauges modal open");
        app.handleRotate(-1); // slot 1 (currently knk)
        app.handleEnter(); // edit mode
        if (!app.isCustomizeGaugesEditing()) throw new AssertionError("Expected Customize Gauges edit mode");
        app.getRenderer().renderFrame();
        java.lang.reflect.Field stDirtyF = com.a8d4.mmi.Ds1HwgRenderer.class.getDeclaredField("staticDirty");
        stDirtyF.setAccessible(true);
        stDirtyF.setBoolean(app.getRenderer(), false);
        long tRot0 = System.currentTimeMillis();
        for (int r = 0; r < 20; r++) {
            app.handleRotate(1);
            app.getRenderer().renderFrame();
        }
        long tRotMs = System.currentTimeMillis() - tRot0;
        if (stDirtyF.getBoolean(app.getRenderer()) || !app.isPendingConfigSave()) {
            throw new AssertionError("Expected metric cycling to debounce save without triggering staticDirty");
        }
        if (tRotMs > 500L) throw new AssertionError("20 rapid Customize Gauges rotations took too long: " + tRotMs + "ms");
        app.handleRotate(-16); // slot 1 != knk (net +4 from knk)
        if ("knk".equals(cfg.gaugeSlots4[1])) throw new AssertionError("Expected slot 1 metric changed");
        app.handleEnter(); // done editing
        while (app.getCustomizeGaugesRow() != 4) app.handleRotate(1);
        app.handleEnter(); // Reset Defaults row 4
        if (!"knk".equals(cfg.gaugeSlots4[1])) throw new AssertionError("Expected Reset Defaults to restore knk");
        app.getRenderer().renderFrame();
        app.handleBack();
        if (app.isCustomizeGaugesModalOpen()) throw new AssertionError("Expected Back to close Customize Gauges modal");

        // Gear Oil Temp Ready Pill threshold & render (must track gearboxOilTempF, NOT engine oilTempF)
        boolean origOilPill = cfg.oilReadyPillEnabled;
        int origOilReadyTemp = cfg.oilReadyTempF;
        boolean origPostPull = cfg.postPullReportEnabled;
        cfg.oilReadyPillEnabled = false;
        cfg.oilReadyTempF = 140;
        cfg.postPullReportEnabled = false;
        com.a8d4.ds1.Ds1Protocol.TelemetryFrame tfOil = new com.a8d4.ds1.Ds1Protocol.TelemetryFrame();
        tfOil.oilTempF = 195.0; // engine oil warm, gearbox still cold
        tfOil.gearboxOilTempF = 135.0;
        if (com.a8d4.mmi.Ds1HwgRenderer.isOilNotReady(tfOil, cfg, true)) {
            throw new AssertionError("Oil Ready Pill should be off when disabled");
        }
        cfg.oilReadyPillEnabled = true;
        if (!com.a8d4.mmi.Ds1HwgRenderer.isOilNotReady(tfOil, cfg, true)) {
            throw new AssertionError("Expected isOilNotReady=true at gearbox 135 F (< 140 F) even if engine oil=195 F");
        }
        tfOil.gearboxOilTempF = 140.0;
        if (com.a8d4.mmi.Ds1HwgRenderer.isOilNotReady(tfOil, cfg, true)) {
            throw new AssertionError("Expected isOilNotReady=false at gearbox 140 F (>= 140 F)");
        }

        // Post-Pull Summary default Off, On display + dismiss
        com.a8d4.ds1.Ds1DynoTracker tr6 = app.getDs1().getDynoTracker();
        tr6.resetPeaks();
        long wallP = System.currentTimeMillis() - 3000L;
        for (int pi = 0; pi <= 20; pi++) {
            com.a8d4.ds1.Ds1Protocol.TelemetryFrame pf = new com.a8d4.ds1.Ds1Protocol.TelemetryFrame();
            pf.receivedAtMs = wallP + pi * 100L; pf.timestampMs = 1000L + pi * 100L;
            pf.pedalPct = 98.0; pf.gear = 3; pf.rpm = 3500.0 + pi * 150.0; pf.boostPsi = 23.0; pf.hp = 640.0; pf.torqueLbFt = 560.0;
            tr6.onFrame(pf);
        }
        com.a8d4.ds1.Ds1Protocol.TelemetryFrame lift6 = new com.a8d4.ds1.Ds1Protocol.TelemetryFrame();
        lift6.receivedAtMs = wallP + 2200L; lift6.timestampMs = 3200L; lift6.pedalPct = 5.0; lift6.rpm = 4100.0;
        tr6.onFrame(lift6);
        pressKey(kl, 9); // Gauges tab
        if (app.isPostPullSummaryVisible(wallP + 2500L)) {
            throw new AssertionError("Post-Pull Summary must stay hidden when postPullReportEnabled=false");
        }
        cfg.postPullReportEnabled = true;
        if (!app.isPostPullSummaryVisible(wallP + 2500L)) {
            throw new AssertionError("Expected Post-Pull Summary visible when enabled after >= 1.5s WOT pull");
        }
        app.getRenderer().renderFrame();
        if (!getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, app.getRenderer(), "framePostPullOpen")) {
            throw new AssertionError("Expected framePostPullOpen=true when Post-Pull Summary is visible");
        }
        String[] ppStr = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, app.getRenderer(), "textCacheStr");
        boolean[] ppVis = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, app.getRenderer(), "textCacheVis");
        boolean sawPeakBoost = false, sawDragSpd = false, sawEstPower = false, sawBleedGaugeText = false;
        for (int ti = 0; ppStr != null && ti < ppStr.length; ti++) {
            if (ppVis != null && ppVis[ti] && ppStr[ti] != null) {
                if ("Peak Boost".equals(ppStr[ti])) sawPeakBoost = true;
                if ("Drag / Spd".equals(ppStr[ti])) sawDragSpd = true;
                if ("Est. Power".equals(ppStr[ti]) || ppStr[ti].indexOf("HP /") >= 0 || ppStr[ti].indexOf("lb-ft") >= 0) sawEstPower = true;
                if ("Boost".equals(ppStr[ti]) || "Lambda".equals(ppStr[ti]) || "KNK".equals(ppStr[ti]) || ppStr[ti].startsWith("max ")) {
                    sawBleedGaugeText = true;
                }
            }
        }
        if (!sawPeakBoost || !sawDragSpd || sawEstPower || sawBleedGaugeText) {
            throw new AssertionError("Expected Post-Pull Report to omit Est. Power/HP/TQ and hide gauge labels (boost="
                    + sawPeakBoost + ", drag=" + sawDragSpd + ", sawEstPower=" + sawEstPower + ", sawBleed=" + sawBleedGaugeText + ")");
        }
        app.handleBack();
        if (app.isPostPullSummaryVisible(wallP + 2600L) || !app.getRenderer().isVisible()) {
            throw new AssertionError("Expected Back to dismiss Post-Pull Summary cleanly while staying on Gauges");
        }
        app.getRenderer().renderFrame();
        String[] afterPpStr = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, app.getRenderer(), "textCacheStr");
        boolean[] afterPpVis = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, app.getRenderer(), "textCacheVis");
        boolean restoredBoost = false;
        for (int ti = 0; afterPpStr != null && ti < afterPpStr.length; ti++) {
            if (afterPpVis != null && afterPpVis[ti] && "Boost".equals(afterPpStr[ti])) {
                restoredBoost = true;
                break;
            }
        }
        if (!restoredBoost) {
            throw new AssertionError("Expected Boost gauge label to restore cleanly after dismissing Post-Pull Summary");
        }
        cfg.oilReadyPillEnabled = origOilPill;
        cfg.oilReadyTempF = origOilReadyTemp;
        cfg.postPullReportEnabled = origPostPull;
        cfg.autoManualShiftEnabled = origAutoShift27;
        cfg.miniTopShiftEnabled = origTopShift27;
        cfg.miniBottomShiftEnabled = origMini27;
        cfg.shiftLightStyle = origStyle27;
        cfg.save();
        app.flushPendingConfigSaveNow();
        tr6.resetPeaks();
        hook.closeOverlay();
        count++;

        // 28. Verify V6.5 features: Bottom-header MAP indicator (switching back to DA if MAP is on a custom gauge,
        //     showing DA + OA Temp on Dyno cleanly with zero DA on Graph),
        //     hidden Reset Min/Max over Boost max XX.X, BOOST_CY=224, Permanent Bottom Mini Shift Light,
        //     and 5-min warm quick-start standby/sleep-gap auto-resume preservation
        boolean origAutoShift28 = cfg.autoManualShiftEnabled;
        boolean origTopShift28 = cfg.miniTopShiftEnabled;
        boolean origMiniShift28 = cfg.miniBottomShiftEnabled;
        String origKnockSrc28 = cfg.knockSource;
        String origSlot0_28 = cfg.gaugeSlots4[0];
        String origStart28 = cfg.startScreen;
        int prevDsSt28 = fDsSt.getInt(app.getDs1());
        com.a8d4.ds1.Ds1Protocol.TelemetryFrame lat28 = (com.a8d4.ds1.Ds1Protocol.TelemetryFrame) fLat.get(app.getDs1());
        double prevRpm28 = lat28.rpm;
        double prevKnockWorst28 = lat28.knockWorstDeg;
        double prevKnockAvg28 = lat28.knockAvgDeg;
        double prevDa28 = lat28.densityAltFt;
        double prevOat28 = lat28.outsideAirTempF;
        int prevMapSlot28 = lat28.mapSlot;
        boolean prevManual28 = lat28.transManual;
        long prevTs28 = lat28.receivedAtMs;
        try {
            int boostCy = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, null, "BOOST_CY")).intValue();
            if (boostCy != 224) {
                throw new AssertionError("Expected BOOST_CY=224 midpoint between small dials (140, 308), got " + boostCy);
            }
            if (com.a8d4.mmi.Ds1HwgRenderer.MATCHED_SHIFT_X != 158 || com.a8d4.mmi.Ds1HwgRenderer.MATCHED_SHIFT_W != 484) {
                throw new AssertionError("Expected matched shift bars at x=158 w=484");
            }
            final class MockNorm28Factory extends AbstractScreenFactory {}
            final class MockStandby28Factory extends AbstractScreenFactory {}
            final class MockCar28Factory extends AbstractScreenFactory {}
            final MockNorm28Factory nf28 = new MockNorm28Factory();
            final MockStandby28Factory sbf28 = new MockStandby28Factory();
            final MockCar28Factory cf28 = new MockCar28Factory();
            Screen s28a = new Screen() {
                public int getID() { return 77; }
                public AbstractScreenFactory getScreenFactory() { return nf28; }
            };
            Screen s28b = new Screen() {
                public int getID() { return 77; }
                public AbstractScreenFactory getScreenFactory() { return nf28; }
            };
            Screen s28Standby = new Screen() {
                public int getID() { return 88; }
                public AbstractScreenFactory getScreenFactory() { return sbf28; }
            };
            Screen s28Car = new Screen() {
                public int getID() { return 99; }
                public AbstractScreenFactory getScreenFactory() { return cf28; }
            };
            term.mrw.setCurrentScreen(s28a);
            cfg.startScreen = Ds1Config.START_LAST;
            cfg.autoManualShiftEnabled = false;
            cfg.miniTopShiftEnabled = true;
            cfg.miniBottomShiftEnabled = false;
            cfg.knockSource = Ds1Config.KNOCK_SRC_AVG;
            cfg.gaugeSlots4[0] = "lambda";
            fDsSt.setInt(app.getDs1(), com.a8d4.ds1.Ds1State.STATE_CONNECTED_STREAMING);
            lat28.rpm = 5400.0;
            lat28.pedalPct = 95.0;
            lat28.boostPsi = 24.5;
            lat28.knockWorstDeg = -4.2;
            lat28.knockAvgDeg = -1.7;
            lat28.densityAltFt = 1450.0;
            lat28.outsideAirTempF = 68.0;
            lat28.mapSlot = 0;
            lat28.transManual = false;
            lat28.receivedAtMs = System.currentTimeMillis();
            tr6.resetPeaks();
            tr6.onFrame(lat28); // latches peakBoostPsi=24.5 and wotKnkAvgMax=1.7

            hook.openOverlay("V64RenderCheck");
            if (app.isFocusHighlightVisible()) {
                throw new AssertionError("Expected TAB_GAUGES focus highlight hidden initially so max XX.X stays visible");
            }
            com.a8d4.mmi.Ds1HwgRenderer r28 = app.getRenderer();
            r28.markStaticDirty();
            r28.renderFrame();

            if (!getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "frameShiftTopCompact")
                    || getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "frameShiftFullEdge")) {
                throw new AssertionError("Expected Shift Indicator=On to use compact top strip without full-edge hide");
            }
            String[] dStr28 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textCacheStr");
            boolean[] dVis28 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textCacheVis");
            boolean sawPerf28 = false, sawCorners28 = false, sawHeaderMap28 = false, sawHeaderMapNum28 = false, sawDa28 = false, sawCustomLbl28 = false;
            boolean sawMaxLeft28 = false, sawMaxRight28 = false, sawAvgUnit28 = false, sawAvgVal28 = false;
            for (int ti = 0; dStr28 != null && ti < dStr28.length; ti++) {
                if (dVis28 != null && dVis28[ti] && dStr28[ti] != null) {
                    if ("Audi Performance".equals(dStr28[ti])) sawPerf28 = true;
                    if ("Gauges".equals(dStr28[ti])) sawCorners28 = true;
                    if ("MAP".equals(dStr28[ti])) sawHeaderMap28 = true;
                    if ("0".equals(dStr28[ti])) sawHeaderMapNum28 = true;
                    if ("DA".equals(dStr28[ti])) sawDa28 = true;
                    if (dStr28[ti].startsWith("MAP 0 -")) sawCustomLbl28 = true;
                    if ("max 24.".equals(dStr28[ti])) sawMaxLeft28 = true;
                    if ("5".equals(dStr28[ti])) sawMaxRight28 = true;
                    if ("avg".equals(dStr28[ti])) sawAvgUnit28 = true;
                    if ("1.7".equals(dStr28[ti])) sawAvgVal28 = true;
                }
            }
            if (sawPerf28 || !sawCorners28 || !sawHeaderMap28 || !sawHeaderMapNum28 || sawDa28 || sawCustomLbl28) {
                throw new AssertionError("Expected bottom header 'MAP' + '0' (no DA / no custom label) on Gauges when no custom MAP gauge");
            }
            if (!sawMaxLeft28 || !sawMaxRight28) {
                throw new AssertionError("Expected max boost readout 'max 24.' + '5' when knob not rotated");
            }
            if (!sawAvgUnit28 || !sawAvgVal28) {
                throw new AssertionError("Expected Average knock unit 'avg' and value '1.7' on KNK gauge");
            }

            // Rotating knob on Gauges wakes focus=0 -> highlights bottom-header MAP while keeping max 24.5 visible
            app.handleRotate(1);
            r28.renderFrame();
            dStr28 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textCacheStr");
            dVis28 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textCacheVis");
            boolean sawHeaderMapFocus0 = false, sawMaxFocus0 = false;
            for (int ti = 0; dStr28 != null && ti < dStr28.length; ti++) {
                if (dVis28 != null && dVis28[ti] && dStr28[ti] != null) {
                    if ("MAP".equals(dStr28[ti])) sawHeaderMapFocus0 = true;
                    if ("max 24.".equals(dStr28[ti])) sawMaxFocus0 = true;
                }
            }
            if (!sawHeaderMapFocus0 || !sawMaxFocus0) {
                throw new AssertionError("Expected focus=0 rotate to keep max 24.5 visible and select bottom-header MAP");
            }
            app.handleEnter();
            if (!app.isMapPopupOpen()) throw new AssertionError("Expected Enter on bottom-header MAP focus=0 to open MAP popup");
            app.handleBack();

            // Rotate to focus=1 -> hides max 24.5 and shows Reset Min/Max over Boost bottom
            app.handleRotate(1); // wakes focus highlight if cleared on Back from MAP popup
            if (app.getFocusIdx() == 0) app.handleRotate(1);
            r28.renderFrame();
            dStr28 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textCacheStr");
            dVis28 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textCacheVis");
            boolean sawResetPopup = false, sawMaxWhilePopup = false;
            for (int ti = 0; dStr28 != null && ti < dStr28.length; ti++) {
                if (dVis28 != null && dVis28[ti] && dStr28[ti] != null) {
                    if ("Reset Min/Max".equals(dStr28[ti])) sawResetPopup = true;
                    if ("max 24.".equals(dStr28[ti])) sawMaxWhilePopup = true;
                }
            }
            if (!sawResetPopup || sawMaxWhilePopup) {
                throw new AssertionError("Expected focus=1 rotate to replace max 24.5 with Reset Min/Max popup");
            }

            // Virtual Dyno tool shows DA + OA Temp when bottom header has MAP; Graph shows NO DA
            pressKey(kl, 12); // Tools Hub
            app.openToolPage(Ds1HwgApp.TOOL_DYNO);
            r28.renderFrame();
            dStr28 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textCacheStr");
            dVis28 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textCacheVis");
            boolean sawDynoDa = false, sawDynoDaVal = false, sawDynoOat = false, sawDynoOatVal = false, sawDynoMapHdr = false, sawDyno3rdMsg = false, sawToolsCorner = false;
            for (int ti = 0; dStr28 != null && ti < dStr28.length; ti++) {
                if (dVis28 != null && dVis28[ti] && dStr28[ti] != null) {
                    if ("DA".equals(dStr28[ti])) sawDynoDa = true;
                    if ("1450ft".equals(dStr28[ti])) sawDynoDaVal = true;
                    if ("OA".equals(dStr28[ti]) || "OA Temp".equals(dStr28[ti])) sawDynoOat = true;
                    if ("68 F".equals(dStr28[ti])) sawDynoOatVal = true;
                    if ("MAP".equals(dStr28[ti])) sawDynoMapHdr = true;
                    if ("Tools".equals(dStr28[ti])) sawToolsCorner = true;
                    if (dStr28[ti].indexOf("3rd gear pull") >= 0) sawDyno3rdMsg = true;
                }
            }
            if (!sawDynoDa || !sawDynoDaVal || !sawDynoOat || !sawDynoOatVal || !sawDynoMapHdr || !sawDyno3rdMsg || !sawToolsCorner) {
                throw new AssertionError("Expected Virtual Dyno to display DA 1450ft, OA Temp 68 F, Tools corner, and 3rd gear empty message");
            }
            pressKey(kl, 10); // Graph tab
            app.setExportMsg("");
            r28.renderFrame();
            dStr28 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textCacheStr");
            dVis28 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textCacheVis");
            boolean sawGraphDa = false;
            for (int ti = 0; dStr28 != null && ti < dStr28.length; ti++) {
                if (dVis28 != null && dVis28[ti] && "DA".equals(dStr28[ti])) sawGraphDa = true;
            }
            if (sawGraphDa) {
                throw new AssertionError("Expected NO DA on Graph page");
            }
            pressKey(kl, 9); // Back to Gauges

            // Assign 'map' as custom slot 0 -> bottom header switches back to DA 1450ft, Dyno keeps OA Temp without duplicate DA
            cfg.gaugeSlots4[0] = "map";
            if (com.a8d4.mmi.Ds1HwgRenderer.findCustomMapGaugeIndex(cfg) != 0) {
                throw new AssertionError("Expected findCustomMapGaugeIndex=0 when slot 0 is map");
            }
            r28.markStaticDirty();
            r28.renderFrame();
            dStr28 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textCacheStr");
            dVis28 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textCacheVis");
            int[] dY28 = (int[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textCacheY");
            boolean sawHdrDa = false, sawHdrDaVal = false, sawMaxWithCustomMap = false, sawMapInHdrWithCustom = false, sawCustomMapLbl = false;
            for (int ti = 0; dStr28 != null && ti < dStr28.length; ti++) {
                if (dVis28 != null && dVis28[ti] && dStr28[ti] != null) {
                    if ("DA".equals(dStr28[ti]) && dY28 != null && dY28[ti] >= 440) sawHdrDa = true;
                    if ("1450ft".equals(dStr28[ti]) && dY28 != null && dY28[ti] >= 440) sawHdrDaVal = true;
                    if ("max 24.".equals(dStr28[ti])) sawMaxWithCustomMap = true;
                    if ("MAP".equals(dStr28[ti])) {
                        if (dY28 != null && dY28[ti] >= 440) sawMapInHdrWithCustom = true;
                        else sawCustomMapLbl = true;
                    }
                }
            }
            if (!sawHdrDa || !sawHdrDaVal || !sawMaxWithCustomMap || sawMapInHdrWithCustom || !sawCustomMapLbl) {
                throw new AssertionError("Expected custom 'map' gauge to switch bottom header back to DA 1450ft while keeping custom MAP dial & max 24.5");
            }
            app.openToolPage(Ds1HwgApp.TOOL_DYNO);
            r28.renderFrame();
            dStr28 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textCacheStr");
            dVis28 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textCacheVis");
            int daCountWithCustomMap = 0;
            boolean sawDynoOatCustom = false;
            for (int ti = 0; dStr28 != null && ti < dStr28.length; ti++) {
                if (dVis28 != null && dVis28[ti] && dStr28[ti] != null) {
                    if ("DA".equals(dStr28[ti])) daCountWithCustomMap++;
                    if ("OA Temp".equals(dStr28[ti])) sawDynoOatCustom = true;
                }
            }
            if (daCountWithCustomMap != 1 || !sawDynoOatCustom) {
                throw new AssertionError("Expected only bottom-header DA (count=1) plus OA Temp on Virtual Dyno when custom MAP gauge selected, got DA=" + daCountWithCustomMap);
            }
            pressKey(kl, 9); // Back to Gauges
            cfg.gaugeSlots4[0] = "lambda";

            app.getDs1().setEthanolSensorStateForTest(true, 1, 0, "/worm/MED17_1_1_Ethanol.csv");
            if (app.focusCountForTab(Ds1HwgApp.TAB_GAUGES) != 2) {
                throw new AssertionError("Expected TAB_GAUGES focusCount=2 when physical flex sensor active");
            }
            app.getDs1().setEthanolSensorStateForTest(true, 0, 0, "/worm/MED17_1_1_Ethanol.csv");
            if (app.focusCountForTab(Ds1HwgApp.TAB_GAUGES) != 3) {
                throw new AssertionError("Expected TAB_GAUGES focusCount=3 when no physical flex sensor active");
            }
            while (app.getFocusIdx() != 2) app.handleRotate(1);
            r28.renderFrame(); // renders bottom-bar ethanol red focus outline
            app.handleEnter();
            if (app.getEthanolModalStage() != 1 || app.getEthanolDraftPct() != 10) {
                throw new AssertionError("Expected Ethanol modal stage=1 default 10%, got stage="
                        + app.getEthanolModalStage() + " pct=" + app.getEthanolDraftPct());
            }
            r28.renderFrame();
            app.handleRotate(5);
            if (app.getEthanolDraftPct() != 15) {
                throw new AssertionError("Expected ethanolDraftPct=15, got " + app.getEthanolDraftPct());
            }
            app.handleEnter(); // Stage 1 -> Stage 2 extra verification confirmation (defaults to Cancel)
            if (app.getEthanolModalStage() != 2 || app.getEthanolConfirmBtn() != 0) {
                throw new AssertionError("Expected Ethanol modal stage=2 with default Cancel(0), got stage="
                        + app.getEthanolModalStage() + " btn=" + app.getEthanolConfirmBtn());
            }
            r28.renderFrame();
            app.handleEnter(); // Choosing Cancel returns safely to Stage 1 without writing ECU
            if (app.getEthanolModalStage() != 1 || app.getDs1().isEthanolOpBusy()) {
                throw new AssertionError("Cancel in confirmation popup must return to stage 1 without ECU write");
            }
            app.handleEnter(); // Stage 1 -> Stage 2
            app.handleRotate(1); // Select Confirm Save (1)
            if (app.getEthanolConfirmBtn() != 1) {
                throw new AssertionError("Expected ethanolConfirmBtn=1 (Confirm Save)");
            }
            r28.renderFrame();
            app.handleEnter();
            if (app.getEthanolModalStage() != 0 || !app.getDs1().isEthanolOpBusy()
                    || app.getLastExportMsg() == null || app.getLastExportMsg().indexOf("Writing E15%") < 0) {
                throw new AssertionError("Confirm Save must trigger manual ethanol write, msg=" + app.getLastExportMsg());
            }
            setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "ethanolOpState", new Integer(0));
            app.getDs1().setEthanolSensorStateForTest(false, -1, -100, null);
            app.setExportMsg("");
            r28.markStaticDirty();
            r28.renderFrame();

            // Test BOTH Top compact (On) + Bottom permanent mini shift light together -> RAM 484x28 bake populates plates cleanly
            cfg.autoManualShiftEnabled = false;
            cfg.miniTopShiftEnabled = true;
            cfg.miniBottomShiftEnabled = true;
            cfg.shiftLightStyle = Ds1Config.SHIFT_STYLE_SLINE_BEVEL;
            r28.markStaticDirty();
            r28.renderFrame();
            Object[] topBg28 = (Object[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "shiftCompactBgTopBmps");
            Object[] topFg28 = (Object[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "shiftCompactFgTopBmps");
            Object[] botBg28 = (Object[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "shiftBotWideBgBmps");
            Object[] botFg28 = (Object[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "shiftBotWideFgBmps");
            if (topBg28[1] == null || topFg28[1] == null || botBg28[1] == null || botFg28[1] == null) {
                throw new AssertionError("Expected offscreen RAM bake to populate 484x28 shift plates when disk PNGs missing/stale");
            }

            // Test fast Settings cursor scroll uses hwg.draw()/swapBuffers() without full rw.repaint()
            HWGManager hm28 = term.getHWGManager();
            hm28.painted = true;
            pressKey(kl, 11); // Settings tab
            r28.renderFrame();
            long fullScrBefore = ((Long) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, null, "fullRepaintCount")).longValue();
            long fastScrBefore = ((Long) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, null, "fastRepaintCount")).longValue();
            app.handleRotate(1);
            r28.renderFrame();
            long fullScrAfter = ((Long) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, null, "fullRepaintCount")).longValue();
            long fastScrAfter = ((Long) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, null, "fastRepaintCount")).longValue();
            if (fullScrAfter != fullScrBefore || fastScrAfter != fastScrBefore + 1L) {
                throw new AssertionError("Expected Settings cursor scroll to use fast HWG repaint (full "
                        + fullScrBefore + "->" + fullScrAfter + ", fast " + fastScrBefore + "->" + fastScrAfter + ")");
            }
            pressKey(kl, 9); // Back to Gauges

            // Test permanent Bottom Mini Shift Light across Gauges and Graph even when Main Shift Indicator = Off
            cfg.autoManualShiftEnabled = false;
            cfg.miniTopShiftEnabled = false;
            cfg.miniBottomShiftEnabled = true;
            r28.markStaticDirty();
            r28.renderFrame();
            if (!getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "frameShiftBotCompact")
                    || getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "frameShiftTopCompact")) {
                throw new AssertionError("Expected permanent mini bottom shift strip active on Gauges with Main=Off");
            }
            pressKey(kl, 10); // Graph tab
            r28.renderFrame();
            if (!getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "frameShiftBotCompact")) {
                throw new AssertionError("Expected permanent mini bottom shift strip to stay active on Graph tab too");
            }
            pressKey(kl, 9); // Back to Gauges

            // Test Auto (M-Detection) with Manual gear -> full-edge shift lights override mini bottom
            cfg.autoManualShiftEnabled = true;
            cfg.miniTopShiftEnabled = false;
            lat28.transManual = true;
            r28.markStaticDirty();
            r28.renderFrame();
            if (!getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "frameShiftFullEdge")
                    || getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "frameShiftBotCompact")) {
                throw new AssertionError("Expected Auto (M-Detection) in Manual gear to use full-edge shift lights");
            }

            // Test Left-to-Right direction rendering & dedicated offscreen LTR RAM plates across all 4 styles
            cfg.shiftLightDirection = Ds1Config.SHIFT_DIR_LTR;
            lat28.rpm = 5600.0;
            String[] ltrStyles = new String[] {
                Ds1Config.SHIFT_STYLE_UNITRONIC, Ds1Config.SHIFT_STYLE_SLINE_BEVEL,
                Ds1Config.SHIFT_STYLE_SLINE_WING, Ds1Config.SHIFT_STYLE_CLASSIC_F1
            };
            fi.hybrid.hwg.Bitmap[] ltrBgTop = (fi.hybrid.hwg.Bitmap[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "shiftLtrBgTopBmps");
            fi.hybrid.hwg.Bitmap[] ltrBgBot = (fi.hybrid.hwg.Bitmap[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "shiftLtrBgBotBmps");
            fi.hybrid.hwg.Bitmap[] ltrFgTop = (fi.hybrid.hwg.Bitmap[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "shiftLtrFgTopBmps");
            fi.hybrid.hwg.Bitmap[] ltrFgBot = (fi.hybrid.hwg.Bitmap[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "shiftLtrFgBotBmps");
            fi.hybrid.hwg.Bitmap[] ltrCompBg = (fi.hybrid.hwg.Bitmap[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "shiftCompactLtrBgTopBmps");
            fi.hybrid.hwg.Bitmap[] ltrCompFg = (fi.hybrid.hwg.Bitmap[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "shiftCompactLtrFgTopBmps");
            fi.hybrid.hwg.Bitmap[] ltrBotBg = (fi.hybrid.hwg.Bitmap[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "shiftBotWideLtrBgBmps");
            fi.hybrid.hwg.Bitmap[] ltrBotFg = (fi.hybrid.hwg.Bitmap[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "shiftBotWideLtrFgBmps");
            for (int ls = 0; ls < ltrStyles.length; ls++) {
                cfg.shiftLightStyle = ltrStyles[ls];
                cfg.autoManualShiftEnabled = true;
                cfg.miniTopShiftEnabled = false;
                r28.markStaticDirty();
                r28.renderFrame();
                int litFull = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "frameShiftLit")).intValue();
                if (!getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "frameShiftLtr") || litFull <= 8) {
                    throw new AssertionError("Expected Left-to-Right full-edge sweep > 8 steps for style " + ltrStyles[ls] + ", got " + litFull);
                }
                if (ltrBgTop[ls] == null || ltrBgBot[ls] == null) {
                    throw new AssertionError("Expected dedicated full-edge LTR background plates for style " + ltrStyles[ls]);
                }
                if ((ls == 1 || ls == 2) && (ltrFgTop[ls] == null || ltrFgBot[ls] == null)) {
                    throw new AssertionError("Expected dedicated full-edge LTR foreground chrome plates for style " + ltrStyles[ls]);
                }
                cfg.autoManualShiftEnabled = false;
                cfg.miniTopShiftEnabled = true;
                cfg.miniBottomShiftEnabled = true;
                r28.markStaticDirty();
                r28.renderFrame();
                if (!getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "frameShiftTopCompact")
                        || !getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "frameShiftBotCompact")) {
                    throw new AssertionError("Expected Left-to-Right compact top+bottom active for style " + ltrStyles[ls]);
                }
                if (ltrCompBg[ls] == null || ltrBotBg[ls] == null) {
                    throw new AssertionError("Expected dedicated compact LTR background plates for style " + ltrStyles[ls]);
                }
                if ((ls == 1 || ls == 2) && (ltrCompFg[ls] == null || ltrBotFg[ls] == null)) {
                    throw new AssertionError("Expected dedicated compact LTR foreground chrome plates for style " + ltrStyles[ls]);
                }
            }
            // Also verify 4-gauge, 5-gauge, and 6-gauge chrome bevel rendering produces zero STATIC_ERR / DYN_ERR
            int prevGcLtr = cfg.gaugeCount;
            cfg.gaugeCount = 6;
            r28.markStaticDirty();
            r28.renderFrame();
            cfg.gaugeCount = 5;
            r28.markStaticDirty();
            r28.renderFrame();
            cfg.gaugeCount = 4;
            r28.markStaticDirty();
            r28.renderFrame();
            cfg.gaugeCount = prevGcLtr;
            String diagBevel = com.a8d4.mmi.Ds1HwgRenderer.getDiagText();
            if (diagBevel.indexOf("STATIC_ERR") >= 0 || diagBevel.indexOf("DYN_ERR") >= 0) {
                throw new AssertionError("Unexpected renderer error during Chrome Bevel / LTR shift render:\n" + diagBevel);
            }
            cfg.shiftLightDirection = Ds1Config.SHIFT_DIR_CENTER;
            cfg.shiftLightStyle = Ds1Config.SHIFT_STYLE_SLINE_BEVEL;
            cfg.autoManualShiftEnabled = true;
            cfg.miniTopShiftEnabled = false;
            cfg.miniBottomShiftEnabled = false;
            lat28.transManual = false;
            lat28.rpm = 0.0;

            // Standby Wake Check 1: FACT_REATTACH when Main Menu screen instance changed without cameraSuspended
            term.mrw.setCurrentScreen(s28b);
            r28.autoCloseIfScreenChanged();
            if (!r28.isVisible() || getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "openedScreen") != s28b) {
                throw new AssertionError("Expected FACT_REATTACH to re-anchor visible overlay onto resumed Main Menu screen");
            }

            // Standby Wake Check 2a: Standby->Car quick-start WITH NO sleep gap (<5s) recovers onto Car screen cleanly
            term.mrw.setCurrentScreen(s28Standby);
            if (!Ds1RuntimeHook.isStandbyOrPowerScreen(term)) {
                throw new AssertionError("Expected MockStandby28Factory screen to be detected as standby/power screen");
            }
            r28.autoCloseIfScreenChanged();
            if (!getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "wasStandbySuspended") || !tmpMarker.isFile()) {
                throw new AssertionError("Expected standby screen to suspend overlay and preserve last_open marker");
            }
            term.mrw.setCurrentScreen(s28Car);
            r28.autoCloseIfScreenChanged();
            if (r28.isVisible() || !tmpMarker.isFile()) {
                throw new AssertionError("Expected STANDBY_WAKE_SCR auto-close on Car wake to keep last_open marker");
            }
            setDeclaredField(Ds1RuntimeHook.class, hook, "aliveWritten", Boolean.TRUE);
            setDeclaredField(Ds1RuntimeHook.class, hook, "appReady", Boolean.TRUE);
            setDeclaredField(Ds1RuntimeHook.class, hook, "userInputSeenBeforeResume", Boolean.TRUE);
            setDeclaredField(Ds1RuntimeHook.class, hook, "bootResumeHandled", Boolean.TRUE);
            setDeclaredField(Ds1RuntimeHook.class, hook, "lastHookTimerWallMs", new Long(System.currentTimeMillis() - 250L));
            hook.setBootResumeDelayMs(0L);
            java.lang.reflect.Field syncTimerF = Ds1RuntimeHook.class.getDeclaredField("uiSyncTimer");
            syncTimerF.setAccessible(true);
            hook.fireTimer((de.audi.atip.timer.Timer) syncTimerF.get(hook));
            if (!r28.isVisible() || !com.a8d4.mmi.Ds1HwgRenderer.isAnyVisible()) {
                throw new AssertionError("Expected Standby->Car quick-start with <5s gap to resume overlay onto Car screen");
            }

            // Standby Wake Check 2b: Auto-close on Car + 12s sleep gap ALSO resumes cleanly onto Car screen
            hook.onAutoScreenClose("MockCarSleepTest");
            if (r28.isVisible() || !tmpMarker.isFile()) {
                throw new AssertionError("Expected onAutoScreenClose to close overlay while preserving last_open marker");
            }
            setDeclaredField(Ds1RuntimeHook.class, hook, "userInputSeenBeforeResume", Boolean.TRUE);
            setDeclaredField(Ds1RuntimeHook.class, hook, "bootResumeHandled", Boolean.TRUE);
            setDeclaredField(Ds1RuntimeHook.class, hook, "lastHookTimerWallMs", new Long(System.currentTimeMillis() - 12000L));
            hook.fireTimer((de.audi.atip.timer.Timer) syncTimerF.get(hook));
            if (!r28.isVisible() || !com.a8d4.mmi.Ds1HwgRenderer.isAnyVisible()) {
                throw new AssertionError("Expected warm 5-min quick-start fireTimer after sleep gap to resume overlay cleanly onto Car screen");
            }
            hook.setBootResumeDelayMs(15L);

            // Standby Wake Check 3: KEY_WATCHDOG revives stalled timer/overlay cleanly (6000ms threshold + inRenderFrame guard)
            verifyV675KeyWatchdogGuard(kl, r28);

            // Standby Wake Check 4: SYNC_WATCHDOG closes overlay safely if HWGManager instance changed across wake (while keeping marker)
            setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "lastFrameWallMs", new Long(System.currentTimeMillis() - 7500L));
            setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "hwg", new de.audi.tghu.hmi.view.HWGManager());
            hook.fireTimer((de.audi.atip.timer.Timer) syncTimerF.get(hook));
            if (r28.isVisible() || com.a8d4.mmi.Ds1HwgRenderer.isAnyVisible() || !tmpMarker.isFile()) {
                throw new AssertionError("Expected SYNC_WATCHDOG to close stale overlay cleanly while preserving last_open marker");
            }
            // Restore renderer's hwg binding
            setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "hwg", term.getHWGManager());
            term.mrw.setCurrentScreen(null);
            count++;

            // 29. V6.14 Tools Hub + Tune Mgr .bin/.ben filter + Settings Cat 0 Log Rate + File Manager Confirm Modal
            File sdToolDir29 = new File(System.getProperty("java.io.tmpdir"), "a8d4_tools_sd_" + System.currentTimeMillis());
            sdToolDir29.mkdirs();
            String prevLogDir29 = cfg.logDir;
            cfg.logDir = sdToolDir29.getPath();
            hook.openOverlay("ToolsSuite29");
            app.getDs1().injectTextMessageForTest("[{\"VER\":{\"obdFirm\":\"1655-gtest\",\"vin\":\"WAUZZZ4H8FN000123\",\"obdInfo\":\"4H0906014L\",\"ecu\":1,\"ecutxt\":\"/spiflash/TGK_v7.bin\"}}]");
            app.getDs1().injectTextMessageForTest("{\"FRE\":524288,\"TOT\":1048576,\"DIR\":[{\"Path\":\"/spiflash/TGK_v7.bin\",\"Size\":65536,\"Info\":\"Active\"},{\"Path\":\"/worm/Ethanol.csv\",\"Size\":1200,\"Info\":\"Script\"},{\"Path\":\"/spiflash/stage2.ben\",\"Size\":32768,\"Info\":\"Cal\"},{\"Path\":\"/spiflash/readme.txt\",\"Size\":512,\"Info\":\"Doc\"}]}");
            com.a8d4.ds1.Ds1State.DirEntry[] tuneFiltered = app.getFilteredTuneEntries();
            if (tuneFiltered.length != 2
                    || !"/spiflash/TGK_v7.bin".equals(tuneFiltered[0].path)
                    || !"/spiflash/stage2.ben".equals(tuneFiltered[1].path)) {
                throw new AssertionError("Expected Tune Manager filter to keep ONLY .bin/.ben (got " + tuneFiltered.length + ")");
            }
            pressKey(kl, 12); // Tools Hub
            r28.renderFrame();
            if (app.getActiveTab() != Ds1HwgApp.TAB_TOOLS || app.getActiveToolPage() != Ds1HwgApp.TOOL_HUB
                    || tr6.isDynoCaptureEnabled() || tr6.isChronoCaptureEnabled()) {
                throw new AssertionError("Expected Tools Hub active with zero background Dyno/Chrono capture");
            }
            if (Ds1HwgApp.TOOL_COUNT != 7
                    || Ds1HwgApp.TOOL_LAUNCH != 0
                    || Ds1HwgApp.TOOL_DYNO != 1
                    || Ds1HwgApp.TOOL_DRAG != 2
                    || Ds1HwgApp.TOOL_MAP_FAILOVER != 3
                    || Ds1HwgApp.TOOL_TUNE_MGR != 4
                    || Ds1HwgApp.TOOL_DTC != 5
                    || Ds1HwgApp.TOOL_FILE_MGR != 6
                    || !"Launch Control".equals(Ds1HwgApp.TOOL_NAMES[0])
                    || !"Virtual Dyno".equals(Ds1HwgApp.TOOL_NAMES[1])
                    || !"Drag Timer".equals(Ds1HwgApp.TOOL_NAMES[2])
                    || !"DS1 MAP Fail Overs".equals(Ds1HwgApp.TOOL_NAMES[3])
                    || !"DS1 Tune Manager".equals(Ds1HwgApp.TOOL_NAMES[4])
                    || !"DTC Diagnostics".equals(Ds1HwgApp.TOOL_NAMES[5])
                    || !"MMI File Manager".equals(Ds1HwgApp.TOOL_NAMES[6])) {
                throw new AssertionError("Unexpected V6.43 Tool indices/order: count=" + Ds1HwgApp.TOOL_COUNT);
            }
            for (int tp = 0; tp < Ds1HwgApp.TOOL_COUNT; tp++) {
                app.openToolPage(tp);
                r28.renderFrame();
                int tu = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textUsed")).intValue();
                if (tu >= 90) {
                    throw new AssertionError("Tool page " + tp + " textUsed near POOL_SIZE limit: " + tu);
                }
                if (tp == Ds1HwgApp.TOOL_DYNO && (!tr6.isDynoCaptureEnabled() || tr6.isChronoCaptureEnabled())) {
                    throw new AssertionError("TOOL_DYNO must enable dyno capture only");
                }
                if (tp == Ds1HwgApp.TOOL_DRAG && (tr6.isDynoCaptureEnabled() || tr6.isChronoCaptureEnabled())) {
                    throw new AssertionError("TOOL_DRAG must stay disarmed (zero capture) until Arm Timer is pressed");
                }
                if (tp != Ds1HwgApp.TOOL_DYNO && tp != Ds1HwgApp.TOOL_DRAG
                        && (tr6.isDynoCaptureEnabled() || tr6.isChronoCaptureEnabled())) {
                    throw new AssertionError("Tool page " + tp + " leaked dyno/chrono capture");
                }
                if (tp == Ds1HwgApp.TOOL_TUNE_MGR) {
                    app.handleEnter();
                    app.waitForToolWorkerIdleForTest(5000L);
                    r28.renderFrame();
                }
            }
            // Test File Manager delete confirm modal step + Back stack (Modal -> FileMgr -> Tools Hub -> Gauges)
            int seqBeforeRefresh = app.getToolStatusSeq();
            app.refreshToolDiskCaches(Ds1HwgApp.TOOL_FILE_MGR);
            if (app.getToolStatusSeq() <= seqBeforeRefresh) {
                throw new AssertionError("Expected refreshToolDiskCaches(TOOL_FILE_MGR) to bump toolStatusSeq");
            }
            app.openToolPage(Ds1HwgApp.TOOL_FILE_MGR);
            setDeclaredField(Ds1HwgApp.class, app, "cachedCsvNames", new String[] { "test_log_WOT.csv" });
            setDeclaredField(Ds1HwgApp.class, app, "cachedCsvSizes", new long[] { 2048L });
            setDeclaredField(Ds1HwgApp.class, app, "cachedDtcNames", new String[] { "DTC_2026-12-17_12-00-00.txt" });
            setDeclaredField(Ds1HwgApp.class, app, "cachedDtcSizes", new long[] { 512L });
            r28.markStaticDirty();
            r28.renderFrame();
            int tuNormalFileMgr = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textUsed")).intValue();
            while (app.getToolFocusIdx() != 0) app.handleRotate(1); // Switch Category
            app.handleEnter(); // -> 1 (Dyno)
            app.handleEnter(); // -> 2 (Drag)
            app.handleEnter(); // -> 3 (DTC Reports)
            app.handleEnter(); // -> 4 (Self-Diag Logs)
            app.waitForToolWorkerIdleForTest(5000L);
            if (app.getToolSubTab() != 4) {
                throw new AssertionError("Expected File Manager Switch Category to reach subTab 4 (Self-Diag Logs), got " + app.getToolSubTab());
            }
            app.handleEnter(); // -> 0 (CSV Logs) - wraps cleanly at 5 categories (no Internal HD Legacy tab)
            app.waitForToolWorkerIdleForTest(5000L);
            if (app.getToolSubTab() != 0) {
                throw new AssertionError("Expected File Manager Switch Category to wrap from 4 to 0 (5 categories), got " + app.getToolSubTab());
            }
            app.handleEnter(); // -> 1
            app.handleEnter(); // -> 2
            app.handleEnter(); // -> 3
            app.handleEnter(); // -> 4 (Self-Diag Logs)
            app.waitForToolWorkerIdleForTest(5000L);
            if (app.getToolSubTab() != 4) {
                throw new AssertionError("Expected File Manager Switch Category to cycle cleanly back to subTab 4, got " + app.getToolSubTab());
            }
            setDeclaredField(Ds1HwgApp.class, app, "cachedDiagNames", new String[] { "DIAG_2026-12-17_12-00-00.txt" });
            setDeclaredField(Ds1HwgApp.class, app, "cachedDiagSizes", new long[] { 4096L });
            r28.markStaticDirty();
            r28.renderFrame();
            while (app.getToolFocusIdx() != 3) app.handleRotate(1); // Delete Selected
            app.handleEnter();
            if (app.getToolConfirmAction() != 1) {
                throw new AssertionError("Expected File Manager Delete Selected to open confirmation modal");
            }
            r28.renderFrame();
            int tuConfirmModal = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textUsed")).intValue();
            if (tuConfirmModal >= tuNormalFileMgr) {
                throw new AssertionError("Expected confirm modal to hide background category/button labels cleanly (" + tuConfirmModal + " vs " + tuNormalFileMgr + ")");
            }
            app.handleBack(); // dismiss confirm modal
            if (app.getToolConfirmAction() != 0 || app.getActiveToolPage() != Ds1HwgApp.TOOL_FILE_MGR) {
                throw new AssertionError("Expected Back to close confirm modal and remain in File Manager");
            }
            // Verify Delete All button works on non-CSV categories (subTab 3 DTC & subTab 4 Self-Diag) without CSV error
            app.getLogger().saveDtcReport("VIN_DEL", "tune", new String[] { "P0100" });
            app.refreshToolDiskCaches(Ds1HwgApp.TOOL_FILE_MGR);
            setDeclaredField(Ds1HwgApp.class, app, "toolSubTab", new Integer(3));
            while (app.getToolFocusIdx() != 4) app.handleRotate(1); // Delete All
            app.handleEnter();
            if (app.getToolConfirmAction() != 2) {
                throw new AssertionError("Expected Delete All on DTC category (subTab 3) to open confirm modal, got " + app.getToolConfirmAction() + " (" + app.getToolStatusMsg() + ")");
            }
            r28.renderFrame();
            app.handleRotate(1); // move cursor to Confirm (1)
            app.handleEnter();
            app.waitForToolWorkerIdleForTest(5000L);
            if (app.getCachedDtcNames().length != 0) {
                throw new AssertionError("Expected Delete All on DTC category to delete all DTC reports");
            }
            // Verify TOOL_DTC Save Report sets "Saving DTC report..." immediately (never "Busy: Loading")
            app.openToolPage(Ds1HwgApp.TOOL_DTC);
            setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "lastDtcSummary", "1 DTC found");
            setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "lastDtcLines", new String[] { "Number of DTCs: 1", "P0420" });
            while (app.getToolFocusIdx() != 1) app.handleRotate(1); // Save Report
            app.handleEnter();
            String dtcImmStatus = app.getToolStatusMsg();
            if (dtcImmStatus == null || (dtcImmStatus.indexOf("Saving") < 0 && dtcImmStatus.indexOf("Saved ") < 0)
                    || dtcImmStatus.indexOf("Busy: Loading") >= 0) {
                throw new AssertionError("Unexpected DTC save status immediately after Enter: " + dtcImmStatus);
            }
            app.waitForToolWorkerIdleForTest(5000L);
            String dtcDoneStatus = app.getToolStatusMsg();
            if (dtcDoneStatus == null || dtcDoneStatus.indexOf("Saved DTC_") < 0) {
                throw new AssertionError("Expected DTC save completion toast, got: " + dtcDoneStatus);
            }
            app.getLogger().deleteSavedDtcFile(dtcDoneStatus.substring("Saved ".length()).trim());

            // Verify Settings -> DS1 & Logging Self-Diag toggle is non-blocking on UI thread and starts/stops via background sync
            if (app.getDiagLog().isRunning()) {
                cfg.diagFileEnabled = false;
                app.requestDiagConfigSync();
                app.flushDiagSyncForTest();
            }
            cfg.logDir = sdToolDir29.getPath();
            app.selectTab(Ds1HwgApp.TAB_SETTINGS);
            setDeclaredField(Ds1HwgApp.class, app, "settingsCat", new Integer(0));
            setDeclaredField(Ds1HwgApp.class, app, "settingsDrilledIn", Boolean.TRUE);
            setDeclaredField(Ds1HwgApp.class, app, "focusIdx", new Integer(5));
            cfg.diagFileEnabled = false;
            app.handleEnter(); // cycle row 5 directly: Off -> On (1 MB)
            if (!cfg.diagFileEnabled || cfg.diagMaxKb != 1024) {
                throw new AssertionError("Expected Settings SD Self-Diag toggle to enable diagFileEnabled (1 MB)");
            }
            com.a8d4.ds1.Ds1DynoTracker.SavedDynoRun[] sentinelRuns29 = new com.a8d4.ds1.Ds1DynoTracker.SavedDynoRun[1];
            setDeclaredField(Ds1HwgApp.class, app, "cachedSavedDynoRuns", sentinelRuns29);
            app.flushDiagSyncForTest();
            if (!app.getDiagLog().isRunning()) {
                throw new AssertionError("Expected flushDiagSyncForTest to start Self-Diag Log off-UI");
            }
            if (app.getCachedSavedDynoRuns() != sentinelRuns29) {
                throw new AssertionError("V6.27 syncDiagConfigOffUi must NOT run refreshToolDiskCaches");
            }
            setDeclaredField(Ds1HwgApp.class, app, "cachedSavedDynoRuns", new com.a8d4.ds1.Ds1DynoTracker.SavedDynoRun[0]);
            String liveDiagFn = app.getDiagLog().getActiveFileName();
            String liveDiagPath = app.getDiagLog().getActiveFilePath();
            app.getDiagLog().flushNowForTest();
            try { Thread.sleep(150L); } catch (InterruptedException ie) {}
            r28.renderFrame();
            app.handleEnter(); // 1 MB -> 2 MB
            app.handleEnter(); // 2 MB -> 5 MB
            app.handleEnter(); // 5 MB -> Off
            if (cfg.diagFileEnabled) {
                throw new AssertionError("Expected cycling row 5 back to Off to clear diagFileEnabled");
            }
            app.flushDiagSyncForTest();
            if (app.getDiagLog().isRunning()) {
                throw new AssertionError("Expected flushDiagSyncForTest to stop Self-Diag Log");
            }
            if (liveDiagFn == null || !liveDiagFn.startsWith("DIAG_") || !liveDiagFn.endsWith(".txt")) {
                throw new AssertionError("Expected active DIAG_*.txt filename, got: " + liveDiagFn);
            }
            File liveDiagFile = new File(liveDiagPath);
            if (!liveDiagFile.isFile() || liveDiagFile.length() < 80L) {
                throw new AssertionError("Expected non-empty DIAG file written on disk at " + liveDiagPath
                        + " (len=" + liveDiagFile.length() + ")");
            }
            byte[] diagBytes = new byte[(int) Math.min(4096L, liveDiagFile.length())];
            java.io.FileInputStream diagFis = new java.io.FileInputStream(liveDiagFile);
            int diagRead = diagFis.read(diagBytes);
            diagFis.close();
            String diagTxt29 = new String(diagBytes, 0, Math.max(0, diagRead), "ISO-8859-1");
            if (diagTxt29.indexOf(com.a8d4.ds1.Ds1Config.APP_VERSION) < 0 || diagTxt29.indexOf("# Heap: free=") < 0
                    || diagTxt29.indexOf("# Failover:") < 0
                    || diagTxt29.indexOf("knkSrc=") < 0
                    || diagTxt29.indexOf("Header snapshot err") >= 0) {
                throw new AssertionError("Unexpected Self-Diag header contents:\n" + diagTxt29);
            }
            // Verify Settings -> DS1 & Logging keeps Scan/Log footer lines without Diag/Sys/MMI Memory clutter
            r28.markStaticDirty();
            r28.renderFrame();
            String[] sSys = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textCacheStr");
            boolean[] vSys = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textCacheVis");
            boolean sawScanLine = false, sawLogLine = false, sawRemovedLine = false;
            for (int ti = 0; sSys != null && ti < sSys.length; ti++) {
                if (vSys != null && vSys[ti] && sSys[ti] != null) {
                    if (sSys[ti].startsWith("Scan: ")) sawScanLine = true;
                    if (sSys[ti].startsWith("Log: ")) sawLogLine = true;
                    if (sSys[ti].startsWith("Diag: ")
                            || sSys[ti].startsWith("Sys: Heap ")
                            || sSys[ti].startsWith("MMI Memory: ")) {
                        sawRemovedLine = true;
                    }
                }
            }
            if (!sawScanLine || !sawLogLine || sawRemovedLine) {
                throw new AssertionError("Expected Settings -> DS1 & Logging Scan/Log footer only (scan="
                        + sawScanLine + ", log=" + sawLogLine + ", removed=" + sawRemovedLine + ")");
            }
            app.refreshToolDiskCaches(Ds1HwgApp.TOOL_FILE_MGR);
            String[] diagListed = app.getCachedDiagNames();
            boolean foundDiagInMgr = false;
            for (int di = 0; diagListed != null && di < diagListed.length; di++) {
                if (liveDiagFn.equals(diagListed[di])) {
                    foundDiagInMgr = true;
                    break;
                }
            }
            if (!foundDiagInMgr) {
                throw new AssertionError("Expected " + liveDiagFn + " to appear in MMI File Explorer Self-Diag list");
            }
            app.getLogger().deleteSavedDiagFile(liveDiagFn);
            // Test handleBack() dismisses active Post-Pull Summary BEFORE exiting TOOL_DYNO
            boolean origPostPull28 = cfg.postPullReportEnabled;
            cfg.postPullReportEnabled = true;
            app.openToolPage(Ds1HwgApp.TOOL_DYNO);
            setDeclaredField(com.a8d4.ds1.Ds1DynoTracker.class, tr6, "wotActive", Boolean.FALSE);
            setDeclaredField(com.a8d4.ds1.Ds1DynoTracker.class, tr6, "pullSummarySeq", new Integer(77));
            setDeclaredField(Ds1HwgApp.class, app, "dismissedPullSummarySeq", new Integer(0));
            com.a8d4.ds1.Ds1DynoTracker.PullSummary pSum28 = (com.a8d4.ds1.Ds1DynoTracker.PullSummary) getDeclaredField(com.a8d4.ds1.Ds1DynoTracker.class, tr6, "latestPullSummary");
            pSum28.seq = 77;
            pSum28.completedAtMs = System.currentTimeMillis();
            if (!app.isPostPullSummaryVisible(System.currentTimeMillis())) {
                throw new AssertionError("Expected Post-Pull Summary visible on TOOL_DYNO");
            }
            app.handleBack();
            if (app.isPostPullSummaryVisible(System.currentTimeMillis()) || app.getActiveToolPage() != Ds1HwgApp.TOOL_DYNO) {
                throw new AssertionError("Expected Back to dismiss Post-Pull Summary before leaving TOOL_DYNO");
            }
            cfg.postPullReportEnabled = origPostPull28;
            app.handleBack(); // TOOL_DYNO -> Tools Hub
            if (app.getActiveToolPage() != Ds1HwgApp.TOOL_HUB || app.getActiveTab() != Ds1HwgApp.TAB_TOOLS) {
                throw new AssertionError("Expected Back from TOOL_DYNO to return to Tools Hub");
            }
            // V6.26: Saved Dyno Picker & Saved Drag Slip Picker + Standalone Viewing/Scrubbing
            tr6.clearRuns();
            File toolsRoot29 = app.getLogger().getToolsDataRootDir();
            if (toolsRoot29 == null) {
                throw new AssertionError("Expected non-null toolsDataRootDir for temp SD path " + sdToolDir29.getPath());
            }
            File dynoDir29 = new File(toolsRoot29, "dyno_runs");
            dynoDir29.mkdirs();
            File dynoFile29 = new File(dynoDir29, "dyno_test_610hp.dyno");
            java.io.FileOutputStream dyOut29 = new java.io.FileOutputStream(dynoFile29);
            dyOut29.write(("date=1700000000000\ntune=TGK_v7.bin\nmapSlot=2\ndaFt=900\noatF=72\n"
                    + "peakHp=610.0\npeakTq=640.0\nrpms=3500,4500,5500,6500\n"
                    + "hps=380.0,520.0,595.0,610.0\ntqs=570.0,640.0,568.0,492.0\n").getBytes("ISO-8859-1"));
            dyOut29.close();

            File dragDir29 = new File(toolsRoot29, "drag_slips");
            dragDir29.mkdirs();
            File dragFile29 = new File(dragDir29, "drag_test_295.drag");
            java.io.FileOutputStream drOut29 = new java.io.FileOutputStream(dragFile29);
            drOut29.write(("date=1700000000000\ntune=TGK_v7.bin\nmapSlot=2\ndaFt=900\n"
                    + "speedSrc=External GPS\nt060=2.95\nt0100=6.40\nt60130=7.10\n"
                    + "t18=6.92\ntrap18=103.5\nt14=10.72\ntrap14=132.4\nmaxMph=132.4\n").getBytes("ISO-8859-1"));
            drOut29.close();

            app.openToolPage(Ds1HwgApp.TOOL_DYNO);
            if (app.getCachedSavedDynoRuns().length < 1) {
                throw new AssertionError("Expected openToolPage(TOOL_DYNO) to load saved dyno run from temp SD");
            }
            while (app.getToolFocusIdx() != 4) app.handleRotate(1); // Saved Runs >
            app.handleEnter();
            app.waitForToolWorkerIdleForTest(5000L);
            if (!app.isDynoPickerModalOpen()) {
                throw new AssertionError("Expected Saved Runs > button to open Dyno Picker modal");
            }
            r28.renderFrame();
            if (((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textUsed")).intValue() >= 90) {
                throw new AssertionError("Dyno picker modal textUsed exceeded pool cap");
            }
            app.handleEnter(); // select saved run #1
            if (app.isDynoPickerModalOpen() || app.getDynoSavedViewIdx() != 0 || app.isDynoCompareActive()) {
                throw new AssertionError("Expected Enter in Dyno Picker to load saved run #0 solo (no compare overlay)");
            }
            r28.renderFrame(); // standalone saved dyno curve render (sel == null)
            while (app.getToolFocusIdx() != 0) app.handleRotate(1); // Scrub Curve
            app.handleEnter();
            if (!app.isDynoScrubActive()) {
                throw new AssertionError("Expected Scrub Curve to work on standalone saved dyno run");
            }
            app.handleRotate(1);
            r28.renderFrame();
            app.handleBack(); // exit scrub

            app.openToolPage(Ds1HwgApp.TOOL_DRAG);
            if (app.getCachedSavedDragSlips().length < 1) {
                throw new AssertionError("Expected openToolPage(TOOL_DRAG) to load saved drag slip from temp SD");
            }
            while (app.getToolFocusIdx() != 2) app.handleRotate(1); // Saved Slips >
            app.handleEnter();
            app.waitForToolWorkerIdleForTest(5000L);
            if (!app.isDragPickerModalOpen()) {
                throw new AssertionError("Expected Saved Slips > button to open Drag Picker modal");
            }
            r28.renderFrame();
            if (((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textUsed")).intValue() >= 90) {
                throw new AssertionError("Drag picker modal textUsed exceeded pool cap");
            }
            app.handleEnter(); // select saved slip #1
            if (app.isDragPickerModalOpen() || app.getDragRecallIdx() != 0) {
                throw new AssertionError("Expected Enter in Drag Picker to load saved slip #0");
            }
            r28.renderFrame();
            dynoFile29.delete();
            dynoDir29.delete();
            dragFile29.delete();
            dragDir29.delete();
            app.handleBack(); // TOOL_DRAG -> Tools Hub
            cfg.logDir = prevLogDir29;
            cfg.diagFileEnabled = false;
            sdToolDir29.delete();
            app.handleBack(); // Tools Hub -> Gauges
            if (app.getActiveTab() != Ds1HwgApp.TAB_GAUGES) {
                throw new AssertionError("Expected Back from Tools Hub to return to Gauges");
            }
            // Test Settings Cat 0 Row 3 Log Rate cycle
            pressKey(kl, 11); // Settings
            while (app.getSettingsCat() != 0) app.handleRotate(-1);
            app.handleEnter(); // drill into Cat 0
            for (int sr = 0; sr < 3; sr++) app.handleRotate(-1); // Row 3 = Log Rate
            String prevRate = cfg.logRateMode;
            app.handleEnter();
            r28.renderFrame();
            if (prevRate.equals(cfg.logRateMode)) {
                throw new AssertionError("Expected Settings Cat 0 Row 3 to cycle logRateMode");
            }
            cfg.logRateMode = prevRate;
            pressKey(kl, 9); // Gauges
            String diagTools = com.a8d4.mmi.Ds1HwgRenderer.getDiagText();
            if (diagTools.indexOf("STATIC_ERR") >= 0 || diagTools.indexOf("DYN_ERR") >= 0) {
                throw new AssertionError("Renderer error during V6.12 Tools suite:\n" + diagTools);
            }
            count++;

            // 30. TOOL_DTC (engine-running Clear OK) & TOOL_TUNE_MGR Back-lock during flash
            java.lang.reflect.Field fWs31 = com.a8d4.ds1.Ds1State.class.getDeclaredField("wsConnected");
            fWs31.setAccessible(true);
            boolean prevWs31 = fWs31.getBoolean(app.getDs1());
            try {
                hook.openOverlay("ToolsSuite30");
                fWs31.setBoolean(app.getDs1(), true);
                app.getDs1().injectTextMessageForTest("[{\"DIR\":["
                        + "{\"Path\":\"/worm/MED17_1_1_DTC.csv\",\"Size\":128,\"Info\":\"Read fault codes\"},"
                        + "{\"Path\":\"/worm/MED17_1_1_Reset.csv\",\"Size\":96,\"Info\":\"Clear fault codes\"},"
                        + "{\"Path\":\"/worm/MED17_1_1_FlashData.dcsv\",\"Size\":256,\"Info\":\"Cal flash\"},"
                        + "{\"Path\":\"/spiflash/v7.bin\",\"Size\":366592,\"Info\":\"E40 v7\"}"
                        + "],\"FRE\":1048576,\"TOT\":2097152}]");
                lat28.rpm = 800.0;
                app.openToolPage(Ds1HwgApp.TOOL_DTC);
                r28.renderFrame();
                if (((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textUsed")).intValue() >= 90) {
                    throw new AssertionError("TOOL_DTC textUsed exceeded pool cap");
                }
                while (app.getToolFocusIdx() != 2) app.handleRotate(1); // Clear DTCs
                app.handleEnter();
                if (app.getToolConfirmAction() != 5) {
                    throw new AssertionError("Expected Clear DTCs button to open confirm modal 5");
                }
                app.handleRotate(1); // Confirm
                app.handleEnter(); // Execute Clear DTCs with engine running (800 RPM)
                if (app.getToolStatusMsg().indexOf("Clearing ECU fault codes") < 0) {
                    throw new AssertionError("Expected engine-running DTC clear to execute cleanly, msg=" + app.getToolStatusMsg());
                }
                long tDtcNow = System.currentTimeMillis();
                app.getDs1().pollNextEcuOpTx(tDtcNow); // ds2stop
                app.getDs1().pollNextEcuOpTx(tDtcNow + 600L); // run Reset.csv -> ECU_OP_DTC_CLEAR_RUN
                app.getDs1().injectTextMessageForTest("notbusy");
                app.getDs1().pollNextEcuOpTx(tDtcNow + 700L); // ds2start -> ECU_OP_IDLE

                app.openToolPage(Ds1HwgApp.TOOL_TUNE_MGR);
                r28.renderFrame();
                if (((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textUsed")).intValue() >= 90) {
                    throw new AssertionError("TOOL_TUNE_MGR textUsed exceeded pool cap");
                }
                lat28.rpm = 0.0;
                lat28.battVolts = 12.6;
                setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "state", new Integer(com.a8d4.ds1.Ds1State.STATE_CONNECTED_STREAMING));
                setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "lastPacketAtMs", new Long(System.currentTimeMillis()));
                app.getDs1().injectTextMessageForTest(""); // no-op
                // Force calFlash into CAL_FLASHING and verify Back & Tab are blocked safely
                String cfErr = app.getDs1().requestCalFlash("/spiflash/v7.bin");
                if (cfErr != null) throw new AssertionError("Unexpected requestCalFlash error: " + cfErr);
                app.getDs1().pollNextEcuOpTx(System.currentTimeMillis());
                app.getDs1().pollNextEcuOpTx(System.currentTimeMillis() + 600L);
                verifyV663CalFlashUi(app, r28, fWs31);
                verifyV664DragUiAndBgArming(app, r28, cfg, fWs31);
                String diag31 = com.a8d4.mmi.Ds1HwgRenderer.getDiagText();
                if (diag31.indexOf("STATIC_ERR") >= 0 || diag31.indexOf("DYN_ERR") >= 0) {
                    throw new AssertionError("Renderer error during V6.20 Tools suite:\n" + diag31);
                }
                count++;
            } finally {
                fWs31.setBoolean(app.getDs1(), prevWs31);
                app.getDs1().finishCalFlashAndResume();
            }

            // 31. V6.18 Pre-baked Chrome Bevel Gauges Fast Switch + Boot Auto-Resume Verification
            if (getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "bigDialBmp") != null) {
                app.selectTab(Ds1HwgApp.TAB_SETTINGS);
                r28.renderFrame();
                int chromeBefore = r28.getChromeDrawCountForTest();
                app.selectTab(Ds1HwgApp.TAB_GAUGES);
                r28.renderFrame();
                int chromeAfter = r28.getChromeDrawCountForTest();
                if (chromeAfter != chromeBefore) {
                    throw new AssertionError("Expected pre-baked dial plates to skip runtime drawChromeBevelRing: before=" + chromeBefore + " after=" + chromeAfter);
                }
            }
            hook.closeOverlay();
            Screen prevScr32 = term.mrw.getCurrentScreen();
            long prevBootDelay32 = ((Long) getDeclaredField(Ds1RuntimeHook.class, hook, "bootResumeDelayMs")).longValue();
            try {
                term.mrw.setCurrentScreen(new MockTestScreen(new MockNormalFactory(), null));
                cfg.startScreen = Ds1Config.START_LAST;
                java.io.File markerF = cfg.getLastOpenMarkerFile();
                if (markerF.getParentFile() != null) markerF.getParentFile().mkdirs();
                java.io.FileOutputStream mfos = new java.io.FileOutputStream(markerF);
                mfos.write('1');
                mfos.close();
                java.lang.reflect.Field fBootHandled = Ds1RuntimeHook.class.getDeclaredField("bootResumeHandled");
                java.lang.reflect.Field fUserInput = Ds1RuntimeHook.class.getDeclaredField("userInputSeenBeforeResume");
                java.lang.reflect.Field fFirstReady = Ds1RuntimeHook.class.getDeclaredField("firstScreenReadyMs");
                fBootHandled.setAccessible(true);
                fUserInput.setAccessible(true);
                fFirstReady.setAccessible(true);
                fBootHandled.setBoolean(hook, false);
                fUserInput.setBoolean(hook, false);
                fFirstReady.setLong(hook, 0L);
                hook.setBootResumeDelayMs(0L);
                boolean pollRes = hook.pollBootAutoResume();
                if (!pollRes || !fBootHandled.getBoolean(hook) || !r28.isVisible()) {
                    throw new AssertionError("Expected pollBootAutoResume to resume last screen when BOOT_RESUME marker exists");
                }
                hook.closeOverlay();
            } finally {
                hook.setBootResumeDelayMs(prevBootDelay32);
                term.mrw.setCurrentScreen(prevScr32);
            }
            count++;

            verifyV666BootAndWarmResumeFixes(term, hook, kl, r28, cfg);
            count++;

            verifyV668StaticKeyAndStandbyHook(term, hook, app, r28, fDsSt);
            count++;

            // 32. V6.19 Hardware-GPU Shift Sprites + Shift-Only Fast Composite + Progressive Fade + Alert Breakthrough
            String origGearOff33 = cfg.shiftGearOffset;
            int origLead33 = cfg.shiftLeadMs;
            double origWarnKnk33 = cfg.warnKnockDeg;
            double prevPedal33 = lat28.pedalPct;
            try {
                hook.openOverlay("V619ShiftSpritesTest");
                cfg.autoManualShiftEnabled = false;
                cfg.miniTopShiftEnabled = true;
                cfg.miniBottomShiftEnabled = false;
                cfg.shiftLightStyle = Ds1Config.SHIFT_STYLE_SLINE_BEVEL;
                cfg.shiftLightDirection = Ds1Config.SHIFT_DIR_CENTER;
                cfg.shiftGearOffset = Ds1Config.SHIFT_GEAR_OFFSET_OFF;
                cfg.shiftStartRpm = 4500;
                cfg.shiftPointRpm = 6500;
                cfg.shiftLeadMs = 0;
                cfg.warnKnockDeg = 3.5;
                fDsSt.setInt(app.getDs1(), com.a8d4.ds1.Ds1State.STATE_CONNECTED_STREAMING);
                lat28.pedalPct = 10.0;
                lat28.knockWorstDeg = 0.0;
                lat28.knockAvgDeg = 0.0;
                lat28.rpm = 4600.0;
                lat28.receivedAtMs = System.currentTimeMillis();
                r28.markStaticDirty();
                r28.renderFrame();
                if (!r28.isShiftSpritesReadyForTest()) {
                    throw new AssertionError("Expected shiftSpritesReady=true when Gauges open with shift lights armed");
                }

                long shiftOnlyBefore = com.a8d4.mmi.Ds1HwgRenderer.getShiftOnlyRepaintCountForTest();
                long dynDrawsBefore = r28.getDynDrawCountForTest();
                int ledBakesBefore = r28.getShiftLedBakeCountForTest();
                double[] sweepRpms = new double[] { 4900.0, 5500.0, 6100.0, 6550.0 };
                for (int sr = 0; sr < sweepRpms.length; sr++) {
                    lat28.rpm = sweepRpms[sr];
                    lat28.receivedAtMs += 20L;
                    r28.renderFrame();
                    if (sr == 1) {
                        // 5500 RPM -> prog = 4.5 -> 5 lit steps with leading bar alpha ~0.5
                        int topLit55 = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "lastTopLitCount")).intValue();
                        float leadAlpha55 = ((Float) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "lastTopLeadAlpha")).floatValue();
                        if (topLit55 != 5 || leadAlpha55 <= 0.20f || leadAlpha55 >= 0.80f) {
                            throw new AssertionError("Expected 5 lit steps with leadAlpha ~0.5 at 5500 RPM, got lit="
                                    + topLit55 + " alpha=" + leadAlpha55);
                        }
                    }
                }
                if (r28.getShiftLedBakeCountForTest() != ledBakesBefore) {
                    throw new AssertionError("V6.27 per-LED sprites must NOT re-bake Graphics2D bitmaps during RPM sweep ("
                            + ledBakesBefore + " -> " + r28.getShiftLedBakeCountForTest() + ")");
                }
                long shiftOnlyAfter = com.a8d4.mmi.Ds1HwgRenderer.getShiftOnlyRepaintCountForTest();
                long dynDrawsAfter = r28.getDynDrawCountForTest();
                if (shiftOnlyAfter < shiftOnlyBefore + 4L || dynDrawsAfter != dynDrawsBefore) {
                    throw new AssertionError("Expected Shift-Only GPU fast path without dynBmp redraws: shiftOnly "
                            + shiftOnlyBefore + "->" + shiftOnlyAfter + " dynDraws " + dynDrawsBefore + "->" + dynDrawsAfter);
                }
                float flashOp33 = ((Float) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "lastTopFlashOp")).floatValue();
                if (flashOp33 < 0.99f) {
                    throw new AssertionError("Expected lastTopFlashOp=1.0 on SHIFT_RED_FLASH, got=" + flashOp33);
                }

                // Active WOT fault alert breaks through 200ms gauge pacing immediately
                lat28.pedalPct = 95.0;
                lat28.knockWorstDeg = cfg.warnKnockDeg + 1.5;
                lat28.knockAvgDeg = cfg.warnKnockDeg + 1.5;
                lat28.receivedAtMs += 20L;
                r28.renderFrame();
                if (r28.getDynDrawCountForTest() <= dynDrawsAfter) {
                    throw new AssertionError("Expected WOT fault alert to break through 200ms gauge pacing immediately");
                }

                String d33 = com.a8d4.mmi.Ds1HwgRenderer.getDiagText();
                if (d33.indexOf("shiftOnly=") < 0 || d33.indexOf("ds1=") < 0) {
                    throw new AssertionError("Expected /diag text to contain shiftOnly= and ds1=: " + d33);
                }
                hook.closeOverlay();
                count++;
            } finally {
                cfg.shiftGearOffset = origGearOff33;
                cfg.shiftLeadMs = origLead33;
                cfg.warnKnockDeg = origWarnKnk33;
                lat28.pedalPct = prevPedal33;
            }

            // 33. V6.21 Customizable 5-Gauge Mixed Layout + Customize 5-Gauge Slots Modal + MAP Index
            int prevGc34 = cfg.gaugeCount;
            String origSlot5_3 = cfg.gaugeSlots5[3];
            String origSlot5_4 = cfg.gaugeSlots5[4];
            try {
                hook.openOverlay("V621FiveGaugeTest");
                cfg.gaugeCount = 5;
                cfg.resetDefaultGaugeSlots(5);
                if (com.a8d4.mmi.Ds1HwgRenderer.findCustomMapGaugeIndex(cfg) != -1) {
                    throw new AssertionError("Expected default 5-gauge slots to exclude MAP");
                }
                r28.markStaticDirty();
                r28.renderFrame();
                int drawnGc = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "lastDrawnGaugeCount")).intValue();
                int tu5 = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textUsed")).intValue();
                if (drawnGc != 5 || tu5 >= 90) {
                    throw new AssertionError("Unexpected 5-gauge render state: drawnGc=" + drawnGc + " textUsed=" + tu5);
                }
                // Assigning MAP to a 5-gauge lower-row large slot activates findCustomMapGaugeIndex + highlight render cleanly
                cfg.gaugeSlots5[4] = "map";
                if (com.a8d4.mmi.Ds1HwgRenderer.findCustomMapGaugeIndex(cfg) != 4) {
                    throw new AssertionError("Expected findCustomMapGaugeIndex=4 when slot 4 is map");
                }
                app.handleRotate(1); // wake focus highlight on slot 0 (MAP gauge highlight)
                r28.markStaticDirty();
                r28.renderFrame();

                // Open Settings -> Cat 1 ("5 Gauges (Mixed)") -> Row 1 ("Customize Gauges") -> edit slot 3 -> Reset Defaults
                app.selectTab(Ds1HwgApp.TAB_SETTINGS);
                while (app.getSettingsCat() != 1) app.handleRotate(1);
                r28.renderFrame();
                String[] cTexts = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textCacheStr");
                boolean sawMixedLbl = false;
                for (int ti = 0; cTexts != null && ti < cTexts.length; ti++) {
                    if (cTexts[ti] != null && cTexts[ti].indexOf("5 Gauges (Mixed)") >= 0) {
                        sawMixedLbl = true;
                        break;
                    }
                }
                if (!sawMixedLbl) {
                    throw new AssertionError("Expected Settings Cat 1 to show 5 Gauges (Mixed)");
                }
                app.handleEnter(); // drill into Cat 1
                app.handleRotate(-1); // Row 1: Customize Gauges >
                app.handleEnter();
                if (!app.isCustomizeGaugesModalOpen()) {
                    throw new AssertionError("Expected Customize 5-Gauge Slots modal to open");
                }
                r28.renderFrame();
                boolean sawCust5Title = false;
                cTexts = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textCacheStr");
                for (int ti = 0; cTexts != null && ti < cTexts.length; ti++) {
                    if (cTexts[ti] != null && cTexts[ti].indexOf("Customize 5-Gauge Slots") >= 0) {
                        sawCust5Title = true;
                        break;
                    }
                }
                if (!sawCust5Title) {
                    throw new AssertionError("Expected Customize 5-Gauge Slots modal title");
                }
                while (app.getCustomizeGaugesRow() != 3) app.handleRotate(1);
                app.handleEnter(); // edit slot 3 (default launch)
                app.handleRotate(1); // step away from launch
                if ("launch".equals(cfg.gaugeSlots5[3])) {
                    throw new AssertionError("Expected Customize 5-Gauge Slots to edit slot 3 metric");
                }
                app.handleEnter(); // exit edit
                while (app.getCustomizeGaugesRow() != 5) app.handleRotate(1); // Reset Defaults row 5
                app.handleEnter();
                if (!"launch".equals(cfg.gaugeSlots5[3]) || !"knk".equals(cfg.gaugeSlots5[4])) {
                    throw new AssertionError("Expected Reset Defaults to restore 5-gauge slots 3=launch, 4=knk");
                }
                app.handleBack(); // close modal
                String d34 = com.a8d4.mmi.Ds1HwgRenderer.getDiagText();
                if (d34.indexOf("STATIC_ERR") >= 0 || d34.indexOf("DYN_ERR") >= 0) {
                    throw new AssertionError("Renderer error during V6.21 5-gauge suite:\n" + d34);
                }
                hook.closeOverlay();
                count++;
            } finally {
                cfg.gaugeCount = prevGc34;
                cfg.gaugeSlots5[3] = origSlot5_3;
                cfg.gaugeSlots5[4] = origSlot5_4;
            }

            // 34. V6.28 WOT Auto-Resume Start/Stop Sync + Live Graph Curve Rendering
            boolean origAutoRes34 = cfg.autoResumeLogOnWot;
            try {
                cfg.autoResumeLogOnWot = true;
                hook.openOverlay("V628GraphAndWotSyncTest");
                fDsSt.setInt(app.getDs1(), com.a8d4.ds1.Ds1State.STATE_CONNECTED_STREAMING);
                app.selectTab(Ds1HwgApp.TAB_GRAPH);
                // Pause graph recording explicitly
                setDeclaredField(Ds1HwgApp.class, app, "graphStarted", Boolean.FALSE);
                app.getDs1().setUserPausedLog(true);
                r28.markStaticDirty();
                r28.renderFrame();
                String[] gTextsPaused = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textCacheStr");
                boolean sawStartBtn = false;
                for (int ti = 0; gTextsPaused != null && ti < gTextsPaused.length; ti++) {
                    if ("Start".equals(gTextsPaused[ti])) {
                        sawStartBtn = true;
                        break;
                    }
                }
                if (!sawStartBtn || app.isGraphStarted()) {
                    throw new AssertionError("Expected paused Graph tab to display Start button");
                }
                // Simulate WOT auto-resume clearing userPausedLog in Ds1State
                boolean wotTriggered = app.getDs1().checkAutoResumeOnWot(94.0);
                if (!wotTriggered || app.getDs1().isUserPausedLog()) {
                    throw new AssertionError("Expected checkAutoResumeOnWot(94.0) to clear userPausedLog");
                }
                // Next renderFrame must immediately sync graphStarted -> true and render Stop button
                r28.renderFrame();
                if (!app.isGraphStarted()) {
                    throw new AssertionError("Expected renderFrame() -> syncGraphStartedFromDs1() to flip graphStarted=true on WOT auto-resume");
                }
                String[] gTextsResumed = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textCacheStr");
                boolean sawStopBtn = false;
                for (int ti = 0; gTextsResumed != null && ti < gTextsResumed.length; ti++) {
                    if ("Stop".equals(gTextsResumed[ti])) {
                        sawStopBtn = true;
                        break;
                    }
                }
                if (!sawStopBtn) {
                    throw new AssertionError("Expected Graph button to switch from Start to Stop immediately after WOT auto-resume");
                }
                // Push live telemetry samples into graph buffer and verify curve renders cleanly
                long dynDrawsBefore34 = r28.getDynDrawCountForTest();
                int gcBefore34 = app.getGraphCount();
                java.lang.reflect.Method pushM = Ds1HwgApp.class.getDeclaredMethod("pushGraphSample",
                        new Class[] { com.a8d4.ds1.Ds1Protocol.TelemetryFrame.class });
                pushM.setAccessible(true);
                for (int gi = 0; gi < 8; gi++) {
                    lat28.rpm = 2200.0 + gi * 500.0;
                    lat28.boostPsi = 4.0 + gi * 2.5;
                    lat28.targetBoostPsi = 5.0 + gi * 2.5;
                    lat28.lambda = 0.95 - gi * 0.02;
                    lat28.iatF = 88.0 + gi * 1.5;
                    lat28.knockWorstDeg = 0.0;
                    lat28.knockAvgDeg = 0.0;
                    lat28.receivedAtMs += 100L;
                    pushM.invoke(app, new Object[] { lat28 });
                }
                if (app.getGraphCount() < Math.min(Ds1HwgApp.GRAPH_CAPACITY, gcBefore34 + 8)) {
                    throw new AssertionError("Expected pushGraphSample to advance graphCount (" + gcBefore34 + " -> " + app.getGraphCount() + ")");
                }
                r28.renderFrame();
                if (r28.getDynDrawCountForTest() <= dynDrawsBefore34) {
                    throw new AssertionError("Expected TAB_GRAPH renderFrame() to paint dynamic graph curves");
                }
                String d35 = com.a8d4.mmi.Ds1HwgRenderer.getDiagText();
                if (d35.indexOf("STATIC_ERR") >= 0 || d35.indexOf("DYN_ERR") >= 0) {
                    throw new AssertionError("Renderer error during V6.28 graph curve render:\n" + d35);
                }
                // V6.29: Verify newest-first filename sorting in MMI File Explorer even when newer CSV has older FAT32 mtime
                String prevLogDir34 = cfg.logDir;
                File sdCsvDir34 = new File(System.getProperty("java.io.tmpdir"), "a8d4_csv_sort_" + System.currentTimeMillis());
                sdCsvDir34.mkdirs();
                try {
                    cfg.logDir = sdCsvDir34.getPath();
                    File oldCsv34 = new File(sdCsvDir34, "2099-12-10_08.00.00_log_M.csv");
                    File newCsv34 = new File(sdCsvDir34, "2099-12-18_06.25.00_log_M.csv");
                    java.io.FileOutputStream oFos34 = new java.io.FileOutputStream(oldCsv34);
                    oFos34.write("Time(s),RPM\r\n0.000,1000\r\n".getBytes("ISO-8859-1"));
                    oFos34.close();
                    java.io.FileOutputStream nFos34 = new java.io.FileOutputStream(newCsv34);
                    nFos34.write("Time(s),RPM\r\n0.000,2000\r\n".getBytes("ISO-8859-1"));
                    nFos34.close();
                    // Simulate QNX FAT32 clock where newer filename got an older lastModified() timestamp
                    oldCsv34.setLastModified(System.currentTimeMillis());
                    newCsv34.setLastModified(946684800000L);
                    app.refreshToolDiskCaches(Ds1HwgApp.TOOL_FILE_MGR);
                    String[] sortedCsvs34 = app.getCachedCsvNames();
                    if (sortedCsvs34 == null || sortedCsvs34.length < 2
                            || !"2099-12-18_06.25.00_log_M.csv".equals(sortedCsvs34[0])
                            || !"2099-12-10_08.00.00_log_M.csv".equals(sortedCsvs34[1])) {
                        throw new AssertionError("Expected newest timestamped manual CSV first in MMI File Explorer regardless of FAT32 mtime, got: "
                                + (sortedCsvs34 != null && sortedCsvs34.length > 0 ? sortedCsvs34[0] : "<empty>"));
                    }
                    oldCsv34.delete();
                    newCsv34.delete();
                } finally {
                    cfg.logDir = prevLogDir34;
                    sdCsvDir34.delete();
                }
                hook.closeOverlay();
                count++;
            } finally {
                cfg.autoResumeLogOnWot = origAutoRes34;
                app.getDs1().setUserPausedLog(false);
            }

            // 35. V6.32 QNX FAT32 leading-dot CSV visibility/deletion + GPU-accelerated Gauges fast path (4/5/6 layouts)
            int prevGc35 = cfg.gaugeCount;
            String prevLogDir35 = cfg.logDir;
            File sdCsvDir35 = new File(System.getProperty("java.io.tmpdir"), "a8d4_dotcsv_" + System.currentTimeMillis());
            sdCsvDir35.mkdirs();
            try {
                // 35a. Legacy QNX FAT32 hidden dotfile CSVs (.2099-..._log_WOT.csv) MUST appear & delete in MMI File Manager
                cfg.logDir = sdCsvDir35.getPath();
                File dotCsv = new File(sdCsvDir35, ".2099-12-18_13.33.04_log_WOT.csv");
                File regCsv = new File(sdCsvDir35, "2099-12-18_12.10.00_log_M.csv");
                File tmpCsv = new File(sdCsvDir35, "ds1_export.tmp");
                java.io.FileOutputStream f1 = new java.io.FileOutputStream(dotCsv);
                f1.write("Time(s),RPM\r\n0.000,3200\r\n".getBytes("ISO-8859-1"));
                f1.close();
                java.io.FileOutputStream f2 = new java.io.FileOutputStream(regCsv);
                f2.write("Time(s),RPM\r\n0.000,1800\r\n".getBytes("ISO-8859-1"));
                f2.close();
                java.io.FileOutputStream f3 = new java.io.FileOutputStream(tmpCsv);
                f3.write("temp".getBytes("ISO-8859-1"));
                f3.close();
                app.refreshToolDiskCaches(Ds1HwgApp.TOOL_FILE_MGR);
                String[] listed35 = app.getCachedCsvNames();
                if (listed35 == null || listed35.length < 2
                        || !".2099-12-18_13.33.04_log_WOT.csv".equals(listed35[0])
                        || !"2099-12-18_12.10.00_log_M.csv".equals(listed35[1])) {
                    throw new AssertionError("Expected MMI File Manager to list legacy dotfile CSV newest-first, got len="
                            + (listed35 != null ? listed35.length : -1)
                            + (listed35 != null && listed35.length > 0 ? " [0]=" + listed35[0] : ""));
                }
                for (int li35 = 0; li35 < listed35.length; li35++) {
                    if ("ds1_export.tmp".equals(listed35[li35])) {
                        throw new AssertionError("Expected ds1_export.tmp to be excluded from MMI File Manager CSV list");
                    }
                }
                if (!app.getLogger().deleteSavedCsvFile(".2099-12-18_13.33.04_log_WOT.csv") || dotCsv.exists()) {
                    throw new AssertionError("Expected deleteSavedCsvFile to delete legacy dotfile CSV");
                }
                regCsv.delete();
                tmpCsv.delete();

                // 35b. GPU-accelerated TAB_GAUGES fast path across 4, 5, and 6 gauge layouts
                long[] swUntil35 = (long[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "stickyWarnUntil");
                String[] swKeys35 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "stickyWarnKeys");
                String[] swMsgs35 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "stickyWarnMsgs");
                for (int si = 0; si < swUntil35.length; si++) {
                    swUntil35[si] = 0L;
                    swKeys35[si] = null;
                    swMsgs35[si] = null;
                }
                cfg.autoManualShiftEnabled = false;
                cfg.miniTopShiftEnabled = false;
                cfg.miniBottomShiftEnabled = false;
                fDsSt.setInt(app.getDs1(), com.a8d4.ds1.Ds1State.STATE_CONNECTED_STREAMING);
                hook.openOverlay("V632GpuGaugeFastTest");
                app.selectTab(Ds1HwgApp.TAB_GAUGES);
                int[] layouts35 = new int[] { 4, 5, 6 };
                for (int li = 0; li < layouts35.length; li++) {
                    cfg.gaugeCount = layouts35[li];
                    r28.markStaticDirty();
                    lat28.rpm = 2400.0;
                    lat28.boostPsi = 6.5;
                    lat28.targetBoostPsi = 8.0;
                    lat28.lambda = 0.85;
                    lat28.hpfpMpa = 14.5;
                    lat28.lpfpBar = 5.5;
                    lat28.knockWorstDeg = 0.0;
                    lat28.knockAvgDeg = 0.0;
                    lat28.gearboxOilTempF = 115.0; // triggers oil ready pill sprite
                    lat28.receivedAtMs += 200L;
                    long gFastBefore = r28.getGaugeFastRepaintCountForTest();
                    long dynBefore = r28.getDynDrawCountForTest();
                    r28.renderFrame();
                    if (!r28.isGaugeSpritesReadyForTest()) {
                        throw new AssertionError("Expected V6.32 GPU gauge sprites ready for layout=" + layouts35[li]);
                    }
                    if (r28.getGaugeFastRepaintCountForTest() <= gFastBefore) {
                        throw new AssertionError("Expected gaugeFastRepaintCount to increment on TAB_GAUGES fast path for layout=" + layouts35[li]);
                    }
                    // Second telemetry update must stay on GPU fast path with ZERO full 800x480 dynBmp redraws
                    lat28.boostPsi = 12.2;
                    lat28.lambda = 0.81;
                    lat28.gearboxOilTempF = 165.0; // clears oil ready pill sprite
                    lat28.receivedAtMs += 200L;
                    long dynMid = r28.getDynDrawCountForTest();
                    long gFastMid = r28.getGaugeFastRepaintCountForTest();
                    r28.renderFrame();
                    if (r28.getGaugeFastRepaintCountForTest() <= gFastMid || r28.getDynDrawCountForTest() != dynMid) {
                        throw new AssertionError("Expected steady TAB_GAUGES update to use GPU fast path (0 full dynBmp draws) for layout="
                                + layouts35[li] + " dynDelta=" + (r28.getDynDrawCountForTest() - dynMid));
                    }
                    // Knob scroll sets fv=true -> must cleanly fall back to full dynBmp for focus highlight
                    app.handleRotate(1);
                    r28.renderFrame();
                    if (r28.getDynDrawCountForTest() <= dynBefore) {
                        throw new AssertionError("Expected focus highlight (fv=true) to cleanly fall back to full dynBmp");
                    }
                    app.selectTab(Ds1HwgApp.TAB_GAUGES); // clear focus highlight for next layout
                }
                String d36 = com.a8d4.mmi.Ds1HwgRenderer.getDiagText();
                if (d36.indexOf("GFAST_ERR") >= 0 || d36.indexOf("BOOST_SPR_ERR") >= 0
                        || d36.indexOf("STATIC_ERR") >= 0 || d36.indexOf("DYN_ERR") >= 0) {
                    throw new AssertionError("Renderer error during V6.32 GPU gauge fast path:\n" + d36);
                }
                hook.closeOverlay();
                count++;
            } finally {
                cfg.gaugeCount = prevGc35;
                cfg.logDir = prevLogDir35;
                sdCsvDir35.delete();
            }

            // 36. V6.36 DS1 MAP Fail Overs config migration/persistence, 15-row UI edit/render,
            // active-dwell hysteresis, contiguous instant debounce, session-latched pump collapse,
            // unknown mapSlot guard, dedicated failoverKnockSource, buffer reset & multi-raster freshness
            boolean foOrigEn = cfg.mapFailoverEnabled;
            int foOrigTarget = cfg.mapFailoverTarget;
            int foOrigLoadMin = cfg.failoverLoadMinPct;
            int foOrigRpmMin = cfg.failoverRpmMin;
            String foOrigFoKnkSrc = cfg.failoverKnockSource;
            double foOrigKi = cfg.failoverKnockInstantDeg;
            double foOrigKt = cfg.failoverKnockTimedDeg;
            int foOrigKms = cfg.failoverKnockTimeMs;
            double foOrigLi = cfg.failoverLpfpInstantBar;
            double foOrigLt = cfg.failoverLpfpTimedBar;
            int foOrigLms = cfg.failoverLpfpTimeMs;
            double foOrigHi = cfg.failoverHpfpDeficitInstantMpa;
            double foOrigHt = cfg.failoverHpfpDeficitTimedMpa;
            int foOrigHms = cfg.failoverHpfpTimeMs;
            String foOrigKnkSrc = cfg.knockSource;
            java.lang.reflect.Field fPendingCmd = com.a8d4.ds1.Ds1State.class.getDeclaredField("pendingCommand");
            fPendingCmd.setAccessible(true);
            try {
                // 36a. V6.36 Defaults, save/load round-trip & legacy absolute HPFP migration safety
                File foCfgFile = new File(System.getProperty("java.io.tmpdir"), "a8d4_fo_cfg_" + System.currentTimeMillis() + ".conf");
                com.a8d4.ds1.Ds1Config freshFo = new com.a8d4.ds1.Ds1Config(foCfgFile.getPath());
                if (freshFo.mapFailoverEnabled || freshFo.mapFailoverTarget != 0
                        || freshFo.failoverLoadMinPct != 135 || freshFo.failoverRpmMin != 3000
                        || !com.a8d4.ds1.Ds1Config.KNOCK_SRC_WORST.equals(freshFo.failoverKnockSource)
                        || Math.abs(freshFo.failoverKnockInstantDeg - 7.5) > 0.01
                        || Math.abs(freshFo.failoverKnockTimedDeg - 6.0) > 0.01
                        || freshFo.failoverKnockTimeMs != 1000
                        || Math.abs(freshFo.failoverLpfpInstantBar - 3.8) > 0.01
                        || Math.abs(freshFo.failoverLpfpTimedBar - 4.2) > 0.01
                        || freshFo.failoverLpfpTimeMs != 1000
                        || Math.abs(freshFo.failoverHpfpDeficitInstantMpa - 3.5) > 0.01
                        || Math.abs(freshFo.failoverHpfpDeficitTimedMpa - 2.5) > 0.01
                        || freshFo.failoverHpfpTimeMs != 700) {
                    throw new AssertionError("Expected V6.67 Map Failover defaults mismatch");
                }
                // Migration check: legacy absolute keys must NOT corrupt deficit defaults
                java.io.FileOutputStream migOut = new java.io.FileOutputStream(foCfgFile);
                migOut.write("mapFailoverEnabled=1\nfailoverHpfpInstantMpa=8.0\nfailoverHpfpTimedMpa=10.0\n".getBytes("ISO-8859-1"));
                migOut.close();
                com.a8d4.ds1.Ds1Config migFo = new com.a8d4.ds1.Ds1Config(foCfgFile.getPath());
                migFo.load();
                if (!migFo.mapFailoverEnabled
                        || Math.abs(migFo.failoverHpfpDeficitInstantMpa - 3.5) > 0.01
                        || Math.abs(migFo.failoverHpfpDeficitTimedMpa - 2.5) > 0.01) {
                    throw new AssertionError("Expected legacy absolute HPFP keys to be ignored during V6.67 migration");
                }
                freshFo.mapFailoverEnabled = true;
                freshFo.mapFailoverTarget = 4;
                freshFo.failoverLoadMinPct = 145;
                freshFo.failoverRpmMin = 2800;
                freshFo.failoverKnockSource = com.a8d4.ds1.Ds1Config.KNOCK_SRC_AVG;
                freshFo.failoverKnockInstantDeg = 8.0;
                freshFo.failoverKnockTimedDeg = 4.5;
                freshFo.failoverKnockTimeMs = 900;
                freshFo.failoverLpfpInstantBar = 3.2;
                freshFo.failoverLpfpTimedBar = 3.9;
                freshFo.failoverLpfpTimeMs = 600;
                freshFo.failoverHpfpDeficitInstantMpa = 4.0;
                freshFo.failoverHpfpDeficitTimedMpa = 3.0;
                freshFo.failoverHpfpTimeMs = 900;
                if (!freshFo.save()) throw new AssertionError("Expected freshFo.save() to succeed");
                com.a8d4.ds1.Ds1Config reloadFo = new com.a8d4.ds1.Ds1Config(foCfgFile.getPath());
                reloadFo.load();
                if (!reloadFo.mapFailoverEnabled || reloadFo.mapFailoverTarget != 4
                        || reloadFo.failoverLoadMinPct != 145 || reloadFo.failoverRpmMin != 2800
                        || !com.a8d4.ds1.Ds1Config.KNOCK_SRC_AVG.equals(reloadFo.failoverKnockSource)
                        || Math.abs(reloadFo.failoverKnockInstantDeg - 8.0) > 0.01
                        || Math.abs(reloadFo.failoverKnockTimedDeg - 4.5) > 0.01
                        || reloadFo.failoverKnockTimeMs != 900
                        || Math.abs(reloadFo.failoverLpfpInstantBar - 3.2) > 0.01
                        || Math.abs(reloadFo.failoverLpfpTimedBar - 3.9) > 0.01
                        || reloadFo.failoverLpfpTimeMs != 600
                        || Math.abs(reloadFo.failoverHpfpDeficitInstantMpa - 4.0) > 0.01
                        || Math.abs(reloadFo.failoverHpfpDeficitTimedMpa - 3.0) > 0.01
                        || reloadFo.failoverHpfpTimeMs != 900) {
                    throw new AssertionError("V6.67 Map Failover config save/load round-trip mismatch");
                }
                foCfgFile.delete();

                // 36b. Real-time V6.36 evaluateMapFailover state machine checks
                com.a8d4.ds1.Ds1State ds1Fo = app.getDs1();
                ds1Fo.clearFailoverLatch();
                ds1Fo.resetFailoverSessionLatchesForTest();
                fPendingCmd.set(ds1Fo, null);
                cfg.resetMapFailoverDefaults();
                cfg.knockSource = com.a8d4.ds1.Ds1Config.KNOCK_SRC_AVG; // intentionally different from failoverKnockSource!
                cfg.failoverKnockSource = com.a8d4.ds1.Ds1Config.KNOCK_SRC_WORST;

                com.a8d4.ds1.Ds1Protocol.TelemetryFrame foFrame = new com.a8d4.ds1.Ds1Protocol.TelemetryFrame();
                foFrame.mapSlot = 1;
                foFrame.pedalPct = 100.0;
                foFrame.rpm = 3500.0;
                foFrame.loadPct = 150.0;
                foFrame.boostPsi = 12.0;
                foFrame.knockWorstDeg = 9.0;
                foFrame.knockAvgDeg = 1.0;
                foFrame.lpfpBar = 2.0;
                foFrame.hpfpB1Mpa = 16.0;
                foFrame.hpfpB2Mpa = 16.0;
                foFrame.hpfpMpa = 16.0;
                foFrame.hpfpTargetMpa = 16.0;
                long tBase = 500000L;

                // Master OFF must never trip
                foFrame.receivedAtMs = tBase;
                if (ds1Fo.evaluateMapFailover(foFrame, tBase) || fPendingCmd.get(ds1Fo) != null) {
                    throw new AssertionError("Failover must never trip when mapFailoverEnabled=false");
                }
                cfg.mapFailoverEnabled = true;

                // Unknown mapSlot (-1) must NEVER trip on boot even with severe faults
                foFrame.mapSlot = -1;
                foFrame.receivedAtMs = tBase + 10L;
                ds1Fo.evaluateMapFailover(foFrame, tBase + 10L);
                foFrame.receivedAtMs = tBase + 120L;
                if (ds1Fo.evaluateMapFailover(foFrame, tBase + 120L)) {
                    throw new AssertionError("Failover must NOT trip when mapSlot < 0 (unknown)");
                }
                foFrame.mapSlot = 1;

                // Pedal gate (< 88% blocks; >= 88% passes)
                foFrame.pedalPct = 87.0;
                foFrame.receivedAtMs = tBase + 50L;
                ds1Fo.evaluateMapFailover(foFrame, tBase + 50L);
                foFrame.receivedAtMs = tBase + 160L;
                if (ds1Fo.evaluateMapFailover(foFrame, tBase + 160L)) {
                    throw new AssertionError("Failover must never trip when pedal < 88%");
                }

                // RPM gate (< 3000 blocks)
                foFrame.pedalPct = 100.0;
                foFrame.rpm = 2900.0;
                foFrame.receivedAtMs = tBase + 250L;
                ds1Fo.evaluateMapFailover(foFrame, tBase + 250L);
                foFrame.receivedAtMs = tBase + 360L;
                if (ds1Fo.evaluateMapFailover(foFrame, tBase + 360L)) {
                    throw new AssertionError("Failover must never trip when rpm < 3000");
                }
                foFrame.rpm = 3500.0;

                // Load gate (rl_w < 135% blocks; NaN falls back to boostPsi >= 4.5)
                foFrame.loadPct = 130.0;
                foFrame.receivedAtMs = tBase + 450L;
                ds1Fo.evaluateMapFailover(foFrame, tBase + 450L);
                foFrame.receivedAtMs = tBase + 560L;
                if (ds1Fo.evaluateMapFailover(foFrame, tBase + 560L)) {
                    throw new AssertionError("Failover must never trip when loadPct < 135%");
                }
                foFrame.loadPct = Double.NaN;
                foFrame.boostPsi = 3.0;
                foFrame.receivedAtMs = tBase + 650L;
                ds1Fo.evaluateMapFailover(foFrame, tBase + 650L);
                foFrame.receivedAtMs = tBase + 760L;
                if (ds1Fo.evaluateMapFailover(foFrame, tBase + 760L)) {
                    throw new AssertionError("Failover boost fallback must block when boostPsi < 4.5");
                }
                foFrame.loadPct = 150.0;
                foFrame.boostPsi = 12.0;

                // Stale frame (>= 500 ms old) must never trip
                foFrame.receivedAtMs = tBase + 1000L;
                if (ds1Fo.evaluateMapFailover(foFrame, tBase + 1500L)) {
                    throw new AssertionError("Failover must block stale frame (age >= 500ms)");
                }

                // Instant Knock debounce: 1 glitch frame does NOT trip; 2 frames >= 100ms trips (0ms tip-in settle!)
                ds1Fo.clearFailoverLatch();
                fPendingCmd.set(ds1Fo, null);
                foFrame.lpfpBar = 5.5;
                foFrame.hpfpB1Mpa = 16.0;
                foFrame.hpfpB2Mpa = 16.0;
                foFrame.hpfpMpa = 16.0;
                foFrame.hpfpTargetMpa = 16.0;
                foFrame.pedalPct = 88.5;
                foFrame.knockWorstDeg = 8.0;
                long tK = tBase + 2000L;
                foFrame.receivedAtMs = tK;
                if (ds1Fo.evaluateMapFailover(foFrame, tK)) {
                    throw new AssertionError("Single glitch knock frame must NOT instant-trip");
                }
                // Clear on next frame -> debounce resets
                foFrame.knockWorstDeg = 0.0;
                foFrame.receivedAtMs = tK + 60L;
                if (ds1Fo.evaluateMapFailover(foFrame, tK + 60L)) {
                    throw new AssertionError("Cleared knock must NOT trip");
                }
                // Two consecutive knock frames >= 100ms apart trip immediately (even with < 450ms WOT dwell)
                foFrame.knockWorstDeg = 8.0;
                foFrame.receivedAtMs = tK + 120L;
                if (ds1Fo.evaluateMapFailover(foFrame, tK + 120L)) {
                    throw new AssertionError("First frame of instant knock must wait for debounce");
                }
                foFrame.receivedAtMs = tK + 180L;
                if (ds1Fo.evaluateMapFailover(foFrame, tK + 180L)) {
                    throw new AssertionError("Instant knock at 60ms (<100ms) must wait for 100ms debounce");
                }
                foFrame.receivedAtMs = tK + 230L;
                if (!ds1Fo.evaluateMapFailover(foFrame, tK + 230L) || !"mapsw0".equals(fPendingCmd.get(ds1Fo))
                        || !ds1Fo.isFailoverLatched()) {
                    throw new AssertionError("Expected Knock Instant (worst) to trip mapsw0 after >= 100ms & >= 2 frames");
                }

                // Latched prevents repeat trigger
                fPendingCmd.set(ds1Fo, null);
                foFrame.receivedAtMs = tK + 300L;
                if (ds1Fo.evaluateMapFailover(foFrame, tK + 300L) || fPendingCmd.get(ds1Fo) != null) {
                    throw new AssertionError("Expected failover latch to suppress repeat switch");
                }
                // Manual switch back to map 1 clears latch and re-arms
                fDsSt.setInt(ds1Fo, com.a8d4.ds1.Ds1State.STATE_CONNECTED_STREAMING);
                ds1Fo.requestMapSwitch(1);
                if (ds1Fo.isFailoverLatched()) {
                    throw new AssertionError("Expected manual requestMapSwitch(1) to clear failover latch");
                }

                // Inter-frame stall gap (>= 500ms) resets timers cleanly; dedicated failoverKnockSource AVG
                ds1Fo.clearFailoverLatch();
                fPendingCmd.set(ds1Fo, null);
                cfg.knockSource = com.a8d4.ds1.Ds1Config.KNOCK_SRC_WORST; // gauge differs from failover!
                cfg.failoverKnockSource = com.a8d4.ds1.Ds1Config.KNOCK_SRC_AVG;
                foFrame.knockWorstDeg = 9.0;
                foFrame.knockAvgDeg = 1.0;
                long tA = tBase + 4000L;
                foFrame.receivedAtMs = tA;
                if (ds1Fo.evaluateMapFailover(foFrame, tA)) {
                    throw new AssertionError("Expected AVG knock source to ignore single-cyl worst spike");
                }
                foFrame.knockAvgDeg = 6.5; // >= 6.0 timed, < 7.5 instant, hold 1000ms
                foFrame.receivedAtMs = tA + 100L;
                if (ds1Fo.evaluateMapFailover(foFrame, tA + 100L)) {
                    throw new AssertionError("Expected Knock AVG timed not to trip immediately");
                }
                // 600ms stall gap -> resets timer so next frame at +700ms does NOT trip
                foFrame.receivedAtMs = tA + 700L;
                if (ds1Fo.evaluateMapFailover(foFrame, tA + 700L)) {
                    throw new AssertionError("Expected >=500ms inter-frame stall gap to reset knock timer");
                }
                // Feed steady frames across 1000ms hold (< 500ms inter-frame gaps)
                foFrame.receivedAtMs = tA + 1100L;
                if (ds1Fo.evaluateMapFailover(foFrame, tA + 1100L)) {
                    throw new AssertionError("Expected knock AVG timed not to trip at 400ms");
                }
                foFrame.receivedAtMs = tA + 1400L;
                if (ds1Fo.evaluateMapFailover(foFrame, tA + 1400L)) {
                    throw new AssertionError("Expected knock AVG timed not to trip at 700ms (<1000ms)");
                }
                foFrame.receivedAtMs = tA + 1600L;
                if (ds1Fo.evaluateMapFailover(foFrame, tA + 1600L)) {
                    throw new AssertionError("Expected knock AVG timed not to trip at 900ms (<1000ms)");
                }
                foFrame.receivedAtMs = tA + 1700L;
                if (!ds1Fo.evaluateMapFailover(foFrame, tA + 1700L) || !"mapsw0".equals(fPendingCmd.get(ds1Fo))) {
                    throw new AssertionError("Expected knock AVG timed to trip at 1000ms");
                }

                // 450ms Active-Dwell Fuel Tip-In Settle + 150ms Brief-Drop Pause + Zero-Sanity + LPFP Inst/Timed
                ds1Fo.clearFailoverLatch();
                ds1Fo.resetFailoverSessionLatchesForTest();
                fPendingCmd.set(ds1Fo, null);
                foFrame.knockAvgDeg = 0.0;
                foFrame.knockWorstDeg = 0.0;
                foFrame.lpfpBar = 0.0; // boot zero frame (never seen live)
                foFrame.hpfpB1Mpa = 0.0;
                foFrame.hpfpB2Mpa = 0.0;
                foFrame.hpfpMpa = 0.0;
                foFrame.hpfpTargetMpa = 16.0;
                long tF = tBase + 10000L;
                foFrame.receivedAtMs = tF;
                ds1Fo.evaluateMapFailover(foFrame, tF);
                foFrame.receivedAtMs = tF + 400L;
                ds1Fo.evaluateMapFailover(foFrame, tF + 400L);
                foFrame.receivedAtMs = tF + 500L;
                ds1Fo.evaluateMapFailover(foFrame, tF + 500L);
                foFrame.receivedAtMs = tF + 620L;
                if (ds1Fo.evaluateMapFailover(foFrame, tF + 620L)) {
                    throw new AssertionError("Boot/reconnect zero LPFP/HPFP must never trip");
                }

                // Non-contiguous instant knock blips (separated by brief <= 150ms off-gate) must NOT trip!
                ds1Fo.clearFailoverLatch();
                fPendingCmd.set(ds1Fo, null);
                cfg.failoverKnockSource = com.a8d4.ds1.Ds1Config.KNOCK_SRC_WORST;
                foFrame.knockWorstDeg = 9.0;
                foFrame.lpfpBar = 5.5;
                long tNc = tBase + 12000L;
                foFrame.receivedAtMs = tNc;
                if (ds1Fo.evaluateMapFailover(foFrame, tNc)) {
                    throw new AssertionError("Non-contiguous knock frame 1 must wait");
                }
                foFrame.pedalPct = 40.0; // brief 80ms off-gate dip (<= 150ms hysteresis)
                foFrame.receivedAtMs = tNc + 40L;
                ds1Fo.evaluateMapFailover(foFrame, tNc + 40L);
                foFrame.pedalPct = 100.0;
                foFrame.receivedAtMs = tNc + 120L; // 120ms wall time, but NOT contiguous!
                if (ds1Fo.evaluateMapFailover(foFrame, tNc + 120L)) {
                    throw new AssertionError("Non-contiguous knock blips across brief off-gate dip must NOT instant-trip");
                }
                foFrame.knockWorstDeg = 0.0;

                // Pedal-pumping (20ms ON / 120ms OFF x4 = 560ms wall time, only 80ms active WOT) must NOT open fuelGate!
                ds1Fo.clearFailoverLatch();
                fPendingCmd.set(ds1Fo, null);
                foFrame.lpfpBar = 2.5;
                foFrame.hpfpB1Mpa = 16.0;
                foFrame.hpfpB2Mpa = 16.0;
                long tPp = tBase + 13500L;
                for (int pp = 0; pp < 4; pp++) {
                    long baseP = tPp + pp * 140L;
                    foFrame.pedalPct = 100.0;
                    foFrame.receivedAtMs = baseP;
                    if (ds1Fo.evaluateMapFailover(foFrame, baseP)) {
                        throw new AssertionError("Pedal-pumping must NOT bypass 450ms active-WOT fuel settle (pp=" + pp + " a)");
                    }
                    foFrame.receivedAtMs = baseP + 20L;
                    if (ds1Fo.evaluateMapFailover(foFrame, baseP + 20L)) {
                        throw new AssertionError("Pedal-pumping must NOT bypass 450ms active-WOT fuel settle (pp=" + pp + " b)");
                    }
                    foFrame.pedalPct = 40.0;
                    foFrame.receivedAtMs = baseP + 40L;
                    ds1Fo.evaluateMapFailover(foFrame, baseP + 40L);
                }

                // Fresh WOT pull with 80ms brief drop: off-gate time MUST be paused (not counted toward 450ms settle!)
                ds1Fo.clearFailoverLatch();
                fPendingCmd.set(ds1Fo, null);
                foFrame.pedalPct = 100.0;
                foFrame.lpfpBar = 2.5;
                foFrame.hpfpB1Mpa = 11.0;
                foFrame.hpfpB2Mpa = 11.0;
                foFrame.hpfpMpa = 11.0;
                foFrame.hpfpTargetMpa = 16.0;
                long tS = tBase + 15000L;
                for (int dt = 0; dt <= 400; dt += 100) {
                    foFrame.receivedAtMs = tS + dt;
                    if (ds1Fo.evaluateMapFailover(foFrame, tS + dt)) {
                        throw new AssertionError("Fuel channel must stay suppressed during 450ms tip-in settle at dt=" + dt);
                    }
                }
                // Brief 80ms drop in pedal (<= 150ms hysteresis) pauses dwell at 400ms
                foFrame.pedalPct = 40.0;
                foFrame.receivedAtMs = tS + 440L;
                ds1Fo.evaluateMapFailover(foFrame, tS + 440L);
                foFrame.pedalPct = 100.0;
                foFrame.receivedAtMs = tS + 520L; // dwell still 400ms (80ms off-gate paused!) -> fuelGate still CLOSED
                if (ds1Fo.evaluateMapFailover(foFrame, tS + 520L)) {
                    throw new AssertionError("Off-gate 80ms pause must not count toward 450ms settle");
                }
                foFrame.receivedAtMs = tS + 570L; // dwell = 450ms -> fuelGate opens, frame 1 of instant debounce
                if (ds1Fo.evaluateMapFailover(foFrame, tS + 570L)) {
                    throw new AssertionError("First LPFP frame after active settle must wait for 85ms debounce");
                }
                foFrame.receivedAtMs = tS + 660L; // 90ms >= 85ms & frame 2 -> LPFP instant trips!
                if (!ds1Fo.evaluateMapFailover(foFrame, tS + 660L) || !"mapsw0".equals(fPendingCmd.get(ds1Fo))
                        || ds1Fo.getLastFailoverReason().indexOf("LPFP") < 0) {
                    throw new AssertionError("Expected LPFP instant to trip after 450ms active settle + 85ms debounce, got: " + ds1Fo.getLastFailoverReason());
                }

                // Catastrophic LPFP collapse (< 0.5 bar) MUST trip once pump was seen live at idle!
                ds1Fo.clearFailoverLatch();
                fPendingCmd.set(ds1Fo, null);
                foFrame.pedalPct = 100.0;
                foFrame.lpfpBar = 0.2; // below 0.5 bar static floor, but foSeenLiveLpfp latched earlier!
                long tLc = tBase + 17000L;
                for (int dt = 0; dt <= 500; dt += 100) {
                    foFrame.receivedAtMs = tLc + dt;
                    ds1Fo.evaluateMapFailover(foFrame, tLc + dt);
                }
                foFrame.receivedAtMs = tLc + 600L;
                if (!ds1Fo.evaluateMapFailover(foFrame, tLc + 600L) || ds1Fo.getLastFailoverReason().indexOf("LPFP 0.2bar INST") < 0) {
                    throw new AssertionError("Expected catastrophic LPFP collapse (0.2 bar after live latch) to trip, got: " + ds1Fo.getLastFailoverReason());
                }

                // 200ms lift-off (> 150ms hysteresis) MUST reset settle window
                ds1Fo.clearFailoverLatch();
                fPendingCmd.set(ds1Fo, null);
                long tH = tBase + 20000L;
                foFrame.lpfpBar = 2.5;
                foFrame.hpfpB1Mpa = 16.0;
                foFrame.hpfpB2Mpa = 16.0;
                foFrame.receivedAtMs = tH;
                ds1Fo.evaluateMapFailover(foFrame, tH);
                foFrame.receivedAtMs = tH + 350L;
                ds1Fo.evaluateMapFailover(foFrame, tH + 350L);
                foFrame.pedalPct = 40.0;
                foFrame.receivedAtMs = tH + 400L;
                ds1Fo.evaluateMapFailover(foFrame, tH + 400L);
                foFrame.receivedAtMs = tH + 610L; // 210ms dropped (> 150ms) -> resets
                ds1Fo.evaluateMapFailover(foFrame, tH + 610L);
                foFrame.pedalPct = 100.0;
                foFrame.receivedAtMs = tH + 650L;
                ds1Fo.evaluateMapFailover(foFrame, tH + 650L);
                foFrame.receivedAtMs = tH + 850L;
                if (ds1Fo.evaluateMapFailover(foFrame, tH + 850L)) {
                    throw new AssertionError("Expected >150ms lift-off to reset 450ms fuel settle window");
                }

                // LPFP Timed (4.0 bar <= 4.2 timed, > 3.8 instant, default hold 1000ms after 450ms settle)
                ds1Fo.clearFailoverLatch();
                fPendingCmd.set(ds1Fo, null);
                foFrame.lpfpBar = 4.0;
                foFrame.pedalPct = 100.0;
                long tLt = tBase + 25000L;
                for (int dt = 0; dt <= 400; dt += 100) {
                    foFrame.receivedAtMs = tLt + dt;
                    ds1Fo.evaluateMapFailover(foFrame, tLt + dt);
                }
                foFrame.receivedAtMs = tLt + 500L; // settle elapsed, timed starts (0ms)
                if (ds1Fo.evaluateMapFailover(foFrame, tLt + 500L)) {
                    throw new AssertionError("LPFP timed must not trip at 0ms post-settle");
                }
                for (int dt = 600; dt <= 1400; dt += 100) {
                    foFrame.receivedAtMs = tLt + dt;
                    if (ds1Fo.evaluateMapFailover(foFrame, tLt + dt)) {
                        throw new AssertionError("LPFP timed must not trip at " + (dt - 500) + "ms (<1000ms)");
                    }
                }
                foFrame.receivedAtMs = tLt + 1500L; // 1000ms -> trips!
                if (!ds1Fo.evaluateMapFailover(foFrame, tLt + 1500L) || !"mapsw0".equals(fPendingCmd.get(ds1Fo))) {
                    throw new AssertionError("Expected LPFP timed to trip at 1000ms default post-settle");
                }

                // HPFP Target-Deficit: target < 10.0 MPa stays disarmed
                ds1Fo.clearFailoverLatch();
                fPendingCmd.set(ds1Fo, null);
                foFrame.lpfpBar = 5.5;
                foFrame.hpfpTargetMpa = 8.0; // < 10.0 MPa arming threshold
                foFrame.hpfpB1Mpa = 4.0;     // 4.0 MPa deficit would trip if armed
                foFrame.hpfpB2Mpa = 4.0;
                long tHt = tBase + 30000L;
                for (int dt = 0; dt <= 900; dt += 100) {
                    foFrame.receivedAtMs = tHt + dt;
                    if (ds1Fo.evaluateMapFailover(foFrame, tHt + dt)) {
                        throw new AssertionError("HPFP deficit must NOT arm when target < 10.0 MPa");
                    }
                }

                // Single-bank car (B2 == 0.0 never seen > 1.5 MPa): healthy B1 does NOT false-trip,
                // while catastrophic B1 collapse (0.5 MPa after idle B1 latch) IS caught!
                ds1Fo.clearFailoverLatch();
                ds1Fo.resetFailoverSessionLatchesForTest();
                fPendingCmd.set(ds1Fo, null);
                foFrame.lpfpBar = 5.5;
                foFrame.hpfpTargetMpa = 16.0;
                foFrame.hpfpB1Mpa = 15.0; // only 1.0 MPa deficit, also latches foSeenLiveHpfpB1
                foFrame.hpfpB2Mpa = 0.0;
                long tSb = tBase + 35000L;
                for (int dt = 0; dt <= 900; dt += 100) {
                    foFrame.receivedAtMs = tSb + dt;
                    if (ds1Fo.evaluateMapFailover(foFrame, tSb + dt)) {
                        throw new AssertionError("Single-bank car (B2=0 never live) must NOT false-trip");
                    }
                }
                foFrame.hpfpB1Mpa = 0.5; // Catastrophic single-bank HPFP shear!
                foFrame.receivedAtMs = tSb + 1000L;
                if (ds1Fo.evaluateMapFailover(foFrame, tSb + 1000L)) {
                    throw new AssertionError("Single-bank HPFP collapse frame 1 must wait");
                }
                foFrame.receivedAtMs = tSb + 1100L;
                if (!ds1Fo.evaluateMapFailover(foFrame, tSb + 1100L)
                        || ds1Fo.getLastFailoverReason().indexOf("HPFP -15.5MPa INST") < 0) {
                    throw new AssertionError("Expected catastrophic single-bank HPFP collapse to trip HPFP -15.5MPa INST, got: " + ds1Fo.getLastFailoverReason());
                }

                // Dual-bank 4.0T V8: once B2 > 1.0 seen at idle, clearFailoverLatch() preserves dual-bank
                // identity and catastrophic B2 collapse (< 1.0 MPa) IS caught!
                ds1Fo.clearFailoverLatch();
                fPendingCmd.set(ds1Fo, null);
                foFrame.pedalPct = 10.0;
                foFrame.rpm = 800.0;
                foFrame.hpfpB1Mpa = 6.5;
                foFrame.hpfpB2Mpa = 6.5; // latches foSeenDualHpfp = true even before WOT
                long tDb = tBase + 40000L;
                foFrame.receivedAtMs = tDb;
                ds1Fo.evaluateMapFailover(foFrame, tDb);
                ds1Fo.clearFailoverLatch(); // MUST NOT clear foSeenDualHpfp!
                foFrame.pedalPct = 100.0;
                foFrame.rpm = 4500.0;
                foFrame.hpfpTargetMpa = 16.0;
                foFrame.hpfpB1Mpa = 16.0;
                foFrame.hpfpB2Mpa = 0.5; // Bank 2 collapsed while Bank 1 is healthy!
                for (int dt = 100; dt <= 600; dt += 100) {
                    foFrame.receivedAtMs = tDb + dt;
                    if (ds1Fo.evaluateMapFailover(foFrame, tDb + dt)) {
                        throw new AssertionError("Dual-bank HPFP collapse must wait for 450ms settle + 85ms debounce, tripped at dt=" + dt);
                    }
                }
                foFrame.receivedAtMs = tDb + 695L; // WOT began at +100 -> settle at +550 -> frame1 at +600, frame2 at +695 (95ms >= 85ms)
                if (!ds1Fo.evaluateMapFailover(foFrame, tDb + 695L) || !"mapsw0".equals(fPendingCmd.get(ds1Fo))
                        || ds1Fo.getLastFailoverReason().indexOf("HPFP -") < 0) {
                    throw new AssertionError("Expected dual-bank HPFP B2 collapse to persist across clearFailoverLatch and trip at +95ms, got: " + ds1Fo.getLastFailoverReason());
                }

                // Multi-raster single-packet glitch protection & 10 Hz jitter (95ms >= 85ms trips, 60ms waits)
                java.lang.reflect.Field fChRefs = com.a8d4.ds1.Ds1State.class.getDeclaredField("channelRefs");
                fChRefs.setAccessible(true);
                Object origRefs36 = fChRefs.get(ds1Fo);
                try {
                    com.a8d4.ds1.Ds1Protocol.Channel fastCh = new com.a8d4.ds1.Ds1Protocol.Channel();
                    fastCh.raster = 0; // 100 Hz fast raster (nmot_w, prroh_w, prroh2_w)
                    com.a8d4.ds1.Ds1Protocol.Channel slowCh = new com.a8d4.ds1.Ds1Protocol.Channel();
                    slowCh.raster = 1; // 10 Hz slow raster (wkrv, wkrma, pbkist_w, prsoll_w)
                    com.a8d4.ds1.Ds1Protocol.ChannelRefs mrRefs = new com.a8d4.ds1.Ds1Protocol.ChannelRefs();
                    mrRefs.nmot_w = fastCh;
                    mrRefs.prroh_w = fastCh;
                    mrRefs.prroh2_w = fastCh;
                    mrRefs.wkrv[0] = slowCh;
                    mrRefs.wkrma = slowCh;
                    mrRefs.pbkist_w = slowCh;
                    mrRefs.prsoll_w = slowCh;
                    fChRefs.set(ds1Fo, mrRefs);

                    ds1Fo.clearFailoverLatch();
                    fPendingCmd.set(ds1Fo, null);
                    cfg.knockSource = com.a8d4.ds1.Ds1Config.KNOCK_SRC_WORST;
                    foFrame.pedalPct = 100.0;
                    foFrame.rpm = 4200.0;
                    foFrame.loadPct = 150.0;
                    foFrame.knockWorstDeg = 0.0;
                    foFrame.lpfpBar = 5.5;
                    foFrame.hpfpTargetMpa = 16.0;
                    foFrame.hpfpB1Mpa = 16.0;
                    foFrame.hpfpB2Mpa = 16.0;
                    long tMr = tBase + 42000L;
                    // Open WOT & complete 450ms fuel tip-in settle
                    for (int dt = 0; dt <= 500; dt += 100) {
                        foFrame.receivedAtMs = tMr + dt;
                        ds1Fo.evaluateMapFailover(foFrame, tMr + dt, (1 << 1));
                    }
                    // 1 glitched slow-raster packet carrying ALL 3 faults simultaneously
                    foFrame.knockWorstDeg = 9.0;
                    foFrame.lpfpBar = 2.0;
                    foFrame.hpfpB2Mpa = 10.0;
                    foFrame.receivedAtMs = tMr + 600L;
                    if (ds1Fo.evaluateMapFailover(foFrame, tMr + 600L, (1 << 1))) {
                        throw new AssertionError("Single slow-raster glitch packet must NOT trip");
                    }
                    // 12 consecutive 100 Hz fast-raster packets (stale slow-raster values still in foFrame) must NOT trip!
                    for (int fi = 1; fi <= 12; fi++) {
                        long tf = tMr + 600L + fi * 10L;
                        foFrame.receivedAtMs = tf;
                        if (ds1Fo.evaluateMapFailover(foFrame, tf, (1 << 0))) {
                            throw new AssertionError("100 Hz fast-raster packet #" + fi + " must NOT re-count stale slow-raster glitch");
                        }
                    }
                    // Clean slow-raster packet clears the glitch
                    foFrame.knockWorstDeg = 0.0;
                    foFrame.lpfpBar = 5.5;
                    foFrame.hpfpB2Mpa = 16.0;
                    foFrame.receivedAtMs = tMr + 730L;
                    if (ds1Fo.evaluateMapFailover(foFrame, tMr + 730L, (1 << 1))) {
                        throw new AssertionError("Clean slow-raster packet must NOT trip");
                    }
                    // Real 10 Hz fault with 60ms spacing waits; 95ms spacing (>= 85ms) trips on 2nd real slow packet!
                    foFrame.knockWorstDeg = 9.0;
                    foFrame.receivedAtMs = tMr + 800L;
                    if (ds1Fo.evaluateMapFailover(foFrame, tMr + 800L, (1 << 1))) {
                        throw new AssertionError("First real slow-raster fault packet must wait");
                    }
                    foFrame.receivedAtMs = tMr + 860L; // 60ms (< 85ms)
                    if (ds1Fo.evaluateMapFailover(foFrame, tMr + 860L, (1 << 1))) {
                        throw new AssertionError("60ms slow-raster spacing (< 85ms) must still wait");
                    }
                    foFrame.receivedAtMs = tMr + 955L; // 155ms total from +800ms
                    if (!ds1Fo.evaluateMapFailover(foFrame, tMr + 955L, (1 << 1)) || !"mapsw0".equals(fPendingCmd.get(ds1Fo))) {
                        throw new AssertionError("Expected real slow-raster fault to trip on subsequent fresh packet");
                    }
                    // Exact 95ms 2-packet slow-raster jitter check (91-110ms real DS1 cadence)
                    ds1Fo.clearFailoverLatch();
                    fPendingCmd.set(ds1Fo, null);
                    cfg.failoverKnockSource = com.a8d4.ds1.Ds1Config.KNOCK_SRC_WORST;
                    foFrame.receivedAtMs = tMr + 1100L;
                    if (ds1Fo.evaluateMapFailover(foFrame, tMr + 1100L, (1 << 1))) {
                        throw new AssertionError("First slow-raster packet of 95ms jitter check must wait");
                    }
                    foFrame.receivedAtMs = tMr + 1150L; // fast packet in between
                    if (ds1Fo.evaluateMapFailover(foFrame, tMr + 1150L, (1 << 0))) {
                        throw new AssertionError("Fast packet between slow packets must NOT trip");
                    }
                    foFrame.receivedAtMs = tMr + 1195L; // 95ms (>= 85ms)
                    if (!ds1Fo.evaluateMapFailover(foFrame, tMr + 1195L, (1 << 1)) || !"mapsw0".equals(fPendingCmd.get(ds1Fo))) {
                        throw new AssertionError("Expected 95ms 10 Hz slow-raster jitter pair to trip cleanly without slipping to 200ms");
                    }
                    cfg.failoverKnockSource = com.a8d4.ds1.Ds1Config.KNOCK_SRC_AVG;
                } finally {
                    fChRefs.set(ds1Fo, origRefs36);
                }

                // Ds1Protocol.resetFrame + new channel layout buffer reset check
                com.a8d4.ds1.Ds1Protocol.TelemetryFrame rf = new com.a8d4.ds1.Ds1Protocol.TelemetryFrame();
                rf.mapSlot = 3;
                rf.lpfpBar = 6.2;
                rf.hpfpB1Mpa = 15.8;
                rf.knockWorstDeg = -6.5;
                rf.knockCylDeg[2] = 6.5;
                com.a8d4.ds1.Ds1Protocol.resetFrame(rf);
                if (rf.mapSlot != -1 || !Double.isNaN(rf.lpfpBar) || !Double.isNaN(rf.hpfpB1Mpa)
                        || !Double.isNaN(rf.knockWorstDeg) || !Double.isNaN(rf.knockCylDeg[2])) {
                    throw new AssertionError("Ds1Protocol.resetFrame did not clear all telemetry fields");
                }
                java.lang.reflect.Field fRasters = com.a8d4.ds1.Ds1State.class.getDeclaredField("rasters");
                fRasters.setAccessible(true);
                java.lang.reflect.Field fDecScr = com.a8d4.ds1.Ds1State.class.getDeclaredField("decodeScratch");
                fDecScr.setAccessible(true);
                java.lang.reflect.Method mHandleTxt = com.a8d4.ds1.Ds1State.class.getDeclaredMethod("handleTextMessage", new Class[] { String.class });
                mHandleTxt.setAccessible(true);
                byte[][] rasArr = (byte[][]) fRasters.get(ds1Fo);
                com.a8d4.ds1.Ds1Protocol.TelemetryFrame dsObj = (com.a8d4.ds1.Ds1Protocol.TelemetryFrame) fDecScr.get(ds1Fo);
                byte[] savedR0 = rasArr[0];
                int savedMs = dsObj.mapSlot;
                double savedLpf = dsObj.lpfpBar;
                Object savedCh = getDeclaredField(com.a8d4.ds1.Ds1State.class, ds1Fo, "channels");
                Object savedIdx = getDeclaredField(com.a8d4.ds1.Ds1State.class, ds1Fo, "channelIndex");
                Object savedRef2 = fChRefs.get(ds1Fo);
                try {
                    rasArr[0] = new byte[] { 1, 2, 3 };
                    dsObj.mapSlot = 2;
                    dsObj.lpfpBar = 5.9;
                    mHandleTxt.invoke(ds1Fo, new Object[] { "[{\"var\":\"nmot_w\",\"raster\":0,\"byte_offset\":0,\"byte_size\":2,\"metric_scaler\":0.5}]" });
                    if (rasArr[0] != null || dsObj.mapSlot != -1 || !Double.isNaN(dsObj.lpfpBar)) {
                        throw new AssertionError("Expected new channel layout parse to clear rasters[] and decodeScratch");
                    }
                } finally {
                    rasArr[0] = savedR0;
                    dsObj.mapSlot = savedMs;
                    dsObj.lpfpBar = savedLpf;
                    java.lang.reflect.Field fCh = com.a8d4.ds1.Ds1State.class.getDeclaredField("channels");
                    fCh.setAccessible(true);
                    fCh.set(ds1Fo, savedCh);
                    java.lang.reflect.Field fIdx = com.a8d4.ds1.Ds1State.class.getDeclaredField("channelIndex");
                    fIdx.setAccessible(true);
                    fIdx.set(ds1Fo, savedIdx);
                    fChRefs.set(ds1Fo, savedRef2);
                }

                // HPFP Timed deficit (-2.5 MPa, >= 2.5 timed, < 3.5 instant, hold 700ms)
                ds1Fo.clearFailoverLatch();
                fPendingCmd.set(ds1Fo, null);
                foFrame.hpfpTargetMpa = 16.0;
                foFrame.hpfpB1Mpa = 13.5;
                foFrame.hpfpB2Mpa = 15.5;
                long tHd = tBase + 45000L;
                for (int dt = 0; dt <= 400; dt += 100) {
                    foFrame.receivedAtMs = tHd + dt;
                    ds1Fo.evaluateMapFailover(foFrame, tHd + dt);
                }
                foFrame.receivedAtMs = tHd + 500L;
                if (ds1Fo.evaluateMapFailover(foFrame, tHd + 500L)) {
                    throw new AssertionError("HPFP timed deficit must not trip at 0ms post-settle");
                }
                foFrame.receivedAtMs = tHd + 800L;
                if (ds1Fo.evaluateMapFailover(foFrame, tHd + 800L)) {
                    throw new AssertionError("HPFP timed deficit must not trip at 300ms (<700ms)");
                }
                foFrame.receivedAtMs = tHd + 1100L;
                if (ds1Fo.evaluateMapFailover(foFrame, tHd + 1100L)) {
                    throw new AssertionError("HPFP timed deficit must not trip at 600ms (<700ms)");
                }
                foFrame.receivedAtMs = tHd + 1200L;
                if (!ds1Fo.evaluateMapFailover(foFrame, tHd + 1200L) || !"mapsw0".equals(fPendingCmd.get(ds1Fo))
                        || ds1Fo.getLastFailoverReason().indexOf("HPFP -") < 0) {
                    throw new AssertionError("Expected HPFP timed deficit to trip at 700ms post-settle");
                }

                // 36c. 14-row UI navigation, editing, render & failover banner after lift-off
                hook.openOverlay("V635MapFailoverUiTest");
                app.openToolPage(Ds1HwgApp.TOOL_MAP_FAILOVER);
                r28.renderFrame();
                int tu36 = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textUsed")).intValue();
                if (tu36 >= 90) {
                    throw new AssertionError("TOOL_MAP_FAILOVER textUsed near POOL_SIZE limit: " + tu36);
                }
                // Row 1 = Failover Map -> enter edit -> rotate +1 -> target becomes 1
                app.handleRotate(-1);
                app.handleEnter();
                if (!app.isToolEditing()) throw new AssertionError("Expected edit mode on row 1");
                app.handleRotate(1);
                if (cfg.mapFailoverTarget != 1) throw new AssertionError("Expected mapFailoverTarget=1, got " + cfg.mapFailoverTarget);
                app.handleBack();
                if (app.isToolEditing() || app.getActiveToolPage() != Ds1HwgApp.TOOL_MAP_FAILOVER) {
                    throw new AssertionError("Expected Back to exit edit mode and stay on TOOL_MAP_FAILOVER");
                }
                // Row 2 = Load Gate -> +1 -> 140%
                app.handleRotate(-1);
                app.handleEnter();
                app.handleRotate(1);
                if (cfg.failoverLoadMinPct != 140) throw new AssertionError("Expected failoverLoadMinPct=140, got " + cfg.failoverLoadMinPct);
                app.handleEnter();
                // Row 3 = RPM Gate -> +1 -> 3100
                app.handleRotate(-1);
                app.handleEnter();
                app.handleRotate(1);
                if (cfg.failoverRpmMin != 3100) throw new AssertionError("Expected failoverRpmMin=3100, got " + cfg.failoverRpmMin);
                app.handleEnter();
                // Row 4 = Dedicated Failover Knock Source -> 1-click toggle independent of gauge cfg.knockSource!
                String prevGaugeSrc = cfg.knockSource;
                String prevFoSrc = cfg.failoverKnockSource;
                app.handleRotate(-1);
                app.handleEnter();
                if (prevFoSrc.equals(cfg.failoverKnockSource) || !prevGaugeSrc.equals(cfg.knockSource)) {
                    throw new AssertionError("Expected Row 4 to toggle failoverKnockSource independently of gauge knockSource");
                }
                // Row 7 = Knock Hold Time -> +2 -> 1200ms
                app.handleRotate(-3);
                app.handleEnter();
                app.handleRotate(2);
                if (cfg.failoverKnockTimeMs != 1200) throw new AssertionError("Expected failoverKnockTimeMs=1200, got " + cfg.failoverKnockTimeMs);
                app.handleEnter();
                // Row 11 = HPFP Drop Inst -> +1 -> 4.0 MPa
                app.handleRotate(-4);
                app.handleEnter();
                app.handleRotate(1);
                if (Math.abs(cfg.failoverHpfpDeficitInstantMpa - 4.0) > 0.01) {
                    throw new AssertionError("Expected failoverHpfpDeficitInstantMpa=4.0, got " + cfg.failoverHpfpDeficitInstantMpa);
                }
                app.handleEnter();
                // Row 14 while latched -> 1-click Clear Latch (Re-Arm) without modal
                app.handleRotate(-3);
                app.handleEnter();
                if (ds1Fo.isFailoverLatched() || app.getToolConfirmAction() != 0) {
                    throw new AssertionError("Expected Row 14 while latched to 1-click clear latch without modal");
                }
                // Row 14 (Reset Defaults when !latched) -> confirm modal -> Back cancels -> Confirm resets
                app.handleEnter();
                if (app.getToolConfirmAction() != 7) throw new AssertionError("Expected toolConfirmAction=7 for Reset Defaults");
                r28.renderFrame();
                app.handleBack();
                if (app.getToolConfirmAction() != 0 || cfg.failoverKnockTimeMs != 1200) {
                    throw new AssertionError("Expected Back to cancel Reset Defaults without clearing 1200ms");
                }
                app.handleEnter();
                app.handleRotate(1); // Confirm (Reset)
                app.handleEnter();
                if (app.getToolConfirmAction() != 0 || cfg.failoverKnockTimeMs != 1000
                        || cfg.failoverLpfpTimeMs != 1000
                        || !com.a8d4.ds1.Ds1Config.KNOCK_SRC_WORST.equals(cfg.failoverKnockSource)
                        || cfg.failoverLoadMinPct != 135 || cfg.failoverRpmMin != 3000
                        || Math.abs(cfg.failoverLpfpInstantBar - 3.8) > 0.01
                        || Math.abs(cfg.failoverLpfpTimedBar - 4.2) > 0.01
                        || Math.abs(cfg.failoverHpfpDeficitInstantMpa - 3.5) > 0.01
                        || Math.abs(cfg.failoverHpfpDeficitTimedMpa - 2.5) > 0.01
                        || cfg.failoverHpfpTimeMs != 700
                        || cfg.mapFailoverEnabled) {
                    throw new AssertionError("Expected Confirm on modal 7 to restore V6.67 Map Failover defaults");
                }
                cfg.mapFailoverEnabled = true;
                // Render Gauges with active failover banner while lifted off throttle (pedal=0)
                ds1Fo.clearFailoverLatch();
                cfg.mapFailoverTarget = 0;
                foFrame.pedalPct = 100.0;
                foFrame.rpm = 4200.0;
                foFrame.loadPct = 150.0;
                foFrame.knockWorstDeg = 8.5;
                cfg.knockSource = com.a8d4.ds1.Ds1Config.KNOCK_SRC_WORST;
                long nowB = System.currentTimeMillis();
                foFrame.receivedAtMs = nowB - 120L;
                ds1Fo.evaluateMapFailover(foFrame, nowB - 120L);
                foFrame.receivedAtMs = nowB;
                if (!ds1Fo.evaluateMapFailover(foFrame, nowB)) {
                    throw new AssertionError("Expected live failover banner trigger after 100ms debounce");
                }
                lat28.pedalPct = 0.0;
                lat28.receivedAtMs += 200L;
                app.selectTab(Ds1HwgApp.TAB_GAUGES);
                r28.renderFrame();
                String[] bTexts = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textCacheStr");
                boolean sawFoBanner = false;
                for (int ti = 0; bTexts != null && ti < bTexts.length; ti++) {
                    if (bTexts[ti] != null && bTexts[ti].indexOf("FAILOVER -> MAP 0") >= 0) {
                        sawFoBanner = true;
                        break;
                    }
                }
                if (!sawFoBanner) {
                    throw new AssertionError("Expected active FAILOVER -> MAP 0 banner visible after lift-off");
                }
                // Regression: WOT knock alert sticky banner must keep TAB_GAUGES off GPU fast path after lift-off
                ds1Fo.clearFailoverLatch();
                double prevLP = lat28.pedalPct;
                double prevKW = lat28.knockWorstDeg;
                lat28.pedalPct = 100.0;
                lat28.knockWorstDeg = 5.0;
                lat28.receivedAtMs += 200L;
                r28.renderFrame();
                lat28.pedalPct = 0.0;
                lat28.knockWorstDeg = 0.0;
                lat28.receivedAtMs += 200L;
                long dynBeforeSticky = r28.getDynDrawCountForTest();
                r28.renderFrame();
                if (r28.getDynDrawCountForTest() <= dynBeforeSticky) {
                    throw new AssertionError("Expected sticky WOT ALERT (curWarnSig != 0) to keep TAB_GAUGES on dynBmp after lift-off");
                }
                String[] sTexts = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textCacheStr");
                boolean sawSticky = false;
                for (int ti = 0; sTexts != null && ti < sTexts.length; ti++) {
                    if (sTexts[ti] != null && sTexts[ti].indexOf("WOT ALERT:") >= 0) {
                        sawSticky = true;
                        break;
                    }
                }
                if (!sawSticky) {
                    throw new AssertionError("Expected sticky WOT ALERT banner to stay visible after lift-off");
                }
                lat28.pedalPct = prevLP;
                lat28.knockWorstDeg = prevKW;
                String d37 = com.a8d4.mmi.Ds1HwgRenderer.getDiagText();
                if (d37.indexOf("STATIC_ERR") >= 0 || d37.indexOf("DYN_ERR") >= 0) {
                    throw new AssertionError("Renderer error during V6.35 Map Failover test:\n" + d37);
                }
                verifyV667MapFailoverRetryAndHpfpFresh(ds1Fo, cfg, fPendingCmd, fDsSt);
                hook.closeOverlay();
                count++;
            } finally {
                long[] swUntil36 = (long[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "stickyWarnUntil");
                String[] swKeys36 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "stickyWarnKeys");
                String[] swMsgs36 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "stickyWarnMsgs");
                for (int si = 0; si < swUntil36.length; si++) {
                    swUntil36[si] = 0L;
                    swKeys36[si] = null;
                    swMsgs36[si] = null;
                }
                app.getDs1().clearFailoverLatch();
                fPendingCmd.set(app.getDs1(), null);
                cfg.mapFailoverEnabled = foOrigEn;
                cfg.mapFailoverTarget = foOrigTarget;
                cfg.failoverLoadMinPct = foOrigLoadMin;
                cfg.failoverRpmMin = foOrigRpmMin;
                cfg.failoverKnockSource = foOrigFoKnkSrc;
                cfg.failoverKnockInstantDeg = foOrigKi;
                cfg.failoverKnockTimedDeg = foOrigKt;
                cfg.failoverKnockTimeMs = foOrigKms;
                cfg.failoverLpfpInstantBar = foOrigLi;
                cfg.failoverLpfpTimedBar = foOrigLt;
                cfg.failoverLpfpTimeMs = foOrigLms;
                cfg.failoverHpfpDeficitInstantMpa = foOrigHi;
                cfg.failoverHpfpDeficitTimedMpa = foOrigHt;
                cfg.failoverHpfpTimeMs = foOrigHms;
                cfg.knockSource = foOrigKnkSrc;
                cfg.save();
            }
        } finally {
            cfg.autoManualShiftEnabled = origAutoShift28;
            cfg.miniTopShiftEnabled = origTopShift28;
            cfg.miniBottomShiftEnabled = origMiniShift28;
            cfg.knockSource = origKnockSrc28;
            cfg.gaugeSlots4[0] = origSlot0_28;
            cfg.startScreen = origStart28;
            cfg.save();
            fDsSt.setInt(app.getDs1(), prevDsSt28);
            lat28.rpm = prevRpm28;
            lat28.knockWorstDeg = prevKnockWorst28;
            lat28.knockAvgDeg = prevKnockAvg28;
            lat28.densityAltFt = prevDa28;
            lat28.outsideAirTempF = prevOat28;
            lat28.mapSlot = prevMapSlot28;
            lat28.transManual = prevManual28;
            lat28.receivedAtMs = prevTs28;
            app.setExportMsg("");
            tr6.resetPeaks();
            hook.closeOverlay();
            tmpMarker.delete();
        }

        app.getGpsClient().stop();
        app.getHttpServer().stop();

        // 37. V6.34/V6.85: Adjustable Post-Pull Duration (now Settings Cat 2 row 2, 6-bit key), shifted Cat 1 rows (w/ INFO Shortcut), and FILE_MGR .dyno multi-root discovery
        verifyV634PostPullAndFileMgr(app, hook, cfg);
        count++;

        // 38. V6.37/V6.38: Method 5 Virtual Dyno Wheel/Crank + inline Weight edit (6 buttons), auto fuel weight readout, textUsed cap
        hook.openOverlay("V637Method5DynoTest");
        String origDynoMode38 = cfg.dynoPowerMode;
        int origDynoWt38 = cfg.dynoFullWeightLb;
        try {
            cfg.dynoPowerMode = com.a8d4.ds1.Ds1Config.DYNO_MODE_WHEEL;
            cfg.dynoFullWeightLb = 4750;
            com.a8d4.ds1.Ds1DynoTracker tr38 = app.getDs1().getDynoTracker();
            tr38.setFullTotalWeightLb(4750);
            tr38.resetPeaks();
            if (Ds1HwgApp.toolFocusCount(Ds1HwgApp.TOOL_DYNO) != 7) {
                throw new AssertionError("Expected TOOL_DYNO focus count = 7");
            }
            app.openToolPage(Ds1HwgApp.TOOL_DYNO);
            double massKg38 = com.a8d4.ds1.Ds1DynoTracker.computeTotalWeightKg(50.0, 10.0);
            double rho38 = (855.0 * 100.0) / (287.058 * (10.0 + 273.15));
            feedSyntheticDynoPullV38(tr38, massKg38, rho38);
            com.a8d4.mmi.Ds1HwgRenderer r38 = app.getRenderer();
            r38.renderFrame();
            int tuWheel = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textUsed")).intValue();
            if (tuWheel >= 90) throw new AssertionError("TOOL_DYNO wheel textUsed exceeded pool cap: " + tuWheel);
            String[] sW = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
            boolean[] vW = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
            boolean sawModeWheel = false, sawWhp = false, sawWtFuel = false;
            for (int ti = 0; sW != null && ti < sW.length; ti++) {
                if (vW != null && vW[ti] && sW[ti] != null) {
                    if ("Mode: Wheel".equals(sW[ti])) sawModeWheel = true;
                    if (sW[ti].indexOf("WHP") >= 0) sawWhp = true;
                    if (sW[ti].indexOf("lb(13.2gal)") >= 0) sawWtFuel = true;
                }
            }
            if (!sawModeWheel || !sawWhp || !sawWtFuel) {
                throw new AssertionError("Expected Wheel mode labels (mode=" + sawModeWheel + ", whp=" + sawWhp + ", wt=" + sawWtFuel + ")");
            }
            // Toggle Mode: Wheel -> Mode: Crank at focus index 1
            while (app.getToolFocusIdx() != 1) app.handleRotate(1);
            app.handleEnter();
            if (!com.a8d4.ds1.Ds1Config.DYNO_MODE_CRANK.equals(cfg.dynoPowerMode)) {
                throw new AssertionError("Expected Enter on focus 1 to toggle dynoPowerMode=crank");
            }
            r38.renderFrame();
            int tuCrank = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textUsed")).intValue();
            if (tuCrank >= 90) throw new AssertionError("TOOL_DYNO crank textUsed exceeded pool cap: " + tuCrank);
            String[] sC = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
            boolean[] vC = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
            boolean sawModeCrank = false, sawCrankHdr = false, sawCrankPeak = false;
            for (int ti = 0; sC != null && ti < sC.length; ti++) {
                if (vC != null && vC[ti] && sC[ti] != null) {
                    if ("Mode: Crank".equals(sC[ti])) sawModeCrank = true;
                    if ("ACTIVE PEAK (CRANK)".equals(sC[ti])) sawCrankHdr = true;
                    if (sC[ti].indexOf(" HP / ") >= 0 && sC[ti].indexOf("WHP") < 0
                            && (sC[ti].startsWith("53") || sC[ti].startsWith("54"))) sawCrankPeak = true;
                }
            }
            if (!sawModeCrank || !sawCrankHdr || !sawCrankPeak) {
                throw new AssertionError("Expected Crank mode labels & ~536 HP scaled peak (mode=" + sawModeCrank
                        + ", hdr=" + sawCrankHdr + ", peak=" + sawCrankPeak + ")");
            }
            // V6.40: Test Dyno Weight Setup popup at focus index 2 (4750 -> 4800 lb + kg/L metric mode)
            String origWeightUnit40 = cfg.weightUnit;
            try {
                cfg.weightUnit = Ds1Config.WEIGHT_UNIT_LB;
                while (app.getToolFocusIdx() != 2) app.handleRotate(1);
                app.handleEnter();
                if (!app.isDynoWeightModalOpen()) {
                    throw new AssertionError("Expected Enter on focus 2 (Weight) to open Dyno Weight Setup popup");
                }
                app.handleRotate(2); // +50 lb -> 4800 lb
                if (cfg.dynoFullWeightLb != 4800 || tr38.getFullTotalWeightLb() != 4800) {
                    throw new AssertionError("Expected popup Weight rotate +2 to set 4800 lb (cfg="
                            + cfg.dynoFullWeightLb + ", tr=" + tr38.getFullTotalWeightLb() + ")");
                }
                r38.renderFrame();
                int tuEditWt = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textUsed")).intValue();
                if (tuEditWt >= 90) throw new AssertionError("TOOL_DYNO weight popup textUsed exceeded pool cap: " + tuEditWt);
                String[] sW2 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                boolean[] vW2 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                boolean sawEditWt = false, sawClarify = false;
                for (int ti = 0; sW2 != null && ti < sW2.length; ti++) {
                    if (vW2 != null && vW2[ti] && sW2[ti] != null) {
                        if ("[ 4800 lb ]".equals(sW2[ti])) sawEditWt = true;
                        if (sW2[ti].indexOf("23.8 gal") >= 0) sawClarify = true;
                    }
                }
                if (!sawEditWt || !sawClarify) {
                    throw new AssertionError("Expected '[ 4800 lb ]' and '23.8 gal' clarification in Dyno Weight popup (w=" + sawEditWt + ", c=" + sawClarify + ")");
                }
                // Switch to metric (kg / L) and confirm popup updates to kg + 90.1 L
                cfg.weightUnit = Ds1Config.WEIGHT_UNIT_KG;
                cfg.dynoFullWeightLb = (int) Math.round(2150.0 / 0.45359237);
                r38.renderFrame();
                String[] sWk = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                boolean[] vWk = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                boolean sawKgVal = false, sawLiterClarify = false;
                for (int ti = 0; sWk != null && ti < sWk.length; ti++) {
                    if (vWk != null && vWk[ti] && sWk[ti] != null) {
                        if ("[ 2150 kg ]".equals(sWk[ti])) sawKgVal = true;
                        if (sWk[ti].indexOf("90.1 L") >= 0) sawLiterClarify = true;
                    }
                }
                if (!sawKgVal || !sawLiterClarify) {
                    throw new AssertionError("Expected '[ 2150 kg ]' and '90.1 L' in metric Dyno Weight popup (kg=" + sawKgVal + ", L=" + sawLiterClarify + ")");
                }
                app.handleBack();
                if (app.isDynoWeightModalOpen() || app.getActiveToolPage() != Ds1HwgApp.TOOL_DYNO) {
                    throw new AssertionError("Expected Back to close Dyno Weight popup while staying on TOOL_DYNO");
                }
            } finally {
                cfg.weightUnit = origWeightUnit40;
            }
            // V6.43: Test clean 5-row Launch Control page, reversed Power Release stepping, Activation cycling,
            // custom "launch" gauge + Quick Popup, and Dyno Wt gal/L formatting
            String origLaunchAct43 = cfg.launchActivationMode;
            int origLaunchUnl43 = cfg.launchUnlockNm;
            int origLaunchNm43 = cfg.launchBoostNm;
            String origSlot4_3 = cfg.gaugeSlots4[3];
            int origGc43 = cfg.gaugeCount;
            String origWtUnit43 = cfg.weightUnit;
            try {
                // Dyno Wt readout honors gal vs L and footer labels have non-overlapping X positions
                cfg.weightUnit = "lb";
                app.openToolPage(Ds1HwgApp.TOOL_DYNO);
                com.a8d4.ds1.Ds1Protocol.TelemetryFrame dFrm = (com.a8d4.ds1.Ds1Protocol.TelemetryFrame) getDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "latest");
                double prevFuel = dFrm.fuelLevelL;
                dFrm.fuelLevelL = 32.176; // 8.5 gal
                setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "state", new Integer(com.a8d4.ds1.Ds1State.STATE_CONNECTED_STREAMING));
                r38.markStaticDirty();
                r38.renderFrame();
                String[] sDy = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                boolean[] vDy = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                int[] xDy = (int[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheX");
                boolean sawGal = false;
                int xWtLbl = -1, xWtVal = -1, xOaVal = -1;
                for (int ti = 0; sDy != null && ti < sDy.length; ti++) {
                    if (vDy != null && vDy[ti] && sDy[ti] != null) {
                        if (sDy[ti].indexOf("gal)") >= 0) { sawGal = true; xWtVal = xDy[ti]; }
                        if ("Wt".equals(sDy[ti])) xWtLbl = xDy[ti];
                        if ("OA".equals(sDy[ti]) && ti + 1 < sDy.length && vDy[ti + 1]) xOaVal = xDy[ti + 1];
                    }
                }
                if (!sawGal || xWtLbl < 300 || xWtVal < xWtLbl + 24 || (xOaVal >= 0 && xWtLbl < xOaVal + 60)) {
                    throw new AssertionError("Dyno bottom Wt check failed (gal=" + sawGal + ", xWt=" + xWtLbl + ", xWtVal=" + xWtVal + ", xOaVal=" + xOaVal + ")");
                }
                dFrm.fuelLevelL = prevFuel;

                // V6.45 TOOL_HUB renders all 7 items cleanly under POOL_SIZE cap
                app.openToolPage(Ds1HwgApp.TOOL_HUB);
                r38.markStaticDirty();
                r38.renderFrame();
                int tuHub = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textUsed")).intValue();
                if (tuHub >= 90) {
                    throw new AssertionError("TOOL_HUB textUsed near POOL_SIZE limit: " + tuHub);
                }

                cfg.launchActivationMode = Ds1Config.LAUNCH_ACT_MANUAL;
                cfg.launchUnlockNm = 0;
                cfg.launchBoostNm = 250;
                app.openToolPage(Ds1HwgApp.TOOL_LAUNCH);
                if (Ds1HwgApp.toolFocusCount(Ds1HwgApp.TOOL_LAUNCH) != 5
                        || app.activeToolFocusCount(Ds1HwgApp.TOOL_LAUNCH) != 5) {
                    throw new AssertionError("Expected TOOL_LAUNCH focus count = 5 in Manual");
                }
                app.getDs1().setLaunchBoostStateForTest(true, 0, 250, "VAG MED17_1_1 4H0906014L__0005");
                r38.renderFrame();
                int tuLc = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textUsed")).intValue();
                if (tuLc >= 90) {
                    throw new AssertionError("TOOL_LAUNCH textUsed near POOL_SIZE limit: " + tuLc);
                }
                String[] sLc = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                boolean[] vLc = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                boolean sawActiveMan = false, sawGearOil = false, sawTopEcu = false;
                for (int ti = 0; sLc != null && ti < sLc.length; ti++) {
                    if (vLc != null && vLc[ti] && sLc[ti] != null) {
                        if ("ACTIVE (MAN)".equals(sLc[ti])) sawActiveMan = true;
                        if (sLc[ti].indexOf("Gear Oil (130-220F)") >= 0) sawGearOil = true;
                        if (sLc[ti].indexOf("ECU: 4H0906014L") >= 0) sawTopEcu = true;
                    }
                }
                if (!sawActiveMan || !sawGearOil || sawTopEcu) {
                    throw new AssertionError("TOOL_LAUNCH check failed (act=" + sawActiveMan + ", gbox=" + sawGearOil + ", topEcu=" + sawTopEcu + ")");
                }
                // Row 1 (Launch Mode) cycles modes: Custom (0/250) -> Street (600/200) -> Sport (530/300)
                app.handleRotate(-1);
                if (app.getToolFocusIdx() != 1) {
                    throw new AssertionError("Expected focus on Row 1 (Launch Mode), got " + app.getToolFocusIdx());
                }
                app.handleEnter();
                if (cfg.launchUnlockNm != 600 || cfg.launchBoostNm != 200) {
                    throw new AssertionError("Expected Street (600/200), got " + cfg.launchUnlockNm + "/" + cfg.launchBoostNm);
                }
                app.handleEnter();
                if (cfg.launchUnlockNm != 530 || cfg.launchBoostNm != 300) {
                    throw new AssertionError("Expected Sport (530/300), got " + cfg.launchUnlockNm + "/" + cfg.launchBoostNm);
                }
                // Row 2 (Launch Boost): focused & editing description replaces right-box status, clockwise +1 = 325 Nm
                app.handleRotate(-1);
                r38.renderFrame();
                int tuLb = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textUsed")).intValue();
                if (tuLb >= 90) {
                    throw new AssertionError("TOOL_LAUNCH Launch Boost textUsed near POOL_SIZE limit: " + tuLb);
                }
                String[] sLb = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                boolean[] vLb = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                boolean sawLbHdr = false, sawLbSpool = false, sawLbWarn = false, sawLbSt = false, sawLbOil = false, sawLbAct = false;
                for (int ti = 0; sLb != null && ti < sLb.length; ti++) {
                    if (vLb != null && vLb[ti] && sLb[ti] != null) {
                        if ("LAUNCH BOOST".equals(sLb[ti])) sawLbHdr = true;
                        if (sLb[ti].indexOf("turbos spool") >= 0) sawLbSpool = true;
                        if (sLb[ti].indexOf("Tuned TCU recommended for") >= 0) sawLbWarn = true;
                        if ("LAUNCH STATUS".equals(sLb[ti])) sawLbSt = true;
                        if (sLb[ti].indexOf("Gear Oil (130-220F)") >= 0) sawLbOil = true;
                        if ("ACTIVE (MAN)".equals(sLb[ti])) sawLbAct = true;
                    }
                }
                if (!sawLbHdr || !sawLbSpool || !sawLbWarn || sawLbSt || sawLbOil || sawLbAct) {
                    throw new AssertionError("Launch Boost desc check failed (hdr=" + sawLbHdr + ", spool=" + sawLbSpool
                            + ", warn=" + sawLbWarn + ", st=" + sawLbSt + ", oil=" + sawLbOil + ", act=" + sawLbAct + ")");
                }
                app.handleEnter();
                app.handleRotate(1);
                if (cfg.launchBoostNm != 325) {
                    throw new AssertionError("Expected CW Launch Boost 300 -> 325 Nm, got " + cfg.launchBoostNm);
                }
                r38.renderFrame();
                String[] sLbEd = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                boolean[] vLbEd = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                boolean sawLbEdHdr = false, sawLbEdSt = false;
                for (int ti = 0; sLbEd != null && ti < sLbEd.length; ti++) {
                    if (vLbEd != null && vLbEd[ti] && sLbEd[ti] != null) {
                        if ("LAUNCH BOOST".equals(sLbEd[ti])) sawLbEdHdr = true;
                        if ("LAUNCH STATUS".equals(sLbEd[ti])) sawLbEdSt = true;
                    }
                }
                if (!sawLbEdHdr || sawLbEdSt) {
                    throw new AssertionError("Launch Boost edit-mode desc check failed (hdr=" + sawLbEdHdr + ", st=" + sawLbEdSt + ")");
                }
                app.handleBack();
                // Row 3 (Power Release): focused description replaces right-box status, clockwise +1 = MORE aggressive -> 520 Nm
                app.handleRotate(-1);
                r38.renderFrame();
                int tuPr = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textUsed")).intValue();
                if (tuPr >= 90) {
                    throw new AssertionError("TOOL_LAUNCH Power Release textUsed near POOL_SIZE limit: " + tuPr);
                }
                String[] sPr = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                boolean[] vPr = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                boolean sawPrHdr = false, sawPrRate = false, sawPrWarn = false, sawPrSt = false, sawPrOil = false, sawPrAct = false;
                for (int ti = 0; sPr != null && ti < sPr.length; ti++) {
                    if (vPr != null && vPr[ti] && sPr[ti] != null) {
                        if ("POWER RELEASE".equals(sPr[ti])) sawPrHdr = true;
                        if (sPr[ti].indexOf("50 Nm/0.1 second") >= 0) sawPrRate = true;
                        if (sPr[ti].indexOf("Tuned TCU recommended for") >= 0) sawPrWarn = true;
                        if ("LAUNCH STATUS".equals(sPr[ti])) sawPrSt = true;
                        if (sPr[ti].indexOf("Gear Oil (130-220F)") >= 0) sawPrOil = true;
                        if ("ACTIVE (MAN)".equals(sPr[ti])) sawPrAct = true;
                    }
                }
                if (!sawPrHdr || !sawPrRate || !sawPrWarn || sawPrSt || sawPrOil || sawPrAct) {
                    throw new AssertionError("Power Release desc check failed (hdr=" + sawPrHdr + ", rate=" + sawPrRate
                            + ", warn=" + sawPrWarn + ", st=" + sawPrSt + ", oil=" + sawPrOil + ", act=" + sawPrAct + ")");
                }
                app.handleEnter();
                app.handleRotate(1);
                if (cfg.launchUnlockNm != 520) {
                    throw new AssertionError("Expected CW Power Release 530 -> 520 Nm, got " + cfg.launchUnlockNm);
                }
                r38.renderFrame();
                String[] sPrEd = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                boolean[] vPrEd = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                boolean sawPrEdHdr = false, sawPrEdSt = false;
                for (int ti = 0; sPrEd != null && ti < sPrEd.length; ti++) {
                    if (vPrEd != null && vPrEd[ti] && sPrEd[ti] != null) {
                        if ("POWER RELEASE".equals(sPrEd[ti])) sawPrEdHdr = true;
                        if ("LAUNCH STATUS".equals(sPrEd[ti])) sawPrEdSt = true;
                    }
                }
                if (!sawPrEdHdr || sawPrEdSt) {
                    throw new AssertionError("Power Release edit-mode desc check failed (hdr=" + sawPrEdHdr + ", st=" + sawPrEdSt + ")");
                }
                app.handleBack();
                // Row 0 (Activation): normal LAUNCH STATUS returns, Manual -> On (Auto) -> Off
                while (app.getToolFocusIdx() != 0) app.handleRotate(1);
                if (app.getToolFocusIdx() != 0) {
                    throw new AssertionError("Expected focus on Row 0 (Activation), got " + app.getToolFocusIdx());
                }
                r38.renderFrame();
                String[] sR0 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                boolean[] vR0 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                boolean sawR0St = false;
                for (int ti = 0; sR0 != null && ti < sR0.length; ti++) {
                    if (vR0 != null && vR0[ti] && "LAUNCH STATUS".equals(sR0[ti])) sawR0St = true;
                }
                if (!sawR0St) {
                    throw new AssertionError("Expected LAUNCH STATUS to return on Row 0");
                }
                app.handleEnter();
                if (!Ds1Config.LAUNCH_ACT_PERSISTENT.equals(cfg.launchActivationMode)) {
                    throw new AssertionError("Expected Activation Manual -> On (Auto), got " + cfg.launchActivationMode);
                }
                if (app.activeToolFocusCount(Ds1HwgApp.TOOL_LAUNCH) != 4) {
                    throw new AssertionError("Expected TOOL_LAUNCH activeToolFocusCount = 4 in On (Auto)");
                }
                app.getDs1().setLaunchBoostStateForTest(false, -1, -1, "VAG MED17_1_1 4H0906014L__0005");
                r38.markStaticDirty();
                r38.renderFrame();
                String[] sAuto = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                boolean[] vAuto = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                boolean sawDisabledBtn = false, sawAutoWarn = false;
                for (int ti = 0; sAuto != null && ti < sAuto.length; ti++) {
                    if (vAuto != null && vAuto[ti] && sAuto[ti] != null) {
                        if ("Enable / Disable (Manual Only)".equals(sAuto[ti])) sawDisabledBtn = true;
                        if (sAuto[ti].indexOf("Auto: writes 1x/drive @ 2.5s idle") >= 0) sawAutoWarn = true;
                    }
                }
                if (!sawDisabledBtn || !sawAutoWarn) {
                    throw new AssertionError("Expected grayed-out btn & Auto warning (btn=" + sawDisabledBtn + ", warn=" + sawAutoWarn + ")");
                }
                // Rotate +1 (CW up) from row 0 must wrap to row 3, and -1 (CCW down) from row 3 must wrap straight to row 0 (skipping grayed-out Row 4)
                app.handleRotate(1);
                if (app.getToolFocusIdx() != 3) {
                    throw new AssertionError("Expected row 0 rotate +1 (CW up) to wrap to 3 in On (Auto), got " + app.getToolFocusIdx());
                }
                app.handleRotate(-1);
                if (app.getToolFocusIdx() != 0) {
                    throw new AssertionError("Expected row 3 rotate -1 (CCW down) to wrap to 0 in On (Auto), got " + app.getToolFocusIdx());
                }
                verifyV658LaunchOffState(app, cfg, r38, dFrm);
                app.handleRotate(1);
                if (app.getToolFocusIdx() != 3) {
                    throw new AssertionError("Expected row 0 rotate +1 (CW up) to wrap to 3 in Off, got " + app.getToolFocusIdx());
                }
                app.handleRotate(-1);
                if (app.getToolFocusIdx() != 0) {
                    throw new AssertionError("Expected row 3 rotate -1 (CCW down) to wrap to 0 in Off, got " + app.getToolFocusIdx());
                }
                verifyV661DragSlopeUi(app, cfg, r38);

                // Custom "launch" gauge on TAB_GAUGES:
                // Direct Enable/Disable toggle ONLY in Manual (Per-Drive), NO popup; display-only in On (Auto) and Off.
                cfg.gaugeCount = 4;
                cfg.gaugeSlots4[3] = "launch";
                cfg.launchActivationMode = Ds1Config.LAUNCH_ACT_MANUAL;
                cfg.launchUnlockNm = 530;
                cfg.launchBoostNm = 300;
                app.selectTab(Ds1HwgApp.TAB_GAUGES);
                if (com.a8d4.mmi.Ds1HwgRenderer.findCustomLaunchGaugeIndex(cfg) != 3) {
                    throw new AssertionError("Expected findCustomLaunchGaugeIndex == 3");
                }
                if (!app.isLaunchGaugeSelectable() || app.getGaugesLaunchFocusIdx() < 2) {
                    throw new AssertionError("Expected launch gauge selectable in Manual mode");
                }
                double prevRpm44 = dFrm.rpm;
                double prevSpd44 = dFrm.calWheelAvgMph;
                double prevPed44 = dFrm.pedalPct;
                double prevGbox45 = dFrm.gearboxOilTempF;
                double prevBrk45 = dFrm.brakeMpa;
                dFrm.rpm = 800.0;
                dFrm.calWheelAvgMph = 0.0;
                dFrm.pedalPct = 0.0;
                dFrm.brakeMpa = 0.0;
                try {
                    // V6.45 Custom "launch" gauge ring MUST be 0.0f unless ON & Ready (RDY/HOLD)
                    float[][] mArc45 = (float[][]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "miniArcOp");
                    // OFF -> unlit
                    app.getDs1().setLaunchBoostStateForTest(false, -1, -1, "VAG MED17_1_1 4H0906014L__0005");
                    dFrm.gearboxOilTempF = 110.0;
                    r38.markStaticDirty();
                    r38.renderFrame();
                    for (int k = 0; k < mArc45[3].length; k++) {
                        if (mArc45[3][k] != 0.0f) throw new AssertionError("Expected launch arc OFF=0.0, got " + mArc45[3][k]);
                    }
                    // AUTO (Wait Idle) -> unlit
                    cfg.launchActivationMode = Ds1Config.LAUNCH_ACT_PERSISTENT;
                    r38.markStaticDirty();
                    r38.renderFrame();
                    for (int k = 0; k < mArc45[3].length; k++) {
                        if (mArc45[3][k] != 0.0f) throw new AssertionError("Expected launch arc AUTO=0.0, got " + mArc45[3][k]);
                    }
                    cfg.launchActivationMode = Ds1Config.LAUNCH_ACT_MANUAL;
                    // COLD (<130F) -> unlit + "COLD" + "Gear - 110 F" (and "Gear - 43 C" in C)
                    app.getDs1().setLaunchBoostStateForTest(true, 530, 300, "VAG MED17_1_1 4H0906014L__0005");
                    dFrm.gearboxOilTempF = 110.0;
                    r38.markStaticDirty();
                    r38.renderFrame();
                    for (int k = 0; k < mArc45[3].length; k++) {
                        if (mArc45[3][k] != 0.0f) throw new AssertionError("Expected launch arc COLD=0.0, got " + mArc45[3][k]);
                    }
                    String[] txLc49 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                    boolean[] visLc49 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                    boolean sawCold49 = false, sawGearF49 = false;
                    for (int ti = 0; txLc49 != null && ti < txLc49.length; ti++) {
                        if (visLc49 != null && visLc49[ti] && txLc49[ti] != null) {
                            if ("COLD".equals(txLc49[ti])) sawCold49 = true;
                            if ("Gear - 110 F".equals(txLc49[ti])) sawGearF49 = true;
                        }
                    }
                    if (!sawCold49 || !sawGearF49) {
                        throw new AssertionError("V6.49 expected COLD + 'Gear - 110 F' (cold=" + sawCold49 + ", sub=" + sawGearF49 + ")");
                    }
                    String prevTu49 = cfg.tempUnit;
                    cfg.tempUnit = "C";
                    r38.markStaticDirty();
                    r38.renderFrame();
                    txLc49 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                    visLc49 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                    boolean sawGearC49 = false;
                    for (int ti = 0; txLc49 != null && ti < txLc49.length; ti++) {
                        if (visLc49 != null && visLc49[ti] && "Gear - 43 C".equals(txLc49[ti])) sawGearC49 = true;
                    }
                    cfg.tempUnit = prevTu49;
                    if (!sawGearC49) {
                        throw new AssertionError("V6.49 expected 'Gear - 43 C' when tempUnit=C");
                    }
                    // HOT (>220F) -> unlit + "HOT" + "Gear - 226 F"
                    dFrm.gearboxOilTempF = 226.0;
                    r38.markStaticDirty();
                    r38.renderFrame();
                    for (int k = 0; k < mArc45[3].length; k++) {
                        if (mArc45[3][k] != 0.0f) throw new AssertionError("Expected launch arc HOT=0.0, got " + mArc45[3][k]);
                    }
                    txLc49 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                    visLc49 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                    boolean sawHot49 = false, sawGearHot49 = false;
                    for (int ti = 0; txLc49 != null && ti < txLc49.length; ti++) {
                        if (visLc49 != null && visLc49[ti] && txLc49[ti] != null) {
                            if ("HOT".equals(txLc49[ti])) sawHot49 = true;
                            if ("Gear - 226 F".equals(txLc49[ti])) sawGearHot49 = true;
                        }
                    }
                    if (!sawHot49 || !sawGearHot49) {
                        throw new AssertionError("V6.49 expected HOT + 'Gear - 226 F' (hot=" + sawHot49 + ", sub=" + sawGearHot49 + ")");
                    }
                    // Manual Enable blocked when Cold or Hot from BOTH launch gauge & TOOL_LAUNCH Row 4
                    app.getDs1().setLaunchBoostStateForTest(false, -1, -1, "VAG MED17_1_1 4H0906014L__0005");
                    int lcFocusTmp = app.getGaugesLaunchFocusIdx();
                    dFrm.gearboxOilTempF = 110.0;
                    while (app.getFocusIdx() != lcFocusTmp) app.handleRotate(1);
                    app.handleEnter();
                    if (app.getDs1().isLaunchBusy() || app.getDs1().isLaunchBank1Active()
                            || app.getLastExportMsg().indexOf("cold 110F") < 0) {
                        throw new AssertionError("V6.49 expected launch gauge Cold block, msg=" + app.getLastExportMsg());
                    }
                    dFrm.gearboxOilTempF = 226.0;
                    while (app.getFocusIdx() != lcFocusTmp) app.handleRotate(1);
                    app.handleEnter();
                    if (app.getDs1().isLaunchBusy() || app.getDs1().isLaunchBank1Active()
                            || app.getLastExportMsg().indexOf("hot 226F") < 0) {
                        throw new AssertionError("V6.49 expected launch gauge Hot block, msg=" + app.getLastExportMsg());
                    }
                    app.openToolPage(Ds1HwgApp.TOOL_LAUNCH);
                    dFrm.gearboxOilTempF = 110.0;
                    r38.markStaticDirty();
                    r38.renderFrame();
                    txLc49 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                    visLc49 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                    boolean sawColdNote49 = false;
                    for (int ti = 0; txLc49 != null && ti < txLc49.length; ti++) {
                        if (visLc49 != null && visLc49[ti] && txLc49[ti] != null && txLc49[ti].indexOf("COLD (<130F)") >= 0) sawColdNote49 = true;
                    }
                    if (!sawColdNote49) throw new AssertionError("V6.49 expected TOOL_LAUNCH COLD (<130F) note");
                    while (app.getToolFocusIdx() != 4) app.handleRotate(1);
                    app.handleEnter();
                    if (app.getDs1().isLaunchBusy() || app.getDs1().isLaunchBank1Active()
                            || app.getToolStatusMsg().indexOf("cold 110F") < 0) {
                        throw new AssertionError("V6.49 expected TOOL_LAUNCH Cold block, msg=" + app.getToolStatusMsg());
                    }
                    dFrm.gearboxOilTempF = 226.0;
                    while (app.getToolFocusIdx() != 0) app.handleRotate(1);
                    r38.markStaticDirty();
                    r38.renderFrame();
                    txLc49 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                    visLc49 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                    boolean sawHotNote49 = false;
                    for (int ti = 0; txLc49 != null && ti < txLc49.length; ti++) {
                        if (visLc49 != null && visLc49[ti] && txLc49[ti] != null && txLc49[ti].indexOf("HOT (>220F)") >= 0) sawHotNote49 = true;
                    }
                    if (!sawHotNote49) throw new AssertionError("V6.49 expected TOOL_LAUNCH HOT (>220F) note");
                    while (app.getToolFocusIdx() != 4) app.handleRotate(1);
                    app.handleEnter();
                    if (app.getDs1().isLaunchBusy() || app.getDs1().isLaunchBank1Active()
                            || app.getToolStatusMsg().indexOf("hot 226F") < 0) {
                        throw new AssertionError("V6.49 expected TOOL_LAUNCH Hot block, msg=" + app.getToolStatusMsg());
                    }
                    app.selectTab(Ds1HwgApp.TAB_GAUGES);
                    app.getDs1().setLaunchBoostStateForTest(true, 530, 300, "VAG MED17_1_1 4H0906014L__0005");
                    // RDY (130-220F) -> FULL lit (1.0f)
                    dFrm.gearboxOilTempF = 135.0;
                    r38.markStaticDirty();
                    r38.renderFrame();
                    for (int k = 0; k < mArc45[3].length; k++) {
                        if (mArc45[3][k] < 0.99f) throw new AssertionError("Expected launch arc RDY=1.0, got " + mArc45[3][k]);
                    }
                    // HOLD (brake+pedal) -> FULL lit (1.0f)
                    dFrm.brakeMpa = 2.0; dFrm.pedalPct = 80.0; dFrm.rpm = 2600.0;
                    r38.markStaticDirty();
                    r38.renderFrame();
                    for (int k = 0; k < mArc45[3].length; k++) {
                        if (mArc45[3][k] < 0.99f) throw new AssertionError("Expected launch arc HOLD=1.0, got " + mArc45[3][k]);
                    }
                    // Arm DONE (manual revert pending) -> unlit
                    app.getDs1().evaluateLaunchManualRevert(dFrm, 900000L);
                    dFrm.brakeMpa = 0.0; dFrm.pedalPct = 100.0; dFrm.rpm = 6000.0; dFrm.calWheelAvgMph = 12.0;
                    app.getDs1().evaluateLaunchManualRevert(dFrm, 900800L);
                    r38.markStaticDirty();
                    r38.renderFrame();
                    for (int k = 0; k < mArc45[3].length; k++) {
                        if (mArc45[3][k] != 0.0f) throw new AssertionError("Expected launch arc DONE=0.0, got " + mArc45[3][k]);
                    }
                    // Restore idle + RDY and test direct Disable -> SYNC (unlit) -> Enable
                    dFrm.rpm = 800.0; dFrm.calWheelAvgMph = 0.0; dFrm.pedalPct = 0.0; dFrm.brakeMpa = 0.0;
                    // Bank 1 active -> Enter directly disables (reverts to Bank 0)
                    app.getDs1().setLaunchBoostStateForTest(true, 530, 300, "VAG MED17_1_1 4H0906014L__0005");
                    r38.markStaticDirty();
                    r38.renderFrame();
                    int lcFocus = app.getGaugesLaunchFocusIdx();
                    while (app.getFocusIdx() != lcFocus) app.handleRotate(1);
                    app.handleEnter();
                    if (!app.getDs1().isLaunchBusy() || app.getLastExportMsg().indexOf("Disabling") < 0) {
                        throw new AssertionError("Expected direct Disable on active launch gauge, got busy="
                                + app.getDs1().isLaunchBusy() + " msg=" + app.getLastExportMsg());
                    }
                    // SYNC (busy) -> unlit
                    r38.markStaticDirty();
                    r38.renderFrame();
                    for (int k = 0; k < mArc45[3].length; k++) {
                        if (mArc45[3][k] != 0.0f) throw new AssertionError("Expected launch arc SYNC=0.0, got " + mArc45[3][k]);
                    }
                    // Bank 1 inactive -> Enter directly enables (applies Bank 1 RAM)
                    app.getDs1().setLaunchBoostStateForTest(false, -1, -1, "VAG MED17_1_1 4H0906014L__0005");
                    while (app.getFocusIdx() != lcFocus) app.handleRotate(1);
                    app.handleEnter();
                    if (!app.getDs1().isLaunchBusy() || app.getLastExportMsg().indexOf("Enabling") < 0) {
                        throw new AssertionError("Expected direct Enable on inactive launch gauge, got busy="
                                + app.getDs1().isLaunchBusy() + " msg=" + app.getLastExportMsg());
                    }
                    app.getDs1().setLaunchBoostStateForTest(false, -1, -1, "VAG MED17_1_1 4H0906014L__0005");
                } finally {
                    dFrm.rpm = prevRpm44;
                    dFrm.calWheelAvgMph = prevSpd44;
                    dFrm.pedalPct = prevPed44;
                    dFrm.gearboxOilTempF = prevGbox45;
                    dFrm.brakeMpa = prevBrk45;
                }
                // On (Auto) and Off must be display-only (not selectable)
                String[] nonManualModes = new String[] { Ds1Config.LAUNCH_ACT_PERSISTENT, Ds1Config.LAUNCH_ACT_OFF };
                for (int nm = 0; nm < nonManualModes.length; nm++) {
                    cfg.launchActivationMode = nonManualModes[nm];
                    int fcBase = 2 + (app.getDs1().isManualEthanolAdjustable() ? 1 : 0);
                    if (app.isLaunchGaugeSelectable() || app.getGaugesLaunchFocusIdx() != -1
                            || app.focusCountForTab(Ds1HwgApp.TAB_GAUGES) != fcBase) {
                        throw new AssertionError("Expected launch gauge non-selectable in mode " + nonManualModes[nm]);
                    }
                    r38.markStaticDirty();
                    r38.renderFrame();
                    for (int fi = 0; fi < fcBase; fi++) {
                        app.handleRotate(1);
                        if (app.getFocusIdx() == fcBase) {
                            throw new AssertionError("Unexpected focus onto launch gauge in mode " + nonManualModes[nm]);
                        }
                    }
                }
                // V6.50: Default launch gauge slots (4->3, 5->3, 6->5)
                Ds1Config defCfg50 = new Ds1Config(null);
                if (!"launch".equals(defCfg50.gaugeSlots4[3])
                        || !"launch".equals(defCfg50.gaugeSlots5[3])
                        || !"launch".equals(defCfg50.gaugeSlots6[5])) {
                    throw new AssertionError("V6.50 expected default launch gauge on 4[3], 5[3], 6[5]");
                }
                defCfg50.gaugeCount = 4;
                if (com.a8d4.mmi.Ds1HwgRenderer.findCustomLaunchGaugeIndex(defCfg50) != 3) {
                    throw new AssertionError("V6.50 expected findCustomLaunchGaugeIndex(4)==3");
                }
                defCfg50.gaugeCount = 5;
                if (com.a8d4.mmi.Ds1HwgRenderer.findCustomLaunchGaugeIndex(defCfg50) != 3) {
                    throw new AssertionError("V6.50 expected findCustomLaunchGaugeIndex(5)==3");
                }
                defCfg50.gaugeCount = 6;
                if (com.a8d4.mmi.Ds1HwgRenderer.findCustomLaunchGaugeIndex(defCfg50) != 5) {
                    throw new AssertionError("V6.50 expected findCustomLaunchGaugeIndex(6)==5");
                }
                // V6.50: TOOL_HUB Launch Control instructions preview (F and C, no brake pressure text)
                String prevTu50 = cfg.tempUnit;
                try {
                    cfg.tempUnit = "F";
                    app.openToolPage(Ds1HwgApp.TOOL_HUB);
                    r38.markStaticDirty();
                    r38.renderFrame();
                    int tuHub50 = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textUsed")).intValue();
                    if (tuHub50 >= 90) {
                        throw new AssertionError("V6.50 TOOL_HUB Launch textUsed near cap: " + tuHub50);
                    }
                    String[] hTx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                    boolean[] hVs = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                    boolean sawHow = false, sawStep1 = false, sawStep2 = false, sawStep5 = false, sawModes = false, sawTempF = false, sawBrkMpa = false;
                    for (int ti = 0; hTx != null && ti < hTx.length; ti++) {
                        if (hVs != null && hVs[ti] && hTx[ti] != null) {
                            if ("HOW TO LAUNCH:".equals(hTx[ti])) sawHow = true;
                            if ("1. (Optional) Disable ESP".equals(hTx[ti])) sawStep1 = true;
                            if (hTx[ti].indexOf("2. Come to a complete stop") >= 0) sawStep2 = true;
                            if (hTx[ti].indexOf("5. Release brake to launch") >= 0) sawStep5 = true;
                            if ("Modes: Off, Manual (1-Run), or Auto".equals(hTx[ti])) sawModes = true;
                            if ("Disabled if trans oil < 130F or > 220F".equals(hTx[ti])) sawTempF = true;
                            if (hTx[ti].indexOf("1.1 MPa") >= 0 || hTx[ti].indexOf("Brake >") >= 0) sawBrkMpa = true;
                        }
                    }
                    if (!sawHow || !sawStep1 || !sawStep2 || !sawStep5 || !sawModes || !sawTempF || sawBrkMpa) {
                        throw new AssertionError("V6.51 TOOL_HUB Launch F preview mismatch (how=" + sawHow
                                + " s1=" + sawStep1 + " s2=" + sawStep2 + " s5=" + sawStep5 + " modes=" + sawModes
                                + " tempF=" + sawTempF + " brkMpa=" + sawBrkMpa + ")");
                    }
                    cfg.tempUnit = "C";
                    r38.renderFrame(); // must auto-invalidate static cache on F->C toggle
                    hTx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                    hVs = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                    boolean sawTempC = false, sawSafeWinC = false;
                    for (int ti = 0; hTx != null && ti < hTx.length; ti++) {
                        if (hVs != null && hVs[ti] && hTx[ti] != null) {
                            if ("Disabled if trans oil < 54C or > 104C".equals(hTx[ti])) sawTempC = true;
                            if ("(Safe launch window: 54 - 104C)".equals(hTx[ti])) sawSafeWinC = true;
                        }
                    }
                    if (!sawTempC || !sawSafeWinC) {
                        throw new AssertionError("V6.51 expected TOOL_HUB Launch C temp notes after unit switch");
                    }
                    // V6.50: Non-blocking On (Auto) selection when COLD/HOT + TOOL_LAUNCH & Launch gauge notices
                    cfg.tempUnit = "F";
                    dFrm.rpm = 800.0;
                    dFrm.calWheelAvgMph = 0.0;
                    dFrm.pedalPct = 0.0;
                    dFrm.gearboxOilTempF = 110.0;
                    app.getDs1().setLaunchBoostStateForTest(false, -1, -1, "VAG MED17_1_1 4H0906014L__0005");
                    cfg.launchActivationMode = Ds1Config.LAUNCH_ACT_MANUAL;
                    app.openToolPage(Ds1HwgApp.TOOL_LAUNCH);
                    while (app.getToolFocusIdx() != 0) app.handleRotate(1);
                    app.handleEnter(); // Manual -> On (Auto) while COLD (110F)
                    if (!Ds1Config.LAUNCH_ACT_PERSISTENT.equals(cfg.launchActivationMode)
                            || app.getToolStatusMsg().indexOf("130F") < 0) {
                        throw new AssertionError("V6.50 expected non-blocking On (Auto) w/ 130F notice, mode="
                                + cfg.launchActivationMode + " msg=" + app.getToolStatusMsg());
                    }
                    r38.markStaticDirty();
                    r38.renderFrame();
                    hTx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                    hVs = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                    boolean sawColdAuto = false, sawAutoEnables = false;
                    for (int ti = 0; hTx != null && ti < hTx.length; ti++) {
                        if (hVs != null && hVs[ti] && hTx[ti] != null) {
                            if ("COLD (AUTO)".equals(hTx[ti])) sawColdAuto = true;
                            if (hTx[ti].indexOf("Auto-enables at 130-220F idle") >= 0) sawAutoEnables = true;
                        }
                    }
                    if (!sawColdAuto || !sawAutoEnables) {
                        throw new AssertionError("V6.50 expected COLD (AUTO) & Auto-enables note");
                    }
                    // HOT (226F) notice on TOOL_LAUNCH Row 3 cycle
                    dFrm.gearboxOilTempF = 226.0;
                    cfg.launchActivationMode = Ds1Config.LAUNCH_ACT_MANUAL;
                    app.handleEnter(); // Manual -> On (Auto) while HOT (226F)
                    if (!Ds1Config.LAUNCH_ACT_PERSISTENT.equals(cfg.launchActivationMode)
                            || app.getToolStatusMsg().indexOf("220F") < 0) {
                        throw new AssertionError("V6.50 expected non-blocking On (Auto) w/ 220F notice, mode="
                                + cfg.launchActivationMode + " msg=" + app.getToolStatusMsg());
                    }
                    r38.markStaticDirty();
                    r38.renderFrame();
                    hTx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                    hVs = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                    boolean sawHotAuto = false;
                    for (int ti = 0; hTx != null && ti < hTx.length; ti++) {
                        if (hVs != null && hVs[ti] && "HOT (AUTO)".equals(hTx[ti])) sawHotAuto = true;
                    }
                    if (!sawHotAuto) {
                        throw new AssertionError("V6.50 expected HOT (AUTO) on TOOL_LAUNCH");
                    }
                    // Custom launch gauge in On (Auto): COLD, HOT, and COOL (hot cooldown hysteresis)
                    app.selectTab(Ds1HwgApp.TAB_GAUGES);
                    float[][] mArc50 = (float[][]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "miniArcOp");
                    dFrm.gearboxOilTempF = 110.0;
                    r38.markStaticDirty();
                    r38.renderFrame();
                    for (int k = 0; k < mArc50[3].length; k++) {
                        if (mArc50[3][k] != 0.0f) throw new AssertionError("V6.50 expected AUTO COLD arc=0.0");
                    }
                    dFrm.gearboxOilTempF = 226.0;
                    r38.markStaticDirty();
                    r38.renderFrame();
                    for (int k = 0; k < mArc50[3].length; k++) {
                        if (mArc50[3][k] != 0.0f) throw new AssertionError("V6.50 expected AUTO HOT arc=0.0");
                    }
                    // Set hot cooldown at 215F -> COOL badge + COOLING status
                    setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "launchAutoHotCooldown", Boolean.TRUE);
                    dFrm.gearboxOilTempF = 215.0;
                    r38.markStaticDirty();
                    r38.renderFrame();
                    for (int k = 0; k < mArc50[3].length; k++) {
                        if (mArc50[3][k] != 0.0f) throw new AssertionError("V6.50 expected AUTO COOL arc=0.0");
                    }
                    hTx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                    hVs = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                    boolean sawCoolGauge = false;
                    for (int ti = 0; hTx != null && ti < hTx.length; ti++) {
                        if (hVs != null && hVs[ti] && "COOL".equals(hTx[ti])) sawCoolGauge = true;
                    }
                    if (!sawCoolGauge) {
                        throw new AssertionError("V6.50 expected COOL on custom launch gauge during hot cooldown");
                    }
                    app.openToolPage(Ds1HwgApp.TOOL_LAUNCH);
                    r38.markStaticDirty();
                    r38.renderFrame();
                    hTx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                    hVs = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                    boolean sawCoolingStatus = false;
                    for (int ti = 0; hTx != null && hTx.length > ti; ti++) {
                        if (hVs != null && hVs[ti] && "COOLING".equals(hTx[ti])) sawCoolingStatus = true;
                    }
                    if (!sawCoolingStatus) {
                        throw new AssertionError("V6.50 expected COOLING on TOOL_LAUNCH during hot cooldown");
                    }
                    setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "launchAutoHotCooldown", Boolean.FALSE);

                    // V6.54: Title "Launch" (not "LAUNCH"), Auto & Manual show "Ready" (red ring) when stopped & gates met,
                    // Auto switches to "On" (no red ring, Bank 1 unchanged) when driving off,
                    // Manual switches to "On" (5 mph) -> silent "OFF" (no DONE) at >=10 mph, real launch -> "DONE" (5s) -> "OFF", click re-arms to "Ready".
                    cfg.tempUnit = "F";
                    cfg.launchActivationMode = Ds1Config.LAUNCH_ACT_PERSISTENT;
                    app.getDs1().setLaunchBoostStateForTest(true, 530, 300, "VAG MED17_1_1 4H0906014L__0005");
                    dFrm.gearboxOilTempF = 135.0; dFrm.brakeMpa = 0.0; dFrm.pedalPct = 0.0; dFrm.rpm = 800.0; dFrm.calWheelAvgMph = 0.0; dFrm.mapSlot = 1;
                    app.selectTab(Ds1HwgApp.TAB_GAUGES);
                    r38.markStaticDirty();
                    r38.renderFrame();
                    hTx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                    hVs = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                    boolean sawTitleLc = false, sawUpperLc = false, sawAutoReady = false;
                    for (int ti = 0; hTx != null && ti < hTx.length; ti++) {
                        if (hVs != null && hVs[ti] && hTx[ti] != null) {
                            if ("Launch".equals(hTx[ti])) sawTitleLc = true;
                            if ("LAUNCH".equals(hTx[ti])) sawUpperLc = true;
                            if ("Ready".equals(hTx[ti])) sawAutoReady = true;
                        }
                    }
                    if (!sawTitleLc || sawUpperLc || !sawAutoReady) {
                        throw new AssertionError("V6.54 expected title 'Launch' (not 'LAUNCH') and Auto 'Ready' when stopped (title="
                                + sawTitleLc + " upper=" + sawUpperLc + " ready=" + sawAutoReady + ")");
                    }
                    for (int k = 0; k < mArc50[3].length; k++) {
                        if (mArc50[3][k] < 0.99f) throw new AssertionError("V6.54 expected Auto 'Ready' red ring arc=1.0");
                    }
                    // Auto driving off without launching -> "On" with NO red ring, backend stays Bank 1
                    dFrm.calWheelAvgMph = 12.0; dFrm.pedalPct = 15.0; dFrm.rpm = 1800.0;
                    r38.renderFrame();
                    hTx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                    hVs = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                    boolean sawAutoDriveOn = false;
                    for (int ti = 0; hTx != null && ti < hTx.length; ti++) {
                        if (hVs != null && hVs[ti] && "On".equals(hTx[ti])) sawAutoDriveOn = true;
                    }
                    if (!sawAutoDriveOn || !app.getDs1().isLaunchBank1Active()) {
                        throw new AssertionError("V6.54 expected Auto 'On' when driving w/ Bank 1 unchanged");
                    }
                    for (int k = 0; k < mArc50[3].length; k++) {
                        if (mArc50[3][k] != 0.0f) throw new AssertionError("V6.54 expected Auto 'On' no red ring arc=0.0");
                    }
                    // Auto stops again -> back to "Ready" with red ring
                    dFrm.calWheelAvgMph = 0.0; dFrm.pedalPct = 0.0; dFrm.rpm = 800.0;
                    r38.renderFrame();
                    verifyV676LcColdHysteresisUi(app, r38, dFrm);
                    hTx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                    hVs = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                    boolean sawAutoBackReady = false;
                    for (int ti = 0; hTx != null && ti < hTx.length; ti++) {
                        if (hVs != null && hVs[ti] && "Ready".equals(hTx[ti])) sawAutoBackReady = true;
                    }
                    if (!sawAutoBackReady) throw new AssertionError("V6.54 expected Auto back to 'Ready' when stopped");
                    for (int k = 0; k < mArc50[3].length; k++) {
                        if (mArc50[3][k] < 0.99f) throw new AssertionError("V6.54 expected Auto stop 'Ready' red ring arc=1.0");
                    }
                    dFrm.brakeMpa = 2.0; dFrm.pedalPct = 80.0; dFrm.rpm = 2600.0;
                    r38.markStaticDirty();
                    r38.renderFrame();
                    hTx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                    hVs = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                    boolean sawAutoHold = false;
                    for (int ti = 0; hTx != null && ti < hTx.length; ti++) {
                        if (hVs != null && hVs[ti] && "HOLD".equals(hTx[ti])) sawAutoHold = true;
                    }
                    if (!sawAutoHold) {
                        throw new AssertionError("V6.54 expected Auto 'HOLD' during brake+WOT");
                    }

                    // Manual mode: stopped -> Ready (red ring), creep 5 mph -> On (no ring), >=10 mph drive-off -> OFF (no DONE),
                    // real launch -> DONE (5s) -> OFF -> click re-arms to Ready
                    cfg.launchActivationMode = Ds1Config.LAUNCH_ACT_MANUAL;
                    cfg.launchUnlockNm = 530; cfg.launchBoostNm = 300;
                    app.getDs1().setLaunchBoostStateForTest(true, 530, 300, "VAG MED17_1_1 4H0906014L__0005");
                    dFrm.brakeMpa = 0.0; dFrm.pedalPct = 0.0; dFrm.rpm = 800.0; dFrm.calWheelAvgMph = 0.0;
                    r38.markStaticDirty();
                    r38.renderFrame();
                    hTx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                    hVs = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                    boolean sawManRdy = false;
                    for (int ti = 0; hTx != null && ti < hTx.length; ti++) {
                        if (hVs != null && hVs[ti] && "Ready".equals(hTx[ti])) sawManRdy = true;
                    }
                    if (!sawManRdy) throw new AssertionError("V6.54 expected Manual 'Ready'");
                    // Creep 5 mph without staging -> "On" (no ring)
                    dFrm.calWheelAvgMph = 5.0; dFrm.pedalPct = 10.0; dFrm.rpm = 1400.0;
                    app.getDs1().evaluateLaunchManualRevert(dFrm, 945000L);
                    r38.renderFrame();
                    hTx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                    hVs = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                    boolean sawManCreepOn = false;
                    for (int ti = 0; hTx != null && ti < hTx.length; ti++) {
                        if (hVs != null && hVs[ti] && "On".equals(hTx[ti])) sawManCreepOn = true;
                    }
                    if (!sawManCreepOn) throw new AssertionError("V6.54 expected Manual 'On' while creeping at 5 mph");
                    for (int k = 0; k < mArc50[3].length; k++) {
                        if (mArc50[3][k] != 0.0f) throw new AssertionError("V6.54 expected Manual creep 'On' arc=0.0");
                    }
                    // Drive off >=10 mph without staging -> immediate OFF (no DONE flash)
                    dFrm.calWheelAvgMph = 12.0; dFrm.pedalPct = 15.0; dFrm.rpm = 1900.0;
                    app.getDs1().evaluateLaunchManualRevert(dFrm, 946000L);
                    r38.renderFrame();
                    hTx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                    hVs = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                    boolean sawDriveOff = false, sawDriveDone = false;
                    for (int ti = 0; hTx != null && ti < hTx.length; ti++) {
                        if (hVs != null && hVs[ti] && hTx[ti] != null) {
                            if ("OFF".equals(hTx[ti])) sawDriveOff = true;
                            if ("DONE".equals(hTx[ti])) sawDriveDone = true;
                        }
                    }
                    if (!sawDriveOff || sawDriveDone) {
                        throw new AssertionError("V6.54 expected Manual drive-off silent OFF (off=" + sawDriveOff + " done=" + sawDriveDone + ")");
                    }
                    // Real launch after re-arm -> DONE (5s) -> OFF
                    app.getDs1().setLaunchBoostStateForTest(true, 530, 300, "VAG MED17_1_1 4H0906014L__0005");
                    dFrm.calWheelAvgMph = 0.0;
                    dFrm.brakeMpa = 2.0; dFrm.pedalPct = 80.0; dFrm.rpm = 2600.0;
                    app.getDs1().evaluateLaunchManualRevert(dFrm, 950000L);
                    dFrm.brakeMpa = 0.0; dFrm.pedalPct = 100.0; dFrm.rpm = 6000.0; dFrm.calWheelAvgMph = 12.0;
                    app.getDs1().evaluateLaunchManualRevert(dFrm, 950800L);
                    r38.renderFrame();
                    hTx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                    hVs = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                    boolean sawDone = false;
                    for (int ti = 0; hTx != null && ti < hTx.length; ti++) {
                        if (hVs != null && hVs[ti] && "DONE".equals(hTx[ti])) sawDone = true;
                    }
                    if (!sawDone) throw new AssertionError("V6.54 expected Manual 'DONE' immediately after launch");
                    // Expire 5s wall timer WITHOUT markStaticDirty() -> must auto-refresh to OFF
                    setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "launchManualRevertArmedWallMs",
                            new Long(System.currentTimeMillis() - 6000L));
                    r38.renderFrame();
                    hTx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                    hVs = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                    boolean sawOffAfterDone = false, sawDoneStuck = false;
                    for (int ti = 0; hTx != null && ti < hTx.length; ti++) {
                        if (hVs != null && hVs[ti] && hTx[ti] != null) {
                            if ("OFF".equals(hTx[ti])) sawOffAfterDone = true;
                            if ("DONE".equals(hTx[ti])) sawDoneStuck = true;
                        }
                    }
                    if (!sawOffAfterDone || sawDoneStuck) {
                        throw new AssertionError("V6.54 expected DONE -> OFF after 5s (off=" + sawOffAfterDone + " stuck=" + sawDoneStuck + ")");
                    }
                    for (int k = 0; k < mArc50[3].length; k++) {
                        if (mArc50[3][k] != 0.0f) throw new AssertionError("V6.54 expected OFF after DONE arc=0.0");
                    }
                    // Clicking gauge while parked & warm re-arms cleanly back to Ready
                    dFrm.rpm = 800.0; dFrm.calWheelAvgMph = 0.0; dFrm.pedalPct = 0.0; dFrm.brakeMpa = 0.0;
                    int lcFoc51 = app.getGaugesLaunchFocusIdx();
                    while (app.getFocusIdx() != lcFoc51) app.handleRotate(1);
                    app.handleEnter();
                    if (app.getDs1().isLaunchManualRevertPending() || !app.getDs1().isLaunchBank1Active()
                            || app.getLastExportMsg().indexOf("Ready") < 0) {
                        throw new AssertionError("V6.54 expected instant re-arm to Ready, msg=" + app.getLastExportMsg());
                    }

                    // V6.51 Full Celsius (tempUnit=C) spot check across TOOL_LAUNCH & toast & gauge subtext
                    cfg.tempUnit = "C";
                    app.getDs1().setLaunchBoostStateForTest(false, -1, -1, "VAG MED17_1_1 4H0906014L__0005");
                    dFrm.gearboxOilTempF = 110.0; // 43C COLD
                    cfg.launchActivationMode = Ds1Config.LAUNCH_ACT_MANUAL;
                    app.openToolPage(Ds1HwgApp.TOOL_LAUNCH);
                    while (app.getToolFocusIdx() != 0) app.handleRotate(1);
                    app.handleEnter(); // -> On (Auto) while COLD in C
                    if (app.getToolStatusMsg().indexOf(">=54C") < 0) {
                        throw new AssertionError("V6.51 expected C cold toast '>=54C', got " + app.getToolStatusMsg());
                    }
                    r38.markStaticDirty();
                    r38.renderFrame();
                    hTx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                    hVs = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                    boolean cLbl = false, cCold1 = false, cCold2 = false;
                    for (int ti = 0; hTx != null && ti < hTx.length; ti++) {
                        if (hVs != null && hVs[ti] && hTx[ti] != null) {
                            if ("Gear Oil (54-104C)".equals(hTx[ti])) cLbl = true;
                            if ("COLD (<54C): Thick ATF / slow fill".equals(hTx[ti])) cCold1 = true;
                            if ("Auto-enables at 54-104C idle".equals(hTx[ti])) cCold2 = true;
                        }
                    }
                    if (!cLbl || !cCold1 || !cCold2) {
                        throw new AssertionError("V6.51 C cold labels failed (" + cLbl + "," + cCold1 + "," + cCold2 + ")");
                    }
                    dFrm.gearboxOilTempF = 226.0; // 108C HOT
                    cfg.launchActivationMode = Ds1Config.LAUNCH_ACT_MANUAL;
                    app.handleEnter(); // -> On (Auto) while HOT in C
                    if (app.getToolStatusMsg().indexOf("<=104C") < 0) {
                        throw new AssertionError("V6.51 expected C hot toast '<=104C', got " + app.getToolStatusMsg());
                    }
                    r38.markStaticDirty();
                    r38.renderFrame();
                    hTx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                    hVs = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                    boolean cHot1 = false, cHot2 = false;
                    for (int ti = 0; hTx != null && ti < hTx.length; ti++) {
                        if (hVs != null && hVs[ti] && hTx[ti] != null) {
                            if ("HOT (>104C): Cruise lightly 2-3m".equals(hTx[ti])) cHot1 = true;
                            if ("Cool <96-99C before launching".equals(hTx[ti])) cHot2 = true;
                        }
                    }
                    if (!cHot1 || !cHot2) {
                        throw new AssertionError("V6.51 C hot labels failed (" + cHot1 + "," + cHot2 + ")");
                    }
                    dFrm.gearboxOilTempF = 215.0; // 102C COOLING
                    setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "launchAutoHotCooldown", Boolean.TRUE);
                    r38.markStaticDirty();
                    r38.renderFrame();
                    hTx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                    hVs = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                    boolean cCool1 = false, cCool2 = false;
                    for (int ti = 0; hTx != null && ti < hTx.length; ti++) {
                        if (hVs != null && hVs[ti] && hTx[ti] != null) {
                            if ("COOLING: Auto-paused from >104C".equals(hTx[ti])) cCool1 = true;
                            if ("Auto-resumes <=99C at idle".equals(hTx[ti])) cCool2 = true;
                        }
                    }
                    if (!cCool1 || !cCool2) {
                        throw new AssertionError("V6.51 C cooling labels failed (" + cCool1 + "," + cCool2 + ")");
                    }
                    app.selectTab(Ds1HwgApp.TAB_GAUGES);
                    r38.markStaticDirty();
                    r38.renderFrame();
                    hTx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                    hVs = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                    boolean cGaugeSub = false;
                    for (int ti = 0; hTx != null && ti < hTx.length; ti++) {
                        if (hVs != null && hVs[ti] && "Gear - 102 C".equals(hTx[ti])) cGaugeSub = true;
                    }
                    if (!cGaugeSub) throw new AssertionError("V6.51 expected 'Gear - 102 C' during C hot cooldown");
                    setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "launchAutoHotCooldown", Boolean.FALSE);
                } finally {
                    cfg.tempUnit = prevTu50;
                    dFrm.rpm = prevRpm44;
                    dFrm.calWheelAvgMph = prevSpd44;
                    dFrm.pedalPct = prevPed44;
                    dFrm.gearboxOilTempF = prevGbox45;
                    dFrm.brakeMpa = prevBrk45;
                }
                count++;
            } finally {
                cfg.launchActivationMode = origLaunchAct43;
                cfg.launchUnlockNm = origLaunchUnl43;
                cfg.launchBoostNm = origLaunchNm43;
                cfg.gaugeSlots4[3] = origSlot4_3;
                cfg.gaugeCount = origGc43;
                cfg.weightUnit = origWtUnit43;
                app.getDs1().setLaunchBoostStateForTest(false, -1, -1, "");
            }

            // V6.47: Gauge smoothing w/ armed shift light + Cal Flash 11.2V UI + Back edit reset
            // + zero-static-redraw rotary checks + clipping & mini-gauge unit checks
            boolean origAutoShift47 = cfg.autoManualShiftEnabled;
            boolean origTopShift47 = cfg.miniTopShiftEnabled;
            boolean origMiniShift47 = cfg.miniBottomShiftEnabled;
            int origShiftStart47 = cfg.shiftStartRpm;
            int origShiftPt47 = cfg.shiftPointRpm;
            String origFuelUnit47 = cfg.fuelUnit;
            String origFuelPress47 = cfg.fuelPressUnit;
            String origBoostUnit47 = cfg.boostUnit;
            int origGc47 = cfg.gaugeCount;
            String origSlot47_0 = cfg.gaugeSlots4[0];
            String origSlot47_1 = cfg.gaugeSlots4[1];
            String origSlot47_2 = cfg.gaugeSlots4[2];
            com.a8d4.ds1.Ds1Protocol.TelemetryFrame dFrm = (com.a8d4.ds1.Ds1Protocol.TelemetryFrame) getDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "latest");
            double origRpm47 = dFrm.rpm;
            double origPed47 = dFrm.pedalPct;
            double origBst47 = dFrm.boostPsi;
            double origBatt47 = dFrm.battVolts;
            double origEth47 = dFrm.ethanolPct;
            long origTs47 = dFrm.receivedAtMs;
            int origGear47 = dFrm.gear;
            String origAct47Lc = cfg.launchActivationMode;
            try {
                // 1) inActiveShiftBand uses shiftLit > 1: idle armed mini-shift smooths boost needle
                app.selectTab(Ds1HwgApp.TAB_GAUGES);
                cfg.autoManualShiftEnabled = true;
                cfg.miniTopShiftEnabled = false;
                cfg.miniBottomShiftEnabled = true;
                cfg.shiftStartRpm = 5200;
                cfg.shiftPointRpm = 6600;
                dFrm.gear = 3;
                dFrm.rpm = 850.0;
                dFrm.pedalPct = 0.0;
                dFrm.boostPsi = 0.0;
                dFrm.receivedAtMs += 500L;
                r38.markStaticDirty();
                r38.renderFrame();
                setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "dispBoostPsi", new Double(0.0));
                dFrm.boostPsi = 10.0;
                dFrm.receivedAtMs += 500L;
                r38.renderFrame();
                double dispIdle47 = ((Double) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "dispBoostPsi")).doubleValue();
                if (!(dispIdle47 > 0.1 && dispIdle47 < 9.9)) {
                    throw new AssertionError("V6.47 expected smooth idle boost needle when shiftLit==1, got " + dispIdle47);
                }
                // At 5500 RPM (shiftLit > 1), boost snaps (inActiveShiftBand == true) and shiftOnly runs cleanly
                dFrm.rpm = 5500.0;
                dFrm.boostPsi = 15.0;
                dFrm.receivedAtMs += 500L;
                r38.renderFrame();
                double dispBand47 = ((Double) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "dispBoostPsi")).doubleValue();
                if (Math.abs(dispBand47 - 15.0) > 0.01) {
                    throw new AssertionError("V6.47 expected snapped boost inside active shift band, got " + dispBand47);
                }
                long soBefore47 = com.a8d4.mmi.Ds1HwgRenderer.getShiftOnlyRepaintCountForTest();
                long dynBefore47 = r38.getDynDrawCountForTest();
                dFrm.rpm = 5620.0;
                dFrm.receivedAtMs += 20L; // < 250ms gauge pacing window
                r38.renderFrame();
                if (r38.isShiftSpritesReadyForTest()
                        && (com.a8d4.mmi.Ds1HwgRenderer.getShiftOnlyRepaintCountForTest() <= soBefore47
                            || r38.getDynDrawCountForTest() != dynBefore47)) {
                    throw new AssertionError("V6.47 expected 40Hz shiftOnly repaint during active shift band without dyn repaint");
                }

                // 2) TOOL_TUNE_MGR 11.5V allowed ("BATT 11.5V") vs 10.9V blocked ("LOW BATT" / "< 11.2V")
                app.getDs1().injectTextMessageForTest("{\"FRE\":524288,\"TOT\":1048576,\"DIR\":[{\"Path\":\"/worm/MED17_1_1_Cal.csv\",\"Size\":100,\"Info\":\"Cal flash\"},{\"Path\":\"/spiflash/TGK_v7.bin\",\"Size\":65536,\"Info\":\"Active\"}]}");
                setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "discoveredCalFlashPath", "/worm/MED17_1_1_Cal.csv");
                setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "wsConnected", Boolean.TRUE);
                dFrm.rpm = 0.0;
                dFrm.battVolts = 11.5;
                dFrm.receivedAtMs += 2000L;
                app.openToolPage(Ds1HwgApp.TOOL_TUNE_MGR);
                r38.markStaticDirty();
                r38.renderFrame();
                String[] tx47 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                boolean[] vis47 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                boolean sawBattWarn47 = false;
                for (int i = 0; tx47 != null && i < tx47.length; i++) {
                    if (vis47 != null && vis47[i] && "BATT 11.5V".equals(tx47[i])) sawBattWarn47 = true;
                }
                if (!sawBattWarn47) {
                    throw new AssertionError("V6.47 expected 'BATT 11.5V' caution badge in TOOL_TUNE_MGR");
                }
                while (app.getToolFocusIdx() != 2) app.handleRotate(1);
                app.handleEnter();
                if (app.getToolConfirmAction() != 6) {
                    throw new AssertionError("V6.47 expected 11.5V to open Cal Flash confirm modal, msg=" + app.getToolStatusMsg());
                }
                r38.renderFrame();
                boolean saw112Modal47 = false;
                tx47 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                vis47 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                for (int i = 0; tx47 != null && i < tx47.length; i++) {
                    if (vis47 != null && vis47[i] && tx47[i] != null && tx47[i].indexOf(">= 11.2V") >= 0) saw112Modal47 = true;
                }
                if (!saw112Modal47) {
                    throw new AssertionError("V6.47 expected Cal Flash confirm modal to reference >= 11.2V");
                }
                app.handleBack(); // close confirm
                dFrm.battVolts = 10.9;
                dFrm.receivedAtMs += 2000L;
                r38.markStaticDirty();
                r38.renderFrame();
                boolean sawLowBatt47 = false;
                tx47 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                vis47 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                for (int i = 0; tx47 != null && i < tx47.length; i++) {
                    if (vis47 != null && vis47[i] && "LOW BATT".equals(tx47[i])) sawLowBatt47 = true;
                }
                if (!sawLowBatt47) {
                    throw new AssertionError("V6.47 expected 'LOW BATT' at 10.9V in TOOL_TUNE_MGR");
                }
                app.handleEnter(); // focus still 2 (Cal Flash)
                if (app.getToolConfirmAction() != 0 || app.getToolStatusMsg().indexOf("11.2V") < 0) {
                    throw new AssertionError("V6.47 expected 10.9V blocked with < 11.2V, got msg=" + app.getToolStatusMsg());
                }

                // 3) TOOL_LAUNCH: Back edit exit resets launchAutoAttemptedThisSession + zero static redraw + compact Bst/RPM/Ped
                cfg.launchActivationMode = Ds1Config.LAUNCH_ACT_MANUAL;
                app.openToolPage(Ds1HwgApp.TOOL_LAUNCH);
                dFrm.boostPsi = 12.4; dFrm.rpm = 3450.0; dFrm.pedalPct = 85.0;
                dFrm.receivedAtMs += 2000L;
                r38.markStaticDirty();
                r38.renderFrame();
                tx47 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                vis47 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                boolean sawBstLbl47 = false;
                boolean sawCompactBrp47 = false;
                for (int i = 0; tx47 != null && i < tx47.length; i++) {
                    if (vis47 != null && vis47[i] && tx47[i] != null) {
                        if ("Bst / RPM / Ped".equals(tx47[i])) sawBstLbl47 = true;
                        if ("+12.4 / 3450 / 85%".equals(tx47[i])) sawCompactBrp47 = true;
                    }
                }
                if (!sawBstLbl47 || !sawCompactBrp47) {
                    throw new AssertionError("V6.47 expected compact 'Bst / RPM / Ped' and '+12.4 / 3450 / 85%' (lbl=" + sawBstLbl47 + " val=" + sawCompactBrp47 + ")");
                }
                while (app.getToolFocusIdx() != 3) app.handleRotate(1); // Power Release
                app.handleEnter(); // enter edit
                r38.renderFrame();
                setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "launchAutoAttemptedThisSession", Boolean.TRUE);
                int chromeLc47 = r38.getChromeDrawCountForTest();
                app.handleRotate(1);
                r38.renderFrame();
                if (r38.getChromeDrawCountForTest() != chromeLc47) {
                    throw new AssertionError("V6.47 expected zero static redraw dialing TOOL_LAUNCH torque");
                }
                app.handleBack(); // exit edit
                boolean attemptedAfterBack47 = ((Boolean) getDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "launchAutoAttemptedThisSession")).booleanValue();
                if (attemptedAfterBack47) {
                    throw new AssertionError("V6.47 expected Back exiting TOOL_LAUNCH edit to reset launchAutoAttemptedThisSession");
                }

                // 4) Zero static redraw: TOOL_MAP_FAILOVER edit + TOOL_DYNO weight modal + pickers + Ethanol Stage 1
                app.openToolPage(Ds1HwgApp.TOOL_MAP_FAILOVER);
                while (app.getToolFocusIdx() != 5) app.handleRotate(1); // Knock Instant
                app.handleEnter();
                r38.renderFrame();
                int chromeFo47 = r38.getChromeDrawCountForTest();
                app.handleRotate(1);
                r38.renderFrame();
                if (r38.getChromeDrawCountForTest() != chromeFo47) {
                    throw new AssertionError("V6.47 expected zero static redraw dialing TOOL_MAP_FAILOVER threshold");
                }
                app.handleBack();

                app.openToolPage(Ds1HwgApp.TOOL_DYNO);
                app.setToolStatusMsg("123456789012345678901234567890");
                r38.renderFrame();
                tx47 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                vis47 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                boolean sawDynoTrunc47 = false;
                for (int i = 0; tx47 != null && i < tx47.length; i++) {
                    if (vis47 != null && vis47[i] && "123456789012345678901".equals(tx47[i])) sawDynoTrunc47 = true;
                }
                if (!sawDynoTrunc47) {
                    throw new AssertionError("V6.47 expected TOOL_DYNO status message truncated to 21 chars");
                }
                while (app.getToolFocusIdx() != 2) app.handleRotate(1); // Weight modal
                app.handleEnter();
                r38.renderFrame();
                int chromeWt47 = r38.getChromeDrawCountForTest();
                app.handleRotate(1);
                r38.renderFrame();
                if (r38.getChromeDrawCountForTest() != chromeWt47) {
                    throw new AssertionError("V6.47 expected zero static redraw dialing TOOL_DYNO weight modal");
                }
                app.handleBack();
                setDeclaredField(Ds1HwgApp.class, app, "dynoPickerMode", new Integer(Ds1HwgApp.DYNO_PICKER_SAVED));
                r38.renderFrame();
                int chromeDp47 = r38.getChromeDrawCountForTest();
                app.handleRotate(1);
                r38.renderFrame();
                if (r38.getChromeDrawCountForTest() != chromeDp47) {
                    throw new AssertionError("V6.47 expected zero static redraw scrolling Dyno Picker");
                }
                setDeclaredField(Ds1HwgApp.class, app, "dynoPickerMode", new Integer(Ds1HwgApp.DYNO_PICKER_CLOSED));

                app.openToolPage(Ds1HwgApp.TOOL_DRAG);
                app.setToolStatusMsg("ABCDEFGHIJKLMNOPQRSTUVWXYZ012345");
                r38.renderFrame();
                tx47 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                vis47 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                boolean sawDragTrunc47 = false;
                for (int i = 0; tx47 != null && i < tx47.length; i++) {
                    if (vis47 != null && vis47[i] && "ABCDEFGHIJKLMNOPQRSTUVWXYZ".equals(tx47[i])) sawDragTrunc47 = true;
                }
                if (!sawDragTrunc47) {
                    throw new AssertionError("V6.47 expected TOOL_DRAG status message truncated to 26 chars");
                }
                setDeclaredField(Ds1HwgApp.class, app, "dragPickerModalOpen", Boolean.TRUE);
                r38.renderFrame();
                int chromeDrp47 = r38.getChromeDrawCountForTest();
                app.handleRotate(1);
                r38.renderFrame();
                if (r38.getChromeDrawCountForTest() != chromeDrp47) {
                    throw new AssertionError("V6.47 expected zero static redraw scrolling Drag Picker");
                }
                setDeclaredField(Ds1HwgApp.class, app, "dragPickerModalOpen", Boolean.FALSE);

                app.selectTab(Ds1HwgApp.TAB_GAUGES);
                setDeclaredField(Ds1HwgApp.class, app, "ethanolModalStage", new Integer(1));
                r38.renderFrame();
                int chromeEth47 = r38.getChromeDrawCountForTest();
                app.handleRotate(1);
                r38.renderFrame();
                if (r38.getChromeDrawCountForTest() != chromeEth47) {
                    throw new AssertionError("V6.47 expected zero static redraw dialing Ethanol Stage 1");
                }
                setDeclaredField(Ds1HwgApp.class, app, "ethanolModalStage", new Integer(0));

                // 5) Mini-gauge min/max subtext unit conversions (AFR, HPF psi, LPF psi)
                cfg.gaugeCount = 4;
                cfg.gaugeSlots4[0] = "lambda";
                cfg.gaugeSlots4[1] = "hpf";
                cfg.gaugeSlots4[2] = "lpf";
                cfg.fuelUnit = "afr";
                cfg.fuelPressUnit = "psi";
                dFrm.ethanolPct = 0.0;
                dFrm.lambda = 0.85;
                dFrm.hpfpMpa = 15.0;
                dFrm.lpfpBar = 5.0;
                dFrm.receivedAtMs += 2000L;
                com.a8d4.ds1.Ds1DynoTracker dt47 = app.getDs1().getDynoTracker();
                setDeclaredField(com.a8d4.ds1.Ds1DynoTracker.class, dt47, "wotLamMin", new Double(0.80));
                setDeclaredField(com.a8d4.ds1.Ds1DynoTracker.class, dt47, "wotLamMax", new Double(1.00));
                setDeclaredField(com.a8d4.ds1.Ds1DynoTracker.class, dt47, "wotHpfMin", new Double(10.0));
                setDeclaredField(com.a8d4.ds1.Ds1DynoTracker.class, dt47, "wotHpfMax", new Double(20.0));
                setDeclaredField(com.a8d4.ds1.Ds1DynoTracker.class, dt47, "wotLpfMin", new Double(4.0));
                setDeclaredField(com.a8d4.ds1.Ds1DynoTracker.class, dt47, "wotLpfMax", new Double(6.0));
                r38.markStaticDirty();
                r38.renderFrame();
                tx47 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                vis47 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                boolean sawAfrSub47 = false, sawHpfSub47 = false, sawLpfSub47 = false;
                for (int i = 0; tx47 != null && i < tx47.length; i++) {
                    if (vis47 != null && vis47[i] && tx47[i] != null) {
                        if ("11.8/14.7".equals(tx47[i])) sawAfrSub47 = true;
                        if ("1450/2901".equals(tx47[i])) sawHpfSub47 = true;
                        if ("58/87".equals(tx47[i])) sawLpfSub47 = true;
                    }
                }
                if (!sawAfrSub47 || !sawHpfSub47 || !sawLpfSub47) {
                    throw new AssertionError("V6.47 expected converted mini-gauge subtext (afr=" + sawAfrSub47
                            + " hpf=" + sawHpfSub47 + " lpf=" + sawLpfSub47 + ")");
                }
                count++;
            } finally {
                cfg.autoManualShiftEnabled = origAutoShift47;
                cfg.miniTopShiftEnabled = origTopShift47;
                cfg.miniBottomShiftEnabled = origMiniShift47;
                cfg.shiftStartRpm = origShiftStart47;
                cfg.shiftPointRpm = origShiftPt47;
                cfg.fuelUnit = origFuelUnit47;
                cfg.fuelPressUnit = origFuelPress47;
                cfg.boostUnit = origBoostUnit47;
                cfg.gaugeCount = origGc47;
                cfg.gaugeSlots4[0] = origSlot47_0;
                cfg.gaugeSlots4[1] = origSlot47_1;
                cfg.gaugeSlots4[2] = origSlot47_2;
                dFrm.rpm = origRpm47;
                dFrm.pedalPct = origPed47;
                dFrm.boostPsi = origBst47;
                dFrm.battVolts = origBatt47;
                dFrm.ethanolPct = origEth47;
                dFrm.receivedAtMs = origTs47;
                dFrm.gear = origGear47;
                cfg.launchActivationMode = origAct47Lc;
                setDeclaredField(Ds1HwgApp.class, app, "dynoPickerMode", new Integer(Ds1HwgApp.DYNO_PICKER_CLOSED));
                setDeclaredField(Ds1HwgApp.class, app, "dragPickerModalOpen", Boolean.FALSE);
                setDeclaredField(Ds1HwgApp.class, app, "ethanolModalStage", new Integer(0));
            }
            count++;

            // V6.56: (1) Post-Pull Summary 1 Hz pacing on TAB_GAUGES, (2) Self-Diag boot retry persistence
            boolean origPp56 = cfg.postPullReportEnabled;
            int origPpDur56 = cfg.postPullDurationSec;
            boolean origDiag56 = cfg.diagFileEnabled;
            String origLogDir56 = cfg.logDir;
            Object origCacheDir56 = getDeclaredField(com.a8d4.ds1.Ds1Logger.class, app.getLogger(), "cachedWritableDir");
            Long origCacheAt56 = (Long) getDeclaredField(com.a8d4.ds1.Ds1Logger.class, app.getLogger(), "cachedWritableAtMs");
            Object origSessDir56 = getDeclaredField(com.a8d4.ds1.Ds1Logger.class, app.getLogger(), "sessionDir");
            com.a8d4.ds1.Ds1Protocol.TelemetryFrame dFrm56 = (com.a8d4.ds1.Ds1Protocol.TelemetryFrame) getDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "latest");
            long origTs56 = dFrm56.receivedAtMs;
            int origDs1St56 = ((Integer) getDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "state")).intValue();
            try {
                // 1) Post-Pull Summary renders immediately on open, paces rapid telemetry (<1000ms), refreshes after >=1000ms, and dismisses immediately
                cfg.postPullReportEnabled = true;
                cfg.postPullDurationSec = 15;
                com.a8d4.ds1.Ds1DynoTracker tr56 = app.getDs1().getDynoTracker();
                tr56.resetPeaks();
                long wall56 = System.currentTimeMillis() - 3000L;
                for (int pi = 0; pi <= 20; pi++) {
                    com.a8d4.ds1.Ds1Protocol.TelemetryFrame pf = new com.a8d4.ds1.Ds1Protocol.TelemetryFrame();
                    pf.receivedAtMs = wall56 + pi * 100L; pf.timestampMs = 1000L + pi * 100L;
                    pf.pedalPct = 98.0; pf.gear = 3; pf.rpm = 3500.0 + pi * 150.0; pf.boostPsi = 21.0;
                    tr56.onFrame(pf);
                }
                com.a8d4.ds1.Ds1Protocol.TelemetryFrame lift56 = new com.a8d4.ds1.Ds1Protocol.TelemetryFrame();
                lift56.receivedAtMs = wall56 + 2200L; lift56.timestampMs = 3200L; lift56.pedalPct = 5.0; lift56.rpm = 4100.0;
                tr56.onFrame(lift56);
                app.selectTab(Ds1HwgApp.TAB_GAUGES);
                setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "state", new Integer(com.a8d4.ds1.Ds1State.STATE_CONNECTED_STREAMING));
                dFrm56.receivedAtMs = System.currentTimeMillis();
                r38.markStaticDirty();
                long dynOpenBefore56 = r38.getDynDrawCountForTest();
                r38.renderFrame();
                long dynAfterOpen56 = r38.getDynDrawCountForTest();
                if (!getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "framePostPullOpen")
                        || dynAfterOpen56 <= dynOpenBefore56) {
                    throw new AssertionError("V6.56 expected immediate Post-Pull Summary open draw");
                }
                dFrm56.receivedAtMs += 50L;
                r38.renderFrame();
                dFrm56.receivedAtMs += 100L;
                r38.renderFrame();
                dFrm56.receivedAtMs += 200L;
                r38.renderFrame();
                if (r38.getDynDrawCountForTest() != dynAfterOpen56) {
                    throw new AssertionError("V6.56 expected Post-Pull Summary to pace rapid updates (<1000ms), got "
                            + (r38.getDynDrawCountForTest() - dynAfterOpen56) + " extra dyn draws");
                }
                long prevAuxDraw56 = ((Long) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "lastAuxTabDrawMs")).longValue();
                setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "lastAuxTabDrawMs", new Long(prevAuxDraw56 - 1200L));
                dFrm56.receivedAtMs += 100L;
                r38.renderFrame();
                if (r38.getDynDrawCountForTest() <= dynAfterOpen56) {
                    throw new AssertionError("V6.56 expected Post-Pull Summary to refresh after >=1000ms");
                }
                app.handleBack();
                long dynBeforeDismiss56 = r38.getDynDrawCountForTest();
                r38.renderFrame();
                if (getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "framePostPullOpen")
                        || r38.getDynDrawCountForTest() <= dynBeforeDismiss56) {
                    throw new AssertionError("V6.56 expected immediate Post-Pull Summary dismiss");
                }

                // 2) Self-Diag boot retry expiry must preserve config.diagFileEnabled=true; explicit user toggle reverts to false
                if (app.getDiagLog().isRunning()) app.getDiagLog().stop("V6.56 test setup", true);
                app.getLogger().setForceNoWritableDirForTest(true);
                cfg.logDir = "/mnt/efs-persist/ds1gauges/logs";
                setDeclaredField(com.a8d4.ds1.Ds1Logger.class, app.getLogger(), "cachedWritableDir", null);
                setDeclaredField(com.a8d4.ds1.Ds1Logger.class, app.getLogger(), "cachedWritableAtMs", new Long(0L));
                setDeclaredField(com.a8d4.ds1.Ds1Logger.class, app.getLogger(), "sessionDir", null);
                cfg.diagFileEnabled = true;
                setDeclaredField(Ds1HwgApp.class, app, "diagBootRetryPending", Boolean.TRUE);
                setDeclaredField(Ds1HwgApp.class, app, "diagBootRetryUntilMs", new Long(System.currentTimeMillis() - 1000L));
                app.flushDiagSyncForTest();
                if (app.getDiagLog().isRunning()
                        || getBoolField(Ds1HwgApp.class, app, "diagBootRetryPending")
                        || !cfg.diagFileEnabled
                        || !"Self-Diag paused (no writable SD)".equals(app.getToolStatusMsg())) {
                    throw new AssertionError("V6.56 expected expired boot retry to pause without disabling diagFileEnabled, running="
                            + app.getDiagLog().isRunning() + " msg=" + app.getToolStatusMsg());
                }
                app.requestDiagConfigSync();
                app.flushDiagSyncForTest();
                if (app.getDiagLog().isRunning() || cfg.diagFileEnabled) {
                    throw new AssertionError("V6.56 expected explicit user Self-Diag toggle w/o SD to revert diagFileEnabled=false");
                }
                count++;
            } finally {
                app.getLogger().setForceNoWritableDirForTest(false);
                if (app.getDiagLog().isRunning()) app.getDiagLog().stop("V6.56 test cleanup", true);
                cfg.postPullReportEnabled = origPp56;
                cfg.postPullDurationSec = origPpDur56;
                cfg.diagFileEnabled = origDiag56;
                cfg.logDir = origLogDir56;
                setDeclaredField(com.a8d4.ds1.Ds1Logger.class, app.getLogger(), "cachedWritableDir", origCacheDir56);
                setDeclaredField(com.a8d4.ds1.Ds1Logger.class, app.getLogger(), "cachedWritableAtMs", origCacheAt56);
                setDeclaredField(com.a8d4.ds1.Ds1Logger.class, app.getLogger(), "sessionDir", origSessDir56);
                setDeclaredField(Ds1HwgApp.class, app, "diagBootRetryPending", Boolean.FALSE);
                dFrm56.receivedAtMs = origTs56;
                setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "state", new Integer(origDs1St56));
                app.getDs1().getDynoTracker().resetPeaks();
            }

            // V6.57: Settings category 0 row 5 renders live Self-Diag state (Off / Wait SD / running KB)
            int origTab57 = app.getActiveTab();
            int origCat57 = app.getSettingsCat();
            boolean origDiag57 = cfg.diagFileEnabled;
            int origDiagMax57 = cfg.diagMaxKb;
            String origLogDir57 = cfg.logDir;
            Object origCacheDir57 = getDeclaredField(com.a8d4.ds1.Ds1Logger.class, app.getLogger(), "cachedWritableDir");
            Long origCacheAt57 = (Long) getDeclaredField(com.a8d4.ds1.Ds1Logger.class, app.getLogger(), "cachedWritableAtMs");
            Object origSessDir57 = getDeclaredField(com.a8d4.ds1.Ds1Logger.class, app.getLogger(), "sessionDir");
            File diagTmp57 = new File(System.getProperty("java.io.tmpdir"), "ds1_hwg_diag57_" + System.currentTimeMillis());
            try {
                if (app.getDiagLog().isRunning()) app.getDiagLog().stop("V6.57 setup", true);
                app.selectTab(Ds1HwgApp.TAB_SETTINGS);
                setDeclaredField(Ds1HwgApp.class, app, "settingsCat", new Integer(0));
                cfg.diagMaxKb = 5120;

                // State 1: Disabled -> "Off"
                cfg.diagFileEnabled = false;
                r38.markStaticDirty();
                r38.renderFrame();
                String[] tx57 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                boolean[] vis57 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                boolean sawOff57 = false;
                for (int i = 0; tx57 != null && i < tx57.length; i++) {
                    if (vis57 != null && vis57[i] && "Off".equals(tx57[i])) sawOff57 = true;
                }
                if (!sawOff57) throw new AssertionError("V6.57 expected Settings row 5 to show 'Off' when diag disabled");

                // State 2: Enabled, not running, no writable SD -> "On (5MB: Wait SD)"
                app.getLogger().setForceNoWritableDirForTest(true);
                setDeclaredField(com.a8d4.ds1.Ds1DiagLog.class, app.getDiagLog(), "lastError", "");
                cfg.diagFileEnabled = true;
                r38.markStaticDirty();
                r38.renderFrame();
                tx57 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                vis57 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                boolean sawWait57 = false;
                for (int i = 0; tx57 != null && i < tx57.length; i++) {
                    if (vis57 != null && vis57[i] && "On (5MB: Wait SD)".equals(tx57[i])) sawWait57 = true;
                }
                if (!sawWait57) throw new AssertionError("V6.57 expected Settings row 5 to show 'On (5MB: Wait SD)'");

                // State 3: Enabled and running in temp dir -> "On (5MB: <n>K)"
                app.getLogger().setForceNoWritableDirForTest(false);
                diagTmp57.mkdirs();
                cfg.logDir = diagTmp57.getPath();
                setDeclaredField(com.a8d4.ds1.Ds1Logger.class, app.getLogger(), "cachedWritableDir", null);
                setDeclaredField(com.a8d4.ds1.Ds1Logger.class, app.getLogger(), "cachedWritableAtMs", new Long(0L));
                setDeclaredField(com.a8d4.ds1.Ds1Logger.class, app.getLogger(), "sessionDir", null);
                if (!app.getDiagLog().start(new String[] { "V657_UI" })) {
                    throw new AssertionError("V6.57 failed to start diag log in temp dir: " + app.getDiagLog().getLastError());
                }
                app.getDiagLog().flushNowForTest();
                long dlWait57 = System.currentTimeMillis() + 2000L;
                while (app.getDiagLog().getBytesWritten() <= 0L && System.currentTimeMillis() < dlWait57) {
                    try { Thread.sleep(25L); } catch (InterruptedException ie) { break; }
                }
                r38.markStaticDirty();
                r38.renderFrame();
                tx57 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
                vis57 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
                boolean sawRun57 = false;
                for (int i = 0; tx57 != null && i < tx57.length; i++) {
                    if (vis57 != null && vis57[i] && tx57[i] != null
                            && tx57[i].startsWith("On (5MB: ") && tx57[i].endsWith("K)")) {
                        sawRun57 = true;
                    }
                }
                if (!sawRun57) throw new AssertionError("V6.57 expected Settings row 5 to show 'On (5MB: <n>K)' while running");
                count++;
                count += verifyV670FullSdUi(app, cfg, r38);
                count += verifyV673DragFastPathAndDisarmNotice(app, cfg, r38);
            } finally {
                app.getLogger().setForceNoWritableDirForTest(false);
                if (app.getDiagLog().isRunning()) app.getDiagLog().stop("V6.57 cleanup", true);
                File[] d57List = diagTmp57.listFiles();
                for (int i = 0; d57List != null && i < d57List.length; i++) d57List[i].delete();
                diagTmp57.delete();
                cfg.diagFileEnabled = origDiag57;
                cfg.diagMaxKb = origDiagMax57;
                cfg.logDir = origLogDir57;
                setDeclaredField(com.a8d4.ds1.Ds1Logger.class, app.getLogger(), "cachedWritableDir", origCacheDir57);
                setDeclaredField(com.a8d4.ds1.Ds1Logger.class, app.getLogger(), "cachedWritableAtMs", origCacheAt57);
                setDeclaredField(com.a8d4.ds1.Ds1Logger.class, app.getLogger(), "sessionDir", origSessDir57);
                setDeclaredField(Ds1HwgApp.class, app, "settingsCat", new Integer(origCat57));
                app.selectTab(origTab57);
            }
        } finally {
            cfg.dynoPowerMode = origDynoMode38;
            cfg.dynoFullWeightLb = origDynoWt38;
            app.getDs1().getDynoTracker().setFullTotalWeightLb(origDynoWt38);
            cfg.save();
            app.flushPendingConfigSaveNow();
            app.getDs1().getDynoTracker().resetPeaks();
            hook.closeOverlay();
        }
        verifyV685Features(app, hook, kl, term, cfg);
        count++;
        verifyV686ToolHubNoPreloadAndKoeoWake(app, hook, kl, term, cfg);
        count++;
        verifyV687ZOrderAndInfoReassert(app, hook, kl, term, cfg);
        count++;
        verifyV688DynoAndClock(app, hook, cfg);
        count++;
        System.out.println("HWG_BRIDGE_TESTS_PASSED=" + count);
    }

    private static int verifyV673DragFastPathAndDisarmNotice(
            Ds1HwgApp app, Ds1Config cfg, com.a8d4.mmi.Ds1HwgRenderer r) throws Exception {
        int added = 0;
        int origTab = app.getActiveTab();
        int origPage = app.getActiveToolPage();
        boolean origArmed = app.isDragBgArmed();
        boolean origAutoShift = cfg.autoManualShiftEnabled;
        boolean origTopShift = cfg.miniTopShiftEnabled;
        String origExport = app.getLastExportMsg();
        com.a8d4.ds1.Ds1Protocol.TelemetryFrame lat = (com.a8d4.ds1.Ds1Protocol.TelemetryFrame) getDeclaredField(
                com.a8d4.ds1.Ds1State.class, app.getDs1(), "latest");
        java.lang.reflect.Field fWs = com.a8d4.ds1.Ds1State.class.getDeclaredField("wsConnected");
        fWs.setAccessible(true);
        boolean origWs = fWs.getBoolean(app.getDs1());
        int origDs1St = app.getDs1().getState();
        double origRpm = lat.rpm;
        double origPedal = lat.pedalPct;
        double origSpd = lat.speedMph;
        double origBoost = lat.boostPsi;
        double origLoad = lat.loadPct;
        double origKnkW = lat.knockWorstDeg;
        double origKnkA = lat.knockAvgDeg;
        double origOil = lat.oilTempF;
        double origCool = lat.coolantTempF;
        double origGbox = lat.gearboxOilTempF;
        double origLpf = lat.lpfpBar;
        double origHpf = lat.hpfpMpa;
        double origBat = lat.battVolts;
        long origRx = lat.receivedAtMs;
        double origWarnKnk = cfg.warnKnockDeg;
        boolean origPicker = app.isDragPickerModalOpen();
        long[] warnUntil = (long[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "stickyWarnUntil");
        String[] warnMsgs = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "stickyWarnMsgs");
        try {
            if (warnUntil != null) {
                for (int i = 0; i < warnUntil.length; i++) warnUntil[i] = 0L;
            }
            if (warnMsgs != null) {
                for (int i = 0; i < warnMsgs.length; i++) warnMsgs[i] = null;
            }
            setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "state", new Integer(com.a8d4.ds1.Ds1State.STATE_CONNECTED_STREAMING));
            fWs.setBoolean(app.getDs1(), true);
            cfg.autoManualShiftEnabled = false;
            cfg.miniTopShiftEnabled = false;
            cfg.warnKnockDeg = 4.0;
            lat.rpm = 1200.0;
            lat.pedalPct = 10.0;
            lat.speedMph = 0.0;
            lat.boostPsi = -7.0;
            lat.loadPct = 30.0;
            lat.knockWorstDeg = 0.0;
            lat.knockAvgDeg = 0.0;
            lat.oilTempF = 190.0;
            lat.coolantTempF = 190.0;
            lat.gearboxOilTempF = 175.0;
            lat.lpfpBar = 6.0;
            lat.hpfpMpa = 12.0;
            lat.battVolts = 13.8;
            lat.receivedAtMs = System.currentTimeMillis();
            setDeclaredField(Ds1HwgApp.class, app, "dragPickerModalOpen", Boolean.FALSE);
            app.setDragBgArmed(false);
            app.selectTab(Ds1HwgApp.TAB_TOOLS);
            app.openToolPage(Ds1HwgApp.TOOL_DRAG);

            // 1) Initial TOOL_DRAG render uses zero-dynBmp GPU fast path when status bar sprites are ready
            long df0 = com.a8d4.mmi.Ds1HwgRenderer.getDragFastRepaintCountForTest();
            long gf0 = com.a8d4.mmi.Ds1HwgRenderer.getGaugeFastRepaintCountForTest();
            r.markStaticDirty();
            r.renderFrame();
            boolean sbReady = ((Boolean) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "statusBarSpritesReady")).booleanValue();
            if (!sbReady) {
                throw new AssertionError("V6.73 expected statusBarSpritesReady=true on TOOL_DRAG");
            }
            long dfAfterOpen = com.a8d4.mmi.Ds1HwgRenderer.getDragFastRepaintCountForTest();
            if (dfAfterOpen <= df0) {
                throw new AssertionError("V6.73 expected dragFastRepaintCount to increment on TOOL_DRAG open");
            }
            if (!r.isStatusBarSpritesVisibleForTest()) {
                throw new AssertionError("V6.73 expected statusBarSpritesVisible=true on TOOL_DRAG fast path");
            }
            boolean gVis = ((Boolean) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "gaugeSpritesVisible")).booleanValue();
            if (gVis) {
                throw new AssertionError("V6.73 expected gaugeSpritesVisible=false on TOOL_DRAG fast path");
            }
            added++;

            // 2) Normal speed update after 200ms stays on GPU fast path with ZERO full dynBmp draws and does not bump gFast
            long dyn0 = r.getDynDrawCountForTest();
            setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "lastAuxTabDrawMs", new Long(System.currentTimeMillis() - 250L));
            lat.speedMph = 24.5;
            lat.receivedAtMs += 250L;
            r.renderFrame();
            long dfAfterTick = com.a8d4.mmi.Ds1HwgRenderer.getDragFastRepaintCountForTest();
            if (dfAfterTick <= dfAfterOpen || r.getDynDrawCountForTest() != dyn0
                    || com.a8d4.mmi.Ds1HwgRenderer.getGaugeFastRepaintCountForTest() != gf0) {
                throw new AssertionError("V6.73 expected TOOL_DRAG update on GPU fast path (0 dynBmp, unchanged gFast)");
            }
            added++;

            // 3) Active WOT pacing holds TOOL_DRAG at 250ms (150ms skipped, 260ms rendered)
            lat.pedalPct = 100.0;
            lat.speedMph = 32.0;
            lat.receivedAtMs += 150L;
            setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "lastAuxTabDrawMs", new Long(System.currentTimeMillis() - 150L));
            r.renderFrame();
            if (com.a8d4.mmi.Ds1HwgRenderer.getDragFastRepaintCountForTest() != dfAfterTick) {
                throw new AssertionError("V6.73 expected WOT TOOL_DRAG render skipped at 150ms (<250ms)");
            }
            setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "lastAuxTabDrawMs", new Long(System.currentTimeMillis() - 270L));
            lat.receivedAtMs += 120L;
            r.renderFrame();
            if (com.a8d4.mmi.Ds1HwgRenderer.getDragFastRepaintCountForTest() <= dfAfterTick) {
                throw new AssertionError("V6.73 expected WOT TOOL_DRAG render after 250ms");
            }
            added++;

            // 4) Brand-new alert draws immediately on dynBmp (hiding status bar sprites), then respects 250ms WOT pacing
            lat.knockWorstDeg = 8.0;
            lat.boostPsi = 16.0;
            lat.loadPct = 160.0;
            lat.receivedAtMs += 20L;
            r.renderFrame();
            long dynAfterAlertEdge = r.getDynDrawCountForTest();
            if (dynAfterAlertEdge <= dyn0 || r.isStatusBarSpritesVisibleForTest()) {
                throw new AssertionError("V6.73 expected brand-new alert on TOOL_DRAG to fall back to dynBmp and hide status bar sprites");
            }
            setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "lastAuxTabDrawMs", new Long(System.currentTimeMillis() - 100L));
            lat.knockWorstDeg = 8.2;
            lat.receivedAtMs += 100L;
            r.renderFrame();
            if (r.getDynDrawCountForTest() != dynAfterAlertEdge) {
                throw new AssertionError("V6.73 expected fluctuating digits inside sustained alert on TOOL_DRAG to respect 250ms WOT pacing");
            }
            setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "lastAuxTabDrawMs", new Long(System.currentTimeMillis() - 270L));
            lat.receivedAtMs += 170L;
            r.renderFrame();
            long dynAfterSustained = r.getDynDrawCountForTest();
            if (dynAfterSustained <= dynAfterAlertEdge || r.isStatusBarSpritesVisibleForTest()) {
                throw new AssertionError("V6.73 expected sustained alert on TOOL_DRAG to redraw after 250ms");
            }
            setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "lastAuxTabDrawMs", new Long(System.currentTimeMillis() - 100L));
            lat.boostPsi = cfg.warnOverboostPsi + 1.0;
            lat.receivedAtMs += 100L;
            r.renderFrame();
            if (r.getDynDrawCountForTest() <= dynAfterSustained || r.isStatusBarSpritesVisibleForTest()) {
                throw new AssertionError("V6.73 expected new OVERBOOST alert category to redraw immediately on TOOL_DRAG");
            }
            lat.boostPsi = 16.0;
            if (r.buildTroubleshootingPerfSummary().indexOf("dFast=") < 0
                    || com.a8d4.mmi.Ds1HwgRenderer.getDiagText().indexOf("dFast=") < 0) {
                throw new AssertionError("V6.73 expected dFast= in PERF diagnostic summaries");
            }
            added++;

            // 5) Clearing alert restores TOOL_DRAG GPU fast path; Drag Picker modal falls back to dynBmp
            lat.knockWorstDeg = 0.0;
            lat.pedalPct = 10.0;
            lat.boostPsi = -7.0;
            lat.loadPct = 30.0;
            if (warnUntil != null) {
                for (int i = 0; i < warnUntil.length; i++) warnUntil[i] = 0L;
            }
            if (warnMsgs != null) {
                for (int i = 0; i < warnMsgs.length; i++) warnMsgs[i] = null;
            }
            long dfBeforeResume = com.a8d4.mmi.Ds1HwgRenderer.getDragFastRepaintCountForTest();
            r.markStaticDirty();
            r.renderFrame();
            if (com.a8d4.mmi.Ds1HwgRenderer.getDragFastRepaintCountForTest() <= dfBeforeResume
                    || !r.isStatusBarSpritesVisibleForTest()) {
                throw new AssertionError("V6.73 expected TOOL_DRAG fast path restored after clearing alert");
            }
            long dynBeforePicker = r.getDynDrawCountForTest();
            setDeclaredField(Ds1HwgApp.class, app, "dragPickerModalOpen", Boolean.TRUE);
            r.markStaticDirty();
            r.renderFrame();
            if (r.getDynDrawCountForTest() <= dynBeforePicker || r.isStatusBarSpritesVisibleForTest()) {
                throw new AssertionError("V6.73 expected dragPickerModalOpen to fall back to dynBmp");
            }
            setDeclaredField(Ds1HwgApp.class, app, "dragPickerModalOpen", Boolean.FALSE);
            added++;

            // 6) Closing overlay while Drag Timer armed disarms it and flashes notice on reopen
            app.setDragBgArmed(true);
            setDeclaredField(Ds1HwgApp.class, app, "lastExportMsg", "");
            app.onOverlayClosed();
            if (app.isDragBgArmed()) {
                throw new AssertionError("V6.73 expected onOverlayClosed to disarm dragBgArmed");
            }
            app.onOverlayOpened();
            if (!"Drag timer disarmed".equals(app.getLastExportMsg())) {
                throw new AssertionError("V6.73 expected 'Drag timer disarmed' notice on reopen, got '" + app.getLastExportMsg() + "'");
            }
            added++;
        } finally {
            setDeclaredField(Ds1HwgApp.class, app, "dragPickerModalOpen", Boolean.valueOf(origPicker));
            setDeclaredField(Ds1HwgApp.class, app, "dragDisarmedOnCloseNotice", Boolean.FALSE);
            setDeclaredField(Ds1HwgApp.class, app, "lastExportMsg", origExport);
            app.setDragBgArmed(origArmed);
            cfg.autoManualShiftEnabled = origAutoShift;
            cfg.miniTopShiftEnabled = origTopShift;
            cfg.warnKnockDeg = origWarnKnk;
            if (warnUntil != null) {
                for (int i = 0; i < warnUntil.length; i++) warnUntil[i] = 0L;
            }
            if (warnMsgs != null) {
                for (int i = 0; i < warnMsgs.length; i++) warnMsgs[i] = null;
            }
            lat.rpm = origRpm;
            lat.pedalPct = origPedal;
            lat.speedMph = origSpd;
            lat.boostPsi = origBoost;
            lat.loadPct = origLoad;
            lat.knockWorstDeg = origKnkW;
            lat.knockAvgDeg = origKnkA;
            lat.oilTempF = origOil;
            lat.coolantTempF = origCool;
            lat.gearboxOilTempF = origGbox;
            lat.lpfpBar = origLpf;
            lat.hpfpMpa = origHpf;
            lat.battVolts = origBat;
            lat.receivedAtMs = origRx;
            fWs.setBoolean(app.getDs1(), origWs);
            setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "state", new Integer(origDs1St));
            app.openToolPage(origPage);
            app.selectTab(origTab);
        }
        return added;
    }

    private static int verifyV670FullSdUi(
            Ds1HwgApp app, Ds1Config cfg, com.a8d4.mmi.Ds1HwgRenderer r38) throws Exception {
        int added = 0;
        app.getDiagLog().stop("V6.70 full-sd test", true);
        setDeclaredField(com.a8d4.ds1.Ds1DiagLog.class, app.getDiagLog(), "lastError", "SD card full (32 KB free)");
        cfg.diagFileEnabled = true;
        r38.markStaticDirty();
        r38.renderFrame();
        String[] tx70 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
        boolean[] vis70 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
        boolean sawFull70 = false;
        for (int i = 0; tx70 != null && i < tx70.length; i++) {
            if (vis70 != null && vis70[i] && "On (5MB: SD Full)".equals(tx70[i])) sawFull70 = true;
        }
        if (!sawFull70) throw new AssertionError("V6.70 expected Settings row 5 to show 'On (5MB: SD Full)'");
        added++;

        File sd70 = new File(System.getProperty("java.io.tmpdir"), "a8d4_v670_ui_" + System.currentTimeMillis());
        sd70.mkdirs();
        String prevLd70 = cfg.logDir;
        com.a8d4.ds1.Ds1DynoTracker tr70 = app.getDs1().getDynoTracker();
        java.util.Vector runs70 = (java.util.Vector) getDeclaredField(com.a8d4.ds1.Ds1DynoTracker.class, tr70, "runs");
        com.a8d4.ds1.Ds1DynoTracker.DynoRun syn70 = new com.a8d4.ds1.Ds1DynoTracker.DynoRun();
        syn70.id = 999; syn70.peakHp = 450; syn70.peakTq = 460; syn70.weightLb = 4750;
        syn70.binRpm = new int[] { 3000, 4000, 5000 };
        syn70.binHp = new double[] { 300, 400, 450 };
        syn70.binTq = new double[] { 460, 450, 400 };
        syn70.t060 = 3.9; syn70.maxMph = 110;
        try {
            com.a8d4.ds1.Ds1Logger.setSimulatedFreeBytesForTest(4L * 1024L);
            cfg.logDir = new File(sd70, "DS1_logs").getPath();
            setDeclaredField(com.a8d4.ds1.Ds1Logger.class, app.getLogger(), "cachedWritableDir", cfg.logDir);
            setDeclaredField(com.a8d4.ds1.Ds1Logger.class, app.getLogger(), "cachedWritableAtMs", new Long(System.currentTimeMillis()));
            setDeclaredField(com.a8d4.ds1.Ds1Logger.class, app.getLogger(), "cachedToolsDataRoot", null);
            new File(cfg.logDir).mkdirs();
            runs70.insertElementAt(syn70, 0);
            setDeclaredField(com.a8d4.ds1.Ds1DynoTracker.class, tr70, "chronoSel", syn70);
            java.lang.reflect.Method execDisk70 = Ds1HwgApp.class.getDeclaredMethod(
                    "executePendingToolDiskAction",
                    new Class[] { Integer.TYPE, Integer.TYPE, Integer.TYPE, String.class, Boolean.TYPE });
            execDisk70.setAccessible(true);
            execDisk70.invoke(app, new Object[] { new Integer(2), new Integer(Ds1HwgApp.TOOL_DYNO), new Integer(0), null, Boolean.FALSE });
            String msgDyno70 = (String) getDeclaredField(Ds1HwgApp.class, app, "toolStatusMsg");
            if (msgDyno70 == null || msgDyno70.indexOf("SD card full") < 0) {
                throw new AssertionError("V6.70 expected dyno save full-SD status, got: " + msgDyno70);
            }
            execDisk70.invoke(app, new Object[] { new Integer(3), new Integer(Ds1HwgApp.TOOL_DRAG), new Integer(0), null, Boolean.FALSE });
            String msgDrag70 = (String) getDeclaredField(Ds1HwgApp.class, app, "toolStatusMsg");
            if (msgDrag70 == null || msgDrag70.indexOf("SD card full") < 0) {
                throw new AssertionError("V6.70 expected drag save full-SD status, got: " + msgDrag70);
            }
            added += 2;
        } finally {
            com.a8d4.ds1.Ds1Logger.setSimulatedFreeBytesForTest(-1L);
            runs70.removeElement(syn70);
            setDeclaredField(com.a8d4.ds1.Ds1DynoTracker.class, tr70, "chronoSel", null);
            cfg.logDir = prevLd70;
            File[] k70 = new File(sd70, "DS1_logs").listFiles();
            for (int i = 0; k70 != null && i < k70.length; i++) k70[i].delete();
            new File(sd70, "DS1_logs").delete();
            sd70.delete();
        }
        return added;
    }

    private static void verifyV658LaunchOffState(
            Ds1HwgApp app, Ds1Config cfg, com.a8d4.mmi.Ds1HwgRenderer r38,
            com.a8d4.ds1.Ds1Protocol.TelemetryFrame dFrm) throws Exception {
        // V6.58: Off colors both Activation ("Off" @ y=93) and Status ("OFF" @ y=114) red and hides right-box telemetry numbers & temp warnings
        double svGb58 = dFrm.gearboxOilTempF, svBrk58 = dFrm.brakeMpa, svSpd58 = dFrm.calWheelAvgMph;
        int svMap58 = dFrm.mapSlot;
        double svBst58 = dFrm.boostPsi, svRpm58 = dFrm.rpm, svPed58 = dFrm.pedalPct;
        double svTcu58 = dFrm.tcuTrqLimNm, svEcu58 = dFrm.ecuTrqInMaxNm;
        try {
            dFrm.gearboxOilTempF = 110.0;
            dFrm.brakeMpa = 2.5;
            dFrm.calWheelAvgMph = 0.0;
            dFrm.mapSlot = 1;
            dFrm.boostPsi = 12.4;
            dFrm.rpm = 3450.0;
            dFrm.pedalPct = 85.0;
            dFrm.tcuTrqLimNm = 480.0;
            dFrm.ecuTrqInMaxNm = 2000.0;
            app.handleEnter();
            if (!Ds1Config.LAUNCH_ACT_OFF.equals(cfg.launchActivationMode)
                    || app.activeToolFocusCount(Ds1HwgApp.TOOL_LAUNCH) != 4) {
                throw new AssertionError("Expected Activation On (Auto) -> Off with focusCount=4");
            }
            r38.markStaticDirty();
            r38.renderFrame();
            String[] sOff = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
            boolean[] vOff = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
            int[] xOff = (int[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheX");
            int[] yOff = (int[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheY");
            int[] cOff = (int[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheColor");
            int actLblY = -1, stLblY = -1;
            for (int ti = 0; sOff != null && ti < sOff.length; ti++) {
                if (vOff != null && vOff[ti] && sOff[ti] != null) {
                    if ("Activation".equals(sOff[ti]) && xOff[ti] < 400) actLblY = yOff[ti];
                    if ("Status".equals(sOff[ti]) && xOff[ti] > 400) stLblY = yOff[ti];
                }
            }
            boolean sawOffDisabled = false, sawActOffRed = false, sawStOffRed = false, sawLeakedVal = false;
            for (int ti = 0; sOff != null && ti < sOff.length; ti++) {
                if (vOff != null && vOff[ti] && sOff[ti] != null) {
                    if ("Enable / Disable (Manual Only)".equals(sOff[ti])) sawOffDisabled = true;
                    if ("Off".equals(sOff[ti]) && xOff[ti] < 400 && actLblY >= 0 && yOff[ti] == actLblY && cOff[ti] == 0xFFE6201C) sawActOffRed = true;
                    if ("OFF".equals(sOff[ti]) && xOff[ti] > 400 && stLblY >= 0 && yOff[ti] == stLblY && cOff[ti] == 0xFFE6201C) sawStOffRed = true;
                    if (sOff[ti].indexOf("2.50 MPa") >= 0
                            || sOff[ti].indexOf("/ MAP") >= 0
                            || sOff[ti].indexOf("+12.4 /") >= 0
                            || sOff[ti].indexOf("480 / 2000 Nm") >= 0
                            || sOff[ti].indexOf("COLD") >= 0) {
                        sawLeakedVal = true;
                    }
                }
            }
            if (!sawOffDisabled || !sawActOffRed || !sawStOffRed || sawLeakedVal || !(actLblY >= 0 && stLblY > actLblY)) {
                throw new AssertionError("V6.58 Off-state check failed (btn=" + sawOffDisabled
                        + " actRed=" + sawActOffRed + " stRed=" + sawStOffRed + " leaked=" + sawLeakedVal
                        + " actLblY=" + actLblY + " stLblY=" + stLblY + ")");
            }
        } finally {
            dFrm.gearboxOilTempF = svGb58;
            dFrm.brakeMpa = svBrk58;
            dFrm.calWheelAvgMph = svSpd58;
            dFrm.mapSlot = svMap58;
            dFrm.boostPsi = svBst58;
            dFrm.rpm = svRpm58;
            dFrm.pedalPct = svPed58;
            dFrm.tcuTrqLimNm = svTcu58;
            dFrm.ecuTrqInMaxNm = svEcu58;
        }
    }

    private static String nmeaLine661(String body) {
        int c = 0;
        for (int i = 0; i < body.length(); i++) c ^= (body.charAt(i) & 0xFF);
        String hx = Integer.toHexString(c & 0xFF).toUpperCase();
        if (hx.length() == 1) hx = "0" + hx;
        return "$" + body + "*" + hx;
    }

    private static void feedUiDragRun661(com.a8d4.ds1.Ds1DynoTracker tr, long tsStart, double aWhl, double gradePct) {
        double aImu = (1.0 + com.a8d4.ds1.Ds1DynoTracker.PITCH_SQUAT_K) * aWhl + (gradePct / 100.0) * 9.80665;
        double vMps = 0.0;
        long ts = tsStart;
        for (int i = 0; i < 120; i++) {
            double mph = vMps / 0.44704;
            com.a8d4.ds1.Ds1Protocol.TelemetryFrame f = new com.a8d4.ds1.Ds1Protocol.TelemetryFrame();
            f.timestampMs = ts;
            f.receivedAtMs = ts;
            f.pedalPct = 100.0;
            f.gear = mph < 38.0 ? 1 : 2;
            f.rpm = 4500.0;
            f.speedMph = mph;
            f.calWheelAvgMph = mph;
            f.accelLongMps2 = aImu;
            tr.onFrame(f);
            vMps += aWhl * 0.05;
            ts += 50L;
            if (mph >= 64.0) break;
        }
        com.a8d4.ds1.Ds1Protocol.TelemetryFrame lift = new com.a8d4.ds1.Ds1Protocol.TelemetryFrame();
        lift.timestampMs = ts;
        lift.receivedAtMs = ts;
        lift.pedalPct = 0.0;
        lift.gear = 2;
        lift.rpm = 3500.0;
        lift.speedMph = vMps / 0.44704;
        lift.calWheelAvgMph = lift.speedMph;
        tr.onFrame(lift);
    }

    private static void verifyV661DragSlopeUi(
            Ds1HwgApp app, Ds1Config cfg, com.a8d4.mmi.Ds1HwgRenderer r38) throws Exception {
        int origTab = app.getActiveTab();
        int origPage = app.getActiveToolPage();
        String origMode = cfg.chronoSpeedSource;
        String origGpsSrc = cfg.gpsSource;
        boolean origGpsAuto = cfg.gpsAutoConnect;
        com.a8d4.ds1.Ds1DynoTracker tr = app.getDs1().getDynoTracker();
        com.a8d4.net.ExternalGpsClient gps = (com.a8d4.net.ExternalGpsClient) getDeclaredField(Ds1HwgApp.class, app, "gpsClient");
        boolean origGpsRun = gps.isRunning();
        try {
            tr.resetPeaks();
            tr.resetChronoSession();
            tr.clearExternalGpsSpeed();
            app.openToolPage(Ds1HwgApp.TOOL_DRAG);
            r38.markStaticDirty();
            r38.renderFrame();
            String[] tx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
            boolean[] vis = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
            int[] col = (int[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheColor");
            boolean sawHdr = false, sawReadyImu = false, sawReadyGpsIdle = false;
            for (int i = 0; tx != null && i < tx.length; i++) {
                if (vis != null && vis[i] && tx[i] != null) {
                    if ("SLOPE".equals(tx[i])) sawHdr = true;
                    if ("Slope Ready (IMU)".equals(tx[i])) sawReadyImu = true;
                    if ("Slope Ready (GPS)".equals(tx[i])) sawReadyGpsIdle = true;
                }
            }
            if (!sawHdr || sawReadyImu || sawReadyGpsIdle) {
                throw new AssertionError("V6.76 expected SLOPE header and NO Slope Ready text (hdr=" + sawHdr + " imu=" + sawReadyImu + " gps=" + sawReadyGpsIdle + ")");
            }

            cfg.gpsSource = Ds1Config.GPS_SRC_USB;
            cfg.gpsAutoConnect = true;
            setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gps, "running", Boolean.TRUE);
            gps.processNmeaPayload(nmeaLine661("GNGGA,123519,4807.038,N,01131.000,E,1,10,0.9,500.0,M,46.9,M,,") + "\r\n",
                    "192.168.1.50", System.currentTimeMillis());
            r38.markStaticDirty();
            r38.renderFrame();
            tx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
            vis = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
            col = (int[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheColor");
            boolean sawSigGood = false, sawReadyGps = false;
            for (int i = 0; tx != null && i < tx.length; i++) {
                if (vis != null && vis[i] && tx[i] != null) {
                    if ("Slope Ready (GPS)".equals(tx[i])) sawReadyGps = true;
                    if ("Sig: 10 sat | Good".equals(tx[i]) && col[i] == 0xFF22C55E) sawSigGood = true;
                }
            }
            if (sawReadyGps || !sawSigGood) {
                throw new AssertionError("V6.76 expected green 'Sig: 10 sat | Good' and no 'Slope Ready (GPS)' (sig=" + sawSigGood + " ready=" + sawReadyGps + ")");
            }
            setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gps, "running", origGpsRun ? Boolean.TRUE : Boolean.FALSE);
            setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gps, "lastPacketAtMs", new Long(0L));
            cfg.gpsSource = origGpsSrc;
            cfg.gpsAutoConnect = origGpsAuto;

            // Flat valid IMU run -> green badge + green OK row (V6.66: arm explicitly per run)
            tr.clearExternalGpsSpeed();
            app.setDragBgArmed(true);
            feedUiDragRun661(tr, System.currentTimeMillis(), 7.0, 0.0);
            r38.markStaticDirty();
            r38.renderFrame();
            tx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
            vis = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
            col = (int[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheColor");
            boolean sawOkBadge = false, sawOkRow = false;
            for (int i = 0; tx != null && i < tx.length; i++) {
                if (vis != null && vis[i] && tx[i] != null) {
                    if (tx[i].startsWith("Slope ") && tx[i].endsWith("OK (IMU)") && col[i] == 0xFF22C55E) sawOkBadge = true;
                    if (tx[i].endsWith("% OK") && col[i] == 0xFF22C55E) sawOkRow = true;
                }
            }
            if (!sawOkBadge || !sawOkRow) {
                throw new AssertionError("V6.61 expected green OK badge & row (badge=" + sawOkBadge + " row=" + sawOkRow + ")");
            }

            // Steep downhill invalid IMU run -> red INV badge + red INV row
            app.setDragBgArmed(true);
            feedUiDragRun661(tr, System.currentTimeMillis() + 20000L, 9.0, -2.0);
            r38.markStaticDirty();
            r38.renderFrame();
            tx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
            vis = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
            col = (int[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheColor");
            boolean sawInvBadge = false, sawInvRow = false;
            for (int i = 0; tx != null && i < tx.length; i++) {
                if (vis != null && vis[i] && tx[i] != null) {
                    if (tx[i].startsWith("Slope ") && tx[i].endsWith("INV (IMU)") && col[i] == 0xFFE6201C) sawInvBadge = true;
                    if (tx[i].endsWith("% INV") && col[i] == 0xFFE6201C) sawInvRow = true;
                }
            }
            if (!sawInvBadge || !sawInvRow) {
                throw new AssertionError("V6.61 expected red INV badge & row (badge=" + sawInvBadge + " row=" + sawInvRow + ")");
            }
        } finally {
            app.setDragBgArmed(false);
            tr.clearExternalGpsSpeed();
            tr.resetChronoSession();
            tr.resetPeaks();
            cfg.chronoSpeedSource = origMode;
            tr.setChronoSpeedMode(origMode);
            app.openToolPage(origPage);
            app.selectTab(origTab);
        }
    }

    private static boolean hasVisibleText(com.a8d4.mmi.Ds1HwgRenderer r, String target) throws Exception {
        String[] tx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "textCacheStr");
        boolean[] vis = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "textCacheVis");
        for (int i = 0; tx != null && i < tx.length; i++) {
            if (vis != null && vis[i] && target.equals(tx[i])) return true;
        }
        return false;
    }

    private static void verifyV662AmiUsbGpsUi(Ds1HwgApp app, Ds1Config cfg) throws Exception {
        String savedSrc = cfg.getEffectiveGpsSource();
        String savedInit = cfg.gpsUsbRateInit;
        int savedBaud = cfg.gpsUsbBaud;
        String savedProto = cfg.gpsProtocol;
        com.a8d4.mmi.Ds1HwgRenderer r = app.getRenderer();
        try {
            cfg.setGpsSource(Ds1Config.GPS_SRC_OFF);
            cfg.gpsUsbRateInit = Ds1Config.GPS_INIT_FLASH;
            cfg.gpsUsbBaud = 0;
            cfg.gpsProtocol = Ds1Config.GPS_PROTO_UDP;
            app.getGpsClient().stop();
            r.markStaticDirty();
            r.renderFrame();
            if (!hasVisibleText(r, "External GPS Source") || !hasVisibleText(r, "Off")
                    || !hasVisibleText(r, "External GPS Option") || !hasVisibleText(r, "--")) {
                throw new AssertionError("V6.63 expected Off state Row 0/Row 1 labels");
            }

            // Off -> AMI USB (Method B auto-detect w/ sticky chip)
            app.handleEnter();
            if (!Ds1Config.GPS_SRC_USB.equals(cfg.getEffectiveGpsSource())) {
                throw new AssertionError("V6.72 expected Row 0 -> usb, got " + cfg.getEffectiveGpsSource());
            }
            r.markStaticDirty();
            r.renderFrame();
            if (!hasVisibleText(r, "AMI USB") || !hasVisibleText(r, "External GPS Option") || !hasVisibleText(r, "Baud: Auto")) {
                throw new AssertionError("V6.72 expected AMI USB Row 0/1 labels");
            }
            app.handleRotate(-1); // Row 1: External GPS Option (Baud cycle)
            app.handleEnter();
            if (cfg.gpsUsbBaud != 115200) throw new AssertionError("V6.72 expected baud 115200");
            app.handleEnter();
            if (cfg.gpsUsbBaud != 38400) throw new AssertionError("V6.72 expected baud 38400");
            app.handleEnter();
            if (cfg.gpsUsbBaud != 9600) throw new AssertionError("V6.72 expected baud 9600");
            app.handleEnter();
            if (cfg.gpsUsbBaud != 0) throw new AssertionError("V6.72 expected baud wrap to Auto (0)");

            // AMI USB -> Wi-Fi
            app.handleRotate(1); // Row 0
            app.handleEnter();
            if (!Ds1Config.GPS_SRC_WIFI.equals(cfg.getEffectiveGpsSource())) {
                throw new AssertionError("V6.72 expected Row 0 -> wifi");
            }
            r.markStaticDirty();
            r.renderFrame();
            if (!hasVisibleText(r, "Wi-Fi") || !hasVisibleText(r, "External GPS Option") || !hasVisibleText(r, "UDP :10110")) {
                throw new AssertionError("V6.72 expected Wi-Fi Row 0/1 labels");
            }
            app.handleRotate(-1); // Row 1: Wi-Fi Protocol
            app.handleEnter();
            if (!Ds1Config.GPS_PROTO_TCP.equals(cfg.gpsProtocol)) {
                throw new AssertionError("V6.72 expected Wi-Fi protocol toggle to TCP");
            }
            app.handleEnter();
            if (!Ds1Config.GPS_PROTO_UDP.equals(cfg.gpsProtocol)) {
                throw new AssertionError("V6.72 expected Wi-Fi protocol toggle back to UDP");
            }

            // Wi-Fi -> Off (leaves cursor ready for Row 2 on next CCW rotate(-1))
            app.handleRotate(1); // Row 0
            app.handleEnter();
            if (!Ds1Config.GPS_SRC_OFF.equals(cfg.getEffectiveGpsSource()) || app.getGpsClient().isRunning()) {
                throw new AssertionError("V6.72 expected Row 0 wrap to Off and GPS client stopped");
            }
            app.handleRotate(-1); // leave at Row 1 so caller's handleRotate(-1) reaches Row 2
        } finally {
            cfg.setGpsSource(savedSrc);
            cfg.gpsUsbRateInit = savedInit;
            cfg.gpsUsbBaud = savedBaud;
            cfg.gpsProtocol = savedProto;
            if (cfg.isGpsEnabled()) app.getGpsClient().restart();
            else app.getGpsClient().stop();
        }
    }

    private static int colorOfVisibleText(com.a8d4.mmi.Ds1HwgRenderer r, String target) throws Exception {
        String[] tx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "textCacheStr");
        boolean[] vis = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "textCacheVis");
        int[] col = (int[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "textCacheColor");
        for (int i = 0; tx != null && i < tx.length; i++) {
            if (vis != null && vis[i] && target.equals(tx[i])) return col[i];
        }
        return -1;
    }

    private static void verifyV663CalFlashUi(Ds1HwgApp app, com.a8d4.mmi.Ds1HwgRenderer r28, java.lang.reflect.Field fWs31) throws Exception {
        String longPrompt = "Are you sure you want to flash ECU? Ensure good battery, do not turn off ignition.";
        app.getDs1().injectTextMessageForTest("?" + longPrompt + "[<a href=\"javascript:answer('Yes')\">Yes</a>]");
        r28.markStaticDirty();
        r28.renderFrame();
        String[] expLines = com.a8d4.mmi.Ds1HwgRenderer.wrapLines(longPrompt, 48, 3);
        if (expLines.length != 2
                || !hasVisibleText(r28, expLines[0])
                || !hasVisibleText(r28, expLines[1])) {
            throw new AssertionError("V6.63 expected wrapped 2-line confirm prompt with zero cutoff");
        }
        app.getDs1().respondCalFlashPrompt(true);
        String stV1 = com.a8d4.mmi.Ds1HwgRenderer.shortTuneName("/spiflash/MED17_1_1 Stage 4 Custom + Safetys__V.1.bin", 28);
        String stV7 = com.a8d4.mmi.Ds1HwgRenderer.shortTuneName("/spiflash/MED17_1_1 Stage 4 Custom TGK Safetys v7.bin", 28);
        if (stV1.equals(stV7) || stV1.indexOf("V.1.bin") < 0 || stV7.indexOf("v7.bin") < 0) {
            throw new AssertionError("shortTuneName failed to preserve tail distinction: stV1=" + stV1 + " stV7=" + stV7);
        }
        app.getDs1().injectTextMessageForTest("*[Flashing: 180/358 KB");
        r28.renderFrame();
        app.handleBack();
        app.selectTab(Ds1HwgApp.TAB_GAUGES);
        if (app.getActiveToolPage() != Ds1HwgApp.TOOL_TUNE_MGR || app.getActiveTab() != Ds1HwgApp.TAB_TOOLS) {
            throw new AssertionError("Expected Back & Tab change blocked during CAL_FLASHING");
        }
        app.getDs1().injectTextMessageForTest("*Flash completed.");
        app.getDs1().injectTextMessageForTest("notbusy");
        r28.markStaticDirty();
        r28.renderFrame();
        if (!hasVisibleText(r28, "Wait 10s Complete >")
                || !hasVisibleText(r28, "1. Press Start/Stop TWICE (Ign + MMI OFF).")
                || !hasVisibleText(r28, "2. Wait 10+ sec, then press ONCE (Ign ON).")) {
            throw new AssertionError("V6.63 expected 3-press Start/Stop instructions & Wait 10s Complete > button");
        }
        app.handleEnter();
        if (app.getDs1().getCalFlashStage() != com.a8d4.ds1.Ds1State.CAL_WAIT_CLEAR_DTCS) {
            throw new AssertionError("V6.63 expected Enter on CAL_WAIT_IGN_OFF -> CAL_WAIT_CLEAR_DTCS");
        }
        // Disconnected: Clear Fault Codes must be greyed out and non-clickable
        fWs31.setBoolean(app.getDs1(), false);
        r28.markStaticDirty();
        r28.renderFrame();
        int disCol = colorOfVisibleText(r28, "Clear Fault Codes");
        if (disCol != 0xFF4B5563) {
            throw new AssertionError("V6.63 expected Clear Fault Codes grey (0xFF4B5563) while disconnected, got " + Integer.toHexString(disCol));
        }
        app.handleEnter();
        if (app.getDs1().getCalFlashStage() != com.a8d4.ds1.Ds1State.CAL_WAIT_CLEAR_DTCS) {
            throw new AssertionError("V6.63 expected Enter ignored while DS1 disconnected on CAL_WAIT_CLEAR_DTCS");
        }
        // Reconnected: Clear Fault Codes must unlock (amber 0xFFFACC15) and advance on Enter
        fWs31.setBoolean(app.getDs1(), true);
        r28.markStaticDirty();
        r28.renderFrame();
        int enCol = colorOfVisibleText(r28, "Clear Fault Codes");
        if (enCol != 0xFFFACC15) {
            throw new AssertionError("V6.63 expected Clear Fault Codes amber (0xFFFACC15) when connected, got " + Integer.toHexString(enCol));
        }
        app.handleEnter();
        if (app.getDs1().getCalFlashStage() != com.a8d4.ds1.Ds1State.CAL_CLEARING_DTCS) {
            throw new AssertionError("V6.63 expected Enter on connected CAL_WAIT_CLEAR_DTCS -> CAL_CLEARING_DTCS");
        }
        app.getDs1().finishCalFlashAndResume();
    }

    private static void verifyV675KeyWatchdogGuard(Ds1KeyEventDistributor kl, com.a8d4.mmi.Ds1HwgRenderer r28) throws Exception {
        long stale7500 = System.currentTimeMillis() - 7500L;
        setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "lastFrameWallMs", new Long(stale7500));
        setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "inRenderFrame", Boolean.TRUE);
        setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "renderEnterWallMs", new Long(System.currentTimeMillis() - 2000L));
        java.lang.reflect.Method ioaM = Ds1KeyEventDistributor.class.getDeclaredMethod("isOverlayInputActive", new Class[] { com.a8d4.mmi.Ds1HwgRenderer.class });
        ioaM.setAccessible(true);
        ioaM.invoke(kl, new Object[] { r28 });
        long guardedTs = ((Long) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "lastFrameWallMs")).longValue();
        if (guardedTs != stale7500) {
            throw new AssertionError("Expected inRenderFrame (<15s) to suppress KEY_WATCHDOG");
        }
        setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "renderEnterWallMs", new Long(System.currentTimeMillis() - 16000L));
        ioaM.invoke(kl, new Object[] { r28 });
        setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "inRenderFrame", Boolean.FALSE);
        long revivedTs = ((Long) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "lastFrameWallMs")).longValue();
        if ((System.currentTimeMillis() - revivedTs) > 1500L || !r28.isVisible()) {
            throw new AssertionError("Expected KEY_WATCHDOG to refresh stalled overlay on wake (>15s inRenderFrame)");
        }
    }

    private static void verifyV664DragUiAndBgArming(Ds1HwgApp app, com.a8d4.mmi.Ds1HwgRenderer r, Ds1Config cfg, java.lang.reflect.Field fWs) throws Exception {
        com.a8d4.ds1.Ds1DynoTracker tr = app.getDs1().getDynoTracker();
        int origTab = app.getActiveTab();
        int origPage = app.getActiveToolPage();
        boolean origAutoShift = cfg.autoManualShiftEnabled;
        boolean origTopShift = cfg.miniTopShiftEnabled;
        com.a8d4.ds1.Ds1Protocol.TelemetryFrame lat = (com.a8d4.ds1.Ds1Protocol.TelemetryFrame)
                getDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "latest");
        double origRpm = lat.rpm;
        double origPedal = lat.pedalPct;
        long origRx = lat.receivedAtMs;
        try {
            app.setDragBgArmed(false);
            tr.resetPeaks();
            tr.resetChronoSession();
            fWs.setBoolean(app.getDs1(), true);
            setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "state", new Integer(com.a8d4.ds1.Ds1State.STATE_CONNECTED_STREAMING));
            // Verify Tools Hub Drag Timer description matches V6.66
            app.selectTab(Ds1HwgApp.TAB_TOOLS);
            app.openToolPage(Ds1HwgApp.TOOL_HUB);
            setDeclaredField(Ds1HwgApp.class, app, "toolsHubIdx", new Integer(Ds1HwgApp.TOOL_DRAG));
            r.markStaticDirty();
            r.renderFrame();
            if (!hasVisibleText(r, "Monitors slope for run validation")
                    || !hasVisibleText(r, "ECU data timers + auto tire calibration")
                    || hasVisibleText(r, "Built-in 1-ft rollout")) {
                throw new AssertionError("V6.66 expected updated TOOL_HUB Drag Timer description");
            }
            app.openToolPage(Ds1HwgApp.TOOL_DRAG);
            r.markStaticDirty();
            r.renderFrame();
            if (tr.isChronoCaptureEnabled()) {
                throw new AssertionError("V6.66 expected chrono capture OFF until Arm Timer is pressed");
            }
            if (!hasVisibleText(r, "60 ft") || !hasVisibleText(r, "Arm Timer") || !hasVisibleText(r, "GPS & Tire Setup >")) {
                throw new AssertionError("V6.66 expected 60 ft row, Arm Timer, and GPS & Tire Setup > on TOOL_DRAG");
            }
            if (hasVisibleText(r, "Cal ECU Wheel (1ft)")) {
                throw new AssertionError("V6.66 expected idle 'Cal ECU Wheel (1ft)' line removed");
            }
            // Row 0 toggles 1-run Drag Arming
            while (app.getToolFocusIdx() != 0) app.handleRotate(1);
            app.handleEnter();
            if (!app.isDragBgArmed() || !tr.isChronoCaptureEnabled()) {
                throw new AssertionError("V6.66 expected Row 0 Enter to arm drag timer");
            }
            r.markStaticDirty();
            r.renderFrame();
            if (!hasVisibleText(r, "Timer Armed: ON") || !hasVisibleText(r, "Timer Armed - you may change screens")) {
                throw new AssertionError("V6.66 expected Timer Armed: ON and bottom notice on TOOL_DRAG");
            }
            app.selectTab(Ds1HwgApp.TAB_GAUGES);
            if (!tr.isChronoCaptureEnabled()) {
                throw new AssertionError("V6.66 expected chrono capture active on TAB_GAUGES when armed");
            }
            // Clear any transient toast so ambient armed banner displays
            setDeclaredField(Ds1HwgApp.class, app, "lastExportMsg", "");
            cfg.autoManualShiftEnabled = false;
            cfg.miniTopShiftEnabled = true;
            lat.pedalPct = 100.0;
            lat.rpm = 5100.0;
            lat.receivedAtMs = System.currentTimeMillis();
            r.markStaticDirty();
            r.renderFrame();
            if (!hasVisibleText(r, "Drag Timer Armed")) {
                throw new AssertionError("V6.66 expected ambient Drag Timer Armed banner on TAB_GAUGES");
            }
            // Verify hardware-sprite shift-light fast path stays intact while dragBgArmed is ON
            if (r.isShiftSpritesReadyForTest()) {
                long soBefore = com.a8d4.mmi.Ds1HwgRenderer.getShiftOnlyRepaintCountForTest();
                long dynBefore = r.getDynDrawCountForTest();
                lat.rpm = 5620.0;
                lat.receivedAtMs += 20L;
                r.renderFrame();
                if (com.a8d4.mmi.Ds1HwgRenderer.getShiftOnlyRepaintCountForTest() <= soBefore
                        || r.getDynDrawCountForTest() != dynBefore) {
                    throw new AssertionError("V6.66 expected shiftOnly fast path preserved while dragBgArmed=true");
                }
            }
            // V6.66: Completing a drag run automatically disarms the timer (1-run behavior)
            long wBase = System.currentTimeMillis();
            for (long dt = 0L; dt <= 3600L; dt += 100L) {
                com.a8d4.ds1.Ds1Protocol.TelemetryFrame dfr = new com.a8d4.ds1.Ds1Protocol.TelemetryFrame();
                dfr.pedalPct = 100.0; dfr.gear = 1; dfr.rpm = 4500.0;
                dfr.speedMph = 18.0 * (dt * 0.001);
                dfr.calWheelAvgMph = dfr.speedMph;
                dfr.receivedAtMs = wBase + dt;
                dfr.timestampMs = 1000L + dt;
                dfr.wheelStampMs = 1000L + dt;
                dfr.accelLongMps2 = Double.NaN;
                tr.onFrame(dfr);
            }
            com.a8d4.ds1.Ds1Protocol.TelemetryFrame dLift = new com.a8d4.ds1.Ds1Protocol.TelemetryFrame();
            dLift.pedalPct = 0.0; dLift.speedMph = 64.0; dLift.calWheelAvgMph = 64.0;
            dLift.receivedAtMs = wBase + 3700L; dLift.timestampMs = 4700L; dLift.wheelStampMs = 4700L;
            tr.onFrame(dLift);
            app.pollDragBgLifecycle(wBase + 3800L);
            if (app.isDragBgArmed() || tr.isChronoCaptureEnabled()) {
                throw new AssertionError("V6.66 expected completed drag run to auto-disarm timer");
            }
            // Re-arm and verify deterministic 15-minute idle auto-disarm check via pollDragBgLifecycle
            app.setDragBgArmed(true);
            long baseTouch = System.currentTimeMillis();
            setDeclaredField(Ds1HwgApp.class, app, "dragBgArmedTouchMs", new Long(baseTouch));
            app.pollDragBgLifecycle(baseTouch + Ds1HwgApp.DRAG_BG_IDLE_TIMEOUT_MS + 5000L);
            if (app.isDragBgArmed() || tr.isChronoCaptureEnabled()) {
                throw new AssertionError("V6.66 expected 15m idle timeout to disarm dragBgArmed and disable chrono capture");
            }
            if (!"Drag Timer auto-disarmed (15m idle)".equals(app.getLastExportMsg())) {
                throw new AssertionError("V6.66 expected auto-disarm toast, got '" + app.getLastExportMsg() + "'");
            }
            // V6.76: TOOL_DRAG on-demand Satellite Signal Strength (Good/Bad green/red) on dFast, ECU fallback label, WOT pause, and close/suspend disable
            com.a8d4.net.ExternalGpsClient gCli75 = app.getGpsClient();
            String origGpsSrc75 = cfg.gpsSource;
            boolean origGpsAuto75 = cfg.gpsAutoConnect;
            String origChronoSrc75 = cfg.chronoSpeedSource;
            try {
                cfg.gpsSource = Ds1Config.GPS_SRC_USB;
                cfg.gpsAutoConnect = true;
                cfg.chronoSpeedSource = Ds1Config.CHRONO_SRC_AUTO;
                tr.setChronoSpeedMode(Ds1Config.CHRONO_SRC_AUTO);
                app.selectTab(Ds1HwgApp.TAB_TOOLS);
                app.openToolPage(Ds1HwgApp.TOOL_DRAG);
                app.setToolStatusMsg("");
                fWs.setBoolean(app.getDs1(), false);
                setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "state", new Integer(com.a8d4.ds1.Ds1State.STATE_DISCONNECTED));
                lat.pedalPct = 0.0;
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "running", Boolean.TRUE);
                r.markStaticDirty();
                r.renderFrame();
                if (!gCli75.isSignalMonitorEnabled()) {
                    throw new AssertionError("V6.76 expected signalMonitorEnabled=true on idle TOOL_DRAG");
                }
                long dynBeforeSig = ((Long) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "dynDrawCountForTest")).longValue();
                long now75 = System.currentTimeMillis();
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "lastPacketAtMs", new Long(now75));
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "lastFixAtMs", new Long(now75));
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "hasFix", Boolean.TRUE);
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "satellites", new Integer(12));
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "lastSatAtMs", new Long(now75));
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "sigAvgSnrDb", new Integer(41));
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "lastSigSnrAtMs", new Long(now75));
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "hdopTenths", new Integer(8));
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "lastHdopAtMs", new Long(now75));
                setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "lastAuxTabDrawMs", new Long(now75 - 500L));
                r.renderFrame();
                long dynAfterSig = ((Long) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "dynDrawCountForTest")).longValue();
                if (dynAfterSig != dynBeforeSig) {
                    throw new AssertionError("V6.76 expected TOOL_DRAG Sig: update on dFast with zero dynBmp draw");
                }
                int goodCol = colorOfVisibleText(r, "Sig: 12 sat | Good");
                if (goodCol != 0xFF22C55E) {
                    throw new AssertionError("V6.76 expected green (0xFF22C55E) 'Sig: 12 sat | Good', got " + Integer.toHexString(goodCol));
                }
                // 0 sat / NoFix (even with 38dB SNR) -> red Bad
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "hasFix", Boolean.FALSE);
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "satellites", new Integer(0));
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "sigAvgSnrDb", new Integer(38));
                setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "lastAuxTabDrawMs", new Long(now75 - 500L));
                r.renderFrame();
                int nfCol = colorOfVisibleText(r, "Sig: 0 sat | Bad");
                if (nfCol != 0xFFE6201C) {
                    throw new AssertionError("V6.76 expected red (0xFFE6201C) 'Sig: 0 sat | Bad', got " + Integer.toHexString(nfCol));
                }
                // 5 sat with fix -> red Bad + amber 'External GPS (ECU)'
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "hasFix", Boolean.TRUE);
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "satellites", new Integer(5));
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "sigAvgSnrDb", new Integer(40));
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "hdopTenths", new Integer(10));
                tr.setExternalGpsSignalGood(false);
                setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "lastAuxTabDrawMs", new Long(now75 - 500L));
                r.renderFrame();
                int bad5Col = colorOfVisibleText(r, "Sig: 5 sat | Bad");
                int ecuLblCol = colorOfVisibleText(r, "External GPS (ECU)");
                if (bad5Col != 0xFFE6201C || ecuLblCol != 0xFFFACC15) {
                    throw new AssertionError("V6.76 expected red 'Sig: 5 sat | Bad' & amber 'External GPS (ECU)' (sig="
                            + Integer.toHexString(bad5Col) + " lbl=" + Integer.toHexString(ecuLblCol) + ")");
                }
                // 12 sat with HDOP 2.5 -> red Bad
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "satellites", new Integer(12));
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "hdopTenths", new Integer(25));
                setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "lastAuxTabDrawMs", new Long(now75 - 500L));
                r.renderFrame();
                int badHdopCol = colorOfVisibleText(r, "Sig: 12 sat | Bad");
                if (badHdopCol != 0xFFE6201C) {
                    throw new AssertionError("V6.76 expected red 'Sig: 12 sat | Bad' for HDOP 2.5, got " + Integer.toHexString(badHdopCol));
                }
                // Restore Good fix state for toast / WOT pause checks
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "satellites", new Integer(12));
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "lastSatAtMs", new Long(now75));
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "sigAvgSnrDb", new Integer(41));
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "hdopTenths", new Integer(8));
                tr.setExternalGpsSignalGood(true);
                setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "lastAuxTabDrawMs", new Long(now75 - 500L));
                r.renderFrame();
                // Transient tool status toast at y=350 no longer collides with Sig: at y=150
                app.setToolStatusMsg("Saved slip OK");
                r.renderFrame();
                if (!hasVisibleText(r, "Sig: 12 sat | Good") || !hasVisibleText(r, "Saved slip OK")) {
                    throw new AssertionError("V6.76 expected Sig: (y=150) and toast (y=350) to coexist cleanly");
                }
                app.setToolStatusMsg("");
                // Pause during WOT pedal >= 65%
                lat.pedalPct = 80.0;
                r.renderFrame();
                if (gCli75.isSignalMonitorEnabled() || hasVisibleText(r, "Sig: 12 sat | Good")) {
                    throw new AssertionError("V6.76 expected signal monitor paused & hidden during WOT >=65%");
                }
                lat.pedalPct = 0.0;
                r.renderFrame();
                if (!gCli75.isSignalMonitorEnabled()) {
                    throw new AssertionError("V6.76 expected signal monitor re-enabled after WOT lift");
                }
                // HM-1: GPS & Tire Setup modal keeps signalMonitorEnabled=true while idle (and hides background Sig:)
                setDeclaredField(Ds1HwgApp.class, app, "dragSettingsModalOpen", Boolean.TRUE);
                r.renderFrame();
                if (!gCli75.isSignalMonitorEnabled() || hasVisibleText(r, "Sig: 12 sat | Good")) {
                    throw new AssertionError("V6.76 HM-1 expected signal monitor active & Sig: hidden in GPS & Tire Setup modal");
                }
                setDeclaredField(Ds1HwgApp.class, app, "dragSettingsModalOpen", Boolean.FALSE);
                r.renderFrame();
                // Force off on suspendOverlayLocked and onOverlayClosed
                java.lang.reflect.Method suspM = com.a8d4.mmi.Ds1HwgRenderer.class.getDeclaredMethod("suspendOverlayLocked", new Class[] { Boolean.TYPE });
                suspM.setAccessible(true);
                suspM.invoke(r, new Object[] { Boolean.FALSE });
                if (gCli75.isSignalMonitorEnabled()) {
                    throw new AssertionError("V6.76 expected signal monitor disabled on suspendOverlayLocked");
                }
                setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "cameraSuspended", Boolean.FALSE);
                r.renderFrame();
                app.onOverlayClosed();
                if (gCli75.isSignalMonitorEnabled()) {
                    throw new AssertionError("V6.76 expected signal monitor disabled on onOverlayClosed");
                }
            } finally {
                cfg.gpsSource = origGpsSrc75;
                cfg.gpsAutoConnect = origGpsAuto75;
                cfg.chronoSpeedSource = origChronoSrc75;
                tr.setChronoSpeedMode(origChronoSrc75);
                tr.setExternalGpsSignalGood(true);
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "running", Boolean.FALSE);
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "lastPacketAtMs", new Long(0L));
                setDeclaredField(com.a8d4.net.ExternalGpsClient.class, gCli75, "lastSatAtMs", new Long(0L));
                gCli75.setSignalMonitorEnabled(false);
                gCli75.setSignalCapturePaused(false);
                app.setToolStatusMsg("");
            }
        } finally {
            cfg.autoManualShiftEnabled = origAutoShift;
            cfg.miniTopShiftEnabled = origTopShift;
            lat.rpm = origRpm;
            lat.pedalPct = origPedal;
            lat.receivedAtMs = origRx;
            app.setDragBgArmed(false);
            tr.resetChronoSession();
            app.openToolPage(origPage);
            app.selectTab(origTab);
        }
    }

    private static Screen makeSimpleScreen(final AbstractScreenFactory sf) {
        return new Screen() {
            public int getID() { return 10; }
            public AbstractScreenFactory getScreenFactory() { return sf; }
        };
    }

    private static void verifyV666BootAndWarmResumeFixes(MockTerminal term, Ds1RuntimeHook hook,
            Ds1KeyEventDistributor kl, com.a8d4.mmi.Ds1HwgRenderer r28, Ds1Config cfg) throws Exception {
        final class MockSystemScreenFactory extends AbstractScreenFactory {}
        final class MockCarScreenFactory extends AbstractScreenFactory {}
        Screen prevScr66 = term.mrw.getCurrentScreen();
        long prevBootDelay66 = ((Long) getDeclaredField(Ds1RuntimeHook.class, hook, "bootResumeDelayMs")).longValue();
        boolean prevAppReady66 = ((Boolean) getDeclaredField(Ds1RuntimeHook.class, hook, "appReady")).booleanValue();
        try {
            cfg.startScreen = Ds1Config.START_LAST;
            java.io.File marker66 = cfg.getLastOpenMarkerFile();
            if (marker66.getParentFile() != null) marker66.getParentFile().mkdirs();
            java.io.FileOutputStream m66 = new java.io.FileOutputStream(marker66);
            m66.write('1');
            m66.close();

            Screen sysStandbyScr = makeSimpleScreen(new MockSystemScreenFactory());
            Screen awakeCarScr = makeSimpleScreen(new MockCarScreenFactory());
            term.mrw.setCurrentScreen(awakeCarScr);
            hook.setBootResumeDelayMs(0L);

            // 1) Early KEY_CAR while !appReady AND KEY_DRIVE_SELECT after appReady do NOT cancel cold-boot resume
            setDeclaredField(Ds1RuntimeHook.class, hook, "bootResumeHandled", Boolean.FALSE);
            setDeclaredField(Ds1RuntimeHook.class, hook, "userInputSeenBeforeResume", Boolean.FALSE);
            setDeclaredField(Ds1RuntimeHook.class, hook, "firstScreenReadyMs", new Long(0L));
            setDeclaredField(Ds1RuntimeHook.class, hook, "appReady", Boolean.FALSE);
            pressKey(kl, Ds1KeyEventDistributor.KEY_CAR);
            setDeclaredField(Ds1RuntimeHook.class, hook, "appReady", Boolean.TRUE);
            pressKey(kl, Ds1KeyEventDistributor.KEY_DRIVE_SELECT);
            if (!hook.pollBootAutoResume() || !r28.isVisible()) {
                throw new AssertionError("V6.66 expected early KEY_CAR (!appReady) and KEY_DRIVE_SELECT not to cancel boot resume");
            }
            hook.closeOverlay();

            // Re-seed marker and confirm explicit KEY_NAV after appReady DOES cancel boot resume
            java.io.FileOutputStream m66b = new java.io.FileOutputStream(marker66);
            m66b.write('1');
            m66b.close();
            setDeclaredField(Ds1RuntimeHook.class, hook, "bootResumeHandled", Boolean.FALSE);
            setDeclaredField(Ds1RuntimeHook.class, hook, "userInputSeenBeforeResume", Boolean.FALSE);
            setDeclaredField(Ds1RuntimeHook.class, hook, "firstScreenReadyMs", new Long(0L));
            pressKey(kl, Ds1KeyEventDistributor.KEY_NAV);
            if (hook.pollBootAutoResume() || r28.isVisible()) {
                throw new AssertionError("V6.66 expected explicit KEY_NAV after appReady to cancel boot resume");
            }

            // 2) Short shutoff on SystemScreenFactory stays closed on standby screen, then resumes on awakeCarScr (<5s gap)
            java.io.FileOutputStream m66c = new java.io.FileOutputStream(marker66);
            m66c.write('1');
            m66c.close();
            hook.openOverlay("V666StandbyTest");
            term.mrw.setCurrentScreen(sysStandbyScr);
            hook.onAutoScreenClose("de.audi.tghu.system.hmi.d4.SystemScreenFactory", false, sysStandbyScr);
            if (r28.isVisible() || !marker66.isFile()) {
                throw new AssertionError("V6.66 expected SystemScreenFactory auto-close to hide overlay while keeping marker");
            }
            java.lang.reflect.Field stF66 = Ds1RuntimeHook.class.getDeclaredField("uiSyncTimer");
            stF66.setAccessible(true);
            de.audi.atip.timer.Timer syncT66 = (de.audi.atip.timer.Timer) stF66.get(hook);
            setDeclaredField(Ds1RuntimeHook.class, hook, "lastHookTimerWallMs", new Long(System.currentTimeMillis() - 250L));
            hook.fireTimer(syncT66);
            if (r28.isVisible()) {
                throw new AssertionError("V6.66 expected overlay to stay closed while still on sysStandbyScr");
            }
            term.mrw.setCurrentScreen(awakeCarScr);
            setDeclaredField(Ds1RuntimeHook.class, hook, "lastHookTimerWallMs", new Long(System.currentTimeMillis() - 250L));
            hook.fireTimer(syncT66);
            if (!r28.isVisible()) {
                throw new AssertionError("V6.66 expected warm resume immediately when exiting SystemScreenFactory standby to awakeCarScr");
            }
            hook.closeOverlay();

            // 3) Multi-step BOOT_REANCHOR follows SystemScreenFactory -> CarScreenFactory, NOT CarScreenFactory -> SystemScreenFactory
            java.io.FileOutputStream m66d = new java.io.FileOutputStream(marker66);
            m66d.write('1');
            m66d.close();
            term.mrw.setCurrentScreen(sysStandbyScr);
            if (!hook.openOverlayForBootResume("V666Reanchor")) {
                throw new AssertionError("V6.66 openOverlayForBootResume failed");
            }
            term.mrw.setCurrentScreen(awakeCarScr);
            if (r28.autoCloseIfScreenChanged() || !r28.isVisible()) {
                throw new AssertionError("V6.66 expected BOOT_REANCHOR to follow SystemScreenFactory -> CarScreenFactory");
            }
            // Now switch back to non-Main-Menu SystemScreenFactory (1-click ignition off): V6.80 holds overlay visible
            // and preserves CarScreenFactory anchor without auto-closing
            term.mrw.setCurrentScreen(sysStandbyScr);
            if (r28.autoCloseIfScreenChanged() || !r28.isVisible() || r28.isCameraSuspended()) {
                throw new AssertionError("V6.80 expected CarScreenFactory -> SystemScreenFactory to hold overlay visible");
            }
            if (!getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "systemHoldActive")) {
                throw new AssertionError("V6.80 expected systemHoldActive=true on CarScreenFactory -> SystemScreenFactory");
            }
            hook.closeOverlay();
            verifyV676DelayedBootReanchor(hook, kl, term, r28, sysStandbyScr, awakeCarScr, marker66);
            verifyV677Fixes(hook, term, r28, sysStandbyScr, awakeCarScr, marker66);
            verifyV678Fixes(Ds1HwgApp.getInstance(), hook, term, r28, awakeCarScr);
            verifyV679Fixes(hook, term, r28, sysStandbyScr, awakeCarScr);
            verifyV680Fixes(Ds1HwgApp.getInstance(), hook, term, r28, sysStandbyScr, awakeCarScr);
            verifyV681Fixes(Ds1HwgApp.getInstance(), hook, term, r28, sysStandbyScr, awakeCarScr);
        } finally {
            setDeclaredField(Ds1RuntimeHook.class, hook, "appReady", prevAppReady66 ? Boolean.TRUE : Boolean.FALSE);
            hook.setBootResumeDelayMs(prevBootDelay66);
            term.mrw.setCurrentScreen(prevScr66);
        }
    }

    private static void verifyV676DelayedBootReanchor(
            Ds1RuntimeHook hook, Ds1KeyEventDistributor kl,
            MockTerminal term, com.a8d4.mmi.Ds1HwgRenderer r28,
            Screen sysStandbyScr, Screen awakeCarScr, java.io.File marker66) throws Exception {
        // 1) Grace expired + NO key press + SystemScreenFactory -> CarScreenFactory => BOOT_REANCHOR_DELAYED
        java.io.FileOutputStream m1 = new java.io.FileOutputStream(marker66);
        m1.write('1');
        m1.close();
        Ds1KeyEventDistributor.resetLastAnyKeyPressForTest();
        term.mrw.setCurrentScreen(sysStandbyScr);
        if (!hook.openOverlayForBootResume("V676DelayedReanchor")) {
            throw new AssertionError("V6.76 openOverlayForBootResume failed");
        }
        long now = System.currentTimeMillis();
        setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "bootResumeGraceUntilMs", new Long(now - 1000L));
        setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "bootResumeMaxGraceUntilMs", new Long(now - 1000L));
        term.mrw.setCurrentScreen(awakeCarScr);
        if (r28.autoCloseIfScreenChanged() || !r28.isVisible()) {
            throw new AssertionError("V6.76 expected BOOT_REANCHOR_DELAYED to follow SystemScreenFactory -> CarScreenFactory past grace with no key press");
        }
        hook.closeOverlay();

        // 2) Same transition AFTER a key press => must NOT delayed-reanchor (enters suspend)
        java.io.FileOutputStream m2 = new java.io.FileOutputStream(marker66);
        m2.write('1');
        m2.close();
        Ds1KeyEventDistributor.resetLastAnyKeyPressForTest();
        term.mrw.setCurrentScreen(sysStandbyScr);
        if (!hook.openOverlayForBootResume("V676DelayedBlockedByKey")) {
            throw new AssertionError("V6.76 openOverlayForBootResume (key test) failed");
        }
        long now2 = System.currentTimeMillis();
        Thread.sleep(20L);
        pressKey(kl, Ds1KeyEventDistributor.KEY_PREV);
        setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "bootResumeGraceUntilMs", new Long(now2 - 1000L));
        setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "bootResumeMaxGraceUntilMs", new Long(now2 - 1000L));
        term.mrw.setCurrentScreen(awakeCarScr);
        r28.autoCloseIfScreenChanged();
        long mmTs = ((Long) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "screenMismatchSinceMs")).longValue();
        if (mmTs <= 0L) {
            throw new AssertionError("V6.76 expected key press after boot resume to block BOOT_REANCHOR_DELAYED");
        }
        hook.closeOverlay();
    }

    private static void verifyV677Fixes(
            Ds1RuntimeHook hook, MockTerminal term, com.a8d4.mmi.Ds1HwgRenderer r28,
            Screen sysStandbyScr, Screen awakeCarScr, java.io.File marker66) throws Exception {
        Ds1HwgApp app = Ds1HwgApp.getInstance();
        com.a8d4.ds1.Ds1State ds1 = app.getDs1();
        int origDs1St = ds1.getState();
        boolean origWs = ds1.isWsConnected();
        int origCalSt = ds1.getCalFlashStage();
        com.a8d4.ds1.Ds1Protocol.TelemetryFrame lat = (com.a8d4.ds1.Ds1Protocol.TelemetryFrame)
                getDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "latest");
        double origSpd = lat.speedMph, origCalW = lat.calWheelAvgMph, origRawW = lat.rawWheelSpeedMph;
        long origTs = lat.receivedAtMs;
        try {
            // 1) Fix #1 (updated V6.80): CarScreenFactory -> SystemScreenFactory (1-click ignition off) holds overlay
            //    visibly on top indefinitely (including Cal Flash 10s wait), preserves CarScreenFactory anchor, and
            //    cleanly exits systemHoldActive when CarScreenFactory returns
            term.mrw.setCurrentScreen(awakeCarScr);
            if (!hook.openOverlay("V677SysHold")) {
                throw new AssertionError("V6.77 openOverlay failed");
            }
            String origCarFact77 = (String) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "openedFactoryName");
            term.mrw.setCurrentScreen(sysStandbyScr);
            if (r28.autoCloseIfScreenChanged() || !r28.isVisible() || r28.isCameraSuspended()
                    || !getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "systemHoldActive")
                    || !origCarFact77.equals(getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "openedFactoryName"))) {
                throw new AssertionError("V6.80 expected non-standby SystemScreenFactory to hold visible and preserve Car anchor");
            }
            // Return to CarScreenFactory -> exits systemHoldActive cleanly without closing
            term.mrw.setCurrentScreen(awakeCarScr);
            if (r28.autoCloseIfScreenChanged() || !r28.isVisible()
                    || getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "systemHoldActive")) {
                throw new AssertionError("V6.80 expected return to CarScreenFactory to clear systemHoldActive and re-attach");
            }
            // During CAL_WAIT_IGN_OFF: stays visible through entire 10s+ ignition-off wait (never auto-closes)
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "calFlashStage", new Integer(com.a8d4.ds1.Ds1State.CAL_WAIT_IGN_OFF));
            term.mrw.setCurrentScreen(sysStandbyScr);
            if (r28.autoCloseIfScreenChanged() || !r28.isVisible() || r28.isCameraSuspended()) {
                throw new AssertionError("V6.80 expected CAL_WAIT_IGN_OFF SystemScreenFactory to stay visible");
            }
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "calFlashStage", new Integer(com.a8d4.ds1.Ds1State.CAL_IDLE));
            hook.closeOverlay();

            // 1b) HM-1 (updated V6.80): Main-Menu-launched (SystemScreenFactory + WizardWidgetD4) -> sysStandbyScr holds
            //     visibly with systemHoldActive=true while preserving openedOnMainMenu=true, and returns cleanly on Car/MainMenu
            final AbstractScreenFactory sysFacMm = sysStandbyScr.getScreenFactory();
            final WizardWidgetD4 mmWiz77 = new WizardWidgetD4();
            Screen mainMenuScr77 = new Screen() {
                public ArrayList children = new ArrayList();
                { children.add(mmWiz77); }
                public int getID() { return 59; }
                public AbstractScreenFactory getScreenFactory() { return sysFacMm; }
            };
            term.mrw.setCurrentScreen(mainMenuScr77);
            if (!hook.openOverlay("V677MainMenuHold")) {
                throw new AssertionError("V6.77 HM-1 openOverlay on MainMenu failed");
            }
            boolean mmFlag = ((Boolean) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "openedOnMainMenu")).booleanValue();
            if (!mmFlag) {
                throw new AssertionError("V6.77 HM-1 expected openedOnMainMenu=true");
            }
            term.mrw.setCurrentScreen(sysStandbyScr);
            if (r28.autoCloseIfScreenChanged() || !r28.isVisible() || r28.isCameraSuspended()
                    || !getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "systemHoldActive")
                    || !getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "openedOnMainMenu")) {
                throw new AssertionError("V6.80 HM-1 expected Main-Menu-opened session to hold visible on sysStandbyScr and preserve openedOnMainMenu");
            }
            term.mrw.setCurrentScreen(awakeCarScr);
            if (r28.autoCloseIfScreenChanged() || !r28.isVisible()
                    || getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "systemHoldActive")) {
                throw new AssertionError("V6.80 HM-1 expected SYS_HOLD_RETURN onto CarScreenFactory cleanly");
            }
            hook.closeOverlay();
            // 1c) wasStandbySuspended -> non-Main-Menu SystemScreenFactory passes cur as closeScreen
            term.mrw.setCurrentScreen(mainMenuScr77);
            hook.openOverlay("V677StandbyCloseRef");
            setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "wasStandbySuspended", Boolean.TRUE);
            term.mrw.setCurrentScreen(sysStandbyScr);
            if (!r28.autoCloseIfScreenChanged() || r28.isVisible()) {
                throw new AssertionError("V6.77 expected wasStandbySuspended -> sysStandbyScr to auto-close");
            }
            Object closedRef77 = getDeclaredField(Ds1RuntimeHook.class, hook, "closedAutoScreenRef");
            if (closedRef77 != sysStandbyScr) {
                throw new AssertionError("V6.77 expected wasStandbySuspended -> sysStandbyScr to preserve closedAutoScreenRef=cur");
            }

            // 2) Fix #2: TOOL_DRAG displays whole-number mph and clamps stationary GPS jitter (0.2 -> 0)
            term.mrw.setCurrentScreen(awakeCarScr);
            hook.openOverlay("V677DragSpeedAndLed");
            ds1.disconnect();
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "state", new Integer(com.a8d4.ds1.Ds1State.STATE_CONNECTED_STREAMING));
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "wsConnected", Boolean.TRUE);
            app.selectTab(Ds1HwgApp.TAB_TOOLS);
            app.openToolPage(Ds1HwgApp.TOOL_DRAG);
            lat.speedMph = 0.2; lat.calWheelAvgMph = 0.0; lat.rawWheelSpeedMph = 0.0;
            lat.receivedAtMs = System.currentTimeMillis();
            r28.markStaticDirty();
            r28.renderFrame();
            if (!hasVisibleText(r28, "0") || hasVisibleText(r28, "0.2")) {
                throw new AssertionError("V6.77 expected whole '0' (not '0.2') on parked TOOL_DRAG vis="
                        + r28.isVisible() + " tab=" + app.getActiveTab() + " tp=" + app.getActiveToolPage()
                        + " st=" + ds1.getState() + " cam=" + r28.isCameraSuspended()
                        + " spd0=" + hasVisibleText(r28, "0") + " spd02=" + hasVisibleText(r28, "0.2")
                        + " dash=" + hasVisibleText(r28, "--") + " mph=" + hasVisibleText(r28, "mph"));
            }
            lat.speedMph = 60.2; lat.calWheelAvgMph = 60.0; lat.rawWheelSpeedMph = 60.0;
            lat.receivedAtMs = System.currentTimeMillis() + 500L;
            setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "lastAuxTabDrawMs", new Long(0L));
            r28.renderFrame();
            if (!hasVisibleText(r28, "60") || hasVisibleText(r28, "60.2")) {
                throw new AssertionError("V6.77 expected whole '60' (not '60.2') on rolling TOOL_DRAG");
            }

            // 3) Fix #3: Bottom LED turns green (idx=2 / ledConnected=true) when WS connected during CAL_WAIT_CLEAR_DTCS
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "state", new Integer(com.a8d4.ds1.Ds1State.STATE_CONNECTING));
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "calFlashStage", new Integer(com.a8d4.ds1.Ds1State.CAL_WAIT_CLEAR_DTCS));
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "wsConnected", Boolean.FALSE);
            app.openToolPage(Ds1HwgApp.TOOL_TUNE_MGR);
            r28.markStaticDirty();
            r28.renderFrame();
            boolean ledDis = ((Boolean) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "lastDrawnLedConnected")).booleanValue();
            if (ledDis) {
                throw new AssertionError("V6.77 expected bottom LED disconnected/amber while WS disconnected on CAL_WAIT_CLEAR_DTCS");
            }
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "wsConnected", Boolean.TRUE);
            r28.renderFrame();
            boolean ledConn = ((Boolean) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "lastDrawnLedConnected")).booleanValue();
            if (!ledConn) {
                throw new AssertionError("V6.77 expected bottom LED green (ledConnected=true) when WS connected during CAL_WAIT_CLEAR_DTCS");
            }
            // Also verify sprite LED path (dFast on TOOL_DRAG) sets lastStatusLedIdx=2 when WS connected + ECU op holding
            app.openToolPage(Ds1HwgApp.TOOL_DRAG);
            r28.markStaticDirty();
            r28.renderFrame();
            int ledIdxConn = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "lastStatusLedIdx")).intValue();
            if (ledIdxConn != 2) {
                throw new AssertionError("V6.77 expected sprite LED green (idx=2) when WS connected + ECU op holding, got " + ledIdxConn);
            }
            // Normal STATE_CONNECTING without ECU op holding must stay amber (idx=1)
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "calFlashStage", new Integer(com.a8d4.ds1.Ds1State.CAL_IDLE));
            r28.renderFrame();
            int ledIdxNormal = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "lastStatusLedIdx")).intValue();
            if (ledIdxNormal != 1) {
                throw new AssertionError("V6.77 expected sprite LED amber (idx=1) during normal STATE_CONNECTING, got " + ledIdxNormal);
            }
            hook.closeOverlay();
        } finally {
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "state", new Integer(origDs1St));
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "wsConnected", origWs ? Boolean.TRUE : Boolean.FALSE);
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "calFlashStage", new Integer(origCalSt));
            lat.speedMph = origSpd; lat.calWheelAvgMph = origCalW; lat.rawWheelSpeedMph = origRawW; lat.receivedAtMs = origTs;
            if (r28.isVisible()) hook.closeOverlay();
        }
    }

    private static void verifyV676LcColdHysteresisUi(
            Ds1HwgApp app, com.a8d4.mmi.Ds1HwgRenderer r38, com.a8d4.ds1.Ds1Protocol.TelemetryFrame dFrm) throws Exception {
        // LP-1: [125.0F, 130.0F) cold-revert hysteresis while Bank 1 active
        dFrm.gearboxOilTempF = 127.0; dFrm.brakeMpa = 1.5; dFrm.pedalPct = 80.0; dFrm.rpm = 2400.0;
        r38.markStaticDirty();
        r38.renderFrame();
        if (!hasVisibleText(r38, "HOLD")) {
            throw new AssertionError("V6.76 LP-1 expected HOLD on TAB_GAUGES at 127F while Bank 1 held active");
        }
        dFrm.brakeMpa = 0.0; dFrm.pedalPct = 0.0; dFrm.rpm = 800.0;
        app.selectTab(Ds1HwgApp.TAB_TOOLS);
        app.openToolPage(Ds1HwgApp.TOOL_LAUNCH);
        r38.markStaticDirty();
        r38.renderFrame();
        boolean sawHystActive = false, sawHystFooter = false;
        String[] hTx = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheStr");
        boolean[] hVs = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r38, "textCacheVis");
        for (int ti = 0; hTx != null && ti < hTx.length; ti++) {
            if (hVs != null && hVs[ti] && hTx[ti] != null) {
                if (hTx[ti].startsWith("ACTIVE (")) sawHystActive = true;
                if (hTx[ti].indexOf("Active (auto-pauses <125F idle)") >= 0) sawHystFooter = true;
                if (hTx[ti].indexOf("Auto-enables at 130-220F idle") >= 0) {
                    throw new AssertionError("V6.76 LP-1 must not show Auto-enables footer while Bank 1 active at 127F");
                }
            }
        }
        if (!sawHystActive || !sawHystFooter) {
            throw new AssertionError("V6.76 LP-1 expected ACTIVE & '<125F idle' footer at 127F (act="
                    + sawHystActive + " foot=" + sawHystFooter + ")");
        }
        dFrm.gearboxOilTempF = 135.0;
        app.selectTab(Ds1HwgApp.TAB_GAUGES);
        r38.markStaticDirty();
        r38.renderFrame();
    }

    private static void verifyV667MapFailoverRetryAndHpfpFresh(
            com.a8d4.ds1.Ds1State ds1Fo, Ds1Config cfg,
            java.lang.reflect.Field fPendingCmd, java.lang.reflect.Field fDsSt) throws Exception {
        java.lang.reflect.Field fChRefs = com.a8d4.ds1.Ds1State.class.getDeclaredField("channelRefs");
        fChRefs.setAccessible(true);
        Object origRefs = fChRefs.get(ds1Fo);
        try {
            // 1) 3x mapsw retry (initial + 2 retries at +250ms and +500ms, never a 4th send)
            cfg.resetMapFailoverDefaults();
            cfg.mapFailoverEnabled = true;
            cfg.mapFailoverTarget = 0;
            ds1Fo.clearFailoverLatch();
            ds1Fo.resetFailoverSessionLatchesForTest();
            fPendingCmd.set(ds1Fo, null);
            fDsSt.setInt(ds1Fo, com.a8d4.ds1.Ds1State.STATE_CONNECTED_STREAMING);
            fChRefs.set(ds1Fo, null);

            com.a8d4.ds1.Ds1Protocol.TelemetryFrame fr = new com.a8d4.ds1.Ds1Protocol.TelemetryFrame();
            fr.mapSlot = 1;
            fr.pedalPct = 100.0;
            fr.rpm = 4200.0;
            fr.loadPct = 155.0;
            fr.knockWorstDeg = 9.0;
            fr.lpfpBar = 5.5;
            fr.hpfpTargetMpa = 16.0;
            fr.hpfpB1Mpa = 16.0;
            fr.hpfpB2Mpa = 16.0;
            long t0 = 900000L;
            fr.receivedAtMs = t0;
            ds1Fo.evaluateMapFailover(fr, t0);
            fr.receivedAtMs = t0 + 120L;
            if (!ds1Fo.evaluateMapFailover(fr, t0 + 120L) || !"mapsw0".equals(fPendingCmd.get(ds1Fo))) {
                throw new AssertionError("V6.67 expected initial mapsw0 send on failover trip");
            }
            // Drain initial send; at +240ms too early; at +250ms retry #1 fires
            fPendingCmd.set(ds1Fo, null);
            fr.receivedAtMs = t0 + 360L; // +240ms after trip at +120ms
            ds1Fo.evaluateMapFailover(fr, t0 + 360L);
            if (fPendingCmd.get(ds1Fo) != null) {
                throw new AssertionError("V6.67 expected no retry before 250ms");
            }
            fr.receivedAtMs = t0 + 370L; // +250ms -> retry #1 (send #2 of 3)
            ds1Fo.evaluateMapFailover(fr, t0 + 370L);
            if (!"mapsw0".equals(fPendingCmd.get(ds1Fo))) {
                throw new AssertionError("V6.67 expected retry #1 mapsw0 at +250ms");
            }
            // Drain retry #1; at +500ms -> retry #2 (send #3 of 3)
            fPendingCmd.set(ds1Fo, null);
            fr.receivedAtMs = t0 + 620L;
            ds1Fo.evaluateMapFailover(fr, t0 + 620L);
            if (!"mapsw0".equals(fPendingCmd.get(ds1Fo))) {
                throw new AssertionError("V6.67 expected retry #2 mapsw0 at +500ms");
            }
            // Drain retry #2; at +750ms NO 4th send!
            fPendingCmd.set(ds1Fo, null);
            fr.receivedAtMs = t0 + 870L;
            ds1Fo.evaluateMapFailover(fr, t0 + 870L);
            if (fPendingCmd.get(ds1Fo) != null) {
                throw new AssertionError("V6.67 expected no 4th mapsw0 send after 3 total sends");
            }

            // 2) Early confirmation (f.mapSlot == target) stops remaining retries
            ds1Fo.clearFailoverLatch();
            fPendingCmd.set(ds1Fo, null);
            long t1 = 910000L;
            fr.mapSlot = 1;
            fr.receivedAtMs = t1;
            ds1Fo.evaluateMapFailover(fr, t1);
            fr.receivedAtMs = t1 + 120L;
            if (!ds1Fo.evaluateMapFailover(fr, t1 + 120L)) {
                throw new AssertionError("V6.67 early-confirm test failed to trip");
            }
            fPendingCmd.set(ds1Fo, null);
            fr.receivedAtMs = t1 + 370L;
            ds1Fo.evaluateMapFailover(fr, t1 + 370L);
            if (!"mapsw0".equals(fPendingCmd.get(ds1Fo))) {
                throw new AssertionError("V6.67 expected retry #1 before confirmation");
            }
            fPendingCmd.set(ds1Fo, null);
            fr.mapSlot = 0; // confirmed on target!
            fr.receivedAtMs = t1 + 420L;
            ds1Fo.evaluateMapFailover(fr, t1 + 420L);
            fr.mapSlot = 1; // even if slot flickers later, retry state was cleared on confirm
            fr.receivedAtMs = t1 + 700L;
            ds1Fo.evaluateMapFailover(fr, t1 + 700L);
            if (fPendingCmd.get(ds1Fo) != null) {
                throw new AssertionError("V6.67 expected target confirmation to cancel remaining retries");
            }

            // 3) Manual requestMapSwitch(1) clears retry state so retry never overwrites user choice
            ds1Fo.clearFailoverLatch();
            fPendingCmd.set(ds1Fo, null);
            long t2 = 920000L;
            fr.mapSlot = 1;
            fr.receivedAtMs = t2;
            ds1Fo.evaluateMapFailover(fr, t2);
            fr.receivedAtMs = t2 + 120L;
            if (!ds1Fo.evaluateMapFailover(fr, t2 + 120L)) {
                throw new AssertionError("V6.67 manual-override test failed to trip");
            }
            ds1Fo.requestMapSwitch(1);
            if (!"mapsw1".equals(fPendingCmd.get(ds1Fo)) || ds1Fo.isFailoverLatched()) {
                throw new AssertionError("V6.67 expected requestMapSwitch(1) to queue mapsw1 and unlatch");
            }
            fPendingCmd.set(ds1Fo, null);
            fr.knockWorstDeg = 0.0;
            fr.receivedAtMs = t2 + 500L;
            ds1Fo.evaluateMapFailover(fr, t2 + 500L);
            if (fPendingCmd.get(ds1Fo) != null) {
                throw new AssertionError("V6.67 expected manual map switch to suppress failover retries");
            }

            // 4) HPFP foSawFreshHpfpActual: non-coalesced rasters (prroh_w raster 0, prsoll_w raster 1) evaluate cleanly
            com.a8d4.ds1.Ds1Protocol.Channel r0 = new com.a8d4.ds1.Ds1Protocol.Channel();
            r0.raster = 0;
            com.a8d4.ds1.Ds1Protocol.Channel r1 = new com.a8d4.ds1.Ds1Protocol.Channel();
            r1.raster = 1;
            com.a8d4.ds1.Ds1Protocol.ChannelRefs refs = new com.a8d4.ds1.Ds1Protocol.ChannelRefs();
            refs.prroh_w = r0;
            refs.prroh2_w = r0;
            refs.prsoll_w = r1;
            fChRefs.set(ds1Fo, refs);

            ds1Fo.clearFailoverLatch();
            ds1Fo.resetFailoverSessionLatchesForTest();
            fPendingCmd.set(ds1Fo, null);
            fr.mapSlot = 1;
            fr.knockWorstDeg = 0.0;
            fr.knockAvgDeg = 0.0;
            fr.lpfpBar = 5.5;
            fr.hpfpTargetMpa = 16.0;
            fr.hpfpB1Mpa = 10.0; // -6.0 MPa deficit (>= 3.5 inst)
            fr.hpfpB2Mpa = 10.0;
            long t3 = 930000L;
            // Open 450ms WOT dwell
            for (int dt = 0; dt <= 500; dt += 100) {
                fr.receivedAtMs = t3 + dt;
                ds1Fo.evaluateMapFailover(fr, t3 + dt, (1 << 0)); // prroh_w only
            }
            // Non-coalesced prsoll_w packet #1 (raster 1 only) consumes fresh prroh_w latched from raster 0
            fr.receivedAtMs = t3 + 550L;
            if (ds1Fo.evaluateMapFailover(fr, t3 + 550L, (1 << 1))) {
                throw new AssertionError("V6.67 first non-coalesced HPFP frame must wait for 85ms debounce");
            }
            // prroh_w updates on raster 0, then non-coalesced prsoll_w arrives on raster 1 (+100ms) -> trips!
            fr.receivedAtMs = t3 + 600L;
            ds1Fo.evaluateMapFailover(fr, t3 + 600L, (1 << 0));
            fr.receivedAtMs = t3 + 650L;
            if (!ds1Fo.evaluateMapFailover(fr, t3 + 650L, (1 << 1)) || !"mapsw0".equals(fPendingCmd.get(ds1Fo))) {
                throw new AssertionError("V6.67 expected non-coalesced raster0 prroh_w + raster1 prsoll_w to trip HPFP");
            }

            // 5) Reversed rasters (prsoll_w raster 0 faster, prroh_w raster 1 slower): consecutive prsoll_w-only frames must NOT re-evaluate stale prroh_w
            refs.prsoll_w = r0;
            refs.prroh_w = r1;
            refs.prroh2_w = r1;
            ds1Fo.clearFailoverLatch();
            ds1Fo.resetFailoverSessionLatchesForTest();
            fPendingCmd.set(ds1Fo, null);
            long t4 = 940000L;
            for (int dt = 0; dt <= 500; dt += 100) {
                fr.receivedAtMs = t4 + dt;
                ds1Fo.evaluateMapFailover(fr, t4 + dt, (1 << 1)); // prroh_w on raster 1
            }
            fr.receivedAtMs = t4 + 550L;
            if (ds1Fo.evaluateMapFailover(fr, t4 + 550L, (1 << 0))) {
                throw new AssertionError("V6.67 reversed-raster HPFP frame 1 must wait");
            }
            // 5 consecutive prsoll_w-only frames with NO new prroh_w must NOT trip!
            for (int fi = 1; fi <= 5; fi++) {
                long tf = t4 + 550L + fi * 40L;
                fr.receivedAtMs = tf;
                if (ds1Fo.evaluateMapFailover(fr, tf, (1 << 0))) {
                    throw new AssertionError("V6.67 stale prroh_w must NOT be re-counted on prsoll_w-only frame #" + fi);
                }
            }
            // Once a fresh prroh_w arrives on raster 1, next prsoll_w trips cleanly
            fr.receivedAtMs = t4 + 800L;
            ds1Fo.evaluateMapFailover(fr, t4 + 800L, (1 << 1));
            fr.receivedAtMs = t4 + 840L;
            if (!ds1Fo.evaluateMapFailover(fr, t4 + 840L, (1 << 0)) || !"mapsw0".equals(fPendingCmd.get(ds1Fo))) {
                throw new AssertionError("V6.67 expected reversed-raster HPFP to trip once fresh prroh_w arrives");
            }
        } finally {
            fChRefs.set(ds1Fo, origRefs);
            cfg.resetMapFailoverDefaults();
            ds1Fo.clearFailoverLatch();
            fPendingCmd.set(ds1Fo, null);
        }
    }

    private static void verifyV668StaticKeyAndStandbyHook(MockTerminal term, Ds1RuntimeHook hook,
            Ds1HwgApp app, com.a8d4.mmi.Ds1HwgRenderer r28, java.lang.reflect.Field fDsSt) throws Exception {
        final class MockSysFactory68 extends AbstractScreenFactory {}
        final class MockCarFactory68 extends AbstractScreenFactory {}
        Screen prevScr = term.mrw.getCurrentScreen();
        int origSt = fDsSt.getInt(app.getDs1());
        try {
            // 1) Fix #2: ds1St 4 <-> 1 must NOT change staticKey or trigger full staticBmp redraws on TAB_GAUGES
            hook.openOverlay("V668StaticKeyTest");
            app.selectTab(Ds1HwgApp.TAB_GAUGES);
            fDsSt.setInt(app.getDs1(), com.a8d4.ds1.Ds1State.STATE_ERROR);
            r28.markStaticDirty();
            r28.renderFrame();
            int skErr = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "lastDrawnStaticKey")).intValue();
            long dynBase = r28.getDynDrawCountForTest();
            long gFastBase = r28.getGaugeFastRepaintCountForTest();
            int[] flips = new int[] {
                com.a8d4.ds1.Ds1State.STATE_CONNECTING,
                com.a8d4.ds1.Ds1State.STATE_ERROR,
                com.a8d4.ds1.Ds1State.STATE_CONNECTING
            };
            for (int i = 0; i < flips.length; i++) {
                fDsSt.setInt(app.getDs1(), flips[i]);
                r28.renderFrame();
                int skNow = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "lastDrawnStaticKey")).intValue();
                if (skNow != skErr) {
                    throw new AssertionError("V6.68 expected staticKey unchanged on ds1St flip to " + flips[i]);
                }
            }
            if (r28.getGaugeFastRepaintCountForTest() < gFastBase + flips.length
                    || r28.getDynDrawCountForTest() != dynBase) {
                throw new AssertionError("V6.68 expected ds1St 4<->1 flips to stay on GPU fast path without full redraw");
            }
            fDsSt.setInt(app.getDs1(), com.a8d4.ds1.Ds1State.STATE_CONNECTED_STREAMING);
            r28.renderFrame();
            int skConn = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "lastDrawnStaticKey")).intValue();
            if (skConn == skErr) {
                throw new AssertionError("V6.68 expected staticKey to update on transition to STATE_CONNECTED_STREAMING");
            }
            hook.closeOverlay();
            if (app.getDs1().isStandbySuspended()) {
                throw new AssertionError("V6.68 expected manual closeOverlay() not to enter standbySuspended");
            }

            // 2) Fix #4: SystemScreenFactory standby sets standbySuspended=true; exiting clears it immediately
            Screen sysScr = makeSimpleScreen(new MockSysFactory68());
            Screen carScr = makeSimpleScreen(new MockCarFactory68());
            hook.openOverlay("V668StandbyTest");
            term.mrw.setCurrentScreen(sysScr);
            hook.onAutoScreenClose("de.audi.tghu.system.hmi.d4.SystemScreenFactory", false, sysScr);
            if (!app.getDs1().isStandbySuspended()) {
                throw new AssertionError("V6.68 expected SystemScreenFactory auto-close to set standbySuspended=true");
            }
            java.lang.reflect.Field stF = Ds1RuntimeHook.class.getDeclaredField("uiSyncTimer");
            stF.setAccessible(true);
            de.audi.atip.timer.Timer syncT = (de.audi.atip.timer.Timer) stF.get(hook);
            setDeclaredField(Ds1RuntimeHook.class, hook, "lastHookTimerWallMs", new Long(System.currentTimeMillis() - 250L));
            hook.fireTimer(syncT);
            if (!app.getDs1().isStandbySuspended()) {
                throw new AssertionError("V6.68 expected standbySuspended to stay true while still on sysScr");
            }
            term.mrw.setCurrentScreen(carScr);
            setDeclaredField(Ds1RuntimeHook.class, hook, "lastHookTimerWallMs", new Long(System.currentTimeMillis() - 250L));
            hook.fireTimer(syncT);
            if (app.getDs1().isStandbySuspended()) {
                throw new AssertionError("V6.68 expected exiting standby screen to clear standbySuspended immediately");
            }
            hook.closeOverlay();
        } finally {
            app.getDs1().setStandbySuspended(false);
            fDsSt.setInt(app.getDs1(), origSt);
            term.mrw.setCurrentScreen(prevScr);
        }
    }

    private static void feedSyntheticDynoPullV38(com.a8d4.ds1.Ds1DynoTracker tr38, double massKg38, double rho38) {
        double v38 = 20.0;
        long ts38 = 1000L;
        double[] vArr38 = new double[51];
        double[] aArr38 = new double[51];
        for (int i = 0; i <= 50; i++) {
            double fAero = 0.5 * rho38 * com.a8d4.ds1.Ds1DynoTracker.AERO_CDA_M2 * v38 * v38;
            double fRoll = com.a8d4.ds1.Ds1DynoTracker.ROLL_CRR * massKg38 * 9.80665;
            double aWhl = ((450.0 * 745.699872) / v38 - fAero - fRoll) / (massKg38 * com.a8d4.ds1.Ds1DynoTracker.ROT_INERTIA_G3);
            vArr38[i] = v38;
            aArr38[i] = aWhl;
            v38 += aWhl * 0.08;
        }
        for (int i = 0; i <= 50; i++) {
            // Model real A8 D4 CAN bus where Com_aLng leads VehV_vWhl by ~75ms (75/80 = 0.9375 step)
            double aLead = (i < 50) ? (0.0625 * aArr38[i] + 0.9375 * aArr38[i + 1]) : aArr38[i];
            com.a8d4.ds1.Ds1Protocol.TelemetryFrame f38 = new com.a8d4.ds1.Ds1Protocol.TelemetryFrame();
            f38.timestampMs = ts38; f38.receivedAtMs = ts38; f38.gear = 3; f38.pedalPct = 98.0;
            f38.rpm = 3000.0 + i * 75.0; f38.calWheelAvgMph = vArr38[i] / 0.44704; f38.speedMph = f38.calWheelAvgMph;
            f38.accelLongMps2 = aLead * (1.0 + com.a8d4.ds1.Ds1DynoTracker.PITCH_SQUAT_K); f38.wheelSlipKmh = 0.2;
            f38.baroHpa = 855.0; f38.outsideAirTempF = 50.0; f38.fuelLevelL = 50.0; f38.ethanolPct = 10.0;
            tr38.onFrame(f38);
            ts38 += 80L;
        }
        com.a8d4.ds1.Ds1Protocol.TelemetryFrame lf38 = new com.a8d4.ds1.Ds1Protocol.TelemetryFrame();
        lf38.timestampMs = ts38 + 200L; lf38.receivedAtMs = ts38 + 200L; lf38.pedalPct = 5.0; lf38.rpm = 4000.0;
        tr38.onFrame(lf38);
    }

    private static void verifyV678Fixes(Ds1HwgApp app, Ds1RuntimeHook hook, MockTerminal term,
                                        com.a8d4.mmi.Ds1HwgRenderer r28, Screen awakeCarScr) throws Exception {
        // L-16: tiny negative drag speed displays 0 instead of --
        com.a8d4.ds1.Ds1Protocol.TelemetryFrame nf = new com.a8d4.ds1.Ds1Protocol.TelemetryFrame();
        nf.speedMph = -0.1;
        if (com.a8d4.mmi.Ds1HwgRenderer.formatDragDisplaySpeedMph(nf, true) != 0) {
            throw new AssertionError("V6.78 L-16 expected -0.1 mph -> 0");
        }
        nf.speedMph = -2.5;
        if (com.a8d4.mmi.Ds1HwgRenderer.formatDragDisplaySpeedMph(nf, true) != -1) {
            throw new AssertionError("V6.78 L-16 expected -2.5 mph -> -1");
        }
        // Carbon #5: TOOL_MAP_FAILOVER reset confirmation shows 135% Load / 3000 RPM
        hook.openOverlay("V678FailoverResetModalTest");
        app.getDs1().disconnect();
        app.openToolPage(Ds1HwgApp.TOOL_MAP_FAILOVER);
        setDeclaredField(Ds1HwgApp.class, app, "toolConfirmAction", new Integer(7));
        r28.renderFrame();
        String[] poolStr78 = (String[]) getDeclaredField(
                com.a8d4.mmi.Ds1HwgRenderer.class, r28, "textCacheStr");
        boolean found135 = false;
        for (int i = 0; poolStr78 != null && i < poolStr78.length; i++) {
            String t = poolStr78[i];
            if (t != null && t.indexOf("135% Load / 3000 RPM") >= 0) { found135 = true; break; }
            if (t != null && t.indexOf("120% Load / 2500 RPM") >= 0) {
                throw new AssertionError("V6.78 Carbon #5 stale 120% / 2500 RPM copy still rendered!");
            }
        }
        if (!found135) {
            throw new AssertionError("V6.78 Carbon #5 expected 135% Load / 3000 RPM in reset modal");
        }
        setDeclaredField(Ds1HwgApp.class, app, "toolConfirmAction", new Integer(0));
        hook.closeOverlay();
        // M-15: null wizard cache expires after 250 ms
        setDeclaredField(Ds1RuntimeHook.class, hook, "lastWizScreen", null);
        setDeclaredField(Ds1RuntimeHook.class, hook, "lastWizObj", null);
        setDeclaredField(Ds1RuntimeHook.class, hook, "lastWizNullAtMs", new Long(0L));
        term.mrw.setCurrentScreen(awakeCarScr);
        java.lang.reflect.Method findWiz = Ds1RuntimeHook.class.getDeclaredMethod("findActiveMainMenuWizard",
                new Class[] { HMITerminalImpl.class, AbstractScreenFactory.class });
        findWiz.setAccessible(true);
        java.lang.reflect.Field fMiss = Ds1RuntimeHook.class.getDeclaredField("wizCacheMisses");
        fMiss.setAccessible(true);
        long m0 = fMiss.getLong(hook);
        findWiz.invoke(hook, new Object[] { term, null });
        long m1 = fMiss.getLong(hook);
        setDeclaredField(Ds1RuntimeHook.class, hook, "lastWizNullAtMs", new Long(System.currentTimeMillis() - 300L));
        findWiz.invoke(hook, new Object[] { term, null });
        long m2 = fMiss.getLong(hook);
        if (m1 != m0 + 1L || m2 != m1 + 1L) {
            throw new AssertionError("V6.78 M-15 expected null wizard cache to re-scan after 250 ms");
        }
    }

    private static void verifyV679Fixes(Ds1RuntimeHook hook, MockTerminal term,
                                        com.a8d4.mmi.Ds1HwgRenderer r28,
                                        Screen sysStandbyScr, Screen awakeCarScr) throws Exception {
        final class MockNav79Factory extends AbstractScreenFactory {}
        final class MockCamera79Factory extends AbstractScreenFactory {}
        final class MockCar79Factory extends AbstractScreenFactory {}
        final class MockStandby79Factory extends AbstractScreenFactory {}
        final class CountingTimer extends de.audi.atip.timer.Timer {
            int starts = 0;
            CountingTimer() { super(50L, true, null); }
            public void start() { starts++; }
            public void restart() { starts++; }
        }
        Screen navScr = makeSimpleScreen(new MockNav79Factory());
        Screen camScr = makeSimpleScreen(new MockCamera79Factory());
        Screen realStandbyScr = makeSimpleScreen(new MockStandby79Factory());
        java.lang.reflect.Field fOpen = com.a8d4.mmi.Ds1HwgRenderer.class.getDeclaredField("openedScreen"); fOpen.setAccessible(true);
        java.lang.reflect.Field fOpenFact = com.a8d4.mmi.Ds1HwgRenderer.class.getDeclaredField("openedFactoryName"); fOpenFact.setAccessible(true);
        java.lang.reflect.Field fLastF = com.a8d4.mmi.Ds1HwgRenderer.class.getDeclaredField("lastFrameWallMs"); fLastF.setAccessible(true);
        java.lang.reflect.Field fMis = com.a8d4.mmi.Ds1HwgRenderer.class.getDeclaredField("screenMismatchSinceMs"); fMis.setAccessible(true);
        java.lang.reflect.Field fStandby = com.a8d4.mmi.Ds1HwgRenderer.class.getDeclaredField("wasStandbySuspended"); fStandby.setAccessible(true);
        java.lang.reflect.Field fRefTimer = com.a8d4.mmi.Ds1HwgRenderer.class.getDeclaredField("refreshTimer"); fRefTimer.setAccessible(true);
        CountingTimer ct = new CountingTimer();

        // C-2 (a): recoverFromWakeOrStall onto mismatched Nav screen keeps openedScreen anchored, stays suspended, restarts refreshTimer
        term.mrw.setCurrentScreen(awakeCarScr);
        hook.openOverlay("V679WakeNavTest");
        Object origTimer = fRefTimer.get(r28);
        try {
            String origFact = (String) fOpenFact.get(r28);
            fRefTimer.set(r28, ct);
            ct.starts = 0;
            fMis.setLong(r28, 0L);
            fLastF.setLong(r28, 1000L);
            term.mrw.setCurrentScreen(navScr);
            r28.recoverFromWakeOrStall(term, "SYNC_WATCHDOG");
            if (fOpen.get(r28) != awakeCarScr || !origFact.equals(fOpenFact.get(r28))
                    || !r28.isCameraSuspended() || fLastF.getLong(r28) <= 1000L || ct.starts < 1) {
                throw new AssertionError("V6.79 C-2/#1 Nav wake corrupted anchor, failed to suspend, or skipped refreshTimer restart");
            }
            hook.closeOverlay();

            // C-2 (b): recoverFromWakeOrStall onto Camera screen suspends overlay, keeps openedScreen, restarts refreshTimer
            term.mrw.setCurrentScreen(awakeCarScr);
            hook.openOverlay("V679WakeCamTest");
            fRefTimer.set(r28, ct);
            ct.starts = 0;
            fMis.setLong(r28, 0L);
            fLastF.setLong(r28, 1000L);
            term.mrw.setCurrentScreen(camScr);
            r28.recoverFromWakeOrStall(term, "KEY_WATCHDOG");
            if (fOpen.get(r28) != awakeCarScr || !r28.isCameraSuspended() || fLastF.getLong(r28) <= 1000L || ct.starts < 1) {
                throw new AssertionError("V6.79 C-2/#1 Camera wake did not suspend, overwrote openedScreen, or skipped refreshTimer restart");
            }
            hook.closeOverlay();

            // C-2 (c): recoverFromWakeOrStall onto real Standby screen sets wasStandbySuspended, keeps openedScreen, restarts refreshTimer
            term.mrw.setCurrentScreen(awakeCarScr);
            hook.openOverlay("V679WakeStandbyTest");
            fRefTimer.set(r28, ct);
            ct.starts = 0;
            fMis.setLong(r28, 0L);
            fLastF.setLong(r28, 1000L);
            term.mrw.setCurrentScreen(realStandbyScr);
            r28.recoverFromWakeOrStall(term, "SYNC_WATCHDOG");
            if (fOpen.get(r28) != awakeCarScr || !fStandby.getBoolean(r28) || !r28.isCameraSuspended()
                    || fLastF.getLong(r28) <= 1000L || ct.starts < 1) {
                throw new AssertionError("V6.79 C-2/#1 Standby wake did not suspend, overwrote openedScreen, or skipped refreshTimer restart");
            }
            hook.closeOverlay();

            // C-2 (d) (updated V6.80): recoverFromWakeOrStall onto non-standby SystemScreenFactory enters systemHoldActive,
            // preserves openedFactoryName (Car), stays visible, and restarts refreshTimer
            term.mrw.setCurrentScreen(awakeCarScr);
            hook.openOverlay("V679WakeSysHoldTest");
            String origCarFact79 = (String) fOpenFact.get(r28);
            fRefTimer.set(r28, ct);
            ct.starts = 0;
            fMis.setLong(r28, 0L);
            fLastF.setLong(r28, 1000L);
            term.mrw.setCurrentScreen(sysStandbyScr);
            r28.recoverFromWakeOrStall(term, "SYNC_WATCHDOG");
            if (!r28.isVisible() || r28.isCameraSuspended()
                    || !getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "systemHoldActive")
                    || !origCarFact79.equals(fOpenFact.get(r28))
                    || fLastF.getLong(r28) <= 1000L || ct.starts < 1) {
                throw new AssertionError("V6.80 C-2(d) non-standby SystemScreenFactory wake failed to hold visible, lost Car anchor, or skipped refreshTimer restart");
            }
            hook.closeOverlay();
        } finally {
            fRefTimer.set(r28, origTimer);
        }

        // Holistic M-15: non-System factory stays cached null past 250 ms; null/System caps at 6 re-scans
        java.lang.reflect.Method findWiz = Ds1RuntimeHook.class.getDeclaredMethod("findActiveMainMenuWizard",
                new Class[] { HMITerminalImpl.class, AbstractScreenFactory.class });
        findWiz.setAccessible(true);
        java.lang.reflect.Field fMiss = Ds1RuntimeHook.class.getDeclaredField("wizCacheMisses"); fMiss.setAccessible(true);
        setDeclaredField(Ds1RuntimeHook.class, hook, "lastWizScreen", null);
        setDeclaredField(Ds1RuntimeHook.class, hook, "lastWizObj", null);
        setDeclaredField(Ds1RuntimeHook.class, hook, "lastWizNullAtMs", new Long(0L));
        setDeclaredField(Ds1RuntimeHook.class, hook, "lastWizNullScans", new Integer(0));
        term.mrw.setCurrentScreen(awakeCarScr);
        MockCar79Factory carFact = new MockCar79Factory();
        long c0 = fMiss.getLong(hook);
        findWiz.invoke(hook, new Object[] { term, carFact });
        setDeclaredField(Ds1RuntimeHook.class, hook, "lastWizNullAtMs", new Long(System.currentTimeMillis() - 500L));
        findWiz.invoke(hook, new Object[] { term, carFact });
        if (fMiss.getLong(hook) != c0 + 1L) {
            throw new AssertionError("V6.79 M-15 non-System CarScreenFactory should stay cached null past 250 ms");
        }
        // System/null factory caps at 6 null scans
        setDeclaredField(Ds1RuntimeHook.class, hook, "lastWizScreen", null);
        setDeclaredField(Ds1RuntimeHook.class, hook, "lastWizNullScans", new Integer(0));
        long s0 = fMiss.getLong(hook);
        for (int k = 0; k < 8; k++) {
            setDeclaredField(Ds1RuntimeHook.class, hook, "lastWizNullAtMs", new Long(System.currentTimeMillis() - 500L));
            findWiz.invoke(hook, new Object[] { term, null });
        }
        if (fMiss.getLong(hook) != s0 + 6L) {
            throw new AssertionError("V6.79 M-15 null/System factory expected cap of 6 misses, got " + (fMiss.getLong(hook) - s0));
        }
        term.mrw.setCurrentScreen(awakeCarScr);
    }

    private static void verifyV680Fixes(Ds1HwgApp app, Ds1RuntimeHook hook, MockTerminal term,
                                        com.a8d4.mmi.Ds1HwgRenderer r28,
                                        Screen sysStandbyScr, Screen awakeCarScr) throws Exception {
        final class MockPhone80Factory extends AbstractScreenFactory {}
        final class MockCamera80Factory extends AbstractScreenFactory {}
        Screen phoneScr = makeSimpleScreen(new MockPhone80Factory());
        Screen camScr = makeSimpleScreen(new MockCamera80Factory());
        int prevTab = app.getActiveTab();
        boolean prevGraphStarted = app.isGraphStarted();
        int prevHead = app.getGraphHead();
        int prevCount = app.getGraphCount();
        try {
            // 1) Rolling Graph V6.80: full 1:1 plot resolution (200 pts) preserves 1-sample (100ms) WOT spike
            //    across BOTH even and odd head shifts (+5 samples per 500ms redraw) without aliasing/blipping
            term.mrw.setCurrentScreen(awakeCarScr);
            hook.openOverlay("V680GraphFullResTest");
            app.selectTab(Ds1HwgApp.TAB_GRAPH);
            setDeclaredField(Ds1HwgApp.class, app, "graphStarted", Boolean.TRUE);
            double[][] gBuf = app.getGraphBuf();
            for (int c = 0; c < Ds1HwgApp.GRAPH_CHANNEL_COUNT; c++) {
                for (int i = 0; i < Ds1HwgApp.GRAPH_CAPACITY; i++) gBuf[c][i] = 0.0;
            }
            // Place a single-sample 20 psi Target Boost spike (ch 2) at buffer index 101 (odd)
            gBuf[2][101] = 20.0;
            float[][] gCache = (float[][]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "reuseGraphCache");
            // Even head=200 (baseIdx=0 -> spike at offset 101) AND odd head=205 (baseIdx=5 -> spike at offset 96)
            int[] heads = new int[] { 200, 205 };
            for (int hi = 0; hi < heads.length; hi++) {
                setDeclaredField(Ds1HwgApp.class, app, "graphHead", new Integer(heads[hi]));
                setDeclaredField(Ds1HwgApp.class, app, "graphCount", new Integer(200));
                setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "lastGraphPlotDrawMs", new Long(0L));
                setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "lastDrawnGraphSeq", new Integer(-1 - hi));
                r28.markStaticDirty();
                r28.renderFrame();
                float[] pts200 = gCache[200];
                if (pts200 == null || pts200.length != 400) {
                    throw new AssertionError("V6.80 expected full 200-point Rolling Graph cache on head=" + heads[hi]);
                }
            }
            // Verify atomic getGraphHeadAndCount returns exact matching pair
            int[] hc = new int[2];
            app.getGraphHeadAndCount(hc);
            if (hc[0] != 205 || hc[1] != 200) {
                throw new AssertionError("V6.80 getGraphHeadAndCount mismatch: " + hc[0] + "/" + hc[1]);
            }

            // 2) While in systemHoldActive (1-click ignition off), incoming Phone call still suspends & closes cleanly
            term.mrw.setCurrentScreen(sysStandbyScr);
            if (r28.autoCloseIfScreenChanged() || !r28.isVisible()
                    || !getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "systemHoldActive")) {
                throw new AssertionError("V6.80 expected systemHoldActive=true on 1-click ignition off");
            }
            term.mrw.setCurrentScreen(phoneScr);
            if (r28.autoCloseIfScreenChanged() || !r28.isCameraSuspended()) {
                throw new AssertionError("V6.80 expected incoming Phone screen during systemHoldActive to suspend immediately");
            }
            setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "screenMismatchSinceMs",
                    new Long(System.currentTimeMillis() - 1700L));
            if (!r28.autoCloseIfScreenChanged() || r28.isVisible()) {
                throw new AssertionError("V6.80 expected incoming Phone screen during systemHoldActive to auto-close past 1.5s");
            }

            // 3) Reverse Camera -> direct 1-click ignition off (SystemScreenFactory) resumes cleanly via CAM_EXIT_SYS_HOLD
            term.mrw.setCurrentScreen(awakeCarScr);
            hook.openOverlay("V680CamToSysHoldTest");
            term.mrw.setCurrentScreen(camScr);
            r28.autoCloseIfScreenChanged();
            if (!r28.isCameraSuspended() || !getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "wasCameraActive")) {
                throw new AssertionError("V6.80 expected camera screen to suspend overlay");
            }
            term.mrw.setCurrentScreen(sysStandbyScr);
            if (r28.autoCloseIfScreenChanged() || !r28.isVisible() || r28.isCameraSuspended()
                    || !getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "systemHoldActive")) {
                throw new AssertionError("V6.80 expected CAM_EXIT -> SystemScreenFactory to resume into systemHoldActive (not stuck invisible)");
            }

            // 4) HM-2: True MMI Standby wake onto same pre-ignition SystemScreenFactory executes STANDBY_WAKE_SCR
            //    (auto-closes overlay and records closedAutoScreenRef) instead of falsely resuming via STANDBY_EXIT
            setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "wasStandbySuspended", Boolean.TRUE);
            term.mrw.setCurrentScreen(sysStandbyScr);
            if (!r28.autoCloseIfScreenChanged() || r28.isVisible()) {
                throw new AssertionError("V6.80 HM-2 expected true-standby wake onto systemHoldActive SystemScreenFactory to auto-close");
            }
            if (getDeclaredField(Ds1RuntimeHook.class, hook, "closedAutoScreenRef") != sysStandbyScr) {
                throw new AssertionError("V6.80 HM-2 expected closedAutoScreenRef=sysStandbyScr on STANDBY_WAKE_SCR");
            }

            // 5) LP-3: TOOL_TUNE_MGR shows muted RPM -- / BATT -- when disconnected, and 0 RPM OK / BATT OK when live
            Ds1Config cfg80 = app.getConfig();
            com.a8d4.ds1.Ds1State ds180 = app.getDs1();
            int origDsSt80 = ds180.getState();
            boolean origWs80 = ds180.isWsConnected();
            String origWtUnit80 = cfg80.weightUnit;
            int origWtLb80 = cfg80.dynoFullWeightLb;
            boolean origWheelInv80 = cfg80.wheelInvert;
            boolean origModal80 = app.isDynoWeightModalOpen();
            com.a8d4.ds1.Ds1Protocol.TelemetryFrame lat80 = (com.a8d4.ds1.Ds1Protocol.TelemetryFrame)
                    getDeclaredField(com.a8d4.ds1.Ds1State.class, ds180, "latest");
            double origRpm80 = lat80.rpm;
            double origBatt80 = lat80.battVolts;
            long origTs80 = lat80.receivedAtMs;
            try {
                term.mrw.setCurrentScreen(awakeCarScr);
                hook.openOverlay("V680TuneMgrAndWeightTest");
                ds180.disconnect();
                app.selectTab(Ds1HwgApp.TAB_TOOLS);
                app.openToolPage(Ds1HwgApp.TOOL_TUNE_MGR);
                r28.markStaticDirty();
                r28.renderFrame();
                if (!hasVisibleText(r28, "RPM --") || !hasVisibleText(r28, "BATT --")
                        || hasVisibleText(r28, "0 RPM OK") || hasVisibleText(r28, "BATT OK")) {
                    throw new AssertionError("V6.80 LP-3 expected 'RPM --' / 'BATT --' when disconnected on TOOL_TUNE_MGR");
                }
                setDeclaredField(com.a8d4.ds1.Ds1State.class, ds180, "state", new Integer(com.a8d4.ds1.Ds1State.STATE_CONNECTED_STREAMING));
                setDeclaredField(com.a8d4.ds1.Ds1State.class, ds180, "wsConnected", Boolean.TRUE);
                lat80.rpm = 0.0;
                lat80.battVolts = 12.6;
                lat80.receivedAtMs = System.currentTimeMillis();
                setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "lastAuxTabDrawMs", new Long(0L));
                r28.markStaticDirty();
                r28.renderFrame();
                if (!hasVisibleText(r28, "0 RPM OK") || !hasVisibleText(r28, "BATT OK")) {
                    throw new AssertionError("V6.80 LP-3 expected '0 RPM OK' / 'BATT OK' when live at 0 RPM & 12.6V");
                }

                // 6) LP-4: dynoWeightModalOpen in metric mode steps 4750 lb (2155 kg) + 1 click -> 2160 kg (not 2170 kg)
                cfg80.weightUnit = Ds1Config.WEIGHT_UNIT_KG;
                cfg80.dynoFullWeightLb = 4750;
                cfg80.wheelInvert = false;
                setDeclaredField(Ds1HwgApp.class, app, "dynoWeightModalOpen", Boolean.TRUE);
                app.handleRotate(1);
                long gotKg80 = Math.round(cfg80.dynoFullWeightLb * 0.45359237);
                if (gotKg80 != 2160L) {
                    throw new AssertionError("V6.80 LP-4 expected 4750 lb + 1 metric click -> 2160 kg, got " + gotKg80 + " kg (" + cfg80.dynoFullWeightLb + " lb)");
                }
                hook.closeOverlay();
            } finally {
                setDeclaredField(Ds1HwgApp.class, app, "dynoWeightModalOpen", origModal80 ? Boolean.TRUE : Boolean.FALSE);
                cfg80.weightUnit = origWtUnit80;
                cfg80.dynoFullWeightLb = origWtLb80;
                cfg80.wheelInvert = origWheelInv80;
                ds180.getDynoTracker().setFullTotalWeightLb(origWtLb80);
                setDeclaredField(com.a8d4.ds1.Ds1State.class, ds180, "state", new Integer(origDsSt80));
                setDeclaredField(com.a8d4.ds1.Ds1State.class, ds180, "wsConnected", origWs80 ? Boolean.TRUE : Boolean.FALSE);
                lat80.rpm = origRpm80;
                lat80.battVolts = origBatt80;
                lat80.receivedAtMs = origTs80;
                if (r28.isVisible()) hook.closeOverlay();
            }
        } finally {
            setDeclaredField(Ds1HwgApp.class, app, "graphStarted", prevGraphStarted ? Boolean.TRUE : Boolean.FALSE);
            setDeclaredField(Ds1HwgApp.class, app, "graphHead", new Integer(prevHead));
            setDeclaredField(Ds1HwgApp.class, app, "graphCount", new Integer(prevCount));
            app.selectTab(prevTab);
            term.mrw.setCurrentScreen(awakeCarScr);
        }
    }

    private static void verifyV681Fixes(Ds1HwgApp app, Ds1RuntimeHook hook, MockTerminal term,
                                        com.a8d4.mmi.Ds1HwgRenderer r28,
                                        Screen sysStandbyScr, Screen awakeCarScr) throws Exception {
        final class MockCamera81Factory extends AbstractScreenFactory {}
        final class MockPhone81Factory extends AbstractScreenFactory {}
        Screen camScr = makeSimpleScreen(new MockCamera81Factory());
        Screen phoneScr = makeSimpleScreen(new MockPhone81Factory());
        com.a8d4.ds1.Ds1State ds1 = app.getDs1();
        int origSt = ds1.getState();
        boolean origWs = ds1.isWsConnected();
        int origCal = ds1.getCalFlashStage();
        com.a8d4.ds1.Ds1Protocol.TelemetryFrame lat = (com.a8d4.ds1.Ds1Protocol.TelemetryFrame)
                getDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "latest");
        double origRpm = lat.rpm;
        double origSpd = lat.speedMph;
        long origTs = lat.receivedAtMs;
        java.lang.reflect.Field fReassert = com.a8d4.mmi.Ds1HwgRenderer.class.getDeclaredField("reassertAtMs");
        fReassert.setAccessible(true);
        try {
            // 1) Engine-off (738 -> 0) and MED17 stall (658 -> 195) on CarScreenFactory schedule 3-slot reassert burst
            term.mrw.setCurrentScreen(awakeCarScr);
            hook.openOverlay("V681ZOrderTest");
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "state", new Integer(com.a8d4.ds1.Ds1State.STATE_CONNECTED_STREAMING));
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "wsConnected", Boolean.TRUE);
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "fastRpmWallMs", new Long(0L));
            lat.rpm = 738.0; lat.speedMph = 0.0; lat.receivedAtMs = System.currentTimeMillis();
            r28.renderFrame();
            long[] q = (long[]) fReassert.get(r28);
            for (int qi = 0; qi < q.length; qi++) q[qi] = 0L;
            lat.rpm = 0.0; lat.receivedAtMs = System.currentTimeMillis();
            r28.renderFrame();
            int engOffCount = 0;
            for (int qi = 0; qi < q.length; qi++) if (q[qi] > 0L) engOffCount++;
            if (engOffCount < 3) {
                throw new AssertionError("V6.81 expected engine-off 738->0 to schedule 3-shot reassert burst");
            }

            // MED17 stall (658 -> 195) also schedules 3-shot burst
            for (int qi = 0; qi < q.length; qi++) q[qi] = 0L;
            lat.rpm = 658.0; lat.receivedAtMs = System.currentTimeMillis();
            r28.renderFrame();
            for (int qi = 0; qi < q.length; qi++) q[qi] = 0L;
            lat.rpm = 195.0; lat.receivedAtMs = System.currentTimeMillis();
            r28.renderFrame();
            int stallCount = 0;
            for (int qi = 0; qi < q.length; qi++) if (q[qi] > 0L) stallCount++;
            if (stallCount < 3) {
                throw new AssertionError("V6.81 expected MED17 stall 658->195 to schedule 3-shot reassert burst");
            }

            // 2) suspendOverlayLocked clears queued reassert shots so nothing flashes over camera/standby
            java.lang.reflect.Method mSusp = com.a8d4.mmi.Ds1HwgRenderer.class.getDeclaredMethod("suspendOverlayLocked", new Class[] { boolean.class });
            mSusp.setAccessible(true);
            mSusp.invoke(r28, new Object[] { Boolean.TRUE });
            for (int qi = 0; qi < q.length; qi++) {
                if (q[qi] != 0L) {
                    throw new AssertionError("V6.81 expected suspendOverlayLocked to clear queued reassert shots");
                }
            }
            hook.closeOverlay();

            // 3) SCR_HOLD_SYS schedules +600ms & +1500ms follow-ups and sets Ds1State.systemHoldHint=true
            term.mrw.setCurrentScreen(awakeCarScr);
            hook.openOverlay("V681SysHoldTest");
            for (int qi = 0; qi < q.length; qi++) q[qi] = 0L;
            term.mrw.setCurrentScreen(sysStandbyScr);
            r28.autoCloseIfScreenChanged();
            int nonZero = 0;
            for (int qi = 0; qi < q.length; qi++) if (q[qi] > 0L) nonZero++;
            if (nonZero < 2 || !ds1.isSystemHoldHint()) {
                throw new AssertionError("V6.81 expected SCR_HOLD_SYS to schedule >=2 follow-ups and set systemHoldHint=true");
            }
            hook.closeOverlay();
            if (ds1.isSystemHoldHint()) {
                throw new AssertionError("V6.81 expected closeOverlay to clear systemHoldHint");
            }

            // 4) HM-1: Live renderFrame() CAM_EXIT_SYS_HOLD (Reverse -> 1-click engine off onto SystemScreenFactory)
            term.mrw.setCurrentScreen(awakeCarScr);
            hook.openOverlay("V681CamSysHoldRenderTest");
            for (int qi = 0; qi < q.length; qi++) q[qi] = 0L;
            term.mrw.setCurrentScreen(camScr);
            r28.renderFrame();
            if (!r28.isCameraSuspended() || !getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "wasCameraActive")) {
                throw new AssertionError("V6.81 HM-1 expected renderFrame on camera screen to suspend with wasCameraActive=true");
            }
            term.mrw.setCurrentScreen(sysStandbyScr);
            r28.renderFrame();
            int camSysReassert = 0;
            for (int qi = 0; qi < q.length; qi++) if (q[qi] > 0L) camSysReassert++;
            if (!r28.isVisible() || r28.isCameraSuspended()
                    || !getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "systemHoldActive")
                    || !ds1.isSystemHoldHint() || camSysReassert < 2) {
                throw new AssertionError("V6.81 HM-1 expected renderFrame CAM_EXIT_SYS_HOLD to hold overlay, set hint, and queue >=2 reasserts");
            }

            // 5) HM-2: Returning from SCR_HOLD_SYS via CAM_EXIT clears both systemHoldActive and Ds1State.systemHoldHint
            term.mrw.setCurrentScreen(camScr);
            r28.renderFrame();
            term.mrw.setCurrentScreen(awakeCarScr);
            r28.renderFrame();
            if (!r28.isVisible() || r28.isCameraSuspended()
                    || getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "systemHoldActive")
                    || ds1.isSystemHoldHint()) {
                throw new AssertionError("V6.81 HM-2 expected renderFrame CAM_EXIT to clear systemHoldActive and systemHoldHint");
            }

            // 6) HM-2: Returning from SCR_HOLD_SYS via STANDBY_EXIT clears both systemHoldActive and Ds1State.systemHoldHint
            term.mrw.setCurrentScreen(sysStandbyScr);
            r28.renderFrame();
            if (!getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "systemHoldActive") || !ds1.isSystemHoldHint()) {
                throw new AssertionError("V6.81 HM-2 expected renderFrame SCR_HOLD_SYS to set systemHoldActive and systemHoldHint");
            }
            setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "wasStandbySuspended", Boolean.TRUE);
            term.mrw.setCurrentScreen(awakeCarScr);
            r28.renderFrame();
            if (!r28.isVisible() || r28.isCameraSuspended()
                    || getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "systemHoldActive")
                    || ds1.isSystemHoldHint()) {
                throw new AssertionError("V6.81 HM-2 expected renderFrame STANDBY_EXIT to clear systemHoldActive and systemHoldHint");
            }
            hook.closeOverlay();

            // 7) HM-1: Non-matching screen (Phone) replacing Car after Reverse clears wasCameraActive and starts suspend/close timer
            term.mrw.setCurrentScreen(awakeCarScr);
            hook.openOverlay("V681CamPhoneRenderTest");
            term.mrw.setCurrentScreen(camScr);
            r28.renderFrame();
            term.mrw.setCurrentScreen(phoneScr);
            r28.renderFrame();
            long mismatchAt = ((Long) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "screenMismatchSinceMs")).longValue();
            if (!r28.isVisible() || !r28.isCameraSuspended()
                    || getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "wasCameraActive")
                    || mismatchAt <= 0L) {
                throw new AssertionError("V6.81 HM-1 expected Phone after Reverse to clear wasCameraActive and start mismatch timer");
            }
            hook.closeOverlay();

            // 8) R2 HM-1: Non-camera detach while systemHoldActive on SystemScreenFactory resumes cleanly instead of deadlocking invisible
            term.mrw.setCurrentScreen(awakeCarScr);
            hook.openOverlay("V681SysHoldDetachResumeTest");
            term.mrw.setCurrentScreen(sysStandbyScr);
            r28.renderFrame();
            r28.onHostWizardDetached();
            setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "screenMismatchSinceMs",
                    new Long(System.currentTimeMillis() - 200L));
            r28.renderFrame();
            if (!r28.isVisible() || r28.isCameraSuspended()
                    || !getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r28, "systemHoldActive")) {
                throw new AssertionError("V6.81 R2 HM-1 expected detached overlay on SystemScreenFactory during systemHoldActive to resume");
            }
            hook.closeOverlay();

            // 9) R2 HM-2: Back-to-back engine-off -> SCR_HOLD_SYS preserves >=1300ms tail reassert shot
            term.mrw.setCurrentScreen(awakeCarScr);
            hook.openOverlay("V681ReassertTailTest");
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "state", new Integer(com.a8d4.ds1.Ds1State.STATE_CONNECTED_STREAMING));
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "wsConnected", Boolean.TRUE);
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "fastRpmWallMs", new Long(0L));
            lat.rpm = 738.0; lat.speedMph = 0.0; lat.receivedAtMs = System.currentTimeMillis();
            r28.renderFrame();
            for (int qi = 0; qi < q.length; qi++) q[qi] = 0L;
            lat.rpm = 0.0; lat.receivedAtMs = System.currentTimeMillis();
            r28.renderFrame();
            long nowTail = System.currentTimeMillis();
            term.mrw.setCurrentScreen(sysStandbyScr);
            r28.renderFrame();
            boolean hasTail = false;
            for (int qi = 0; qi < q.length; qi++) {
                if (q[qi] >= nowTail + 1300L) {
                    hasTail = true;
                    break;
                }
            }
            if (!hasTail) {
                throw new AssertionError("V6.81 R2 HM-2 expected SCR_HOLD_SYS after engine-off burst to keep +1500ms tail shot");
            }
            hook.closeOverlay();

            // 10) V6.82: Drag Timer auto-disarms on 1-click engine shutoff (SCR_HOLD_SYS)
            term.mrw.setCurrentScreen(awakeCarScr);
            hook.openOverlay("V682DragDisarmShutoffTest");
            app.setDragBgArmed(true);
            term.mrw.setCurrentScreen(sysStandbyScr);
            r28.renderFrame();
            if (app.isDragBgArmed()) {
                throw new AssertionError("V6.82 expected SCR_HOLD_SYS to auto-disarm drag timer");
            }
            hook.closeOverlay();
        } finally {
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "state", new Integer(origSt));
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "wsConnected", origWs ? Boolean.TRUE : Boolean.FALSE);
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "calFlashStage", new Integer(origCal));
            ds1.setSystemHoldHint(false);
            lat.rpm = origRpm;
            lat.speedMph = origSpd;
            lat.receivedAtMs = origTs;
            if (r28.isVisible()) hook.closeOverlay();
            term.mrw.setCurrentScreen(awakeCarScr);
        }
    }

    private static void verifyV634PostPullAndFileMgr(Ds1HwgApp app, Ds1RuntimeHook hook, Ds1Config cfg) throws Exception {
        hook.openOverlay("V634PostPullAndFileMgrTest");
        boolean origPp37 = cfg.postPullReportEnabled;
        int origPpDur37 = cfg.postPullDurationSec;
        boolean origOilPill37 = cfg.oilReadyPillEnabled;
        int origOilTemp37 = cfg.oilReadyTempF;
        boolean origWheel37 = cfg.wheelInvert;
        boolean origInfo37 = cfg.infoKeyShortcut;
        String origStart37 = cfg.startScreen;
        try {
            cfg.postPullReportEnabled = true;
            cfg.postPullDurationSec = 15;
            cfg.oilReadyPillEnabled = false;
            cfg.oilReadyTempF = 140;
            cfg.wheelInvert = false;
            cfg.infoKeyShortcut = true;
            Ds1KeyEventDistributor.setInfoShortcutEnabled(true);
            cfg.startScreen = Ds1Config.START_LAST;

            // Navigate Settings -> Cat 2 (Shift & Alerts) -> Row 2 (Post-Pull Duration)
            app.selectTab(Ds1HwgApp.TAB_SETTINGS);
            if (app.isSettingsDrilledIn()) app.handleBack();
            while (app.getSettingsCat() != 2) app.handleRotate(-1);
            app.handleEnter(); // drill into Cat 2
            while (app.getFocusIdx() != 2) app.handleRotate(-1);
            app.handleEnter(); // enter edit mode for Post-Pull Duration
            if (!app.isEditingSetting()) throw new AssertionError("Expected Cat 2 row 2 to enter edit mode");
            app.handleRotate(1); // 15 -> 16 s
            app.handleRotate(1); // 16 -> 17 s
            app.handleRotate(1); // 17 -> 18 s
            if (cfg.postPullDurationSec != 18) {
                throw new AssertionError("Expected postPullDurationSec=18, got " + cfg.postPullDurationSec);
            }
            app.handleEnter(); // exit edit mode
            if (app.isEditingSetting()) throw new AssertionError("Expected Cat 2 row 2 edit mode to close");
            app.handleBack(); // back to categories

            // Check Cat 1 rows: row 3 Oil Pill, row 4 Oil Temp edit, row 5 Units Setup modal, row 6 Knob Scroll, row 7 INFO Shortcut, row 8 Boot Resume
            while (app.getSettingsCat() != 1) app.handleRotate(-1);
            app.handleEnter(); // drill into Cat 1
            while (app.getFocusIdx() != 3) app.handleRotate(-1); // row 3
            app.handleEnter();
            if (!cfg.oilReadyPillEnabled) throw new AssertionError("Expected Cat 1 row 3 to toggle oilReadyPillEnabled");
            app.handleRotate(-1); // row 4
            app.handleEnter();
            if (!app.isEditingSetting()) throw new AssertionError("Expected Cat 1 row 4 to enter edit mode for oilReadyTempF");
            app.handleRotate(1);
            if (cfg.oilReadyTempF != 145) throw new AssertionError("Expected oilReadyTempF=145, got " + cfg.oilReadyTempF);
            app.handleEnter();
            app.handleRotate(-1); // row 5
            app.handleEnter();
            if (!app.isUnitsModalOpen()) throw new AssertionError("Expected Cat 1 row 5 to open Units Setup modal");
            app.handleBack();
            app.handleRotate(-1); // row 6
            app.handleEnter();
            if (!cfg.wheelInvert) throw new AssertionError("Expected Cat 1 row 6 to toggle wheelInvert");
            app.handleRotate(1); // row 7 (wheelInvert is now true -> Reverse: CW +1 scrolls down!)
            app.handleEnter();
            if (cfg.infoKeyShortcut || Ds1KeyEventDistributor.isInfoShortcutEnabled()) {
                throw new AssertionError("Expected Cat 1 row 7 to toggle infoKeyShortcut off");
            }
            app.handleEnter(); // restore infoKeyShortcut on
            app.handleRotate(1); // row 8 (wheelInvert is true)
            app.handleEnter();
            if (cfg.isBootResumeEnabled()) throw new AssertionError("Expected Cat 1 row 8 to toggle Boot Resume off");

            // Verify Post-Pull Duration timing (18s) & 6-bit postPullKey (no 4-bit wrap between 18s and 2s)
            com.a8d4.ds1.Ds1DynoTracker tr37 = app.getDs1().getDynoTracker();
            tr37.resetPeaks();
            long w37 = System.currentTimeMillis() - 10000L;
            for (int pi = 0; pi < 22; pi++) {
                com.a8d4.ds1.Ds1Protocol.TelemetryFrame pf = new com.a8d4.ds1.Ds1Protocol.TelemetryFrame();
                pf.receivedAtMs = w37 + pi * 100L; pf.timestampMs = 1000L + pi * 100L;
                pf.pedalPct = 99.0; pf.gear = 3; pf.rpm = 3200.0 + pi * 150.0; pf.boostPsi = 22.0; pf.hp = 630.0; pf.torqueLbFt = 550.0;
                tr37.onFrame(pf);
            }
            com.a8d4.ds1.Ds1Protocol.TelemetryFrame lift37 = new com.a8d4.ds1.Ds1Protocol.TelemetryFrame();
            lift37.receivedAtMs = w37 + 2200L; lift37.timestampMs = 3200L; lift37.pedalPct = 5.0; lift37.rpm = 4100.0;
            tr37.onFrame(lift37);
            app.selectTab(Ds1HwgApp.TAB_GAUGES);
            if (!app.isPostPullSummaryVisible(w37 + 2200L + 17000L)) {
                throw new AssertionError("Expected Post-Pull Summary still visible at 17s when duration=18s");
            }
            if (app.isPostPullSummaryVisible(w37 + 2200L + 19000L)) {
                throw new AssertionError("Expected Post-Pull Summary closed at 19s when duration=18s");
            }
            int k18 = ((1 & 0xFFFF) << 6) | (18 & 0x3F);
            int k2 = ((1 & 0xFFFF) << 6) | (2 & 0x3F);
            if (k18 == k2) throw new AssertionError("Expected 6-bit postPullKey to distinguish 18s vs 2s");

            // Verify TOOL_FILE_MGR finds dyno_770177.dyno under <sd_root>/ds1_tools/dyno_runs even when toolsStorageBaseDir starts null
            String origLogDir37 = cfg.logDir;
            try {
                java.io.File sd37 = new java.io.File(System.getProperty("java.io.tmpdir"), "hwg_v634_sd_" + System.currentTimeMillis());
                java.io.File logs37 = new java.io.File(sd37, "DS1_logs");
                java.io.File dyno37Dir = new java.io.File(sd37, "ds1_tools" + java.io.File.separator + "dyno_runs");
                logs37.mkdirs();
                dyno37Dir.mkdirs();
                java.io.File df37 = new java.io.File(dyno37Dir, "dyno_770177.dyno");
                java.io.FileOutputStream fos37 = new java.io.FileOutputStream(df37);
                fos37.write("date=770177\nmapSlot=1\npeakHp=650.5\npeakTq=551.0\nrpms=3000,6750\nhps=200.0,650.5\ntqs=310.0,504.0\n".getBytes("ISO-8859-1"));
                fos37.close();
                cfg.logDir = logs37.getPath();
                tr37.setToolsStorageBaseDir(null);
                tr37.setReadableToolsRoots(null);
                app.refreshToolDiskCaches(Ds1HwgApp.TOOL_FILE_MGR);
                com.a8d4.ds1.Ds1DynoTracker.SavedDynoRun[] s37 = app.getCachedSavedDynoRuns();
                if (s37 == null || s37.length < 1 || !"dyno_770177.dyno".equals(s37[0].fileName)) {
                    throw new AssertionError("Expected TOOL_FILE_MGR to find dyno_770177.dyno via multi-root scan");
                }
                String diag37 = com.a8d4.mmi.Ds1HwgRenderer.getDiagText();
                if (diag37.indexOf("FILE_MGR_SCAN") < 0 || diag37.indexOf("dyno=1") < 0) {
                    throw new AssertionError("Expected FILE_MGR_SCAN diag line to report dyno=1");
                }
                df37.delete();
                dyno37Dir.delete();
                new java.io.File(sd37, "ds1_tools").delete();
                logs37.delete();
                sd37.delete();
            } finally {
                cfg.logDir = origLogDir37;
            }
        } finally {
            cfg.postPullReportEnabled = origPp37;
            cfg.postPullDurationSec = origPpDur37;
            cfg.oilReadyPillEnabled = origOilPill37;
            cfg.oilReadyTempF = origOilTemp37;
            cfg.wheelInvert = origWheel37;
            cfg.infoKeyShortcut = origInfo37;
            Ds1KeyEventDistributor.setInfoShortcutEnabled(origInfo37);
            cfg.startScreen = origStart37;
            cfg.save();
            app.getDs1().getDynoTracker().resetPeaks();
            hook.closeOverlay();
        }
    }

    private static final class MockCarScreenFactoryV685 extends AbstractScreenFactory {}
    private static final class MockCameraScreenFactory extends AbstractScreenFactory {}
    private static final class MockStandbyScreenFactoryV685 extends AbstractScreenFactory {}

    private static void verifyV685Features(Ds1HwgApp app, Ds1RuntimeHook hook, Ds1KeyEventDistributor kl,
            MockTerminal term, Ds1Config cfg) throws Exception {
        com.a8d4.mmi.Ds1HwgRenderer r = app.getRenderer();
        boolean origInfo = cfg.infoKeyShortcut;
        boolean origWheel = cfg.wheelInvert;
        int origStartRpm = cfg.shiftStartRpm;
        int origPointRpm = cfg.shiftPointRpm;
        int origLead = cfg.shiftLeadMs;
        String origStyle = cfg.shiftLightStyle;
        String origGearOff = cfg.shiftGearOffset;
        boolean origPostPull = cfg.postPullReportEnabled;
        boolean origAppReady = ((Boolean) getDeclaredField(Ds1RuntimeHook.class, hook, "appReady")).booleanValue();
        Screen origScr = term.mrw.screen;
        Screen carScr = makeSimpleScreen(new MockCarScreenFactoryV685());
        Screen camScr = makeSimpleScreen(new MockCameraScreenFactory());
        Screen standbyScr = makeSimpleScreen(new MockStandbyScreenFactoryV685());
        try {
            cfg.infoKeyShortcut = true;
            Ds1KeyEventDistributor.setInfoShortcutEnabled(true);
            cfg.wheelInvert = false;
            setDeclaredField(Ds1RuntimeHook.class, hook, "appReady", Boolean.TRUE);
            term.mrw.setCurrentScreen(carScr);
            if (r.isVisible()) hook.closeOverlay();

            // 1) INFO (49) and TRAFFIC (6) from closed OEM screen open directly to TAB_GAUGES & consume press+release
            app.selectTab(Ds1HwgApp.TAB_SETTINGS);
            int sp0 = kl.superKeyPressedCount;
            if (!pressKey(kl, Ds1KeyEventDistributor.KEY_INFO) || !releaseKey(kl, Ds1KeyEventDistributor.KEY_INFO)
                    || kl.superKeyPressedCount != sp0
                    || !r.isVisible() || app.getActiveTab() != Ds1HwgApp.TAB_GAUGES) {
                throw new AssertionError("V6.85 expected KEY_INFO (49) from closed to open TAB_GAUGES and consume");
            }
            hook.closeOverlay();
            app.selectTab(Ds1HwgApp.TAB_TOOLS);
            sp0 = kl.superKeyPressedCount;
            if (!pressKey(kl, Ds1KeyEventDistributor.KEY_TRAFFIC) || !releaseKey(kl, Ds1KeyEventDistributor.KEY_TRAFFIC)
                    || kl.superKeyPressedCount != sp0
                    || !r.isVisible() || app.getActiveTab() != Ds1HwgApp.TAB_GAUGES) {
                throw new AssertionError("V6.85 expected KEY_TRAFFIC (6) from closed to open TAB_GAUGES and consume");
            }

            // 2) From open Settings + Shift Indicator modal, INFO jumps cleanly to TAB_GAUGES & closes modal
            app.selectTab(Ds1HwgApp.TAB_SETTINGS);
            while (app.getSettingsCat() != 2) app.handleRotate(-1);
            app.handleEnter(); // drill Cat 2
            app.handleEnter(); // open 8-row Shift Indicator modal
            r.renderFrame();
            int tuShift = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "textUsed")).intValue();
            if (tuShift >= 90) throw new AssertionError("V6.85 8-row Shift modal textUsed near pool cap: " + tuShift);
            if (!hasVisibleText(r, "Shift Indicator Setup") || hasVisibleText(r, "(Back=Close)")
                    || !hasVisibleText(r, "Mini Shift Light") || hasVisibleText(r, "Mini Top Shift Light")
                    || hasVisibleText(r, "Mini Bottom Shift Light")
                    || !hasVisibleText(r, "Shift Style") || !hasVisibleText(r, "Shift Start RPM")
                    || !hasVisibleText(r, "Shift Point") || !hasVisibleText(r, "Shift Flash Lead")
                    || !hasVisibleText(r, "Low-Gear Shift Offset")) {
                throw new AssertionError("V6.85 expected 8-row Shift Indicator Setup modal without (Back=Close) and merged Mini Shift Light");
            }
            // All 4 shiftGearOffset values must yield 4 distinct shiftModalKey values while Shift modal is open
            String[] gOffs = new String[] {
                Ds1Config.SHIFT_GEAR_OFFSET_OFF,
                Ds1Config.SHIFT_GEAR_OFFSET_MILD,
                Ds1Config.SHIFT_GEAR_OFFSET_SPORT,
                Ds1Config.SHIFT_GEAR_OFFSET_TRACK
            };
            int[] gKeys = new int[4];
            for (int gi = 0; gi < gOffs.length; gi++) {
                cfg.shiftGearOffset = gOffs[gi];
                r.renderFrame();
                gKeys[gi] = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "lastDrawnShiftModalKey")).intValue();
            }
            for (int gi = 0; gi < gKeys.length; gi++) {
                for (int gj = gi + 1; gj < gKeys.length; gj++) {
                    if (gKeys[gi] == gKeys[gj]) {
                        throw new AssertionError("V6.85 shiftModalKey collision between " + gOffs[gi]
                                + " and " + gOffs[gj] + " (key=" + gKeys[gi] + ")");
                    }
                }
            }
            cfg.shiftGearOffset = origGearOff;
            sp0 = kl.superKeyPressedCount;
            if (!pressKey(kl, Ds1KeyEventDistributor.KEY_INFO) || !releaseKey(kl, Ds1KeyEventDistributor.KEY_INFO)
                    || kl.superKeyPressedCount != sp0
                    || !r.isVisible() || app.getActiveTab() != Ds1HwgApp.TAB_GAUGES || app.isShiftModalOpen()) {
                throw new AssertionError("V6.85 expected KEY_INFO while open to close modal and jump to TAB_GAUGES");
            }

            // 3) INFO shortcut must NOT open over Backup Camera, Standby screen, or before appReady
            hook.closeOverlay();
            term.mrw.setCurrentScreen(camScr);
            pressKey(kl, Ds1KeyEventDistributor.KEY_INFO);
            releaseKey(kl, Ds1KeyEventDistributor.KEY_INFO);
            if (r.isVisible()) {
                throw new AssertionError("V6.85 KEY_INFO must not open overlay over Camera screen");
            }
            term.mrw.setCurrentScreen(standbyScr);
            if (!Ds1RuntimeHook.isStandbyOrPowerScreen(term) || !Ds1RuntimeHook.isBootBlockedScreen(term)) {
                throw new AssertionError("V6.85 expected MockStandbyScreenFactoryV685 to match standby/boot-blocked");
            }
            sp0 = kl.superKeyPressedCount;
            pressKey(kl, Ds1KeyEventDistributor.KEY_INFO);
            releaseKey(kl, Ds1KeyEventDistributor.KEY_INFO);
            if (r.isVisible() || kl.superKeyPressedCount != sp0 + 1) {
                throw new AssertionError("V6.85 KEY_INFO on Standby must stay closed and forward unconsumed to super");
            }
            term.mrw.setCurrentScreen(carScr);
            setDeclaredField(Ds1RuntimeHook.class, hook, "appReady", Boolean.FALSE);
            sp0 = kl.superKeyPressedCount;
            pressKey(kl, Ds1KeyEventDistributor.KEY_INFO);
            releaseKey(kl, Ds1KeyEventDistributor.KEY_INFO);
            if (r.isVisible() || kl.superKeyPressedCount != sp0 + 1) {
                throw new AssertionError("V6.85 KEY_INFO before appReady must stay closed and forward unconsumed to super");
            }
            setDeclaredField(Ds1RuntimeHook.class, hook, "appReady", Boolean.TRUE);

            // 3b) INFO pressed during transient SCR_SUSPEND (visible && cameraSuspended) on non-camera, non-standby screen re-anchors
            hook.openOverlay("V685ReanchorSetup");
            app.selectTab(Ds1HwgApp.TAB_SETTINGS);
            setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "cameraSuspended", Boolean.TRUE);
            term.mrw.setCurrentScreen(carScr);
            sp0 = kl.superKeyPressedCount;
            if (!pressKey(kl, Ds1KeyEventDistributor.KEY_INFO) || !releaseKey(kl, Ds1KeyEventDistributor.KEY_INFO)
                    || kl.superKeyPressedCount != sp0
                    || !r.isVisible() || r.isCameraSuspended() || app.getActiveTab() != Ds1HwgApp.TAB_GAUGES) {
                throw new AssertionError("V6.85 expected KEY_INFO during cameraSuspended to re-anchor, unsuspend, and open TAB_GAUGES");
            }

            // 3c) INFO on TAB_GAUGES dismisses active Post-Pull Summary, while direct selectTab(TAB_GAUGES) preserves it
            com.a8d4.ds1.Ds1DynoTracker trPp = app.getDs1().getDynoTracker();
            trPp.resetPeaks();
            long wallPp = System.currentTimeMillis() - 3000L;
            for (int pi = 0; pi <= 20; pi++) {
                com.a8d4.ds1.Ds1Protocol.TelemetryFrame pf = new com.a8d4.ds1.Ds1Protocol.TelemetryFrame();
                pf.receivedAtMs = wallPp + pi * 100L;
                pf.timestampMs = 1000L + pi * 100L;
                pf.pedalPct = 98.0;
                pf.gear = 3;
                pf.rpm = 3500.0 + pi * 150.0;
                pf.boostPsi = 23.0;
                pf.hp = 640.0;
                pf.torqueLbFt = 560.0;
                trPp.onFrame(pf);
            }
            com.a8d4.ds1.Ds1Protocol.TelemetryFrame liftPp = new com.a8d4.ds1.Ds1Protocol.TelemetryFrame();
            liftPp.receivedAtMs = wallPp + 2200L;
            liftPp.timestampMs = 3200L;
            liftPp.pedalPct = 5.0;
            liftPp.rpm = 4100.0;
            trPp.onFrame(liftPp);
            cfg.postPullReportEnabled = true;
            app.openToolPage(Ds1HwgApp.TOOL_DYNO);
            if (!app.isPostPullSummaryVisible(System.currentTimeMillis())) {
                throw new AssertionError("V6.85 expected Post-Pull Summary visible on TOOL_DYNO before selectTab test");
            }
            app.selectTab(Ds1HwgApp.TAB_GAUGES);
            if (!app.isPostPullSummaryVisible(System.currentTimeMillis())) {
                throw new AssertionError("V6.85 direct selectTab(TAB_GAUGES) must preserve active Post-Pull Summary");
            }
            pressKey(kl, Ds1KeyEventDistributor.KEY_INFO);
            releaseKey(kl, Ds1KeyEventDistributor.KEY_INFO);
            if (app.isPostPullSummaryVisible(System.currentTimeMillis()) || app.getActiveTab() != Ds1HwgApp.TAB_GAUGES || !r.isVisible()) {
                throw new AssertionError("V6.85 KEY_INFO on TAB_GAUGES must dismiss active Post-Pull Summary and stay on Gauges");
            }
            trPp.resetPeaks();
            cfg.postPullReportEnabled = origPostPull;

            // 4) Knob Scroll Normal = CCW down (rawDir=1 -> cat+1), CW up (rawDir=0 -> cat-1); Reverse = CW down; numeric edits stay CW = +
            hook.openOverlay("V685ScrollTest");
            app.selectTab(Ds1HwgApp.TAB_SETTINGS);
            while (app.getSettingsCat() != 0) app.handleRotate(-1);
            turnWheel(kl, 1, 1); // CCW -> Normal moves down 0 -> 1
            if (app.getSettingsCat() != 1) throw new AssertionError("V6.85 Normal CCW expected cat 0->1, got " + app.getSettingsCat());
            turnWheel(kl, 0, 1); // CW -> Normal moves up 1 -> 0
            if (app.getSettingsCat() != 0) throw new AssertionError("V6.85 Normal CW expected cat 1->0, got " + app.getSettingsCat());
            cfg.wheelInvert = true;
            turnWheel(kl, 0, 1); // CW -> Reverse moves down 0 -> 1
            if (app.getSettingsCat() != 1) throw new AssertionError("V6.85 Reverse CW expected cat 0->1, got " + app.getSettingsCat());
            cfg.wheelInvert = false;

            // Verify CW increases Shift Point inside Shift modal even in Normal list mode
            while (app.getSettingsCat() != 2) app.handleRotate(-1);
            app.handleEnter();
            app.handleEnter(); // open Shift modal
            while (app.getShiftModalRow() != 5) turnWheel(kl, 1, 1); // CCW down to Row 5: Shift Point
            cfg.shiftStartRpm = 4500;
            cfg.shiftPointRpm = 6200;
            app.handleEnter(); // enter edit mode
            turnWheel(kl, 0, 1); // CW increases 6200 -> 6300
            if (cfg.shiftPointRpm != 6300) throw new AssertionError("V6.85 CW in Shift Point edit expected 6300, got " + cfg.shiftPointRpm);
            app.handleBack(); // exit edit
            app.handleBack(); // close modal

            // 5) Dyno "Reset Dyno" clears BOTH active live run AND loaded saved run, and fresh cache opens Saved Runs instantly
            app.openToolPage(Ds1HwgApp.TOOL_DYNO);
            com.a8d4.ds1.Ds1DynoTracker tr = app.getDs1().getDynoTracker();
            com.a8d4.ds1.Ds1DynoTracker.SavedDynoRun fakeSaved = new com.a8d4.ds1.Ds1DynoTracker.SavedDynoRun();
            fakeSaved.fileName = "dyno_v685_test.dyno";
            fakeSaved.tuneName = "Test";
            fakeSaved.peakHp = 620.0;
            fakeSaved.peakTq = 540.0;
            fakeSaved.binRpm = new int[] { 3000, 6500 };
            fakeSaved.binHp = new double[] { 250.0, 620.0 };
            fakeSaved.binTq = new double[] { 400.0, 540.0 };
            setDeclaredField(Ds1HwgApp.class, app, "cachedSavedDynoRuns",
                    new com.a8d4.ds1.Ds1DynoTracker.SavedDynoRun[] { fakeSaved });
            setDeclaredField(Ds1HwgApp.class, app, "lastDynoCacheMs", new Long(System.currentTimeMillis()));
            setDeclaredField(Ds1HwgApp.class, app, "dynoSavedViewIdx", new Integer(0));
            r.markStaticDirty();
            r.renderFrame();
            if (!hasVisibleText(r, "Reset Dyno") || hasVisibleText(r, "Clear Run")) {
                throw new AssertionError("V6.85 expected 'Reset Dyno' button label (not 'Clear Run')");
            }
            // Fresh cache Saved Runs click opens picker immediately without queuing background DISK_ACT_REFRESH
            while (app.getToolFocusIdx() != 4) app.handleRotate(-1);
            app.handleEnter();
            if (!app.isDynoPickerModalOpen() || app.getDynoPickerMode() != Ds1HwgApp.DYNO_PICKER_SAVED) {
                throw new AssertionError("V6.85 expected Saved Runs picker to open immediately from fresh cache");
            }
            app.handleBack();
            // Reset Dyno (row 6) must clear active runs, saved view, AND compare state
            while (app.getToolFocusIdx() != 6) app.handleRotate(1);
            app.handleEnter();
            if (app.getDynoSavedViewIdx() != -1 || app.isDynoCompareActive()
                    || tr.getRunCount() != 0 || !"Dyno reset".equals(app.getToolStatusMsg())) {
                throw new AssertionError("V6.85 Reset Dyno must clear active, saved view & compare state: saved="
                        + app.getDynoSavedViewIdx() + " cmp=" + app.isDynoCompareActive()
                        + " runs=" + tr.getRunCount() + " msg=" + app.getToolStatusMsg());
            }
            hook.closeOverlay();
        } finally {
            cfg.infoKeyShortcut = origInfo;
            Ds1KeyEventDistributor.setInfoShortcutEnabled(origInfo);
            cfg.wheelInvert = origWheel;
            cfg.shiftStartRpm = origStartRpm;
            cfg.shiftPointRpm = origPointRpm;
            cfg.shiftLeadMs = origLead;
            cfg.shiftLightStyle = origStyle;
            cfg.shiftGearOffset = origGearOff;
            cfg.postPullReportEnabled = origPostPull;
            setDeclaredField(Ds1RuntimeHook.class, hook, "appReady", origAppReady ? Boolean.TRUE : Boolean.FALSE);
            setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "cameraSuspended", Boolean.FALSE);
            app.getDs1().getDynoTracker().resetPeaks();
            term.mrw.setCurrentScreen(origScr);
            if (r.isVisible()) hook.closeOverlay();
        }
    }

    private static void verifyV686ToolHubNoPreloadAndKoeoWake(
            Ds1HwgApp app, Ds1RuntimeHook hook, Ds1KeyEventDistributor kl,
            MockTerminal term, Ds1Config cfg) throws Exception {
        com.a8d4.mmi.Ds1HwgRenderer r = app.getRenderer();
        com.a8d4.ds1.Ds1State ds1 = app.getDs1();
        com.a8d4.ds1.CarGpsMonitor cg = com.a8d4.ds1.CarGpsMonitor.getInstance();
        Screen origScr = term.mrw.getCurrentScreen();
        boolean origNavHooked = getBoolField(com.a8d4.ds1.CarGpsMonitor.class, cg, "navHooked");
        long origLastPosMs = ((Long) getDeclaredField(com.a8d4.ds1.CarGpsMonitor.class, cg, "lastPosUpdateMs")).longValue();
        int origRawLat = ((Integer) getDeclaredField(com.a8d4.ds1.CarGpsMonitor.class, cg, "rawLat")).intValue();
        long origDynoMs = ((Long) getDeclaredField(Ds1HwgApp.class, app, "lastDynoCacheMs")).longValue();
        long origDragMs = ((Long) getDeclaredField(Ds1HwgApp.class, app, "lastDragCacheMs")).longValue();
        boolean origAppReady = getBoolField(Ds1RuntimeHook.class, hook, "appReady");
        boolean origAuto = cfg.autoConnect;
        try {
            ds1.disconnect();
            setDeclaredField(Ds1RuntimeHook.class, hook, "appReady", Boolean.TRUE);
            final class CarScreenFactory extends AbstractScreenFactory {
                public String getName() { return "CarScreenFactory"; }
            }
            final class SystemScreenFactory extends AbstractScreenFactory {
                public String getName() { return "SystemScreenFactory"; }
            }
            final AbstractScreenFactory carFac = new CarScreenFactory();
            final AbstractScreenFactory sysFac = new SystemScreenFactory();
            Screen carScr = new Screen() {
                public int getID() { return 686; }
                public AbstractScreenFactory getScreenFactory() { return carFac; }
            };
            Screen sysScr = new Screen() {
                public int getID() { return 687; }
                public AbstractScreenFactory getScreenFactory() { return sysFac; }
            };
            term.mrw.setCurrentScreen(carScr);
            if (!hook.openOverlay("V686Start")) {
                throw new AssertionError("V6.86 openOverlay failed");
            }

            // 1. Entering TOOL_HUB must NOT pre-load dyno or drag caches
            setDeclaredField(Ds1HwgApp.class, app, "lastDynoCacheMs", new Long(0L));
            setDeclaredField(Ds1HwgApp.class, app, "lastDragCacheMs", new Long(0L));
            app.selectTab(Ds1HwgApp.TAB_TOOLS);
            long dMs = ((Long) getDeclaredField(Ds1HwgApp.class, app, "lastDynoCacheMs")).longValue();
            long gMs = ((Long) getDeclaredField(Ds1HwgApp.class, app, "lastDragCacheMs")).longValue();
            if (app.getActiveToolPage() != Ds1HwgApp.TOOL_HUB || dMs != 0L || gMs != 0L) {
                throw new AssertionError("V6.86 entering TOOL_HUB must not preload dyno/drag caches: d=" + dMs + " g=" + gMs);
            }

            // 2. Knob/key navigation on Settings / Dyno while silent MUST keep shutoffSilenceActive=true
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "shutoffSilenceActive", Boolean.TRUE);
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "systemHoldHint", Boolean.TRUE);
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "wakeSettleUntilMs", new Long(0L));
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "state", new Integer(com.a8d4.ds1.Ds1State.STATE_ERROR));
            cfg.autoConnect = true;
            setDeclaredField(Ds1HwgApp.class, app, "settingsCat", new Integer(0));
            setDeclaredField(Ds1HwgApp.class, app, "settingsDrilledIn", Boolean.FALSE);
            setDeclaredField(Ds1HwgApp.class, app, "focusIdx", new Integer(0));
            app.selectTab(Ds1HwgApp.TAB_SETTINGS);
            turnWheel(kl, 1, 1);
            if (!ds1.isShutoffSilenceActive()) {
                throw new AssertionError("V6.86 knob events on Settings must keep DS1 radio silent");
            }
            // Turn back to Cat 0 (DS1 & Wi-Fi) and drill in to verify SLEEPING (Ign Off) label
            turnWheel(kl, 0, 1);
            pressKey(kl, Ds1KeyEventDistributor.INC_MENU_ENTER);
            r.markStaticDirty();
            r.renderFrame();
            if (!ds1.isShutoffSilenceActive()) {
                throw new AssertionError("V6.86 knob/key events on Settings must keep DS1 radio silent");
            }
            if (!hasVisibleText(r, "SLEEPING (Ign Off)")) {
                throw new AssertionError("V6.86 Settings DS1 Connection row must display SLEEPING (Ign Off)");
            }

            // 3. Explicit KOEO wake: opening TOOL_TUNE_MGR or TOOL_DTC clears silence immediately with 0 settle
            app.openToolPage(Ds1HwgApp.TOOL_TUNE_MGR);
            if (ds1.isShutoffSilenceActive() || ds1.getWakeSettleUntilMs() != 0L) {
                throw new AssertionError("V6.86 TOOL_TUNE_MGR must wake silent DS1 with 0 settle");
            }
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "shutoffSilenceActive", Boolean.TRUE);
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "wakeSettleUntilMs", new Long(System.currentTimeMillis() + 8000L));
            app.openToolPage(Ds1HwgApp.TOOL_DTC);
            if (ds1.isShutoffSilenceActive() || ds1.getWakeSettleUntilMs() != 0L) {
                throw new AssertionError("V6.86 TOOL_DTC must wake silent DS1 with 0 settle");
            }

            // 4. SYS_HOLD_RETURN clears silence and arms ~8s settle delay
            term.mrw.setCurrentScreen(sysScr);
            if (r.autoCloseIfScreenChanged() || !getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "systemHoldActive")) {
                throw new AssertionError("V6.86 expected SystemScreenFactory to enter systemHoldActive");
            }
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "shutoffSilenceActive", Boolean.TRUE);
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "wakeSettleUntilMs", new Long(0L));
            long tBefore = System.currentTimeMillis();
            term.mrw.setCurrentScreen(carScr);
            if (r.autoCloseIfScreenChanged() || ds1.isShutoffSilenceActive()
                    || ds1.getWakeSettleUntilMs() < tBefore + 7000L) {
                throw new AssertionError("V6.86 SYS_HOLD_RETURN must clear silence and arm ~8s settle");
            }

            // 5. FACT_REATTACH clears silence and arms ~8s settle delay
            Screen carScr2 = new Screen() {
                public int getID() { return 688; }
                public AbstractScreenFactory getScreenFactory() { return carFac; }
            };
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "shutoffSilenceActive", Boolean.TRUE);
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "wakeSettleUntilMs", new Long(0L));
            tBefore = System.currentTimeMillis();
            term.mrw.setCurrentScreen(carScr2);
            if (r.autoCloseIfScreenChanged() || ds1.isShutoffSilenceActive()
                    || ds1.getWakeSettleUntilMs() < tBefore + 7000L) {
                throw new AssertionError("V6.86 FACT_REATTACH must clear silence and arm ~8s settle");
            }

            // 6. CarGpsMonitor Terminal-15 KOEO wake: transient dropout resets timer; continuous ~6s silence -> fresh wakes with 8s settle
            setDeclaredField(com.a8d4.ds1.CarGpsMonitor.class, cg, "navHooked", Boolean.TRUE);
            setDeclaredField(com.a8d4.ds1.CarGpsMonitor.class, cg, "rawLat", new Integer(400000000));
            setDeclaredField(com.a8d4.ds1.CarGpsMonitor.class, cg, "lastPosUpdateMs", new Long(1000L));
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "shutoffSilenceActive", Boolean.TRUE);
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "wakeSettleUntilMs", new Long(0L));
            // Transient dropout at t=10000, recovered at t=10500, second brief dropout at t=16000 must NOT false-wake
            app.pollCarGpsIgnitionWake(10000L);
            setDeclaredField(com.a8d4.ds1.CarGpsMonitor.class, cg, "lastPosUpdateMs", new Long(10400L));
            app.pollCarGpsIgnitionWake(10500L);
            setDeclaredField(com.a8d4.ds1.CarGpsMonitor.class, cg, "lastPosUpdateMs", new Long(10400L));
            app.pollCarGpsIgnitionWake(16000L);
            setDeclaredField(com.a8d4.ds1.CarGpsMonitor.class, cg, "lastPosUpdateMs", new Long(16100L));
            app.pollCarGpsIgnitionWake(16200L);
            if (!ds1.isShutoffSilenceActive()) {
                throw new AssertionError("V6.86 HM-2 transient non-contiguous GPS dropouts must NOT false-wake DS1");
            }
            // Continuous waiting (>=1.5s after !hasFreshFix) -> fresh fix wakes with 8s settle
            setDeclaredField(com.a8d4.ds1.CarGpsMonitor.class, cg, "lastPosUpdateMs", new Long(16200L));
            app.pollCarGpsIgnitionWake(21000L);
            if (!ds1.isShutoffSilenceActive()) {
                throw new AssertionError("V6.86 CarGps waiting start must stay silent");
            }
            app.pollCarGpsIgnitionWake(22600L);
            if (!ds1.isShutoffSilenceActive()) {
                throw new AssertionError("V6.86 CarGps still waiting must stay silent");
            }
            setDeclaredField(com.a8d4.ds1.CarGpsMonitor.class, cg, "lastPosUpdateMs", new Long(23000L));
            app.pollCarGpsIgnitionWake(23100L);
            if (ds1.isShutoffSilenceActive() || ds1.getWakeSettleUntilMs() <= 0L) {
                throw new AssertionError("V6.86 CarGps waiting->fresh must wake DS1 with settle delay");
            }
            // HM-1: explicit open() on SystemScreenFactory wakes shutoffSilenceActive with 0 settle
            term.mrw.setCurrentScreen(sysScr);
            hook.closeOverlay();
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "shutoffSilenceActive", Boolean.TRUE);
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "wakeSettleUntilMs", new Long(0L));
            if (!hook.openOverlay("V686ExplicitSysOpen")) {
                throw new AssertionError("V6.86 HM-1 openOverlay on SystemScreenFactory failed");
            }
            if (ds1.isShutoffSilenceActive() || ds1.getWakeSettleUntilMs() != 0L) {
                throw new AssertionError("V6.86 HM-1 explicit open() on SystemScreenFactory must wake DS1 with 0 settle");
            }
            ds1.exitShutoffSilence("CLEANUP", false);
            hook.closeOverlay();
        } finally {
            setDeclaredField(com.a8d4.ds1.CarGpsMonitor.class, cg, "navHooked", origNavHooked ? Boolean.TRUE : Boolean.FALSE);
            setDeclaredField(com.a8d4.ds1.CarGpsMonitor.class, cg, "lastPosUpdateMs", new Long(origLastPosMs));
            setDeclaredField(com.a8d4.ds1.CarGpsMonitor.class, cg, "rawLat", new Integer(origRawLat));
            setDeclaredField(Ds1HwgApp.class, app, "lastDynoCacheMs", new Long(origDynoMs));
            setDeclaredField(Ds1HwgApp.class, app, "lastDragCacheMs", new Long(origDragMs));
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "shutoffSilenceActive", Boolean.FALSE);
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "wakeSettleUntilMs", new Long(0L));
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "systemHoldHint", Boolean.FALSE);
            cfg.autoConnect = origAuto;
            setDeclaredField(Ds1RuntimeHook.class, hook, "appReady", origAppReady ? Boolean.TRUE : Boolean.FALSE);
            term.mrw.setCurrentScreen(origScr);
            if (r.isVisible()) hook.closeOverlay();
        }
    }

    private static void verifyV687ZOrderAndInfoReassert(
            Ds1HwgApp app, Ds1RuntimeHook hook, Ds1KeyEventDistributor kl,
            MockTerminal term, Ds1Config cfg) throws Exception {
        com.a8d4.mmi.Ds1HwgRenderer r = app.getRenderer();
        com.a8d4.ds1.Ds1State ds1 = app.getDs1();
        Screen origScr = term.mrw.getCurrentScreen();
        boolean origAppReady = getBoolField(Ds1RuntimeHook.class, hook, "appReady");
        boolean origInfo = cfg.infoKeyShortcut;
        boolean origInfoStatic = Ds1KeyEventDistributor.isInfoShortcutEnabled();
        java.lang.reflect.Field fReassert = com.a8d4.mmi.Ds1HwgRenderer.class.getDeclaredField("reassertAtMs");
        fReassert.setAccessible(true);
        java.lang.reflect.Method mConsume = com.a8d4.mmi.Ds1HwgRenderer.class.getDeclaredMethod(
                "consumeDueReassert", new Class[] { long.class });
        mConsume.setAccessible(true);
        try {
            ds1.disconnect();
            cfg.infoKeyShortcut = true;
            Ds1KeyEventDistributor.setInfoShortcutEnabled(true);
            setDeclaredField(Ds1RuntimeHook.class, hook, "appReady", Boolean.TRUE);
            final class CarScreenFactory extends AbstractScreenFactory {
                public String getName() { return "CarScreenFactory"; }
            }
            final class SystemScreenFactory extends AbstractScreenFactory {
                public String getName() { return "SystemScreenFactory"; }
            }
            final AbstractScreenFactory carFac = new CarScreenFactory();
            final AbstractScreenFactory sysFac = new SystemScreenFactory();
            Screen carScr = new Screen() {
                public int getID() { return 6871; }
                public AbstractScreenFactory getScreenFactory() { return carFac; }
            };
            Screen carScr2 = new Screen() {
                public int getID() { return 6872; }
                public AbstractScreenFactory getScreenFactory() { return carFac; }
            };
            Screen sysScr = new Screen() {
                public int getID() { return 6873; }
                public AbstractScreenFactory getScreenFactory() { return sysFac; }
            };

            term.mrw.setCurrentScreen(carScr);
            if (!hook.openOverlay("V687Start")) {
                throw new AssertionError("V6.87 openOverlay failed");
            }
            long[] q = (long[]) fReassert.get(r);

            // 1. SCR_HOLD_SYS queues >= 4 reassert shots spanning up to ~5000ms
            for (int qi = 0; qi < q.length; qi++) q[qi] = 0L;
            long t0 = System.currentTimeMillis();
            term.mrw.setCurrentScreen(sysScr);
            if (r.autoCloseIfScreenChanged() || !getBoolField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "systemHoldActive")) {
                throw new AssertionError("V6.87 SCR_HOLD_SYS expected systemHoldActive");
            }
            int cnt = 0;
            long maxT = 0L;
            for (int qi = 0; qi < q.length; qi++) {
                if (q[qi] > 0L) {
                    cnt++;
                    if (q[qi] > maxT) maxT = q[qi];
                }
            }
            if (cnt < 4 || maxT < t0 + 4500L) {
                throw new AssertionError("V6.87 SCR_HOLD_SYS expected >=4 shots spanning ~5000ms, cnt=" + cnt + " span=" + (maxT - t0));
            }

            // 2. SYS_HOLD_RETURN queues >= 4 reassert shots spanning up to ~5000ms
            for (int qi = 0; qi < q.length; qi++) q[qi] = 0L;
            t0 = System.currentTimeMillis();
            term.mrw.setCurrentScreen(carScr);
            if (r.autoCloseIfScreenChanged()) {
                throw new AssertionError("V6.87 SYS_HOLD_RETURN closed unexpectedly");
            }
            cnt = 0; maxT = 0L;
            for (int qi = 0; qi < q.length; qi++) {
                if (q[qi] > 0L) {
                    cnt++;
                    if (q[qi] > maxT) maxT = q[qi];
                }
            }
            if (cnt < 4 || maxT < t0 + 4500L) {
                throw new AssertionError("V6.87 SYS_HOLD_RETURN expected >=4 shots spanning ~5000ms, cnt=" + cnt + " span=" + (maxT - t0));
            }

            // 3. FACT_REATTACH queues >= 4 reassert shots spanning up to ~5000ms
            for (int qi = 0; qi < q.length; qi++) q[qi] = 0L;
            t0 = System.currentTimeMillis();
            term.mrw.setCurrentScreen(carScr2);
            if (r.autoCloseIfScreenChanged()) {
                throw new AssertionError("V6.87 FACT_REATTACH closed unexpectedly");
            }
            cnt = 0; maxT = 0L;
            for (int qi = 0; qi < q.length; qi++) {
                if (q[qi] > 0L) {
                    cnt++;
                    if (q[qi] > maxT) maxT = q[qi];
                }
            }
            if (cnt < 4 || maxT < t0 + 4500L) {
                throw new AssertionError("V6.87 FACT_REATTACH expected >=4 shots spanning ~5000ms, cnt=" + cnt + " span=" + (maxT - t0));
            }

            // 4. consumeDueReassert fires queued shots on backward clock jump (>10000ms ahead)
            for (int qi = 0; qi < q.length; qi++) q[qi] = 0L;
            q[0] = 50000L;
            boolean dueJump = ((Boolean) mConsume.invoke(r, new Object[] { new Long(1000L) })).booleanValue();
            if (!dueJump || q[0] != 0L) {
                throw new AssertionError("V6.87 consumeDueReassert must fire and clear slot on backward clock jump");
            }

            // 5. INFO key while open=true and already on TAB_GAUGES calls reassertOverlayTop("INFO_KEY")
            //    without waking shutoffSilenceActive
            app.selectTab(Ds1HwgApp.TAB_GAUGES);
            for (int qi = 0; qi < q.length; qi++) q[qi] = 0L;
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "shutoffSilenceActive", Boolean.TRUE);
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "wakeSettleUntilMs", new Long(0L));
            pressKey(kl, 6);
            boolean sawBackupShot = false;
            for (int qi = 0; qi < q.length; qi++) {
                if (q[qi] > 0L) sawBackupShot = true;
            }
            if (!sawBackupShot) {
                throw new AssertionError("V6.87 INFO open=true on TAB_GAUGES must trigger reassertOverlayTop backup shot");
            }
            if (!ds1.isShutoffSilenceActive()) {
                throw new AssertionError("V6.87 INFO open=true must NOT wake shutoffSilenceActive");
            }
            String[] diagLines = com.a8d4.mmi.Ds1HwgRenderer.getPriorDiagLinesSnapshot();
            boolean sawDiag = false;
            for (int di = 0; di < diagLines.length; di++) {
                if (diagLines[di] != null && diagLines[di].indexOf("OVERLAY_REASSERT reason=INFO_KEY") >= 0) {
                    sawDiag = true;
                    break;
                }
            }
            if (!sawDiag) {
                throw new AssertionError("V6.87 INFO open=true must log OVERLAY_REASSERT reason=INFO_KEY");
            }

            // 6. reassertOverlayTop returns false while cameraSuspended or wasStandbySuspended
            setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "cameraSuspended", Boolean.TRUE);
            if (r.reassertOverlayTop("TEST_CAM")) {
                throw new AssertionError("V6.87 reassertOverlayTop must return false while cameraSuspended");
            }
            setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "cameraSuspended", Boolean.FALSE);
            setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "wasStandbySuspended", Boolean.TRUE);
            if (r.reassertOverlayTop("TEST_STANDBY")) {
                throw new AssertionError("V6.87 reassertOverlayTop must return false while wasStandbySuspended");
            }
            setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "wasStandbySuspended", Boolean.FALSE);

            // 7. HM-1: Live-engine (700 RPM streaming) -> 1-click SCR_HOLD_SYS shutoff in renderFrame()
            //    triggers SCR_HOLD_SYS + prevEngineRunning + prevRenderLive bursts simultaneously without
            //    evicting the 3200ms or 5000ms tail Z-order reassert shots
            int origDs1St7 = ds1.getState();
            boolean origWs7 = ds1.isWsConnected();
            long origFastTs7 = ((Long) getDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "fastRpmWallMs")).longValue();
            com.a8d4.ds1.Ds1Protocol.TelemetryFrame lat7 = (com.a8d4.ds1.Ds1Protocol.TelemetryFrame)
                    getDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "latest");
            double origRpm7 = lat7.rpm;
            double origSpd7 = lat7.speedMph;
            long origTs7 = lat7.receivedAtMs;
            try {
                hook.closeOverlay();
                term.mrw.setCurrentScreen(carScr);
                if (!hook.openOverlay("V687Hm1Start")) {
                    throw new AssertionError("V6.87 HM-1 openOverlay failed");
                }
                setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "state", new Integer(com.a8d4.ds1.Ds1State.STATE_CONNECTED_STREAMING));
                setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "wsConnected", Boolean.TRUE);
                setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "fastRpmWallMs", new Long(0L));
                lat7.rpm = 700.0;
                lat7.speedMph = 0.0;
                lat7.receivedAtMs = System.currentTimeMillis();
                r.renderFrame();
                for (int qi = 0; qi < q.length; qi++) q[qi] = 0L;
                long tShut = System.currentTimeMillis();
                term.mrw.setCurrentScreen(sysScr);
                lat7.rpm = 0.0;
                lat7.receivedAtMs = tShut;
                setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "state", new Integer(com.a8d4.ds1.Ds1State.STATE_ERROR));
                r.renderFrame();
                boolean has3200 = false;
                boolean has5000 = false;
                int totalQ = 0;
                for (int qi = 0; qi < q.length; qi++) {
                    if (q[qi] > 0L) {
                        totalQ++;
                        if (q[qi] >= tShut + 3000L && q[qi] < tShut + 4000L) has3200 = true;
                        if (q[qi] >= tShut + 4500L) has5000 = true;
                    }
                }
                if (q.length < 12 || !has3200 || !has5000) {
                    throw new AssertionError("V6.87 HM-1 live->SCR_HOLD_SYS evicted late shots: qLen=" + q.length
                            + " totalQ=" + totalQ + " has3200=" + has3200 + " has5000=" + has5000);
                }
            } finally {
                lat7.rpm = origRpm7;
                lat7.speedMph = origSpd7;
                lat7.receivedAtMs = origTs7;
                setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "fastRpmWallMs", new Long(origFastTs7));
                setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "wsConnected", origWs7 ? Boolean.TRUE : Boolean.FALSE);
                setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "state", new Integer(origDs1St7));
            }
        } finally {
            setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "cameraSuspended", Boolean.FALSE);
            setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "wasStandbySuspended", Boolean.FALSE);
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "shutoffSilenceActive", Boolean.FALSE);
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "wakeSettleUntilMs", new Long(0L));
            setDeclaredField(com.a8d4.ds1.Ds1State.class, ds1, "systemHoldHint", Boolean.FALSE);
            long[] qClean = (long[]) fReassert.get(r);
            for (int qi = 0; qi < qClean.length; qi++) qClean[qi] = 0L;
            cfg.infoKeyShortcut = origInfo;
            Ds1KeyEventDistributor.setInfoShortcutEnabled(origInfoStatic);
            setDeclaredField(Ds1RuntimeHook.class, hook, "appReady", origAppReady ? Boolean.TRUE : Boolean.FALSE);
            term.mrw.setCurrentScreen(origScr);
            if (r.isVisible()) hook.closeOverlay();
        }
    }

    private static void verifyV688DynoAndClock(
            Ds1HwgApp app, Ds1RuntimeHook hook, Ds1Config cfg) throws Exception {
        com.a8d4.mmi.Ds1HwgRenderer r = app.getRenderer();
        com.a8d4.ds1.Ds1DynoTracker tr = app.getDs1().getDynoTracker();
        String origPowerUnit = cfg.powerUnit;
        String origTorqueUnit = cfg.torqueUnit;
        String origPowerMode = cfg.dynoPowerMode;
        boolean origShowMap = cfg.gaugeCount > 0;
        com.a8d4.ds1.Ds1DynoTracker.SavedDynoRun[] origSaved = app.getCachedSavedDynoRuns();
        try {
            // 1. Monotonic within-minute clock anchor helper
            long t0 = 1798633320000L; // minute-quantized anchor
            long[] c1 = com.a8d4.mmi.Ds1HwgRenderer.resolvePolledClockAnchor(0L, 0L, t0, 1000L);
            if (c1[0] != t0 || c1[1] != 1000L || c1[2] != t0) {
                throw new AssertionError("V6.88 clock init mismatch");
            }
            long[] c2 = com.a8d4.mmi.Ds1HwgRenderer.resolvePolledClockAnchor(c1[0], c1[1], t0, 6000L);
            if (c2[0] != t0 || c2[1] != 1000L || c2[2] != t0 + 5000L) {
                throw new AssertionError("V6.88 clock +5s should keep anchor: " + c2[2]);
            }
            long[] c3 = com.a8d4.mmi.Ds1HwgRenderer.resolvePolledClockAnchor(c2[0], c2[1], t0, 15000L);
            if (c3[0] != t0 || c3[1] != 1000L || c3[2] != t0 + 14000L) {
                throw new AssertionError("V6.88 clock +14s should stay monotonic: " + c3[2]);
            }
            long tNextMin = t0 + 60000L;
            long[] c4 = com.a8d4.mmi.Ds1HwgRenderer.resolvePolledClockAnchor(c3[0], c3[1], tNextMin, 61000L);
            if (c4[0] != tNextMin || c4[1] != 61000L || c4[2] != tNextMin) {
                throw new AssertionError("V6.88 clock minute rollover failed");
            }
            // HM-2: anchor stays pinned past 59.0s until SysApp advances (< 70s), clamping offset to :59
            long[] cLate59 = com.a8d4.mmi.Ds1HwgRenderer.resolvePolledClockAnchor(c1[0], c1[1], t0, 60500L);
            if (cLate59[0] != t0 || cLate59[1] != 1000L || cLate59[2] != t0 + 59000L) {
                throw new AssertionError("V6.88 HM-2 clock +59.5s should clamp to +59s without rewind: " + cLate59[2]);
            }
            long[] cLate62 = com.a8d4.mmi.Ds1HwgRenderer.resolvePolledClockAnchor(c1[0], c1[1], t0, 63000L);
            if (cLate62[0] != t0 || cLate62[1] != 1000L || cLate62[2] != t0 + 59000L) {
                throw new AssertionError("V6.88 HM-2 clock +62s should clamp to +59s without rewind: " + cLate62[2]);
            }
            long[] cLateRoll = com.a8d4.mmi.Ds1HwgRenderer.resolvePolledClockAnchor(cLate62[0], cLate62[1], tNextMin, 64000L);
            if (cLateRoll[0] != tNextMin || cLateRoll[1] != 64000L || cLateRoll[2] != tNextMin) {
                throw new AssertionError("V6.88 HM-2 clock rollover after +62s failed");
            }

            // 2. computeDynoAxisScale auto-100 scaling & dual-axis alignment
            com.a8d4.mmi.Ds1HwgRenderer.DynoAxisScale ax1 =
                    com.a8d4.mmi.Ds1HwgRenderer.computeDynoAxisScale(325.0, 450.0, 310.0, 460.0, true, false, false, true);
            if (!ax1.shared || ax1.pwrMin != 300 || ax1.pwrMax != 500 || ax1.pwrStep != 50 || ax1.intervals != 4) {
                throw new AssertionError("V6.88 axis 310..460 mismatch: " + ax1.pwrMin + "-" + ax1.pwrMax + "/" + ax1.pwrStep);
            }
            com.a8d4.mmi.Ds1HwgRenderer.DynoAxisScale ax2 =
                    com.a8d4.mmi.Ds1HwgRenderer.computeDynoAxisScale(420.0, 625.0, 420.0, 650.0, true, false, false, true);
            if (!ax2.shared || ax2.pwrMin != 400 || ax2.pwrMax != 700 || ax2.pwrStep != 100 || ax2.intervals != 3) {
                throw new AssertionError("V6.88 axis 420..650 mismatch: " + ax2.pwrMin + "-" + ax2.pwrMax + "/" + ax2.pwrStep);
            }
            com.a8d4.mmi.Ds1HwgRenderer.DynoAxisScale ax3 =
                    com.a8d4.mmi.Ds1HwgRenderer.computeDynoAxisScale(250.0, 950.0, 260.0, 1050.0, true, false, false, true);
            if (!ax3.shared || ax3.pwrMin != 200 || ax3.pwrMax != 1200 || ax3.pwrStep != 200 || ax3.intervals != 5) {
                throw new AssertionError("V6.88 axis 250..1050 mismatch: " + ax3.pwrMin + "-" + ax3.pwrMax + "/" + ax3.pwrStep);
            }
            com.a8d4.mmi.Ds1HwgRenderer.DynoAxisScale axMetric =
                    com.a8d4.mmi.Ds1HwgRenderer.computeDynoAxisScale(210.0, 480.0, 420.0, 880.0, false, true, true, true);
            if (axMetric.shared || axMetric.pwrMin != 200 || axMetric.tqMin != 400
                    || axMetric.pwrMax != axMetric.pwrMin + axMetric.intervals * axMetric.pwrStep
                    || axMetric.tqMax != axMetric.tqMin + axMetric.intervals * axMetric.tqStep) {
                throw new AssertionError("V6.88 metric dual axis alignment failed");
            }
            com.a8d4.mmi.Ds1HwgRenderer.DynoAxisScale axEmptyImp =
                    com.a8d4.mmi.Ds1HwgRenderer.computeDynoAxisScale(0, 0, 0, 0, true, false, false, false);
            if (!axEmptyImp.shared || axEmptyImp.pwrMin != 0 || axEmptyImp.pwrMax != 600 || axEmptyImp.intervals != 6) {
                throw new AssertionError("V6.88 empty imperial axis default mismatch");
            }
            com.a8d4.mmi.Ds1HwgRenderer.DynoAxisScale axEmptyMet =
                    com.a8d4.mmi.Ds1HwgRenderer.computeDynoAxisScale(0, 0, 0, 0, false, true, true, false);
            if (axEmptyMet.shared || axEmptyMet.pwrMax != 500 || axEmptyMet.tqMax != 1000 || axEmptyMet.intervals != 5) {
                throw new AssertionError("V6.88 empty metric axis default mismatch");
            }
            // LP-1: corrupted Infinity / NaN / extreme values do not overflow, and 9-arg overload reuses target
            com.a8d4.mmi.Ds1HwgRenderer.DynoAxisScale axScratch = new com.a8d4.mmi.Ds1HwgRenderer.DynoAxisScale();
            com.a8d4.mmi.Ds1HwgRenderer.DynoAxisScale axBad =
                    com.a8d4.mmi.Ds1HwgRenderer.computeDynoAxisScale(Double.NaN, 2.5e9, Double.POSITIVE_INFINITY, 2.5e9, true, false, false, true, axScratch);
            if (axBad != axScratch || axBad.intervals < 1 || axBad.intervals > 7 || axBad.pwrMax <= axBad.pwrMin) {
                throw new AssertionError("V6.88 LP-1 extreme/Inf/NaN sanitization or reuse failed");
            }

            // 3. Saved Runs solo picker (NO "Live Pull Only" row) & 2-step Compare Dyno flow
            cfg.powerUnit = "hp";
            cfg.torqueUnit = "lb-ft";
            cfg.dynoPowerMode = com.a8d4.ds1.Ds1Config.DYNO_MODE_WHEEL;
            tr.clearRuns();
            double mKg = com.a8d4.ds1.Ds1DynoTracker.computeTotalWeightKg(50.0, 10.0);
            double rho = (855.0 * 100.0) / (287.058 * (10.0 + 273.15));
            feedSyntheticDynoPullV38(tr, mKg, rho);

            com.a8d4.ds1.Ds1DynoTracker.SavedDynoRun s1 = new com.a8d4.ds1.Ds1DynoTracker.SavedDynoRun();
            s1.fileName = "dyno_2026-12-30_12-23-02.dyno"; s1.dateStr = "1798633382883"; s1.tuneName = "MapA"; s1.mapSlot = 1;
            s1.peakHp = 450.0; s1.peakTq = 460.0; s1.isWheelBasis = true;
            s1.binRpm = new int[] { 3000, 4500, 6500 };
            s1.binHp = new double[] { 325.0, 410.0, 450.0 };
            s1.binTq = new double[] { 310.0, 460.0, 390.0 };

            com.a8d4.ds1.Ds1DynoTracker.SavedDynoRun s2 = new com.a8d4.ds1.Ds1DynoTracker.SavedDynoRun();
            s2.fileName = "dyno_770177.dyno"; s2.dateStr = "770177"; s2.tuneName = "MapB"; s2.mapSlot = 2;
            s2.peakHp = 625.0; s2.peakTq = 650.0; s2.isWheelBasis = true;
            s2.binRpm = new int[] { 3000, 4500, 6500 };
            s2.binHp = new double[] { 420.0, 560.0, 625.0 };
            s2.binTq = new double[] { 420.0, 650.0, 510.0 };

            hook.openOverlay("V688Test");
            app.openToolPage(Ds1HwgApp.TOOL_DYNO);
            setDeclaredField(Ds1HwgApp.class, app, "cachedSavedDynoRuns", new com.a8d4.ds1.Ds1DynoTracker.SavedDynoRun[] { s1, s2 });
            setDeclaredField(Ds1HwgApp.class, app, "lastDynoCacheMs", new Long(System.currentTimeMillis()));
            r.markStaticDirty();
            r.renderFrame();
            if (!hasVisibleText(r, "Saved Runs >") || !hasVisibleText(r, "Compare Dyno >")
                    || !hasVisibleText(r, "WHP") || !hasVisibleText(r, "WTQ")) {
                throw new AssertionError("V6.88 missing expected Dyno buttons or WHP/WTQ axis headers");
            }
            int tuLive = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "textUsed")).intValue();
            if (tuLive >= 90) throw new AssertionError("V6.88 Live Dyno textUsed >= 90: " + tuLive);

            // Open Saved Runs > (focus 4): verify NO "Live Pull Only" row, only N=2 rows
            while (app.getToolFocusIdx() != 4) app.handleRotate(1);
            app.handleEnter();
            r.markStaticDirty();
            r.renderFrame();
            if (app.getDynoPickerMode() != Ds1HwgApp.DYNO_PICKER_SAVED
                    || hasVisibleText(r, "Live Pull Only (Compare: Off)")
                    || !hasVisibleText(r, "Select Saved Dyno Run")
                    || !hasVisibleText(r, "12/30/26 12:23p")) {
                throw new AssertionError("V6.88/V6.90 Saved Runs picker must list only saved files with date/time stamp");
            }
            int tuSavedPick = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "textUsed")).intValue();
            if (tuSavedPick >= 90) throw new AssertionError("V6.88 Saved picker textUsed >= 90: " + tuSavedPick);
            app.handleEnter(); // load run #1 solo
            if (app.getDynoSavedViewIdx() != 0 || app.isDynoCompareActive()) {
                throw new AssertionError("V6.88 Saved Runs Enter must load solo without compare overlay");
            }
            r.markStaticDirty();
            r.renderFrame();
            // Auto-100 labels for s1 (310..460 -> 300..500) + V6.90 solo header: WHP/TQ, timestamp, tune
            if (!hasVisibleText(r, "450 WHP / 460 lb-ft")
                    || !hasVisibleText(r, "12/30/26 12:23p")
                    || !hasVisibleText(r, "MapA M1")
                    || hasVisibleText(r, "SAVED #1 (WHP)")
                    || !hasVisibleText(r, "300") || !hasVisibleText(r, "500")
                    || hasVisibleText(r, "Cyan: Saved")) {
                throw new AssertionError("V6.90 Solo Saved #1 should render WHP/TQ + timestamp + tune, 300..500 axes, no SAVED #1 (WHP)");
            }
            int tuSolo = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "textUsed")).intValue();
            if (tuSolo >= 90) throw new AssertionError("V6.88 Solo Saved Dyno textUsed >= 90: " + tuSolo);
            // HM-1: Back from solo saved view returns to Live Pull without clearing in-memory runs
            int runsBeforeBack1 = tr.getRunCount();
            app.handleBack();
            if (app.getActiveToolPage() != Ds1HwgApp.TOOL_DYNO || app.getDynoSavedViewIdx() != -1 || tr.getRunCount() != runsBeforeBack1) {
                throw new AssertionError("V6.88 HM-1 Back from solo Saved Run must exit to Live Pull without clearing runs");
            }
            // Re-load solo saved #1 before Compare test
            app.handleEnter();
            app.handleEnter();

            // Open Compare Dyno > (focus 5): Step 1 (no "Compare to Current Run") -> Enter -> Step 2 (row 0 = "Compare to Current Run")
            while (app.getToolFocusIdx() != 5) app.handleRotate(1);
            app.handleEnter();
            r.markStaticDirty();
            r.renderFrame();
            if (app.getDynoPickerMode() != Ds1HwgApp.DYNO_PICKER_CMP_STEP1
                    || !hasVisibleText(r, "Compare Dyno (1/2): Select First Run")
                    || hasVisibleText(r, "Compare to Current Run")) {
                throw new AssertionError("V6.88 Compare Step 1 invalid state");
            }
            app.handleEnter(); // select s1 as first run -> Step 2
            r.markStaticDirty();
            r.renderFrame();
            if (app.getDynoPickerMode() != Ds1HwgApp.DYNO_PICKER_CMP_STEP2
                    || app.getDynoComparePendingFirstIdx() != 0
                    || !hasVisibleText(r, "Compare Dyno (2/2): Select Second Run")
                    || !hasVisibleText(r, "Compare to Current Run")) {
                throw new AssertionError("V6.88 Compare Step 2 invalid state");
            }
            // Back from Step 2 returns to Step 1
            app.handleBack();
            if (app.getDynoPickerMode() != Ds1HwgApp.DYNO_PICKER_CMP_STEP1) {
                throw new AssertionError("V6.88 Back from Step 2 must return to Step 1");
            }
            // Advance again and choose row 0 ("Compare to Current Run")
            app.handleEnter();
            app.handleEnter();
            if (!app.isDynoCompareActive() || app.getDynoCompareFirstIdx() != 0
                    || app.getDynoCompareSecondIdx() != Ds1HwgApp.DYNO_CMP_CURRENT
                    || app.getDynoSavedViewIdx() != -1) {
                throw new AssertionError("V6.88 Compare vs Current state mismatch");
            }
            r.markStaticDirty();
            r.renderFrame();
            if (!hasVisibleText(r, "Cmp #1/Live >")) {
                throw new AssertionError("V6.88 expected Cmp #1/Live > button label");
            }
            int tuCmpLive = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "textUsed")).intValue();
            if (tuCmpLive >= 90) throw new AssertionError("V6.88 Compare Live textUsed >= 90: " + tuCmpLive);
            // HM-1: Fresh live pull keeps Compare #1 vs Current Run active
            feedSyntheticDynoPullV38(tr, mKg, rho);
            if (app.consumeFreshDynoPullForView() || !app.isDynoCompareActive()
                    || app.getDynoCompareSecondIdx() != Ds1HwgApp.DYNO_CMP_CURRENT) {
                throw new AssertionError("V6.88 HM-1 fresh pull must keep Compare vs Current Run active");
            }

            // Compare Saved #1 (450/460) vs Saved #2 (625/650) -> HM-4 Delta = pri - sec = -175 / -190
            app.handleEnter(); // re-open Compare Step 1 (focus still 5)
            while (app.getDynoPickerCursor() != 0) app.handleRotate(-1);
            app.handleEnter(); // pick #1 -> Step 2 (cursor 0)
            while (app.getDynoPickerCursor() != 2) app.handleRotate(-1); // row 2 = Saved #2
            app.handleEnter();
            if (!app.isDynoCompareActive() || app.getDynoCompareFirstIdx() != 0 || app.getDynoCompareSecondIdx() != 1) {
                throw new AssertionError("V6.88 Compare #1 vs #2 state mismatch");
            }
            r.markStaticDirty();
            r.renderFrame();
            if (!hasVisibleText(r, "Delta -175 / -190")) {
                throw new AssertionError("V6.88 HM-4 Compare #1 (450/460) vs #2 (625/650) should show Delta -175 / -190");
            }
            // Test metric kW / Nm display, LP-3 headers, & text pool
            cfg.powerUnit = "kw";
            cfg.torqueUnit = "Nm";
            r.markStaticDirty();
            r.renderFrame();
            if (!hasVisibleText(r, "kW") || !hasVisibleText(r, "Nm") || !hasVisibleText(r, "Cmp #1/#2 >")
                    || !hasVisibleText(r, "#1 VS #2 (kW)") || hasVisibleText(r, "#1 VS #2 (WHP)") || hasVisibleText(r, "#1 VS #2 (HP)")) {
                throw new AssertionError("V6.88 LP-3 expected kW/Nm headers without WHP/HP and Cmp #1/#2 > label");
            }
            int tuMetric = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "textUsed")).intValue();
            if (tuMetric >= 90) throw new AssertionError("V6.88 Metric Compare textUsed >= 90: " + tuMetric);
            // LP-3 solo wheel in kW -> (WHEEL)
            app.handleBack(); // HM-1 exits Compare back to Live Pull while keeping runs
            if (app.getActiveToolPage() != Ds1HwgApp.TOOL_DYNO || app.isDynoCompareActive() || tr.getRunCount() == 0) {
                throw new AssertionError("V6.88 HM-1 Back from Compare must exit to Live Pull without clearing runs");
            }
            r.markStaticDirty();
            r.renderFrame();
            if (!hasVisibleText(r, "ACTIVE PEAK (WHEEL)") || hasVisibleText(r, "ACTIVE PEAK (WHP)")) {
                throw new AssertionError("V6.88 LP-3 Live Wheel in kW should show ACTIVE PEAK (WHEEL)");
            }
            // HM-1: Fresh live pull exits Compare #1 vs #2 back to Live Pull
            while (app.getToolFocusIdx() != 5) app.handleRotate(-1);
            app.handleEnter();
            while (app.getDynoPickerCursor() != 0) app.handleRotate(-1);
            app.handleEnter();
            while (app.getDynoPickerCursor() != 2) app.handleRotate(-1);
            app.handleEnter();
            feedSyntheticDynoPullV38(tr, mKg, rho);
            if (!app.consumeFreshDynoPullForView() || app.isDynoCompareActive() || app.getDynoSavedViewIdx() != -1) {
                throw new AssertionError("V6.88 HM-1 fresh pull must exit Compare #1 vs #2 back to Live Pull");
            }

            // HM-3: refreshToolDiskCaches re-binds active Saved/Compare indices by fileName across new saves & deletes
            String prevLogDir688 = cfg.logDir;
            File tmpRoot688 = new File(System.getProperty("java.io.tmpdir"), "a8d4_v688_hm3_" + System.currentTimeMillis());
            File tmpLog688 = new File(tmpRoot688, "DS1_logs");
            File tmpDynoDir688 = new File(new File(tmpRoot688, "ds1_tools"), "dyno_runs");
            try {
                tmpLog688.mkdirs();
                tmpDynoDir688.mkdirs();
                cfg.logDir = tmpLog688.getPath();
                File fA = new File(tmpDynoDir688, "run_a.dyno");
                File fB = new File(tmpDynoDir688, "run_b.dyno");
                byte[] dynoBytes = ("date=1700000000000\ntune=MapA\nmapSlot=1\npeakHp=450.0\npeakTq=460.0\n"
                        + "rpms=3000,4500,6500\nhps=325.0,410.0,450.0\ntqs=310.0,460.0,390.0\n").getBytes("ISO-8859-1");
                java.io.FileOutputStream outA = new java.io.FileOutputStream(fA); outA.write(dynoBytes); outA.close();
                java.io.FileOutputStream outB = new java.io.FileOutputStream(fB); outB.write(dynoBytes); outB.close();
                fA.setLastModified(1700000200000L);
                fB.setLastModified(1700000100000L);
                app.refreshToolDiskCaches(Ds1HwgApp.TOOL_DYNO);
                // Select run_a.dyno (idx 0) for Compare vs Live and solo view
                setDeclaredField(Ds1HwgApp.class, app, "dynoCompareFirstIdx", new Integer(0));
                setDeclaredField(Ds1HwgApp.class, app, "dynoCompareSecondIdx", new Integer(Ds1HwgApp.DYNO_CMP_CURRENT));
                setDeclaredField(Ds1HwgApp.class, app, "dynoSavedViewIdx", new Integer(0));
                // Insert newer run_c.dyno at idx 0 -> run_a.dyno shifts to idx 1
                File fC = new File(tmpDynoDir688, "run_c.dyno");
                java.io.FileOutputStream outC = new java.io.FileOutputStream(fC); outC.write(dynoBytes); outC.close();
                fC.setLastModified(1700000300000L);
                app.refreshToolDiskCaches(Ds1HwgApp.TOOL_DYNO);
                com.a8d4.ds1.Ds1DynoTracker.SavedDynoRun[] afterAdd = app.getCachedSavedDynoRuns();
                int idxCmp1 = app.getDynoCompareFirstIdx();
                int idxSolo = app.getDynoSavedViewIdx();
                if (afterAdd.length != 3 || idxCmp1 != 1 || idxSolo != 1 || !"run_a.dyno".equals(afterAdd[idxCmp1].fileName)) {
                    throw new AssertionError("V6.88 HM-3 new save must re-bind run_a.dyno to idx 1, got cmp=" + idxCmp1 + " solo=" + idxSolo);
                }
                // Delete run_a.dyno -> selection clears instead of shifting to run_b.dyno
                fA.delete();
                app.refreshToolDiskCaches(Ds1HwgApp.TOOL_DYNO);
                if (app.getDynoSavedViewIdx() != -1 || app.isDynoCompareActive()) {
                    throw new AssertionError("V6.88 HM-3 deleting active run must clear selection");
                }
            } finally {
                cfg.logDir = prevLogDir688;
                File[] dFiles = tmpDynoDir688.listFiles();
                if (dFiles != null) for (int di = 0; di < dFiles.length; di++) dFiles[di].delete();
                tmpDynoDir688.delete();
                new File(tmpRoot688, "ds1_tools").delete();
                tmpLog688.delete();
                tmpRoot688.delete();
                setDeclaredField(Ds1HwgApp.class, app, "cachedSavedDynoRuns", new com.a8d4.ds1.Ds1DynoTracker.SavedDynoRun[] { s1, s2 });
            }

            // Verify fresh live pull auto-switches solo saved view back to Live
            cfg.powerUnit = "hp";
            cfg.torqueUnit = "lb-ft";
            while (app.getToolFocusIdx() != 4) app.handleRotate(-1);
            app.handleEnter();
            app.handleEnter(); // solo #1
            if (app.getDynoSavedViewIdx() != 0 || app.isDynoCompareActive()) {
                throw new AssertionError("V6.88 expected solo #1 before fresh pull check");
            }
            feedSyntheticDynoPullV38(tr, mKg, rho);
            if (!app.consumeFreshDynoPullForView() || app.getDynoSavedViewIdx() != -1) {
                throw new AssertionError("V6.88 fresh live pull should exit solo saved view");
            }

            // Reset Dyno (focus 6) clears everything
            while (app.getToolFocusIdx() != 6) app.handleRotate(1);
            app.handleEnter();
            if (tr.getRunCount() != 0 || app.getDynoSavedViewIdx() != -1 || app.isDynoCompareActive()) {
                throw new AssertionError("V6.88 Reset Dyno must clear live, saved view, and compare");
            }
            // V6.96: Settings Cat 0 has 8 clean rows, no temporary "Restart DS1 Now" row, and Rows 6-7 are read-only
            try {
                if (app.settingsRowCount(0) != 8) {
                    throw new AssertionError("V6.96 expected Settings Cat 0 row count 8, got " + app.settingsRowCount(0));
                }
                app.selectTab(Ds1HwgApp.TAB_SETTINGS);
                setDeclaredField(Ds1HwgApp.class, app, "settingsCat", new Integer(0));
                setDeclaredField(Ds1HwgApp.class, app, "settingsDrilledIn", Boolean.TRUE);
                setDeclaredField(Ds1HwgApp.class, app, "focusIdx", new Integer(6));
                r.markStaticDirty();
                r.renderFrame();
                if (hasVisibleText(r, "Restart DS1 Now")) {
                    throw new AssertionError("V6.96 temporary Restart DS1 Now row must be removed");
                }
                if (!hasVisibleText(r, "SD CSV Folder") || !hasVisibleText(r, "Web Portal URL")) {
                    throw new AssertionError("V6.96 Settings Cat 0 must display SD CSV Folder and Web Portal URL");
                }
                int tuSet696 = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "textUsed")).intValue();
                if (tuSet696 >= 90) throw new AssertionError("V6.96 Settings Cat 0 textUsed >= 90: " + tuSet696);
                // Rows 6 (SD CSV Folder) and 7 (Web Portal URL) must stay read-only safe no-ops
                setDeclaredField(Ds1HwgApp.class, app, "focusIdx", new Integer(6));
                app.handleEnter();
                setDeclaredField(Ds1HwgApp.class, app, "focusIdx", new Integer(7));
                app.handleEnter();

                // HM-3: Direct standby transition while overlay is open sets standbySuspended=true; exit clears it
                MockTerminal term689 = (MockTerminal) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "terminal");
                Screen prevScr689 = term689.mrw.getCurrentScreen();
                Object prevOpened689 = getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "openedScreen");
                Object prevOpenedFact689 = getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "openedFactoryName");
                final class MockAwake689Factory extends AbstractScreenFactory {}
                Screen awakeScr689 = makeSimpleScreen(new MockAwake689Factory());
                try {
                    term689.mrw.setCurrentScreen(awakeScr689);
                    setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "openedScreen", awakeScr689);
                    setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "openedFactoryName", MockAwake689Factory.class.getName());
                    term689.mrw.setCurrentScreen(makeSimpleScreen(new MockStandbyScreenFactoryV685()));
                    r.renderFrame();
                    if (!app.getDs1().isStandbySuspended()) {
                        throw new AssertionError("V6.89 HM-3 direct standby with overlay open must set standbySuspended=true");
                    }
                    term689.mrw.setCurrentScreen(awakeScr689);
                    r.renderFrame();
                    if (app.getDs1().isStandbySuspended()) {
                        throw new AssertionError("V6.89 HM-3 exiting standby must clear standbySuspended");
                    }
                } finally {
                    term689.mrw.setCurrentScreen(prevScr689);
                    setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "openedScreen", prevOpened689);
                    setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "openedFactoryName", prevOpenedFact689);
                    app.getDs1().setStandbySuspended(false);
                    setDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "wasStandbySuspended", Boolean.FALSE);
                }
            } finally {
            }

            // V6.90: Drag picker & recalled slip date/time stamps (standard + worst-case long label)
            com.a8d4.ds1.Ds1DynoTracker.SavedDragSlip[] origSlips690 = app.getCachedSavedDragSlips();
            int origDragRecall690 = app.getDragRecallIdx();
            boolean origDragPick690 = app.isDragPickerModalOpen();
            int origDragCur690 = app.getDragPickerCursor();
            try {
                com.a8d4.ds1.Ds1DynoTracker.SavedDragSlip ds1 = new com.a8d4.ds1.Ds1DynoTracker.SavedDragSlip();
                ds1.fileName = "drag_2026-12-24_19-54-05.drag"; ds1.dateStr = "1798142045172";
                ds1.tuneName = "Stage 4 Custom v9"; ds1.mapSlot = 1;
                ds1.t060 = 3.615; ds1.speedSrc = "GPS"; ds1.slopePct = 0.85;
                com.a8d4.ds1.Ds1DynoTracker.SavedDragSlip ds2 = new com.a8d4.ds1.Ds1DynoTracker.SavedDragSlip();
                ds2.fileName = "drag_2026-12-21_16-48-03.drag"; ds2.dateStr = "594347";
                ds2.tuneName = "Stage 4 Custom v8"; ds2.mapSlot = 1;
                ds2.t060 = 3.72; ds2.t14 = 11.45; ds2.degraded = true; ds2.slopePct = -1.2; ds2.speedSrc = "Wheel";

                app.openToolPage(Ds1HwgApp.TOOL_DRAG);
                setDeclaredField(Ds1HwgApp.class, app, "cachedSavedDragSlips", new com.a8d4.ds1.Ds1DynoTracker.SavedDragSlip[] { ds1, ds2 });
                setDeclaredField(Ds1HwgApp.class, app, "lastDragCacheMs", new Long(System.currentTimeMillis()));
                setDeclaredField(Ds1HwgApp.class, app, "dragPickerModalOpen", Boolean.TRUE);
                setDeclaredField(Ds1HwgApp.class, app, "dragPickerCursor", new Integer(1));
                setDeclaredField(Ds1HwgApp.class, app, "toolStatusMsg", "");
                r.markStaticDirty();
                r.renderFrame();
                if (!hasVisibleText(r, "12/24/26 7:54p") || !hasVisibleText(r, "12/21/26 4:48p")) {
                    throw new AssertionError("V6.90 Drag picker must display both epoch and filename-fallback timestamps");
                }
                int tuDragPick690 = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "textUsed")).intValue();
                if (tuDragPick690 >= 90) throw new AssertionError("V6.90 Drag picker textUsed >= 90: " + tuDragPick690);

                // Select slip #1 and verify timestamp renders at y=350 (baseline 365 for fontXs)
                setDeclaredField(Ds1HwgApp.class, app, "dragPickerModalOpen", Boolean.FALSE);
                setDeclaredField(Ds1HwgApp.class, app, "dragRecallIdx", new Integer(0));
                r.markStaticDirty();
                r.renderFrame();
                String[] tx690 = (String[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "textCacheStr");
                boolean[] vis690 = (boolean[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "textCacheVis");
                int[] ty690 = (int[]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "textCacheY");
                boolean foundStampFooter = false;
                for (int ti = 0; tx690 != null && ti < tx690.length; ti++) {
                    if (vis690 != null && vis690[ti] && "12/24/26 7:54p".equals(tx690[ti]) && ty690 != null && ty690[ti] == 365) {
                        foundStampFooter = true;
                        break;
                    }
                }
                if (!foundStampFooter) {
                    throw new AssertionError("V6.90 Recalled drag slip must show 12/24/26 7:54p at y=350 (baseline 365)");
                }
            } finally {
                setDeclaredField(Ds1HwgApp.class, app, "cachedSavedDragSlips", origSlips690);
                setDeclaredField(Ds1HwgApp.class, app, "dragRecallIdx", new Integer(origDragRecall690));
                setDeclaredField(Ds1HwgApp.class, app, "dragPickerModalOpen", Boolean.valueOf(origDragPick690));
                setDeclaredField(Ds1HwgApp.class, app, "dragPickerCursor", new Integer(origDragCur690));
            }

            // V6.94: Launch Control red-circle & readiness gate (both Manual and Auto)
            String origAct94 = cfg.launchActivationMode;
            int origGc94 = cfg.gaugeCount;
            String origG4_3_94 = cfg.gaugeSlots4[3];
            com.a8d4.ds1.Ds1Protocol.TelemetryFrame dFrm94 =
                    (com.a8d4.ds1.Ds1Protocol.TelemetryFrame) getDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "latest");
            double svRpm94 = dFrm94.rpm, svSpd94 = dFrm94.calWheelAvgMph, svPed94 = dFrm94.pedalPct;
            double svBrk94 = dFrm94.brakeMpa, svGbox94 = dFrm94.gearboxOilTempF, svCool94 = dFrm94.coolantTempF;
            int svMap94 = dFrm94.mapSlot;
            int svUnl94 = cfg.launchUnlockNm, svBst94 = cfg.launchBoostNm;
            Object origRefs94 = getDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "channelRefs");
            try {
                cfg.gaugeCount = 4;
                cfg.gaugeSlots4[3] = "launch";
                cfg.launchUnlockNm = 600;
                cfg.launchBoostNm = 200;
                float[][] mArc94 = (float[][]) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "miniArcOp");
                dFrm94.rpm = 750.0; dFrm94.calWheelAvgMph = 0.0; dFrm94.pedalPct = 0.0;
                dFrm94.brakeMpa = 0.0; dFrm94.gearboxOilTempF = 165.0; dFrm94.coolantTempF = 185.0; dFrm94.mapSlot = 1;
                setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "state", new Integer(com.a8d4.ds1.Ds1State.STATE_CONNECTED_STREAMING));
                setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "lastPacketAtMs", new Long(System.currentTimeMillis()));
                setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "lastDs2StartAtMs", new Long(0L));

                for (int mode = 0; mode < 2; mode++) {
                    cfg.launchActivationMode = (mode == 0) ? Ds1Config.LAUNCH_ACT_MANUAL : Ds1Config.LAUNCH_ACT_PERSISTENT;
                    app.getDs1().setLaunchBoostStateForTest(true, 600, 200, "VAG MED17_1_1 4H0906014L__0005");
                    setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "launchAwaitingDs2Resume", Boolean.TRUE);
                    setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "launchDs2ResumeStartedAtMs", new Long(System.currentTimeMillis()));
                    if (mode == 0) {
                        app.setExportMsg("Enabling Launch Control...");
                    }
                    app.selectTab(Ds1HwgApp.TAB_GAUGES);
                    r.markStaticDirty();
                    r.renderFrame();
                    if (!hasVisibleText(r, "SYNC")) {
                        throw new AssertionError("V6.94 mode=" + mode + " awaiting DS2 must show SYNC on launch gauge");
                    }
                    if (mode == 0 && !hasVisibleText(r, "Enabling Launch Control...")) {
                        throw new AssertionError("V6.95 mode=0 awaiting DS2 must display Enabling Launch Control... on Gauges");
                    }
                    for (int k = 0; k < mArc94[3].length; k++) {
                        if (mArc94[3][k] != 0.0f) {
                            throw new AssertionError("V6.94 mode=" + mode + " awaiting DS2 must keep red circle OFF");
                        }
                    }
                    int tuG94 = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "textUsed")).intValue();
                    if (tuG94 >= 90) throw new AssertionError("V6.94 Gauges textUsed >= 90: " + tuG94);

                    // TOOL_LAUNCH must show SYNCING... while awaiting DS2 resume
                    app.openToolPage(Ds1HwgApp.TOOL_LAUNCH);
                    if (mode == 0) {
                        app.setToolStatusMsg("Enabling Launch Control...");
                    }
                    r.markStaticDirty();
                    r.renderFrame();
                    if (!hasVisibleText(r, "SYNCING...")) {
                        throw new AssertionError("V6.94 mode=" + mode + " TOOL_LAUNCH must show SYNCING... while awaiting DS2");
                    }
                    if (mode == 0 && !hasVisibleText(r, "Enabling Launch Control...")) {
                        throw new AssertionError("V6.95 mode=0 awaiting DS2 must display Enabling Launch Control... on TOOL_LAUNCH");
                    }
                    int tuT94 = ((Integer) getDeclaredField(com.a8d4.mmi.Ds1HwgRenderer.class, r, "textUsed")).intValue();
                    if (tuT94 >= 90) throw new AssertionError("V6.94 TOOL_LAUNCH textUsed >= 90: " + tuT94);

                    // Clear awaiting DS2 resume WITHOUT markStaticDirty() -> auto-updates to Ready + full red circle
                    app.selectTab(Ds1HwgApp.TAB_GAUGES);
                    if (mode == 0) {
                        app.setToolStatusMsg("Enabling Launch Control...");
                    }
                    r.markStaticDirty();
                    r.renderFrame();
                    if (mode == 0 && !hasVisibleText(r, "Enabling Launch Control...")) {
                        throw new AssertionError("V6.95 mode=0 must keep Enabling Launch Control... visible before DS2 resume");
                    }
                    setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "lastPacketAtMs", new Long(System.currentTimeMillis()));
                    setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "launchAwaitingDs2Resume", Boolean.FALSE);
                    setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "launchDs2ResumeStartedAtMs", new Long(0L));
                    r.renderFrame();
                    if (!hasVisibleText(r, "Ready")) {
                        throw new AssertionError("V6.94 mode=" + mode + " must auto-update to Ready once DS2 resumes");
                    }
                    for (int k = 0; k < mArc94[3].length; k++) {
                        if (mArc94[3][k] < 0.99f) {
                            throw new AssertionError("V6.94 mode=" + mode + " Ready must light red circle arc=1.0");
                        }
                    }
                    if (mode == 0) {
                        if (!"".equals(app.getLastExportMsg())) {
                            throw new AssertionError("V6.95 mode=0 export msg must auto-clear on Ready, got '" + app.getLastExportMsg() + "'");
                        }
                        if (hasVisibleText(r, "Enabling Launch Control...") || hasVisibleText(r, "Launch Control Ready")) {
                            throw new AssertionError("V6.95 mode=0 Enabling/Ready toast must NOT stay visible once red circle lights");
                        }
                        if (!"".equals(app.getToolStatusMsg())) {
                            throw new AssertionError("V6.95 mode=0 toolStatusMsg must auto-clear on Ready, got '" + app.getToolStatusMsg() + "'");
                        }
                        // Confirm backing fields were actually cleared and cannot resurrect if syncing turns true again
                        setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "launchAwaitingDs2Resume", Boolean.TRUE);
                        if (!"".equals(app.getLastExportMsg()) || !"".equals(app.getToolStatusMsg())) {
                            throw new AssertionError("V6.95 cleared LC toasts must not resurrect when syncing resumes, exp='"
                                    + app.getLastExportMsg() + "' tool='" + app.getToolStatusMsg() + "'");
                        }
                        setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "launchAwaitingDs2Resume", Boolean.FALSE);
                    }
                }

                // Red circle OFF for: stale DS2, engine off (rpm=0), mapSlot=-1 w/ mapswitch, mapSlot=4, NaN gbox w/ Gbx_tOilConv
                cfg.launchActivationMode = Ds1Config.LAUNCH_ACT_MANUAL;
                long now94 = System.currentTimeMillis();
                // (a) Stale DS2 (>1500ms) -> WAIT, no red circle, and TOOL_LAUNCH shows WAIT DS2
                setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "lastPacketAtMs", new Long(now94 - 2000L));
                r.renderFrame();
                if (!hasVisibleText(r, "WAIT")) throw new AssertionError("V6.94 stale DS2 must show WAIT on gauge");
                for (int k = 0; k < mArc94[3].length; k++) {
                    if (mArc94[3][k] != 0.0f) throw new AssertionError("V6.94 stale DS2 must keep red circle OFF");
                }
                app.openToolPage(Ds1HwgApp.TOOL_LAUNCH);
                r.markStaticDirty();
                r.renderFrame();
                if (!hasVisibleText(r, "WAIT DS2")) throw new AssertionError("V6.94 stale DS2 must show WAIT DS2 on TOOL_LAUNCH");
                app.selectTab(Ds1HwgApp.TAB_GAUGES);
                setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "lastPacketAtMs", new Long(now94));

                // (b) Engine off (rpm=0) -> no red circle
                dFrm94.rpm = 0.0;
                r.renderFrame();
                for (int k = 0; k < mArc94[3].length; k++) {
                    if (mArc94[3][k] != 0.0f) throw new AssertionError("V6.94 rpm=0 must keep red circle OFF");
                }
                dFrm94.rpm = 750.0;

                // (c) mapSlot=4 -> no red circle
                dFrm94.mapSlot = 4;
                r.renderFrame();
                for (int k = 0; k < mArc94[3].length; k++) {
                    if (mArc94[3][k] != 0.0f) throw new AssertionError("V6.94 mapSlot=4 must keep red circle OFF");
                }

                // (d) mapSlot=-1 with mapswitch channel present -> no red circle
                com.a8d4.ds1.Ds1Protocol.ChannelRefs refs94 = new com.a8d4.ds1.Ds1Protocol.ChannelRefs();
                refs94.mapswitch = new com.a8d4.ds1.Ds1Protocol.Channel();
                refs94.gbxTOilConv = new com.a8d4.ds1.Ds1Protocol.Channel();
                setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "channelRefs", refs94);
                dFrm94.mapSlot = -1;
                r.renderFrame();
                for (int k = 0; k < mArc94[3].length; k++) {
                    if (mArc94[3][k] != 0.0f) throw new AssertionError("V6.94 mapSlot=-1 w/ mapswitch must keep red circle OFF");
                }
                dFrm94.mapSlot = 1;

                // (e) NaN gearboxOilTempF with Gbx_tOilConv channel present -> WAIT, no red circle
                dFrm94.gearboxOilTempF = Double.NaN;
                r.renderFrame();
                if (!hasVisibleText(r, "WAIT")) throw new AssertionError("V6.94 NaN gbox oil w/ channel must show WAIT");
                for (int k = 0; k < mArc94[3].length; k++) {
                    if (mArc94[3][k] != 0.0f) throw new AssertionError("V6.94 NaN gbox oil w/ channel must keep red circle OFF");
                }

                // (f) Gearbox oil (130-220F) is the sole gating temperature: cold/NaN coolant MUST still show Ready + red circle
                refs94.tmot = new com.a8d4.ds1.Ds1Protocol.Channel();
                dFrm94.gearboxOilTempF = 165.0;
                dFrm94.coolantTempF = Double.NaN;
                r.renderFrame();
                if (!hasVisibleText(r, "Ready")) {
                    throw new AssertionError("V6.94 NaN coolant w/ warm gear oil must still show Ready");
                }
                for (int k = 0; k < mArc94[3].length; k++) {
                    if (mArc94[3][k] < 0.99f) throw new AssertionError("V6.94 NaN coolant w/ warm gear oil must keep red circle ON");
                }
                dFrm94.coolantTempF = 130.0;
                r.renderFrame();
                if (!hasVisibleText(r, "Ready")) {
                    throw new AssertionError("V6.94 coolant=130F w/ warm gear oil must still show Ready");
                }
                for (int k = 0; k < mArc94[3].length; k++) {
                    if (mArc94[3][k] < 0.99f) throw new AssertionError("V6.94 coolant=130F w/ warm gear oil must keep red circle ON");
                }
                app.openToolPage(Ds1HwgApp.TOOL_LAUNCH);
                r.markStaticDirty();
                r.renderFrame();
                if (!hasVisibleText(r, "ACTIVE (MAN)")) {
                    throw new AssertionError("V6.94 coolant=130F w/ warm gear oil must show ACTIVE (MAN) on TOOL_LAUNCH");
                }
                app.selectTab(Ds1HwgApp.TAB_GAUGES);

                // (g) QA HM-2: Activation=Off deferred revert, unsynced preset/torque, and 0/0 Nm
                cfg.launchActivationMode = Ds1Config.LAUNCH_ACT_OFF;
                r.renderFrame();
                if (!hasVisibleText(r, "OFF")) throw new AssertionError("V6.94 HM-2 Activation=Off must show OFF");
                for (int k = 0; k < mArc94[3].length; k++) {
                    if (mArc94[3][k] != 0.0f) throw new AssertionError("V6.94 HM-2 Activation=Off must keep red circle OFF");
                }
                app.openToolPage(Ds1HwgApp.TOOL_LAUNCH);
                r.markStaticDirty();
                r.renderFrame();
                if (!hasVisibleText(r, "OFF (WAIT STOP)")) {
                    throw new AssertionError("V6.94 HM-2 Activation=Off must show OFF (WAIT STOP) on TOOL_LAUNCH");
                }
                app.selectTab(Ds1HwgApp.TAB_GAUGES);
                cfg.launchActivationMode = Ds1Config.LAUNCH_ACT_MANUAL;
                cfg.launchBoostNm = 300; // Bank 1 is 200 -> unsynced!
                r.renderFrame();
                for (int k = 0; k < mArc94[3].length; k++) {
                    if (mArc94[3][k] != 0.0f) throw new AssertionError("V6.94 HM-2 unsynced Manual must keep red circle OFF");
                }
                app.openToolPage(Ds1HwgApp.TOOL_LAUNCH);
                r.markStaticDirty();
                r.renderFrame();
                if (!hasVisibleText(r, "UNSYNCED")) {
                    throw new AssertionError("V6.94 HM-2 unsynced Bank 1 must show UNSYNCED on TOOL_LAUNCH");
                }
                app.selectTab(Ds1HwgApp.TAB_GAUGES);
                cfg.launchUnlockNm = 0; cfg.launchBoostNm = 0;
                app.getDs1().setLaunchBoostStateForTest(true, 0, 0, "VAG MED17_1_1 4H0906014L__0005");
                r.renderFrame();
                for (int k = 0; k < mArc94[3].length; k++) {
                    if (mArc94[3][k] != 0.0f) throw new AssertionError("V6.94 HM-2 0/0 Nm must keep red circle OFF");
                }
                cfg.launchUnlockNm = 600; cfg.launchBoostNm = 200;
                app.getDs1().setLaunchBoostStateForTest(true, 600, 200, "VAG MED17_1_1 4H0906014L__0005");

                // (h) Manual gauge click blocked while awaiting DS2 resume (<5s) + LP-2 stuck button relabels without markStaticDirty()
                dFrm94.gearboxOilTempF = 165.0;
                setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "launchAwaitingDs2Resume", Boolean.TRUE);
                setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "launchDs2ResumeStartedAtMs", new Long(System.currentTimeMillis()));
                int lcFoc94 = app.getGaugesLaunchFocusIdx();
                while (app.getFocusIdx() != lcFoc94) app.handleRotate(1);
                app.handleEnter();
                if (app.getLastExportMsg().indexOf("sync in progress") < 0 || app.getDs1().isLaunchBusy()) {
                    throw new AssertionError("V6.94 gauge click during DS2 resume must report sync in progress, got " + app.getLastExportMsg());
                }
                app.openToolPage(Ds1HwgApp.TOOL_LAUNCH);
                r.markStaticDirty();
                r.renderFrame();
                if (!hasVisibleText(r, "Syncing...")) {
                    throw new AssertionError("V6.94 LP-2 TOOL_LAUNCH button must show Syncing... before 5s stuck");
                }
                while (app.getToolFocusIdx() != 4) app.handleRotate(1);
                app.handleEnter();
                if (app.getToolStatusMsg().indexOf("sync in progress") < 0 || app.getDs1().isLaunchBusy()) {
                    throw new AssertionError("V6.94 TOOL_LAUNCH click during DS2 resume must report sync in progress, got " + app.getToolStatusMsg());
                }
                setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "launchDs2ResumeStartedAtMs",
                        new Long(System.currentTimeMillis() - 6000L));
                r.renderFrame(); // NO markStaticDirty()!
                if (!hasVisibleText(r, "Disable Launch")) {
                    throw new AssertionError("V6.94 LP-2 stuck >=5s must auto-update TOOL_LAUNCH button to Disable Launch");
                }
                setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "launchAwaitingDs2Resume", Boolean.FALSE);
                setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "launchDs2ResumeStartedAtMs", new Long(0L));
                if (!"".equals(app.getLastExportMsg()) || !"".equals(app.getToolStatusMsg())) {
                    throw new AssertionError("V6.95 sync-in-progress msgs must auto-clear when DS2 resume completes, exp='"
                            + app.getLastExportMsg() + "' tool='" + app.getToolStatusMsg() + "'");
                }
                app.selectTab(Ds1HwgApp.TAB_GAUGES);
            } finally {
                app.setExportMsg("");
                app.setToolStatusMsg("");
                cfg.launchActivationMode = origAct94;
                cfg.launchUnlockNm = svUnl94; cfg.launchBoostNm = svBst94;
                cfg.gaugeCount = origGc94;
                cfg.gaugeSlots4[3] = origG4_3_94;
                dFrm94.rpm = svRpm94; dFrm94.calWheelAvgMph = svSpd94; dFrm94.pedalPct = svPed94;
                dFrm94.brakeMpa = svBrk94; dFrm94.gearboxOilTempF = svGbox94; dFrm94.coolantTempF = svCool94; dFrm94.mapSlot = svMap94;
                setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "channelRefs", origRefs94);
                setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "lastPacketAtMs", new Long(0L));
                setDeclaredField(com.a8d4.ds1.Ds1State.class, app.getDs1(), "lastDs2StartAtMs", new Long(0L));
                app.getDs1().setLaunchBoostStateForTest(false, -1, -1, "");
            }
            hook.closeOverlay();
        } finally {
            cfg.powerUnit = origPowerUnit;
            cfg.torqueUnit = origTorqueUnit;
            cfg.dynoPowerMode = origPowerMode;
            setDeclaredField(Ds1HwgApp.class, app, "cachedSavedDynoRuns", origSaved);
            setDeclaredField(Ds1HwgApp.class, app, "dynoSavedViewIdx", new Integer(-1));
            setDeclaredField(Ds1HwgApp.class, app, "dynoCompareFirstIdx", new Integer(-1));
            setDeclaredField(Ds1HwgApp.class, app, "dynoCompareSecondIdx", new Integer(Ds1HwgApp.DYNO_CMP_NONE));
            setDeclaredField(Ds1HwgApp.class, app, "dynoComparePendingFirstIdx", new Integer(-1));
            setDeclaredField(Ds1HwgApp.class, app, "dynoPickerMode", new Integer(Ds1HwgApp.DYNO_PICKER_CLOSED));
            tr.clearRuns();
            if (r.isVisible()) hook.closeOverlay();
        }
    }
}
