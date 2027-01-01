package com.a8d4.mmi;

import com.a8d4.ds1.CarGpsMonitor;
import com.a8d4.ds1.Ds1Config;
import com.a8d4.ds1.Ds1DiagLog;
import com.a8d4.ds1.Ds1DynoTracker;
import com.a8d4.ds1.Ds1Logger;
import com.a8d4.ds1.Ds1Protocol;
import com.a8d4.ds1.Ds1State;
import com.a8d4.ds1.WheelSpeedCalibrator;
import com.a8d4.net.ExternalGpsClient;
import com.a8d4.net.SdLogHttpServer;
import com.a8d4.ui.SportGaugesController;

/**
 * In-car runtime singleton for A8 D4 MMI 3G+ DS1 Sport Gauges, Graph, Dyno, and Settings.
 * Coordinates background telemetry, SD CSV logging, port 8080 log HTTP server,
 * rotary/back/hardkey state machine, and the HWG UI renderer.
 * Java 1.4 / IBM J9 2.3 compatible.
 */
public final class Ds1HwgApp implements Runnable {
    public static final int TAB_GAUGES = 0;
    public static final int TAB_GRAPH = 1;
    public static final int TAB_DYNO = 2;
    public static final int TAB_TOOLS = TAB_DYNO;
    public static final int TAB_SETTINGS = 3;

    public static final int TOOL_HUB = -1;
    public static final int TOOL_LAUNCH = 0;
    public static final int TOOL_DYNO = 1;
    public static final int TOOL_DRAG = 2;
    public static final int TOOL_MAP_FAILOVER = 3;
    public static final int TOOL_TUNE_MGR = 4;
    public static final int TOOL_DTC = 5;
    public static final int TOOL_FILE_MGR = 6;
    public static final int TOOL_COUNT = 7;

    public static final String[] TOOL_NAMES = new String[] {
        "Launch Control",
        "Virtual Dyno",
        "Drag Timer",
        "DS1 MAP Fail Overs",
        "DS1 Tune Manager",
        "DTC Diagnostics",
        "MMI File Manager"
    };

    public static final int GRAPH_CAPACITY = 2000;
    public static final int GRAPH_WINDOW = 200;
    public static final int GRAPH_CHANNEL_COUNT = 11;

    public static final String[] GRAPH_NAMES = new String[] {
        "RPM", "Boost", "Target", "Knock", "Lambda", "IAT", "LPFP", "HPFP", "WGD", "STFT", "Pedal"
    };
    public static final int[] GRAPH_COLORS = new int[] {
        0xFFE2E8F0, 0xFFEF4444, 0xFF38BDF8, 0xFFF59E0B, 0xFF10B981, 0xFF06B6D4,
        0xFFA855F7, 0xFFEC4899, 0xFFF97316, 0xFF84CC16, 0xFF94A3B8
    };

    private static final String[] MAP_PRESETS = new String[] {
        "No Label (Blank)",
        "Safe", "91", "93", "94", "100", "104",
        "E30", "E40", "E60", "E85", "Meth",
        "Race", "Stock", "Valet", "Max Cool", "No Start",
        "Custom"
    };

    private static final String SPELLER_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-/. ";
    private static final String SPELLER_LOWER_CHARS = "abcdefghijklmnopqrstuvwxyz0123456789-/. ";

    private static final Ds1HwgApp INSTANCE = new Ds1HwgApp();

    private final Ds1Config config;
    private final Ds1Logger logger;
    private final Ds1DiagLog diagLog;
    private final Ds1State ds1;
    private final ExternalGpsClient gpsClient;
    private final WheelSpeedCalibrator calibrator = new WheelSpeedCalibrator();
    private final SdLogHttpServer httpServer;
    private final SportGaugesController controller;

    private final Ds1HwgRenderer renderer = new Ds1HwgRenderer(this);

    private volatile boolean initialized = false;
    private volatile boolean runningBg = false;
    private Thread bgThread;
    private Thread netMaintThread;
    private final Object initLock = new Object();
    private final Object stateLock = new Object();
    private final Object diagCtrlLock = new Object();
    private volatile boolean diagSyncNeeded = false;
    private volatile boolean diagBootRetryPending = false;
    private volatile long diagBootRetryUntilMs = 0L;
    private volatile long diagBootNextRetryMs = 0L;

    // Navigation & interactive state (6s highlight auto-hide; waking from timeout preserves cursor)
    private static final long FOCUS_HIGHLIGHT_MS = 6000L;
    private static final long EXPORT_MSG_MS = 5000L;
    private static final String MSG_ENABLING_LAUNCH = "Enabling Launch Control...";
    private static final String MSG_LAUNCH_SYNC_BUSY = "Launch sync in progress";
    private final Object msgLock = new Object();

    private static boolean isLaunchSyncMsg(String m) {
        return MSG_ENABLING_LAUNCH.equals(m) || MSG_LAUNCH_SYNC_BUSY.equals(m);
    }
    private volatile int activeTab = TAB_GAUGES;
    private volatile int focusIdx = 0;
    private volatile long focusHighlightUntilMs = 0L;
    private volatile boolean mapPopupOpen = false;
    private volatile int mapPopupCursor = 0;

    // Graph state (tracks streaming state accurately so disconnected ignition cycles never look actively recording)
    private volatile boolean graphStarted = false;
    private volatile boolean graphChannelsExpanded = false;
    private volatile int graphChannelCursor = 0;
    private final boolean[] graphEnabled = new boolean[] {
        true, true, true, true, true, true, false, false, false, false, false
    };
    private final double[][] graphBuf = new double[GRAPH_CHANNEL_COUNT][GRAPH_CAPACITY];
    private final Ds1Protocol.TelemetryFrame sampleFrameScratch = new Ds1Protocol.TelemetryFrame();
    private final Ds1Protocol.TelemetryFrame uiActionFrameScratch = new Ds1Protocol.TelemetryFrame();
    private final Ds1Protocol.TelemetryFrame diagSnapScratch = new Ds1Protocol.TelemetryFrame();
    private int graphHead = 0;
    private int graphCount = 0;
    private int graphSeq = 0;
    private volatile int graphPanOffset = 0;
    private volatile boolean graphScrubActive = false;
    private volatile int graphScrubPos = 0;
    private volatile String lastExportMsg = "";
    private volatile long lastExportMsgUntilMs = 0L;
    private volatile boolean exportInFlight = false;
    private final Object exportTriggerLock = new Object();

    // Dyno / Tools Hub state
    private volatile int selectedRunIdx = 0;
    private int lastObservedRunCount = 0;
    private int lastObservedRunId = 0;
    private volatile boolean dynoScrubActive = false;
    private volatile int dynoCursorIdx = -1;
    private volatile long dynoCursorExpiresMs = 0L;

    private volatile int activeToolPage = TOOL_HUB;
    private volatile int toolsHubIdx = 0;
    private volatile int toolFocusIdx = 0;
    private volatile int toolListIdx = 0;
    private volatile int toolListScroll = 0;
    private volatile boolean toolListMode = false;
    private volatile boolean toolEditing = false;
    private volatile int toolSubTab = 0;       // File Mgr: 0=CSV, 1=Dyno, 2=Drag
    private volatile int toolConfirmAction = 0; // 0=none, 1=delete selected, 2=delete all CSVs, 5=clear DTCs, 6=cal flash
    private volatile int toolConfirmCursor = 0; // 0=Cancel, 1=Confirm
    public static final int DYNO_PICKER_CLOSED = 0;
    public static final int DYNO_PICKER_SAVED = 1;
    public static final int DYNO_PICKER_CMP_STEP1 = 2;
    public static final int DYNO_PICKER_CMP_STEP2 = 3;
    public static final int DYNO_CMP_NONE = -1;
    public static final int DYNO_CMP_CURRENT = -2;

    private volatile int dynoSavedViewIdx = -1;     // -1=Live, 0..N-1=solo saved run (no overlay)
    private volatile int dynoCompareFirstIdx = -1;  // -1=Compare off, 0..N-1=Step 1 saved run
    private volatile int dynoCompareSecondIdx = DYNO_CMP_NONE; // DYNO_CMP_NONE=off, DYNO_CMP_CURRENT=live, 0..N-1=Step 2 saved run
    private volatile int dynoComparePendingFirstIdx = -1;
    private volatile int lastSeenDynoRunId = 0;
    private volatile int dragRecallIdx = -1;    // -1=Live, 0..N-1=saved drag slip
    private volatile String toolStatusMsg = "";
    private volatile long toolStatusUntilMs = 0L;
    private volatile int toolStatusSeq = 0;
    private volatile Ds1DynoTracker.SavedDynoRun[] cachedSavedDynoRuns = new Ds1DynoTracker.SavedDynoRun[0];
    private volatile Ds1DynoTracker.SavedDragSlip[] cachedSavedDragSlips = new Ds1DynoTracker.SavedDragSlip[0];
    private volatile long lastDynoCacheMs = 0L;
    private volatile long lastDragCacheMs = 0L;
    private long carGpsSilentNotFreshSinceMs = 0L;
    private boolean carGpsSawWaitingInSilence = false;
    private volatile String[] cachedCsvNames = new String[0];
    private volatile long[] cachedCsvSizes = new long[0];
    private volatile String[] cachedDtcNames = new String[0];
    private volatile long[] cachedDtcSizes = new long[0];
    private volatile String[] cachedDiagNames = new String[0];
    private volatile long[] cachedDiagSizes = new long[0];
    private volatile int dynoPickerMode = DYNO_PICKER_CLOSED;
    private volatile boolean dynoWeightModalOpen = false;
    private volatile int dynoPickerCursor = 0;
    private volatile boolean dragPickerModalOpen = false;
    private volatile int dragPickerCursor = 0;

    // Settings state
    public static final int SETTINGS_CAT_COUNT = 5;
    private volatile int settingsCat = 0; // 0=DS1 & Logging, 1=Gauges & UI, 2=Shift & Alerts, 3=Maps, 4=Graph Options
    private volatile int settingsRow = 0;
    private volatile boolean settingsDrilledIn = false;
    private volatile boolean editingSetting = false;
    private volatile boolean unitsModalOpen = false;
    private volatile int unitsModalRow = 0;
    private volatile boolean customizeGaugesModalOpen = false;
    private volatile int customizeGaugesRow = 0;
    private volatile boolean customizeGaugesEditing = false;
    public static final int SHIFT_MODAL_ROW_COUNT = 8;
    private volatile boolean shiftModalOpen = false;
    private volatile int shiftModalRow = 0;
    private volatile boolean shiftModalEditing = false;
    private volatile boolean dragSettingsModalOpen = false;
    private volatile int dragSettingsRow = 0;
    private volatile boolean dragSettingsEditing = false;
    private volatile boolean calibrationModalOpen = false;
    private volatile int ethanolModalStage = 0;
    private volatile int ethanolDraftPct = 10;
    private volatile int ethanolCurrentPct = -1;
    private volatile int ethanolConfirmBtn = 0;
    private volatile int lastObservedEthDoneSeq = 0;
    public static final long DRAG_BG_IDLE_TIMEOUT_MS = 15L * 60L * 1000L;
    private volatile boolean dragBgArmed = false;
    private volatile boolean dragDisarmedOnCloseNotice = false;
    private volatile long dragBgArmedTouchMs = 0L;
    private int lastObservedDragSeq = 0;
    private volatile int mapPresetSlot = -1;
    private volatile int mapPresetCursor = 0;
    private volatile int spellerSlot = -1;
    private StringBuffer spellerBuf = new StringBuffer();
    private volatile int spellerCursor = 0;
    private volatile boolean spellerLowercase = false;
    private volatile int dismissedPullSummarySeq = 0;
    private final Ds1DynoTracker.PullSummary appPullScratch = new Ds1DynoTracker.PullSummary();
    private volatile boolean pendingConfigSave = false;
    private volatile long pendingConfigSaveNotBeforeMs = 0L;

