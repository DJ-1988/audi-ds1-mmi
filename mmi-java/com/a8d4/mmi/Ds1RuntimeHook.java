package com.a8d4.mmi;

import com.a8d4.ds1.Ds1Config;
import de.audi.atip.hmi.HMITerminal;
import de.audi.atip.hmi.IRootWindow;
import de.audi.atip.hmi.event.TimerSyncer;
import de.audi.atip.hmi.view.AbstractScreenFactory;
import de.audi.atip.hmi.view.Screen;
import de.audi.atip.timer.Timer;
import de.audi.atip.timer.TimerListener;
import de.audi.tghu.fwhmi.HMITerminalRegistry;
import de.audi.tghu.fwhmi.IRootWindowImpl;
import de.audi.tghu.fwhmi.KeyEventDistributor;
import de.audi.tghu.hmi.view.HMITerminalImpl;
import fi.hybrid.a2dg.SolidPaint;
import fi.hybrid.hwg.Font;
import fi.hybrid.hwg.TextElement;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Hashtable;
import java.util.Vector;

/**
 * Pure runtime MMI 3G+ K0942_3 hook (zero modified Audi widget classes):
 *  - Waits on a daemon thread for HMITerminal 0 + IRootWindow to become active
 *  - Writes ds1.alivefile ("ok") for Safe-Start boot confirmation
 *  - Replaces IRootWindowImpl.c (KeyEventDistributor) with Ds1KeyEventDistributor
 *    while preserving genuine IRootWindowImpl.a (hardkey) and IRootWindowImpl.b
 *    (touchpad) listener Vectors (bypassing IRootWindowImplQNX.a static boolean shadow)
 *  - Keeps OEM Main Menu "DS1 Gauges" enabled & red-focused using genuine stock
 *    WizardWidgetD4 fields (M=tooltipTextIds, N=oemTooltipTexts)
 *  - Detects stock Camera/Parking screens and dismisses stray preset PartialPopups cleanly
 * Java 1.4 / IBM J9 2.3 compatible.
 */
public final class Ds1RuntimeHook implements TimerListener {
    private static final Ds1RuntimeHook INSTANCE = new Ds1RuntimeHook();
    private static final int VOLUME_POPUP_ID = 105188508;
    private static final long BOOT_RESUME_WINDOW_MS = 45000L;

    // Bounded reflection caches (MISSING_* sentinels avoid repeat NoSuchFieldException / NoSuchMethodException)
    private static final Object MISSING_MEMBER = new Object();
    private static final Hashtable FIELD_CACHE = new Hashtable();
    private static final Hashtable METHOD_CACHE = new Hashtable();

    // Screen-identity caches so steady-state frames perform zero widget-tree scans
    private static Screen lastCamScreen = null;
    private static boolean lastCamResult = false;
    private static long camCacheHits = 0L;
    private static long camCacheMisses = 0L;

    private static Screen lastSoftKeyFontScreen = null;
    private static Font lastSoftKeyFont = null;

    private boolean started = false;
    private volatile boolean attached = false;
    private volatile boolean appInitStarted = false;
    private volatile boolean appReady = false;
    private volatile boolean boundRenderer = false;
    private volatile boolean aliveWritten = false;
    private volatile HMITerminalImpl lastTerminal = null;
    private volatile int lastParentCompositeId = 0;
    private volatile int audiConnectTextId = Integer.MIN_VALUE;
    private Ds1KeyEventDistributor keyDistributor = null;
    private Timer uiSyncTimer = null;

    private volatile Screen lastWizScreen = null;
    private volatile Object lastWizObj = null;
    private volatile long lastWizNullAtMs = 0L;
    private volatile int lastWizNullScans = 0;
    private Object cachedWizForSlots = null;
    private int cachedWizGaugesSlot = -1;
    private int cachedWizCarSlot = -1;
    private int lastSyncedFocusPos = Integer.MIN_VALUE;
    private long wizCacheHits = 0L;
    private long wizCacheMisses = 0L;

    private volatile boolean bootResumeHandled = false;
    private volatile boolean userInputSeenBeforeResume = false;
    private long firstScreenReadyMs = 0L;
    private long bootResumeDelayMs = 2000L;
    private volatile long lastHookTimerWallMs = 0L;
    private volatile boolean warmStandbySeen = false;
    private volatile boolean closedByAutoScreenChange = false;
    private volatile boolean wakeGapWhileVisible = false;
    private volatile Screen closedAutoScreenRef = null;
    private volatile String closedAutoFactory = "";
    private volatile long closedAutoAtMs = 0L;
    private volatile boolean warmResumeArmed = false;
    private volatile boolean bootResumeSkipLogged = false;

    private Object lastRedAccentBtn = null;
    private boolean diagHookLogged = false;
    private boolean syncErrLogged = false;

    private Ds1RuntimeHook() {
    }

    public static Ds1RuntimeHook getInstance() {
        return INSTANCE;
    }

    public boolean isAppReady() {
        return appReady;
    }

    public static boolean isAliveWritten() {
        return INSTANCE.aliveWritten;
    }

    public void markUserInputSeen() {
        if (!appReady) return;
        userInputSeenBeforeResume = true;
        bootResumeHandled = true;
        warmStandbySeen = false;
        closedByAutoScreenChange = false;
        wakeGapWhileVisible = false;
        closedAutoScreenRef = null;
        closedAutoFactory = "";
        closedAutoAtMs = 0L;
        warmResumeArmed = false;
        syncDs1StandbyState(false);
    }

    private void syncDs1StandbyState(boolean inStandby) {
        if (!appReady) return;
        try {
            Ds1HwgApp inst = Ds1HwgApp.getInstance();
            if (inst != null && inst.getDs1() != null) {
                inst.getDs1().setStandbySuspended(inStandby);
            }
        } catch (Throwable ignored) {}
    }

    public static boolean isSystemFactoryName(String name) {
        return name != null && name.indexOf("SystemScreenFactory") >= 0;
    }

    public boolean isCurrentScreenMainMenu(HMITerminalImpl term) {
        return term != null && findActiveMainMenuWizard(term, safeScreenFactory(term)) != null;
    }

    public void setBootResumeDelayMs(long delayMs) {
        this.bootResumeDelayMs = Math.max(0L, delayMs);
    }

    public static String getPerfSummary() {
        return "cam=" + camCacheHits + "/" + camCacheMisses
                + " wiz=" + INSTANCE.wizCacheHits + "/" + INSTANCE.wizCacheMisses;
    }

    public static void invalidateScreenCaches() {
        lastCamScreen = null;
        lastCamResult = false;
        lastSoftKeyFontScreen = null;
        lastSoftKeyFont = null;
        INSTANCE.lastWizScreen = null;
        INSTANCE.lastWizObj = null;
        INSTANCE.lastWizNullAtMs = 0L;
        INSTANCE.lastWizNullScans = 0;
        INSTANCE.cachedWizForSlots = null;
        INSTANCE.cachedWizGaugesSlot = -1;
        INSTANCE.cachedWizCarSlot = -1;
        INSTANCE.lastSyncedFocusPos = Integer.MIN_VALUE;
    }

    public synchronized void startAsync() {
        if (started) return;
        started = true;
        Thread t = new Thread(new Runnable() {
            public void run() {
                attachLoop();
            }
        }, "a8d4-mmi-attach");
        t.setPriority(Thread.NORM_PRIORITY);
        t.setDaemon(true);
        t.start();
    }

