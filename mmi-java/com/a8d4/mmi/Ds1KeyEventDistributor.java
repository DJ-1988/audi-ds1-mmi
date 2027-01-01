package com.a8d4.mmi;

import de.audi.atip.hmi.IRootWindow;
import de.audi.atip.hmi.event.ATIPEvent;
import de.audi.atip.hmi.event.JoystickEvent;
import de.audi.atip.hmi.event.KeyEvent;
import de.audi.atip.hmi.event.MoveEvent;
import de.audi.atip.hmi.event.TimerSyncer;
import de.audi.atip.hmi.event.TouchEvent;
import de.audi.atip.hmi.event.WheelButtonEvent;
import de.audi.atip.hmi.view.Screen;
import de.audi.atip.timer.Timer;
import de.audi.atip.timer.TimerListener;
import de.audi.tghu.fwhmi.IRootWindowImpl;
import de.audi.tghu.fwhmi.KeyEventDistributor;
import de.audi.tghu.hmi.view.HMITerminalImpl;
import java.lang.reflect.Method;
import java.util.Vector;

/**
 * Pure stock IRootWindowImpl.KeyEventDistributor subclass for MMI 3G+ K0942_3.
 * Intercepts events BEFORE KeyEventDistributor sends them to underlying stock screens
 * when DS1 Gauges is open (avoiding Audi connect/touchpad/radio popups completely),
 * while passing OEM screen hardkeys, volume/MFSW, and closed-state navigation straight
 * to super cleanly.
 * Java 1.4 / IBM J9 2.3 compatible.
 */
public final class Ds1KeyEventDistributor extends KeyEventDistributor implements TimerListener {
    private static final long HOLD_OPEN_MS = 650L;

    // Exact stock HN+R_US_AU_K0942_3 de.audi.atip.hmi.event.KeyEvent constants
    public static final int KEY_TUN = 1;
    public static final int KEY_MED = 2;
    public static final int KEY_MAIL = 3;
    public static final int KEY_TEL = 4;
    public static final int KEY_NAV = 5;
    public static final int KEY_TRAFFIC = 6;
    public static final int KEY_CAR = 7;
    public static final int KEY_SET = 8;
    public static final int KEY_SK_NW = 9;
    public static final int KEY_SK_SW = 10;
    public static final int KEY_SK_NE = 11;
    public static final int KEY_SK_SE = 12;
    public static final int KEY_PREV = 13;
    public static final int KEY_NEXT = 14;
    public static final int KEY_BACK = 15;
    public static final int INC_VOL_ENTER = 16;
    public static final int INC_MENU_ENTER = 17;
    public static final int INC_ROLLER_LEFT = 20;
    public static final int INC_ROLLER_RIGHT = 21;
    public static final int KEY_MENU = 30;
    public static final int KEY_MUTE = 33;
    public static final int KEY_DRIVE_SELECT = 34;
    public static final int KEY_TONE = 35;
    public static final int KEY_STATION_1 = 43;
    public static final int KEY_STATION_2 = 44;
    public static final int KEY_STATION_3 = 45;
    public static final int KEY_STATION_4 = 46;
    public static final int KEY_STATION_5 = 47;
    public static final int KEY_STATION_6 = 48;
    public static final int KEY_INFO = 49;
    public static final int KEY_AC = 55;

    private final Ds1RuntimeHook hook;
    private int heldKeyCode = -1;
    private int openedHoldKeyCode = -1;
    private int consumedInfoKeyCode = -1;
    private boolean openedByMainMenuEnter = false;
    private Timer holdTimer = null;
    private int keyDiagCount = 0;
    private static boolean wheelDirResolved = false;
    private static Method cachedAdjustWheelMethod = null;
    private static volatile long lastAnyKeyPressMs = 0L;
    private static volatile boolean infoShortcutEnabled = true;

    public static void setInfoShortcutEnabled(boolean enabled) {
        infoShortcutEnabled = enabled;
    }

    public static boolean isInfoShortcutEnabled() {
        return infoShortcutEnabled;
    }