    private Ds1HwgApp() {
        this.config = new Ds1Config(Ds1Config.DEFAULT_PATH);
        this.config.load();
        Ds1KeyEventDistributor.setInfoShortcutEnabled(this.config.infoKeyShortcut);
        this.logger = new Ds1Logger(this.config);
        this.diagLog = new Ds1DiagLog(this.config, this.logger);
        this.diagLog.setSnapshotProvider(new Ds1DiagLog.SnapshotProvider() {
            public String buildHeaderBlock() {
                return buildDiagHeaderSummary();
            }
            public String buildPeriodicSnapshotLine(boolean forceHeartbeat) {
                return buildDiagPeriodicSnapshotLine();
            }
            public void onAutoCapReached(String fileName, long bytesWritten) {
                config.diagFileEnabled = false;
                requestConfigSave(false);
                refreshToolDiskCaches(TOOL_FILE_MGR);
                setToolStatusMsg("Self-Diag cap reached: " + fileName);
                renderer.markStaticDirty();
            }
        });
        this.ds1 = new Ds1State(this.config, this.logger);
        this.ds1.getDynoTracker().setChronoSpeedMode(this.config.chronoSpeedSource);
        this.ds1.getDynoTracker().setFullTotalWeightLb(this.config.dynoFullWeightLb);
        this.ds1.getDynoTracker().setOnDemandCapture(false, false);
        this.gpsClient = new ExternalGpsClient(this.config, this.ds1);
        this.gpsClient.setSpeedSampleListener(new ExternalGpsClient.SpeedSampleListener() {
            public void onGpsSpeedSample(double speedMph, long gpsTimeMs, long wallNowMs) {
                ds1.setExternalGpsSpeed(speedMph, wallNowMs);
                ds1.getDynoTracker().onGpsSpeedSample(speedMph, gpsTimeMs, wallNowMs);
            }
        });
        this.gpsClient.setAltitudeSampleListener(new ExternalGpsClient.AltitudeSampleListener() {
            public void onGpsAltitudeSample(double altM, long gpsTimeMs, long wallNowMs) {
                ds1.getDynoTracker().onGpsAltitudeSample(altM, gpsTimeMs, wallNowMs);
            }
        });
        this.httpServer = new SdLogHttpServer(this.config);
        this.httpServer.setDs1State(this.ds1);
        this.httpServer.setLogger(this.logger);
        this.httpServer.setDiagLog(this.diagLog);
        this.controller = new SportGaugesController(this.config, this.ds1, this.logger);
        try {
            Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
                public void run() {
                    diagLog.stop("JVM shutdown");
                    flushPendingConfigSaveNow();
                }
            }, "a8d4-cfg-flush"));
        } catch (Throwable ignored) {}
    }

    public void requestConfigSave(boolean debounce) {
        pendingConfigSaveNotBeforeMs = System.currentTimeMillis() + (debounce ? 1500L : 800L);
        pendingConfigSave = true;
    }

    public boolean isPendingConfigSave() {
        return pendingConfigSave;
    }

    public synchronized void flushPendingConfigSaveNow() {
        if (!pendingConfigSave) return;
        pendingConfigSave = false;
        pendingConfigSaveNotBeforeMs = 0L;
        config.save();
    }

    private void flushPendingConfigSaveAsync() {
        synchronized (this) {
            if (!pendingConfigSave) return;
            pendingConfigSave = false;
            pendingConfigSaveNotBeforeMs = 0L;
        }
        final Ds1Config cfgRef = config;
        Thread t = new Thread(new Runnable() {
            public void run() {
                try { cfgRef.save(); } catch (Throwable ignored) {}
            }
        }, "a8d4-cfg-save");
        int prio = Thread.NORM_PRIORITY - 2;
        if (prio < Thread.MIN_PRIORITY) prio = Thread.MIN_PRIORITY;
        t.setPriority(prio);
        t.setDaemon(true);
        t.start();
    }

    public static Ds1HwgApp getInstance() {
        return INSTANCE;
    }

    public void ensureInitialized() {
        if (initialized) return;
        synchronized (initLock) {
            if (initialized) return;
            initialized = true;
            Ds1HwgRenderer.diag("APP_INIT auto=" + config.autoConnect + " log=" + logger.getResolvedDirSummary());
            if (config.diagFileEnabled) {
                diagBootRetryPending = true;
                diagBootRetryUntilMs = System.currentTimeMillis() + 90000L;
                diagBootNextRetryMs = 0L;
                diagSyncNeeded = true;
            }
            if (config.autoConnect) {
                try { ds1.connect(); } catch (Throwable ignored) {}
            }
            if (config.isGpsEnabled()) {
                try { gpsClient.start(); } catch (Throwable ignored) {}
            }
            runningBg = true;
            bgThread = new Thread(this, "a8d4-bg-sampler");
            int prio = Thread.NORM_PRIORITY - 1;
            if (prio < Thread.MIN_PRIORITY) prio = Thread.MIN_PRIORITY;
            bgThread.setPriority(prio);
            bgThread.setDaemon(true);
            bgThread.start();
            netMaintThread = new Thread(new Runnable() {
                public void run() {
                    runNetMaintLoop();
                }
            }, "a8d4-net-maint");
            int lowPrio = Thread.NORM_PRIORITY - 2;
            if (lowPrio < Thread.MIN_PRIORITY) lowPrio = Thread.MIN_PRIORITY;
            netMaintThread.setPriority(lowPrio);
            netMaintThread.setDaemon(true);
            netMaintThread.start();
        }
    }

    private void runNetMaintLoop() {
        long initAtMs = System.currentTimeMillis();
        try {
            long firstDelay = 18000L - (System.currentTimeMillis() - initAtMs);
            if (firstDelay > 0L) Thread.sleep(firstDelay);
        } catch (InterruptedException ie) {
            return;
        }
        while (runningBg) {
            boolean healthy = false;
            try {
                if (!httpServer.isRunning()) {
                    httpServer.setOverrideLogDir(logger.getActiveOrResolvedDirPath());
                    httpServer.start();
                    httpServer.refreshLocalIpsBackground(true);
                } else {
                    httpServer.setOverrideLogDir(logger.getActiveOrResolvedDirPath());
                    httpServer.ensureApBoundAndDiagnose();
                    httpServer.refreshLocalIpsBackground(false);
                    healthy = httpServer.isApMaintSettled();
                }
            } catch (Throwable ignored) {}
            try {
                if (gpsClient.isWifiActive()) {
                    gpsClient.ensureApPfOpen();
                }
            } catch (Throwable ignored) {}
            try {
                // Ensure read-only QNX SD mount is remounted RW in background even when Self-Diag is Off
                if (!logger.isActive()) {
                    logger.resolveWritableLogDir();
                }
                logger.refreshCachedDirSummaryBackground();
                if (config.diagFileEnabled && !diagLog.isRunning() && !diagLog.isStoppedByCap()
                        && !diagSyncNeeded && !diagBootRetryPending) {
                    String wd = logger.resolveWritableLogDir();
                    if (wd != null && wd.length() > 0) {
                        diagBootRetryUntilMs = System.currentTimeMillis() + 15000L;
                        diagBootNextRetryMs = 0L;
                        diagBootRetryPending = true;
                        diagSyncNeeded = true;
                    }
                }
            } catch (Throwable ignored) {}
            try {
                if (Ds1RuntimeHook.isAliveWritten()) {
                    Ds1RuntimeHook.capOrClearJ9BootLog(false);
                }
            } catch (Throwable ignored) {}
            try {
                Thread.sleep(healthy ? 30000L : 15000L);
            } catch (InterruptedException ie) {
                break;
            }
        }
    }

    public void run() {
        long lastTs = 0L;
        long initAtMs = System.currentTimeMillis();
        long nextTickMs = initAtMs + 100L;
        while (runningBg) {
            long waitMs = nextTickMs - System.currentTimeMillis();
            if (waitMs > 0L) {
                try {
                    Thread.sleep(waitMs);
                } catch (InterruptedException e) {
                    break;
                }
            }
            nextTickMs += 100L;
            long nowMs = System.currentTimeMillis();
            if (nextTickMs < nowMs - 300L) nextTickMs = nowMs + 100L;

            int curSt = ds1.getState();
            try {
                if (curSt == Ds1State.STATE_CONNECTED_STREAMING) {
                    syncGraphStartedFromDs1();
                    if (graphStarted) {
                        ds1.copyLatestTelemetryInto(sampleFrameScratch);
                        if (sampleFrameScratch.receivedAtMs > 0L && sampleFrameScratch.receivedAtMs != lastTs) {
                            lastTs = sampleFrameScratch.receivedAtMs;
                            pushGraphSample(sampleFrameScratch);
                        }
                        if (logger.pollAutoWotTrigger(sampleFrameScratch.pedalPct, nowMs, exportInFlight)) {
                            launchAsyncCsvExport(true);
                        }
                    } else if (ds1.isUserPausedLog()) {
                        logger.cancelPendingAutoWot("USER_PAUSED");
                    }
                } else {
                    logger.cancelPendingAutoWot("NOT_STREAMING");
                    if (graphStarted) {
                        graphStarted = false;
                        renderer.markStaticDirty();
                    }
                }
                // Auto-select highest-gear full pull when a new dyno run completes (zero per-tick array allocation)
                Ds1DynoTracker trCheck = ds1.getDynoTracker();
                int curRunCnt = trCheck.getRunCount();
                int curRunId = trCheck.getLatestRunId();
                if (curRunCnt != lastObservedRunCount || curRunId != lastObservedRunId) {
                    lastObservedRunCount = curRunCnt;
                    lastObservedRunId = curRunId;
                    selectedRunIdx = trCheck.pickDefaultRunIndex();
                }
                pollDragBgLifecycle(nowMs);
                pollCarGpsIgnitionWake(nowMs);
                if (calibrationModalOpen) {
                    pollCalibrationTick(nowMs);
                }
                if (pendingConfigSave && nowMs >= pendingConfigSaveNotBeforeMs) {
                    flushPendingConfigSaveAsync();
                }
                if (diagSyncNeeded) {
                    diagSyncNeeded = false;
                    syncDiagConfigOffUi();
                } else if (diagBootRetryPending && config.diagFileEnabled && !diagLog.isRunning()) {
                    if (nowMs >= diagBootNextRetryMs) {
                        syncDiagConfigOffUi();
                    }
                }
                int ethSeq = ds1.getEthanolOpDoneSeq();
                if (ethSeq != lastObservedEthDoneSeq) {
                    lastObservedEthDoneSeq = ethSeq;
                    String resMsg = ds1.getEthanolOpLastResult();
                    if (resMsg != null && resMsg.length() > 0) {
                        setExportMsg(resMsg);
                    }
                }
                if (activeTab == TAB_GAUGES && ethanolModalStage == 0 && focusIdx >= focusCountForTab(TAB_GAUGES)) {
                    focusIdx = 0;
                    clearFocusHighlight();
                }
            } catch (Throwable bgErr) {
                try { Ds1HwgRenderer.diag("BG_LOOP_ERR " + bgErr.toString()); } catch (Throwable ignored) {}
            }
        }
    }

    /** Wakes DS1 from ignition-off radio silence when built-in Car GPS resumes fresh ticks after continuous ~6s silence (KOEO Terminal 15 wake). */
    public void pollCarGpsIgnitionWake(long nowMs) {
        if (!ds1.isShutoffSilenceActive()) {
            carGpsSilentNotFreshSinceMs = 0L;
            carGpsSawWaitingInSilence = false;
            return;
        }
        CarGpsMonitor cg = CarGpsMonitor.getInstance();
        if (!cg.isNavHooked()) return;
        if (!cg.hasFreshFix(nowMs)) {
            if (carGpsSilentNotFreshSinceMs == 0L) {
                carGpsSilentNotFreshSinceMs = nowMs;
            } else if ((nowMs - carGpsSilentNotFreshSinceMs) >= 1500L) {
                // hasFreshFix() already enforces >4.5s since lastPosUpdateMs -> ~6.0s total continuous silence
                carGpsSawWaitingInSilence = true;
            }
        } else if (carGpsSawWaitingInSilence) {
            carGpsSilentNotFreshSinceMs = 0L;
            carGpsSawWaitingInSilence = false;
            ds1.exitShutoffSilence("CAR_GPS_WAKE", true);
        } else {
            // Reset transient <1.5s dropout timer so two non-contiguous glitches never false-wake while parked
            carGpsSilentNotFreshSinceMs = 0L;
        }
    }

    /** Immediately aligns graphStarted with DS1 streaming/auto-resume state so Start/Stop button never desyncs. */
    public boolean syncGraphStartedFromDs1() {
        if (ds1.getState() == Ds1State.STATE_CONNECTED_STREAMING && !ds1.isUserPausedLog() && !graphStarted) {
            synchronized (stateLock) {
                if (!ds1.isUserPausedLog() && !graphStarted) {
                    graphStarted = true;
                    graphPanOffset = 0;
                    graphScrubActive = false;
                    graphScrubPos = 0;
                    if (activeTab == TAB_GRAPH && focusIdx >= 4) focusIdx = 0;
                    renderer.markStaticDirty();
                    return true;
                }
            }
        }
        return false;
    }

    public void pollCalibrationTick(long nowMs) {
        if (!calibrationModalOpen) return;
        int st = calibrator.getState();
        if (st != WheelSpeedCalibrator.STATE_VERIFY_GPS
                && st != WheelSpeedCalibrator.STATE_VERIFY_CRUISE
                && st != WheelSpeedCalibrator.STATE_SAMPLING) {
            return;
        }
        ds1.copyLatestTelemetryInto(sampleFrameScratch);
        boolean ds1Live = (ds1.getState() == Ds1State.STATE_CONNECTED_STREAMING);
        double rawWhl = !Double.isNaN(sampleFrameScratch.wheelAvgSpeedMph)
                ? sampleFrameScratch.wheelAvgSpeedMph
                : (!Double.isNaN(sampleFrameScratch.rawWheelSpeedMph)
                    ? sampleFrameScratch.rawWheelSpeedMph
                    : sampleFrameScratch.speedMph);
        CarGpsMonitor carGps = CarGpsMonitor.getInstance();
        String calSrc = Ds1Config.validCalGpsSource(config.calGpsSource);
        boolean useCar = Ds1Config.CAL_GPS_CAR.equals(calSrc)
                || (Ds1Config.CAL_GPS_AUTO.equals(calSrc) && !gpsClient.hasFreshSpeed(nowMs) && carGps.hasFreshSpeed(nowMs));
        if (useCar) {
            calibrator.update(nowMs, ds1Live, rawWhl, sampleFrameScratch.pedalPct,
                    carGps.hasFreshSpeed(nowMs), carGps.getAutoHaversineMph(),
                    carGps.getHz(), carGps.getSatsUsed(), "Car GPS", config);
        } else {
            calibrator.update(nowMs, ds1Live, rawWhl, sampleFrameScratch.pedalPct,
                    gpsClient.hasFreshSpeed(nowMs), gpsClient.getSpeedMph(),
                    gpsClient.getHz(), gpsClient.getSatellites(), "External GPS", config);
        }
    }

    private void pushGraphSample(Ds1Protocol.TelemetryFrame f) {
        synchronized (stateLock) {
            double stftMax = Math.max(
                    Double.isNaN(f.stftB1Pct) ? 0.0 : Math.abs(f.stftB1Pct),
                    Double.isNaN(f.stftB2Pct) ? 0.0 : Math.abs(f.stftB2Pct));
            boolean useAvgKnk = Ds1Config.KNOCK_SRC_AVG.equals(Ds1Config.validKnockSource(config.knockSource));
            double knkVal = useAvgKnk ? f.knockAvgDeg : f.knockWorstDeg;
            graphBuf[0][graphHead] = zeroIfNaN(f.rpm);
            graphBuf[1][graphHead] = zeroIfNaN(f.boostPsi);
            graphBuf[2][graphHead] = zeroIfNaN(f.targetBoostPsi);
            graphBuf[3][graphHead] = Math.abs(zeroIfNaN(knkVal));
            graphBuf[4][graphHead] = zeroIfNaN(f.lambda);
            graphBuf[5][graphHead] = zeroIfNaN(f.iatF);
            graphBuf[6][graphHead] = zeroIfNaN(f.lpfpBar);
            graphBuf[7][graphHead] = zeroIfNaN(f.hpfpMpa);
            graphBuf[8][graphHead] = zeroIfNaN(f.wgdPct);
            graphBuf[9][graphHead] = stftMax;
            graphBuf[10][graphHead] = zeroIfNaN(f.pedalPct);
            graphHead = (graphHead + 1) % GRAPH_CAPACITY;
            if (graphCount < GRAPH_CAPACITY) graphCount++;
            graphSeq++;
        }
    }

    public Ds1Config getConfig() { return config; }
    public Ds1Logger getLogger() { return logger; }
    public Ds1DiagLog getDiagLog() { return diagLog; }
    public Ds1State getDs1() { return ds1; }
    public ExternalGpsClient getGpsClient() { return gpsClient; }
    public CarGpsMonitor getCarGps() { return CarGpsMonitor.getInstance(); }
    public WheelSpeedCalibrator getCalibrator() { return calibrator; }
    public SdLogHttpServer getHttpServer() { return httpServer; }
    public SportGaugesController getController() { return controller; }
    public Ds1HwgRenderer getRenderer() { return renderer; }

    public int getActiveTab() { return activeTab; }
    public int getFocusIdx() { return focusIdx; }
    public boolean isMapPopupOpen() { return mapPopupOpen; }
    public int getMapPopupCursor() { return mapPopupCursor; }
    public boolean isGraphStarted() { return graphStarted; }
    public boolean isGraphChannelsExpanded() { return graphChannelsExpanded; }
    public int getGraphChannelCursor() { return graphChannelCursor; }
    public boolean[] getGraphEnabled() { return graphEnabled; }
    public int getGraphCount() { synchronized (stateLock) { return graphCount; } }
    public int getGraphHead() { synchronized (stateLock) { return graphHead; } }
    public void getGraphHeadAndCount(int[] outHeadCount) {
        synchronized (stateLock) {
            outHeadCount[0] = graphHead;
            outHeadCount[1] = graphCount;
        }
    }
    public int getGraphSeq() { synchronized (stateLock) { return graphSeq; } }
    public int getGraphPanOffset() { return graphPanOffset; }
    public boolean isGraphScrubActive() { return graphScrubActive; }
    public int getGraphScrubPos() { return graphScrubPos; }
    public boolean isDynoScrubActive() { return dynoScrubActive; }
    public int getRawDynoCursorIdx() { return dynoCursorIdx; }
    public double[][] getGraphBuf() { return graphBuf; }
    public int getActiveToolPage() { return activeToolPage; }
    public int getToolsHubIdx() { return toolsHubIdx; }
    public int getToolFocusIdx() { return toolFocusIdx; }
    private volatile int calModalBtn = 0; // 0=primary/cancel, 1=confirm/finish inside Cal Flash modal

    public int getToolCalModalBtn() { return calModalBtn; }

    public int getToolListIdx() { return toolListIdx; }
    public int getToolListScroll() { return toolListScroll; }
    public boolean isToolListMode() { return toolListMode; }
    public boolean isToolEditing() { return toolEditing; }
    public int getToolSubTab() { return toolSubTab; }
    public int getToolConfirmAction() { return toolConfirmAction; }
    public int getToolConfirmCursor() { return toolConfirmCursor; }
    public int getDynoSavedViewIdx() { return dynoSavedViewIdx; }
    public int getDynoCompareFirstIdx() { return dynoCompareFirstIdx; }
    public int getDynoCompareSecondIdx() { return dynoCompareSecondIdx; }
    public int getDynoComparePendingFirstIdx() { return dynoComparePendingFirstIdx; }
    public boolean isDynoCompareActive() { return dynoCompareFirstIdx >= 0 && dynoCompareSecondIdx != DYNO_CMP_NONE; }
    public int getDragRecallIdx() { return dragRecallIdx; }
    public int getToolStatusSeq() { return toolStatusSeq; }
    public Ds1DynoTracker.SavedDynoRun[] getCachedSavedDynoRuns() { return cachedSavedDynoRuns; }
    public Ds1DynoTracker.SavedDragSlip[] getCachedSavedDragSlips() { return cachedSavedDragSlips; }
    public String[] getCachedCsvNames() { return cachedCsvNames; }
    public long[] getCachedCsvSizes() { return cachedCsvSizes; }
    public String[] getCachedDtcNames() { return cachedDtcNames; }
    public long[] getCachedDtcSizes() { return cachedDtcSizes; }
    public String[] getCachedDiagNames() { return cachedDiagNames; }
    public long[] getCachedDiagSizes() { return cachedDiagSizes; }
    public boolean isDynoPickerModalOpen() { return dynoPickerMode != DYNO_PICKER_CLOSED; }
    public int getDynoPickerMode() { return dynoPickerMode; }
    public boolean isDynoWeightModalOpen() { return dynoWeightModalOpen; }
    public int getDynoPickerCursor() { return dynoPickerCursor; }
    public boolean isDragPickerModalOpen() { return dragPickerModalOpen; }
    public int getDragPickerCursor() { return dragPickerCursor; }

    public void requestDiagConfigSync() {
        diagBootRetryPending = false;
        if (config.diagFileEnabled) {
            if (diagLog.isRunning()) {
                setToolStatusMsg("Self-Diag ON (" + (Ds1Config.validDiagMaxKb(config.diagMaxKb) / 1024) + " MB cap)");
            } else {
                setToolStatusMsg("Starting Self-Diag...");
            }
        } else {
            if (diagLog.isRunning()) {
                setToolStatusMsg("Stopping Self-Diag...");
            } else {
                setToolStatusMsg("Self-Diag Off");
            }
        }
        diagSyncNeeded = true;
        renderer.markStaticDirty();
    }

    public void flushDiagSyncForTest() {
        diagSyncNeeded = false;
        syncDiagConfigOffUi();
    }

    private void syncDiagConfigOffUi() {
        synchronized (diagCtrlLock) {
            if (config.diagFileEnabled) {
                if (!diagLog.isRunning()) {
                    boolean ok = diagLog.start(Ds1HwgRenderer.getPriorDiagLinesSnapshot());
                    if (!ok) {
                        long now = System.currentTimeMillis();
                        if (diagBootRetryPending) {
                            if (now < diagBootRetryUntilMs) {
                                diagBootNextRetryMs = now + 5000L;
                                setToolStatusMsg("Waiting for SD card (Self-Diag)...");
                            } else {
                                diagBootRetryPending = false;
                                setToolStatusMsg("Self-Diag paused (no writable SD)");
                            }
                        } else {
                            config.diagFileEnabled = false;
                            requestConfigSave(false);
                            String err = diagLog.getLastError();
                            setToolStatusMsg((err != null && err.length() > 0) ? err : "No writable SD folder for Self-Diag");
                        }
                    } else {
                        diagBootRetryPending = false;
                        String resolved = logger.getActiveOrResolvedDirPath();
                        if (resolved != null && resolved.length() > 0) {
                            httpServer.setOverrideLogDir(resolved);
                        }
                        setToolStatusMsg("Self-Diag (" + (diagLog.isOnSdCard() ? "SD" : "HDD") + "): " + diagLog.getActiveFileName());
                    }
                } else {
                    diagLog.updateMaxKb(config.diagMaxKb);
                    setToolStatusMsg("Self-Diag ON (" + (Ds1Config.validDiagMaxKb(config.diagMaxKb) / 1024) + " MB cap)");
                }
            } else {
                if (diagLog.isRunning()) {
                    diagLog.stop("Stopped by user", true);
                    setToolStatusMsg("Self-Diag stopped");
                }
            }
            renderer.markStaticDirty();
        }
    }

    private String buildDiagHeaderSummary() {
        Runtime rt = Runtime.getRuntime();
        StringBuffer sb = new StringBuffer(384);
        sb.append("# Heap: free=").append(rt.freeMemory() / 1024L)
          .append("KB total=").append(rt.totalMemory() / 1024L).append("KB\n");
        sb.append("# Config: layout=").append(config.layout)
          .append(" gauges=").append(config.gaugeCount)
          .append(" bootResume=").append(config.isBootResumeEnabled())
          .append(" knob=").append(config.wheelInvert ? "rev" : "norm")
          .append(" infoKey=").append(config.infoKeyShortcut)
          .append(" autoConnect=").append(config.autoConnect)
          .append(" ds1=").append(config.ds1Host).append(':').append(config.ds1Port)
          .append(" lastDs1=").append(config.lastDs1Host).append(':').append(config.lastDs1Port).append('\n');
        sb.append("# Logging: dir=").append(logger.getResolvedDirSummary())
          .append(" save=").append(config.logSaveMode)
          .append(" rate=").append(config.logRateMode)
          .append(" capMin=").append(config.logMinutes)
          .append(" staging=").append(logger.getStagingModeSummary())
          .append(" postPull=").append(config.postPullReportEnabled ? "on/" : "off/")
          .append(Ds1Config.validPostPullDurationSec(config.postPullDurationSec)).append("s\n");
        sb.append("# Shift: auto=").append(config.autoManualShiftEnabled)
          .append(" miniTop=").append(config.miniTopShiftEnabled)
          .append(" miniBot=").append(config.miniBottomShiftEnabled)
          .append(" style=").append(config.shiftLightStyle)
          .append(" dir=").append(config.shiftLightDirection)
          .append(" start=").append(config.shiftStartRpm)
          .append(" point=").append(config.shiftPointRpm)
          .append(" leadMs=").append(config.shiftLeadMs)
          .append(" gearOff=").append(config.shiftGearOffset)
          .append(" knockSrc=").append(config.knockSource).append('\n');
        sb.append("# Failover: en=").append(config.mapFailoverEnabled)
          .append(" map=").append(Ds1Config.clampMapSlot(config.mapFailoverTarget))
          .append(" load>=").append(Ds1Config.clampFailoverLoadMinPct(config.failoverLoadMinPct)).append('%')
          .append(" rpm>=").append(Ds1Config.clampFailoverRpmMin(config.failoverRpmMin))
          .append(" knkSrc=").append(Ds1Config.validKnockSource(config.failoverKnockSource))
          .append(" knk=").append(config.failoverKnockInstantDeg).append('/')
          .append(config.failoverKnockTimedDeg).append('/').append(config.failoverKnockTimeMs)
          .append(" lpfp=").append(config.failoverLpfpInstantBar).append('/')
          .append(config.failoverLpfpTimedBar).append('/').append(config.failoverLpfpTimeMs)
          .append(" hpfpDrop=").append(config.failoverHpfpDeficitInstantMpa).append('/')
          .append(config.failoverHpfpDeficitTimedMpa).append('/').append(config.failoverHpfpTimeMs).append('\n');
        sb.append("# GPS: src=").append(config.getEffectiveGpsSource())
          .append(" chip=").append(Ds1Config.validGpsUsbChip(config.gpsUsbLastChip))
          .append(" activeChip=").append(gpsClient.getActiveUsbChip())
          .append(" init=").append(Ds1Config.validGpsUsbRateInit(config.gpsUsbRateInit))
          .append(" baud=").append(Ds1Config.validGpsUsbBaud(config.gpsUsbBaud))
          .append(" proto=").append(config.gpsProtocol)
          .append(" port=").append(config.gpsPort)
          .append(" chronoSrc=").append(config.chronoSpeedSource)
          .append(" tireFactor=").append(Ds1Config.formatTireFactor(config.tireCircFactor)).append('\n');
        sb.append("# HTTP: ").append(httpServer.getStatusSummary())
          .append(" url=").append(httpServer.getPrimaryPortalUrl()).append('\n');
        String vin = ds1.getVerVin();
        String firm = ds1.getVerObdFirm();
        String worm = ds1.getVerObdWorm();
        String ecuTxt = ds1.getVerEcuTxt();
        if ((vin != null && vin.length() > 0) || (firm != null && firm.length() > 0)
                || (worm != null && worm.length() > 0)) {
            sb.append("# ECU: vin=").append(vin).append(" fw=").append(firm);
            if (worm != null && worm.length() > 0) {
                sb.append(" obd=").append(worm);
            }
            sb.append(" flash=").append(ecuTxt).append('\n');
        }
        return sb.toString();
    }

    private String buildDiagPeriodicSnapshotLine() {
        Ds1Protocol.TelemetryFrame snapF = diagSnapScratch;
        ds1.copyLatestTelemetryInto(snapF);
        long nowMs = System.currentTimeMillis();
        Runtime rt = Runtime.getRuntime();
        String ep = ds1.getActiveEndpoint();
        if (ep == null || ep.length() == 0) ep = "none";
        String alert = controller.evaluateFaultAlert(snapF);
        StringBuffer sb = new StringBuffer(256);
        sb.append("tab=").append(activeTab).append('/').append(activeToolPage)
          .append(" | ds1=").append(ds1.getState()).append('@').append(ds1.getPacketsPerSec()).append("Hz(").append(ep).append(')')
          .append(" | rpm=").append(Double.isNaN(snapF.rpm) ? "--" : String.valueOf((int) Math.round(snapF.rpm)))
          .append(" g=").append(snapF.gear)
          .append(snapF.transManual ? "M" : "A")
          .append(" boost=").append(Double.isNaN(snapF.boostPsi) ? "--" : Ds1HwgRenderer.fixed(snapF.boostPsi, 1))
          .append(" ped=").append(Double.isNaN(snapF.pedalPct) ? "--" : String.valueOf((int) Math.round(snapF.pedalPct)))
          .append(" oil=").append(Double.isNaN(snapF.oilTempF) ? "--" : String.valueOf((int) Math.round(snapF.oilTempF)))
          .append(" gbox=").append(Double.isNaN(snapF.gearboxOilTempF) ? "--" : String.valueOf((int) Math.round(snapF.gearboxOilTempF)))
          .append(" knk=").append(Double.isNaN(snapF.knockWorstDeg) ? "--" : Ds1HwgRenderer.fixed(snapF.knockWorstDeg, 1))
          .append('/').append(Double.isNaN(snapF.knockAvgDeg) ? "--" : Ds1HwgRenderer.fixed(snapF.knockAvgDeg, 1))
          .append(" lpf=").append(Double.isNaN(snapF.lpfpBar) ? "--" : Ds1HwgRenderer.fixed(snapF.lpfpBar, 2))
          .append(" hpf=").append(Double.isNaN(snapF.hpfpMpa) ? "--" : Ds1HwgRenderer.fixed(snapF.hpfpMpa, 1))
          .append(" bat=").append(Double.isNaN(snapF.battVolts) ? "--" : Ds1HwgRenderer.fixed(snapF.battVolts, 1))
          .append(" | ").append(renderer.buildTroubleshootingPerfSummary())
          .append(" | ").append(Ds1RuntimeHook.getPerfSummary())
          .append(" | log=").append(logger.getRows()).append("r/drop").append(logger.getDroppedRows())
          .append('(').append(logger.getLastWriteMs()).append('/').append(logger.getMaxWriteMs()).append("ms)")
          .append(" | gps=").append(gpsClient.getStatusText()).append('/').append(CarGpsMonitor.getInstance().getStatusText(nowMs))
          .append(" | heap=").append(rt.freeMemory() / 1024L).append('/').append(rt.totalMemory() / 1024L).append("KB")
          .append(" | http=").append(httpServer.getStatusSummary());
        if (alert != null) sb.append(" | ALERT=").append(alert);
        String lErr = ds1.getLastError();
        if (lErr != null && lErr.length() > 0 && ds1.getState() != Ds1State.STATE_CONNECTED_STREAMING) {
            sb.append(" | ds1Err=").append(lErr);
        }
        String logErr = logger.getLastError();
        if (logErr != null && logErr.length() > 0) sb.append(" | logErr=").append(logErr);
        return sb.toString();
    }

    public String getToolStatusMsg() {
        String m;
        long until;
        synchronized (msgLock) {
            m = toolStatusMsg;
            until = toolStatusUntilMs;
        }
        if (m == null || m.length() == 0) return "";
        if (isLaunchSyncMsg(m) && ds1 != null && !ds1.isLaunchSyncingUi()) {
            synchronized (msgLock) {
                if (m.equals(toolStatusMsg) && toolStatusUntilMs == until && !ds1.isLaunchSyncingUi()) {
                    toolStatusMsg = "";
                    toolStatusUntilMs = 0L;
                    return "";
                }
                m = toolStatusMsg;
                until = toolStatusUntilMs;
            }
            if (m == null || m.length() == 0) return "";
        }
        if (until > 0L && System.currentTimeMillis() >= until) return "";
        return m;
    }

    public void setToolStatusMsg(String msg) {
        synchronized (msgLock) {
            toolStatusMsg = (msg == null) ? "" : msg;
            toolStatusUntilMs = (toolStatusMsg.length() > 0) ? (System.currentTimeMillis() + EXPORT_MSG_MS) : 0L;
            toolStatusSeq++;
        }
    }

    public void pollDragBgLifecycle(long nowMs) {
        Ds1DynoTracker trCheck = ds1.getDynoTracker();
        int curDragSeq = trCheck.getDragCompletedSeq();
        if (curDragSeq != lastObservedDragSeq) {
            if (!trCheck.isWotActive()) {
                lastObservedDragSeq = curDragSeq;
                if (dragBgArmed) {
                    dragBgArmed = false;
                    dragBgArmedTouchMs = 0L;
                    syncOnDemandToolCapture();
                    String dSum = trCheck.getLastCompletedDragSummary();
                    if (activeTab == TAB_GAUGES && dSum != null && dSum.length() > 0) {
                        setExportMsg(dSum);
                    } else if (activeTab == TAB_TOOLS && activeToolPage == TOOL_DRAG) {
                        setToolStatusMsg("Run complete - Timer off");
                    }
                    if (renderer != null) renderer.markStaticDirty();
                }
            }
        }
        if (dragBgArmed) {
            if (trCheck.isDragRunInProgress()) {
                dragBgArmedTouchMs = nowMs;
            } else if (dragBgArmedTouchMs > 0L && (nowMs - dragBgArmedTouchMs) >= DRAG_BG_IDLE_TIMEOUT_MS) {
                dragBgArmed = false;
                dragBgArmedTouchMs = 0L;
                syncOnDemandToolCapture();
                if (activeTab == TAB_GAUGES) {
                    setExportMsg("Drag Timer auto-disarmed (15m idle)");
                } else if (activeTab == TAB_TOOLS && activeToolPage == TOOL_DRAG) {
                    setToolStatusMsg("Timer auto-disarmed (15m)");
                }
                if (renderer != null) renderer.markStaticDirty();
            }
        }
    }

    public boolean isDragBgArmed() {
        return dragBgArmed;
    }

    public void setDragBgArmed(boolean on) {
        dragBgArmed = on;
        dragBgArmedTouchMs = on ? System.currentTimeMillis() : 0L;
        lastObservedDragSeq = ds1.getDynoTracker().getDragCompletedSeq();
        syncOnDemandToolCapture();
        if (renderer != null) renderer.markStaticDirty();
    }

    public void disarmDragOnShutoff() {
        if (dragBgArmed) {
            dragBgArmed = false;
            dragBgArmedTouchMs = 0L;
            syncOnDemandToolCapture();
            if (renderer != null) renderer.markStaticDirty();
        }
    }

    private void syncOnDemandToolCapture() {
        boolean dynoOn = (activeTab == TAB_TOOLS && activeToolPage == TOOL_DYNO);
        boolean dragOn = dragBgArmed && !dynoOn;
        ds1.getDynoTracker().setOnDemandCapture(dynoOn, dragOn);
    }

    private void refreshCsvCacheOnly() {
        try {
            java.io.File[] csvs = logger.listSavedCsvFiles();
            String[] names = new String[csvs.length];
            long[] sizes = new long[csvs.length];
            for (int i = 0; i < csvs.length; i++) {
                names[i] = csvs[i].getName();
                sizes[i] = csvs[i].length();
            }
            cachedCsvNames = names;
            cachedCsvSizes = sizes;
            toolStatusSeq++;
        } catch (Throwable t) {
            try { Ds1HwgRenderer.diag("TOOL_DISK_ERR csv=" + t.toString()); } catch (Throwable ignored) {}
        }
    }

    public void refreshToolDiskCaches(int pageId) {
        if (pageId == TOOL_FILE_MGR) {
            // Read-only SD scans first (<5ms) so CSV / DTC / Diag lists never wait behind mount/writable probes
            refreshCsvCacheOnly();
            try {
                java.io.File[] dtcs = logger.listSavedDtcFiles();
                String[] dtcNames = new String[dtcs.length];
                long[] dtcSizes = new long[dtcs.length];
                for (int i = 0; i < dtcs.length; i++) {
                    dtcNames[i] = dtcs[i].getName();
                    dtcSizes[i] = dtcs[i].length();
                }
                cachedDtcNames = dtcNames;
                cachedDtcSizes = dtcSizes;
            } catch (Throwable t) {
                try { Ds1HwgRenderer.diag("TOOL_DISK_ERR dtc=" + t.toString()); } catch (Throwable ignored) {}
            }
            try {
                java.io.File[] diags = logger.listSavedDiagFiles();
                String[] dNames = new String[diags.length];
                long[] dSizes = new long[diags.length];
                for (int i = 0; i < diags.length; i++) {
                    dNames[i] = diags[i].getName();
                    dSizes[i] = diags[i].length();
                }
                cachedDiagNames = dNames;
                cachedDiagSizes = dSizes;
            } catch (Throwable t) {
                try { Ds1HwgRenderer.diag("TOOL_DISK_ERR diag=" + t.toString()); } catch (Throwable ignored) {}
            }
        } else if (pageId == TOOL_DTC) {
            try {
                java.io.File[] dtcs = logger.listSavedDtcFiles();
                String[] dtcNames = new String[dtcs.length];
                long[] dtcSizes = new long[dtcs.length];
                for (int i = 0; i < dtcs.length; i++) {
                    dtcNames[i] = dtcs[i].getName();
                    dtcSizes[i] = dtcs[i].length();
                }
                cachedDtcNames = dtcNames;
                cachedDtcSizes = dtcSizes;
            } catch (Throwable t) {
                try { Ds1HwgRenderer.diag("TOOL_DISK_ERR dtc=" + t.toString()); } catch (Throwable ignored) {}
            }
            try {
                java.io.File[] diags = logger.listSavedDiagFiles();
                String[] dNames = new String[diags.length];
                long[] dSizes = new long[diags.length];
                for (int i = 0; i < diags.length; i++) {
                    dNames[i] = diags[i].getName();
                    dSizes[i] = diags[i].length();
                }
                cachedDiagNames = dNames;
                cachedDiagSizes = dSizes;
            } catch (Throwable t) {
                try { Ds1HwgRenderer.diag("TOOL_DISK_ERR diag=" + t.toString()); } catch (Throwable ignored) {}
            }
        }
        Ds1DynoTracker tr = ds1.getDynoTracker();
        java.io.File[] toolRoots = new java.io.File[0];
        try {
            toolRoots = logger.resolveAllReadableToolsRoots();
            tr.setReadableToolsRoots(toolRoots);
        } catch (Throwable t) {
            try { Ds1HwgRenderer.diag("TOOL_DISK_ERR toolRoots=" + t.toString()); } catch (Throwable ignored) {}
        }
        // Only probe writable tools root on File Manager (Save/Delete actions probe writable root explicitly)
        if (pageId == TOOL_FILE_MGR) {
            try {
                tr.setToolsStorageBaseDir(logger.getToolsDataRootDir());
            } catch (Throwable t) {
                try { Ds1HwgRenderer.diag("TOOL_DISK_ERR root=" + t.toString()); } catch (Throwable ignored) {}
            }
        }
        long toolScanStartMs = (pageId == TOOL_DYNO || pageId == TOOL_DRAG) ? System.currentTimeMillis() : 0L;
        if (pageId == TOOL_DYNO || pageId == TOOL_FILE_MGR) {
            try {
                Ds1DynoTracker.SavedDynoRun[] fresh = tr.listSavedDynoRuns();
                long nowMs = System.currentTimeMillis();
                synchronized (stateLock) {
                    Ds1DynoTracker.SavedDynoRun[] oldRuns = cachedSavedDynoRuns;
                    int oldN = (oldRuns != null) ? oldRuns.length : 0;
                    String savedName = (dynoSavedViewIdx >= 0 && dynoSavedViewIdx < oldN && oldRuns[dynoSavedViewIdx] != null)
                            ? oldRuns[dynoSavedViewIdx].fileName : null;
                    String cmpFirstName = (dynoCompareFirstIdx >= 0 && dynoCompareFirstIdx < oldN && oldRuns[dynoCompareFirstIdx] != null)
                            ? oldRuns[dynoCompareFirstIdx].fileName : null;
                    String cmpSecondName = (dynoCompareSecondIdx >= 0 && dynoCompareSecondIdx < oldN && oldRuns[dynoCompareSecondIdx] != null)
                            ? oldRuns[dynoCompareSecondIdx].fileName : null;
                    String pendingFirstName = (dynoComparePendingFirstIdx >= 0 && dynoComparePendingFirstIdx < oldN && oldRuns[dynoComparePendingFirstIdx] != null)
                            ? oldRuns[dynoComparePendingFirstIdx].fileName : null;

                    cachedSavedDynoRuns = fresh;
                    lastDynoCacheMs = nowMs;
                    int n = (fresh != null) ? fresh.length : 0;

                    if (dynoSavedViewIdx >= 0) {
                        dynoSavedViewIdx = (savedName != null)
                                ? findSavedDynoIndexByName(fresh, savedName)
                                : ((dynoSavedViewIdx < n) ? dynoSavedViewIdx : -1);
                    }
                    if (dynoCompareFirstIdx >= 0) {
                        dynoCompareFirstIdx = (cmpFirstName != null)
                                ? findSavedDynoIndexByName(fresh, cmpFirstName)
                                : ((dynoCompareFirstIdx < n) ? dynoCompareFirstIdx : -1);
                        if (dynoCompareSecondIdx >= 0) {
                            int mappedSec = (cmpSecondName != null)
                                    ? findSavedDynoIndexByName(fresh, cmpSecondName)
                                    : ((dynoCompareSecondIdx < n) ? dynoCompareSecondIdx : -1);
                            dynoCompareSecondIdx = (mappedSec >= 0) ? mappedSec : DYNO_CMP_NONE;
                        }
                        if (dynoCompareFirstIdx < 0 || dynoCompareSecondIdx == DYNO_CMP_NONE) {
                            dynoCompareFirstIdx = -1;
                            dynoCompareSecondIdx = DYNO_CMP_NONE;
                        }
                    } else {
                        dynoCompareSecondIdx = DYNO_CMP_NONE;
                    }
                    if (dynoComparePendingFirstIdx >= 0) {
                        dynoComparePendingFirstIdx = (pendingFirstName != null)
                                ? findSavedDynoIndexByName(fresh, pendingFirstName)
                                : ((dynoComparePendingFirstIdx < n) ? dynoComparePendingFirstIdx : -1);
                        if (dynoComparePendingFirstIdx < 0 && dynoPickerMode == DYNO_PICKER_CMP_STEP2) {
                            dynoPickerMode = (n > 0) ? DYNO_PICKER_CMP_STEP1 : DYNO_PICKER_CLOSED;
                            dynoPickerCursor = 0;
                        }
                    }
                    if (n == 0 && dynoPickerMode != DYNO_PICKER_CLOSED) {
                        dynoPickerMode = DYNO_PICKER_CLOSED;
                        dynoComparePendingFirstIdx = -1;
                        dynoPickerCursor = 0;
                    } else if (dynoPickerMode != DYNO_PICKER_CLOSED) {
                        int maxRows = (dynoPickerMode == DYNO_PICKER_CMP_STEP2) ? (1 + n) : n;
                        if (dynoPickerCursor >= maxRows) dynoPickerCursor = Math.max(0, maxRows - 1);
                        if (n != oldN) toolStatusSeq++;
                    }
                }
            } catch (Throwable t) {
                try { Ds1HwgRenderer.diag("TOOL_DISK_ERR dyno=" + t.toString()); } catch (Throwable ignored) {}
            }
        }
        if (pageId == TOOL_DRAG || pageId == TOOL_FILE_MGR) {
            try {
                cachedSavedDragSlips = tr.listSavedDragSlips();
                lastDragCacheMs = System.currentTimeMillis();
                if (dragRecallIdx >= cachedSavedDragSlips.length) dragRecallIdx = -1;
            } catch (Throwable t) {
                try { Ds1HwgRenderer.diag("TOOL_DISK_ERR drag=" + t.toString()); } catch (Throwable ignored) {}
            }
        }
        if (toolScanStartMs > 0L) {
            long dur = System.currentTimeMillis() - toolScanStartMs;
            if (dur >= 80L) {
                try { Ds1HwgRenderer.diag("TOOL_CACHE_SLOW page=" + pageId + " ms=" + dur); } catch (Throwable ignored) {}
            }
        }
        if (pageId == TOOL_FILE_MGR) {
            try {
                java.io.File[] rd = logger.resolveAllReadableLogDirs();
                StringBuffer db = new StringBuffer();
                for (int i = 0; rd != null && i < rd.length; i++) {
                    if (i > 0) db.append(',');
                    db.append(rd[i].getPath());
                }
                StringBuffer tb = new StringBuffer();
                for (int i = 0; toolRoots != null && i < toolRoots.length; i++) {
                    if (i > 0) tb.append(',');
                    tb.append(toolRoots[i].getPath());
                }
                Ds1HwgRenderer.diag("FILE_MGR_SCAN csv=" + cachedCsvNames.length
                        + " dyno=" + (cachedSavedDynoRuns != null ? cachedSavedDynoRuns.length : 0)
                        + " drag=" + (cachedSavedDragSlips != null ? cachedSavedDragSlips.length : 0)
                        + " dtc=" + cachedDtcNames.length
                        + " diag=" + cachedDiagNames.length
                        + " dirs=[" + db.toString() + "] roots=[" + tb.toString() + "]");
            } catch (Throwable ignored) {}
        }
        toolStatusSeq++;
    }

    public void openToolPage(int toolId) {
        if (toolId < 0 || toolId >= TOOL_COUNT) toolId = TOOL_HUB;
        int refreshPage = -1;
        synchronized (stateLock) {
            openToolPageLocked(toolId);
            if (activeToolPage == TOOL_DYNO || activeToolPage == TOOL_DRAG || activeToolPage == TOOL_FILE_MGR) {
                refreshPage = activeToolPage;
            }
            touchFocusHighlight();
        }
        if (refreshPage >= 0) {
            refreshToolDiskCaches(refreshPage);
        }
        renderer.markStaticDirty();
    }

    public void setExportMsg(String msg) {
        synchronized (msgLock) {
            lastExportMsg = (msg == null) ? "" : msg;
            lastExportMsgUntilMs = (lastExportMsg.length() > 0) ? (System.currentTimeMillis() + EXPORT_MSG_MS) : 0L;
        }
    }

    public String getLastExportMsg() {
        String m;
        long until;
        synchronized (msgLock) {
            m = lastExportMsg;
            until = lastExportMsgUntilMs;
        }
        if (m == null || m.length() == 0) return "";
        if (isLaunchSyncMsg(m) && ds1 != null && !ds1.isLaunchSyncingUi()) {
            synchronized (msgLock) {
                if (m.equals(lastExportMsg) && lastExportMsgUntilMs == until && !ds1.isLaunchSyncingUi()) {
                    lastExportMsg = "";
                    lastExportMsgUntilMs = 0L;
                    return "";
                }
                m = lastExportMsg;
                until = lastExportMsgUntilMs;
            }
            if (m == null || m.length() == 0) return "";
        }
        if (System.currentTimeMillis() >= until) return "";
        return m;
    }
    public int getSelectedRunIdx() { return selectedRunIdx; }
    public int getSettingsCat() { return settingsCat; }
    public int getSettingsRow() { return settingsRow; }
    public boolean isSettingsDrilledIn() { return settingsDrilledIn; }
    public boolean isEditingSetting() { return editingSetting; }
    public boolean isUnitsModalOpen() { return unitsModalOpen; }
    public int getUnitsModalRow() { return unitsModalRow; }
    public boolean isCustomizeGaugesModalOpen() { return customizeGaugesModalOpen; }
    public int getCustomizeGaugesRow() { return customizeGaugesRow; }
    public boolean isCustomizeGaugesEditing() { return customizeGaugesEditing; }
    public boolean isShiftModalOpen() { return shiftModalOpen; }
    public int getShiftModalRow() { return shiftModalRow; }
    public boolean isShiftModalEditing() { return shiftModalEditing; }
    public boolean isDragSettingsModalOpen() { return dragSettingsModalOpen; }
    public int getDragSettingsRow() { return dragSettingsRow; }
    public boolean isDragSettingsEditing() { return dragSettingsEditing; }
    public boolean isCalibrationModalOpen() { return calibrationModalOpen; }
    public int getEthanolModalStage() { return ethanolModalStage; }
    public boolean isEthanolModalOpen() { return ethanolModalStage > 0; }
    public int getEthanolDraftPct() { return ethanolDraftPct; }
    public int getEthanolCurrentPct() { return ethanolCurrentPct; }
    public int getEthanolConfirmBtn() { return ethanolConfirmBtn; }

    public int getGaugesEthanolFocusIdx() {
        return ds1.isManualEthanolAdjustable() ? 2 : -1;
    }

    public boolean isLaunchManualToggleEnabled() {
        return Ds1Config.LAUNCH_ACT_MANUAL.equals(Ds1Config.validLaunchActivationMode(config.launchActivationMode));
    }

    public boolean isLaunchGaugeSelectable() {
        return Ds1HwgRenderer.findCustomLaunchGaugeIndex(config) >= 0 && isLaunchManualToggleEnabled();
    }

    public int getGaugesLaunchFocusIdx() {
        if (!isLaunchGaugeSelectable()) return -1;
        return ds1.isManualEthanolAdjustable() ? 3 : 2;
    }

    public boolean isPostPullSummaryVisible(long nowMs) {
        if (!config.postPullReportEnabled) return false;
        if (activeTab != TAB_GAUGES && !(activeTab == TAB_TOOLS && activeToolPage == TOOL_DYNO)) return false;
        if (mapPopupOpen || mapPresetSlot >= 0 || spellerSlot >= 0 || unitsModalOpen
                || customizeGaugesModalOpen || shiftModalOpen || dragSettingsModalOpen || calibrationModalOpen
                || ethanolModalStage > 0
                || toolConfirmAction != 0) {
            return false;
        }
        Ds1DynoTracker tr = ds1.getDynoTracker();
        if (tr.isWotActive()) return false;
        if (!tr.copyLatestPullSummary(appPullScratch)) return false;
        if (appPullScratch.seq <= dismissedPullSummarySeq) return false;
        long age = nowMs - appPullScratch.completedAtMs;
        return age >= 0L && age < config.getPostPullDurationMs();
    }

    public void dismissActivePullSummary() {
        int latestSeq = ds1.getDynoTracker().getLatestPullSummarySeq();
        if (latestSeq > dismissedPullSummarySeq) {
            dismissedPullSummarySeq = latestSeq;
        }
    }

    public void touchFocusHighlight() {
        focusHighlightUntilMs = System.currentTimeMillis() + FOCUS_HIGHLIGHT_MS;
    }

    public void clearFocusHighlight() {
        focusHighlightUntilMs = 0L;
    }

    public boolean isFocusHighlightVisible() {
        if (mapPopupOpen || mapPresetSlot >= 0 || spellerSlot >= 0 || unitsModalOpen || customizeGaugesModalOpen
                || shiftModalOpen || dragSettingsModalOpen || calibrationModalOpen || ethanolModalStage > 0
                || toolConfirmAction != 0
                || activeTab == TAB_SETTINGS || activeTab == TAB_TOOLS || graphScrubActive || dynoScrubActive) return true;
        return System.currentTimeMillis() < focusHighlightUntilMs;
    }
    public int getMapPresetSlot() { return mapPresetSlot; }
    public int getMapPresetCursor() { return mapPresetCursor; }
    public int getSpellerSlot() { return spellerSlot; }
    public String getSpellerText() { return spellerBuf.toString(); }
    public int getSpellerCursor() { return spellerCursor; }
    public boolean isSpellerLowercase() { return spellerLowercase; }
    public String getActiveSpellerChars() { return spellerLowercase ? SPELLER_LOWER_CHARS : SPELLER_CHARS; }

    public void onOverlayOpened() {
        ensureInitialized();
        if (activeTab == TAB_GAUGES && !mapPopupOpen) {
            clearFocusHighlight();
        } else {
            touchFocusHighlight();
        }
        // Auto-connect when user opens Sport Gauges if not explicitly released for browser upload
        if (ds1.getState() == Ds1State.STATE_DISCONNECTED) {
            ds1.connect();
        }
        if (config.isGpsEnabled() && !gpsClient.isRunning()) {
            try { gpsClient.start(); } catch (Throwable ignored) {}
        }
        // Graph stays active only when streaming & not user-paused
        graphStarted = (!ds1.isUserPausedLog() && ds1.getState() == Ds1State.STATE_CONNECTED_STREAMING);
        if (dragDisarmedOnCloseNotice) {
            dragDisarmedOnCloseNotice = false;
            setExportMsg("Drag timer disarmed");
            if (activeTab == TAB_TOOLS && activeToolPage == TOOL_DRAG) {
                setToolStatusMsg("Drag timer disarmed");
            }
        }
    }

    public void onOverlayClosed() {
        synchronized (stateLock) {
            dynoPickerMode = DYNO_PICKER_CLOSED;
            dynoComparePendingFirstIdx = -1;
            dynoWeightModalOpen = false;
            dragPickerModalOpen = false;
        }
        if (dragBgArmed) {
            dragBgArmed = false;
            dragBgArmedTouchMs = 0L;
            dragDisarmedOnCloseNotice = true;
            syncOnDemandToolCapture();
        }
        gpsClient.setSignalMonitorEnabled(false);
        gpsClient.setSignalCapturePaused(false);
        if (pendingConfigSave) {
            pendingConfigSaveNotBeforeMs = 0L;
        }
    }

    public boolean handleRotate(int delta) {
        if (delta == 0) return false;
        // V6.85: Normal (wheelInvert=false) matches Audi MMI lists (CCW=down/+1, CW=up/-1); Reverse = CW down
        // Numeric edits, curve scrubbing, and horizontal/grid controls stay CW = increase/right (+delta)
        int navStep = config.wheelInvert ? delta : -delta;
        int valStep = delta;
        boolean needStatic = false;
        synchronized (stateLock) {
            boolean wasVisible = isFocusHighlightVisible();
            touchFocusHighlight();
            if (calibrationModalOpen) {
                return true;
            } else if (dynoWeightModalOpen) {
                if (Ds1Config.isMetricWeight(config)) {
                    int minKg = (int) Math.round(Ds1Config.MIN_DYNO_FULL_WEIGHT_LB * 0.45359237);
                    int maxKg = (int) Math.round(Ds1Config.MAX_DYNO_FULL_WEIGHT_LB * 0.45359237);
                    int curKg = (int) (Math.round((config.dynoFullWeightLb * 0.45359237) / 10.0) * 10L);
                    int nextKg = curKg + valStep * 10;
                    if (nextKg < minKg) nextKg = minKg;
                    if (nextKg > maxKg) nextKg = maxKg;
                    config.dynoFullWeightLb = Ds1Config.clampDynoWeightLbExact((int) Math.round(nextKg / 0.45359237));
                } else {
                    config.dynoFullWeightLb = Ds1Config.clampDynoFullWeightLb(config.dynoFullWeightLb + valStep * 25);
                }
                ds1.getDynoTracker().setFullTotalWeightLb(config.dynoFullWeightLb);
                requestConfigSave(true);
            } else if (dynoPickerMode != DYNO_PICKER_CLOSED) {
                int nSaved = (cachedSavedDynoRuns != null) ? cachedSavedDynoRuns.length : 0;
                int count = (dynoPickerMode == DYNO_PICKER_CMP_STEP2) ? (1 + nSaved) : nSaved;
                if (count <= 0) {
                    dynoPickerMode = DYNO_PICKER_CLOSED;
                    dynoComparePendingFirstIdx = -1;
                    dynoPickerCursor = 0;
                } else {
                    dynoPickerCursor = wrap(dynoPickerCursor + navStep, count);
                }
            } else if (dragPickerModalOpen) {
                int n = 1 + (cachedSavedDragSlips != null ? cachedSavedDragSlips.length : 0);
                dragPickerCursor = wrap(dragPickerCursor + navStep, Math.max(1, n));
            } else if (ethanolModalStage == 1) {
                ethanolDraftPct = clampStep(ethanolDraftPct + valStep, 1, 99);
            } else if (ethanolModalStage == 2) {
                ethanolConfirmBtn = wrap(ethanolConfirmBtn + valStep, 2);
                needStatic = true;
            } else if (shiftModalOpen) {
                if (shiftModalEditing && isShiftModalEditableRow(shiftModalRow)) {
                    adjustShiftModalNumeric(shiftModalRow, valStep, true);
                } else {
                    shiftModalRow = wrap(shiftModalRow + navStep, SHIFT_MODAL_ROW_COUNT);
                    needStatic = true;
                }
            } else if (dragSettingsModalOpen) {
                if (dragSettingsEditing && dragSettingsRow == 5) {
                    config.tireCircFactor = Ds1Config.clampTireFactor(config.tireCircFactor + valStep * 0.005);
                    requestConfigSave(true);
                } else {
                    dragSettingsRow = wrap(dragSettingsRow + navStep, 8);
                }
                needStatic = true;
            } else if (unitsModalOpen) {
                unitsModalRow = wrap(unitsModalRow + navStep, 7);
                needStatic = true;
            } else if (customizeGaugesModalOpen) {
                int slots = Ds1Config.validGaugeCount(config.gaugeCount);
                if (customizeGaugesEditing && customizeGaugesRow >= 0 && customizeGaugesRow < slots) {
                    String[] arr = config.getGaugeSlotsForCount(slots);
                    arr[customizeGaugesRow] = Ds1Config.stepGaugeMetric(arr[customizeGaugesRow], valStep);
                    requestConfigSave(true);
                    // Only the dynamic right-side metric label changes while cycling a slot; avoid full static redraw
                } else {
                    customizeGaugesRow = wrap(customizeGaugesRow + navStep, slots + 1);
                    needStatic = true;
                }
            } else if (spellerSlot >= 0) {
                int max = SPELLER_CHARS.length() + 4; // chars + abc/ABC + CLR + DEL + OK
                spellerCursor = wrap(spellerCursor + valStep, max);
                needStatic = true;
            } else if (mapPresetSlot >= 0) {
                mapPresetCursor = wrap(mapPresetCursor + valStep, MAP_PRESETS.length);
                needStatic = true;
            } else if (mapPopupOpen) {
                mapPopupCursor = wrap(mapPopupCursor + valStep, 8);
                needStatic = true;
            } else if (activeTab == TAB_SETTINGS && editingSetting) {
                adjustCurrentSetting(valStep, true);
                needStatic = true;
            } else if (activeTab == TAB_GRAPH && graphScrubActive && !graphStarted) {
                int visCount = Math.min(graphCount, GRAPH_WINDOW);
                if (visCount >= 2) {
                    int step = (visCount > 80) ? 4 : Math.max(1, visCount / 25);
                    int maxPan = Math.max(0, graphCount - visCount);
                    int nextPos = graphScrubPos + (valStep * step);
                    if (nextPos < 0) {
                        if (graphPanOffset < maxPan) {
                            int wantShift = Math.max(-nextPos, visCount / 3);
                            int actualShift = Math.min(maxPan - graphPanOffset, wantShift);
                            graphPanOffset += actualShift;
                            graphScrubPos = clampStep(nextPos + actualShift, 0, visCount - 1);
                        } else {
                            graphScrubPos = 0;
                        }
                    } else if (nextPos >= visCount) {
                        if (graphPanOffset > 0) {
                            int wantShift = Math.max(nextPos - (visCount - 1), visCount / 3);
                            int actualShift = Math.min(graphPanOffset, wantShift);
                            graphPanOffset -= actualShift;
                            graphScrubPos = clampStep(nextPos - actualShift, 0, visCount - 1);
                        } else {
                            graphScrubPos = visCount - 1;
                        }
                    } else {
                        graphScrubPos = nextPos;
                    }
                }
            } else if (activeTab == TAB_TOOLS && activeToolPage == TOOL_TUNE_MGR && ds1.getCalFlashStage() != Ds1State.CAL_IDLE) {
                calModalBtn = wrap(calModalBtn + valStep, 2);
                needStatic = true;
            } else if (activeTab == TAB_DYNO && activeToolPage != TOOL_HUB) {
                needStatic = handleToolRotateLocked(navStep, valStep);
            } else if (activeTab == TAB_DYNO) {
                toolsHubIdx = wrap(toolsHubIdx + navStep, TOOL_COUNT);
                focusIdx = toolsHubIdx;
                needStatic = true;
            } else if (!wasVisible) {
                // Waking timed-out focus highlight stays on previous spot instead of skipping ahead
                int count = focusCountForTab(activeTab);
                if (focusIdx >= count) focusIdx = 0;
            } else if (activeTab == TAB_GRAPH && graphChannelsExpanded) {
                graphChannelCursor = wrap(graphChannelCursor + navStep, GRAPH_CHANNEL_COUNT);
            } else {
                int count = focusCountForTab(activeTab);
                focusIdx = wrap(focusIdx + navStep, count);
                if (activeTab == TAB_SETTINGS && !settingsDrilledIn) {
                    if (focusIdx >= 0 && focusIdx < SETTINGS_CAT_COUNT) {
                        settingsCat = focusIdx;
                    }
                    needStatic = true;
                } else if (activeTab == TAB_SETTINGS) {
                    needStatic = true;
                }
            }
        }
        if (needStatic) renderer.markStaticDirty();
        return true;
    }

    public boolean selectTab(int targetTab) {
        if (targetTab < TAB_GAUGES || targetTab > TAB_SETTINGS) return false;
        int cfSt = ds1.getCalFlashStage();
        if (cfSt != Ds1State.CAL_IDLE && cfSt != Ds1State.CAL_DONE && cfSt != Ds1State.CAL_ERROR) {
            setToolStatusMsg("Calibration flash workflow active");
            renderer.markStaticDirty();
            return false;
        }
        synchronized (stateLock) {
            ethanolModalStage = 0;
            shiftModalOpen = false;
            shiftModalEditing = false;
            dragSettingsModalOpen = false;
            dragSettingsEditing = false;
            if (calibrationModalOpen) {
                calibrationModalOpen = false;
                calibrator.cancel();
                gpsClient.setTempListen(false);
            }
            unitsModalOpen = false;
            customizeGaugesModalOpen = false;
            customizeGaugesEditing = false;
            if (pendingConfigSave) requestConfigSave(false);
            mapPresetSlot = -1;
            spellerSlot = -1;
            mapPopupOpen = false;
            editingSetting = false;
            settingsDrilledIn = false;
            settingsRow = 0;
            graphChannelsExpanded = false;
            graphScrubActive = false;
            dynoScrubActive = false;
            dynoCursorIdx = -1;
            dynoPickerMode = DYNO_PICKER_CLOSED;
            dynoComparePendingFirstIdx = -1;
            dynoWeightModalOpen = false;
            dragPickerModalOpen = false;
            activeTab = targetTab;
            if (targetTab == TAB_TOOLS) {
                activeToolPage = TOOL_HUB;
                toolListMode = false;
                toolEditing = false;
                toolConfirmAction = 0;
                focusIdx = toolsHubIdx;
            } else {
                toolEditing = false;
                focusIdx = (targetTab == TAB_SETTINGS) ? settingsCat : 0;
            }
            syncOnDemandToolCapture();
            if (targetTab == TAB_GAUGES) {
                clearFocusHighlight();
            } else {
                touchFocusHighlight();
            }
        }
        renderer.markStaticDirty();
        return true;
    }

    private static final int DISK_ACT_NONE = 0;
    private static final int DISK_ACT_REFRESH = 1;
    private static final int DISK_ACT_SAVE_DYNO = 2;
    private static final int DISK_ACT_SAVE_DRAG = 3;
    private static final int DISK_ACT_DEL_ALL_CSV = 4;
    private static final int DISK_ACT_DEL_ONE = 5;
    private static final int DISK_ACT_OPEN_DYNO_SAVED = 6;
    private static final int DISK_ACT_CYCLE_DRAG_RECALL = 7;
    private static final int DISK_ACT_SAVE_DTC = 8;
    private static final int DISK_ACT_OPEN_DYNO_COMPARE = 9;

    private volatile int pendingDiskAction = DISK_ACT_NONE;
    private volatile int pendingDiskPage = -1;
    private volatile int pendingDiskSubTab = 0;
    private volatile String pendingDiskFileName = null;
    private volatile boolean pendingDiskRefreshToast = false;

    private final Object toolWorkerLock = new Object();
    private Thread toolWorkerThread = null;
    private boolean toolWorkerActive = false;
    private int queuedToolAction = DISK_ACT_NONE;
    private int queuedToolPage = -1;
    private int queuedToolSubTab = 0;
    private String queuedToolFile = null;
    private boolean queuedToolRefreshToast = false;
    private volatile boolean toolWorkerBusy = false;
    private volatile String toolWorkerBusyLabel = "";

    public boolean isToolWorkerBusy() { return toolWorkerBusy; }

    public boolean waitForToolWorkerIdleForTest(long timeoutMs) {
        long deadline = System.currentTimeMillis() + Math.max(50L, timeoutMs);
        synchronized (toolWorkerLock) {
            while (toolWorkerActive) {
                long rem = deadline - System.currentTimeMillis();
                if (rem <= 0L) return false;
                try { toolWorkerLock.wait(rem); } catch (InterruptedException ie) { return !toolWorkerActive; }
            }
            return true;
        }
    }

    private void enqueueExplicitToolAction(int diskAction, int diskPage, int diskSubTab, String diskFile, boolean refreshToast) {
        synchronized (toolWorkerLock) {
            boolean pendingExplicit = (queuedToolAction != DISK_ACT_NONE && queuedToolAction != DISK_ACT_REFRESH);
            if (diskAction != DISK_ACT_REFRESH && (toolWorkerBusy || pendingExplicit)) {
                String lbl = toolWorkerBusyLabel;
                setToolStatusMsg((lbl != null && lbl.length() > 0) ? ("Busy: " + lbl) : "Action already running...");
                return;
            }
            queuedToolAction = diskAction;
            queuedToolPage = diskPage;
            queuedToolSubTab = diskSubTab;
            queuedToolFile = diskFile;
            queuedToolRefreshToast = refreshToast;
            if (diskAction == DISK_ACT_DEL_ONE || diskAction == DISK_ACT_DEL_ALL_CSV) {
                toolWorkerBusyLabel = "Deleting";
                setToolStatusMsg("Deleting...");
            } else if (diskAction == DISK_ACT_SAVE_DYNO || diskAction == DISK_ACT_SAVE_DRAG || diskAction == DISK_ACT_SAVE_DTC) {
                toolWorkerBusyLabel = "Saving";
                setToolStatusMsg(diskAction == DISK_ACT_SAVE_DTC ? "Saving DTC report..." : "Saving...");
            } else {
                toolWorkerBusyLabel = "Loading";
            }
            toolWorkerActive = true;
            startToolWorkerLocked();
            toolWorkerLock.notifyAll();
        }
    }

    private void startToolWorkerLocked() {
        if (toolWorkerThread != null && toolWorkerThread.isAlive()) return;
        toolWorkerThread = new Thread(new Runnable() {
            public void run() {
                runToolWorkerLoop();
            }
        }, "a8d4-tool-worker");
        int prio = Thread.NORM_PRIORITY - 1;
        if (prio < Thread.MIN_PRIORITY) prio = Thread.MIN_PRIORITY;
        toolWorkerThread.setPriority(prio);
        toolWorkerThread.setDaemon(true);
        toolWorkerThread.start();
    }

    private void runToolWorkerLoop() {
        while (true) {
            int act = DISK_ACT_NONE;
            int pg = -1;
            int sub = 0;
            String fn = null;
            boolean rToast = false;

            synchronized (toolWorkerLock) {
                if (queuedToolAction != DISK_ACT_NONE) {
                    act = queuedToolAction;
                    pg = queuedToolPage;
                    sub = queuedToolSubTab;
                    fn = queuedToolFile;
                    rToast = queuedToolRefreshToast;
                    queuedToolAction = DISK_ACT_NONE;
                    queuedToolPage = -1;
                    queuedToolSubTab = 0;
                    queuedToolFile = null;
                    queuedToolRefreshToast = false;
                    toolWorkerBusy = (act != DISK_ACT_REFRESH);
                } else {
                    toolWorkerBusy = false;
                    toolWorkerBusyLabel = "";
                    toolWorkerActive = false;
                    toolWorkerThread = null;
                    toolWorkerLock.notifyAll();
                    return;
                }
            }

            try {
                if (act != DISK_ACT_NONE) {
                    executePendingToolDiskAction(act, pg, sub, fn, rToast);
                    renderer.markStaticDirty();
                }
            } catch (Throwable workErr) {
                try { Ds1HwgRenderer.diag("TOOL_WORK_ERR " + workErr.toString()); } catch (Throwable ignored) {}
            } finally {
                synchronized (toolWorkerLock) {
                    toolWorkerBusy = false;
                    if (act != DISK_ACT_NONE) toolWorkerBusyLabel = "";
                }
            }
        }
    }

    public boolean handleEnter() {
        boolean dirty = false;
        boolean handled = false;
        int diskAction = DISK_ACT_NONE;
        int diskPage = -1;
        int diskSubTab = 0;
        String diskFile = null;
        boolean diskRefreshToast = false;
        synchronized (stateLock) {
            pendingDiskAction = DISK_ACT_NONE;
            pendingDiskPage = -1;
            pendingDiskSubTab = 0;
            pendingDiskFileName = null;
            pendingDiskRefreshToast = false;
            touchFocusHighlight();
            if (ethanolModalStage == 1) {
                ethanolConfirmBtn = 0;
                ethanolModalStage = 2;
                dirty = true;
                handled = true;
            } else if (ethanolModalStage == 2) {
                if (ethanolConfirmBtn == 0) {
                    ethanolModalStage = 1;
                } else {
                    String err = ds1.requestManualEthanolSet(ethanolDraftPct);
                    ethanolModalStage = 0;
                    if (activeTab == TAB_GAUGES) clearFocusHighlight();
                    if (err == null) {
                        setExportMsg("Writing E" + ethanolDraftPct + "% to ECU...");
                    } else {
                        setExportMsg(err);
                    }
                }
                dirty = true;
                handled = true;
            } else if (shiftModalOpen) {
                adjustShiftModalRow(shiftModalRow);
                dirty = true;
                handled = true;
            } else if (calibrationModalOpen) {
                int cst = calibrator.getState();
                if (cst == WheelSpeedCalibrator.STATE_FAILED) {
                    calibrator.start(System.currentTimeMillis(), config);
                } else if (cst == WheelSpeedCalibrator.STATE_COMPLETE) {
                    calibrationModalOpen = false;
                    calibrator.cancel();
                    gpsClient.setTempListen(false);
                }
                dirty = true;
                handled = true;
            } else if (dynoWeightModalOpen) {
                dynoWeightModalOpen = false;
                ds1.getDynoTracker().setFullTotalWeightLb(config.dynoFullWeightLb);
                requestConfigSave(false);
                toolStatusSeq++;
                setToolStatusMsg(Ds1Config.isMetricWeight(config)
                        ? ("Full weight: " + Math.round(config.dynoFullWeightLb * 0.45359237) + " kg")
                        : ("Full weight: " + config.dynoFullWeightLb + " lb"));
                dirty = true;
                handled = true;
            } else if (dynoPickerMode != DYNO_PICKER_CLOSED) {
                Ds1DynoTracker.SavedDynoRun[] sRuns = cachedSavedDynoRuns;
                int nSaved = (sRuns != null) ? sRuns.length : 0;
                int cur = dynoPickerCursor;
                if (nSaved <= 0) {
                    dynoPickerMode = DYNO_PICKER_CLOSED;
                    dynoComparePendingFirstIdx = -1;
                    setToolStatusMsg("No saved dyno runs on SD");
                } else if (dynoPickerMode == DYNO_PICKER_SAVED) {
                    int idx = (cur >= 0 && cur < nSaved) ? cur : 0;
                    dynoSavedViewIdx = idx;
                    dynoCompareFirstIdx = -1;
                    dynoCompareSecondIdx = DYNO_CMP_NONE;
                    dynoComparePendingFirstIdx = -1;
                    lastSeenDynoRunId = ds1.getDynoTracker().getLatestRunId();
                    String fn = (sRuns[idx] != null && sRuns[idx].fileName != null && sRuns[idx].fileName.length() > 0)
                            ? sRuns[idx].fileName : ("Run #" + (idx + 1));
                    setToolStatusMsg("Loaded: " + fn);
                    dynoScrubActive = false;
                    dynoCursorIdx = -1;
                    dynoPickerMode = DYNO_PICKER_CLOSED;
                } else if (dynoPickerMode == DYNO_PICKER_CMP_STEP1) {
                    int first = (cur >= 0 && cur < nSaved) ? cur : 0;
                    dynoComparePendingFirstIdx = first;
                    dynoPickerMode = DYNO_PICKER_CMP_STEP2;
                    dynoPickerCursor = 0;
                } else if (dynoPickerMode == DYNO_PICKER_CMP_STEP2) {
                    int first = dynoComparePendingFirstIdx;
                    if (first < 0 || first >= nSaved) first = 0;
                    if (cur <= 0) {
                        dynoSavedViewIdx = -1;
                        dynoCompareFirstIdx = first;
                        dynoCompareSecondIdx = DYNO_CMP_CURRENT;
                        setToolStatusMsg("Compare #" + (first + 1) + " vs Live");
                    } else {
                        int sec = cur - 1;
                        if (sec >= nSaved) sec = nSaved - 1;
                        dynoSavedViewIdx = -1;
                        dynoCompareFirstIdx = first;
                        dynoCompareSecondIdx = sec;
                        setToolStatusMsg("Compare #" + (first + 1) + " vs #" + (sec + 1));
                    }
                    dynoComparePendingFirstIdx = -1;
                    dynoScrubActive = false;
                    dynoCursorIdx = -1;
                    dynoPickerMode = DYNO_PICKER_CLOSED;
                }
                dirty = true;
                handled = true;
            } else if (dragPickerModalOpen) {
                Ds1DynoTracker.SavedDragSlip[] slips = cachedSavedDragSlips;
                int maxIdx = (slips != null) ? slips.length : 0;
                int cur = dragPickerCursor;
                if (cur <= 0 || cur > maxIdx) {
                    dragRecallIdx = -1;
                    setToolStatusMsg("Viewing Live Session");
                } else {
                    dragRecallIdx = cur - 1;
                    String fn = (slips[dragRecallIdx] != null && slips[dragRecallIdx].fileName != null)
                            ? slips[dragRecallIdx].fileName : ("Slip #" + (dragRecallIdx + 1));
                    setToolStatusMsg("Viewing: " + fn);
                }
                dragPickerModalOpen = false;
                dirty = true;
                handled = true;
            } else if (dragSettingsModalOpen) {
                activateDragSettingRow(dragSettingsRow);
                dirty = true;
                handled = true;
            } else if (unitsModalOpen) {
                adjustUnitModalRow(unitsModalRow);
                dirty = true;
                handled = true;
            } else if (customizeGaugesModalOpen) {
                int slots = Ds1Config.validGaugeCount(config.gaugeCount);
                if (customizeGaugesRow == slots) {
                    config.resetDefaultGaugeSlots(slots);
                    requestConfigSave(false);
                    customizeGaugesEditing = false;
                    setExportMsg("Reset " + slots + "-gauge defaults");
                } else if (customizeGaugesRow >= 0 && customizeGaugesRow < slots) {
                    customizeGaugesEditing = !customizeGaugesEditing;
                    if (!customizeGaugesEditing && pendingConfigSave) {
                        requestConfigSave(false);
                    }
                }
                dirty = true;
                handled = true;
            } else if (spellerSlot >= 0) {
                String activeChars = spellerLowercase ? SPELLER_LOWER_CHARS : SPELLER_CHARS;
                int charLen = activeChars.length();
                if (spellerCursor < charLen) {
                    if (spellerBuf.length() < 12) {
                        spellerBuf.append(activeChars.charAt(spellerCursor));
                    }
                } else if (spellerCursor == charLen) {
                    spellerLowercase = !spellerLowercase;
                } else if (spellerCursor == charLen + 1) {
                    spellerBuf.setLength(0);
                } else if (spellerCursor == charLen + 2) {
                    if (spellerBuf.length() > 0) spellerBuf.setLength(spellerBuf.length() - 1);
                } else {
                    String lbl = spellerBuf.toString().trim();
                    config.mapLabels[spellerSlot] = lbl;
                    requestConfigSave(false);
                    spellerSlot = -1;
                    mapPresetSlot = -1;
                }
                dirty = true;
                handled = true;
            } else if (mapPresetSlot >= 0) {
                int customIdx = MAP_PRESETS.length - 1;
                if (mapPresetCursor == customIdx) {
                    spellerSlot = mapPresetSlot;
                    mapPresetSlot = -1;
                    spellerBuf.setLength(0);
                    String curLbl = (config.mapLabels[spellerSlot] != null) ? config.mapLabels[spellerSlot].trim() : "";
                    spellerBuf.append(curLbl);
                    spellerLowercase = false;
                    spellerCursor = 0;
                } else if (mapPresetCursor == 0) {
                    config.mapLabels[mapPresetSlot] = "";
                    requestConfigSave(false);
                    mapPresetSlot = -1;
                } else if (mapPresetCursor > 0 && mapPresetCursor < customIdx) {
                    config.mapLabels[mapPresetSlot] = MAP_PRESETS[mapPresetCursor];
                    requestConfigSave(false);
                    mapPresetSlot = -1;
                }
                dirty = true;
                handled = true;
            } else if (mapPopupOpen) {
                ds1.requestMapSwitch(mapPopupCursor);
                mapPopupOpen = false;
                if (activeTab == TAB_GAUGES) clearFocusHighlight();
                dirty = true;
                handled = true;
            } else if (isPostPullSummaryVisible(System.currentTimeMillis())) {
                dismissActivePullSummary();
                dirty = true;
                handled = true;
            } else if (activeTab == TAB_GAUGES) {
                if (focusIdx == 0) {
                    Ds1Protocol.TelemetryFrame f = ds1.snapshot();
                    mapPopupCursor = (f.mapSlot >= 0 && f.mapSlot <= 7) ? f.mapSlot : 0;
                    mapPopupOpen = true;
                } else if (focusIdx == 1) {
                    ds1.getDynoTracker().resetPeaks();
                } else if (focusIdx == getGaugesEthanolFocusIdx() && ds1.isManualEthanolAdjustable()) {
                    Ds1Protocol.TelemetryFrame f = ds1.snapshot();
                    int cur = (!Double.isNaN(f.ethanolPct)) ? (int) Math.round(f.ethanolPct) : -1;
                    ethanolCurrentPct = cur;
                    ethanolDraftPct = (cur >= 1 && cur <= 99) ? cur : 10;
                    ethanolConfirmBtn = 0;
                    ethanolModalStage = 1;
                } else if (focusIdx == getGaugesLaunchFocusIdx() && isLaunchGaugeSelectable()) {
                    if (ds1.isLaunchBusy() || (ds1.isLaunchAwaitingDs2Resume() && !ds1.isLaunchDs2ResumeStuck(System.currentTimeMillis()))) {
                        setExportMsg(MSG_LAUNCH_SYNC_BUSY);
                    } else if (ds1.isLaunchSynced(config.launchUnlockNm, config.launchBoostNm) && !ds1.isLaunchManualRevertPending()) {
                        String err = ds1.requestLaunchRevertFlash();
                        setExportMsg(err == null ? "Disabling Launch Control..." : err);
                    } else {
                        String err = ds1.requestLaunchBoostApply(config.launchUnlockNm, config.launchBoostNm);
                        setExportMsg(err == null ? (ds1.isLaunchBusy() ? MSG_ENABLING_LAUNCH : "Launch Control Ready") : err);
                    }
                    clearFocusHighlight();
                }
                dirty = true;
                handled = true;
            } else if (activeTab == TAB_GRAPH) {
                if (graphChannelsExpanded) {
                    if (graphChannelCursor >= 0 && graphChannelCursor < GRAPH_CHANNEL_COUNT) {
                        graphEnabled[graphChannelCursor] = !graphEnabled[graphChannelCursor];
                    }
                    dirty = true;
                } else if (graphScrubActive) {
                    handled = true;
                } else if (!graphStarted && focusIdx == 4) {
                    if (graphCount >= 2) {
                        int visCount = Math.min(graphCount, GRAPH_WINDOW);
                        graphScrubActive = true;
                        graphScrubPos = visCount / 2;
                    } else {
                        setExportMsg("No graph samples to inspect");
                    }
                    handled = true;
                } else if (focusIdx == 0) {
                    graphChannelsExpanded = true;
                    if (graphChannelCursor < 0 || graphChannelCursor >= GRAPH_CHANNEL_COUNT) {
                        graphChannelCursor = 0;
                    }
                } else if (focusIdx == 1) {
                    if (!graphStarted && ds1.getState() != Ds1State.STATE_CONNECTED_STREAMING) {
                        if (ds1.isShutoffSilenceActive()
                                && ds1.getState() != Ds1State.STATE_PAUSED_RELEASED
                                && config != null && config.autoConnect) {
                            ds1.exitShutoffSilence("GRAPH_START", false);
                        }
                        ds1.setUserPausedLog(false);
                        setExportMsg("Waiting for DS1 connection");
                    } else {
                        graphStarted = !graphStarted;
                        if (graphStarted) {
                            graphPanOffset = 0;
                            graphScrubActive = false;
                            graphScrubPos = 0;
                            if (focusIdx >= 4) focusIdx = 1;
                        }
                        ds1.setUserPausedLog(!graphStarted);
                        if (graphStarted && ds1.getState() == Ds1State.STATE_CONNECTED_STREAMING) {
                            logger.ensureRecording(ds1.getChannels(), ds1.getCachedCsvStatusLine());
                        } else if (!graphStarted) {
                            logger.setPaused(true);
                        }
                    }
                    dirty = true;
                } else if (focusIdx == 2) {
                    graphHead = 0;
                    graphCount = 0;
                    graphPanOffset = 0;
                    graphScrubActive = false;
                    graphScrubPos = 0;
                    graphSeq++;
                    logger.resetSession(graphStarted && ds1.getState() == Ds1State.STATE_CONNECTED_STREAMING);
                    setExportMsg("Trace reset");
                    dirty = true;
                } else if (focusIdx == 3) {
                    if (logger.getRows() > 0L || logger.hasSavedCsv()) {
                        launchAsyncCsvExport(false);
                    } else if (!graphStarted || ds1.isUserPausedLog()) {
                        setExportMsg("Paused - Press Start to record CSV");
                    } else if (ds1.getState() == Ds1State.STATE_CONNECTED_STREAMING) {
                        if (logger.ensureRecording(ds1.getChannels(), ds1.getCachedCsvStatusLine())) {
                            setExportMsg("Recording staged (" + logger.getRows() + " rows)");
                        } else {
                            String err = logger.getLastError();
                            setExportMsg((err != null && err.length() > 0) ? err : "No writable SD folder");
                        }
                    } else {
                        String err = logger.getLastError();
                        setExportMsg((err != null && err.length() > 0) ? err : "Connect DS1 to record CSV");
                    }
                }
                handled = true;
            } else if (activeTab == TAB_TOOLS) {
                if (activeToolPage == TOOL_HUB) {
                    openToolPageLocked(toolsHubIdx);
                    if (activeToolPage == TOOL_DYNO || activeToolPage == TOOL_DRAG || activeToolPage == TOOL_FILE_MGR) {
                        pendingDiskAction = DISK_ACT_REFRESH;
                        pendingDiskPage = activeToolPage;
                    }
                    dirty = true;
                } else {
                    dirty = handleToolEnterLocked();
                }
                handled = true;
            } else if (activeTab == TAB_SETTINGS) {
                if (!settingsDrilledIn) {
                    if (focusIdx < SETTINGS_CAT_COUNT) {
                        settingsCat = focusIdx;
                        settingsDrilledIn = true;
                        settingsRow = 0;
                        focusIdx = 0;
                        editingSetting = false;
                    }
                } else {
                    int rCount = settingsRowCount(settingsCat);
                    if (focusIdx >= 0 && focusIdx < rCount) {
                        settingsRow = focusIdx;
                        activateSettingRow(focusIdx);
                    }
                }
                dirty = true;
                handled = true;
            }
            diskAction = pendingDiskAction;
            diskPage = pendingDiskPage;
            diskSubTab = pendingDiskSubTab;
            diskFile = pendingDiskFileName;
            diskRefreshToast = pendingDiskRefreshToast;
            pendingDiskAction = DISK_ACT_NONE;
        }
        if (diskAction != DISK_ACT_NONE) {
            enqueueExplicitToolAction(diskAction, diskPage, diskSubTab, diskFile, diskRefreshToast);
            dirty = true;
        }
        if (dirty) renderer.markStaticDirty();
        return handled;
    }

    private void executePendingToolDiskAction(int diskAction, int diskPage, int diskSubTab, String diskFile, boolean refreshToast) {
        if (diskAction == DISK_ACT_REFRESH) {
            if (diskPage == TOOL_FILE_MGR || refreshToast) {
                logger.invalidateToolsRootsCache();
            }
            refreshToolDiskCaches(diskPage);
            if (refreshToast) {
                int cnt;
                synchronized (stateLock) { cnt = activeToolListCountLocked(); }
                setToolStatusMsg("Refreshed (" + cnt + " files)");
            }
        } else if (diskAction == DISK_ACT_SAVE_DYNO) {
            Ds1DynoTracker tr = ds1.getDynoTracker();
            java.io.File sdRoot = logger.getToolsDataRootDir();
            if (sdRoot == null) {
                tr.setToolsStorageBaseDir(null);
                String lErr = logger.getLastError();
                setToolStatusMsg((lErr != null && lErr.toLowerCase().indexOf("full") >= 0) ? lErr : "Insert writable SD card");
                return;
            }
            ds1.copyLatestTelemetryInto(uiActionFrameScratch);
            tr.setToolsStorageBaseDir(sdRoot);
            String tune = ds1.getVerEcuTxt();
            if (tune == null || tune.length() == 0) tune = "Active Tune";
            String saved = tr.saveCurrentDynoRun(tune, uiActionFrameScratch.mapSlot, uiActionFrameScratch.densityAltFt, uiActionFrameScratch.outsideAirTempF);
            logger.invalidateToolsRootsCache();
            lastDynoCacheMs = 0L;
            refreshToolDiskCaches(TOOL_DYNO);
            if (saved != null) {
                setToolStatusMsg("Saved " + saved);
            } else {
                String err = tr.getLastSaveError();
                setToolStatusMsg((err != null && err.length() > 0) ? err : "No dyno pull to save");
            }
        } else if (diskAction == DISK_ACT_OPEN_DYNO_SAVED || diskAction == DISK_ACT_OPEN_DYNO_COMPARE) {
            long ageMs = System.currentTimeMillis() - lastDynoCacheMs;
            if (cachedSavedDynoRuns == null || cachedSavedDynoRuns.length == 0 || lastDynoCacheMs == 0L || ageMs < 0L || ageMs > 30000L) {
                refreshToolDiskCaches(TOOL_DYNO);
            }
            synchronized (stateLock) {
                int n = cachedSavedDynoRuns != null ? cachedSavedDynoRuns.length : 0;
                if (n <= 0) {
                    dynoPickerMode = DYNO_PICKER_CLOSED;
                    dynoComparePendingFirstIdx = -1;
                    setToolStatusMsg("No saved dyno runs on SD");
                } else if (diskAction == DISK_ACT_OPEN_DYNO_SAVED) {
                    dynoPickerCursor = (dynoSavedViewIdx >= 0 && dynoSavedViewIdx < n) ? dynoSavedViewIdx : 0;
                    dynoPickerMode = DYNO_PICKER_SAVED;
                } else {
                    dynoPickerCursor = (dynoCompareFirstIdx >= 0 && dynoCompareFirstIdx < n) ? dynoCompareFirstIdx : 0;
                    dynoComparePendingFirstIdx = -1;
                    dynoPickerMode = DYNO_PICKER_CMP_STEP1;
                }
            }
        } else if (diskAction == DISK_ACT_SAVE_DRAG) {
            Ds1DynoTracker tr = ds1.getDynoTracker();
            java.io.File sdRoot = logger.getToolsDataRootDir();
            if (sdRoot == null) {
                tr.setToolsStorageBaseDir(null);
                String lErr = logger.getLastError();
                setToolStatusMsg((lErr != null && lErr.toLowerCase().indexOf("full") >= 0) ? lErr : "Insert writable SD card");
                return;
            }
            ds1.copyLatestTelemetryInto(uiActionFrameScratch);
            tr.setToolsStorageBaseDir(sdRoot);
            String tune = ds1.getVerEcuTxt();
            if (tune == null || tune.length() == 0) tune = "Active Tune";
            String saved = tr.saveCurrentDragSlip(tune, uiActionFrameScratch.mapSlot, uiActionFrameScratch.densityAltFt, tr.isUsingGpsNow(System.currentTimeMillis()));
            logger.invalidateToolsRootsCache();
            lastDragCacheMs = 0L;
            refreshToolDiskCaches(TOOL_DRAG);
            if (saved != null) {
                setToolStatusMsg("Saved " + saved);
            } else {
                String err = tr.getLastSaveError();
                setToolStatusMsg((err != null && err.length() > 0) ? err : "No drag slip to save");
            }
        } else if (diskAction == DISK_ACT_CYCLE_DRAG_RECALL) {
            long ageMs = System.currentTimeMillis() - lastDragCacheMs;
            if (cachedSavedDragSlips == null || cachedSavedDragSlips.length == 0 || lastDragCacheMs == 0L || ageMs < 0L || ageMs > 30000L) {
                refreshToolDiskCaches(TOOL_DRAG);
            }
            synchronized (stateLock) {
                int n = cachedSavedDragSlips != null ? cachedSavedDragSlips.length : 0;
                if (n <= 0) {
                    dragRecallIdx = -1;
                    dragPickerModalOpen = false;
                    setToolStatusMsg("No saved drag slips on SD");
                } else {
                    dragPickerCursor = (dragRecallIdx >= 0 && dragRecallIdx < n) ? (dragRecallIdx + 1) : 1;
                    dragPickerModalOpen = true;
                }
            }
        } else if (diskAction == DISK_ACT_DEL_ALL_CSV) {
            int n;
            String msg;
            if (diskSubTab == 1) {
                ds1.getDynoTracker().setReadableToolsRoots(logger.resolveAllReadableToolsRoots());
                ds1.getDynoTracker().setToolsStorageBaseDir(logger.getToolsDataRootDir());
                n = ds1.getDynoTracker().deleteAllSavedDynoRuns();
                msg = "Deleted " + n + " dyno runs";
            } else if (diskSubTab == 2) {
                ds1.getDynoTracker().setReadableToolsRoots(logger.resolveAllReadableToolsRoots());
                ds1.getDynoTracker().setToolsStorageBaseDir(logger.getToolsDataRootDir());
                n = ds1.getDynoTracker().deleteAllSavedDragSlips();
                msg = "Deleted " + n + " drag slips";
            } else if (diskSubTab == 3) {
                n = logger.deleteAllSavedDtcFiles();
                msg = "Deleted " + n + " DTC reports";
            } else if (diskSubTab == 4) {
                String activeSkip = diagLog.isRunning() ? diagLog.getActiveFileName() : null;
                n = logger.deleteAllSavedDiagFiles(activeSkip);
                msg = "Deleted " + n + " diag logs" + (activeSkip != null ? " (active kept)" : "");
            } else {
                n = logger.deleteAllSavedCsvFiles();
                msg = "Deleted " + n + " CSV logs";
            }
            logger.invalidateToolsRootsCache();
            if (diskSubTab == 1) lastDynoCacheMs = 0L;
            else if (diskSubTab == 2) lastDragCacheMs = 0L;
            refreshToolDiskCaches(TOOL_FILE_MGR);
            synchronized (stateLock) {
                toolListIdx = 0;
                toolListScroll = 0;
            }
            setToolStatusMsg(msg);
        } else if (diskAction == DISK_ACT_DEL_ONE) {
            boolean ok = false;
            if (diskFile != null) {
                if (diskSubTab == 0) {
                    ok = logger.deleteSavedCsvFile(diskFile);
                } else if (diskSubTab == 1) {
                    ds1.getDynoTracker().setReadableToolsRoots(logger.resolveAllReadableToolsRoots());
                    ds1.getDynoTracker().setToolsStorageBaseDir(logger.getToolsDataRootDir());
                    ok = ds1.getDynoTracker().deleteSavedDynoRun(diskFile);
                } else if (diskSubTab == 2) {
                    ds1.getDynoTracker().setReadableToolsRoots(logger.resolveAllReadableToolsRoots());
                    ds1.getDynoTracker().setToolsStorageBaseDir(logger.getToolsDataRootDir());
                    ok = ds1.getDynoTracker().deleteSavedDragSlip(diskFile);
                } else if (diskSubTab == 3) {
                    ok = logger.deleteSavedDtcFile(diskFile);
                } else if (diskSubTab == 4) {
                    if (diagLog.isRunning() && diskFile.equals(diagLog.getActiveFileName())) {
                        setToolStatusMsg("Stop Self-Diag before deleting active file");
                        refreshToolDiskCaches(TOOL_FILE_MGR);
                        return;
                    }
                    ok = logger.deleteSavedDiagFile(diskFile);
                }
                setToolStatusMsg(ok ? "Deleted file" : "Delete failed");
            }
            logger.invalidateToolsRootsCache();
            if (diskSubTab == 1) lastDynoCacheMs = 0L;
            else if (diskSubTab == 2) lastDragCacheMs = 0L;
            refreshToolDiskCaches(TOOL_FILE_MGR);
            synchronized (stateLock) {
                int nList = activeToolListCountLocked();
                if (toolListIdx >= nList) toolListIdx = Math.max(0, nList - 1);
                if (toolListScroll > toolListIdx) toolListScroll = toolListIdx;
            }
        } else if (diskAction == DISK_ACT_SAVE_DTC) {
            String saved = logger.saveDtcReport(ds1.getVerVin(), ds1.getVerEcuTxt(), ds1.getLastDtcLines());
            if (saved != null) {
                refreshToolDiskCaches(TOOL_DTC);
            }
            if (!ds1.isEcuOpBusy()) {
                if (saved != null) {
                    setToolStatusMsg("Saved " + saved);
                } else {
                    String err = logger.getLastError();
                    setToolStatusMsg((err != null && err.length() > 0) ? err : "DTC report save failed");
                }
            }
        }
    }

    /**
     * Handles BACK / Exit step by step:
     * Speller -> Setting Edit -> Drilled Settings Category -> Main Settings -> Other Tab -> Gauges -> Exit Overlay.
     * @return true if consumed inside overlay, false if overlay itself should close.
     */
    public boolean handleBack() {
        boolean handled = false;
        synchronized (stateLock) {
            touchFocusHighlight();
            if (ethanolModalStage == 2) {
                ethanolModalStage = 1;
                handled = true;
            } else if (ethanolModalStage == 1) {
                ethanolModalStage = 0;
                if (activeTab == TAB_GAUGES) clearFocusHighlight();
                handled = true;
            } else if (shiftModalOpen) {
                if (shiftModalEditing) {
                    shiftModalEditing = false;
                    if (pendingConfigSave) requestConfigSave(false);
                } else {
                    shiftModalOpen = false;
                    if (pendingConfigSave) requestConfigSave(false);
                }
                handled = true;
            } else if (calibrationModalOpen) {
                calibrationModalOpen = false;
                calibrator.cancel();
                gpsClient.setTempListen(false);
                handled = true;
            } else if (dynoWeightModalOpen) {
                dynoWeightModalOpen = false;
                ds1.getDynoTracker().setFullTotalWeightLb(config.dynoFullWeightLb);
                if (pendingConfigSave) requestConfigSave(false);
                handled = true;
            } else if (dynoPickerMode != DYNO_PICKER_CLOSED) {
                if (dynoPickerMode == DYNO_PICKER_CMP_STEP2) {
                    int nSaved = (cachedSavedDynoRuns != null) ? cachedSavedDynoRuns.length : 0;
                    dynoPickerMode = (nSaved > 0) ? DYNO_PICKER_CMP_STEP1 : DYNO_PICKER_CLOSED;
                    if (nSaved > 0) {
                        dynoPickerCursor = (dynoComparePendingFirstIdx >= 0 && dynoComparePendingFirstIdx < nSaved)
                                ? dynoComparePendingFirstIdx : 0;
                    } else {
                        dynoPickerCursor = 0;
                    }
                    dynoComparePendingFirstIdx = -1;
                } else {
                    dynoPickerMode = DYNO_PICKER_CLOSED;
                    dynoComparePendingFirstIdx = -1;
                }
                handled = true;
            } else if (dragPickerModalOpen) {
                dragPickerModalOpen = false;
                handled = true;
            } else if (dragSettingsModalOpen) {
                if (dragSettingsEditing) {
                    dragSettingsEditing = false;
                    if (pendingConfigSave) requestConfigSave(false);
                } else {
                    dragSettingsModalOpen = false;
                    if (pendingConfigSave) requestConfigSave(false);
                }
                handled = true;
            } else if (unitsModalOpen) {
                unitsModalOpen = false;
                if (pendingConfigSave) requestConfigSave(false);
                handled = true;
            } else if (customizeGaugesModalOpen) {
                if (customizeGaugesEditing) {
                    customizeGaugesEditing = false;
                    if (pendingConfigSave) requestConfigSave(false);
                } else {
                    customizeGaugesModalOpen = false;
                    if (pendingConfigSave) requestConfigSave(false);
                }
                handled = true;
            } else if (spellerSlot >= 0) {
                mapPresetSlot = spellerSlot;
                mapPresetCursor = MAP_PRESETS.length - 1;
                spellerSlot = -1;
                handled = true;
            } else if (mapPresetSlot >= 0) {
                mapPresetSlot = -1;
                handled = true;
            } else if (mapPopupOpen) {
                mapPopupOpen = false;
                if (activeTab == TAB_GAUGES) clearFocusHighlight();
                handled = true;
            } else if (activeTab == TAB_SETTINGS && editingSetting) {
                editingSetting = false;
                if (pendingConfigSave) requestConfigSave(false);
                handled = true;
            } else if (activeTab == TAB_SETTINGS && settingsDrilledIn) {
                settingsDrilledIn = false;
                focusIdx = settingsCat;
                handled = true;
            } else if (activeTab == TAB_GRAPH && graphScrubActive) {
                graphScrubActive = false;
                focusIdx = 4;
                handled = true;
            } else if (activeTab == TAB_GRAPH && graphChannelsExpanded) {
                graphChannelsExpanded = false;
                focusIdx = 0;
                handled = true;
            } else if (activeTab == TAB_TOOLS && activeToolPage == TOOL_TUNE_MGR && ds1.getCalFlashStage() != Ds1State.CAL_IDLE) {
                int st = ds1.getCalFlashStage();
                if (st == Ds1State.CAL_PROMPT_CONFIRM || st == Ds1State.CAL_PROMPT_FAULTS) {
                    ds1.respondCalFlashPrompt(false);
                    calModalBtn = 0;
                } else if (st == Ds1State.CAL_DONE || st == Ds1State.CAL_ERROR) {
                    ds1.finishCalFlashAndResume();
                    calModalBtn = 0;
                } else {
                    setToolStatusMsg("Follow prompt - do not exit during flash");
                }
                handled = true;
            } else if (activeTab == TAB_TOOLS && toolConfirmAction != 0) {
                toolConfirmAction = 0;
                toolConfirmCursor = 0;
                handled = true;
            } else if (activeTab == TAB_TOOLS && toolListMode) {
                toolListMode = false;
                handled = true;
            } else if (activeTab == TAB_TOOLS && (activeToolPage == TOOL_MAP_FAILOVER || activeToolPage == TOOL_DYNO || activeToolPage == TOOL_LAUNCH) && toolEditing) {
                toolEditing = false;
                if (activeToolPage == TOOL_DYNO) {
                    ds1.getDynoTracker().setFullTotalWeightLb(config.dynoFullWeightLb);
                } else if (activeToolPage == TOOL_LAUNCH) {
                    ds1.onLaunchSettingsChanged(false);
                }
                if (pendingConfigSave) requestConfigSave(false);
                handled = true;
            } else if (activeTab == TAB_TOOLS && activeToolPage == TOOL_DYNO && dynoScrubActive) {
                dynoScrubActive = false;
                dynoCursorIdx = -1;
                dynoCursorExpiresMs = 0L;
                toolFocusIdx = 0;
                handled = true;
            } else if (isPostPullSummaryVisible(System.currentTimeMillis())) {
                dismissActivePullSummary();
                handled = true;
            } else if (activeTab == TAB_TOOLS && activeToolPage == TOOL_DYNO
                    && (dynoSavedViewIdx >= 0 || isDynoCompareActive())) {
                dynoSavedViewIdx = -1;
                dynoCompareFirstIdx = -1;
                dynoCompareSecondIdx = DYNO_CMP_NONE;
                dynoComparePendingFirstIdx = -1;
                dynoScrubActive = false;
                dynoCursorIdx = -1;
                setToolStatusMsg("Viewing Live Pull");
                handled = true;
            } else if (activeTab == TAB_TOOLS && activeToolPage != TOOL_HUB) {
                activeToolPage = TOOL_HUB;
                toolListMode = false;
                toolEditing = false;
                toolConfirmAction = 0;
                dynoScrubActive = false;
                dynoCursorIdx = -1;
                focusIdx = toolsHubIdx;
                syncOnDemandToolCapture();
                handled = true;
            } else if (activeTab != TAB_GAUGES) {
                activeTab = TAB_GAUGES;
                activeToolPage = TOOL_HUB;
                toolListMode = false;
                toolEditing = false;
                toolConfirmAction = 0;
                graphChannelsExpanded = false;
                graphScrubActive = false;
                dynoScrubActive = false;
                dynoCursorIdx = -1;
                focusIdx = 0;
                syncOnDemandToolCapture();
                clearFocusHighlight();
                handled = true;
            }
        }
        if (handled) renderer.markStaticDirty();
        return handled;
    }

    /** Moves Dyno cursor forward (+1) or backward (-1) across RPM bins; auto-hides after 5 seconds. */
    public boolean stepDynoCursor(int dir) {
        if (dir == 0 || activeTab != TAB_TOOLS || activeToolPage != TOOL_DYNO) return false;
        long now = System.currentTimeMillis();
        synchronized (stateLock) {
            int len = activeDynoCurveLenLocked();
            if (len < 2) return false;
            if (dynoCursorIdx < 0 || dynoCursorIdx >= len || now >= dynoCursorExpiresMs) {
                dynoCursorIdx = (dir < 0) ? (len - 1) : 0;
            } else {
                dynoCursorIdx = clampStep(dynoCursorIdx + (dir < 0 ? -1 : 1), 0, len - 1);
            }
            dynoCursorExpiresMs = now + 5000L;
        }
        renderer.renderFrame();
        return true;
    }

    private static int findSavedDynoIndexByName(Ds1DynoTracker.SavedDynoRun[] runs, String fileName) {
        if (runs == null || fileName == null || fileName.length() == 0) return -1;
        for (int i = 0; i < runs.length; i++) {
            if (runs[i] != null && fileName.equals(runs[i].fileName)) return i;
        }
        return -1;
    }

    public boolean consumeFreshDynoPullForView() {
        synchronized (stateLock) {
            if (activeToolPage != TOOL_DYNO) return false;
            int latestId = ds1.getDynoTracker().getLatestRunId();
            if (latestId > 0 && latestId != lastSeenDynoRunId) {
                lastSeenDynoRunId = latestId;
                boolean savedSolo = (dynoSavedViewIdx >= 0 && !isDynoCompareActive());
                boolean savedVsSaved = (dynoCompareFirstIdx >= 0 && dynoCompareSecondIdx >= 0);
                if (savedSolo || savedVsSaved) {
                    dynoSavedViewIdx = -1;
                    dynoCompareFirstIdx = -1;
                    dynoCompareSecondIdx = DYNO_CMP_NONE;
                    dynoComparePendingFirstIdx = -1;
                    dynoScrubActive = false;
                    dynoCursorIdx = -1;
                    return true;
                }
            }
            return false;
        }
    }

    private int activeDynoCurveLenLocked() {
        Ds1DynoTracker.SavedDynoRun[] sRuns = cachedSavedDynoRuns;
        int nSaved = (sRuns != null) ? sRuns.length : 0;
        if (dynoCompareFirstIdx >= 0 && dynoCompareSecondIdx != DYNO_CMP_NONE) {
            if (dynoCompareSecondIdx == DYNO_CMP_CURRENT) {
                Ds1DynoTracker tr = ds1.getDynoTracker();
                Ds1DynoTracker.DynoRun[] runs = tr.getRuns();
                int idx = runs.length > 0 ? tr.pickDefaultRunIndex() : 0;
                Ds1DynoTracker.DynoRun sel = (idx >= 0 && idx < runs.length) ? runs[idx] : null;
                if (sel != null && sel.binRpm != null && sel.binRpm.length >= 2) {
                    return sel.binRpm.length;
                }
                if (dynoCompareFirstIdx < nSaved && sRuns[dynoCompareFirstIdx] != null
                        && sRuns[dynoCompareFirstIdx].binRpm != null && sRuns[dynoCompareFirstIdx].binRpm.length >= 2) {
                    return sRuns[dynoCompareFirstIdx].binRpm.length;
                }
                return 0;
            }
            if (dynoCompareFirstIdx < nSaved && sRuns[dynoCompareFirstIdx] != null
                    && sRuns[dynoCompareFirstIdx].binRpm != null && sRuns[dynoCompareFirstIdx].binRpm.length >= 2) {
                return sRuns[dynoCompareFirstIdx].binRpm.length;
            }
            if (dynoCompareSecondIdx >= 0 && dynoCompareSecondIdx < nSaved && sRuns[dynoCompareSecondIdx] != null
                    && sRuns[dynoCompareSecondIdx].binRpm != null && sRuns[dynoCompareSecondIdx].binRpm.length >= 2) {
                return sRuns[dynoCompareSecondIdx].binRpm.length;
            }
            return 0;
        }
        if (dynoSavedViewIdx >= 0 && dynoSavedViewIdx < nSaved) {
            Ds1DynoTracker.SavedDynoRun sv = sRuns[dynoSavedViewIdx];
            if (sv != null && sv.binRpm != null && sv.binRpm.length >= 2) {
                return sv.binRpm.length;
            }
            return 0;
        }
        Ds1DynoTracker tr = ds1.getDynoTracker();
        Ds1DynoTracker.DynoRun[] runs = tr.getRuns();
        int idx = runs.length > 0 ? tr.pickDefaultRunIndex() : 0;
        Ds1DynoTracker.DynoRun sel = (idx >= 0 && idx < runs.length) ? runs[idx] : null;
        if (sel != null && sel.binRpm != null && sel.binRpm.length >= 2) {
            return sel.binRpm.length;
        }
        return 0;
    }

    private int activeDynoPeakBinIdxLocked() {
        Ds1DynoTracker.SavedDynoRun[] sRuns = cachedSavedDynoRuns;
        int nSaved = (sRuns != null) ? sRuns.length : 0;
        if (dynoCompareFirstIdx >= 0 && dynoCompareSecondIdx != DYNO_CMP_NONE) {
            if (dynoCompareSecondIdx == DYNO_CMP_CURRENT) {
                Ds1DynoTracker tr = ds1.getDynoTracker();
                Ds1DynoTracker.DynoRun[] runs = tr.getRuns();
                int idx = runs.length > 0 ? tr.pickDefaultRunIndex() : 0;
                Ds1DynoTracker.DynoRun sel = (idx >= 0 && idx < runs.length) ? runs[idx] : null;
                if (sel != null && sel.binRpm != null && sel.binRpm.length >= 2) {
                    return peakBinIdxForLiveRun(sel);
                }
                if (dynoCompareFirstIdx < nSaved) {
                    return peakBinIdxForSavedRun(sRuns[dynoCompareFirstIdx]);
                }
                return 0;
            }
            if (dynoCompareFirstIdx < nSaved && sRuns[dynoCompareFirstIdx] != null
                    && sRuns[dynoCompareFirstIdx].binRpm != null && sRuns[dynoCompareFirstIdx].binRpm.length >= 2) {
                return peakBinIdxForSavedRun(sRuns[dynoCompareFirstIdx]);
            }
            if (dynoCompareSecondIdx >= 0 && dynoCompareSecondIdx < nSaved) {
                return peakBinIdxForSavedRun(sRuns[dynoCompareSecondIdx]);
            }
            return 0;
        }
        if (dynoSavedViewIdx >= 0 && dynoSavedViewIdx < nSaved) {
            return peakBinIdxForSavedRun(sRuns[dynoSavedViewIdx]);
        }
        Ds1DynoTracker tr = ds1.getDynoTracker();
        Ds1DynoTracker.DynoRun[] runs = tr.getRuns();
        int idx = runs.length > 0 ? tr.pickDefaultRunIndex() : 0;
        Ds1DynoTracker.DynoRun sel = (idx >= 0 && idx < runs.length) ? runs[idx] : null;
        if (sel != null && sel.binRpm != null && sel.binRpm.length >= 2) {
            return peakBinIdxForLiveRun(sel);
        }
        return 0;
    }

    private static int peakBinIdxForLiveRun(Ds1DynoTracker.DynoRun sel) {
        if (sel == null || sel.binRpm == null || sel.binRpm.length < 2) return 0;
        int bestIdx = sel.binRpm.length / 2;
        int bestDiff = Integer.MAX_VALUE;
        for (int k = 0; k < sel.binRpm.length; k++) {
            int diff = Math.abs(sel.binRpm[k] - sel.peakHpRpm);
            if (diff < bestDiff) { bestDiff = diff; bestIdx = k; }
        }
        return bestIdx;
    }

    private static int peakBinIdxForSavedRun(Ds1DynoTracker.SavedDynoRun sr) {
        if (sr == null || sr.binRpm == null || sr.binRpm.length < 2 || sr.binHp == null || sr.binHp.length != sr.binRpm.length) {
            return 0;
        }
        int bestIdx = sr.binRpm.length / 2;
        double bestHp = -1.0;
        for (int k = 0; k < sr.binHp.length; k++) {
            if (sr.binHp[k] > bestHp) { bestHp = sr.binHp[k]; bestIdx = k; }
        }
        return bestIdx;
    }

    public int getActiveDynoCursorIdx(int len) {
        synchronized (stateLock) {
            if (dynoScrubActive) {
                return (dynoCursorIdx >= 0 && dynoCursorIdx < len) ? dynoCursorIdx : -1;
            }
            if (dynoCursorIdx < 0 || dynoCursorIdx >= len) return -1;
            if (System.currentTimeMillis() >= dynoCursorExpiresMs) {
                dynoCursorIdx = -1;
                return -1;
            }
            return dynoCursorIdx;
        }
    }

    /** When Graph is paused, Rewind (dir < 0) pans back into history and Fast-Forward (dir > 0) pans forward. */
    public boolean panGraph(int dir) {
        if (dir == 0 || activeTab != TAB_GRAPH || graphStarted) return false;
        synchronized (stateLock) {
            int maxPan = Math.max(0, graphCount - GRAPH_WINDOW);
            if (maxPan <= 0) {
                graphPanOffset = 0;
                return true;
            }
            int step = Math.max(15, GRAPH_WINDOW / 5);
            if (dir < 0) {
                graphPanOffset = clampStep(graphPanOffset + step, 0, maxPan);
            } else {
                graphPanOffset = clampStep(graphPanOffset - step, 0, maxPan);
            }
        }
        renderer.renderFrame();
        return true;
    }

    public int focusCountForTab(int tab) {
        if (tab == TAB_GAUGES) {
            return 2 + (ds1.isManualEthanolAdjustable() ? 1 : 0)
                    + (isLaunchGaugeSelectable() ? 1 : 0);
        }
        if (tab == TAB_GRAPH) return graphStarted ? 4 : 5;    // Points Group, Stop/Start, Reset, Save CSV (+ Graph plot when paused)
        if (tab == TAB_TOOLS) return (activeToolPage == TOOL_HUB) ? TOOL_COUNT : activeToolFocusCount(activeToolPage);
        if (tab == TAB_SETTINGS) return settingsDrilledIn ? settingsRowCount(settingsCat) : SETTINGS_CAT_COUNT;
        return 1;
    }

    public int activeToolFocusCount(int pageId) {
        if (pageId == TOOL_LAUNCH && !isLaunchManualToggleEnabled()) return 4;
        return toolFocusCount(pageId);
    }

    public static int toolFocusCount(int pageId) {
        if (pageId == TOOL_LAUNCH) return 5;       // Activation, Mode, Boost, Power Release, Enable/Disable
        if (pageId == TOOL_DYNO) return 7;         // Scrub Curve, Mode: Wheel/Crank, Weight, Save Run, Saved Runs, Compare Dyno, Reset Dyno
        if (pageId == TOOL_DRAG) return 5;         // Arm on Gauges, Save Slip, Recall Slip, Reset Timer, GPS & Tire Setup
        if (pageId == TOOL_MAP_FAILOVER) return 15; // 0..7 left card, 8..14 right card
        if (pageId == TOOL_TUNE_MGR) return 4;     // Browse Tunes, Refresh DIR, Cal Flash, Upload (/tunes)
        if (pageId == TOOL_DTC) return 3;          // Read DTCs, Save Report, Clear DTCs
        if (pageId == TOOL_FILE_MGR) return 5;     // Category, File List, Refresh, Delete Selected, Delete All
        return TOOL_COUNT;
    }

    public Ds1State.DirEntry[] getFilteredTuneEntries() {
        Ds1State.DirEntry[] raw = ds1.getDirEntries();
        if (raw == null || raw.length == 0) return new Ds1State.DirEntry[0];
        int matchCount = 0;
        for (int i = 0; i < raw.length; i++) {
            Ds1State.DirEntry e = raw[i];
            if (e != null && isTuneFilePath(e.path)) matchCount++;
        }
        Ds1State.DirEntry[] out = new Ds1State.DirEntry[matchCount];
        int idx = 0;
        for (int i = 0; i < raw.length; i++) {
            Ds1State.DirEntry e = raw[i];
            if (e != null && isTuneFilePath(e.path)) {
                out[idx++] = e;
            }
        }
        return out;
    }

    public static boolean isTuneFilePath(String path) {
        if (path == null) return false;
        String low = path.trim().toLowerCase();
        if (low.endsWith("_stock.bin")) return false;
        return low.endsWith(".bin") || low.endsWith(".ben");
    }

    private void openToolPageLocked(int toolId) {
        activeTab = TAB_TOOLS;
        activeToolPage = (toolId >= 0 && toolId < TOOL_COUNT) ? toolId : TOOL_HUB;
        if (activeToolPage >= 0) toolsHubIdx = activeToolPage;
        toolFocusIdx = 0;
        toolListIdx = 0;
        toolListScroll = 0;
        toolListMode = false;
        toolEditing = false;
        toolSubTab = 0;
        toolConfirmAction = 0;
        toolConfirmCursor = 0;
        synchronized (msgLock) {
            toolStatusMsg = "";
            toolStatusUntilMs = 0L;
        }
        dynoScrubActive = false;
        dynoCursorIdx = -1;
        dynoPickerMode = DYNO_PICKER_CLOSED;
        dynoComparePendingFirstIdx = -1;
        dynoWeightModalOpen = false;
        dragPickerModalOpen = false;
        if (activeToolPage == TOOL_DYNO) {
            lastSeenDynoRunId = ds1.getDynoTracker().getLatestRunId();
        }
        if (activeToolPage == TOOL_TUNE_MGR || activeToolPage == TOOL_DTC) {
            ds1.exitShutoffSilence(activeToolPage == TOOL_TUNE_MGR ? "TOOL_TUNE_MGR" : "TOOL_DTC", false);
        }
        if (activeToolPage == TOOL_TUNE_MGR) {
            ds1.requestDirRefresh();
        }
        syncOnDemandToolCapture();
    }

    private int activeToolListCountLocked() {
        if (activeToolPage == TOOL_TUNE_MGR) {
            Ds1State.DirEntry[] entries = getFilteredTuneEntries();
            return entries != null ? entries.length : 0;
        }
        if (activeToolPage == TOOL_FILE_MGR) {
            if (toolSubTab == 1) return cachedSavedDynoRuns != null ? cachedSavedDynoRuns.length : 0;
            if (toolSubTab == 2) return cachedSavedDragSlips != null ? cachedSavedDragSlips.length : 0;
            if (toolSubTab == 3) return cachedDtcNames != null ? cachedDtcNames.length : 0;
            if (toolSubTab == 4) return cachedDiagNames != null ? cachedDiagNames.length : 0;
            return cachedCsvNames != null ? cachedCsvNames.length : 0;
        }
        return 0;
    }

    private boolean handleToolRotateLocked(int navStep, int valStep) {
        if (toolConfirmAction != 0) {
            toolConfirmCursor = wrap(toolConfirmCursor + valStep, 2);
            return true;
        }
        if (activeToolPage == TOOL_DYNO && dynoScrubActive) {
            int len = activeDynoCurveLenLocked();
            if (len >= 2) {
                if (dynoCursorIdx < 0 || dynoCursorIdx >= len) {
                    dynoCursorIdx = len / 2;
                } else {
                    dynoCursorIdx = clampStep(dynoCursorIdx + valStep, 0, len - 1);
                }
            }
            return false;
        }
        if (activeToolPage == TOOL_LAUNCH && toolEditing) {
            if (toolFocusIdx == 2) {
                int nextNm = Ds1Config.clampLaunchBoostNm(config.launchBoostNm + valStep * Ds1Config.STEP_LAUNCH_BOOST_NM);
                if (nextNm != config.launchBoostNm) {
                    config.launchBoostNm = nextNm;
                    requestConfigSave(true);
                }
            } else if (toolFocusIdx == 3) {
                int nextUnl = Ds1Config.stepLaunchUnlockNm(config.launchUnlockNm, valStep);
                if (nextUnl != config.launchUnlockNm) {
                    config.launchUnlockNm = nextUnl;
                    requestConfigSave(true);
                }
            }
            return false;
        }
        if (activeToolPage == TOOL_DYNO && toolEditing) {
            if (Ds1Config.isMetricWeight(config)) {
                int minKg = (int) Math.round(Ds1Config.MIN_DYNO_FULL_WEIGHT_LB * 0.45359237);
                int maxKg = (int) Math.round(Ds1Config.MAX_DYNO_FULL_WEIGHT_LB * 0.45359237);
                int curKg = (int) (Math.round((config.dynoFullWeightLb * 0.45359237) / 10.0) * 10L);
                int nextKg = curKg + valStep * 10;
                if (nextKg < minKg) nextKg = minKg;
                if (nextKg > maxKg) nextKg = maxKg;
                config.dynoFullWeightLb = Ds1Config.clampDynoWeightLbExact((int) Math.round(nextKg / 0.45359237));
            } else {
                config.dynoFullWeightLb = Ds1Config.clampDynoFullWeightLb(config.dynoFullWeightLb + valStep * 25);
            }
            ds1.getDynoTracker().setFullTotalWeightLb(config.dynoFullWeightLb);
            requestConfigSave(true);
            return true;
        }
        if (activeToolPage == TOOL_MAP_FAILOVER && toolEditing) {
            adjustMapFailoverRowLocked(toolFocusIdx, valStep);
            return false;
        }
        if (toolListMode) {
            int n = activeToolListCountLocked();
            if (n > 0) {
                toolListIdx = wrap(toolListIdx + navStep, n);
                int visRows = 6;
                if (toolListIdx < toolListScroll) toolListScroll = toolListIdx;
                else if (toolListIdx >= toolListScroll + visRows) toolListScroll = toolListIdx - visRows + 1;
            }
            return true;
        }
        toolFocusIdx = wrap(toolFocusIdx + navStep, activeToolFocusCount(activeToolPage));
        return true;
    }

    private boolean handleToolEnterLocked() {
        if (toolConfirmAction != 0) {
            if (toolConfirmCursor == 1) {
                if (activeToolPage == TOOL_FILE_MGR) {
                    if (toolConfirmAction == 2) {
                        pendingDiskSubTab = toolSubTab;
                        pendingDiskAction = DISK_ACT_DEL_ALL_CSV;
                    } else if (toolConfirmAction == 1) {
                        pendingDiskSubTab = toolSubTab;
                        String delName = null;
                        if (toolSubTab == 0 && cachedCsvNames != null && toolListIdx >= 0 && toolListIdx < cachedCsvNames.length) {
                            delName = cachedCsvNames[toolListIdx];
                        } else if (toolSubTab == 1 && cachedSavedDynoRuns != null && toolListIdx >= 0 && toolListIdx < cachedSavedDynoRuns.length) {
                            delName = cachedSavedDynoRuns[toolListIdx].fileName;
                        } else if (toolSubTab == 2 && cachedSavedDragSlips != null && toolListIdx >= 0 && toolListIdx < cachedSavedDragSlips.length) {
                            delName = cachedSavedDragSlips[toolListIdx].fileName;
                        } else if (toolSubTab == 3 && cachedDtcNames != null && toolListIdx >= 0 && toolListIdx < cachedDtcNames.length) {
                            delName = cachedDtcNames[toolListIdx];
                        } else if (toolSubTab == 4 && cachedDiagNames != null && toolListIdx >= 0 && toolListIdx < cachedDiagNames.length) {
                            delName = cachedDiagNames[toolListIdx];
                        }
                        if (delName != null) {
                            pendingDiskAction = DISK_ACT_DEL_ONE;
                            pendingDiskFileName = delName;
                        }
                    }
                } else if (activeToolPage == TOOL_DTC && toolConfirmAction == 5) {
                    String err = ds1.requestDtcClear();
                    setToolStatusMsg(err == null ? "Clearing ECU fault codes..." : err);
                } else if (activeToolPage == TOOL_TUNE_MGR && toolConfirmAction == 6) {
                    Ds1State.DirEntry[] entries = getFilteredTuneEntries();
                    if (entries != null && toolListIdx >= 0 && toolListIdx < entries.length) {
                        String err = ds1.requestCalFlash(entries[toolListIdx].path);
                        calModalBtn = 0;
                        if (err != null) setToolStatusMsg(err);
                    }
                } else if (activeToolPage == TOOL_MAP_FAILOVER && toolConfirmAction == 7) {
                    config.resetMapFailoverDefaults();
                    ds1.clearFailoverLatch();
                    requestConfigSave(false);
                    toolStatusSeq++;
                    setToolStatusMsg("Map Failover defaults restored");
                }
            } else {
                setToolStatusMsg(activeToolPage == TOOL_FILE_MGR ? "Delete cancelled" : "Action cancelled");
            }
            toolConfirmAction = 0;
            toolConfirmCursor = 0;
            return true;
        }

        if (activeToolPage == TOOL_TUNE_MGR && ds1.getCalFlashStage() != Ds1State.CAL_IDLE) {
            int st = ds1.getCalFlashStage();
            if (st == Ds1State.CAL_PROMPT_CONFIRM || st == Ds1State.CAL_PROMPT_FAULTS) {
                ds1.respondCalFlashPrompt(calModalBtn == 1);
                calModalBtn = 0;
            } else if (st == Ds1State.CAL_WAIT_IGN_OFF) {
                ds1.confirmCalIgnCycled();
                setToolStatusMsg("");
            } else if (st == Ds1State.CAL_WAIT_CLEAR_DTCS) {
                if (ds1.isWsConnected()) {
                    String err = ds1.triggerPostFlashClearDtcs();
                    if (err != null) setToolStatusMsg(err);
                }
            } else if (st == Ds1State.CAL_DONE) {
                boolean readDtc = (calModalBtn == 0);
                ds1.finishCalFlashAndResume();
                calModalBtn = 0;
                if (readDtc) {
                    openToolPageLocked(TOOL_DTC);
                    String err = ds1.requestDtcRead();
                    if (err != null) setToolStatusMsg(err);
                }
            } else if (st == Ds1State.CAL_ERROR) {
                ds1.finishCalFlashAndResume();
                calModalBtn = 0;
            }
            return true;
        }

        if (toolListMode) {
            toolListMode = false;
            return true;
        }

        if (activeToolPage == TOOL_LAUNCH) {
            if (toolFocusIdx == 0) {
                config.launchActivationMode = Ds1Config.stepLaunchActivationMode(config.launchActivationMode, 1);
                String revErr = ds1.onLaunchSettingsChanged(true);
                requestConfigSave(false);
                if (!isLaunchManualToggleEnabled() && toolFocusIdx >= 4) toolFocusIdx = 0;
                String validAct = Ds1Config.validLaunchActivationMode(config.launchActivationMode);
                if (revErr != null && Ds1Config.LAUNCH_ACT_OFF.equals(validAct)) {
                    setToolStatusMsg("Activation: Off (reverts at stop)");
                } else if (Ds1Config.LAUNCH_ACT_PERSISTENT.equals(validAct)) {
                    Ds1Protocol.TelemetryFrame lf = ds1.snapshot();
                    if (ds1.getState() == Ds1State.STATE_CONNECTED_STREAMING
                            && lf != null && !Double.isNaN(lf.gearboxOilTempF)) {
                        int tc = Ds1State.classifyLaunchGearOilTemp(lf.gearboxOilTempF);
                        boolean cMode = "C".equals(config.tempUnit);
                        if (tc == Ds1State.LC_TEMP_COLD) {
                            setToolStatusMsg(cMode ? "On (Auto): waits for gear oil >=54C" : "On (Auto): waits for gear oil >=130F");
                        } else if (tc == Ds1State.LC_TEMP_HOT) {
                            setToolStatusMsg(cMode ? "On (Auto): paused until gear oil <=104C" : "On (Auto): paused until gear oil <=220F");
                        } else {
                            setToolStatusMsg("Activation: " + Ds1Config.formatLaunchActivationMode(config.launchActivationMode));
                        }
                    } else {
                        setToolStatusMsg("Activation: " + Ds1Config.formatLaunchActivationMode(config.launchActivationMode));
                    }
                } else {
                    setToolStatusMsg("Activation: " + Ds1Config.formatLaunchActivationMode(config.launchActivationMode));
                }
                return true;
            } else if (toolFocusIdx == 1) {
                int nextIdx = Ds1Config.nextLaunchModeIndex(config.launchUnlockNm, config.launchBoostNm);
                config.launchUnlockNm = Ds1Config.LAUNCH_MODE_UNLOCK_NM[nextIdx];
                config.launchBoostNm = Ds1Config.LAUNCH_MODE_BOOST_NM[nextIdx];
                ds1.onLaunchSettingsChanged(false);
                requestConfigSave(false);
                setToolStatusMsg("Mode: " + Ds1Config.LAUNCH_MODE_NAMES[nextIdx]);
                return true;
            } else if (toolFocusIdx == 2 || toolFocusIdx == 3) {
                toolEditing = !toolEditing;
                if (!toolEditing) {
                    ds1.onLaunchSettingsChanged(false);
                    if (pendingConfigSave) requestConfigSave(false);
                }
                return true;
            } else if (toolFocusIdx == 4) {
                if (!isLaunchManualToggleEnabled()) {
                    return true;
                }
                if (ds1.isLaunchBusy() || (ds1.isLaunchAwaitingDs2Resume() && !ds1.isLaunchDs2ResumeStuck(System.currentTimeMillis()))) {
                    setToolStatusMsg(MSG_LAUNCH_SYNC_BUSY);
                } else if (ds1.isLaunchSynced(config.launchUnlockNm, config.launchBoostNm) && !ds1.isLaunchManualRevertPending()) {
                    String err = ds1.requestLaunchRevertFlash();
                    setToolStatusMsg(err == null ? "Disabling Launch Control..." : err);
                } else {
                    String err = ds1.requestLaunchBoostApply(config.launchUnlockNm, config.launchBoostNm);
                    setToolStatusMsg(err == null ? (ds1.isLaunchBusy() ? MSG_ENABLING_LAUNCH : "Launch Control Ready") : err);
                }
                return true;
            }
            return true;
        }

        if (activeToolPage == TOOL_DYNO) {
            Ds1DynoTracker tr = ds1.getDynoTracker();
            if (toolFocusIdx == 0) {
                int len = activeDynoCurveLenLocked();
                if (len >= 2) {
                    dynoScrubActive = !dynoScrubActive;
                    if (dynoScrubActive && (dynoCursorIdx < 0 || dynoCursorIdx >= len)) {
                        dynoCursorIdx = activeDynoPeakBinIdxLocked();
                    }
                } else {
                    setToolStatusMsg("Perform 3rd gear pull or select Saved Run");
                }
                return true;
            } else if (toolFocusIdx == 1) {
                boolean nextCrank = !Ds1Config.DYNO_MODE_CRANK.equals(Ds1Config.validDynoPowerMode(config.dynoPowerMode));
                config.dynoPowerMode = nextCrank ? Ds1Config.DYNO_MODE_CRANK : Ds1Config.DYNO_MODE_WHEEL;
                requestConfigSave(false);
                toolStatusSeq++;
                setToolStatusMsg(nextCrank ? "Dyno: Crank Est (+16%)" : "Dyno: Wheel (WHP)");
                return true;
            } else if (toolFocusIdx == 2) {
                dynoWeightModalOpen = true;
                toolEditing = false;
                toolStatusSeq++;
                return true;
            } else if (toolFocusIdx == 3) {
                pendingDiskAction = DISK_ACT_SAVE_DYNO;
                return true;
            } else if (toolFocusIdx == 4) {
                if (cachedSavedDynoRuns != null && cachedSavedDynoRuns.length > 0) {
                    int n = cachedSavedDynoRuns.length;
                    dynoPickerCursor = (dynoSavedViewIdx >= 0 && dynoSavedViewIdx < n) ? dynoSavedViewIdx : 0;
                    dynoPickerMode = DYNO_PICKER_SAVED;
                    long ageMs = System.currentTimeMillis() - lastDynoCacheMs;
                    if (lastDynoCacheMs == 0L || ageMs < 0L || ageMs > 30000L) {
                        pendingDiskAction = DISK_ACT_REFRESH;
                        pendingDiskPage = TOOL_DYNO;
                    }
                } else {
                    pendingDiskAction = DISK_ACT_OPEN_DYNO_SAVED;
                }
                return true;
            } else if (toolFocusIdx == 5) {
                if (cachedSavedDynoRuns != null && cachedSavedDynoRuns.length > 0) {
                    int n = cachedSavedDynoRuns.length;
                    dynoPickerCursor = (dynoCompareFirstIdx >= 0 && dynoCompareFirstIdx < n) ? dynoCompareFirstIdx : 0;
                    dynoComparePendingFirstIdx = -1;
                    dynoPickerMode = DYNO_PICKER_CMP_STEP1;
                    long ageMs = System.currentTimeMillis() - lastDynoCacheMs;
                    if (lastDynoCacheMs == 0L || ageMs < 0L || ageMs > 30000L) {
                        pendingDiskAction = DISK_ACT_REFRESH;
                        pendingDiskPage = TOOL_DYNO;
                    }
                } else {
                    pendingDiskAction = DISK_ACT_OPEN_DYNO_COMPARE;
                }
                return true;
            } else {
                tr.clearRuns();
                dynoSavedViewIdx = -1;
                dynoCompareFirstIdx = -1;
                dynoCompareSecondIdx = DYNO_CMP_NONE;
                dynoComparePendingFirstIdx = -1;
                dynoScrubActive = false;
                dynoCursorIdx = -1;
                setToolStatusMsg("Dyno reset");
                return true;
            }
        } else if (activeToolPage == TOOL_DRAG) {
            Ds1DynoTracker tr = ds1.getDynoTracker();
            if (toolFocusIdx == 0) {
                boolean nextArm = !dragBgArmed;
                if (nextArm) {
                    dragRecallIdx = -1;
                    setDragBgArmed(true);
                    setToolStatusMsg("");
                } else {
                    setDragBgArmed(false);
                    setToolStatusMsg("Drag timer disarmed");
                }
                return true;
            } else if (toolFocusIdx == 1) {
                pendingDiskAction = DISK_ACT_SAVE_DRAG;
                return true;
            } else if (toolFocusIdx == 2) {
                if (cachedSavedDragSlips != null && cachedSavedDragSlips.length > 0) {
                    int n = cachedSavedDragSlips.length;
                    dragPickerCursor = (dragRecallIdx >= 0 && dragRecallIdx < n) ? (dragRecallIdx + 1) : 1;
                    dragPickerModalOpen = true;
                    long ageMs = System.currentTimeMillis() - lastDragCacheMs;
                    if (lastDragCacheMs == 0L || ageMs < 0L || ageMs > 30000L) {
                        pendingDiskAction = DISK_ACT_REFRESH;
                        pendingDiskPage = TOOL_DRAG;
                    }
                } else {
                    pendingDiskAction = DISK_ACT_CYCLE_DRAG_RECALL;
                }
                return true;
            } else if (toolFocusIdx == 3) {
                tr.resetChronoSession();
                dragRecallIdx = -1;
                setToolStatusMsg("Drag timer reset");
                return true;
            } else {
                dragSettingsModalOpen = true;
                dragSettingsRow = 0;
                dragSettingsEditing = false;
                return true;
            }
        } else if (activeToolPage == TOOL_DTC) {
            if (toolFocusIdx == 0) {
                String err = ds1.requestDtcRead();
                setToolStatusMsg(err == null ? "Reading ECU DTCs..." : err);
            } else if (toolFocusIdx == 1) {
                if (ds1.isEcuOpBusy()) {
                    setToolStatusMsg("Wait for DTC operation to finish");
                } else if (ds1.getLastDtcSummary().length() == 0 && ds1.getLastDtcLines().length == 0) {
                    setToolStatusMsg("Read DTCs first before saving");
                } else {
                    pendingDiskAction = DISK_ACT_SAVE_DTC;
                    pendingDiskPage = TOOL_DTC;
                }
            } else {
                if (!ds1.isWsConnected() && ds1.getState() != Ds1State.STATE_CONNECTED_STREAMING) {
                    setToolStatusMsg("Connect DS1 first");
                } else {
                    toolConfirmAction = 5;
                    toolConfirmCursor = 0;
                }
            }
            return true;
        } else if (activeToolPage == TOOL_TUNE_MGR) {
            if (toolFocusIdx == 0) {
                if (activeToolListCountLocked() > 0) {
                    toolListMode = true;
                } else {
                    ds1.requestDirRefresh();
                    setToolStatusMsg("Connect DS1 / Refresh DIR");
                }
                return true;
            } else if (toolFocusIdx == 1) {
                boolean sent = ds1.requestDirRefresh();
                setToolStatusMsg(sent ? "Requested DS1 DIR refresh" : "Connect DS1 first");
                return true;
            } else if (toolFocusIdx == 2) {
                ds1.copyLatestTelemetryInto(uiActionFrameScratch);
                boolean live = (ds1.isWsConnected() || ds1.getState() == Ds1State.STATE_CONNECTED_STREAMING);
                Ds1State.DirEntry[] entries = getFilteredTuneEntries();
                String script = ds1.getDiscoveredCalFlashPath();
                if (!live) {
                    setToolStatusMsg("Connect DS1 first");
                } else if (script == null || script.length() == 0) {
                    setToolStatusMsg("Cal flash script not discovered yet");
                } else if (entries == null || entries.length == 0 || toolListIdx < 0 || toolListIdx >= entries.length) {
                    setToolStatusMsg("Select a .bin / .ben tune first");
                } else if (!Double.isNaN(uiActionFrameScratch.rpm) && uiActionFrameScratch.rpm > 100.0) {
                    setToolStatusMsg("Blocked: Engine must be OFF (0 RPM)");
                } else if (!Double.isNaN(uiActionFrameScratch.battVolts) && uiActionFrameScratch.battVolts > 0.5 && uiActionFrameScratch.battVolts < 11.2) {
                    setToolStatusMsg("Blocked: Battery < 11.2V");
                } else {
                    toolConfirmAction = 6;
                    toolConfirmCursor = 0;
                }
                return true;
            } else {
                setToolStatusMsg("Upload: " + httpServer.getPrimaryPortalUrl() + "/tunes");
                return true;
            }
        } else if (activeToolPage == TOOL_MAP_FAILOVER) {
            if (toolFocusIdx == 0) {
                config.mapFailoverEnabled = !config.mapFailoverEnabled;
                if (!config.mapFailoverEnabled) {
                    ds1.clearFailoverLatch();
                }
                requestConfigSave(false);
                toolStatusSeq++;
                setToolStatusMsg(config.mapFailoverEnabled ? "Map Failover ON" : "Map Failover OFF");
            } else if (toolFocusIdx == 4) {
                boolean toAvg = !Ds1Config.KNOCK_SRC_AVG.equals(Ds1Config.validKnockSource(config.failoverKnockSource));
                config.failoverKnockSource = toAvg ? Ds1Config.KNOCK_SRC_AVG : Ds1Config.KNOCK_SRC_WORST;
                requestConfigSave(false);
                toolStatusSeq++;
                setToolStatusMsg(toAvg ? "Knock: Avg (rec: 5.5 / 4.0 deg)" : "Knock: Highest Cyl (rec: 7.5 / 6.0 deg)");
            } else if (toolFocusIdx == 14) {
                if (ds1.isFailoverLatched()) {
                    ds1.clearFailoverLatch();
                    toolStatusSeq++;
                    setToolStatusMsg("Failover latch cleared (re-armed)");
                } else {
                    toolConfirmAction = 7;
                    toolConfirmCursor = 0;
                }
            } else {
                toolEditing = !toolEditing;
                if (!toolEditing && pendingConfigSave) {
                    requestConfigSave(false);
                }
                toolStatusSeq++;
            }
            return true;
        } else if (activeToolPage == TOOL_FILE_MGR) {
            if (toolFocusIdx == 0) {
                toolSubTab = wrap(toolSubTab + 1, 5);
                toolListIdx = 0;
                toolListScroll = 0;
                pendingDiskAction = DISK_ACT_REFRESH;
                pendingDiskPage = TOOL_FILE_MGR;
            } else if (toolFocusIdx == 1) {
                if (activeToolListCountLocked() > 0) toolListMode = true;
                else setToolStatusMsg("No files in this category");
            } else if (toolFocusIdx == 2) {
                pendingDiskAction = DISK_ACT_REFRESH;
                pendingDiskPage = TOOL_FILE_MGR;
                pendingDiskRefreshToast = true;
            } else if (toolFocusIdx == 3) {
                if (activeToolListCountLocked() > 0) {
                    toolConfirmAction = 1;
                    toolConfirmCursor = 0;
                } else {
                    setToolStatusMsg("No file selected");
                }
            } else {
                if (activeToolListCountLocked() > 0) {
                    toolConfirmAction = 2;
                    toolConfirmCursor = 0;
                } else {
                    setToolStatusMsg("No files in this category to delete");
                }
            }
            return true;
        }
        return false;
    }

    private void adjustMapFailoverRowLocked(int row, int eff) {
        if (row == 1) {
            config.mapFailoverTarget = wrap(config.mapFailoverTarget + eff, 8);
        } else if (row == 2) {
            config.failoverLoadMinPct = Ds1Config.clampFailoverLoadMinPct(config.failoverLoadMinPct + eff * 5);
        } else if (row == 3) {
            config.failoverRpmMin = Ds1Config.clampFailoverRpmMin(config.failoverRpmMin + eff * 100);
        } else if (row == 5) {
            config.failoverKnockInstantDeg = Ds1Config.stepOptionalThreshold(config.failoverKnockInstantDeg, eff, 2.0, 12.0, 0.5);
        } else if (row == 6) {
            config.failoverKnockTimedDeg = Ds1Config.stepOptionalThreshold(config.failoverKnockTimedDeg, eff, 1.5, 10.0, 0.5);
        } else if (row == 7) {
            config.failoverKnockTimeMs = Ds1Config.clampFailoverTimeMs(config.failoverKnockTimeMs + eff * 100);
        } else if (row == 8) {
            config.failoverLpfpInstantBar = Ds1Config.stepOptionalThreshold(config.failoverLpfpInstantBar, eff, 1.5, 6.0, 0.1);
        } else if (row == 9) {
            config.failoverLpfpTimedBar = Ds1Config.stepOptionalThreshold(config.failoverLpfpTimedBar, eff, 1.5, 6.5, 0.1);
        } else if (row == 10) {
            config.failoverLpfpTimeMs = Ds1Config.clampFailoverTimeMs(config.failoverLpfpTimeMs + eff * 100);
        } else if (row == 11) {
            config.failoverHpfpDeficitInstantMpa = Ds1Config.stepOptionalThreshold(config.failoverHpfpDeficitInstantMpa, eff, 1.0, 8.0, 0.5);
        } else if (row == 12) {
            config.failoverHpfpDeficitTimedMpa = Ds1Config.stepOptionalThreshold(config.failoverHpfpDeficitTimedMpa, eff, 1.0, 6.0, 0.5);
        } else if (row == 13) {
            config.failoverHpfpTimeMs = Ds1Config.clampFailoverTimeMs(config.failoverHpfpTimeMs + eff * 100);
        } else {
            return;
        }
        requestConfigSave(true);
        toolStatusSeq++;
    }

    public int settingsRowCount(int cat) {
        if (cat == 0) return 8;  // DS1 & Logging: Connection, IP/Scan, Rolling Log, Log Rate, Log Save, Self-Diag Log, SD Folder(RO), Web Portal(RO)
        if (cat == 1) return 9;  // Gauges & UI: Layout, Customize Gauges>, Max Boost, Oil Pill, Oil Temp, Units Setup>, Knob, INFO Shortcut, Boot Resume
        if (cat == 2) return 9;  // Shift & Alerts: Shift Ind>, Post-Pull, Post-Pull Dur, Knock Source, Knock Alert, LPFP, HPFP, STFT, Overboost
        if (cat == 3) return 8;  // Maps 0..7 labels
        return 9;                // Graph Options: Left Axis, Right Axis, Gridlines, Knock Line, Knock Value, Lambda Band, Lambda Min, Lambda Max, Auto-Resume WOT
    }

    private void activateDragSettingRow(int row) {
        if (row == 0) {
            String nextSrc = Ds1Config.stepGpsSource(config.getEffectiveGpsSource(), 1);
            config.setGpsSource(nextSrc);
            requestConfigSave(false);
            if (config.isGpsEnabled()) {
                gpsClient.restart();
            } else {
                gpsClient.stop();
                ds1.clearExternalGpsSpeed();
                ds1.getDynoTracker().clearExternalGpsSpeed();
            }
        } else if (row == 1) {
            String gSrc = config.getEffectiveGpsSource();
            if (Ds1Config.isGpsUsbSource(gSrc)) {
                config.gpsUsbBaud = Ds1Config.stepGpsUsbBaud(config.gpsUsbBaud, 1);
                requestConfigSave(false);
                gpsClient.restart();
            } else if (Ds1Config.GPS_SRC_WIFI.equals(gSrc)) {
                config.gpsProtocol = Ds1Config.GPS_PROTO_TCP.equals(config.gpsProtocol)
                        ? Ds1Config.GPS_PROTO_UDP : Ds1Config.GPS_PROTO_TCP;
                requestConfigSave(false);
                gpsClient.restart();
            }
        } else if (row == 2) {
            config.chronoSpeedSource = Ds1Config.CHRONO_SRC_ECU.equals(config.chronoSpeedSource)
                    ? Ds1Config.CHRONO_SRC_AUTO : Ds1Config.CHRONO_SRC_ECU;
            requestConfigSave(false);
            ds1.getDynoTracker().setChronoSpeedMode(config.chronoSpeedSource);
            if (Ds1Config.CHRONO_SRC_ECU.equals(config.chronoSpeedSource)) {
                ds1.clearExternalGpsSpeed();
            }
        } else if (row == 3) {
            config.calGpsSource = Ds1Config.stepCalGpsSource(config.calGpsSource, 1);
            requestConfigSave(false);
        } else if (row == 4) {
            calibrationModalOpen = true;
            if (!Ds1Config.CAL_GPS_CAR.equals(config.calGpsSource)) {
                gpsClient.setTempListen(true);
            }
            calibrator.start(System.currentTimeMillis(), config);
        } else if (row == 5) {
            dragSettingsEditing = !dragSettingsEditing;
        } else if (row == 6) {
            config.tireCircFactor = 1.000;
            requestConfigSave(false);
            setToolStatusMsg("Tire factor reset to 1.000");
        }
    }

    private static boolean isShiftModalEditableRow(int row) {
        return row == 4 || row == 5 || row == 6; // Start RPM, Shift Point, Shift Flash Lead
    }

    private void adjustShiftModalNumeric(int row, int step, boolean debounceSave) {
        if (row == 4) {
            config.shiftStartRpm = clampStep(config.shiftStartRpm + step * 100, 3000, 6000);
            if (config.shiftStartRpm > config.shiftPointRpm - 500) {
                config.shiftPointRpm = clampStep(config.shiftStartRpm + 500, 5500, 7200);
            }
        } else if (row == 5) {
            config.shiftPointRpm = clampStep(config.shiftPointRpm + step * 100, 5500, 7200);
            if (config.shiftPointRpm < config.shiftStartRpm + 500) {
                config.shiftStartRpm = clampStep(config.shiftPointRpm - 500, 3000, 6000);
            }
        } else if (row == 6) {
            config.shiftLeadMs = Ds1Config.stepShiftLeadMs(config.shiftLeadMs, step);
        } else {
            return;
        }
        requestConfigSave(debounceSave);
    }

    private void adjustShiftModalRow(int row) {
        if (row == 0) {
            config.autoManualShiftEnabled = !config.autoManualShiftEnabled;
            requestConfigSave(false);
        } else if (row == 1) {
            // Cycle Mini Shift Light: Off -> Top -> Bottom -> Both -> Off
            boolean top = config.miniTopShiftEnabled;
            boolean bot = config.miniBottomShiftEnabled;
            if (!top && !bot) {
                config.miniTopShiftEnabled = true;
                config.miniBottomShiftEnabled = false;
            } else if (top && !bot) {
                config.miniTopShiftEnabled = false;
                config.miniBottomShiftEnabled = true;
            } else if (!top && bot) {
                config.miniTopShiftEnabled = true;
                config.miniBottomShiftEnabled = true;
            } else {
                config.miniTopShiftEnabled = false;
                config.miniBottomShiftEnabled = false;
            }
            requestConfigSave(false);
        } else if (row == 2) {
            config.shiftLightStyle = Ds1Config.stepShiftLightStyle(config.shiftLightStyle, 1);
            requestConfigSave(false);
        } else if (row == 3) {
            config.shiftLightDirection = Ds1Config.SHIFT_DIR_LTR.equals(Ds1Config.validShiftLightDirection(config.shiftLightDirection))
                    ? Ds1Config.SHIFT_DIR_CENTER
                    : Ds1Config.SHIFT_DIR_LTR;
            requestConfigSave(false);
        } else if (isShiftModalEditableRow(row)) {
            shiftModalEditing = !shiftModalEditing;
            if (!shiftModalEditing && pendingConfigSave) {
                requestConfigSave(false);
            }
        } else if (row == 7) {
            config.shiftGearOffset = Ds1Config.stepShiftGearOffset(config.shiftGearOffset, 1);
            requestConfigSave(false);
        }
    }

    private void adjustUnitModalRow(int row) {
        if (row == 0) config.tempUnit = "F".equals(config.tempUnit) ? "C" : "F";
        else if (row == 1) config.boostUnit = "psi".equals(config.boostUnit) ? "bar" : "psi";
        else if (row == 2) config.powerUnit = "hp".equals(config.powerUnit) ? "kw" : "hp";
        else if (row == 3) config.torqueUnit = "lb-ft".equals(config.torqueUnit) ? "Nm" : "lb-ft";
        else if (row == 4) config.fuelUnit = "lambda".equals(config.fuelUnit) ? "afr" : "lambda";
        else if (row == 5) controller.cycleFuelPressUnit();
        else if (row == 6) {
            config.weightUnit = Ds1Config.WEIGHT_UNIT_KG.equals(Ds1Config.validWeightUnit(config.weightUnit))
                    ? Ds1Config.WEIGHT_UNIT_LB
                    : Ds1Config.WEIGHT_UNIT_KG;
        }
        requestConfigSave(false);
    }

    private void activateSettingRow(int row) {
        if (settingsCat == 0 && row == 1) {
            ds1.rescan();
            return;
        }
        if (settingsCat == 0 && row >= 6) {
            // SD CSV Folder / Web Portal URL are strictly read-only info rows in the car
            return;
        }
        if (settingsCat == 1) {
            if (row == 1) {
                customizeGaugesModalOpen = true;
                customizeGaugesRow = 0;
                customizeGaugesEditing = false;
                return;
            }
            if (row == 4) {
                editingSetting = !editingSetting;
                return;
            }
            if (row == 5) {
                unitsModalOpen = true;
                unitsModalRow = 0;
                return;
            }
        }
        if (settingsCat == 2 && row == 0) {
            shiftModalOpen = true;
            shiftModalRow = 0;
            shiftModalEditing = false;
            return;
        }
        if (settingsCat == 3 && row >= 0 && row < 8) {
            mapPresetSlot = row;
            String cur = (config.mapLabels[row] != null) ? config.mapLabels[row].trim() : "";
            int matchIdx = MAP_PRESETS.length - 1; // "Custom" fallback if custom string doesn't match a preset
            if (cur.length() == 0 || ("MAP " + row).equalsIgnoreCase(cur)) {
                matchIdx = 0; // "No Label (Blank)"
            } else {
                for (int pi = 1; pi < MAP_PRESETS.length - 1; pi++) {
                    if (MAP_PRESETS[pi].equalsIgnoreCase(cur)) {
                        matchIdx = pi;
                        break;
                    }
                }
            }
            mapPresetCursor = matchIdx;
            return;
        }
        if (settingsCat == 2 && (row == 2 || (row >= 4 && row <= 8))) {
            editingSetting = !editingSetting;
            return;
        }
        if (settingsCat == 4 && (row == 4 || row == 6 || row == 7)) {
            editingSetting = !editingSetting;
            return;
        }
        adjustCurrentSetting(1, false);
    }

    private void adjustCurrentSetting(int step, boolean debounceSave) {
        if (settingsCat == 0) {
            if (settingsRow == 0) {
                ds1.toggleConnectRelease();
            } else if (settingsRow == 2) {
                config.logMinutes = Ds1Config.stepLogMinutes(config.logMinutes, step);
                requestConfigSave(debounceSave);
                logger.applyRollingConfig();
            } else if (settingsRow == 3) {
                config.logRateMode = Ds1Config.stepLogRateMode(config.logRateMode, step);
                requestConfigSave(debounceSave);
            } else if (settingsRow == 4) {
                config.logSaveMode = Ds1Config.LOG_SAVE_AUTO_WOT.equals(config.logSaveMode)
                        ? Ds1Config.LOG_SAVE_MANUAL
                        : Ds1Config.LOG_SAVE_AUTO_WOT;
                requestConfigSave(debounceSave);
                if (Ds1Config.LOG_SAVE_MANUAL.equals(config.logSaveMode)) {
                    logger.cancelPendingAutoWot();
                }
            } else if (settingsRow == 5) {
                Ds1Config.stepDiagSetting(config, step);
                requestConfigSave(debounceSave);
                requestDiagConfigSync();
            }
            return;
        }
        if (settingsCat == 1) {
            if (settingsRow == 0) config.gaugeCount = Ds1Config.stepGaugeCount(config.gaugeCount, step);
            else if (settingsRow == 2) {
                int next = config.maxBoostPsi + (step < 0 ? -5 : 5);
                if (next > 50) next = 20;
                if (next < 20) next = 50;
                config.maxBoostPsi = next;
            }
            else if (settingsRow == 3) config.oilReadyPillEnabled = !config.oilReadyPillEnabled;
            else if (settingsRow == 4) {
                config.oilReadyTempF = Ds1Config.validOilReadyTempF(config.oilReadyTempF + (step < 0 ? -5 : 5));
            }
            else if (settingsRow == 6) config.wheelInvert = !config.wheelInvert;
            else if (settingsRow == 7) {
                config.infoKeyShortcut = !config.infoKeyShortcut;
                Ds1KeyEventDistributor.setInfoShortcutEnabled(config.infoKeyShortcut);
            }
            else if (settingsRow == 8) {
                config.startScreen = config.isBootResumeEnabled() ? Ds1Config.START_MENU : Ds1Config.START_LAST;
            }
            requestConfigSave(debounceSave);
            return;
        }
        if (settingsCat == 2) {
            if (settingsRow == 0) {
                config.autoManualShiftEnabled = !config.autoManualShiftEnabled;
            } else if (settingsRow == 1) {
                config.postPullReportEnabled = !config.postPullReportEnabled;
            } else if (settingsRow == 2) {
                config.postPullDurationSec = Ds1Config.validPostPullDurationSec(config.postPullDurationSec + (step < 0 ? -1 : 1));
            } else if (settingsRow == 3) {
                config.knockSource = Ds1Config.KNOCK_SRC_AVG.equals(Ds1Config.validKnockSource(config.knockSource))
                        ? Ds1Config.KNOCK_SRC_WORST : Ds1Config.KNOCK_SRC_AVG;
            } else if (settingsRow == 4) {
                config.warnKnockDeg = stepOptional(config.warnKnockDeg, step, 2.0, 7.0, 0.5);
            } else if (settingsRow == 5) {
                config.warnLpfpMinBar = stepOptional(config.warnLpfpMinBar, step, 2.5, 5.0, 0.25);
            } else if (settingsRow == 6) {
                config.warnHpfpMinMpa = stepOptional(config.warnHpfpMinMpa, step, 6.0, 12.0, 0.5);
            } else if (settingsRow == 7) {
                config.warnStftPct = stepOptional(config.warnStftPct, step, 10.0, 25.0, 1.0);
            } else if (settingsRow == 8) {
                config.warnOverboostPsi = clampDouble(config.warnOverboostPsi + step * 1.0, 18.0, 35.0);
            }
            requestConfigSave(debounceSave);
            return;
        }
        if (settingsCat == 4) {
            if (settingsRow == 0) {
                config.graphLeftAxis = Ds1Config.stepGraphAxis(config.graphLeftAxis, step);
            } else if (settingsRow == 1) {
                config.graphRightAxis = Ds1Config.stepGraphAxis(config.graphRightAxis, step);
            } else if (settingsRow == 2) {
                config.graphGridLinesEnabled = !config.graphGridLinesEnabled;
            } else if (settingsRow == 3) {
                config.graphKnockLineEnabled = !config.graphKnockLineEnabled;
            } else if (settingsRow == 4) {
                config.graphKnockLineDeg = Math.round(clampDouble(config.graphKnockLineDeg + step * 0.5, 1.0, 6.0) * 2.0) / 2.0;
            } else if (settingsRow == 5) {
                config.graphLamZoneEnabled = !config.graphLamZoneEnabled;
            } else if (settingsRow == 6) {
                config.graphLamMin = Math.round(clampDouble(config.graphLamMin + step * 0.01, 0.65, 1.03) * 100.0) / 100.0;
                if (config.graphLamMin > config.graphLamMax - 0.02) {
                    config.graphLamMax = Math.round(clampDouble(config.graphLamMin + 0.02, 0.67, 1.05) * 100.0) / 100.0;
                }
            } else if (settingsRow == 7) {
                config.graphLamMax = Math.round(clampDouble(config.graphLamMax + step * 0.01, 0.67, 1.05) * 100.0) / 100.0;
                if (config.graphLamMax < config.graphLamMin + 0.02) {
                    config.graphLamMin = Math.round(clampDouble(config.graphLamMax - 0.02, 0.65, 1.03) * 100.0) / 100.0;
                }
            } else if (settingsRow == 8) {
                config.autoResumeLogOnWot = !config.autoResumeLogOnWot;
            }
            requestConfigSave(debounceSave);
            return;
        }
    }

    private void launchAsyncCsvExport(final boolean isAutoWot) {
        synchronized (exportTriggerLock) {
            if (exportInFlight || logger.isExporting()) {
                if (!isAutoWot) {
                    setExportMsg("Export already in progress...");
                }
                return;
            }
            exportInFlight = true;
        }
        if (!isAutoWot) {
            setExportMsg("Saving CSV (" + logger.getRows() + " rows)...");
        }
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    String savedFn = isAutoWot ? logger.saveAutoWotCsv() : logger.saveExplicitCsv();
                    if (savedFn != null && savedFn.length() > 0) {
                        httpServer.setOverrideLogDir(logger.getActiveOrResolvedDirPath());
                        refreshCsvCacheOnly();
                        int sep = Math.max(savedFn.lastIndexOf('/'), savedFn.lastIndexOf('\\'));
                        String shortNm = (sep >= 0) ? savedFn.substring(sep + 1) : savedFn;
                        try { Ds1HwgRenderer.diag("CSV_SAVE_OK " + (isAutoWot ? "WOT " : "MAN ") + shortNm + " rows=" + logger.getLastExportedRows() + " ms=" + logger.getLastExportDurationMs()); } catch (Throwable ignored) {}
                        if (isAutoWot) {
                            setExportMsg("Auto-saved WOT -> " + shortNm);
                        } else {
                            long savedRows = logger.getLastExportedRows();
                            if (savedRows <= 0L) savedRows = logger.getRows();
                            setExportMsg("Saved " + savedRows + " rows -> " + shortNm);
                        }
                    } else if (!isAutoWot) {
                        String err = logger.getLastError();
                        try { Ds1HwgRenderer.diag("CSV_SAVE_NULL MAN err=" + ((err != null && err.length() > 0) ? err : "none")); } catch (Throwable ignored) {}
                        setExportMsg((err != null && err.length() > 0) ? err : "Save CSV failed");
                    } else {
                        String err = logger.getLastError();
                        try { Ds1HwgRenderer.diag("CSV_SAVE_NULL WOT err=" + ((err != null && err.length() > 0) ? err : "none")); } catch (Throwable ignored) {}
                        if (err != null && err.length() > 0) {
                            setExportMsg("Auto-WOT failed: " + err);
                        }
                    }
                } finally {
                    synchronized (exportTriggerLock) {
                        exportInFlight = false;
                    }
                }
            }
        }, "a8d4-log-export");
        int prio = Math.max(Thread.MIN_PRIORITY, Thread.NORM_PRIORITY - 1);
        t.setPriority(prio);
        t.setDaemon(true);
        t.start();
    }

    public static String[] getMapPresets() { return MAP_PRESETS; }
    public static String getSpellerChars() { return SPELLER_CHARS; }

    private static int clampStep(int val, int min, int max) {
        if (val < min) return min;
        if (val > max) return max;
        return val;
    }

    private static double clampDouble(double val, double min, double max) {
        if (val < min) return min;
        if (val > max) return max;
        return val;
    }

    private static double stepOptional(double cur, int step, double min, double max, double inc) {
        if (cur <= 0.0) return step > 0 ? min : max;
        double next = Math.round((cur + step * inc) / inc) * inc;
        if (next < min || next > max) return 0.0; // OFF
        return next;
    }

    private static int wrap(int idx, int count) {
        if (count <= 0) return 0;
        int m = idx % count;
        return m < 0 ? (m + count) : m;
    }

    private static double zeroIfNaN(double v) {
        return Double.isNaN(v) ? 0.0 : v;
    }
}