    private void attachLoop() {
        try { Thread.sleep(250L); } catch (InterruptedException ie) { return; }
        long deadline = System.currentTimeMillis() + 120000L;
        while (!attached && System.currentTimeMillis() < deadline) {
            try {
                HMITerminal t = HMITerminalRegistry.getTerminal(0);
                if (t instanceof HMITerminalImpl) {
                    HMITerminalImpl impl = (HMITerminalImpl) t;
                    IRootWindow rw = impl.getRootWindow();
                    if (rw == null) {
                        try { rw = IRootWindowImpl.getInstance(0); } catch (Throwable ignoredRw) {}
                    }
                    if (rw != null) {
                        attachToTerminal(impl, rw);
                        break;
                    }
                }
            } catch (Throwable ignored) {}
            try { Thread.sleep(150L); } catch (InterruptedException ie) { return; }
        }
        long readyDeadline = System.currentTimeMillis() + 60000L;
        while (!aliveWritten && System.currentTimeMillis() < readyDeadline) {
            try {
                HMITerminalImpl impl = getLastTerminal();
                IRootWindow rw = (impl != null) ? impl.getRootWindow() : null;
                if (impl != null && rw != null && rw.getCurrentScreen() != null
                        && impl.getHWGManager() != null && impl.getFontLoader() != null) {
                    writeAliveOnce(rw);
                    break;
                }
            } catch (Throwable ignored) {}
            try { Thread.sleep(150L); } catch (InterruptedException ie) { return; }
        }
    }

    public synchronized void attachToTerminal(HMITerminalImpl impl, IRootWindow rw) {
        if (attached || impl == null) return;
        attached = true;
        this.lastTerminal = impl;

        if (rw != null) {
            installDistributor(rw);
        }

        try {
            uiSyncTimer = new Timer(250L, true, new TimerSyncer(this));
            uiSyncTimer.start();
        } catch (Throwable ignored) {}

        startAppInitAsync();

        try {
            if (rw != null && rw.getCurrentScreen() != null
                    && impl.getHWGManager() != null && impl.getFontLoader() != null) {
                writeAliveOnce(rw);
            }
        } catch (Throwable ignored) {}
    }

    private void startAppInitAsync() {
        if (appInitStarted) return;
        appInitStarted = true;
        Thread initThread = new Thread(new Runnable() {
            public void run() {
                try {
                    Ds1HwgApp app = Ds1HwgApp.getInstance();
                    app.ensureInitialized();
                    HMITerminalImpl term = getLastTerminal();
                    if (term != null) {
                        app.getRenderer().bindTerminal(term);
                        boundRenderer = true;
                    }
                    appReady = true;
                } catch (Throwable t) {
                    Ds1HwgRenderer.diag("APP_INIT_ERR " + t.toString());
                }
            }
        }, "a8d4-app-init");
        initThread.setPriority(Thread.NORM_PRIORITY);
        initThread.setDaemon(true);
        initThread.start();
    }

    private synchronized void writeAliveOnce(IRootWindow rw) {
        if (aliveWritten) return;
        aliveWritten = true;
        final String alivePath = System.getProperty("ds1.alivefile");
        Thread tAlive = new Thread(new Runnable() {
            public void run() {
                writeAliveFile(alivePath);
                capOrClearJ9BootLog(true);
            }
        }, "a8d4-boot-ok");
        int prio = Thread.NORM_PRIORITY - 1;
        if (prio < Thread.MIN_PRIORITY) prio = Thread.MIN_PRIORITY;
        tAlive.setPriority(prio);
        tAlive.setDaemon(true);
        tAlive.start();
        if (!diagHookLogged) {
            diagHookLogged = true;
            Ds1HwgRenderer.diag("RUNTIME_HOOK_OK scr=" + safeCurrentFactory(rw)
                    + " dist=" + (keyDistributor != null));
        }
    }

    public Ds1KeyEventDistributor installDistributor(IRootWindow rw) {
        if (rw == null) return null;
        if (!(rw instanceof IRootWindowImpl)) {
            Ds1HwgRenderer.diag("DIST_SKIP non-IRootWindowImpl");
            return null;
        }
        IRootWindowImpl rwImpl = (IRootWindowImpl) rw;
        try {
            // Read IRootWindowImpl's exact declared fields (IRootWindowImplQNX shadows "a" with static boolean)
            Object existing = readDeclaredField(IRootWindowImpl.class, rwImpl, "c");
            if (existing instanceof Ds1KeyEventDistributor) {
                keyDistributor = (Ds1KeyEventDistributor) existing;
                return keyDistributor;
            }
            Object hkObj = readDeclaredField(IRootWindowImpl.class, rwImpl, "a");
            Object tpObj = readDeclaredField(IRootWindowImpl.class, rwImpl, "b");
            Object distHkObj = (existing instanceof KeyEventDistributor)
                    ? readDeclaredField(KeyEventDistributor.class, existing, "b") : null;
            Object distTpObj = (existing instanceof KeyEventDistributor)
                    ? readDeclaredField(KeyEventDistributor.class, existing, "c") : null;

            Vector hkVec = (hkObj instanceof Vector) ? (Vector) hkObj
                    : ((distHkObj instanceof Vector) ? (Vector) distHkObj : null);
            if (hkVec == null) {
                Ds1HwgRenderer.diag("DIST_ABORT_NO_HKVEC");
                return null;
            }

            Vector tpVec = (tpObj instanceof Vector) ? (Vector) tpObj
                    : ((distTpObj instanceof Vector) ? (Vector) distTpObj : null);

            Ds1KeyEventDistributor dist = new Ds1KeyEventDistributor(hkVec, rwImpl, this);
            if (tpVec != null) {
                dist.setTouchpadListeners(tpVec);
            }
            if (existing instanceof KeyEventDistributor) {
                Object existingModel = readDeclaredField(KeyEventDistributor.class, existing, "a");
                if (existingModel != null && readDeclaredField(KeyEventDistributor.class, dist, "a") == null) {
                    writeDeclaredField(KeyEventDistributor.class, dist, "a", existingModel);
                }
                Object existingCombi = readDeclaredField(KeyEventDistributor.class, existing, "e");
                if (existingCombi != null && readDeclaredField(KeyEventDistributor.class, dist, "e") == null) {
                    writeDeclaredField(KeyEventDistributor.class, dist, "e", existingCombi);
                }
            }

            if (!writeDeclaredField(IRootWindowImpl.class, rwImpl, "c", KeyEventDistributor.class, dist)) {
                Ds1HwgRenderer.diag("DIST_WRITE_ERR field=c");
                return null;
            }
            keyDistributor = dist;
            Ds1HwgRenderer.diag("DIST_OK hk=" + hkVec.size() + " tp=" + (tpVec != null ? tpVec.size() : -1));
            return dist;
        } catch (Throwable t) {
            Ds1HwgRenderer.diag("DIST_ERR " + t.toString());
            return null;
        }
    }

    public Ds1KeyEventDistributor getKeyDistributor() {
        return keyDistributor;
    }