    public static boolean isInfoShortcutKey(int kc) {
        return kc == KEY_INFO || kc == KEY_TRAFFIC;
    }

    public static long getLastAnyKeyPressMs() {
        return lastAnyKeyPressMs;
    }

    public static void resetLastAnyKeyPressForTest() {
        lastAnyKeyPressMs = 0L;
    }

    public Ds1KeyEventDistributor(Vector hardkeyListeners, IRootWindowImpl rootWindow, Ds1RuntimeHook hook) {
        super(hardkeyListeners, rootWindow);
        this.hook = hook;
    }

    public void keyPressed(KeyEvent event) {
        if (event == null) {
            super.keyPressed(null);
            return;
        }
        lastAnyKeyPressMs = System.currentTimeMillis();

        int kc = event.getKeyCode();
        boolean overlayVis = Ds1HwgRenderer.isAnyVisible();
        Ds1HwgApp app = overlayVis ? Ds1HwgApp.getInstance() : null;
        Ds1HwgRenderer rend = (app != null) ? app.getRenderer() : null;
        boolean active = (rend != null) && isOverlayInputActive(rend);

        if (keyDiagCount < 25) {
            keyDiagCount++;
            Ds1HwgRenderer.diag("KEY_PRESS kc=" + kc + " active=" + active + " open=" + overlayVis);
        }

        if (active) {
            app.ensureInitialized();
            cancelHoldTimer();
            heldKeyCode = -1;
            if (app.getDs1().getState() != com.a8d4.ds1.Ds1State.STATE_CONNECTED_STREAMING) {
                app.getDs1().notifyCarWake();
            }

            if (kc >= KEY_SK_NW && kc <= KEY_SK_SE) {
                int targetTab = tabForCornerKey(kc);
                if (targetTab >= 0 && app.selectTab(targetTab)) {
                    rend.renderFrame();
                }
                consumeSafe(event);
                return;
            }
            if (kc == INC_MENU_ENTER) {
                if (app.handleEnter()) {
                    rend.renderFrame();
                }
                consumeSafe(event);
                return;
            }
            if (kc == KEY_BACK) {
                if (!app.handleBack()) {
                    hook.closeOverlay();
                } else {
                    rend.renderFrame();
                }
                consumeSafe(event);
                return;
            }
            if (kc == KEY_PREV || kc == KEY_NEXT) {
                int dir = (kc == KEY_PREV) ? -1 : 1;
                int tab = app.getActiveTab();
                if (tab == Ds1HwgApp.TAB_DYNO) {
                    app.stepDynoCursor(dir);
                    consumeSafe(event);
                    return;
                } else if (tab == Ds1HwgApp.TAB_GRAPH && !app.isGraphStarted()) {
                    app.panGraph(dir);
                    consumeSafe(event);
                    return;
                }
                super.keyPressed(event);
                return;
            }
            if (isStationPresetKey(kc)) {
                consumeSafe(event);
                return;
            }
            if (infoShortcutEnabled && isInfoShortcutKey(kc)) {
                consumedInfoKeyCode = kc;
                consumeSafe(event);
                Ds1HwgRenderer.diag("INFO_KEY_GAUGES kc=" + kc + " open=true");
                if (app.getActiveTab() == Ds1HwgApp.TAB_GAUGES
                        && app.isPostPullSummaryVisible(System.currentTimeMillis())) {
                    app.dismissActivePullSummary();
                    rend.markStaticDirty();
                }
                app.selectTab(Ds1HwgApp.TAB_GAUGES);
                rend.reassertOverlayTop("INFO_KEY");
                rend.renderFrame();
                return;
            }
            if (isOemScreenKey(kc) || eventNameLooksOemScreen(event)) {
                Ds1HwgRenderer.diag("OEM_HARDKEY_EXIT kc=" + kc);
                hook.closeOverlay();
                super.keyPressed(event);
                return;
            }
            super.keyPressed(event);
            return;
        }

        // Overlay is CLOSED: INFO shortcut opens directly to Gauges tab (never over boot/standby/camera screens or before appReady)
        if (infoShortcutEnabled && isInfoShortcutKey(kc) && hook.isAppReady()) {
            HMITerminalImpl term = hook.getLastTerminal();
            if (term != null && !Ds1RuntimeHook.isBootBlockedScreen(term) && canOpenFromCurrentScreen(term)) {
                cancelHoldTimer();
                heldKeyCode = -1;
                consumedInfoKeyCode = kc;
                consumeSafe(event);
                Ds1HwgRenderer.diag("INFO_KEY_GAUGES kc=" + kc + " open=false");
                Ds1HwgApp.getInstance().selectTab(Ds1HwgApp.TAB_GAUGES);
                hook.openOverlay("INFO_KEY");
                return;
            }
        }

        // Overlay is CLOSED: mark user input ONLY for explicit OEM screen/nav keys after appReady
        // (early boot CAN / Drive Select startup keys must not cancel cold-boot resume)
        if (hook.isAppReady() && isBootResumeCancelKey(kc)) {
            hook.markUserInputSeen();
        }
        if (kc == INC_MENU_ENTER && !overlayVis) {
            hook.syncMainMenuWizardIfActive();
            if (hook.isFocusedOnMainMenuGaugesSlot()) {
                cancelHoldTimer();
                heldKeyCode = -1;
                openedByMainMenuEnter = true;
                consumeSafe(event);
                hook.openOverlay("MAIN_MENU_ENTER");
                return;
            }
        }

        if (kc == KEY_CAR) {
            if (heldKeyCode != kc || holdTimer == null) {
                heldKeyCode = kc;
                startHoldTimer();
            }
        } else {
            cancelHoldTimer();
            heldKeyCode = -1;
        }
        super.keyPressed(event);
    }

    public void keyReleased(KeyEvent event) {
        int kc = (event != null) ? event.getKeyCode() : -1;
        cancelHoldTimer();
        heldKeyCode = -1;

        if (kc == INC_MENU_ENTER && openedByMainMenuEnter) {
            openedByMainMenuEnter = false;
            consumeSafe(event);
            return;
        }
        if (kc == KEY_CAR && openedHoldKeyCode == KEY_CAR) {
            openedHoldKeyCode = -1;
            consumeSafe(event);
            return;
        }
        if (consumedInfoKeyCode >= 0 && kc == consumedInfoKeyCode) {
            consumedInfoKeyCode = -1;
            consumeSafe(event);
            return;
        }

        if (Ds1HwgRenderer.isAnyVisible()) {
            Ds1HwgApp app = Ds1HwgApp.getInstance();
            Ds1HwgRenderer rend = app.getRenderer();
            if (isOverlayInputActive(rend)) {
                if ((kc >= KEY_SK_NW && kc <= KEY_SK_SE)
                        || kc == KEY_BACK
                        || kc == INC_MENU_ENTER
                        || isStationPresetKey(kc)) {
                    consumeSafe(event);
                    return;
                }
                if (kc == KEY_PREV || kc == KEY_NEXT) {
                    if (app.getActiveTab() == Ds1HwgApp.TAB_DYNO
                            || (app.getActiveTab() == Ds1HwgApp.TAB_GRAPH && !app.isGraphStarted())) {
                        consumeSafe(event);
                        return;
                    }
                }
            }
        }
        super.keyReleased(event);
    }

    public void keyTurned(WheelButtonEvent event) {
        cancelHoldTimer();
        heldKeyCode = -1;
        if (event == null) {
            super.keyTurned(null);
            return;
        }
        if (Ds1HwgRenderer.isAnyVisible()) {
            Ds1HwgApp app = Ds1HwgApp.getInstance();
            Ds1HwgRenderer rend = app.getRenderer();
            // Intercept ONLY Main Rotary Wheel (INC_MENU_ENTER = 17); let volume (16) and MFSW (20/21) pass to stock
            if (isOverlayInputActive(rend) && event.getKeyCode() == INC_MENU_ENTER) {
                int adjDir = adjustWheelDirection(event.getDirection(), false);
                int clicks = Math.max(1, event.getClickCount());
                int delta = (adjDir == 0 ? 1 : -1) * clicks;
                if (app.handleRotate(delta)) {
                    rend.renderFrame();
                }
                consumeSafe(event);
                return;
            }
        } else if (event.getKeyCode() == INC_MENU_ENTER) {
            if (hook.isAppReady()) hook.markUserInputSeen();
            hook.syncMainMenuWizardIfActive();
        }
        super.keyTurned(event);
    }