    public static void writeAliveFile(String path) {
        if (path == null || path.trim().length() == 0) return;
        FileOutputStream fos = null;
        File tmp = null;
        try {
            File target = new File(path.trim());
            File p = target.getParentFile();
            if (p != null && !p.exists()) p.mkdirs();
            tmp = new File(target.getPath() + ".tmp");
            fos = new FileOutputStream(tmp);
            fos.write("ok\n".getBytes("ISO-8859-1"));
            fos.flush();
            try { fos.getFD().sync(); } catch (Throwable ignored) {}
            fos.close();
            fos = null;
            boolean renamed = tmp.renameTo(target);
            if (!renamed) {
                if (target.exists()) target.delete();
                renamed = tmp.renameTo(target);
            }
            if (!renamed) {
                fos = new FileOutputStream(target);
                fos.write("ok\n".getBytes("ISO-8859-1"));
                fos.flush();
                try { fos.getFD().sync(); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {
        } finally {
            if (fos != null) try { fos.close(); } catch (Throwable ignored2) {}
            if (tmp != null && tmp.exists()) try { tmp.delete(); } catch (Throwable ignored3) {}
        }
    }

    public static void capOrClearJ9BootLog(boolean clearAlways) {
        FileOutputStream fos = null;
        try {
            String p = System.getProperty("ds1.j9log");
            if (p == null) return;
            p = p.trim();
            if (p.length() == 0) return;
            File f = new File(p);
            if (!f.isFile()) return;
            if (clearAlways || f.length() > 65536L) {
                fos = new FileOutputStream(f);
                fos.flush();
            }
        } catch (Throwable ignored) {
        } finally {
            if (fos != null) try { fos.close(); } catch (Throwable ignored2) {}
        }
    }

    public void bindTerminal(HMITerminalImpl term, int parentCompositeId) {
        if (term != null) {
            this.lastTerminal = term;
            if (parentCompositeId >= 0) this.lastParentCompositeId = parentCompositeId;
        }
    }

    public HMITerminalImpl getLastTerminal() {
        if (lastTerminal == null) {
            try {
                HMITerminal t = HMITerminalRegistry.getTerminal(0);
                if (t instanceof HMITerminalImpl) lastTerminal = (HMITerminalImpl) t;
            } catch (Throwable ignored) {}
        }
        return lastTerminal;
    }

    public boolean openOverlay(String reason) {
        return openOverlayInternal(reason, false);
    }

    public boolean openOverlayForBootResume(String reason) {
        return openOverlayInternal(reason, true);
    }

    private boolean openOverlayInternal(String reason, boolean bootResume) {
        bootResumeHandled = true;
        closedAutoScreenRef = null;
        closedAutoFactory = "";
        closedAutoAtMs = 0L;
        warmResumeArmed = false;
        HMITerminalImpl term = getLastTerminal();
        if (term == null) return false;
        AbstractScreenFactory fallbackSf = safeScreenFactory(term);
        Object wiz = findActiveMainMenuWizard(term, fallbackSf);
        if (wiz != null) {
            Object cVal = readFieldHierarchy(wiz, "parentCompositeID");
            if (cVal instanceof Integer && ((Integer) cVal).intValue() >= 0) {
                lastParentCompositeId = ((Integer) cVal).intValue();
            }
        }
        Ds1HwgRenderer.diag("OPEN_OVERLAY reason=" + reason + " comp=" + lastParentCompositeId);
        Ds1HwgApp app = Ds1HwgApp.getInstance();
        app.ensureInitialized();
        appReady = true;
        app.getRenderer().bindTerminal(term);
        boundRenderer = true;
        syncDs1StandbyState(false);
        return bootResume
                ? app.getRenderer().openForBootResume(term, lastParentCompositeId)
                : app.getRenderer().open(term, lastParentCompositeId);
    }

    public void closeOverlay() {
        warmStandbySeen = false;
        closedByAutoScreenChange = false;
        wakeGapWhileVisible = false;
        closedAutoScreenRef = null;
        closedAutoFactory = "";
        closedAutoAtMs = 0L;
        warmResumeArmed = false;
        if (appReady || Ds1HwgRenderer.isAnyVisible()) {
            Ds1HwgApp.getInstance().getRenderer().close();
        }
    }

    public void onAutoScreenClose(String reason) {
        onAutoScreenClose(reason, false, null);
    }

    public void onAutoScreenClose(String reason, boolean fromStandby) {
        onAutoScreenClose(reason, fromStandby, null);
    }

    public void onAutoScreenClose(String reason, boolean fromStandby, Screen closeScreen) {
        closedByAutoScreenChange = true;
        closedAutoScreenRef = closeScreen;
        closedAutoFactory = (reason != null) ? reason : "";
        closedAutoAtMs = System.currentTimeMillis();
        warmResumeArmed = false;
        if (fromStandby || wakeGapWhileVisible) {
            warmStandbySeen = true;
            wakeGapWhileVisible = false;
        }
        Ds1HwgRenderer.diag("AUTO_CLOSE_KEEP_MARKER " + closedAutoFactory
                + (fromStandby ? " standby=1" : "")
                + (isSystemFactoryName(closedAutoFactory) ? " sys=1" : ""));
        if (appReady || Ds1HwgRenderer.isAnyVisible()) {
            Ds1HwgApp.getInstance().getRenderer().closeKeepMarker();
        }
        if (fromStandby || isSystemFactoryName(closedAutoFactory)) {
            syncDs1StandbyState(true);
        }
    }

    public boolean isClosedByAutoScreenChange() {
        return closedByAutoScreenChange;
    }

    public boolean isFocusedOnMainMenuGaugesSlot() {
        HMITerminalImpl term = getLastTerminal();
        if (term == null) return false;
        AbstractScreenFactory fallbackSf = safeScreenFactory(term);
        Object wiz = findActiveMainMenuWizard(term, fallbackSf);
        if (wiz == null) return false;
        int slot = getCachedMainMenuGaugesSlot(wiz, fallbackSf);
        if (slot < 0) return false;
        Object fpObj = readFieldHierarchy(wiz, "focusedPosition");
        return (fpObj instanceof Integer) && ((Integer) fpObj).intValue() == slot;
    }

    public void syncMainMenuWizardIfActive() {
        try {
            HMITerminalImpl term = getLastTerminal();
            if (term == null) return;
            AbstractScreenFactory fallbackSf = safeScreenFactory(term);
            Object wiz = findActiveMainMenuWizard(term, fallbackSf);
            if (wiz != null) {
                syncMainMenuWizardInternal(term, wiz, fallbackSf);
            }
        } catch (Throwable ignored) {}
    }

    public boolean pollBootAutoResume() {
        if (bootResumeHandled || Ds1HwgRenderer.isAnyVisible()) {
            bootResumeHandled = true;
            return false;
        }
        if (userInputSeenBeforeResume) {
            if (!bootResumeSkipLogged) {
                bootResumeSkipLogged = true;
                Ds1HwgRenderer.diag("BOOT_RESUME_SKIP input");
            }
            bootResumeHandled = true;
            return false;
        }
        if (!aliveWritten || !appReady) return false;
        HMITerminalImpl term = getLastTerminal();
        if (term == null) return false;
        IRootWindow rw = null;
        Screen cur = null;
        try {
            rw = term.getRootWindow();
            cur = (rw != null) ? rw.getCurrentScreen() : null;
        } catch (Throwable ignored) {}
        if (cur == null) return false;
        try {
            if (term.getHWGManager() == null || term.getFontLoader() == null) return false;
        } catch (Throwable ignored) {
            return false;
        }

        Ds1Config cfg = Ds1HwgApp.getInstance().getConfig();
        File marker = (cfg != null) ? cfg.getLastOpenMarkerFile() : null;
        boolean wantResume = (cfg != null && cfg.isBootResumeEnabled() && marker != null && marker.isFile());
        if (cfg == null || !wantResume) {
            if (!bootResumeSkipLogged) {
                bootResumeSkipLogged = true;
                Ds1HwgRenderer.diag("BOOT_RESUME_SKIP " + ((cfg == null || !cfg.isBootResumeEnabled()) ? "off" : "no_marker"));
            }
            bootResumeHandled = true;
            return false;
        }

        long now = System.currentTimeMillis();
        if (firstScreenReadyMs == 0L) {
            firstScreenReadyMs = now;
            if (bootResumeDelayMs > 0L) return false;
        }
        long elapsed = now - firstScreenReadyMs;
        if (elapsed < bootResumeDelayMs) return false;
        if (elapsed > BOOT_RESUME_WINDOW_MS) {
            bootResumeHandled = true;
            Ds1HwgRenderer.diag("BOOT_RESUME_TIMEOUT");
            return false;
        }
        if (isBootBlockedScreen(term)) return false;

        Font skf = findLiveSoftKeyFont(term);
        if (skf != null) Ds1HwgRenderer.seedCachedCornerFont(skf);
        String resReason = warmResumeArmed ? "WARM_RESUME" : "BOOT_RESUME";
        bootResumeHandled = true;
        return openOverlayForBootResume(resReason);
    }

    private static volatile Screen lastStandbyScreenRef = null;
    private static volatile boolean lastStandbyScreenRes = false;

    public static boolean isStandbyOrPowerScreen(HMITerminalImpl term) {
        if (term == null) return false;
        AbstractScreenFactory sf = safeScreenFactory(term);
        if (sf != null && isStandbyClassName(sf.getClass().getName())) return true;
        try {
            IRootWindow rw = term.getRootWindow();
            Screen s = (rw != null) ? rw.getCurrentScreen() : null;
            if (s != null) {
                if (s == lastStandbyScreenRef) return lastStandbyScreenRes;
                boolean res = isStandbyClassName(s.getClass().getName());
                lastStandbyScreenRef = s;
                lastStandbyScreenRes = res;
                return res;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static boolean isStandbyClassName(String raw) {
        if (raw == null) return false;
        String nm = raw.toLowerCase();
        return nm.indexOf("standby") >= 0
                || nm.indexOf("poweroff") >= 0
                || nm.indexOf("shutdown") >= 0
                || nm.indexOf("displayoff") >= 0
                || nm.indexOf("screenoff") >= 0
                || nm.indexOf("screensaver") >= 0
                || nm.indexOf("powerdown") >= 0
                || nm.indexOf("systemoff") >= 0
                || nm.indexOf("hmioff") >= 0
                || nm.indexOf("mmioff") >= 0
                || nm.indexOf("mainoff") >= 0
                || nm.indexOf("blackscreen") >= 0
                || nm.indexOf("emptyscreen") >= 0
                || nm.indexOf("clockscreen") >= 0
                || nm.indexOf("offscreen") >= 0
                || nm.indexOf("sleep") >= 0
                || nm.indexOf("suspend") >= 0
                || nm.indexOf("blank") >= 0;
    }

    public static boolean isBootBlockedScreen(HMITerminalImpl term) {
        if (term == null) return false;
        if (isCameraOrVideoScreen(term) || isStandbyOrPowerScreen(term)) return true;
        AbstractScreenFactory sf = safeScreenFactory(term);
        if (sf != null) {
            String nm = sf.getClass().getName().toLowerCase();
            if (nm.indexOf("disclaimer") >= 0 || nm.indexOf("splash") >= 0
                    || nm.indexOf("startup") >= 0 || nm.indexOf("boot") >= 0
                    || nm.indexOf("logo") >= 0 || nm.indexOf("welcome") >= 0
                    || nm.indexOf("init") >= 0) {
                return true;
            }
        }
        return hasActiveDisclaimerPopup(term);
    }

    private void armWarmResumeIfEligible(HMITerminalImpl term, long nowWall, String reason) {
        if (!appReady || Ds1HwgRenderer.isAnyVisible()) return;
        Ds1Config cfg = Ds1HwgApp.getInstance().getConfig();
        File marker = (cfg != null) ? cfg.getLastOpenMarkerFile() : null;
        if (cfg == null || !cfg.isBootResumeEnabled() || marker == null || !marker.isFile()) return;
        if (isBootBlockedScreen(term)) return;
        warmStandbySeen = false;
        closedByAutoScreenChange = false;
        wakeGapWhileVisible = false;
        closedAutoScreenRef = null;
        closedAutoFactory = "";
        closedAutoAtMs = 0L;
        warmResumeArmed = true;
        bootResumeSkipLogged = false;
        userInputSeenBeforeResume = false;
        bootResumeHandled = false;
        firstScreenReadyMs = nowWall;
        syncDs1StandbyState(false);
        Ds1HwgRenderer.diag("WARM_RESUME_ARMED " + reason + " scr=" + safeScreenName(term));
    }

    private static String safeScreenName(HMITerminalImpl term) {
        try {
            IRootWindow rw = (term != null) ? term.getRootWindow() : null;
            Screen s = (rw != null) ? rw.getCurrentScreen() : null;
            return (s != null) ? s.getClass().getName() : "null";
        } catch (Throwable ignored) {
            return "err";
        }
    }

    public void fireTimer(Timer timer) {
        if (timer != uiSyncTimer) return;
        try {
            HMITerminalImpl term = getLastTerminal();
            if (term == null) return;
            long nowWall = System.currentTimeMillis();
            long timerGap = (lastHookTimerWallMs > 0L) ? (nowWall - lastHookTimerWallMs) : 0L;
            lastHookTimerWallMs = nowWall;
            boolean inStandby = isStandbyOrPowerScreen(term);

            IRootWindow rw = term.getRootWindow();
            Screen cur = (rw != null) ? rw.getCurrentScreen() : null;
            if (!aliveWritten) {
                if (rw != null && cur != null
                        && term.getHWGManager() != null && term.getFontLoader() != null) {
                    writeAliveOnce(rw);
                }
            }
            if (inStandby || (aliveWritten && cur == null)) {
                warmStandbySeen = true;
            }
            if (appReady) {
                if (Ds1HwgRenderer.isAnyVisible() && !inStandby) {
                    syncDs1StandbyState(false);
                } else if (inStandby || (closedByAutoScreenChange
                        && isSystemFactoryName(closedAutoFactory)
                        && cur == closedAutoScreenRef)) {
                    syncDs1StandbyState(true);
                } else if (cur != null) {
                    syncDs1StandbyState(false);
                }
            }
            if (appReady && !Ds1HwgRenderer.isAnyVisible()) {
                if (!inStandby && cur != null) {
                    boolean sysStandbyExit = closedByAutoScreenChange
                            && closedAutoScreenRef != null
                            && cur != closedAutoScreenRef
                            && isSystemFactoryName(closedAutoFactory);
                    boolean stdExit = warmStandbySeen && (closedAutoScreenRef == null || cur != closedAutoScreenRef);
                    boolean sleepGap = (timerGap >= 5000L);
                    if (sysStandbyExit || stdExit || sleepGap) {
                        armWarmResumeIfEligible(term, nowWall,
                                sysStandbyExit ? "SYS_STANDBY_EXIT"
                                        : (stdExit ? "STANDBY_EXIT" : ("SLEEP_GAP_" + (timerGap / 1000L) + "s")));
                    }
                }
            }
            if (!bootResumeHandled) {
                if (pollBootAutoResume()) return;
            }
            if (appReady) {
                Ds1HwgRenderer rend = Ds1HwgApp.getInstance().getRenderer();
                if (!boundRenderer) {
                    rend.bindTerminal(term);
                    boundRenderer = true;
                }
                if (rend.isVisible()) {
                    if (timerGap >= 5000L) {
                        wakeGapWhileVisible = true;
                    }
                    // Only probe host Main Menu when overlay is suspended (e.g. parking camera exit)
                    if (rend.isCameraSuspended() && !isCameraOrVideoScreen(term) && !inStandby
                            && findActiveMainMenuWizard(term, safeScreenFactory(term)) != null) {
                        rend.onHostWizardRendered(term);
                    } else if (!rend.isCameraSuspended()) {
                        long lastF = rend.getLastFrameWallMs();
                        if ((timerGap >= 5000L || (lastF > 0L && (nowWall - lastF) >= 6000L))
                                && !rend.isActivelyRendering(nowWall)) {
                            rend.recoverFromWakeOrStall(term, (timerGap >= 5000L) ? "WAKE_GAP" : "SYNC_WATCHDOG");
                        }
                    }
                    return;
                }
            } else if (Ds1HwgRenderer.isAnyVisible()) {
                return;
            }
            // Opportunistically cache genuine factory SoftKey font ONCE per screen transition
            if (!Ds1HwgRenderer.hasCachedCornerFont()) {
                Font f = findLiveSoftKeyFont(term);
                if (f != null) Ds1HwgRenderer.seedCachedCornerFont(f);
            }
            AbstractScreenFactory fallbackSf = safeScreenFactory(term);
            Object wiz = findActiveMainMenuWizard(term, fallbackSf);
            if (wiz != null) {
                syncMainMenuWizardInternal(term, wiz, fallbackSf);
            }
        } catch (Throwable t) {
            if (!syncErrLogged) {
                syncErrLogged = true;
                Ds1HwgRenderer.diag("SYNC_TIMER_ERR " + t.toString());
            }
        } finally {
            try { if (uiSyncTimer != null) uiSyncTimer.restart(); } catch (Throwable ignored) {}
        }
    }

    public void cancelTimer(Timer timer) {
    }

    public void syncMainMenuWizard(HMITerminalImpl term, Object wiz) {
        syncMainMenuWizardInternal(term, wiz, safeScreenFactory(term));
    }

    private void syncMainMenuWizardInternal(HMITerminalImpl term, Object wiz, AbstractScreenFactory fallbackSf) {
        Object cVal = readFieldHierarchy(wiz, "parentCompositeID");
        if (cVal instanceof Integer && ((Integer) cVal).intValue() >= 0) {
            lastParentCompositeId = ((Integer) cVal).intValue();
        }
        int slot = getCachedMainMenuGaugesSlot(wiz, fallbackSf);
        if (slot < 0) return;

        Object btnsObj = readFieldHierarchy(wiz, "buttons");
        if (!(btnsObj instanceof Object[])) return;
        Object[] btns = (Object[]) btnsObj;
        if (slot >= btns.length || btns[slot] == null) return;

        int focusedPos = readIntProp(wiz, "getFocusedPosition", "focusedPosition", -1);
        if (btns[slot] == lastRedAccentBtn
                && focusedPos == lastSyncedFocusPos
                && !isWidgetDisabled(btns[slot])
                && areSlotTextsBright(wiz, slot)) {
            return;
        }
        lastSyncedFocusPos = focusedPos;

        boolean changed = false;
        if (isWidgetDisabled(btns[slot])) {
            forceButtonEnabledSafe(wiz, btns[slot]);
            changed = true;
        }
        if (syncMainMenuLabelBrightness(wiz, btns, slot, focusedPos)) {
            changed = true;
        }
        if (syncMainMenuTooltipRed(wiz, btns, slot, fallbackSf)) {
            changed = true;
        }
        if (changed) {
            setCompositesDirtySafe(btns[slot], false);
            setCompositesDirtySafe(wiz, true);
            triggerRepaintSafe(wiz);
            requestRootRepaint(btns[slot]);
        }
    }

    private int getCachedMainMenuGaugesSlot(Object wiz, AbstractScreenFactory fallbackSf) {
        if (wiz == null) return -1;
        if (wiz == cachedWizForSlots && cachedWizGaugesSlot >= 0) {
            return cachedWizGaugesSlot;
        }
        int slot = findMainMenuGaugesSlot(wiz, fallbackSf);
        if (slot >= 0) {
            cachedWizForSlots = wiz;
            cachedWizGaugesSlot = slot;
            cachedWizCarSlot = findMainMenuCarSlot(wiz, fallbackSf);
        }
        return slot;
    }

    private static AbstractScreenFactory safeScreenFactory(HMITerminalImpl term) {
        if (term == null) return null;
        try {
            IRootWindow rw = term.getRootWindow();
            Screen cur = (rw != null) ? rw.getCurrentScreen() : null;
            return (cur != null) ? cur.getScreenFactory() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private Object findActiveMainMenuWizard(HMITerminalImpl term, AbstractScreenFactory fallbackSf) {
        if (term == null) return null;
        try {
            IRootWindow rw = term.getRootWindow();
            Screen cur = (rw != null) ? rw.getCurrentScreen() : null;
            if (cur == null) return null;
            if (cur == lastWizScreen) {
                Object cached = lastWizObj;
                if (cached != null) {
                    wizCacheHits++;
                    return cached;
                }
                boolean mayHostWizard = (fallbackSf == null || isSystemFactoryName(fallbackSf.getClass().getName()));
                if (!mayHostWizard || lastWizNullScans >= 6 || (System.currentTimeMillis() - lastWizNullAtMs) < 250L) {
                    wizCacheHits++;
                    return null;
                }
            } else {
                lastWizNullScans = 0;
            }
            Object found = scanForWizard(cur, 0, fallbackSf);
            lastWizObj = found;
            lastWizNullAtMs = (found == null) ? System.currentTimeMillis() : 0L;
            lastWizNullScans = (found == null) ? (lastWizNullScans + 1) : 0;
            lastWizScreen = cur;
            wizCacheMisses++;
            return found;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private Object scanForWizard(Object node, int depth, AbstractScreenFactory fallbackSf) {
        if (node == null || depth > 8) return null;
        String cn = node.getClass().getName();
        if ("de.audi.tghu.hmi.view.d4.WizardWidgetD4".equals(cn)
                || cn.endsWith(".WizardWidgetD4")
                || cn.endsWith("$WizardWidgetD4")) {
            if (isMainMenuWizard(node, fallbackSf)) return node;
        }
        if (depth == 0) {
            Object viewsObj = readFieldHierarchy(node, "views");
            if (viewsObj != null && viewsObj.getClass().isArray()) {
                int outerLen = Array.getLength(viewsObj);
                for (int i = 0; i < outerLen; i++) {
                    Object inner = Array.get(viewsObj, i);
                    if (inner == null) continue;
                    if (inner.getClass().isArray()) {
                        int innerLen = Array.getLength(inner);
                        for (int j = 0; j < innerLen; j++) {
                            Object hit = scanForWizard(Array.get(inner, j), depth + 1, fallbackSf);
                            if (hit != null) return hit;
                        }
                    } else {
                        Object hit = scanForWizard(inner, depth + 1, fallbackSf);
                        if (hit != null) return hit;
                    }
                }
            }
        }
        Object chObj = readFieldHierarchy(node, "children");
        if (chObj instanceof ArrayList) {
            ArrayList ch = (ArrayList) chObj;
            for (int i = 0; i < ch.size(); i++) {
                Object hit = scanForWizard(ch.get(i), depth + 1, fallbackSf);
                if (hit != null) return hit;
            }
        }
        return null;
    }

    /**
     * Reads stock K0942_3 WizardWidgetD4.M (int[]) first, falling back to decompiled
     * alias tooltipTextIds if present.
     */
    private static int[] readTooltipTextIds(Object wiz) {
        if (wiz == null) return null;
        Object v = readFieldHierarchy(wiz, "M");
        if (v instanceof int[]) return (int[]) v;
        v = readFieldHierarchy(wiz, "tooltipTextIds");
        return (v instanceof int[]) ? (int[]) v : null;
    }

    /**
     * Reads stock K0942_3 WizardWidgetD4.N (TextElement[]) first, falling back to
     * decompiled alias oemTooltipTexts if present.
     */
    private static TextElement[] readTooltipTextElements(Object wiz) {
        if (wiz == null) return null;
        Object v = readFieldHierarchy(wiz, "N");
        if (v instanceof TextElement[]) return (TextElement[]) v;
        v = readFieldHierarchy(wiz, "oemTooltipTexts");
        return (v instanceof TextElement[]) ? (TextElement[]) v : null;
    }

    private boolean isMainMenuWizard(Object wiz, AbstractScreenFactory fallbackSf) {
        if (wiz == null) return false;
        return findMainMenuCarAndGaugesPresent(wiz, fallbackSf);
    }

    private boolean findMainMenuCarAndGaugesPresent(Object wiz, AbstractScreenFactory fallbackSf) {
        try {
            int[] ids = readTooltipTextIds(wiz);
            if (ids == null) return false;
            Object sfObj = readFieldHierarchy(wiz, "screenFactory");
            AbstractScreenFactory sf = (sfObj instanceof AbstractScreenFactory) ? (AbstractScreenFactory) sfObj : fallbackSf;
            boolean hasCar = false;
            boolean hasGauges = false;
            for (int i = 0; i < ids.length; i++) {
                String lbl = "";
                if (sf != null) {
                    try { lbl = normalizeLabel(sf.getText(ids[i])); } catch (Throwable ignoredTxt) {}
                }
                if (ids[i] == 7124 || "car".equals(lbl)) hasCar = true;
                if (ids[i] == 7126
                        || (audiConnectTextId != Integer.MIN_VALUE && ids[i] == audiConnectTextId)
                        || "ds1 gauges".equals(lbl) || "audi connect".equals(lbl)) {
                    hasGauges = true;
                }
            }
            return hasCar && hasGauges;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private int findMainMenuGaugesSlot(Object wiz, AbstractScreenFactory fallbackSf) {
        if (wiz == null) return -1;
        try {
            int[] ids = readTooltipTextIds(wiz);
            if (ids == null || ids.length == 0) return -1;
            Object sfObj = readFieldHierarchy(wiz, "screenFactory");
            AbstractScreenFactory sf = (sfObj instanceof AbstractScreenFactory) ? (AbstractScreenFactory) sfObj : fallbackSf;
            Object btnsObj = readFieldHierarchy(wiz, "buttons");
            Object[] btns = (btnsObj instanceof Object[]) ? (Object[]) btnsObj : null;

            int bestSlot = -1;
            int bestScore = Integer.MIN_VALUE;
            for (int i = 0; i < ids.length; i++) {
                boolean match = false;
                if (ids[i] == 7126) {
                    if (audiConnectTextId == Integer.MIN_VALUE) audiConnectTextId = 7126;
                    match = true;
                } else if (audiConnectTextId != Integer.MIN_VALUE && ids[i] == audiConnectTextId) {
                    match = true;
                } else if (sf != null) {
                    String low = "";
                    try { low = normalizeLabel(sf.getText(ids[i])); } catch (Throwable ignoredTxt) {}
                    if ("ds1 gauges".equals(low) || "audi connect".equals(low)) {
                        audiConnectTextId = ids[i];
                        match = true;
                    }
                }
                if (!match) continue;

                int score = 0;
                if (btns != null && i < btns.length && btns[i] != null) {
                    if (readBoolProp(btns[i], "isVisible", "visible", true)) score += 2000;
                    int sy = readIntProp(btns[i], "getY", "y", -999);
                    int sx = readIntProp(btns[i], "getX", "x", -999);
                    if (sy > -900) score -= sy;
                    if (sx > -900) score -= Math.abs(sx - 400) / 4;
                }
                if (bestSlot < 0 || score > bestScore) {
                    bestSlot = i;
                    bestScore = score;
                }
            }
            return bestSlot;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private int findMainMenuCarSlot(Object wiz, AbstractScreenFactory fallbackSf) {
        try {
            int[] ids = readTooltipTextIds(wiz);
            Object sfObj = readFieldHierarchy(wiz, "screenFactory");
            AbstractScreenFactory sf = (sfObj instanceof AbstractScreenFactory) ? (AbstractScreenFactory) sfObj : fallbackSf;
            if (ids != null) {
                for (int i = 0; i < ids.length; i++) {
                    String lbl = "";
                    if (sf != null) {
                        try { lbl = normalizeLabel(sf.getText(ids[i])); } catch (Throwable ignoredTxt) {}
                    }
                    if (ids[i] == 7124 || "car".equals(lbl)) return i;
                }
            }
        } catch (Throwable ignored) {}
        return -1;
    }

    private boolean syncMainMenuTooltipRed(Object wiz, Object[] btns, int slot, AbstractScreenFactory fallbackSf) {
        Object connBtn = btns[slot];
        if (connBtn == null || connBtn == lastRedAccentBtn) return false;
        try {
            int carSlot = (wiz == cachedWizForSlots && cachedWizCarSlot >= 0)
                    ? cachedWizCarSlot
                    : findMainMenuCarSlot(wiz, fallbackSf);
            if (carSlot < 0 || carSlot >= btns.length || btns[carSlot] == null) return false;

            Method getPaintsM = lookupMethod(connBtn.getClass(), "getPaints", NO_ARGS);
            Method getCarPaintsM = (btns[carSlot].getClass() == connBtn.getClass())
                    ? getPaintsM : lookupMethod(btns[carSlot].getClass(), "getPaints", NO_ARGS);
            if (getPaintsM == null || getCarPaintsM == null) return false;
            Object carPaintsObj = getCarPaintsM.invoke(btns[carSlot], EMPTY_OBJ);
            Object connPaintsObj = getPaintsM.invoke(connBtn, EMPTY_OBJ);
            if (!(carPaintsObj instanceof SolidPaint[][]) || !(connPaintsObj instanceof SolidPaint[][])) return false;

            SolidPaint[][] cloned = cloneWithRedAccent((SolidPaint[][]) connPaintsObj, (SolidPaint[][]) carPaintsObj);
            boolean applied = applyPaintsTable(connBtn, "setPaints", "paints", (SolidPaint[][]) connPaintsObj, cloned);

            // Mirror nightPaints only if present on widget/mock (stock K0942_3 stores all scheme rows in paints[][])
            Object carNight = readFieldHierarchy(btns[carSlot], "nightPaints");
            Object connNight = readFieldHierarchy(connBtn, "nightPaints");
            if (carNight instanceof SolidPaint[][] && connNight instanceof SolidPaint[][]) {
                SolidPaint[][] clonedNight = cloneWithRedAccent((SolidPaint[][]) connNight, (SolidPaint[][]) carNight);
                applyPaintsTable(connBtn, "setNightPaints", "nightPaints", (SolidPaint[][]) connNight, clonedNight);
            }

            if (applied) {
                lastRedAccentBtn = connBtn;
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static SolidPaint[][] cloneWithRedAccent(SolidPaint[][] connPaints, SolidPaint[][] carPaints) {
        SolidPaint[][] cloned = new SolidPaint[connPaints.length][];
        for (int s = 0; s < connPaints.length; s++) {
            SolidPaint[] srcRow = connPaints[s];
            if (srcRow == null) continue;
            cloned[s] = new SolidPaint[srcRow.length];
            for (int c = 0; c < srcRow.length; c++) cloned[s][c] = srcRow[c];
            if (s < carPaints.length && carPaints[s] != null && carPaints[s].length > 3
                    && carPaints[s][3] != null && cloned[s].length > 3) {
                cloned[s][3] = new SolidPaint(carPaints[s][3].getColor());
            }
        }
        return cloned;
    }

    private static boolean applyPaintsTable(Object widget, String setterName, String fieldName,
                                            SolidPaint[][] oldRef, SolidPaint[][] newRef) {
        try {
            Method m = lookupMethod(widget.getClass(), setterName, PAINTS_ARG);
            if (m != null) {
                m.invoke(widget, new Object[] { newRef });
                return true;
            }
        } catch (Throwable ignoredSet) {}
        return writeFieldHierarchy(widget, fieldName, SolidPaint[][].class, newRef);
    }

    private static void triggerRepaintSafe(Object widget) {
        if (widget == null) return;
        try {
            Method m = lookupMethod(widget.getClass(), "triggerRepaint", NO_ARGS);
            if (m != null) m.invoke(widget, EMPTY_OBJ);
        } catch (Throwable ignored) {}
    }

    private void requestRootRepaint(Object widget) {
        try {
            HMITerminalImpl t = getLastTerminal();
            IRootWindow rw = (t != null) ? t.getRootWindow() : null;
            if (rw != null) rw.repaint();
        } catch (Throwable ignored) {}
    }

    private static boolean areSlotTextsBright(Object wiz, int slot) {
        TextElement[] texts = readTooltipTextElements(wiz);
        if (texts == null || slot < 0 || slot >= texts.length || texts[slot] == null) return false;
        int c = texts[slot].getColor();
        int luma = (((c >> 16) & 0xFF) + ((c >> 8) & 0xFF) + (c & 0xFF)) / 3;
        return luma >= 180;
    }

    private static boolean syncMainMenuLabelBrightness(Object wiz, Object[] btns, int slot, int focusedPos) {
        boolean dirty = false;
        try {
            TextElement[] texts = readTooltipTextElements(wiz);
            if (texts == null || slot < 0 || slot >= texts.length || texts[slot] == null) return false;

            int half = texts.length / 2;
            int targetColor = 0xFFFFFFFF;
            int bestLuma = -1;
            int limit = (half > 0) ? Math.min(half, btns.length) : Math.min(texts.length, btns.length);
            for (int i = 0; i < limit; i++) {
                if (i == slot || i == focusedPos || texts[i] == null || isWidgetDisabled(btns[i])) continue;
                int c = texts[i].getColor();
                int r = (c >> 16) & 0xFF;
                int g = (c >> 8) & 0xFF;
                int b = c & 0xFF;
                int luma = (r + g + b) / 3;
                if (luma >= 180 && luma > bestLuma) {
                    bestLuma = luma;
                    targetColor = c;
                }
            }
            if (texts[slot].getColor() != targetColor) {
                texts[slot].setColor(targetColor);
                dirty = true;
            }
            texts[slot].setOpacity(1.0f);
            if (half > 0 && slot + half < texts.length && texts[slot + half] != null) {
                if (texts[slot + half].getColor() != targetColor) {
                    texts[slot + half].setColor(targetColor);
                    dirty = true;
                }
                texts[slot + half].setOpacity(1.0f);
            }
        } catch (Throwable ignored) {}
        return dirty;
    }

    private void forceButtonEnabledSafe(Object wiz, Object btn) {
        if (btn == null) return;
        try {
            Method m = lookupMethod(btn.getClass(), "setEnabled", BOOL_ARG);
            if (m != null) m.invoke(btn, new Object[] { Boolean.TRUE });
        } catch (Throwable ignored) {}
        if (isWidgetDisabled(btn)) {
            setWidgetStateEnabledBit(btn);
        }
        setCompositesDirtySafe(btn, false);
        setCompositesDirtySafe(wiz, true);
    }

    private static void setCompositesDirtySafe(Object widget, boolean includeLabelComposite) {
        if (widget == null) return;
        try {
            Method m = lookupMethod(widget.getClass(), "setCompositesDirty", BOOL_ARG);
            if (m != null) m.invoke(widget, new Object[] { Boolean.TRUE });
        } catch (Throwable ignored) {}
        if (includeLabelComposite) {
            try {
                Method m2 = lookupMethod(widget.getClass(), "setCompositeDirty", INT_ARG);
                if (m2 != null) m2.invoke(widget, new Object[] { new Integer(7) });
            } catch (Throwable ignored) {}
        }
    }

    private static void setWidgetStateEnabledBit(Object btn) {
        Class cls = btn.getClass();
        while (cls != null && !"java.lang.Object".equals(cls.getName())) {
            try {
                Field f = cls.getDeclaredField("widgetState");
                if (f.getType() == Integer.TYPE) {
                    f.setAccessible(true);
                    f.setInt(btn, f.getInt(btn) | 4);
                    return;
                }
            } catch (Throwable ignored) {}
            try {
                Field fe = cls.getDeclaredField("enabled");
                if (fe.getType() == Boolean.TYPE) {
                    fe.setAccessible(true);
                    fe.setBoolean(btn, true);
                }
            } catch (Throwable ignored) {}
            cls = cls.getSuperclass();
        }
    }

    /** Pure stock replacement for camera / parking / video screen detection (Screen-identity cached). */
    public static boolean isCameraOrVideoScreen(HMITerminalImpl term) {
        if (term == null) return false;
        try {
            IRootWindow rw = term.getRootWindow();
            Screen cur = (rw != null) ? rw.getCurrentScreen() : null;
            if (cur == null) return false;
            if (cur == lastCamScreen) {
                camCacheHits++;
                return lastCamResult;
            }
            boolean isCam = false;
            AbstractScreenFactory sf = cur.getScreenFactory();
            if (sf != null) {
                String nm = sf.getClass().getName().toLowerCase();
                if (nm.indexOf("camera") >= 0 || nm.indexOf("park") >= 0 || nm.indexOf("aps") >= 0
                        || nm.indexOf("video") >= 0 || nm.indexOf("rvc") >= 0 || nm.indexOf("ops") >= 0) {
                    isCam = true;
                }
            }
            if (!isCam) {
                isCam = scanForVideoOrParkingWidget(cur, 0);
            }
            lastCamScreen = cur;
            lastCamResult = isCam;
            camCacheMisses++;
            return isCam;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean scanForVideoOrParkingWidget(Object node, int depth) {
        if (node == null || depth > 8) return false;
        String cn = node.getClass().getName();
        if ("de.audi.tghu.hmi.view.DisplayControllerWidget".equals(cn)
                || "de.audi.tghu.hmi.view.d4.ParkingHoseWidgetD4".equals(cn)) {
            return true;
        }
        if (depth == 0) {
            Object viewsObj = readFieldHierarchy(node, "views");
            if (viewsObj != null && viewsObj.getClass().isArray()) {
                int outerLen = Array.getLength(viewsObj);
                for (int i = 0; i < outerLen; i++) {
                    Object inner = Array.get(viewsObj, i);
                    if (inner == null) continue;
                    if (inner.getClass().isArray()) {
                        int innerLen = Array.getLength(inner);
                        for (int j = 0; j < innerLen; j++) {
                            if (scanForVideoOrParkingWidget(Array.get(inner, j), depth + 1)) return true;
                        }
                    } else if (scanForVideoOrParkingWidget(inner, depth + 1)) {
                        return true;
                    }
                }
            }
        }
        Object chObj = readFieldHierarchy(node, "children");
        if (chObj instanceof ArrayList) {
            ArrayList ch = (ArrayList) chObj;
            for (int i = 0; i < ch.size(); i++) {
                if (scanForVideoOrParkingWidget(ch.get(i), depth + 1)) return true;
            }
        }
        return false;
    }

    /** Captures genuine factory SoftKey LabelWidget font once per Screen instance. */
    public static Font findLiveSoftKeyFont(HMITerminalImpl term) {
        if (term == null) return null;
        try {
            IRootWindow rw = term.getRootWindow();
            Screen cur = (rw != null) ? rw.getCurrentScreen() : null;
            if (cur == null) return null;
            if (cur == lastSoftKeyFontScreen) {
                return lastSoftKeyFont;
            }
            Font found = scanForSoftKeyWidgetFont(cur, 0);
            lastSoftKeyFontScreen = cur;
            if (found != null) {
                lastSoftKeyFont = found;
            }
            return found;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Font scanForSoftKeyWidgetFont(Object node, int depth) {
        if (node == null || depth > 8) return null;
        String cn = node.getClass().getName();
        if (cn.indexOf("SoftKeyWidget") >= 0) {
            Font f = findLabelFontInsideSoftKey(node, 0);
            if (f != null) return f;
        }
        if (depth == 0) {
            Object viewsObj = readFieldHierarchy(node, "views");
            if (viewsObj != null && viewsObj.getClass().isArray()) {
                int outerLen = Array.getLength(viewsObj);
                for (int i = 0; i < outerLen; i++) {
                    Object inner = Array.get(viewsObj, i);
                    if (inner == null) continue;
                    if (inner.getClass().isArray()) {
                        int innerLen = Array.getLength(inner);
                        for (int j = 0; j < innerLen; j++) {
                            Font f = scanForSoftKeyWidgetFont(Array.get(inner, j), depth + 1);
                            if (f != null) return f;
                        }
                    } else {
                        Font f = scanForSoftKeyWidgetFont(inner, depth + 1);
                        if (f != null) return f;
                    }
                }
            }
        }
        Object chObj = readFieldHierarchy(node, "children");
        if (chObj instanceof ArrayList) {
            ArrayList ch = (ArrayList) chObj;
            for (int i = 0; i < ch.size(); i++) {
                Font f = scanForSoftKeyWidgetFont(ch.get(i), depth + 1);
                if (f != null) return f;
            }
        }
        return null;
    }

    private static Font findLabelFontInsideSoftKey(Object node, int depth) {
        if (node == null || depth > 4) return null;
        if (node.getClass().getName().indexOf("LabelWidget") >= 0) {
            Object tesObj = readFieldHierarchy(node, "textElements");
            if (tesObj instanceof TextElement[]) {
                TextElement[] tes = (TextElement[]) tesObj;
                if (tes.length > 0 && tes[0] != null && tes[0].getFont() != null) {
                    return tes[0].getFont();
                }
            }
        }
        Object chObj = readFieldHierarchy(node, "children");
        if (chObj instanceof ArrayList) {
            ArrayList ch = (ArrayList) chObj;
            for (int i = 0; i < ch.size(); i++) {
                Font f = findLabelFontInsideSoftKey(ch.get(i), depth + 1);
                if (f != null) return f;
            }
        }
        return null;
    }

    /** Returns true when a legal/safety disclaimer PartialPopup is currently visible. */
    public static boolean hasActiveDisclaimerPopup(HMITerminalImpl term) {
        return inspectOrDismissPopups(term, false);
    }

    /** Hides any non-volume, non-disclaimer PartialPopup via PartialPopupManager.hidePopup(id). */
    public static void dismissStrayPopups(HMITerminalImpl term) {
        inspectOrDismissPopups(term, true);
    }

    private static boolean inspectOrDismissPopups(HMITerminalImpl term, boolean dismiss) {
        if (term == null) return false;
        try {
            Method gppm = lookupMethod(term.getClass(), "getPartialPopupManager", NO_ARGS);
            if (gppm == null) return false;
            Object ppm = gppm.invoke(term, EMPTY_OBJ);
            if (ppm == null) return false;
            Object visObj = readFieldHierarchy(ppm, "currentVisiblePopups");
            if (visObj == null || !visObj.getClass().isArray()) return false;
            int len = Array.getLength(visObj);
            Method isDiscM = null;
            Method hidePopupM = null;
            for (int i = 0; i < len; i++) {
                Object pop = Array.get(visObj, i);
                if (pop == null) continue;
                int pid = readIntProp(pop, "getPopupID", "popupID", 0);
                if (pid <= 0) pid = readIntProp(pop, "getID", "popupID", 0);
                if (pid == VOLUME_POPUP_ID) continue;
                if (pid > 0) {
                    if (isDiscM == null) {
                        isDiscM = lookupMethod(ppm.getClass(), "isCarDisclaimer", INT_ARG);
                    }
                    if (isDiscM != null) {
                        try {
                            Object d = isDiscM.invoke(null, new Object[] { new Integer(pid) });
                            if (d instanceof Boolean && ((Boolean) d).booleanValue()) {
                                if (!dismiss) return true;
                                continue;
                            }
                        } catch (Throwable ignored) {}
                    }
                }
                if (!dismiss) continue;
                boolean hid = false;
                if (pid > 0) {
                    if (hidePopupM == null) {
                        hidePopupM = lookupMethod(ppm.getClass(), "hidePopup", INT_ARG);
                    }
                    if (hidePopupM != null) {
                        try {
                            hidePopupM.invoke(ppm, new Object[] { new Integer(pid) });
                            hid = true;
                        } catch (Throwable ignored) {}
                    }
                }
                if (!hid) {
                    int style = readIntProp(pop, "getStyle", "style", 2);
                    try {
                        Method hideM = lookupMethod(pop.getClass(), "hide", INT_ARG);
                        if (hideM != null) hideM.invoke(pop, new Object[] { new Integer(style) });
                    } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static final Class[] NO_ARGS = new Class[0];
    private static final Class[] INT_ARG = new Class[] { Integer.TYPE };
    private static final Class[] BOOL_ARG = new Class[] { Boolean.TYPE };
    private static final Class[] PAINTS_ARG = new Class[] { SolidPaint[][].class };
    private static final Object[] EMPTY_OBJ = new Object[0];

    private static String methodSigKey(Class cls, String name, Class[] params) {
        if (params == null || params.length == 0) return cls.getName() + "#" + name + "#0";
        if (params.length == 1) return cls.getName() + "#" + name + "#" + params[0].getName();
        return cls.getName() + "#" + name + "#" + params.length;
    }

    private static Method lookupMethod(Class cls, String name, Class[] params) {
        if (cls == null || name == null) return null;
        String key = methodSigKey(cls, name, params);
        Object cached = METHOD_CACHE.get(key);
        if (cached == MISSING_MEMBER) return null;
        if (cached instanceof Method) return (Method) cached;
        try {
            Method m = cls.getMethod(name, params);
            try { m.setAccessible(true); } catch (Throwable ignoredAcc) {}
            METHOD_CACHE.put(key, m);
            return m;
        } catch (Throwable ignored) {
            METHOD_CACHE.put(key, MISSING_MEMBER);
            return null;
        }
    }

    private static String safeCurrentFactory(IRootWindow rw) {
        try {
            Screen s = (rw != null) ? rw.getCurrentScreen() : null;
            return (s != null && s.getScreenFactory() != null) ? s.getScreenFactory().getClass().getName() : "null";
        } catch (Throwable ignored) {
            return "?";
        }
    }

    private static String normalizeLabel(String raw) {
        if (raw == null) return "";
        return raw.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ').toLowerCase().trim();
    }

    private static boolean isWidgetDisabled(Object btn) {
        if (btn == null) return false;
        try {
            Method m = lookupMethod(btn.getClass(), "isEnabled", NO_ARGS);
            if (m != null) {
                Object res = m.invoke(btn, EMPTY_OBJ);
                if (res instanceof Boolean) return !((Boolean) res).booleanValue();
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static int readIntProp(Object target, String getter, String field, int defVal) {
        if (target == null) return defVal;
        try {
            Method m = lookupMethod(target.getClass(), getter, NO_ARGS);
            if (m != null) {
                Object res = m.invoke(target, EMPTY_OBJ);
                if (res instanceof Integer) return ((Integer) res).intValue();
            }
        } catch (Throwable ignored) {}
        Object fv = readFieldHierarchy(target, field);
        return (fv instanceof Integer) ? ((Integer) fv).intValue() : defVal;
    }

    private static boolean readBoolProp(Object target, String getter, String field, boolean defVal) {
        if (target == null) return defVal;
        try {
            Method m = lookupMethod(target.getClass(), getter, NO_ARGS);
            if (m != null) {
                Object res = m.invoke(target, EMPTY_OBJ);
                if (res instanceof Boolean) return ((Boolean) res).booleanValue();
            }
        } catch (Throwable ignored) {}
        Object fv = readFieldHierarchy(target, field);
        return (fv instanceof Boolean) ? ((Boolean) fv).booleanValue() : defVal;
    }

    private static Object readDeclaredField(Class declClass, Object target, String name) {
        if (declClass == null || target == null || name == null) return null;
        try {
            Field f = declClass.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean writeDeclaredField(Class declClass, Object target, String name, Object val) {
        return writeDeclaredField(declClass, target, name, null, val);
    }

    private static boolean writeDeclaredField(Class declClass, Object target, String name, Class expectedType, Object val) {
        if (declClass == null || target == null || name == null) return false;
        try {
            Field f = declClass.getDeclaredField(name);
            if (expectedType == null || expectedType.isAssignableFrom(f.getType())) {
                f.setAccessible(true);
                f.set(target, val);
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static Field findFieldHierarchy(Class startCls, String name) {
        if (startCls == null || name == null) return null;
        String key = startCls.getName() + "#" + name;
        Object cached = FIELD_CACHE.get(key);
        if (cached == MISSING_MEMBER) return null;
        if (cached instanceof Field) return (Field) cached;
        Class cls = startCls;
        while (cls != null && !"java.lang.Object".equals(cls.getName())) {
            try {
                Field f = cls.getDeclaredField(name);
                f.setAccessible(true);
                FIELD_CACHE.put(key, f);
                return f;
            } catch (Throwable ignored) {}
            cls = cls.getSuperclass();
        }
        FIELD_CACHE.put(key, MISSING_MEMBER);
        return null;
    }

    private static Object readFieldHierarchy(Object target, String name) {
        if (target == null || name == null) return null;
        try {
            Field f = findFieldHierarchy(target.getClass(), name);
            return (f != null) ? f.get(target) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean writeFieldHierarchy(Object target, String name, Class expectedType, Object val) {
        if (target == null || name == null) return false;
        try {
            Field f = findFieldHierarchy(target.getClass(), name);
            if (f != null && (expectedType == null || expectedType.isAssignableFrom(f.getType()))) {
                f.set(target, val);
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }
}