    public void keyMoved(JoystickEvent event) {
        cancelHoldTimer();
        heldKeyCode = -1;
        if (Ds1HwgRenderer.isAnyVisible() && isOverlayInputActive(Ds1HwgApp.getInstance().getRenderer())) {
            consumeSafe(event);
            return;
        }
        super.keyMoved(event);
    }

    public void touchPadPressed(TouchEvent event) {
        if (Ds1HwgRenderer.isAnyVisible() && isOverlayInputActive(Ds1HwgApp.getInstance().getRenderer())) {
            consumeSafe(event);
            return;
        }
        super.touchPadPressed(event);
    }

    public void touchPadReleased(TouchEvent event) {
        if (Ds1HwgRenderer.isAnyVisible() && isOverlayInputActive(Ds1HwgApp.getInstance().getRenderer())) {
            consumeSafe(event);
            return;
        }
        super.touchPadReleased(event);
    }

    public void touchPadApproached(TouchEvent event) {
        if (Ds1HwgRenderer.isAnyVisible() && isOverlayInputActive(Ds1HwgApp.getInstance().getRenderer())) {
            consumeSafe(event);
            return;
        }
        super.touchPadApproached(event);
    }

    public void touchPadAbandoned(TouchEvent event) {
        if (Ds1HwgRenderer.isAnyVisible() && isOverlayInputActive(Ds1HwgApp.getInstance().getRenderer())) {
            consumeSafe(event);
            return;
        }
        super.touchPadAbandoned(event);
    }

    public void touchPadCharactersRecognized(TouchEvent event) {
        if (Ds1HwgRenderer.isAnyVisible() && isOverlayInputActive(Ds1HwgApp.getInstance().getRenderer())) {
            consumeSafe(event);
            return;
        }
        super.touchPadCharactersRecognized(event);
    }

    public void touchPadPositionMoved(MoveEvent event) {
        if (Ds1HwgRenderer.isAnyVisible() && isOverlayInputActive(Ds1HwgApp.getInstance().getRenderer())) {
            consumeSafe(event);
            return;
        }
        super.touchPadPositionMoved(event);
    }

    public void fireTimer(Timer timer) {
        if (timer != holdTimer) return;
        cancelHoldTimer();
        int kc = heldKeyCode;
        heldKeyCode = -1;
        if (kc != KEY_CAR || Ds1HwgRenderer.isAnyVisible()) return;
        HMITerminalImpl term = hook.getLastTerminal();
        if (!Ds1RuntimeHook.isCameraOrVideoScreen(term) && canOpenFromCurrentScreen(term)) {
            openedHoldKeyCode = kc;
            hook.openOverlay("HOLD_CAR");
        }
    }

    public void cancelTimer(Timer timer) {
    }

    private boolean isOverlayInputActive(Ds1HwgRenderer rend) {
        if (rend == null || !rend.isVisible()) return false;
        if (!rend.isCameraSuspended()) {
            long now = System.currentTimeMillis();
            long lastF = rend.getLastFrameWallMs();
            if (lastF > 0L && (now - lastF) >= 6000L && !rend.isActivelyRendering(now)) {
                rend.recoverFromWakeOrStall(hook.getLastTerminal(), "KEY_WATCHDOG");
                if (!rend.isVisible()) return false;
            }
        }
        if (rend.autoCloseIfScreenChanged()) return false;
        return rend.isInputActive();
    }

    private static int tabForCornerKey(int kc) {
        if (kc == KEY_SK_NW) return Ds1HwgApp.TAB_GAUGES;
        if (kc == KEY_SK_SW) return Ds1HwgApp.TAB_GRAPH;
        if (kc == KEY_SK_NE) return Ds1HwgApp.TAB_SETTINGS;
        if (kc == KEY_SK_SE) return Ds1HwgApp.TAB_DYNO;
        return -1;
    }

    private static boolean isStationPresetKey(int kc) {
        return kc >= KEY_STATION_1 && kc <= KEY_STATION_6;
    }

    private static boolean isOemScreenKey(int kc) {
        return kc == KEY_TUN || kc == KEY_MED || kc == KEY_MAIL || kc == KEY_TEL
                || kc == KEY_NAV || kc == KEY_TRAFFIC || kc == KEY_CAR || kc == KEY_SET
                || kc == KEY_MENU || kc == KEY_DRIVE_SELECT || kc == KEY_TONE
                || kc == KEY_INFO || kc == KEY_AC;
    }

    private static boolean isBootResumeCancelKey(int kc) {
        return kc == KEY_TUN || kc == KEY_MED || kc == KEY_MAIL || kc == KEY_TEL
                || kc == KEY_NAV || kc == KEY_TRAFFIC || kc == KEY_CAR || kc == KEY_SET
                || kc == KEY_MENU || kc == KEY_TONE || kc == KEY_INFO || kc == KEY_BACK
                || kc == INC_MENU_ENTER;
    }

    private static int adjustWheelDirection(int rawDir, boolean invert) {
        if (!wheelDirResolved) {
            wheelDirResolved = true;
            try {
                Class cls = Class.forName("de.audi.tghu.hmi.view.StringUtility");
                cachedAdjustWheelMethod = cls.getMethod("getAdjustedRotationalDirection",
                        new Class[] { Integer.TYPE, Boolean.TYPE });
            } catch (Throwable ignored) {}
        }
        if (cachedAdjustWheelMethod != null) {
            try {
                Object res = cachedAdjustWheelMethod.invoke(null,
                        new Object[] { new Integer(rawDir), invert ? Boolean.TRUE : Boolean.FALSE });
                if (res instanceof Integer) return ((Integer) res).intValue();
            } catch (Throwable ignored) {}
        }
        return rawDir;
    }

    private static boolean canOpenFromCurrentScreen(HMITerminalImpl term) {
        try {
            if (term == null) return true;
            IRootWindow rw = term.getRootWindow();
            Screen s = (rw != null) ? rw.getCurrentScreen() : null;
            if (s != null && s.getScreenFactory() != null) {
                String nm = s.getScreenFactory().getClass().getName().toLowerCase();
                if (nm.indexOf("camera") >= 0 || nm.indexOf("park") >= 0 || nm.indexOf("aps") >= 0) {
                    return false;
                }
            }
            return true;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static boolean eventNameLooksOemScreen(Object keyEventObj) {
        if (keyEventObj == null) return false;
        try {
            String s = String.valueOf(keyEventObj).toUpperCase();
            return s.indexOf("MENU") >= 0 || s.indexOf("NAV") >= 0 || s.indexOf("CAR") >= 0
                    || s.indexOf("INFO") >= 0 || s.indexOf("TEL") >= 0 || s.indexOf("RADIO") >= 0
                    || s.indexOf("MEDIA") >= 0 || s.indexOf("TONE") >= 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void consumeSafe(Object ev) {
        if (ev == null) return;
        if (ev instanceof ATIPEvent) {
            ((ATIPEvent) ev).consume();
            return;
        }
        try {
            Method m = ev.getClass().getMethod("consume", new Class[0]);
            m.invoke(ev, new Object[0]);
        } catch (Throwable ignored) {}
    }

    private void startHoldTimer() {
        cancelHoldTimer();
        try {
            holdTimer = new Timer(HOLD_OPEN_MS, true, new TimerSyncer(this));
            holdTimer.start();
        } catch (Throwable ignored) {}
    }

    private void cancelHoldTimer() {
        if (holdTimer != null) {
            try { holdTimer.cancel(); } catch (Throwable ignored) {}
            holdTimer = null;
        }
    }
}
