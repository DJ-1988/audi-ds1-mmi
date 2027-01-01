package com.a8d4.ds1;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.Socket;
import java.util.Enumeration;
import java.util.Hashtable;
import java.util.Random;
import java.util.Vector;

/**
 * Strict 5-state DS1 Connection Manager honoring the single-client DS1 session limit.
 * States:
 *   0 = DISCONNECTED
 *   1 = CONNECTING
 *   2 = CONNECTED_STREAMING
 *   3 = PAUSED_RELEASED   ("DS1 Released - Ready for Browser/Phone Tune Upload")
 *   4 = ERROR
 *
 * Java 1.4 / IBM J9 2.3 compatible.
 */
public final class Ds1State {
    public static final int STATE_DISCONNECTED = 0;
    public static final int STATE_CONNECTING = 1;
    public static final int STATE_CONNECTED_STREAMING = 2;
    public static final int STATE_PAUSED_RELEASED = 3;
    public static final int STATE_ERROR = 4;

    private final Ds1Config config;
    private final Ds1Logger logger;

    private volatile int state = STATE_DISCONNECTED;
    private volatile String statusDetail = "Disconnected";
    private volatile String lastError = "";
    private volatile String ecuInfo = "";
    private volatile long lastPacketAtMs = 0L;
    private volatile long lastWsRxAtMs = 0L;
    private volatile long lastDs2StartAtMs = 0L;
    private volatile boolean ds2StreamStopped = false;
    private volatile int packetsPerSec = 0;

    private volatile int sessionGen = 0;
    private volatile Socket activeSocket;
    private Socket probedReadySocket = null;
    private String probedReadyHost = null;
    private int probedReadyPort = 0;
    private long probedReadyAtMs = 0L;
    private boolean probedReadyAsync = false;
    private final Object probedSockLock = new Object();
    private Thread workerThread;
    private volatile String pendingCommand = null;
    private volatile boolean userPausedLog = false;

    // Real-time zero-allocation WOT DS1 MAP Failover state (V6.35 tuner-hardened)
    public static final long FAILOVER_BANNER_MS = 10000L;
    public static final double FAILOVER_PEDAL_MIN_PCT = 88.0;
    public static final double FAILOVER_BOOST_FALLBACK_PSI = 4.5;
    public static final long FAILOVER_FUEL_SETTLE_MS = 450L;
    public static final long FAILOVER_GATE_HYST_MS = 150L;
    public static final long FAILOVER_STALE_MS = 500L;
    public static final long FAILOVER_INST_DEBOUNCE_MS = 85L; // 85 ms + >=2 fresh source-raster packets handles 10 Hz jitter (91-110 ms) without slipping to 200 ms
    public static final int FAILOVER_INST_MIN_FRAMES = 2;
    public static final double FAILOVER_LPFP_SANITY_BAR = 0.5;
    public static final double FAILOVER_LPFP_LIVE_LATCH_BAR = 1.5;
    public static final double FAILOVER_HPFP_SANITY_MPA = 1.0;
    public static final double FAILOVER_HPFP_LIVE_LATCH_MPA = 1.5;
    public static final double FAILOVER_HPFP_ARM_TARGET_MPA = 10.0;
    private long foLastEvalMs = 0L;
    private boolean foBaseGateActive = false;
    private long foBaseGateDwellMs = 0L;
    private long foLastOnGateMs = 0L;
    private long foBaseGateLostMs = 0L;
    private boolean foKnockTimedActive = false;
    private long foKnockHoldMs = 0L;
    private long foKnockLastMs = 0L;
    private long foKnockInstSinceMs = 0L;
    private int foKnockInstFrames = 0;
    private boolean foLpfpTimedActive = false;
    private long foLpfpHoldMs = 0L;
    private long foLpfpLastMs = 0L;
    private long foLpfpInstSinceMs = 0L;
    private int foLpfpInstFrames = 0;
    private boolean foHpfpTimedActive = false;
    private long foHpfpHoldMs = 0L;
    private long foHpfpLastMs = 0L;
    private long foHpfpInstSinceMs = 0L;
    private int foHpfpInstFrames = 0;
    public static final int FAILOVER_MAX_SENDS = 3;
    public static final long FAILOVER_RETRY_INTERVAL_MS = 250L;
    private volatile boolean foSeenLiveLpfp = false;
    private volatile boolean foSeenLiveHpfpB1 = false;
    private volatile boolean foSeenDualHpfp = false;
    private boolean foSawFreshHpfpActual = false;
    private int foRetryRemaining = 0;
    private long foRetryNextMs = 0L;
    private volatile int foResetEpoch = 0;
    private int foSeenResetEpoch = 0;
    private volatile boolean failoverLatched = false;
    private volatile String lastFailoverReason = "";
    private volatile long lastFailoverAtMs = 0L;
    private volatile int lastFailoverFromMap = -1;
    private volatile int lastFailoverToMap = -1;
    private volatile int failoverSeq = 0;
    private volatile String activeHost = null;
    private volatile int activePort = 0;
    private int scanAttemptCount = 0;
    private volatile int failStreak = 0;
    private volatile boolean standbySuspended = false;
    private volatile int standbyFailCount = 0;
    private volatile boolean systemHoldHint = false;
    private volatile long lastSystemHoldAtMs = 0L;
    private volatile boolean pendingShutoffSleep = false;
    private volatile boolean shutoffSilenceActive = false;
    private volatile long wakeSettleUntilMs = 0L;
    private static final long WAKE_SETTLE_MS = 8000L;
    private volatile long lastGpsWakeMs = 0L;
    private final Object reconnectSleepLock = new Object();
    private volatile String lastFailArpSig = "";

    // Live DS1 VER / DIR / SIG hardware & flash metadata
    public static final class DirEntry {
        public final String path;
        public final long size;
        public final String info;

        public DirEntry(String path, long size, String info) {
            this.path = path != null ? path : "";
            this.size = size;
            this.info = info != null ? info : "";
        }
    }

    private volatile String verObdFirm = "";
    private volatile String verObdWorm = "";
    private volatile String verVin = "";
    private volatile String verEcuTxt = "";
    private volatile int verEcuStatus = Integer.MIN_VALUE;
    private volatile int verSeq = 0;
    private volatile String cachedCsvStatusLine = "DS1 firmware:unknown,,VAG MED17_1_1,Unknown,Last flash:Pending VER";
    private volatile long dirFreeBytes = -1L;
    private volatile long dirTotalBytes = -1L;
    private volatile DirEntry[] dirEntries = new DirEntry[0];
    private volatile int dirSeq = 0;
    private volatile String[] discoveredEcus = new String[0];
    private volatile String discoveredDtcReadPath = "";
    private volatile String discoveredDtcClearPath = "";
    private volatile String discoveredCalFlashPath = "";
    private volatile boolean wsConnected = false;
    private volatile int wsConnectedGen = 0;
    private volatile String sigSsid = "";
    private volatile String sigIp = "";
    private volatile int sigRssi = Integer.MIN_VALUE;
    private volatile boolean pendingDirRefresh = false;

    // DTC Read/Clear & Calibration-Only Flash state machine (engine OFF + battery >= 12.0V)
    public static final int ECU_OP_IDLE = 0;
    public static final int ECU_OP_DTC_READ_STOP = 1;
    public static final int ECU_OP_DTC_READ_RUN = 2;
    public static final int ECU_OP_DTC_CLEAR_STOP = 3;
    public static final int ECU_OP_DTC_CLEAR_RUN = 4;

    public static final int CAL_IDLE = 0;
    public static final int CAL_STOPPING_DS2 = 1;
    public static final int CAL_STARTING = 2;
    public static final int CAL_PROMPT_CONFIRM = 3;
    public static final int CAL_PROMPT_FAULTS = 4;
    public static final int CAL_FLASHING = 5;
    public static final int CAL_WAIT_IGN_OFF = 6;
    public static final int CAL_WAIT_CLEAR_DTCS = 8;
    public static final int CAL_CLEARING_DTCS = 9;
    public static final int CAL_DONE = 10;
    public static final int CAL_ERROR = 11;

    private final Object ecuOpLock = new Object();
    private volatile int ecuOpState = ECU_OP_IDLE;
    private boolean ecuOpSentStop = false;
    private long ecuOpStopSentAtMs = 0L;
    private long ecuOpStartedAtMs = 0L;
    private volatile String ecuOpPendingTx = null;
    private final Vector ecuStarLines = new Vector();
    private volatile String[] lastDtcLines = new String[0];
    private volatile String lastDtcSummary = "";
    private volatile int dtcOpSeq = 0;

    private volatile int calFlashStage = CAL_IDLE;
    private boolean calStopSent = false;
    private long calStopSentAtMs = 0L;
    private long calStageSinceMs = 0L;
    private String calPendingTunePath = "";
    private String calPromptText = "";
    private String calStatusDetail = "";
    private String calFaultCodes = "";
    private boolean calSawFaultBanner = false;
    private int calFlashCurKb = 0;
    private int calFlashTotalKb = 0;
    private boolean calFlashSawComplete = false;
    private volatile int calFlashSeq = 0;
    private volatile boolean uploadPauseActive = false;

    private volatile Ds1Protocol.Channel[] channels;
    private volatile Hashtable channelIndex;
    private volatile Ds1Protocol.ChannelRefs channelRefs;
    private final byte[][] rasters = new byte[8][];
    private final Ds1Protocol.TelemetryFrame latest = new Ds1Protocol.TelemetryFrame();
    private final Ds1Protocol.TelemetryFrame decodeScratch = new Ds1Protocol.TelemetryFrame();
    private final Ds1DynoTracker dynoTracker = new Ds1DynoTracker();
    private volatile double externalGpsSpeedMph = Double.NaN;
    private volatile long externalGpsAtMs = 0L;
    private volatile boolean externalGpsSignalGood = true;

    // DS1 SIG sensor auto-detection & validated DIR manual ethanol write state machine
    public static final int ETH_OP_IDLE = 0;
    public static final int ETH_OP_STOPPING_DS2 = 1;
    public static final int ETH_OP_WAIT_STOP = 2;
    public static final int ETH_OP_WAIT_PROMPT = 3;
    public static final int ETH_OP_WAIT_DONE = 4;

    private volatile boolean sigReceived = false;
    private volatile int sigEths = -1;
    private volatile int sigFs = -100;
    private volatile int sigEthv = 0;
    private volatile String ethanolManualScriptPath = null;
    private final Object ethanolOpLock = new Object();
    private volatile int ethanolOpState = ETH_OP_IDLE;
    private int ethanolTargetPct = 10;
    private String ethanolRunPath = null;
    private long ethanolOpStartedAtMs = 0L;
    private long ethanolStopSentAtMs = 0L;
    private volatile String ethanolPendingTx = null;
    private boolean ethanolOpFailed = false;
    private String ethanolOpDetail = "";
    private volatile int ethanolOpDoneSeq = 0;
    private volatile String ethanolOpLastResult = "";
    private volatile boolean ethanolOpLastOk = false;

    // ECU-native Bosch MRESLC Launch Torque Reserve + TCU Torque-Limit Release (DS1 :9997 Bank 1 RAM, zero live bank toggle)
    // Frame 1: Tra_swtTrqPrtInCAN_C @ 0x803D7546 (uint8, 0=Off/Flash or 48..70 = 480..700 Nm; raw 1 and 2..47 STRICTLY FORBIDDEN).
    // Frame 2: MRESLC Maps 0..3 Gas+Eth @ 0x803E7B28..0x803E7B37 (8x int16 LE, raw = Nm * 10; Maps 4..9 untouched at 0.0 Nm).
    public static final int LC_ADDR_TRA_TRQ_UNLOCK = 0x803D7546;
    public static final int LC_ADDR_MRESLC_MAPS_0_3 = 0x803E7B28;
    public static final int LC_MRESLC_ELEMS = 8;
    public static final double LC_BOSCH_BRAKE_GATE_MPA = 1.1;
    public static final double LC_BOSCH_COOLANT_GATE_F = 141.7;
    public static final double LC_BOSCH_SPEED_GATE_MPH = 1.37;
    public static final double LC_GEAR_OIL_GATE_F = 130.0;
    public static final double LC_GEAR_OIL_COLD_REVERT_F = 125.0;
    public static final double LC_GEAR_OIL_MAX_F = 220.0;
    public static final double LC_GEAR_OIL_HOT_REARM_F = 210.0;
    public static final int LC_TEMP_COLD = -1;
    public static final int LC_TEMP_OK = 0;
    public static final int LC_TEMP_HOT = 1;
    public static final double LC_IDLE_SPEED_MAX_MPH = 0.5;
    public static final long LC_AUTO_IDLE_HOLD_MS = 300L;
    public static final long LC_AUTO_CONNECT_SETTLE_MS = 10000L;
    public static final long LC_DS2STOP_SETTLE_MS = 600L;
    public static final long LC_RTCONN_TIMEOUT_MS = 3500L;
    public static final int LC_AUTO_MAX_ATTEMPTS = 3;
    public static final long LC_AUTO_RETRY_COOLDOWN_MS = 15000L;
    public static final double LC_MANUAL_STAGE_MIN_RPM = 1800.0;
    public static final double LC_MANUAL_STAGE_MAX_MPH = 2.0;
    public static final double LC_MANUAL_LAUNCH_MPH = 8.0;
    public static final double LC_MANUAL_DRIVE_OFF_MPH = 10.0;
    public static final long LC_MANUAL_STAGE_GRACE_MS = 5000L;
    public static final long LC_MANUAL_REVERT_HOLD_MS = 2000L;
    public static final long LC_MANUAL_DONE_DISPLAY_MS = 5000L;

    public static final int LC_OP_IDLE = 0;
    public static final int LC_OP_APPLY_STOP_DS2 = 1;
    public static final int LC_OP_APPLY_RTCONN = 2;
    public static final int LC_OP_APPLY_WRITE = 3;
    public static final int LC_OP_APPLY_ACTIVATE = 4;
    public static final int LC_OP_APPLY_RESUME = 5;
    public static final int LC_OP_REVERT_STOP_DS2 = 6;
    public static final int LC_OP_REVERT_SEND = 7;
    public static final int LC_OP_REVERT_RESUME = 8;

    private final Object launchLock = new Object();
    private volatile int launchOpState = LC_OP_IDLE;
    private long launchOpStepAtMs = 0L;
    private boolean launchOpSawError = false;
    private boolean launchOpSawPermError = false;
    private boolean launchOpSawReply = false;
    private int launchPendingUnlockNm = Ds1Config.DEFAULT_LAUNCH_UNLOCK_NM;
    private int launchPendingNm = Ds1Config.DEFAULT_LAUNCH_BOOST_NM;
    private int launchWriteSuccessCount = 0;
    private int launchExpectedWrites = 0;
    private int launchStatBank = -1;
    private int launchStatFreeBytes = -1;
    private long launchWriteStartMs = 0L;
    private static final long LC_AUTO_REVERT_RETRY_COOLDOWN_MS = 30000L;
    private int launchRevertRetryCount = 0;
    private long launchAutoRevertNextRetryAtMs = 0L;

    private volatile boolean launchBank1Active = false;
    private volatile boolean launchAwaitingDs2Resume = false;
    private volatile boolean launchDs2SawWheel = false;
    private volatile long launchDs2ResumeFirstPktMs = 0L;
    private volatile long launchDs2ResumeStartedAtMs = 0L;
    private volatile int launchDs2ResumeRetryCount = 0;
    private volatile int launchActiveUnlockNm = -1;
    private volatile int launchActiveNm = -1;
    private volatile String launchLastRtReply = "";
    private volatile String launchLastEvent = "Standby";
    private volatile String launchLastError = "";
    private volatile int launchSeq = 0;
    private volatile boolean launchEcuSupported = false;
    private volatile boolean launchAutoAttemptedThisSession = false;
    private volatile boolean launchAutoFailedThisSession = false;
    private volatile boolean launchAutoWaitingForIdle = false;
    private volatile boolean launchCurrentOpIsAuto = false;
    private volatile long launchStreamingStartedAtMs = 0L;
    private volatile int launchAutoAttemptCount = 0;
    private volatile long launchAutoNextRetryAtMs = 0L;
    private volatile long launchIdleHoldStartMs = 0L;
    private volatile boolean launchManualStaged = false;
    private volatile long launchManualStagedAtMs = 0L;
    private volatile boolean launchManualRevertPending = false;
    private volatile boolean launchManualSilentDisarm = false;
    private volatile long launchManualRevertHoldStartMs = 0L;
    private volatile long launchManualRevertArmedAtMs = 0L;
    private volatile long launchManualRevertArmedWallMs = 0L;
    private volatile boolean launchAutoHotCooldown = false;
    private volatile long launchAutoTempRevertHoldStartMs = 0L;

    private static final int RPM_HIST_SIZE = 12;
    private final double[] rpmHistVal = new double[RPM_HIST_SIZE];
    private final long[] rpmHistTs = new long[RPM_HIST_SIZE];
    private int rpmHistHead = 0;
    private int rpmHistCount = 0;
    private int rpmHistLastGear = -1;
    private volatile double smoothedRpmRate = 0.0;
    private volatile double fastRpm = Double.NaN;
    private volatile long fastRpmWallMs = 0L;

    public double getFastRpm() { return fastRpm; }
    public long getFastRpmWallMs() { return fastRpmWallMs; }

    public synchronized void resetRpmRateTracker() {
        rpmHistHead = 0;
        rpmHistCount = 0;
        rpmHistLastGear = -1;
        smoothedRpmRate = 0.0;
        fastRpm = Double.NaN;
        fastRpmWallMs = 0L;
    }

    public synchronized double updateRpmRateSample(double rpm, int gear, long tsMs) {
        if (Double.isNaN(rpm) || rpm < 500.0) {
            rpmHistHead = 0;
            rpmHistCount = 0;
            rpmHistLastGear = -1;
            smoothedRpmRate = 0.0;
            return 0.0;
        }
        if (gear > 0 && rpmHistLastGear > 0 && gear != rpmHistLastGear) {
            rpmHistHead = 0;
            rpmHistCount = 0;
            smoothedRpmRate = 0.0;
        }
        if (gear > 0) {
            rpmHistLastGear = gear;
        }
        if (rpmHistCount > 0) {
            long lastTs = rpmHistTs[(rpmHistHead - 1 + RPM_HIST_SIZE) % RPM_HIST_SIZE];
            long gap = tsMs - lastTs;
            if (gap < 0L || gap > 500L) {
                rpmHistHead = 0;
                rpmHistCount = 0;
                smoothedRpmRate = 0.0;
            } else if (gap == 0L) {
                return smoothedRpmRate;
            }
        }
        int bestIdx = -1;
        long bestErr = 1000000L;
        int fallbackIdx = -1;
        long fallbackBestDt = -1L;
        for (int i = 0; i < rpmHistCount; i++) {
            int idx = (rpmHistHead - 1 - i + RPM_HIST_SIZE) % RPM_HIST_SIZE;
            long dtMs = tsMs - rpmHistTs[idx];
            if (dtMs >= 70L && dtMs <= 180L) {
                long err = Math.abs(dtMs - 100L);
                if (err < bestErr) {
                    bestErr = err;
                    bestIdx = idx;
                }
            } else if (dtMs >= 30L && dtMs < 70L && dtMs > fallbackBestDt) {
                fallbackBestDt = dtMs;
                fallbackIdx = idx;
            }
        }
        int chosen = (bestIdx >= 0) ? bestIdx : fallbackIdx;
        if (chosen >= 0) {
            long dtMs = tsMs - rpmHistTs[chosen];
            double rawRate = (rpm - rpmHistVal[chosen]) / (dtMs / 1000.0);
            if (rawRate > 6000.0) rawRate = 6000.0;
            if (rawRate < -6000.0) rawRate = -6000.0;
            if (rawRate <= 0.0) {
                smoothedRpmRate = Math.min(0.0, smoothedRpmRate * 0.5 + rawRate * 0.5);
            } else {
                smoothedRpmRate = (smoothedRpmRate <= 0.0)
                        ? rawRate
                        : (smoothedRpmRate * 0.35 + rawRate * 0.65);
            }
        }
        rpmHistVal[rpmHistHead] = rpm;
        rpmHistTs[rpmHistHead] = tsMs;
        rpmHistHead = (rpmHistHead + 1) % RPM_HIST_SIZE;
        if (rpmHistCount < RPM_HIST_SIZE) {
            rpmHistCount++;
        }
        return smoothedRpmRate;
    }

    public Ds1State(Ds1Config config, Ds1Logger logger) {
        this.config = config;
        this.logger = logger;
        if (config != null) {
            dynoTracker.setFullTotalWeightLb(config.dynoFullWeightLb);
        }
    }

    public Ds1DynoTracker getDynoTracker() { return dynoTracker; }

    public void setExternalGpsSignalGood(boolean good) {
        boolean prev = this.externalGpsSignalGood;
        this.externalGpsSignalGood = good;
        if (prev && !good && !dynoTracker.isPullUsingGps()) {
            synchronized (this) {
                if (!Double.isNaN(latest.rawWheelSpeedMph)) {
                    double tf = (config != null) ? Ds1Config.clampTireFactor(config.tireCircFactor) : 1.0;
                    latest.speedMph = latest.rawWheelSpeedMph * tf;
                }
            }
        }
    }

    public boolean isExternalGpsSignalGood() {
        return externalGpsSignalGood;
    }

    public void setExternalGpsSpeed(double gpsMph, long nowMs) {
        if (Double.isNaN(gpsMph) || gpsMph < 0.0) return;
        this.externalGpsSpeedMph = gpsMph;
        this.externalGpsAtMs = nowMs > 0L ? nowMs : System.currentTimeMillis();
        if ((externalGpsSignalGood || dynoTracker.isPullUsingGps())
                && (config == null || Ds1Config.CHRONO_SRC_AUTO.equals(config.chronoSpeedSource))) {
            synchronized (this) {
                latest.speedMph = gpsMph;
            }
        }
        if (externalGpsSignalGood && gpsMph >= 2.0 && (systemHoldHint || shutoffSilenceActive)
                && state != STATE_CONNECTED_STREAMING && !standbySuspended) {
            if (shutoffSilenceActive) {
                exitShutoffSilence("GPS_MOVE", false);
            } else {
                long wakeNow = nowMs > 0L ? nowMs : System.currentTimeMillis();
                if (lastGpsWakeMs == 0L || (wakeNow - lastGpsWakeMs) >= 5000L) {
                    lastGpsWakeMs = wakeNow;
                    notifyCarWake();
                }
            }
        }
    }

    public void clearExternalGpsSpeed() {
        this.externalGpsSpeedMph = Double.NaN;
        this.externalGpsAtMs = 0L;
        this.externalGpsSignalGood = true;
        synchronized (this) {
            if (!Double.isNaN(latest.rawWheelSpeedMph)) {
                double tf = (config != null) ? Ds1Config.clampTireFactor(config.tireCircFactor) : 1.0;
                latest.speedMph = latest.rawWheelSpeedMph * tf;
            } else {
                latest.speedMph = Double.NaN;
            }
        }
    }

    public int getState() { return state; }
    public String getStatusDetail() { return statusDetail; }
    public String getLastError() { return lastError; }
    public String getEcuInfo() { return ecuInfo; }
    public String getVerObdFirm() { return verObdFirm; }
    public String getVerObdWorm() { return verObdWorm; }
    public String getVerVin() { return verVin; }
    public String getVerEcuTxt() { return verEcuTxt; }
    public int getVerEcuStatus() { return verEcuStatus; }
    public int getVerSeq() { return verSeq; }
    public long getDirFreeBytes() { return dirFreeBytes; }
    public long getDirTotalBytes() { return dirTotalBytes; }
    public DirEntry[] getDirEntries() { return dirEntries; }
    public int getDirSeq() { return dirSeq; }
    public String[] getDiscoveredEcus() { return discoveredEcus; }
    public String getDiscoveredDtcReadPath() { return discoveredDtcReadPath; }
    public String getDiscoveredDtcClearPath() { return discoveredDtcClearPath; }
    public String getDiscoveredCalFlashPath() { return discoveredCalFlashPath; }
    public boolean isWsConnected() { return wsConnected; }
    public int getEcuOpState() { return ecuOpState; }
    public String[] getLastDtcLines() { return lastDtcLines; }
    public String getLastDtcSummary() { return lastDtcSummary; }
    public int getDtcOpSeq() { return dtcOpSeq; }
    public int getCalFlashStage() { return calFlashStage; }
    public int getCalFlashSeq() { return calFlashSeq; }
    public String getCalPendingTunePath() { return calPendingTunePath; }
    public String getCalPromptText() { return calPromptText; }
    public String getCalStatusDetail() { return calStatusDetail; }
    public String getCalFaultCodes() { return calFaultCodes; }
    public int getCalFlashCurKb() { return calFlashCurKb; }
    public int getCalFlashTotalKb() { return calFlashTotalKb; }
    public String getActiveDs1Host() {
        if (activeHost != null && activeHost.length() > 0) return activeHost;
        if (sigIp != null && sigIp.length() > 0) return sigIp;
        if (config != null && config.ds1Host != null && config.ds1Host.length() > 0) return config.ds1Host;
        return "192.168.4.1";
    }
    public boolean isEcuOpHoldingTelemetry() {
        return ecuOpState != ECU_OP_IDLE || calFlashStage != CAL_IDLE || uploadPauseActive
                || launchOpState != LC_OP_IDLE;
    }
    public String getSigSsid() { return sigSsid; }
    public String getSigIp() { return sigIp; }
    public int getSigRssi() { return sigRssi; }
    public int getPacketsPerSec() { return packetsPerSec; }
    public Ds1Protocol.Channel[] getChannels() { return channels; }
    public String getActiveHost() { return activeHost; }
    public int getActivePort() { return activePort; }
    public String getActiveEndpoint() {
        return (activeHost != null && activeHost.length() > 0 && activePort > 0)
                ? (activeHost + ":" + activePort)
                : "";
    }

    public long getLastPacketAgeMs() {
        long t = lastPacketAtMs;
        return t <= 0L ? -1L : (System.currentTimeMillis() - t);
    }

    public synchronized Ds1Protocol.TelemetryFrame snapshot() {
        Ds1Protocol.TelemetryFrame copy = new Ds1Protocol.TelemetryFrame();
        copyLatestTelemetryInto(copy);
        return copy;
    }

    /** Copies the latest telemetry fields into a caller-owned frame without heap allocation. */
    public synchronized void copyLatestTelemetryInto(Ds1Protocol.TelemetryFrame copy) {
        Ds1Protocol.copyFrame(latest, copy);
    }

    public String getStateName() {
        switch (state) {
            case STATE_DISCONNECTED: return "DISCONNECTED";
            case STATE_CONNECTING: return "CONNECTING";
            case STATE_CONNECTED_STREAMING: return "CONNECTED (STREAMING)";
            case STATE_PAUSED_RELEASED: return "PAUSED/RELEASED";
            case STATE_ERROR: return "ERROR";
            default: return "UNKNOWN";
        }
    }

    /** Connect or resume streaming from DISCONNECTED / PAUSED_RELEASED / ERROR. */
    public synchronized void connect() {
        boolean wasSilent = shutoffSilenceActive;
        boolean hadSettle = (wakeSettleUntilMs > 0L);
        shutoffSilenceActive = false;
        wakeSettleUntilMs = 0L;
        systemHoldHint = false;
        pendingShutoffSleep = false;
        lastGpsWakeMs = 0L;
        if (state == STATE_CONNECTING || state == STATE_CONNECTED_STREAMING) {
            if ((wasSilent || hadSettle) && state == STATE_CONNECTING) {
                synchronized (reconnectSleepLock) {
                    reconnectSleepLock.notifyAll();
                }
            }
            return;
        }
        final int gen = ++sessionGen;
        userPausedLog = false;
        scanAttemptCount = 0;
        lastError = "";
        state = STATE_CONNECTING;
        statusDetail = "Connecting to DS1...";
        workerThread = new Thread(new Runnable() {
            public void run() { runSessionLoop(gen); }
        }, "a8d4-ds1-conn");
        workerThread.setPriority(Thread.NORM_PRIORITY);
        workerThread.setDaemon(true);
        workerThread.start();
    }

    public void setStandbySuspended(boolean suspended) {
        if (suspended) {
            boolean risingEdge = !standbySuspended;
            standbySuspended = true;
            if (risingEdge) {
                synchronized (launchLock) {
                    launchIdleHoldStartMs = 0L;
                    launchAutoTempRevertHoldStartMs = 0L;
                    launchManualRevertHoldStartMs = 0L;
                }
            }
        } else {
            boolean was = standbySuspended;
            standbySuspended = false;
            standbyFailCount = 0;
            if (was) {
                if (shutoffSilenceActive) {
                    exitShutoffSilence("STANDBY_WAKE", true);
                } else {
                    failStreak = 0;
                    synchronized (reconnectSleepLock) {
                        reconnectSleepLock.notifyAll();
                    }
                }
            }
        }
    }

    public boolean isStandbySuspended() {
        return standbySuspended;
    }

    public boolean isShutoffSilenceActive() {
        return shutoffSilenceActive;
    }

    public long getWakeSettleUntilMs() {
        return wakeSettleUntilMs;
    }

    private boolean canEnterShutoffSilence() {
        return calFlashStage == CAL_IDLE && !isEcuOpHoldingTelemetry() && !isEthanolOpBusy();
    }

    private boolean isEngineStoppedForShutoff() {
        double rNow = !Double.isNaN(fastRpm) ? fastRpm : latest.rpm;
        double vNow = latest.speedMph;
        if (!Double.isNaN(vNow) && vNow >= 2.0) {
            return false;
        }
        if (Double.isNaN(rNow) || rNow < 450.0) {
            return true;
        }
        // ECU cut CAN/DS2 mid-spindown (e.g. frozen rpm=466..750 while parked at 0 mph):
        // treat engine as stopped once DS2 binary packets have been quiet >1200ms (respecting
        // post-ECU-op ds2start resume grace), or after disconnect once latest snapshot is >1200ms old.
        long now = System.currentTimeMillis();
        long pktTs = lastPacketAtMs;
        if (pktTs > 0L) {
            long refTs = (lastDs2StartAtMs > pktTs) ? lastDs2StartAtMs : pktTs;
            return (now - refTs) > 1200L;
        }
        if (latest.receivedAtMs > 0L && (!wsConnected || lastDs2StartAtMs > 0L)) {
            long refTs = (lastDs2StartAtMs > latest.receivedAtMs) ? lastDs2StartAtMs : latest.receivedAtMs;
            return (now - refTs) > 1200L;
        }
        return false;
    }

    /** Clears ignition-off radio silence; passive car wakes use an 8s settle delay while explicit user actions connect immediately. */
    public void exitShutoffSilence(String reason, boolean withSettle) {
        boolean wasSilent = shutoffSilenceActive;
        shutoffSilenceActive = false;
        systemHoldHint = false;
        pendingShutoffSleep = false;
        lastGpsWakeMs = 0L;
        failStreak = 0;
        if (wasSilent) {
            long delay = withSettle ? WAKE_SETTLE_MS : 0L;
            wakeSettleUntilMs = (delay > 0L) ? (System.currentTimeMillis() + delay) : 0L;
            diagThrottled("DS1_WAKE_RESUME reason=" + (reason != null ? reason : "wake") + " delayMs=" + delay);
        } else if (!withSettle) {
            wakeSettleUntilMs = 0L;
        }
        synchronized (reconnectSleepLock) {
            reconnectSleepLock.notifyAll();
        }
    }

    public void setSystemHoldHint(boolean active) {
        if (active) {
            boolean risingEdge = !systemHoldHint;
            if (risingEdge) {
                lastSystemHoldAtMs = System.currentTimeMillis();
                pendingShutoffSleep = true;
            }
            systemHoldHint = true;
            if (risingEdge) {
                synchronized (launchLock) {
                    launchIdleHoldStartMs = 0L;
                    launchAutoTempRevertHoldStartMs = 0L;
                    launchManualRevertHoldStartMs = 0L;
                }
            }
            if (!wsConnected && state != STATE_CONNECTED_STREAMING
                    && (state == STATE_CONNECTING || state == STATE_ERROR)
                    && canEnterShutoffSilence() && isEngineStoppedForShutoff()) {
                shutoffSilenceActive = true;
                wakeSettleUntilMs = 0L;
                diagThrottled("DS1_SHUTOFF_SILENCE");
                synchronized (reconnectSleepLock) {
                    reconnectSleepLock.notifyAll();
                }
            }
        } else {
            boolean was = systemHoldHint;
            systemHoldHint = false;
            pendingShutoffSleep = false;
            lastGpsWakeMs = 0L;
            if (was) {
                notifyCarWake();
            }
        }
    }

    public boolean isSystemHoldHint() {
        return systemHoldHint;
    }

    public void notifyCarWake() {
        failStreak = 0;
        synchronized (reconnectSleepLock) {
            reconnectSleepLock.notifyAll();
        }
    }

    /** Explicit Release DS1: drops active socket/session immediately so phone/laptop browser can upload tunes. */
    public void releaseForBrowser() {
        Socket oldSock;
        Socket oldProbe;
        Thread wt;
        int myGen;
        synchronized (this) {
            myGen = ++sessionGen;
            wsConnectedGen = 0;
            wsConnected = false;
            pendingCommand = null;
            lastPacketAtMs = 0L;
            lastWsRxAtMs = 0L;
            lastDs2StartAtMs = 0L;
            ds2StreamStopped = false;
            wt = workerThread;
            workerThread = null;
            oldSock = activeSocket;
            activeSocket = null;
            activeHost = null;
            activePort = 0;
            oldProbe = clearProbedSocket();
            fastRpm = Double.NaN;
            fastRpmWallMs = 0L;
            state = STATE_PAUSED_RELEASED;
            packetsPerSec = 0;
            shutoffSilenceActive = false;
            wakeSettleUntilMs = 0L;
            statusDetail = "DS1 Released - Ready for Browser/Phone Tune Upload";
        }
        if (wt != null) {
            try { wt.interrupt(); } catch (Throwable ignored) {}
        }
        synchronized (reconnectSleepLock) {
            reconnectSleepLock.notifyAll();
        }
        closeQuietSocket(oldSock);
        closeQuietSocket(oldProbe);
        if (isCurrentGen(myGen)) {
            teardownSessionBody("DS1 released for browser upload");
        }
    }

    /** Hard disconnect: drops active socket/session and returns to DISCONNECTED. */
    public void disconnect() {
        Socket oldSock;
        Socket oldProbe;
        Thread wt;
        int myGen;
        synchronized (this) {
            myGen = ++sessionGen;
            wsConnectedGen = 0;
            wsConnected = false;
            pendingCommand = null;
            lastPacketAtMs = 0L;
            lastWsRxAtMs = 0L;
            lastDs2StartAtMs = 0L;
            ds2StreamStopped = false;
            wt = workerThread;
            workerThread = null;
            oldSock = activeSocket;
            activeSocket = null;
            activeHost = null;
            activePort = 0;
            oldProbe = clearProbedSocket();
            fastRpm = Double.NaN;
            fastRpmWallMs = 0L;
            state = STATE_DISCONNECTED;
            packetsPerSec = 0;
            shutoffSilenceActive = false;
            wakeSettleUntilMs = 0L;
            statusDetail = "Disconnected";
        }
        if (wt != null) {
            try { wt.interrupt(); } catch (Throwable ignored) {}
        }
        synchronized (reconnectSleepLock) {
            reconnectSleepLock.notifyAll();
        }
        closeQuietSocket(oldSock);
        closeQuietSocket(oldProbe);
        if (isCurrentGen(myGen)) {
            teardownSessionBody("Disconnected");
        }
    }

    public synchronized void toggleConnectRelease() {
        if (shutoffSilenceActive && state != STATE_CONNECTED_STREAMING) {
            exitShutoffSilence("USER_TOGGLE", false);
            if (state == STATE_DISCONNECTED || state == STATE_PAUSED_RELEASED) {
                connect();
            }
            return;
        }
        if (state == STATE_CONNECTED_STREAMING || state == STATE_CONNECTING || state == STATE_ERROR) {
            releaseForBrowser();
        } else {
            connect();
        }
    }

    /** Forces an immediate fresh subnet/ARP scan and reconnect attempt. */
    public void rescan() {
        Socket oldSock;
        Socket oldProbe;
        int myGen;
        synchronized (this) {
            myGen = ++sessionGen;
            wsConnectedGen = 0;
            wsConnected = false;
            pendingCommand = null;
            lastPacketAtMs = 0L;
            lastWsRxAtMs = 0L;
            lastDs2StartAtMs = 0L;
            ds2StreamStopped = false;
            oldSock = activeSocket;
            activeSocket = null;
            activeHost = null;
            activePort = 0;
            oldProbe = clearProbedSocket();
            fastRpm = Double.NaN;
            fastRpmWallMs = 0L;
            state = STATE_DISCONNECTED;
            packetsPerSec = 0;
            scanAttemptCount = 0;
            failStreak = 0;
            shutoffSilenceActive = false;
            wakeSettleUntilMs = 0L;
            systemHoldHint = false;
            pendingShutoffSleep = false;
            lastGpsWakeMs = 0L;
        }
        synchronized (reconnectSleepLock) {
            reconnectSleepLock.notifyAll();
        }
        closeQuietSocket(oldSock);
        closeQuietSocket(oldProbe);
        if (isCurrentGen(myGen)) {
            teardownSessionBody("Rescanning DS1");
        }
        connect();
    }

    public void setUserPausedLog(boolean paused) { this.userPausedLog = paused; }
    public boolean isUserPausedLog() { return userPausedLog; }

    /**
     * Zero-delay Auto-Resume Logging on WOT: when enabled and logging/graph is currently
     * paused, clears userPausedLog on the very first WOT telemetry packet (~100 Hz) so no pull data is missed.
     */
    public boolean checkAutoResumeOnWot(double pedalPct) {
        if (userPausedLog && config != null && config.autoResumeLogOnWot
                && !Double.isNaN(pedalPct) && pedalPct >= Ds1Logger.AUTO_WOT_PEDAL_PCT) {
            userPausedLog = false;
            return true;
        }
        return false;
    }

    public boolean isFailoverLatched() { return failoverLatched; }
    public String getLastFailoverReason() { return lastFailoverReason; }
    public long getLastFailoverAtMs() { return lastFailoverAtMs; }
    public int getLastFailoverFromMap() { return lastFailoverFromMap; }
    public int getLastFailoverToMap() { return lastFailoverToMap; }
    public int getFailoverSeq() { return failoverSeq; }

    public String getActiveFailoverBanner(long nowMs) {
        String r = lastFailoverReason;
        long at = lastFailoverAtMs;
        if (r == null || r.length() == 0 || at <= 0L) return null;
        if (nowMs >= at && (nowMs - at) < FAILOVER_BANNER_MS) return r;
        return null;
    }

    private void resetFailoverInstantCounters() {
        foKnockInstSinceMs = 0L;
        foKnockInstFrames = 0;
        foLpfpInstSinceMs = 0L;
        foLpfpInstFrames = 0;
        foHpfpInstSinceMs = 0L;
        foHpfpInstFrames = 0;
    }

    private void resetFailoverFuelTimers() {
        foLpfpTimedActive = false;
        foLpfpHoldMs = 0L;
        foLpfpLastMs = 0L;
        foLpfpInstSinceMs = 0L;
        foLpfpInstFrames = 0;
        foHpfpTimedActive = false;
        foHpfpHoldMs = 0L;
        foHpfpLastMs = 0L;
        foHpfpInstSinceMs = 0L;
        foHpfpInstFrames = 0;
    }

    private void resetFailoverTimers() {
        foBaseGateActive = false;
        foBaseGateDwellMs = 0L;
        foLastOnGateMs = 0L;
        foBaseGateLostMs = 0L;
        foKnockTimedActive = false;
        foKnockHoldMs = 0L;
        foKnockLastMs = 0L;
        foKnockInstSinceMs = 0L;
        foKnockInstFrames = 0;
        resetFailoverFuelTimers();
    }

    private void resetRasterBuffers() {
        for (int i = 0; i < rasters.length; i++) {
            rasters[i] = null;
        }
        Ds1Protocol.resetFrame(decodeScratch);
    }

    public synchronized void clearFailoverLatch() {
        failoverLatched = false;
        foRetryRemaining = 0;
        foRetryNextMs = 0L;
        lastFailoverReason = "";
        lastFailoverAtMs = 0L;
        lastFailoverFromMap = -1;
        lastFailoverToMap = -1;
        foResetEpoch++;
        failoverSeq++;
    }

    public synchronized void resetFailoverSessionLatchesForTest() {
        foSeenLiveLpfp = false;
        foSeenLiveHpfpB1 = false;
        foSeenDualHpfp = false;
        foSawFreshHpfpActual = false;
        foRetryRemaining = 0;
        foRetryNextMs = 0L;
        foResetEpoch++;
    }

    public synchronized void resetFailoverDualBankForTest() {
        resetFailoverSessionLatchesForTest();
    }

    private static boolean isRasterFresh(Ds1Protocol.Channel ch, int updatedRasterMask) {
        if (ch == null || ch.raster < 0 || ch.raster >= 31) return true;
        return (updatedRasterMask & (1 << ch.raster)) != 0;
    }

    private static String foFixed1(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "--";
        long scaled = Math.round(v * 10.0);
        boolean neg = scaled < 0L;
        if (neg) scaled = -scaled;
        return (neg ? "-" : "") + (scaled / 10L) + "." + (scaled % 10L);
    }

    private String foFormatLpfp(double bar) {
        if (config != null && "psi".equalsIgnoreCase(config.fuelPressUnit)) {
            return Math.round(bar * 14.5037738) + "psi";
        }
        return foFixed1(bar) + "bar";
    }

    private String foFormatHpfp(double mpa) {
        if (config != null && "psi".equalsIgnoreCase(config.fuelPressUnit)) {
            return Math.round(mpa * 145.037738) + "psi";
        }
        if (config != null && "bar".equalsIgnoreCase(config.fuelPressUnit)) {
            return Math.round(mpa * 10.0) + "bar";
        }
        return foFixed1(mpa) + "MPa";
    }

    /**
     * Evaluates WOT-gated Knock, LPFP, and HPFP target-deficit failover rules with zero heap
     * allocation on the hot path. Returns true on the single frame that trips a map switch.
     */
    public boolean evaluateMapFailover(Ds1Protocol.TelemetryFrame f, long nowMs) {
        return evaluateMapFailover(f, nowMs, ~0);
    }

    /**
     * Multi-raster aware overload: only advances each channel's debounce/timed state when
     * its source raster was actually updated in updatedRasterMask, preventing 100 Hz fast
     * packets from re-counting a single glitched 10 Hz slow-raster packet.
     */
    public boolean evaluateMapFailover(Ds1Protocol.TelemetryFrame f, long nowMs, int updatedRasterMask) {
        int curEpoch = foResetEpoch;
        if (foSeenResetEpoch != curEpoch) {
            foSeenResetEpoch = curEpoch;
            resetFailoverTimers();
            foLastEvalMs = 0L;
        }
        int startEpoch = curEpoch;

        if (config == null || !config.mapFailoverEnabled || f == null || isEcuOpHoldingTelemetry()) {
            resetFailoverTimers();
            foLastEvalMs = 0L;
            return false;
        }
        // Stream freshness & inter-frame stall gap guard
        if (f.receivedAtMs > 0L && (nowMs < f.receivedAtMs - 1000L || (nowMs - f.receivedAtMs) >= FAILOVER_STALE_MS)) {
            resetFailoverTimers();
            foLastEvalMs = 0L;
            return false;
        }
        if (foLastEvalMs > 0L && (nowMs < foLastEvalMs || (nowMs - foLastEvalMs) >= FAILOVER_STALE_MS)) {
            resetFailoverTimers();
        }
        foLastEvalMs = nowMs;

        // Session-latched live fuel sensor flags (run even at idle; cleared only on disconnect / layout change)
        if (!Double.isNaN(f.lpfpBar) && f.lpfpBar > FAILOVER_LPFP_LIVE_LATCH_BAR) {
            foSeenLiveLpfp = true;
        }
        if (!Double.isNaN(f.hpfpB1Mpa) && f.hpfpB1Mpa > FAILOVER_HPFP_LIVE_LATCH_MPA) {
            foSeenLiveHpfpB1 = true;
        } else if (Double.isNaN(f.hpfpB1Mpa) && Double.isNaN(f.hpfpB2Mpa)
                && !Double.isNaN(f.hpfpMpa) && f.hpfpMpa > FAILOVER_HPFP_LIVE_LATCH_MPA) {
            foSeenLiveHpfpB1 = true;
        }
        if (!Double.isNaN(f.hpfpB2Mpa) && f.hpfpB2Mpa > FAILOVER_HPFP_LIVE_LATCH_MPA) {
            foSeenDualHpfp = true;
        }

        int target = Ds1Config.clampMapSlot(config.mapFailoverTarget);
        if (failoverLatched) {
            if (f.mapSlot == target) {
                if (foRetryRemaining > 0 || foRetryNextMs > 0L) {
                    synchronized (this) {
                        foRetryRemaining = 0;
                        foRetryNextMs = 0L;
                    }
                }
            } else if (f.mapSlot >= 0 && f.mapSlot != target) {
                if (lastFailoverAtMs > 0L && (nowMs - lastFailoverAtMs) >= 3000L) {
                    synchronized (this) {
                        failoverLatched = false;
                        foRetryRemaining = 0;
                        foRetryNextMs = 0L;
                        failoverSeq++;
                    }
                } else if (foRetryRemaining > 0 && foRetryNextMs > 0L && nowMs >= foRetryNextMs) {
                    int remLog = -1;
                    synchronized (this) {
                        if (foResetEpoch == startEpoch && failoverLatched && foRetryRemaining > 0
                                && pendingCommand == null) {
                            pendingCommand = "mapsw" + target;
                            foRetryRemaining--;
                            foRetryNextMs = (foRetryRemaining > 0) ? (nowMs + FAILOVER_RETRY_INTERVAL_MS) : 0L;
                            remLog = foRetryRemaining;
                        }
                    }
                    if (remLog >= 0) {
                        try {
                            com.a8d4.mmi.Ds1HwgRenderer.diag("MAP_FAILOVER_RETRY to=" + target + " rem=" + remLog);
                        } catch (Throwable ignored) {}
                    }
                }
            }
        }
        // Block unknown map slot (f.mapSlot < 0) so boot frames cannot fire MAP_FAILOVER from=-1
        if (failoverLatched || f.mapSlot < 0 || f.mapSlot == target) {
            resetFailoverTimers();
            return false;
        }

        // Universal Base Gate: pedal >= 88%, RPM >= failoverRpmMin, rl_w >= failoverLoadMinPct (fallback boost >= 4.5 psi)
        boolean pedalOk = (!Double.isNaN(f.pedalPct) && f.pedalPct >= FAILOVER_PEDAL_MIN_PCT);
        int rpmMin = Ds1Config.clampFailoverRpmMin(config.failoverRpmMin);
        boolean rpmOk = (!Double.isNaN(f.rpm) && f.rpm >= rpmMin);
        int loadMin = Ds1Config.clampFailoverLoadMinPct(config.failoverLoadMinPct);
        boolean loadOk = !Double.isNaN(f.loadPct)
                ? (f.loadPct >= loadMin)
                : (!Double.isNaN(f.boostPsi) && f.boostPsi >= FAILOVER_BOOST_FALLBACK_PSI);
        boolean baseGate = pedalOk && rpmOk && loadOk;

        // Active-dwell accumulation with 150 ms brief-drop pause (off-gate time never accumulates;
        // instant glitch counters always clear on off-gate so instant trips require contiguous on-gate frames)
        if (!baseGate) {
            resetFailoverInstantCounters();
            if (foBaseGateActive) {
                if (foBaseGateLostMs <= 0L) foBaseGateLostMs = nowMs;
                if ((nowMs - foBaseGateLostMs) > FAILOVER_GATE_HYST_MS) {
                    resetFailoverTimers();
                }
            } else {
                resetFailoverTimers();
            }
            return false;
        }
        if (foBaseGateLostMs > 0L) {
            if ((nowMs - foBaseGateLostMs) > FAILOVER_GATE_HYST_MS) {
                resetFailoverTimers();
            } else {
                foBaseGateLostMs = 0L;
                foLastOnGateMs = nowMs;
                if (foKnockTimedActive) foKnockLastMs = nowMs;
                if (foLpfpTimedActive) foLpfpLastMs = nowMs;
                if (foHpfpTimedActive) foHpfpLastMs = nowMs;
            }
        }
        if (!foBaseGateActive) {
            foBaseGateActive = true;
            foBaseGateDwellMs = 0L;
            foLastOnGateMs = nowMs;
        } else if (nowMs > foLastOnGateMs) {
            foBaseGateDwellMs += (nowMs - foLastOnGateMs);
            foLastOnGateMs = nowMs;
        }

        // 450 ms active-WOT tip-in settle delay for fuel channels only (0 ms extra blanking on Knock)
        boolean fuelGate = (foBaseGateDwellMs >= FAILOVER_FUEL_SETTLE_MS);
        if (!fuelGate) {
            resetFailoverFuelTimers();
        }

        Ds1Protocol.ChannelRefs refs = channelRefs;
        String tripDetail = null;

        // 1. Knock (dedicated failoverKnockSource, independent of gauge knockSource; 0 ms tip-in settle)
        boolean useAvg = Ds1Config.KNOCK_SRC_AVG.equals(Ds1Config.validKnockSource(config.failoverKnockSource));
        boolean knkFresh = true;
        if (refs != null) {
            if (useAvg && refs.wkrma != null) {
                knkFresh = isRasterFresh(refs.wkrma, updatedRasterMask);
            } else {
                boolean anyWkrv = false;
                boolean anyFresh = false;
                for (int ci = 0; ci < refs.wkrv.length; ci++) {
                    Ds1Protocol.Channel wc = refs.wkrv[ci];
                    if (wc != null) {
                        anyWkrv = true;
                        if (isRasterFresh(wc, updatedRasterMask)) anyFresh = true;
                    }
                }
                if (anyWkrv) knkFresh = anyFresh;
            }
        }
        boolean lpfpFresh = (refs == null || refs.pbkist_w == null) ? true : isRasterFresh(refs.pbkist_w, updatedRasterMask);
        boolean hasPrrohRef = (refs != null && (refs.prroh_w != null || refs.prroh2_w != null));
        boolean prrohUpdated = !hasPrrohRef
                || (refs.prroh_w != null && isRasterFresh(refs.prroh_w, updatedRasterMask))
                || (refs.prroh2_w != null && isRasterFresh(refs.prroh2_w, updatedRasterMask));
        boolean prsollUpdated = (refs == null || refs.prsoll_w == null) ? true : isRasterFresh(refs.prsoll_w, updatedRasterMask);
        if (prrohUpdated) {
            foSawFreshHpfpActual = true;
        }
        boolean hpfpFresh = prsollUpdated && foSawFreshHpfpActual;

        if (knkFresh) {
            double knkRaw = useAvg ? f.knockAvgDeg : f.knockWorstDeg;
            if (!Double.isNaN(knkRaw)) {
                double knk = Math.abs(knkRaw);
                double kInst = Ds1Config.clampFailoverThreshold(config.failoverKnockInstantDeg, 2.0, 12.0);
                double kTimed = Ds1Config.clampFailoverThreshold(config.failoverKnockTimedDeg, 1.5, 10.0);
                if (kInst > 0.0 && knk >= kInst) {
                    if (foKnockInstSinceMs <= 0L) {
                        foKnockInstSinceMs = nowMs;
                        foKnockInstFrames = 1;
                    } else {
                        foKnockInstFrames++;
                    }
                    if (foKnockInstFrames >= FAILOVER_INST_MIN_FRAMES
                            && (nowMs - foKnockInstSinceMs) >= FAILOVER_INST_DEBOUNCE_MS) {
                        tripDetail = (useAvg ? "KNK AVG " : "KNK ") + foFixed1(knk) + "deg INST";
                    }
                } else {
                    foKnockInstSinceMs = 0L;
                    foKnockInstFrames = 0;
                }
                if (tripDetail == null) {
                    if (kTimed > 0.0 && knk >= kTimed) {
                        if (!foKnockTimedActive) {
                            foKnockTimedActive = true;
                            foKnockHoldMs = 0L;
                            foKnockLastMs = nowMs;
                        } else if (nowMs > foKnockLastMs) {
                            foKnockHoldMs += (nowMs - foKnockLastMs);
                            foKnockLastMs = nowMs;
                        }
                        int holdMs = Ds1Config.clampFailoverTimeMs(config.failoverKnockTimeMs);
                        if (foKnockHoldMs >= holdMs) {
                            tripDetail = (useAvg ? "KNK AVG " : "KNK ") + foFixed1(knk) + "deg " + foFixed1(holdMs / 1000.0) + "s";
                        }
                    } else {
                        foKnockTimedActive = false;
                        foKnockHoldMs = 0L;
                        foKnockLastMs = 0L;
                    }
                }
            } else {
                foKnockTimedActive = false;
                foKnockHoldMs = 0L;
                foKnockLastMs = 0L;
                foKnockInstSinceMs = 0L;
                foKnockInstFrames = 0;
            }
        }

        // 2. LPFP absolute pressure (fuelGate + fresh raster + session-latched sanity so catastrophic failure trips)
        if (tripDetail == null && fuelGate && lpfpFresh) {
            boolean lpfpSane = !Double.isNaN(f.lpfpBar) && f.lpfpBar >= 0.0
                    && (f.lpfpBar > FAILOVER_LPFP_SANITY_BAR || foSeenLiveLpfp);
            if (lpfpSane) {
                double lInst = Ds1Config.clampFailoverThreshold(config.failoverLpfpInstantBar, 1.5, 6.0);
                double lTimed = Ds1Config.clampFailoverThreshold(config.failoverLpfpTimedBar, 1.5, 6.5);
                if (lInst > 0.0 && f.lpfpBar <= lInst) {
                    if (foLpfpInstSinceMs <= 0L) {
                        foLpfpInstSinceMs = nowMs;
                        foLpfpInstFrames = 1;
                    } else {
                        foLpfpInstFrames++;
                    }
                    if (foLpfpInstFrames >= FAILOVER_INST_MIN_FRAMES
                            && (nowMs - foLpfpInstSinceMs) >= FAILOVER_INST_DEBOUNCE_MS) {
                        tripDetail = "LPFP " + foFormatLpfp(f.lpfpBar) + " INST";
                    }
                } else {
                    foLpfpInstSinceMs = 0L;
                    foLpfpInstFrames = 0;
                }
                if (tripDetail == null) {
                    if (lTimed > 0.0 && f.lpfpBar <= lTimed) {
                        if (!foLpfpTimedActive) {
                            foLpfpTimedActive = true;
                            foLpfpHoldMs = 0L;
                            foLpfpLastMs = nowMs;
                        } else if (nowMs > foLpfpLastMs) {
                            foLpfpHoldMs += (nowMs - foLpfpLastMs);
                            foLpfpLastMs = nowMs;
                        }
                        int holdMs = Ds1Config.clampFailoverTimeMs(config.failoverLpfpTimeMs);
                        if (foLpfpHoldMs >= holdMs) {
                            tripDetail = "LPFP " + foFormatLpfp(f.lpfpBar) + " " + foFixed1(holdMs / 1000.0) + "s";
                        }
                    } else {
                        foLpfpTimedActive = false;
                        foLpfpHoldMs = 0L;
                        foLpfpLastMs = 0L;
                    }
                }
            } else {
                foLpfpTimedActive = false;
                foLpfpHoldMs = 0L;
                foLpfpLastMs = 0L;
                foLpfpInstSinceMs = 0L;
                foLpfpInstFrames = 0;
            }
        }

        // 3. HPFP target-deficit (fuelGate + fresh target/actual rasters + target >= 10.0 MPa + session-latched sanity)
        if (tripDetail == null && fuelGate && hpfpFresh) {
            if (hasPrrohRef) {
                foSawFreshHpfpActual = false;
            }
            if (!Double.isNaN(f.hpfpTargetMpa) && f.hpfpTargetMpa >= FAILOVER_HPFP_ARM_TARGET_MPA) {
                double h1 = f.hpfpB1Mpa;
                double h2 = f.hpfpB2Mpa;
                double effHpfp;
                if (!Double.isNaN(h1) || !Double.isNaN(h2)) {
                    if (foSeenDualHpfp) {
                        if (Double.isNaN(h1)) {
                            effHpfp = h2;
                        } else if (Double.isNaN(h2)) {
                            effHpfp = h1;
                        } else {
                            effHpfp = (h1 < h2) ? h1 : h2;
                        }
                    } else {
                        // Single-bank car (or B2 not yet seen live): ignore B2
                        effHpfp = !Double.isNaN(h1) ? h1 : f.hpfpMpa;
                    }
                } else {
                    effHpfp = f.hpfpMpa;
                }
                boolean hpfpSane = !Double.isNaN(effHpfp) && effHpfp >= 0.0
                        && (effHpfp > FAILOVER_HPFP_SANITY_MPA || foSeenLiveHpfpB1 || foSeenDualHpfp);
                if (hpfpSane) {
                    double deficit = f.hpfpTargetMpa - effHpfp;
                    double hInst = Ds1Config.clampFailoverThreshold(config.failoverHpfpDeficitInstantMpa, 1.0, 8.0);
                    double hTimed = Ds1Config.clampFailoverThreshold(config.failoverHpfpDeficitTimedMpa, 1.0, 6.0);
                    if (hInst > 0.0 && deficit >= hInst) {
                        if (foHpfpInstSinceMs <= 0L) {
                            foHpfpInstSinceMs = nowMs;
                            foHpfpInstFrames = 1;
                        } else {
                            foHpfpInstFrames++;
                        }
                        if (foHpfpInstFrames >= FAILOVER_INST_MIN_FRAMES
                                && (nowMs - foHpfpInstSinceMs) >= FAILOVER_INST_DEBOUNCE_MS) {
                            tripDetail = "HPFP -" + foFormatHpfp(deficit) + " INST";
                        }
                    } else {
                        foHpfpInstSinceMs = 0L;
                        foHpfpInstFrames = 0;
                    }
                    if (tripDetail == null) {
                        if (hTimed > 0.0 && deficit >= hTimed) {
                            if (!foHpfpTimedActive) {
                                foHpfpTimedActive = true;
                                foHpfpHoldMs = 0L;
                                foHpfpLastMs = nowMs;
                            } else if (nowMs > foHpfpLastMs) {
                                foHpfpHoldMs += (nowMs - foHpfpLastMs);
                                foHpfpLastMs = nowMs;
                            }
                            int holdMs = Ds1Config.clampFailoverTimeMs(config.failoverHpfpTimeMs);
                            if (foHpfpHoldMs >= holdMs) {
                                tripDetail = "HPFP -" + foFormatHpfp(deficit) + " " + foFixed1(holdMs / 1000.0) + "s";
                            }
                        } else {
                            foHpfpTimedActive = false;
                            foHpfpHoldMs = 0L;
                            foHpfpLastMs = 0L;
                        }
                    }
                } else {
                    foHpfpTimedActive = false;
                    foHpfpHoldMs = 0L;
                    foHpfpLastMs = 0L;
                    foHpfpInstSinceMs = 0L;
                    foHpfpInstFrames = 0;
                }
            } else {
                foHpfpTimedActive = false;
                foHpfpHoldMs = 0L;
                foHpfpLastMs = 0L;
                foHpfpInstSinceMs = 0L;
                foHpfpInstFrames = 0;
            }
        }

        if (tripDetail == null) return false;

        synchronized (this) {
            if (foResetEpoch != startEpoch || config == null || !config.mapFailoverEnabled || failoverLatched) {
                return false;
            }
            failoverLatched = true;
            foRetryRemaining = FAILOVER_MAX_SENDS - 1;
            foRetryNextMs = nowMs + FAILOVER_RETRY_INTERVAL_MS;
            lastFailoverFromMap = f.mapSlot;
            lastFailoverToMap = target;
            lastFailoverAtMs = nowMs;
            lastFailoverReason = "FAILOVER -> MAP " + target + " (" + tripDetail + ")";
            resetFailoverTimers();
            failoverSeq++;
            pendingCommand = "mapsw" + target;
        }
        try {
            com.a8d4.mmi.Ds1HwgRenderer.diag("MAP_FAILOVER from=" + f.mapSlot + " to=" + target + " " + tripDetail);
        } catch (Throwable ignored) {}
        return true;
    }

    public boolean requestMapSwitch(int slot) {
        if (slot < 0 || slot > 7) return false;
        if (shutoffSilenceActive && state != STATE_PAUSED_RELEASED && config != null && config.autoConnect) {
            exitShutoffSilence("USER_MAP_SWITCH", false);
        }
        if (state != STATE_CONNECTED_STREAMING) return false;
        int target = Ds1Config.clampMapSlot(config != null ? config.mapFailoverTarget : 0);
        if (failoverLatched && slot != target) {
            synchronized (this) {
                failoverLatched = false;
                foRetryRemaining = 0;
                foRetryNextMs = 0L;
                foResetEpoch++;
                failoverSeq++;
            }
        }
        pendingCommand = "mapsw" + slot;
        return true;
    }

    public boolean requestDirRefresh() {
        if (shutoffSilenceActive) {
            exitShutoffSilence("USER_DIR_REFRESH", false);
        }
        if ((!wsConnected && state != STATE_CONNECTED_STREAMING) || isEthanolOpBusy() || isEcuOpHoldingTelemetry()) return false;
        pendingDirRefresh = true;
        return true;
    }

    public String buildCsvStatusLine() {
        String fw = cleanCsvMeta(verObdFirm);
        if (fw.length() == 0) fw = "unknown";
        String vin = cleanCsvMeta(verVin);
        String info = cleanCsvMeta(ecuInfo);
        if (info.length() == 0) info = "VAG MED17_1_1";
        String ecuState;
        int st = verEcuStatus;
        if (st == Integer.MIN_VALUE) ecuState = "Unknown";
        else if (st > 0) ecuState = "Modified";
        else if (st == 0) ecuState = "Stock/Unknown";
        else ecuState = "Recovery";
        String flash = cleanCsvMeta(verEcuTxt);
        if (flash.length() == 0) flash = "Pending VER";
        return "DS1 firmware:" + fw + "," + vin + "," + info + "," + ecuState + ",Last flash:" + flash;
    }

    private static String cleanCsvMeta(String s) {
        if (s == null) return "";
        String t = s.trim();
        if (t.length() == 0) return "";
        StringBuffer sb = new StringBuffer(t.length());
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '\r' || c == '\n') sb.append(' ');
            else if (c == ',') sb.append(';');
            else sb.append(c);
        }
        return sb.toString().trim();
    }

    private static void closeQuietSocket(Socket s) {
        if (s != null) {
            try { s.close(); } catch (Throwable ignored) {}
        }
    }

    private void closeSocketQuietly() {
        Socket s = activeSocket;
        activeSocket = null;
        closeQuietSocket(s);
    }

    private Socket clearProbedSocket() {
        synchronized (probedSockLock) {
            Socket s = probedReadySocket;
            probedReadySocket = null;
            probedReadyHost = null;
            probedReadyPort = 0;
            probedReadyAtMs = 0L;
            probedReadyAsync = false;
            return s;
        }
    }

    private Socket clearSyncProbedSocket() {
        synchronized (probedSockLock) {
            Socket s = probedReadySocket;
            if (s == null) return null;
            if (probedReadyAsync && (System.currentTimeMillis() - probedReadyAtMs) < 4000L) {
                return null;
            }
            probedReadySocket = null;
            probedReadyHost = null;
            probedReadyPort = 0;
            probedReadyAtMs = 0L;
            probedReadyAsync = false;
            return s;
        }
    }

    private String[] peekFreshProbedTarget(long maxAgeMs) {
        Socket stale = null;
        String[] res = null;
        synchronized (probedSockLock) {
            if (probedReadySocket != null) {
                if (probedReadyHost != null && probedReadyPort > 0
                        && (!probedReadyAsync || (System.currentTimeMillis() - probedReadyAtMs) < maxAgeMs)) {
                    res = new String[] { probedReadyHost, String.valueOf(probedReadyPort) };
                } else {
                    stale = probedReadySocket;
                    probedReadySocket = null;
                    probedReadyHost = null;
                    probedReadyPort = 0;
                    probedReadyAtMs = 0L;
                    probedReadyAsync = false;
                }
            }
        }
        if (stale != null) closeQuietSocket(stale);
        return res;
    }

    private Socket takeProbedSocket(String host, int port) {
        synchronized (probedSockLock) {
            Socket s = probedReadySocket;
            if (s != null && host != null && host.equals(probedReadyHost) && port == probedReadyPort) {
                probedReadySocket = null;
                probedReadyHost = null;
                probedReadyPort = 0;
                probedReadyAtMs = 0L;
                probedReadyAsync = false;
                return s;
            }
            return null;
        }
    }

    private void storeProbedSocket(String host, int port, Socket s) {
        Socket prev = null;
        synchronized (probedSockLock) {
            prev = probedReadySocket;
            probedReadySocket = s;
            probedReadyHost = host;
            probedReadyPort = port;
            probedReadyAtMs = System.currentTimeMillis();
            probedReadyAsync = false;
        }
        if (prev != null && prev != s) closeQuietSocket(prev);
    }

    private boolean tryAdoptLateSocket(int gen, String host, int port, Socket s) {
        if (s == null || host == null || port <= 0) return false;
        boolean adopted = false;
        synchronized (this) {
            if (isCurrentGen(gen) && !standbySuspended && !shutoffSilenceActive && activeSocket == null
                    && (state == STATE_CONNECTING || state == STATE_ERROR)) {
                synchronized (probedSockLock) {
                    if (probedReadySocket == null) {
                        probedReadySocket = s;
                        probedReadyHost = host;
                        probedReadyPort = port;
                        probedReadyAtMs = System.currentTimeMillis();
                        probedReadyAsync = true;
                        adopted = true;
                    }
                }
            }
        }
        if (adopted) {
            synchronized (reconnectSleepLock) {
                reconnectSleepLock.notifyAll();
            }
            diagThrottled("DS1_LATE_ADOPT " + host + ":" + port);
        }
        return adopted;
    }

    private boolean isCurrentGen(int gen) {
        return sessionGen == gen;
    }

    private void runSessionLoop(int gen) {
        final int[] backoffMs = new int[] { 3000, 5000, 10000, 15000 };
        while (isCurrentGen(gen)) {
            if ((shutoffSilenceActive || standbySuspended) && canEnterShutoffSilence()) {
                state = STATE_ERROR;
                packetsPerSec = 0;
                statusDetail = shutoffSilenceActive ? "Ignition off (sleep)" : "MMI Standby (sleep)";
                lastError = statusDetail;
                closeQuietSocket(clearProbedSocket());
                synchronized (reconnectSleepLock) {
                    while (isCurrentGen(gen) && (shutoffSilenceActive || standbySuspended) && canEnterShutoffSilence()) {
                        try {
                            reconnectSleepLock.wait(60000L);
                        } catch (InterruptedException ie) {
                            return;
                        }
                    }
                }
                continue;
            }
            long settleUntil = wakeSettleUntilMs;
            if (settleUntil > 0L && canEnterShutoffSilence()) {
                long nowSettle = System.currentTimeMillis();
                long rem = settleUntil - nowSettle;
                if (rem > 10000L) {
                    wakeSettleUntilMs = nowSettle + WAKE_SETTLE_MS;
                    rem = WAKE_SETTLE_MS;
                }
                if (rem > 0L) {
                    state = STATE_CONNECTING;
                    statusDetail = "Waiting for DS1 wake...";
                    synchronized (reconnectSleepLock) {
                        if (!isCurrentGen(gen)) break;
                        long nowWait = System.currentTimeMillis();
                        long remNow = wakeSettleUntilMs - nowWait;
                        if (remNow > 10000L) {
                            wakeSettleUntilMs = nowWait + WAKE_SETTLE_MS;
                            remNow = WAKE_SETTLE_MS;
                        }
                        if (remNow > 0L && !shutoffSilenceActive && !standbySuspended && canEnterShutoffSilence()) {
                            try {
                                reconnectSleepLock.wait(remNow);
                            } catch (InterruptedException ie) {
                                return;
                            }
                        }
                    }
                    continue;
                }
                wakeSettleUntilMs = 0L;
            }
            state = STATE_CONNECTING;
            statusDetail = "Scanning for DS1...";
            try {
                runSingleSession(gen);
            } catch (Throwable t) {
                if (!isCurrentGen(gen)) break;
                lastError = (t.getMessage() != null && t.getMessage().length() > 0)
                        ? t.getMessage()
                        : t.getClass().getName();
                state = STATE_ERROR;
                packetsPerSec = 0;
                statusDetail = "Scanning for DS1...";
                boolean logErr = (!standbySuspended && !shutoffSilenceActive) || standbyFailCount == 0;
                if (standbySuspended || shutoffSilenceActive) standbyFailCount++;
                else standbyFailCount = 0;
                if (logErr) diagThrottled("DS1_ERR " + lastError);
                if (logger != null) logger.stop("Link error: " + lastError);
            } finally {
                if (isCurrentGen(gen)) {
                    closeSocketQuietly();
                }
                closeQuietSocket(clearSyncProbedSocket());
            }
            if (!isCurrentGen(gen)) break;
            if (!shutoffSilenceActive && systemHoldHint && canEnterShutoffSilence() && isEngineStoppedForShutoff()) {
                shutoffSilenceActive = true;
                wakeSettleUntilMs = 0L;
                diagThrottled("DS1_SHUTOFF_SILENCE");
            }
            if ((shutoffSilenceActive || standbySuspended) && canEnterShutoffSilence()) {
                continue;
            }
            if (peekFreshProbedTarget(4000L) != null) {
                continue;
            }
            boolean slowStandby = (standbySuspended && calFlashStage == CAL_IDLE);
            boolean slowSysHold = (!slowStandby && systemHoldHint && calFlashStage == CAL_IDLE && failStreak >= 2);
            int sleepMs;
            if (slowStandby) {
                sleepMs = 60000;
            } else if (slowSysHold) {
                sleepMs = 25000;
            } else {
                int idx = Math.min(backoffMs.length - 1, Math.max(0, failStreak));
                int cfgWait = (config != null) ? config.reconnectDelayMs : 3000;
                sleepMs = Math.max(cfgWait, backoffMs[idx]);
                failStreak = Math.min(backoffMs.length - 1, failStreak + 1);
            }
            synchronized (reconnectSleepLock) {
                if (!isCurrentGen(gen)) break;
                if ((shutoffSilenceActive || standbySuspended) && canEnterShutoffSilence()) continue;
                if (peekFreshProbedTarget(4000L) != null) continue;
                if (!(slowStandby && !standbySuspended)) {
                    try {
                        reconnectSleepLock.wait(sleepMs);
                    } catch (InterruptedException ie) {
                        break;
                    }
                }
            }
        }
    }

    private void runSingleSession(final int gen) throws Exception {
        String[] target = resolveTargetEndpoint(gen);
        String targetHost = target[0];
        int targetPort = Integer.parseInt(target[1]);
        statusDetail = "Connecting to DS1...";

        Socket sock = takeProbedSocket(targetHost, targetPort);
        if (sock == null) {
            sock = openSocketWithTimeout(this, gen, targetHost, targetPort, 3000, 0);
        }
        boolean cancelled = false;
        Socket staleProbed = null;
        synchronized (this) {
            if (!isCurrentGen(gen)) {
                cancelled = true;
            } else {
                activeSocket = sock;
                staleProbed = clearProbedSocket();
            }
        }
        if (staleProbed != null && staleProbed != sock) {
            closeQuietSocket(staleProbed);
        }
        if (cancelled) {
            closeQuietSocket(sock);
            return;
        }
        final Socket sockRef = sock;
        final int[] appliedSoTimeout = new int[] { 500 };
        sock.setSoTimeout(500);
        try { sock.setTcpNoDelay(true); } catch (Throwable ignored) {}

        final InputStream in = new BufferedInputStream(sock.getInputStream(), 4096);
        final OutputStream out = sock.getOutputStream();
        final Random rnd = new Random();

        byte[] key = new byte[16];
        rnd.nextBytes(key);
        out.write(Ds1Protocol.ascii(Ds1Protocol.handshakeRequest(targetHost, targetPort, key)));
        out.flush();

        final long[] timers = new long[] { System.currentTimeMillis(), 0L, 0L }; // signalAt, ds2StartAt, initAt
        final boolean[] shutoffCloseTriggered = new boolean[] { false };
        Ds1Protocol.IdleCallback idle = new Ds1Protocol.IdleCallback() {
            public void onIdle() throws IOException {
                if (!isCurrentGen(gen)) throw new IOException("Session released");
                sendKeepAlive(out, rnd, timers, shutoffCloseTriggered);
                int wantSo = (launchOpState != LC_OP_IDLE) ? 100 : 500;
                if (wantSo != appliedSoTimeout[0]) {
                    try { sockRef.setSoTimeout(wantSo); appliedSoTimeout[0] = wantSo; } catch (Throwable ignoredSo) {}
                }
            }
        };

        String status = Ds1Protocol.readHttpStatus(in, idle, 8000L);
        if (status.indexOf(" 101") < 0) {
            if (targetHost.equals(activeHost) && targetPort == activePort) {
                activeHost = null;
                activePort = 0;
            }
            throw new IOException("DS1 refused WebSocket: " + status);
        }
        if (!isCurrentGen(gen)) {
            throw new IOException("Session released");
        }
        activeHost = targetHost;
        activePort = targetPort;
        lastWsRxAtMs = System.currentTimeMillis();
        systemHoldHint = false;
        shutoffSilenceActive = false;
        wakeSettleUntilMs = 0L;
        pendingShutoffSleep = false;
        lastGpsWakeMs = 0L;
        diagThrottled("DS1_WS_OK " + targetHost + ":" + targetPort);
        scanAttemptCount = 0;
        failStreak = 0;
        lastError = "";
        if (config != null && !"127.0.0.1".equals(targetHost) && !"localhost".equalsIgnoreCase(targetHost)) {
            if (!targetHost.equals(config.lastDs1Host) || targetPort != config.lastDs1Port) {
                config.lastDs1Host = targetHost;
                config.lastDs1Port = targetPort;
                final Ds1Config cfgSave = config;
                Thread tSave = new Thread(new Runnable() {
                    public void run() { try { cfgSave.save(); } catch (Throwable ignored) {} }
                }, "a8d4-ds1host-save");
                tSave.setDaemon(true);
                tSave.start();
            }
        }

        Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("init"), rnd);
        synchronized (this) {
            if (!isCurrentGen(gen)) {
                return;
            }
            wsConnectedGen = gen;
            wsConnected = true;
        }
        resetLaunchAutoSessionState();
        timers[2] = System.currentTimeMillis();

        Ds1Protocol.FrameReader reader = new Ds1Protocol.FrameReader(in, true);
        int rxCount = 0;
        int coalescedBin = 0;
        int dirtyRasterMask = 0;
        double coalImuSum = 0.0;
        int coalImuCnt = 0;
        boolean sawRpmRaster = false;
        long lastRpmStampMs = 0L;
        long lastRpmWallMs = 0L;
        long lastWheelStampMs = 0L;
        long lastImuStampMs = 0L;
        long rateWindowStart = System.currentTimeMillis();
        resetRpmRateTracker();
        resetRasterBuffers();

        try {
            while (isCurrentGen(gen)) {
                Object[] msg = reader.next(idle, 10000L);
                int op = ((Integer) msg[0]).intValue();
                byte[] payload = (byte[]) msg[1];
                int payloadLen = reader.getLastPayloadLength();
                if (op != Ds1Protocol.OP_CLOSE) {
                    lastWsRxAtMs = System.currentTimeMillis();
                }

                if (op == Ds1Protocol.OP_CLOSE) {
                    throw new IOException("Closed by DS1");
                } else if (op == Ds1Protocol.OP_PING) {
                    Ds1Protocol.sendFrame(out, Ds1Protocol.OP_PONG, payload, rnd);
                    continue;
                } else if (op == Ds1Protocol.OP_TEXT) {
                    coalescedBin = 0;
                    coalImuSum = 0.0;
                    coalImuCnt = 0;
                    handleTextMessage(Ds1Protocol.utf8(payload, 0, payloadLen));
                } else if (op == Ds1Protocol.OP_BIN && payloadLen > 12) {
                    int rasterId = payload[0] & 0xff;
                    if (rasterId < rasters.length) {
                        dirtyRasterMask |= (1 << rasterId);
                        int dataLen = payloadLen - 5;
                        byte[] data = rasters[rasterId];
                        if (data == null || data.length != dataLen) {
                            data = new byte[dataLen];
                            rasters[rasterId] = data;
                        }
                        System.arraycopy(payload, 5, data, 0, dataLen);
                        long stampMs = (payload[1] & 0xffL)
                                     | ((payload[2] & 0xffL) << 8)
                                     | ((payload[3] & 0xffL) << 16)
                                     | ((payload[4] & 0xffL) << 24);
                        lastPacketAtMs = System.currentTimeMillis();
                        ds2StreamStopped = false;
                        if (lastDs2StartAtMs > 0L) lastDs2StartAtMs = 0L;
                        rxCount++;

                        Ds1Protocol.Channel[] chArr = channels;
                        Ds1Protocol.ChannelRefs refs = channelRefs;
                        if (chArr != null) {
                            int wheelRasterId = -1;
                            int imuRasterId = -1;
                            if (refs != null) {
                                if (refs.vehVVWhlFrtL != null) wheelRasterId = refs.vehVVWhlFrtL.raster;
                                else if (refs.vehVVWhlFrtR != null) wheelRasterId = refs.vehVVWhlFrtR.raster;
                                else if (refs.vehVVWhlRrL != null) wheelRasterId = refs.vehVVWhlRrL.raster;
                                else if (refs.vehVVWhlRrR != null) wheelRasterId = refs.vehVVWhlRrR.raster;
                                if (refs.comALng != null) imuRasterId = refs.comALng.raster;
                            }
                            if (wheelRasterId >= 0 && rasterId == wheelRasterId) {
                                lastWheelStampMs = (stampMs > 0L) ? stampMs : lastPacketAtMs;
                            }
                            if (imuRasterId >= 0 && rasterId == imuRasterId) {
                                lastImuStampMs = (stampMs > 0L) ? stampMs : lastPacketAtMs;
                                if (refs != null && refs.comALng != null) {
                                    double aFast = Ds1Protocol.decodeChannel(refs.comALng, data);
                                    if (!Double.isNaN(aFast) && aFast >= -20.0 && aFast <= 20.0) {
                                        coalImuSum += aFast;
                                        coalImuCnt++;
                                    }
                                }
                            }
                            if (refs == null || refs.nmot_w == null || rasterId == refs.nmot_w.raster) {
                                sawRpmRaster = true;
                                lastRpmStampMs = (stampMs > 0L) ? stampMs : lastPacketAtMs;
                                lastRpmWallMs = lastPacketAtMs;
                                if (refs != null && refs.nmot_w != null) {
                                    double rFast = Ds1Protocol.decodeChannel(refs.nmot_w, data);
                                    if (!Double.isNaN(rFast)) {
                                        fastRpm = rFast;
                                        fastRpmWallMs = lastPacketAtMs;
                                    }
                                }
                            }
                            boolean loggedHere = false;
                            if (logger != null && !userPausedLog) {
                                logger.ensureRecording(chArr, cachedCsvStatusLine);
                                if (logger.isActive()) {
                                    logger.onRaster(rasterId, stampMs, data, chArr);
                                    loggedHere = true;
                                }
                            }
                            boolean moreBuffered = false;
                            try { moreBuffered = (in.available() >= 16); } catch (Throwable ignoredAvail) {}
                            if (moreBuffered && coalescedBin < 8 && state == STATE_CONNECTED_STREAMING) {
                                coalescedBin++;
                                continue;
                            }
                            coalescedBin = 0;

                            decodeScratch.timestampMs = stampMs;
                            if (refs != null) {
                                Ds1Protocol.populateTelemetry(refs, rasters, decodeScratch);
                            } else {
                                Ds1Protocol.populateTelemetry(channelIndex, rasters, decodeScratch);
                            }
                            if (coalImuCnt > 0) {
                                decodeScratch.accelLongMps2 = coalImuSum / coalImuCnt;
                                coalImuSum = 0.0;
                                coalImuCnt = 0;
                            }
                            if (sawRpmRaster) {
                                long rpmTs = (lastRpmStampMs > 0L) ? lastRpmStampMs : decodeScratch.receivedAtMs;
                                decodeScratch.rpmRatePerSec = updateRpmRateSample(decodeScratch.rpm, decodeScratch.gear, rpmTs);
                                sawRpmRaster = false;
                            } else {
                                if (lastRpmWallMs > 0L && (lastPacketAtMs - lastRpmWallMs) > 250L) {
                                    smoothedRpmRate = 0.0;
                                }
                                decodeScratch.rpmRatePerSec = smoothedRpmRate;
                            }
                            boolean gpsAuto = (config == null || Ds1Config.CHRONO_SRC_AUTO.equals(config.chronoSpeedSource));
                            long wallNow = (decodeScratch.receivedAtMs > 0L) ? decodeScratch.receivedAtMs : System.currentTimeMillis();
                            boolean gpsLive = gpsAuto && (externalGpsSignalGood || dynoTracker.isPullUsingGps())
                                    && !Double.isNaN(externalGpsSpeedMph) && externalGpsAtMs > 0L
                                    && (wallNow - externalGpsAtMs) >= -500L && (wallNow - externalGpsAtMs) <= 2500L;
                            double tf = (config != null) ? Ds1Config.clampTireFactor(config.tireCircFactor) : 1.0;
                            decodeScratch.calWheelAvgMph = !Double.isNaN(decodeScratch.wheelAvgSpeedMph)
                                    ? (decodeScratch.wheelAvgSpeedMph * tf) : Double.NaN;
                            decodeScratch.calWheelMin2Mph = !Double.isNaN(decodeScratch.wheelMin2SpeedMph)
                                    ? (decodeScratch.wheelMin2SpeedMph * tf) : decodeScratch.calWheelAvgMph;
                            decodeScratch.wheelFresh = (wheelRasterId >= 0) ? ((dirtyRasterMask & (1 << wheelRasterId)) != 0) : true;
                            decodeScratch.imuFresh = (imuRasterId >= 0) ? ((dirtyRasterMask & (1 << imuRasterId)) != 0) : true;
                            decodeScratch.wheelStampMs = (lastWheelStampMs > 0L) ? lastWheelStampMs : decodeScratch.timestampMs;
                            decodeScratch.imuStampMs = (lastImuStampMs > 0L) ? lastImuStampMs : decodeScratch.timestampMs;
                            if (gpsLive) {
                                decodeScratch.speedMph = externalGpsSpeedMph;
                            } else if (!Double.isNaN(decodeScratch.rawWheelSpeedMph)) {
                                decodeScratch.speedMph = decodeScratch.rawWheelSpeedMph * tf;
                            } else {
                                decodeScratch.speedMph = Double.NaN;
                            }
                            synchronized (this) {
                                if (!isCurrentGen(gen)) break;
                                Ds1Protocol.copyFrame(decodeScratch, latest);
                            }
                            if (launchAwaitingDs2Resume) {
                                long firstPkt = launchDs2ResumeFirstPktMs;
                                if (firstPkt <= 0L || wallNow < firstPkt) {
                                    launchDs2ResumeFirstPktMs = wallNow;
                                    firstPkt = wallNow;
                                }
                                if (decodeScratch.wheelFresh) {
                                    launchDs2SawWheel = true;
                                }
                                boolean haveRpm = (refs == null || refs.nmot_w == null || !Double.isNaN(decodeScratch.rpm));
                                boolean haveGbox = (refs == null || refs.gbxTOilConv == null || !Double.isNaN(decodeScratch.gearboxOilTempF));
                                boolean haveMap = (refs == null || refs.mapswitch == null || decodeScratch.mapSlot >= 0);
                                if ((launchDs2SawWheel && haveRpm && haveGbox && haveMap) || (wallNow - firstPkt) >= 1100L) {
                                    synchronized (launchLock) {
                                        if (launchAwaitingDs2Resume) {
                                            launchAwaitingDs2Resume = false;
                                            launchDs2SawWheel = false;
                                            launchDs2ResumeFirstPktMs = 0L;
                                            launchDs2ResumeStartedAtMs = 0L;
                                            launchDs2ResumeRetryCount = 0;
                                            launchSeq++;
                                        }
                                    }
                                }
                            }
                            evaluateLaunchAutoApply(decodeScratch, wallNow);
                            evaluateLaunchAutoTempRevert(decodeScratch, wallNow);
                            evaluateLaunchManualRevert(decodeScratch, wallNow);
                            if (logger != null) {
                                logger.setLiveWotActive(!Double.isNaN(decodeScratch.pedalPct)
                                        && decodeScratch.pedalPct >= Ds1Logger.AUTO_WOT_PEDAL_PCT);
                            }
                            dynoTracker.onFrame(decodeScratch);
                            evaluateMapFailover(decodeScratch, wallNow, dirtyRasterMask);
                            dirtyRasterMask = 0;
                            String streamEp = null;
                            synchronized (this) {
                                if (isCurrentGen(gen) && state != STATE_CONNECTED_STREAMING) {
                                    state = STATE_CONNECTED_STREAMING;
                                    launchStreamingStartedAtMs = wallNow;
                                    standbyFailCount = 0;
                                    statusDetail = "Streaming Live (" + chArr.length + " ch)";
                                    streamEp = activeHost + ":" + activePort;
                                }
                            }
                            if (streamEp != null) {
                                diagThrottled("DS1_STREAMING ch=" + chArr.length + " ep=" + streamEp);
                            }
                            if (logger != null && isCurrentGen(gen)) {
                                if (!loggedHere && checkAutoResumeOnWot(decodeScratch.pedalPct) && !userPausedLog) {
                                    logger.ensureRecording(chArr, cachedCsvStatusLine);
                                    if (logger.isActive()) {
                                        logger.onRaster(rasterId, stampMs, data, chArr);
                                    }
                                }
                                if (!userPausedLog && logger.isActive()) {
                                    logger.observeAutoWotPedal(decodeScratch.pedalPct, wallNow);
                                }
                            }
                        }
                    }
                } else if (op == Ds1Protocol.OP_BIN && payloadLen > 0 && payloadLen <= 12) {
                    if (launchOpState != LC_OP_IDLE) {
                        onLaunchRtTextReply("BIN_RX " + formatHexBytes(payload, 0, payloadLen));
                    }
                }

                long now = System.currentTimeMillis();
                if (now - rateWindowStart >= 1000L) {
                    int nextHz = (int) ((rxCount * 1000L) / Math.max(1L, now - rateWindowStart));
                    rxCount = 0;
                    rateWindowStart = now;
                    synchronized (this) {
                        if (isCurrentGen(gen)) {
                            packetsPerSec = nextHz;
                            if (state == STATE_CONNECTED_STREAMING) {
                                statusDetail = "Streaming Live (" + nextHz + " Hz)";
                            }
                        }
                    }
                }
                sendKeepAlive(out, rnd, timers, shutoffCloseTriggered);
                int wantSo = (launchOpState != LC_OP_IDLE) ? 100 : 500;
                if (wantSo != appliedSoTimeout[0]) {
                    try { sockRef.setSoTimeout(wantSo); appliedSoTimeout[0] = wantSo; } catch (Throwable ignoredSo) {}
                }
            }
        } finally {
            long prevLastPktMs = lastPacketAtMs;
            long prevLastRxMs = Math.max(prevLastPktMs, lastWsRxAtMs);
            long enterFinallyMs = System.currentTimeMillis();
            boolean wasShutoffSilence = shutoffSilenceActive;
            boolean wasShutoffClose = shutoffCloseTriggered[0];
            boolean ecuOpBusyBeforeTeardown = isEcuOpHoldingTelemetry() || isEthanolOpBusy();
            boolean doTeardown;
            synchronized (this) {
                doTeardown = (wsConnectedGen == gen || sessionGen == gen);
                if (doTeardown) {
                    wsConnectedGen = 0;
                    wsConnected = false;
                    if (state == STATE_CONNECTED_STREAMING) {
                        state = wasShutoffSilence ? STATE_ERROR : STATE_CONNECTING;
                        packetsPerSec = 0;
                    }
                    pendingCommand = null;
                }
            }
            if (doTeardown) {
                teardownSessionBody("Stream ended");
            }
            boolean skipStaleShutoffWireClose = wasShutoffSilence
                    && (prevLastRxMs <= 0L || (enterFinallyMs - prevLastRxMs) > 5000L);
            if (skipStaleShutoffWireClose) {
                diagThrottled("DS1_SHUTOFF_STALE_CLOSE");
            } else if (wasShutoffClose && !ecuOpBusyBeforeTeardown) {
                long shutStartMs = System.currentTimeMillis();
                boolean stopSent = false;
                boolean peerEof = false;
                int stopBytes = 0;
                int stopReads = 0;
                long stopLastRelMs = -1L;
                int sigBytes = 0;
                long sigReplyMs = -1L;
                try {
                    Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("ds2stop"), rnd);
                    stopSent = true;
                } catch (Throwable ignored) {}
                byte[] drainBuf = new byte[512];
                if (stopSent) {
                    try { sockRef.setSoTimeout(100); } catch (Throwable ignored) {}
                    long stopStartMs = System.currentTimeMillis();
                    long stopDeadline = stopStartMs + 1500L;
                    long lastStopRxMs = stopStartMs;
                    int stopIters = 0;
                    while (!peerEof && shutoffSilenceActive && isCurrentGen(gen) && stopIters++ < 300) {
                        long nowMs = System.currentTimeMillis();
                        if (nowMs >= stopDeadline || nowMs < stopStartMs || (nowMs - lastStopRxMs) >= 300L) {
                            break;
                        }
                        try {
                            int r = in.read(drainBuf);
                            if (r < 0) {
                                peerEof = true;
                                break;
                            }
                            if (r > 0) {
                                long rxNow = System.currentTimeMillis();
                                stopBytes += r;
                                stopReads++;
                                lastStopRxMs = rxNow;
                                stopLastRelMs = rxNow - stopStartMs;
                            }
                        } catch (java.io.InterruptedIOException to) {
                            // quiet tick
                        } catch (Throwable t) {
                            peerEof = true;
                            break;
                        }
                    }
                }
                if (stopSent && !peerEof && shutoffSilenceActive && isCurrentGen(gen)) {
                    boolean sigSent = false;
                    try {
                        Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("signal"), rnd);
                        sigSent = true;
                    } catch (Throwable t) {
                        peerEof = true;
                    }
                    if (sigSent) {
                        long sigStartMs = System.currentTimeMillis();
                        long sigDeadline = sigStartMs + 3000L;
                        int sigIters = 0;
                        int sigMatch = 0; // 0=none, 1="\"", 2="\"S", 3="\"SI", 4="\"SIG", 5="\"SIG\""
                        while (!peerEof && shutoffSilenceActive && isCurrentGen(gen) && sigIters++ < 300) {
                            long nowMs = System.currentTimeMillis();
                            if (nowMs >= sigDeadline || nowMs < sigStartMs) {
                                break;
                            }
                            try {
                                int r = in.read(drainBuf);
                                if (r < 0) {
                                    peerEof = true;
                                    break;
                                }
                                if (r > 0) {
                                    sigBytes += r;
                                    for (int bi = 0; bi < r && sigMatch < 5; bi++) {
                                        int b = drainBuf[bi] & 0xFF;
                                        if (sigMatch == 4 && b == '"') sigMatch = 5;
                                        else if (sigMatch == 3 && b == 'G') sigMatch = 4;
                                        else if (sigMatch == 2 && b == 'I') sigMatch = 3;
                                        else if (sigMatch == 1 && b == 'S') sigMatch = 2;
                                        else sigMatch = (b == '"') ? 1 : 0;
                                    }
                                    if (sigMatch == 5) {
                                        sigReplyMs = System.currentTimeMillis() - sigStartMs;
                                        int avLoops = 0;
                                        while (avLoops++ < 8) {
                                            int av = 0;
                                            try { av = in.available(); } catch (Throwable ignoredAv) { break; }
                                            if (av <= 0) break;
                                            int r2 = in.read(drainBuf);
                                            if (r2 < 0) {
                                                peerEof = true;
                                                break;
                                            }
                                            if (r2 == 0) break;
                                            sigBytes += r2;
                                        }
                                        break;
                                    }
                                }
                            } catch (java.io.InterruptedIOException to) {
                                // wait for signal reply
                            } catch (Throwable t) {
                                peerEof = true;
                                break;
                            }
                        }
                    }
                }
                if (!peerEof) {
                    boolean closeSent = false;
                    try {
                        Ds1Protocol.sendFrame(out, Ds1Protocol.OP_CLOSE, new byte[] { 3, (byte) 0xe8 }, rnd);
                        closeSent = true;
                    } catch (Throwable ignored) {}
                    if (closeSent) {
                        try { sockRef.shutdownOutput(); } catch (Throwable ignored) {}
                        try {
                            sockRef.setSoTimeout(50);
                            long drainEnd = System.currentTimeMillis() + 150L;
                            while (System.currentTimeMillis() < drainEnd) {
                                int r = in.read(drainBuf);
                                if (r < 0) break;
                            }
                        } catch (Throwable ignored) {}
                    }
                }
                try {
                    com.a8d4.mmi.Ds1HwgRenderer.diag(
                            "DS1_SHUTOFF_CLEAN stopB=" + stopBytes + "/" + stopReads + "/last=" + stopLastRelMs
                            + "ms sigB=" + sigBytes + "/" + sigReplyMs + "ms eof=" + (peerEof ? "Y" : "N")
                            + " tot=" + Math.max(0L, System.currentTimeMillis() - shutStartMs) + "ms");
                } catch (Throwable ignored) {}
            } else {
                // Gracefully notify DS1 before closing socket so browser/phone can claim immediately
                if (!ecuOpBusyBeforeTeardown) {
                    try {
                        Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("ds2stop"), rnd);
                    } catch (Throwable ignored) {}
                }
                boolean closeSent = false;
                try {
                    Ds1Protocol.sendFrame(out, Ds1Protocol.OP_CLOSE, new byte[] { 3, (byte) 0xe8 }, rnd);
                    closeSent = true;
                } catch (Throwable ignored) {}
                if (closeSent) {
                    try { sockRef.shutdownOutput(); } catch (Throwable ignored) {}
                    try {
                        sockRef.setSoTimeout(50);
                        byte[] drainBuf = new byte[512];
                        long drainEnd = System.currentTimeMillis() + 150L;
                        while (System.currentTimeMillis() < drainEnd) {
                            int r = in.read(drainBuf);
                            if (r < 0) break;
                        }
                    } catch (Throwable ignored) {}
                }
            }
        }
    }

    private void teardownSessionBody(String logReason) {
        lastPacketAtMs = 0L;
        lastWsRxAtMs = 0L;
        lastDs2StartAtMs = 0L;
        ds2StreamStopped = false;
        pendingShutoffSleep = false;
        resetRpmRateTracker();
        resetRasterBuffers();
        resetFailoverTimers();
        foLastEvalMs = 0L;
        foSeenLiveLpfp = false;
        foSeenLiveHpfpB1 = false;
        foSeenDualHpfp = false;
        foSawFreshHpfpActual = false;
        foRetryRemaining = 0;
        foRetryNextMs = 0L;
        foResetEpoch++;
        sigReceived = false;
        sigEths = -1;
        sigFs = -100;
        sigEthv = 0;
        ethanolManualScriptPath = null;
        synchronized (ethanolOpLock) {
            if (ethanolOpState != ETH_OP_IDLE) {
                ethanolOpState = ETH_OP_IDLE;
                ethanolPendingTx = null;
                ethanolOpLastOk = false;
                ethanolOpLastResult = "DS1 disconnected during ethanol write";
                ethanolOpDoneSeq++;
            }
        }
        synchronized (ecuOpLock) {
            ecuOpPendingTx = null;
            if (ecuOpState != ECU_OP_IDLE) {
                ecuOpState = ECU_OP_IDLE;
                lastDtcSummary = "DS1 disconnected during DTC op";
                dtcOpSeq++;
            }
            // Preserve post-flash ignition-off wait stages across transient key-off reconnects!
            if (calFlashStage == CAL_STOPPING_DS2 || calFlashStage == CAL_STARTING
                    || calFlashStage == CAL_PROMPT_CONFIRM || calFlashStage == CAL_PROMPT_FAULTS
                    || calFlashStage == CAL_FLASHING || calFlashStage == CAL_CLEARING_DTCS) {
                calFlashStage = CAL_ERROR;
                calStatusDetail = "DS1 link lost during calibration op";
                calFlashSeq++;
            }
        }
        if (logger != null) {
            logger.setLiveWotActive(false);
            logger.stop(logReason);
        }
        resetLaunchOnDisconnect();
    }

    private void sendKeepAlive(OutputStream out, Random rnd, long[] timers) throws IOException {
        sendKeepAlive(out, rnd, timers, null);
    }

    private void sendKeepAlive(OutputStream out, Random rnd, long[] timers, boolean[] shutoffCloseOut) throws IOException {
        if (pendingShutoffSleep && (!systemHoldHint || !canEnterShutoffSilence())) {
            pendingShutoffSleep = false;
        }
        if ((pendingShutoffSleep || standbySuspended) && canEnterShutoffSilence() && isEngineStoppedForShutoff()) {
            pendingShutoffSleep = false;
            failStreak = 2;
            shutoffSilenceActive = true;
            wakeSettleUntilMs = 0L;
            if (shutoffCloseOut != null && shutoffCloseOut.length > 0) shutoffCloseOut[0] = true;
            diagThrottled("DS1_SHUTOFF_CLOSE");
            throw new IOException("Shutoff sleep");
        }
        long now = System.currentTimeMillis();
        driveLaunchRtTx(out, rnd, now, timers);
        driveEthanolOpTx(out, rnd, now);
        String ecuTx = pollNextEcuOpTx(now);
        if (ecuTx != null) {
            Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii(ecuTx), rnd);
            if ("ds2stop".equals(ecuTx)) {
                ds2StreamStopped = true;
            } else if ("ds2start".equals(ecuTx)) {
                timers[1] = now;
                lastDs2StartAtMs = now;
            }
        }
        String cmd = pendingCommand;
        if (cmd != null && !isEcuOpHoldingTelemetry()) {
            pendingCommand = null;
            Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii(cmd), rnd);
        }
        if (pendingDirRefresh) {
            pendingDirRefresh = false;
            Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("dir"), rnd);
            Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("signal"), rnd);
        }
        if (timers[1] == 0L && timers[2] > 0L && !isEcuOpHoldingTelemetry()
                && (now - timers[2] > 1500L || ecuInfo.length() > 0)) {
            Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("ds2start"), rnd);
            timers[1] = now;
            lastDs2StartAtMs = now;
        }
        if (launchAwaitingDs2Resume && !isEcuOpHoldingTelemetry() && !isEthanolOpBusy()
                && launchDs2ResumeStartedAtMs > 0L) {
            boolean sendLcResumeRetry = false;
            synchronized (launchLock) {
                if (launchAwaitingDs2Resume && launchDs2ResumeStartedAtMs > 0L) {
                    if (now < launchDs2ResumeStartedAtMs) {
                        launchDs2ResumeStartedAtMs = now;
                    } else if (launchDs2ResumeRetryCount == 0 && (now - launchDs2ResumeStartedAtMs) >= 3000L) {
                        launchDs2ResumeRetryCount = 1;
                        launchDs2ResumeStartedAtMs = now;
                        sendLcResumeRetry = true;
                    }
                }
            }
            if (sendLcResumeRetry) {
                Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("ds2start"), rnd);
                timers[1] = now;
                lastDs2StartAtMs = now;
                try { com.a8d4.mmi.Ds1HwgRenderer.diag("LC_DS2_RESUME_RETRY"); } catch (Throwable ignored) {}
            }
        }
        if (now - timers[0] >= 3000L) {
            Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("signal"), rnd);
            timers[0] = now;
        }
    }

    private static final boolean HAS_SOCK_TIMEOUT;
    private static final String SOCK_TIMEOUT_ERR;
    private static volatile boolean sockTimeoutDiagLogged = false;
    private static final Object cdcCfgGate = new Object();
    private static int cdcCfgInFlight = 0;
    private static final Object cdcPriorityGate = new Object();
    private static int cdcPriorityInFlight = 0;
    private static final Object cdcScanGate = new Object();
    private static int cdcScanInFlight = 0;
    private static final Object cdcGpsGate = new Object();
    private static int cdcGpsInFlight = 0;
    private static final Object cdcGlobalGate = new Object();
    private static int cdcTotalInFlight = 0;
    private static final long CDC_PENDING_RETRY_MS = 8000L;
    private static final int CDC_MAX_PER_TARGET = 1;
    private static final Hashtable cdcPendingTargets = new Hashtable();

    private static final Object localIpCacheLock = new Object();
    private static String[] cachedLocalIps = null;
    private static long cachedLocalIpsAtMs = 0L;
    private static boolean cachedLocalIpsHasWifi = false;

    private static final Object arpCacheLock = new Object();
    private static String[] cachedArpPeers = null;
    private static long cachedArpAtMs = 0L;
    private static long lastWarmArpAtMs = 0L;

    static {
        boolean ok = false;
        String err = "";
        try {
            Class.forName("java.net.InetSocketAddress");
            Class sockAddrCls = Class.forName("java.net.SocketAddress");
            Socket.class.getMethod("connect", new Class[] { sockAddrCls, Integer.TYPE });
            ok = true;
        } catch (Throwable t) {
            err = t.toString();
        }
        HAS_SOCK_TIMEOUT = ok;
        SOCK_TIMEOUT_ERR = err;
    }

    private static volatile String lastProbeError = "";
    private static volatile String lastDiagMsg = "";
    private static volatile long lastDiagAtMs = 0L;
    private static volatile String lastLoggedIps = null;
    private static volatile String lastLoggedArp = null;

    private static void diagThrottled(String msg) {
        if (msg == null) return;
        long now = System.currentTimeMillis();
        if (msg.equals(lastDiagMsg) && (now - lastDiagAtMs) < 15000L) return;
        lastDiagMsg = msg;
        lastDiagAtMs = now;
        try { com.a8d4.mmi.Ds1HwgRenderer.diag(msg); } catch (Throwable ignored) {}
    }

    private static void warmArpSubnet(String prefix) {
        if (prefix == null || prefix.length() == 0) return;
        DatagramSocket ds = null;
        try {
            ds = new DatagramSocket();
            byte[] empty = new byte[1];
            // Sweep DHCP pool (.100..132 where DS1 sits at .110) and low static (.2..32) only; CDC 1.0/1.1 safe getByName
            for (int i = 100; i <= 132; i++) {
                try {
                    InetAddress addr = InetAddress.getByName(prefix + i);
                    ds.send(new DatagramPacket(empty, 1, addr, 9997));
                } catch (Throwable ignoredHost) {}
                if ((i & 15) == 0) {
                    try { Thread.sleep(8L); } catch (InterruptedException ignored) {}
                }
            }
            for (int i = 2; i <= 32; i++) {
                try {
                    InetAddress addr = InetAddress.getByName(prefix + i);
                    ds.send(new DatagramPacket(empty, 1, addr, 9997));
                } catch (Throwable ignoredHost) {}
                if ((i & 15) == 0) {
                    try { Thread.sleep(8L); } catch (InterruptedException ignored) {}
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (ds != null) {
                try { ds.close(); } catch (Throwable ignored2) {}
            }
        }
    }

    private static void collectArpAndLeases(Vector arpPeers, boolean runCmd) {
        readSubnetPeers("/proc/net/arp", arpPeers, true);
        readSubnetPeers("/tmp/udhcpd.leases", arpPeers, false);
        readSubnetPeers("/var/db/udhcpd.leases", arpPeers, false);
        readSubnetPeers("/var/db/dhcpd.leases", arpPeers, false);
        readSubnetPeers("/etc/dhcpd.leases", arpPeers, false);
        readSubnetPeers("/var/state/dhcp/dhcpd.leases", arpPeers, false);
        readSubnetPeers("/tmp/dhcpd.leases", arpPeers, false);
        readSubnetPeers("/var/run/udhcpd.leases", arpPeers, false);
        readSubnetPeers("/dev/shmem/udhcpd.leases", arpPeers, false);
        if (runCmd) {
            long now = System.currentTimeMillis();
            String[] snap;
            synchronized (arpCacheLock) {
                if (cachedArpPeers == null || (now - cachedArpAtMs) >= 5000L) {
                    Vector tmpCmd = new Vector();
                    readCmdPeers(new String[] { "/bin/ksh", "-c", "PATH=/bin:/sbin:/usr/bin:/usr/sbin:$PATH arp -an 2>/dev/null" }, tmpCmd, false, true);
                    String[] arr = new String[tmpCmd.size()];
                    tmpCmd.copyInto(arr);
                    cachedArpPeers = arr;
                    cachedArpAtMs = System.currentTimeMillis();
                }
                snap = cachedArpPeers;
            }
            for (int i = 0; snap != null && i < snap.length; i++) {
                addUniqueHost(arpPeers, snap[i]);
            }
        }
    }

    /** Discovers non-10.* live ARP/DHCP peers excluding DS1 host(s), safe for external GPS TCP scan. */
    public static String[] discoverArpPeersExcluding(String exclude1, String exclude2) {
        Vector raw = new Vector();
        collectArpAndLeases(raw, true);
        Vector out = new Vector();
        for (int i = 0; i < raw.size(); i++) {
            String p = (String) raw.elementAt(i);
            if (p.startsWith("10.")) continue;
            if (exclude1 != null && exclude1.equals(p)) continue;
            if (exclude2 != null && exclude2.equals(p)) continue;
            addUniqueHost(out, p);
        }
        String[] res = new String[out.size()];
        out.copyInto(res);
        return res;
    }

    /** Connects TCP socket with strict bounded timeout on both J2SE 1.4+ and CDC 1.0. */
    public static Socket connectWithTimeout(String host, int port, int timeoutMs) throws IOException {
        return openSocketWithTimeout(host, port, timeoutMs, 1);
    }

    /** Connects GPS TCP socket on dedicated isolated CDC pool so DS1 discovery probes never contend with GPS. */
    public static Socket connectWithTimeoutForGps(String host, int port, int timeoutMs) throws IOException {
        return openSocketWithTimeout(host, port, timeoutMs, 3);
    }

    private boolean probeTcpAndHold(int gen, String host, int port, int timeoutMs, int poolKind) {
        Socket s = null;
        try {
            s = openSocketWithTimeout((poolKind == 0) ? this : null, gen, host, port, timeoutMs, poolKind);
            storeProbedSocket(host, port, s);
            return true;
        } catch (Throwable t) {
            if (s != null) closeQuietSocket(s);
            if (poolKind <= 1) {
                lastProbeError = t.getClass().getName() + ":" + t.getMessage();
            }
            return false;
        }
    }

    private String[] resolveTargetEndpoint(int gen) throws IOException {
        String[] adopted = peekFreshProbedTarget(4000L);
        if (adopted != null) return adopted;
        if (!HAS_SOCK_TIMEOUT && !sockTimeoutDiagLogged) {
            sockTimeoutDiagLogged = true;
            try { com.a8d4.mmi.Ds1HwgRenderer.diag("DS1_CDC_SOCK_FALLBACK " + SOCK_TIMEOUT_ERR); } catch (Throwable ignored) {}
        }
        String cfgHost = config.ds1Host;
        int cfgPort = config.ds1Port;
        if ("127.0.0.1".equals(cfgHost) || "localhost".equalsIgnoreCase(cfgHost)) {
            return new String[] { cfgHost, String.valueOf(cfgPort) };
        }
        if (activeHost != null && activePort > 0 && probeTcpAndHold(gen, activeHost, activePort, 2500, 0)) {
            return new String[] { activeHost, String.valueOf(activePort) };
        }
        String lastKnownHost = (config != null && config.lastDs1Host != null) ? config.lastDs1Host.trim() : "";
        int lastKnownPort = (config != null && config.lastDs1Port > 0) ? config.lastDs1Port : cfgPort;
        if (lastKnownHost.length() > 0 && !(lastKnownHost.equals(activeHost) && lastKnownPort == activePort)
                && probeTcpAndHold(gen, lastKnownHost, lastKnownPort, 2500, 0)) {
            return new String[] { lastKnownHost, String.valueOf(lastKnownPort) };
        }

        // Check local interfaces (cached 10s-30s): skip 10.* (internal cellular/bridge) unless cfgHost is on 10.*
        String[] localIps = discoverLocalIpv4Addresses(false);
        StringBuffer ipBuf = new StringBuffer();
        boolean onDs1ApSubnet = false;
        Vector scanPrefixes = new Vector();
        for (int i = 0; localIps != null && i < localIps.length; i++) {
            if (i > 0) ipBuf.append(',');
            ipBuf.append(localIps[i]);
            if (localIps[i].startsWith("192.168.4.")) {
                onDs1ApSubnet = true;
            } else if (localIps[i].startsWith("192.168.") || localIps[i].startsWith("172.")) {
                addPrefixFromIp(localIps[i], scanPrefixes);
            }
        }
        String ipSummary = ipBuf.toString();
        if (!ipSummary.equals(lastLoggedIps)) {
            lastLoggedIps = ipSummary;
            try { com.a8d4.mmi.Ds1HwgRenderer.diag("DS1_IPS [" + ipSummary + "] cfg=" + cfgHost + ":" + cfgPort); } catch (Throwable ignored) {}
        }

        // Never probe 192.168.4.* when MMI is confirmed on its own Wi-Fi AP (192.168.1.1 / 172.*)
        boolean skipCfgApStub = (cfgHost != null && cfgHost.startsWith("192.168.4.") && !onDs1ApSubnet && !scanPrefixes.isEmpty());
        boolean probedCfgHost = false;
        if (!skipCfgApStub && !cfgHost.equals(lastKnownHost) && !cfgHost.equals(activeHost)) {
            probedCfgHost = true;
            if (probeTcpAndHold(gen, cfgHost, cfgPort, 550, 0)) {
                return new String[] { cfgHost, String.valueOf(cfgPort) };
            }
        }
        String directErr = lastProbeError;
        if (!isCurrentGen(gen)) throw new IOException("Session released");

        if (onDs1ApSubnet) {
            statusDetail = "Waiting DS1 at " + cfgHost;
            throw new IOException("Wait DS1 " + cfgHost + ":" + cfgPort + " (" + directErr + ")");
        }

        if (scanPrefixes.isEmpty() && localIps != null && localIps.length == 0) {
            statusDetail = "Waiting for Wi-Fi...";
            throw new IOException("No Wi-Fi IP yet (" + directErr + ")");
        }

        // 1. Collect LIVE MAC-resolved ARP & DHCP peers first before any ARP broadcast warm-up
        Vector arpPeers = new Vector();
        collectArpAndLeases(arpPeers, localIps != null && localIps.length > 0);
        long nowPeerMs = System.currentTimeMillis();
        StringBuffer arpBuf = new StringBuffer();
        Vector priority = new Vector();
        Vector httpClientFallback = new Vector();
        for (int i = 0; i < arpPeers.size(); i++) {
            String p = (String) arpPeers.elementAt(i);
            if (p.startsWith("10.") && !cfgHost.startsWith("10.")) continue;
            if (arpBuf.length() > 0) arpBuf.append(',');
            arpBuf.append(p);
            if (isAlreadyProbedHost(p, activeHost, lastKnownHost, cfgHost, probedCfgHost)) continue;
            boolean isKnownDs1 = p.equals(activeHost) || p.equals(lastKnownHost);
            if (!isKnownDs1 && com.a8d4.net.SdLogHttpServer.isRecentHttpClientIp(p, nowPeerMs)) {
                addUniqueHost(httpClientFallback, p);
            } else {
                addUniqueHost(priority, p);
            }
        }
        // Only fall back to probing a recent HTTP client IP (phone) if we have no known DS1 host and no other peers
        if (priority.isEmpty() && lastKnownHost.length() == 0) {
            for (int i = 0; i < httpClientFallback.size(); i++) {
                addUniqueHost(priority, (String) httpClientFallback.elementAt(i));
            }
        }
        String arpSummary = arpBuf.toString();
        if (!arpSummary.equals(lastLoggedArp)) {
            lastLoggedArp = arpSummary;
            try { com.a8d4.mmi.Ds1HwgRenderer.diag("DS1_ARP_LIVE [" + arpSummary + "]"); } catch (Throwable ignored) {}
        }
        if (!arpSummary.equals(lastFailArpSig)) {
            lastFailArpSig = arpSummary;
            if (!systemHoldHint && !standbySuspended) {
                failStreak = 0;
            }
        }

        // Warm ARP only when ZERO live non-10.* peers and NO known DS1 host exist AND cooldown (30s) has elapsed
        long nowArp = System.currentTimeMillis();
        if (priority.isEmpty() && lastKnownHost.length() == 0 && activeHost == null
                && !scanPrefixes.isEmpty() && (nowArp - lastWarmArpAtMs) >= 30000L) {
            lastWarmArpAtMs = nowArp;
            for (int pi = 0; pi < scanPrefixes.size(); pi++) {
                warmArpSubnet((String) scanPrefixes.elementAt(pi));
            }
            try { Thread.sleep(280L); } catch (InterruptedException ignored) {}
            arpPeers.removeAllElements();
            collectArpAndLeases(arpPeers, true);
            for (int i = 0; i < arpPeers.size(); i++) {
                String p = (String) arpPeers.elementAt(i);
                if (p.startsWith("10.") && !cfgHost.startsWith("10.")) continue;
                if (isAlreadyProbedHost(p, activeHost, lastKnownHost, cfgHost, probedCfgHost)) continue;
                addUniqueHost(priority, p);
            }
        }

        int attempt = ++scanAttemptCount;
        int[] ports = (cfgPort == 80) ? new int[] { 80, 9997 } : new int[] { cfgPort };
        statusDetail = "Scanning for DS1...";
        StringBuffer arpTryBuf = new StringBuffer();
        for (int i = 0; i < priority.size() && isCurrentGen(gen); i++) {
            String h = (String) priority.elementAt(i);
            for (int p = 0; p < ports.length && isCurrentGen(gen); p++) {
                if (probeTcpAndHold(gen, h, ports[p], 650, 1)) {
                    return new String[] { h, String.valueOf(ports[p]) };
                }
                if (arpTryBuf.length() < 160) {
                    if (arpTryBuf.length() > 0) arpTryBuf.append(' ');
                    arpTryBuf.append(h).append(':').append(ports[p]).append('=').append(lastProbeError);
                }
            }
        }
        if (arpTryBuf.length() > 0 && (!standbySuspended || standbyFailCount == 0)) {
            diagThrottled("DS1_ARP_TRY " + arpTryBuf.toString());
        }
        if (!isCurrentGen(gen)) throw new IOException("Session released");

        // 2. Only run blind subnet sweep for first-ever discovery (no lastKnownHost and no live ARP peers)
        if ((attempt % 4) != 0 || lastKnownHost.length() > 0 || !priority.isEmpty()) {
            throw new IOException("Wait DS1 on [" + ipSummary + "] arp=[" + arpSummary + "] try=" + attempt);
        }
        if (scanPrefixes.isEmpty()) addUniqueHost(scanPrefixes, "192.168.1.");
        Vector hosts = new Vector();
        for (int pi = 0; pi < scanPrefixes.size(); pi++) {
            String pfx = (String) scanPrefixes.elementAt(pi);
            for (int i = 100; i <= 132; i++) addUniqueHost(hosts, pfx + i);
            for (int i = 2; i <= 32; i++) addUniqueHost(hosts, pfx + i);
        }

        int workers = 4;
        statusDetail = "Scanning for DS1...";
        int chunkSize = 32;
        for (int off = 0; off < hosts.size() && isCurrentGen(gen); off += chunkSize) {
            if (!skipCfgApStub && probeTcpAndHold(gen, cfgHost, cfgPort, 400, 0)) {
                return new String[] { cfgHost, String.valueOf(cfgPort) };
            }
            Vector sub = new Vector();
            int end = Math.min(hosts.size(), off + chunkSize);
            for (int k = off; k < end; k++) sub.addElement(hosts.elementAt(k));
            String hit = scanHostsParallel(sub, cfgPort, gen, workers, 220);
            if (hit != null) {
                return new String[] { hit, String.valueOf(cfgPort) };
            }
        }
        throw new IOException("No DS1 on [" + ipSummary + "] arp=[" + arpSummary + "] (" + directErr + ")");
    }

    private String scanHostsParallel(final Vector hosts, final int port, final int gen, int workers, final int timeoutMs) {
        final int total = hosts.size();
        final int[] cursor = new int[] { 0 };
        final String[] winner = new String[1];
        final Object lock = new Object();
        Thread[] threads = new Thread[Math.min(workers, Math.max(1, total))];
        for (int t = 0; t < threads.length; t++) {
            threads[t] = new Thread(new Runnable() {
                public void run() {
                    while (isCurrentGen(gen)) {
                        String host;
                        synchronized (lock) {
                            if (winner[0] != null || cursor[0] >= total) return;
                            host = (String) hosts.elementAt(cursor[0]++);
                        }
                        if (probeTcp(host, port, timeoutMs, 2)) {
                            synchronized (lock) {
                                if (winner[0] == null) winner[0] = host;
                            }
                            return;
                        }
                    }
                }
            }, "a8d4-probe-" + t);
            threads[t].setPriority(Thread.MIN_PRIORITY);
            threads[t].setDaemon(true);
            threads[t].start();
        }
        long deadline = System.currentTimeMillis() + 3200L;
        for (int t = 0; t < threads.length; t++) {
            while (threads[t].isAlive() && isCurrentGen(gen) && System.currentTimeMillis() < deadline) {
                try { threads[t].join(200L); } catch (InterruptedException ignored) { break; }
            }
        }
        return winner[0];
    }

    /** Returns all non-loopback local private IPv4 addresses on MMI network interfaces (10s/30s TTL cache). */
    public static String[] discoverLocalIpv4Addresses() {
        return discoverLocalIpv4Addresses(false);
    }

    public static String[] discoverLocalIpv4Addresses(boolean force) {
        synchronized (localIpCacheLock) {
            long now = System.currentTimeMillis();
            long ttl = cachedLocalIpsHasWifi ? 30000L : 10000L;
            if (!force && cachedLocalIps != null && (now - cachedLocalIpsAtMs) < ttl) {
                return cachedLocalIps;
            }
            Vector ips = new Vector();
            boolean hasWifi = false;
            try {
                Class niCls = Class.forName("java.net.NetworkInterface");
                Method getNis = niCls.getMethod("getNetworkInterfaces", new Class[0]);
                Enumeration en = (Enumeration) getNis.invoke(null, new Object[0]);
                Method getAddrs = niCls.getMethod("getInetAddresses", new Class[0]);
                while (en != null && en.hasMoreElements()) {
                    Object ni = en.nextElement();
                    Enumeration addrs = (Enumeration) getAddrs.invoke(ni, new Object[0]);
                    while (addrs != null && addrs.hasMoreElements()) {
                        Object a = addrs.nextElement();
                        if (a instanceof InetAddress) {
                            String ip = ((InetAddress) a).getHostAddress();
                            if (ip != null && !ip.startsWith("127.") && !ip.startsWith("169.254.") && ip.indexOf(':') < 0) {
                                addUniqueHost(ips, ip);
                                if (ip.startsWith("192.168.") || ip.startsWith("172.")) hasWifi = true;
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {}
            // Only fork ifconfig -a on QNX when NetworkInterface did not already report a 192.168.*/172.* Wi-Fi subnet
            if (!hasWifi && new java.io.File("/bin/ksh").isFile()) {
                readCmdPeers(new String[] { "/bin/ksh", "-c", "PATH=/bin:/sbin:/usr/bin:/usr/sbin:/usr/nto/bin:$PATH ifconfig -a 2>/dev/null" }, ips, true, false);
                for (int i = 0; i < ips.size(); i++) {
                    String ip = (String) ips.elementAt(i);
                    if (ip.startsWith("192.168.") || ip.startsWith("172.")) {
                        hasWifi = true;
                        break;
                    }
                }
            }
            String[] res = new String[ips.size()];
            ips.copyInto(res);
            cachedLocalIps = res;
            cachedLocalIpsAtMs = System.currentTimeMillis();
            cachedLocalIpsHasWifi = hasWifi;
            return res;
        }
    }

    private static Vector collectLocalSubnetPrefixes() {
        Vector out = new Vector();
        try {
            Class niCls = Class.forName("java.net.NetworkInterface");
            Method getNis = niCls.getMethod("getNetworkInterfaces", new Class[0]);
            Enumeration en = (Enumeration) getNis.invoke(null, new Object[0]);
            Method getAddrs = niCls.getMethod("getInetAddresses", new Class[0]);
            while (en != null && en.hasMoreElements()) {
                Object ni = en.nextElement();
                Enumeration addrs = (Enumeration) getAddrs.invoke(ni, new Object[0]);
                while (addrs != null && addrs.hasMoreElements()) {
                    Object a = addrs.nextElement();
                    if (a instanceof InetAddress) {
                        addPrefixFromIp(((InetAddress) a).getHostAddress(), out);
                    }
                }
            }
        } catch (Throwable ignored) {}
        try {
            InetAddress[] all = InetAddress.getAllByName(InetAddress.getLocalHost().getHostName());
            for (int i = 0; all != null && i < all.length; i++) {
                addPrefixFromIp(all[i].getHostAddress(), out);
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private static void addPrefixFromIp(String ip, Vector prefixes) {
        if (ip == null || ip.startsWith("127.") || ip.startsWith("169.254.") || ip.indexOf(':') >= 0) return;
        int d1 = ip.indexOf('.');
        int d2 = d1 > 0 ? ip.indexOf('.', d1 + 1) : -1;
        int d3 = d2 > 0 ? ip.indexOf('.', d2 + 1) : -1;
        if (d3 > 0) {
            addUniqueHost(prefixes, ip.substring(0, d3 + 1));
        }
    }

    private static void readCmdPeers(String[] cmd, Vector hosts, boolean includeOwnGateway, boolean requireLiveArp) {
        Process p = null;
        InputStream in = null;
        boolean exited = false;
        try {
            p = Runtime.getRuntime().exec(cmd);
            in = p.getInputStream();
            java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            int total = 0;
            long deadline = System.currentTimeMillis() + 2000L;
            while (System.currentTimeMillis() < deadline) {
                while (total < 32768 && in.available() > 0) {
                    int want = Math.min(buf.length, Math.min(in.available(), 32768 - total));
                    if (want <= 0) break;
                    int n = in.read(buf, 0, want);
                    if (n <= 0) break;
                    baos.write(buf, 0, n);
                    total += n;
                }
                if (!exited) {
                    try {
                        p.exitValue();
                        exited = true;
                        break;
                    } catch (IllegalThreadStateException waitEx) {
                        // Still running
                    }
                }
                if (total >= 32768) break;
                try { Thread.sleep(20L); } catch (InterruptedException ie) { break; }
            }
            if (exited) {
                while (total < 32768) {
                    int want = Math.min(buf.length, 32768 - total);
                    if (want <= 0) break;
                    int n = in.read(buf, 0, want);
                    if (n <= 0) break;
                    baos.write(buf, 0, n);
                    total += n;
                }
            }
            if (total > 0) {
                if (requireLiveArp) {
                    parseLiveArpIpv4(new String(baos.toByteArray()), hosts, includeOwnGateway, true);
                } else {
                    parseAnyPrivateIpv4(new String(baos.toByteArray()), hosts, includeOwnGateway);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
            if (p != null) {
                try { p.getErrorStream().close(); } catch (Throwable ignored) {}
                try { p.getOutputStream().close(); } catch (Throwable ignored) {}
                if (!exited) {
                    try { p.destroy(); } catch (Throwable ignored) {}
                }
            }
        }
    }

    private static void parseLiveArpIpv4(String txt, Vector hosts, boolean includeOwnGateway, boolean requireMac) {
        if (txt == null) return;
        int start = 0;
        int len = txt.length();
        while (start < len) {
            int nl = txt.indexOf('\n', start);
            String line = (nl >= 0) ? txt.substring(start, nl) : txt.substring(start);
            start = (nl >= 0) ? nl + 1 : len;
            String low = line.toLowerCase();
            if (low.indexOf("incomplete") >= 0 || low.indexOf("00:00:00:00:00:00") >= 0 || low.indexOf("(0.0.0.0)") >= 0) {
                continue;
            }
            if (requireMac) {
                int colons = 0;
                for (int k = 0; k < line.length(); k++) {
                    if (line.charAt(k) == ':') colons++;
                }
                if (colons < 4) continue;
            }
            parseAnyPrivateIpv4(line, hosts, includeOwnGateway);
        }
    }

    private static void parseAnyPrivateIpv4(String txt, Vector hosts, boolean includeOwnGateway) {
        if (txt == null) return;
        int n = txt.length();
        int i = 0;
        while (i < n) {
            char ch = txt.charAt(i);
            if (ch >= '0' && ch <= '9') {
                int j = i;
                int dots = 0;
                while (j < n) {
                    char c = txt.charAt(j);
                    if (c >= '0' && c <= '9') j++;
                    else if (c == '.') { dots++; j++; }
                    else break;
                }
                if (dots == 3) {
                    String ip = txt.substring(i, j);
                    boolean priv = ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.");
                    if (priv && !ip.endsWith(".0") && !ip.endsWith(".255") && (includeOwnGateway || !ip.endsWith(".1"))) {
                        addUniqueHost(hosts, ip);
                    }
                }
                i = j;
            } else {
                i++;
            }
        }
    }

    private static void addUniqueHost(Vector hosts, String h) {
        if (h == null || h.length() == 0) return;
        for (int i = 0; i < hosts.size(); i++) {
            if (h.equals(hosts.elementAt(i))) return;
        }
        hosts.addElement(h);
    }

    private static void readSubnetPeers(String filePath, Vector hosts, boolean liveArpFilter) {
        java.io.File f = new java.io.File(filePath);
        if (!f.isFile()) return;
        java.io.FileInputStream in = null;
        try {
            in = new java.io.FileInputStream(f);
            byte[] buf = new byte[8192];
            int n = in.read(buf);
            if (n > 0) {
                String txt = new String(buf, 0, n);
                if (liveArpFilter) parseLiveArpIpv4(txt, hosts, false, true);
                else parseAnyPrivateIpv4(txt, hosts, false);
            }
        } catch (Throwable ignored) {
        } finally {
            if (in != null) {
                try { in.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private static boolean probeTcp(String host, int port, int timeoutMs, int poolKind) {
        Socket s = null;
        try {
            s = openSocketWithTimeout(host, port, timeoutMs, poolKind);
            return true;
        } catch (Throwable t) {
            if (poolKind <= 1) {
                lastProbeError = t.getClass().getName() + ":" + t.getMessage();
            }
            return false;
        } finally {
            if (s != null) {
                try { s.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private static Socket openSocketWithTimeout(final String host, final int port, int timeoutMs) throws IOException {
        return openSocketWithTimeout(host, port, timeoutMs, 0);
    }

    private static boolean isAlreadyProbedHost(String h, String activeH, String lastKnownH, String cfgH, boolean probedCfg) {
        if (h == null || h.length() == 0) return true;
        if (activeH != null && h.equals(activeH)) return true;
        if (lastKnownH != null && lastKnownH.length() > 0 && h.equals(lastKnownH)) return true;
        if (probedCfg && cfgH != null && h.equals(cfgH)) return true;
        return false;
    }

    private static Socket openSocketWithTimeout(final String host, final int port, int timeoutMs, final int poolKind) throws IOException {
        return openSocketWithTimeout(null, 0, host, port, timeoutMs, poolKind);
    }

    /** Connects with strict bounded timeout on BOTH J2SE 1.4+ and CDC 1.0 (isolating cfgHost, ARP priority, and scan pools). */
    private static Socket openSocketWithTimeout(final Ds1State owner, final int ownerGen, final String host, final int port, int timeoutMs, final int poolKind) throws IOException {
        if (HAS_SOCK_TIMEOUT) {
            Socket s = null;
            try {
                Class addrCls = Class.forName("java.net.InetSocketAddress");
                Class sockAddrCls = Class.forName("java.net.SocketAddress");
                Constructor ctor = addrCls.getConstructor(new Class[] { String.class, Integer.TYPE });
                Object endpoint = ctor.newInstance(new Object[] { host, new Integer(port) });
                s = new Socket();
                Method m = Socket.class.getMethod("connect", new Class[] { sockAddrCls, Integer.TYPE });
                m.invoke(s, new Object[] { endpoint, new Integer(timeoutMs) });
                return s;
            } catch (Throwable t) {
                if (s != null) try { s.close(); } catch (Throwable ignored) {}
                if (t instanceof java.lang.reflect.InvocationTargetException) {
                    Throwable cause = ((java.lang.reflect.InvocationTargetException) t).getTargetException();
                    if (cause instanceof IOException) throw (IOException) cause;
                }
                throw new IOException("Connect failed: " + t.toString());
            }
        }

        final Object gate = (poolKind == 0) ? cdcCfgGate
                : ((poolKind == 1) ? cdcPriorityGate
                : ((poolKind == 3) ? cdcGpsGate : cdcScanGate));
        final int maxInFlight = (poolKind == 2) ? 12 : ((poolKind == 3) ? 4 : 8);
        final String targetKey = String.valueOf(host) + ":" + port;
        boolean enteredTarget = false;
        long nowOpen = System.currentTimeMillis();
        synchronized (cdcPendingTargets) {
            long[] st = (long[]) cdcPendingTargets.get(targetKey);
            if (st != null && st[1] > 0L) {
                if (st[1] >= CDC_MAX_PER_TARGET || (nowOpen - st[0]) < CDC_PENDING_RETRY_MS) {
                    throw new IOException("Connect pending " + targetKey);
                }
                st[0] = nowOpen;
                st[1]++;
            } else {
                cdcPendingTargets.put(targetKey, new long[] { nowOpen, 1L });
            }
            enteredTarget = true;
        }
        boolean enteredPool = false;
        boolean enteredGlobal = false;
        try {
            synchronized (cdcGlobalGate) {
                if (cdcTotalInFlight >= 16) {
                    throw new IOException("Connect busy (global cap)");
                }
                cdcTotalInFlight++;
                enteredGlobal = true;
            }
            synchronized (gate) {
                int cur = (poolKind == 0) ? cdcCfgInFlight
                        : ((poolKind == 1) ? cdcPriorityInFlight
                        : ((poolKind == 3) ? cdcGpsInFlight : cdcScanInFlight));
                long waitDeadline = System.currentTimeMillis() + Math.max(250L, timeoutMs);
                while (cur >= maxInFlight) {
                    if (System.currentTimeMillis() >= waitDeadline) {
                        throw new IOException("Connect busy");
                    }
                    try { gate.wait(80L); } catch (InterruptedException ignored) { break; }
                    cur = (poolKind == 0) ? cdcCfgInFlight
                            : ((poolKind == 1) ? cdcPriorityInFlight
                            : ((poolKind == 3) ? cdcGpsInFlight : cdcScanInFlight));
                }
                if (poolKind == 0) cdcCfgInFlight++;
                else if (poolKind == 1) cdcPriorityInFlight++;
                else if (poolKind == 3) cdcGpsInFlight++;
                else cdcScanInFlight++;
                enteredPool = true;
            }
            final Socket[] res = new Socket[1];
            final IOException[] err = new IOException[1];
            final boolean[] callerAbandoned = new boolean[] { false };
            final boolean decrementGlobalInsideThread = enteredGlobal;
            final boolean decrementPoolInsideThread = enteredPool;
            final boolean decrementTargetInsideThread = enteredTarget;
            enteredGlobal = false;
            enteredPool = false;
            enteredTarget = false;
            Thread ct = new Thread(new Runnable() {
                public void run() {
                    try {
                        Socket s = new Socket(host, port);
                        synchronized (res) {
                            if (callerAbandoned[0]) {
                                boolean adopted = false;
                                if (owner != null && poolKind == 0) {
                                    adopted = owner.tryAdoptLateSocket(ownerGen, host, port, s);
                                }
                                if (!adopted) {
                                    try { s.close(); } catch (Throwable ignored) {}
                                }
                            } else {
                                res[0] = s;
                            }
                        }
                    } catch (IOException ioe) {
                        err[0] = ioe;
                    } catch (Throwable t) {
                        err[0] = new IOException(t.toString());
                    } finally {
                        if (decrementTargetInsideThread) {
                            synchronized (cdcPendingTargets) {
                                long[] st = (long[]) cdcPendingTargets.get(targetKey);
                                if (st != null) {
                                    st[1]--;
                                    if (st[1] <= 0L) cdcPendingTargets.remove(targetKey);
                                }
                            }
                        }
                        if (decrementPoolInsideThread) {
                            synchronized (gate) {
                                if (poolKind == 0) cdcCfgInFlight = Math.max(0, cdcCfgInFlight - 1);
                                else if (poolKind == 1) cdcPriorityInFlight = Math.max(0, cdcPriorityInFlight - 1);
                                else if (poolKind == 3) cdcGpsInFlight = Math.max(0, cdcGpsInFlight - 1);
                                else cdcScanInFlight = Math.max(0, cdcScanInFlight - 1);
                                gate.notifyAll();
                            }
                        }
                        if (decrementGlobalInsideThread) {
                            synchronized (cdcGlobalGate) {
                                cdcTotalInFlight = Math.max(0, cdcTotalInFlight - 1);
                            }
                        }
                    }
                }
            }, "a8d4-sock");
            ct.setDaemon(true);
            ct.start();
            try { ct.join(timeoutMs); } catch (InterruptedException ignored) {}
            synchronized (res) {
                if (res[0] != null) return res[0];
                callerAbandoned[0] = true;
            }
            if (err[0] != null) throw err[0];
            throw new IOException("Connect timeout " + timeoutMs + "ms");
        } finally {
            if (enteredPool) {
                synchronized (gate) {
                    if (poolKind == 0) cdcCfgInFlight = Math.max(0, cdcCfgInFlight - 1);
                    else if (poolKind == 1) cdcPriorityInFlight = Math.max(0, cdcPriorityInFlight - 1);
                    else if (poolKind == 3) cdcGpsInFlight = Math.max(0, cdcGpsInFlight - 1);
                    else cdcScanInFlight = Math.max(0, cdcScanInFlight - 1);
                    gate.notifyAll();
                }
            }
            if (enteredGlobal) {
                synchronized (cdcGlobalGate) {
                    cdcTotalInFlight = Math.max(0, cdcTotalInFlight - 1);
                }
            }
            if (enteredTarget) {
                synchronized (cdcPendingTargets) {
                    long[] st = (long[]) cdcPendingTargets.get(targetKey);
                    if (st != null) {
                        st[1]--;
                        if (st[1] <= 0L) cdcPendingTargets.remove(targetKey);
                    }
                }
            }
        }
    }

    public boolean isSigReceived() { return sigReceived; }
    public int getSigEths() { return sigEths; }
    public int getSigFs() { return sigFs; }
    public String getEthanolManualScriptPath() { return ethanolManualScriptPath; }
    public String getCachedCsvStatusLine() { return cachedCsvStatusLine; }

    /** True when a physical flex sensor is connected & actively sending to the ECU (manual locked out). */
    public boolean isPhysicalEthanolSensorActive() {
        return sigReceived && sigEths == 1 && sigFs == 0;
    }

    /** True only when live, SIG received, no active physical sensor, and validated /worm/ Ethanol script discovered. */
    public boolean isManualEthanolAdjustable() {
        return state == STATE_CONNECTED_STREAMING
                && sigReceived
                && !isPhysicalEthanolSensorActive()
                && ethanolManualScriptPath != null
                && ethanolManualScriptPath.length() > 0;
    }

    public boolean isEthanolOpBusy() { return ethanolOpState != ETH_OP_IDLE; }
    public int getEthanolOpDoneSeq() { return ethanolOpDoneSeq; }
    public String getEthanolOpLastResult() { return ethanolOpLastResult; }
    public boolean isEthanolOpLastOk() { return ethanolOpLastOk; }

    /** Helper for HWG UI tests to configure sensor state deterministically without a live socket. */
    public void setEthanolSensorStateForTest(boolean sigRec, int eths, int fs, String scriptPath) {
        this.sigReceived = sigRec;
        this.sigEths = eths;
        this.sigFs = fs;
        this.ethanolManualScriptPath = scriptPath;
    }

    public String requestManualEthanolSet(int pct) {
        if (shutoffSilenceActive) {
            exitShutoffSilence("USER_ECU_ACTION", false);
        }
        if (pct < 1 || pct > 99) return "Ethanol must be 1-99%";
        if (state != STATE_CONNECTED_STREAMING) return "DS1 not connected";
        if (isPhysicalEthanolSensorActive()) return "Flex sensor active - manual blocked";
        String path = ethanolManualScriptPath;
        if (!sigReceived || path == null || path.length() == 0) {
            return "Manual ethanol not supported";
        }
        synchronized (ethanolOpLock) {
            if (ethanolOpState != ETH_OP_IDLE) return "Ethanol write already in progress";
            ethanolTargetPct = pct;
            ethanolRunPath = path;
            ethanolOpState = ETH_OP_STOPPING_DS2;
            ethanolOpStartedAtMs = System.currentTimeMillis();
            ethanolStopSentAtMs = 0L;
            ethanolPendingTx = null;
            ethanolOpFailed = false;
            ethanolOpDetail = "";
        }
        return null;
    }

    private void driveEthanolOpTx(OutputStream out, Random rnd, long now) throws IOException {
        String toSend = null;
        boolean sendDs2Start = false;
        synchronized (ethanolOpLock) {
            if (ethanolPendingTx != null) {
                toSend = ethanolPendingTx;
                ethanolPendingTx = null;
            } else if (ethanolOpState == ETH_OP_STOPPING_DS2) {
                toSend = "ds2stop";
                ethanolStopSentAtMs = now;
                ethanolOpState = ETH_OP_WAIT_STOP;
            } else if (ethanolOpState == ETH_OP_WAIT_STOP && ethanolStopSentAtMs > 0L && (now - ethanolStopSentAtMs) >= 500L) {
                toSend = "run" + ethanolRunPath;
                ethanolOpState = ETH_OP_WAIT_PROMPT;
            } else if (ethanolOpState != ETH_OP_IDLE && ethanolOpStartedAtMs > 0L && (now - ethanolOpStartedAtMs) >= 12000L) {
                if (ethanolOpState == ETH_OP_WAIT_PROMPT) {
                    toSend = "answerNo";
                }
                sendDs2Start = true;
                ethanolOpState = ETH_OP_IDLE;
                ethanolOpLastOk = false;
                ethanolOpLastResult = "Manual ethanol timed out";
                ethanolOpDoneSeq++;
            }
        }
        if (toSend != null) {
            Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii(toSend), rnd);
            if ("ds2stop".equals(toSend)) {
                ds2StreamStopped = true;
            } else if ("ds2start".equals(toSend)) {
                lastDs2StartAtMs = now;
            }
        }
        if (sendDs2Start) {
            Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("ds2start"), rnd);
            lastDs2StartAtMs = now;
        }
    }

    public static String formatLe16Hex(int val) {
        int lo = val & 0xFF;
        int hi = (val >> 8) & 0xFF;
        String sLo = Integer.toHexString(lo);
        String sHi = Integer.toHexString(hi);
        return (sLo.length() == 1 ? ("0" + sLo) : sLo) + (sHi.length() == 1 ? ("0" + sHi) : sHi);
    }

    /** Parses DS1 interactive '?' prompt and builds validated numeric answer frame or null (fail closed). */
    public static String buildEthanolAnswerFromPrompt(String promptMsg, int pct) {
        if (promptMsg == null || !promptMsg.startsWith("?") || pct < 0 || pct > 100) return null;
        int br = promptMsg.indexOf('[');
        if (br <= 0 || br + 1 >= promptMsg.length()) return null;
        String html = promptMsg.substring(br + 1);
        if (html.indexOf("id=\"answer_txt\"") < 0 && html.indexOf("id='answer_txt'") < 0) {
            return null;
        }
        int jsAt = html.indexOf("javascript:answer(");
        if (jsAt < 0) jsAt = html.indexOf("answer(");
        if (jsAt < 0) return null;
        int openParen = html.indexOf('(', jsAt);
        if (openParen < 0 || openParen + 1 >= html.length()) return null;
        String afterParen = html.substring(openParen + 1).trim();
        if (afterParen.startsWith("'") || afterParen.startsWith("\"")) {
            char q = afterParen.charAt(0);
            int endQ = afterParen.indexOf(q, 1);
            if (endQ <= 1) return null;
            String pfx = afterParen.substring(1, endQ);
            if (pfx.length() < 4 || pfx.length() > 16) return null;
            for (int i = 0; i < pfx.length(); i++) {
                char c = pfx.charAt(i);
                boolean isHex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
                if (!isHex) return null;
            }
            String tail = afterParen.substring(endQ + 1);
            int leAt = tail.indexOf("+le16(");
            if (leAt < 0) return null;
            int depth = 1;
            int scan = leAt + 6;
            while (scan < tail.length() && depth > 0) {
                char sc = tail.charAt(scan);
                if (sc == '(') depth++;
                else if (sc == ')') depth--;
                scan++;
            }
            String insideLe = tail.substring(leAt + 6, scan);
            int rawVal = (insideLe.indexOf("*10") >= 0) ? (pct * 10) : pct;
            return "answer" + pfx + formatLe16Hex(rawVal);
        }
        if (afterParen.startsWith(")")) {
            return "answer" + pct;
        }
        return null;
    }

    /** Discovers validated /worm/*.csv script with Info=="Ethanol manual set" from DIR entries. */
    public static String findSafeEthanolScriptPath(Vector dirEntries) {
        if (dirEntries == null) return null;
        for (int i = 0; i < dirEntries.size(); i++) {
            Object obj = dirEntries.elementAt(i);
            if (!(obj instanceof Hashtable)) continue;
            Hashtable item = (Hashtable) obj;
            Object pObj = item.get("Path");
            Object iObj = item.get("Info");
            if (!(pObj instanceof String) || !(iObj instanceof String)) continue;
            String path = ((String) pObj).trim();
            String info = ((String) iObj).trim();
            if (!"Ethanol manual set".equalsIgnoreCase(info)) continue;
            if (!path.startsWith("/worm/") || !path.endsWith(".csv")) continue;
            if (path.indexOf(',') >= 0 || path.indexOf('\n') >= 0 || path.indexOf('\r') >= 0) continue;
            String lowPath = path.toLowerCase();
            String lowInfo = info.toLowerCase();
            if (lowPath.endsWith("monitors.csv") || info.startsWith("_")) continue;
            if (lowPath.indexOf("flash") >= 0 || lowPath.indexOf("stock") >= 0
                    || lowInfo.indexOf("flash") >= 0 || lowInfo.indexOf("stock") >= 0) {
                continue;
            }
            return path;
        }
        return null;
    }

    private static int jsonInt(Hashtable h, String key, int defVal) {
        if (h == null) return defVal;
        Object v = h.get(key);
        if (v instanceof Number) return (int) Math.round(((Number) v).doubleValue());
        if (v instanceof String) {
            try { return Integer.parseInt(((String) v).trim()); } catch (Throwable ignored) {}
        }
        return defVal;
    }

    private static long jsonLong(Hashtable h, String key, long defVal) {
        if (h == null) return defVal;
        Object v = h.get(key);
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof String) {
            try { return Long.parseLong(((String) v).trim()); } catch (Throwable ignored) {}
        }
        return defVal;
    }

    private static String jsonStr(Hashtable h, String key) {
        if (h == null) return "";
        Object v = h.get(key);
        return (v instanceof String) ? ((String) v).trim() : "";
    }

    private void applyJsonMessageObj(Object obj) {
        if (!(obj instanceof Hashtable)) return;
        Hashtable h = (Hashtable) obj;
        if (h.get("VER") instanceof Hashtable) {
            Hashtable ver = (Hashtable) h.get("VER");
            String info = jsonStr(ver, "obdInfo");
            if (info.length() > 0) {
                ecuInfo = info;
                launchEcuSupported = isLaunchControlSupportedEcu(info);
            }
            String firm = jsonStr(ver, "obdFirm");
            if (firm.length() == 0) firm = jsonStr(ver, "facFirm");
            if (firm.length() > 0) verObdFirm = firm;
            String worm = jsonStr(ver, "obdWorm");
            if (worm.length() > 0) verObdWorm = worm;
            String vin = jsonStr(ver, "vin");
            if (vin.length() > 0) verVin = vin;
            String ecutxt = jsonStr(ver, "ecutxt");
            if (ecutxt.length() > 0) verEcuTxt = ecutxt;
            verEcuStatus = jsonInt(ver, "ecu", verEcuStatus);
            verSeq++;
            String builtStatus = buildCsvStatusLine();
            cachedCsvStatusLine = builtStatus;
            if (logger != null) {
                logger.updateHeaderStatusLine(builtStatus);
            }
        }
        if (h.get("SIG") instanceof Hashtable) {
            Hashtable sig = (Hashtable) h.get("SIG");
            sigEths = jsonInt(sig, "ETHS", sigEths);
            sigFs = jsonInt(sig, "FS", sigFs);
            sigEthv = jsonInt(sig, "ETHV", sigEthv);
            String ssid = jsonStr(sig, "SSID");
            if (ssid.length() > 0) sigSsid = ssid;
            String ip = jsonStr(sig, "IP");
            if (ip.length() > 0) sigIp = ip;
            sigRssi = jsonInt(sig, "RSSI", sigRssi);
            sigReceived = true;
        }
        if (h.get("ECUS") instanceof Hashtable) {
            Hashtable ecus = (Hashtable) h.get("ECUS");
            if (ecus.get("list") instanceof Vector) {
                Vector el = (Vector) ecus.get("list");
                Vector clean = new Vector();
                for (int i = 0; i < el.size(); i++) {
                    Object o = el.elementAt(i);
                    if (o instanceof String) {
                        String s = ((String) o).trim();
                        if (s.length() > 0) clean.addElement(s);
                    }
                }
                String[] arrE = new String[clean.size()];
                clean.copyInto(arrE);
                discoveredEcus = arrE;
            }
        }
        if (h.containsKey("FRE")) dirFreeBytes = jsonLong(h, "FRE", dirFreeBytes);
        if (h.containsKey("TOT")) dirTotalBytes = jsonLong(h, "TOT", dirTotalBytes);
        if (h.get("DIR") instanceof Vector) {
            Vector rawDir = (Vector) h.get("DIR");
            String found = findSafeEthanolScriptPath(rawDir);
            if (found != null) {
                ethanolManualScriptPath = found;
            }
            Vector parsed = new Vector();
            String dtcRead = "";
            String dtcClear = "";
            String calFlash = "";
            int maxKeep = Math.min(rawDir.size(), 96);
            for (int i = 0; i < maxKeep; i++) {
                Object itemObj = rawDir.elementAt(i);
                if (!(itemObj instanceof Hashtable)) continue;
                Hashtable item = (Hashtable) itemObj;
                String p = jsonStr(item, "Path");
                if (p.length() == 0) continue;
                long sz = jsonLong(item, "Size", 0L);
                String inf = jsonStr(item, "Info");
                parsed.addElement(new DirEntry(p, sz, inf));
                String lp = p.toLowerCase();
                String li = inf.toLowerCase();
                if (p.startsWith("/worm/") && lp.endsWith(".csv")
                        && lp.indexOf("flash") < 0 && li.indexOf("flash") < 0
                        && lp.indexOf("stock") < 0 && li.indexOf("stock") < 0) {
                    if ("clear fault codes".equals(li) || lp.endsWith("_reset.csv")
                            || ((li.indexOf("dtc") >= 0 || lp.indexOf("dtc") >= 0)
                            && (li.indexOf("clear") >= 0 || li.indexOf("erase") >= 0 || lp.indexOf("clear") >= 0))) {
                        if (dtcClear.length() == 0) dtcClear = p;
                    } else if ("read fault codes".equals(li) || lp.endsWith("_dtc.csv")
                            || li.indexOf("dtc") >= 0 || lp.indexOf("dtc") >= 0) {
                        if (dtcRead.length() == 0) dtcRead = p;
                    }
                } else if (p.startsWith("/worm/") && lp.endsWith("_flashdata.dcsv")
                        && li.startsWith("cal flash")
                        && lp.indexOf("exploited") < 0 && lp.indexOf("stock") < 0
                        && li.indexOf("full") < 0 && li.indexOf("stock") < 0) {
                    if (calFlash.length() == 0) calFlash = p;
                }
            }
            DirEntry[] arr = new DirEntry[parsed.size()];
            parsed.copyInto(arr);
            dirEntries = arr;
            if (dtcRead.length() > 0) discoveredDtcReadPath = dtcRead;
            if (dtcClear.length() > 0) discoveredDtcClearPath = dtcClear;
            if (calFlash.length() > 0) discoveredCalFlashPath = calFlash;
            dirSeq++;
        }
    }

    /** Test/demo hook to feed VER/DIR/SIG JSON directly through handleTextMessage. */
    public void injectTextMessageForTest(String jsonText) {
        handleTextMessage(jsonText);
    }

    private void onEthanolPromptLocked(String txt) {
        if (ethanolOpState == ETH_OP_WAIT_PROMPT) {
            String ans = buildEthanolAnswerFromPrompt(txt, ethanolTargetPct);
            if (ans != null) {
                ethanolPendingTx = ans;
                ethanolOpState = ETH_OP_WAIT_DONE;
            } else {
                ethanolPendingTx = "answerNo";
                ethanolOpFailed = true;
                ethanolOpDetail = "Unexpected DS1 prompt - cancelled";
                ethanolOpState = ETH_OP_WAIT_DONE;
            }
        } else {
            ethanolPendingTx = "answerNo";
            ethanolOpFailed = true;
            ethanolOpDetail = "Unexpected second prompt - cancelled";
        }
    }

    private void onEthanolStatusLocked(String txt) {
        String s = txt.length() > 1 ? txt.substring(1).trim() : "";
        if (s.startsWith("[")) s = s.substring(1).trim();
        else if (s.startsWith("_z")) s = s.substring(2).trim();
        String low = s.toLowerCase();
        if (low.equals("no") || low.startsWith("cancel") || low.startsWith("error") || low.startsWith("fail")) {
            ethanolOpFailed = true;
        }
        if (s.length() > 48) s = s.substring(0, 48);
        if (s.length() > 0) ethanolOpDetail = s;
    }

    private void onEthanolNotBusyLocked() {
        ethanolPendingTx = "ds2start";
        ethanolOpState = ETH_OP_IDLE;
        ethanolOpLastOk = !ethanolOpFailed;
        ethanolOpLastResult = ethanolOpFailed
                ? (ethanolOpDetail.length() > 0 ? ethanolOpDetail : "Ethanol write cancelled")
                : ("Manual Ethanol Saved: E" + ethanolTargetPct + "%");
        ethanolOpDoneSeq++;
    }

    public boolean isEcuOpBusy() {
        return ecuOpState != ECU_OP_IDLE;
    }

    /** Stops active telemetry, executes DTC read script, captures fault lines, and resumes telemetry. */
    public String requestDtcRead() {
        if (shutoffSilenceActive) {
            exitShutoffSilence("USER_ECU_ACTION", false);
        }
        if (!wsConnected && state != STATE_CONNECTED_STREAMING) return "Connect DS1 first";
        String path = discoveredDtcReadPath;
        if (path == null || path.length() == 0) return "DTC script not discovered in DIR";
        synchronized (ethanolOpLock) {
            if (ethanolOpState != ETH_OP_IDLE) return "Ethanol write in progress";
        }
        synchronized (ecuOpLock) {
            if (ecuOpState != ECU_OP_IDLE || calFlashStage != CAL_IDLE) return "ECU operation already in progress";
            ecuOpState = ECU_OP_DTC_READ_STOP;
            ecuOpSentStop = false;
            ecuOpStopSentAtMs = 0L;
            ecuOpStartedAtMs = System.currentTimeMillis();
            ecuOpPendingTx = null;
            ecuStarLines.removeAllElements();
            lastDtcSummary = "Reading DTCs...";
            dtcOpSeq++;
        }
        return null;
    }

    /** Clears ECU fault codes via discovered Reset script (works with Ignition ON or Engine Running). */
    public String requestDtcClear() {
        if (shutoffSilenceActive) {
            exitShutoffSilence("USER_ECU_ACTION", false);
        }
        if (!wsConnected && state != STATE_CONNECTED_STREAMING) return "Connect DS1 first";
        String path = discoveredDtcClearPath;
        if (path == null || path.length() == 0) return "DTC clear script not discovered in DIR";
        synchronized (ethanolOpLock) {
            if (ethanolOpState != ETH_OP_IDLE) return "Ethanol write in progress";
        }
        synchronized (ecuOpLock) {
            if (ecuOpState != ECU_OP_IDLE || calFlashStage != CAL_IDLE) return "ECU operation already in progress";
            ecuOpState = ECU_OP_DTC_CLEAR_STOP;
            ecuOpSentStop = false;
            ecuOpStopSentAtMs = 0L;
            ecuOpStartedAtMs = System.currentTimeMillis();
            ecuOpPendingTx = null;
            ecuStarLines.removeAllElements();
            lastDtcSummary = "Clearing DTCs...";
            dtcOpSeq++;
        }
        return null;
    }

    /** Starts verified Calibration-Only flash (blocks Full Flash / _STOCK.bin / running engine / low battery). */
    public String requestCalFlash(String tunePath) {
        if (shutoffSilenceActive) {
            exitShutoffSilence("USER_ECU_ACTION", false);
        }
        if (state != STATE_CONNECTED_STREAMING) return "Connect DS1 streaming first";
        long pktAge = getLastPacketAgeMs();
        if (pktAge < 0L || pktAge > 2500L) return "Waiting for live DS1 telemetry";
        String script = discoveredCalFlashPath;
        if (script == null || script.length() == 0) return "Cal flash script missing in DIR";
        if (tunePath == null) return "No tune file selected";
        String tp = tunePath.trim();
        String ltp = tp.toLowerCase();
        if ((!ltp.endsWith(".bin") && !ltp.endsWith(".ben")) || ltp.endsWith("_stock.bin")
                || tp.indexOf(',') >= 0 || tp.indexOf('\n') >= 0 || tp.indexOf('\r') >= 0 || tp.indexOf("..") >= 0) {
            return "Only custom .bin/.ben calibration tunes allowed";
        }
        Ds1Protocol.TelemetryFrame snap = snapshot();
        if (Double.isNaN(snap.rpm)) return "Blocked: RPM telemetry missing";
        if (snap.rpm > 100.0) return "Blocked: Engine must be OFF";
        Ds1Protocol.Channel[] chArr = channels;
        Ds1Protocol.ChannelRefs refs = channelRefs;
        boolean battChannelAbsent = (chArr != null && chArr.length > 0 && refs != null
                && refs.ubsq == null && refs.ub_w == null && refs.ubsq_w == null && refs.ub == null);
        if (!battChannelAbsent && (Double.isNaN(snap.battVolts) || snap.battVolts <= 0.5)) {
            return "Blocked: ECU Batt telemetry missing";
        }
        if (!Double.isNaN(snap.battVolts) && snap.battVolts > 0.5 && snap.battVolts < 11.2) {
            return "Blocked: ECU Batt " + foFixed1(snap.battVolts) + "V (<11.2V)";
        }
        boolean lowBattWarn = (!Double.isNaN(snap.battVolts) && snap.battVolts >= 11.2 && snap.battVolts < 12.0);
        String startDetail = battChannelAbsent
                ? "Caution: ECU Batt not in monitors (use charger)"
                : (lowBattWarn
                    ? ("Caution: ECU Batt " + foFixed1(snap.battVolts) + "V (turn off HVAC/lights)")
                    : "Pausing DS1 telemetry...");
        synchronized (ethanolOpLock) {
            if (ethanolOpState != ETH_OP_IDLE) return "Ethanol write in progress";
        }
        synchronized (ecuOpLock) {
            if (ecuOpState != ECU_OP_IDLE || calFlashStage != CAL_IDLE) return "ECU operation already in progress";
            calPendingTunePath = tp;
            calPromptText = "Starting calibration flash...";
            calStatusDetail = startDetail;
            calFaultCodes = "";
            calSawFaultBanner = false;
            calFlashCurKb = 0;
            calFlashTotalKb = 0;
            calFlashSawComplete = false;
            calStopSent = false;
            calStopSentAtMs = 0L;
            calStageSinceMs = System.currentTimeMillis();
            calFlashStage = CAL_STOPPING_DS2;
            ecuOpPendingTx = null;
            calFlashSeq++;
        }
        return null;
    }

    public boolean respondCalFlashPrompt(boolean yes) {
        synchronized (ecuOpLock) {
            if (calFlashStage != CAL_PROMPT_CONFIRM && calFlashStage != CAL_PROMPT_FAULTS) return false;
            ecuOpPendingTx = yes ? "answerYes" : "answerNo";
            if (yes) {
                calFlashStage = CAL_FLASHING;
                calStatusDetail = "Do not unplug DS1 or turn off ignition!";
            } else {
                calFlashStage = CAL_ERROR;
                calStatusDetail = "Calibration flash cancelled";
                ecuOpPendingTx = "answerNo";
            }
            calStageSinceMs = System.currentTimeMillis();
            calFlashSeq++;
            return true;
        }
    }

    public boolean confirmCalIgnCycled() {
        synchronized (ecuOpLock) {
            if (calFlashStage != CAL_WAIT_IGN_OFF) return false;
            calFlashStage = CAL_WAIT_CLEAR_DTCS;
            calStatusDetail = "Turn Ignition ON (Engine OFF), wait for DS1, then Clear DTCs";
            calStageSinceMs = System.currentTimeMillis();
            calFlashSeq++;
            return true;
        }
    }

    public String triggerPostFlashClearDtcs() {
        String path = discoveredDtcClearPath;
        if (path == null || path.length() == 0) path = "/worm/MED17_1_1_Reset.csv";
        if (!wsConnected) {
            return "Waiting for DS1 to reconnect (Turn Ignition ON)...";
        }
        synchronized (ecuOpLock) {
            if (calFlashStage != CAL_WAIT_CLEAR_DTCS) {
                return "Not ready to clear post-flash DTCs";
            }
            calFlashStage = CAL_CLEARING_DTCS;
            calStageSinceMs = System.currentTimeMillis();
            calStatusDetail = "Clearing ECU fault codes...";
            ecuOpPendingTx = "run" + path;
            calFlashSeq++;
            return null;
        }
    }

    public void finishCalFlashAndResume() {
        synchronized (ecuOpLock) {
            calFlashStage = CAL_IDLE;
            calPendingTunePath = "";
            calPromptText = "";
            calStatusDetail = "";
            calFaultCodes = "";
            calSawFaultBanner = false;
            calFlashCurKb = 0;
            calFlashTotalKb = 0;
            calFlashSawComplete = false;
            if (wsConnected || state == STATE_CONNECTED_STREAMING) {
                ecuOpPendingTx = "ds2start";
                pendingDirRefresh = true;
            }
            calFlashSeq++;
        }
    }

    public String pollNextEcuOpTx(long now) {
        synchronized (ecuOpLock) {
            if (ecuOpPendingTx != null) {
                String tx = ecuOpPendingTx;
                ecuOpPendingTx = null;
                return tx;
            }
            if (ecuOpState == ECU_OP_DTC_READ_STOP || ecuOpState == ECU_OP_DTC_CLEAR_STOP) {
                if (!ecuOpSentStop) {
                    ecuOpSentStop = true;
                    ecuOpStopSentAtMs = now;
                    return "ds2stop";
                }
                if (ecuOpStopSentAtMs > 0L && (now - ecuOpStopSentAtMs) >= 400L) {
                    boolean isRead = (ecuOpState == ECU_OP_DTC_READ_STOP);
                    ecuOpState = isRead ? ECU_OP_DTC_READ_RUN : ECU_OP_DTC_CLEAR_RUN;
                    ecuOpStartedAtMs = now;
                    return "run" + (isRead ? discoveredDtcReadPath : discoveredDtcClearPath);
                }
            } else if ((ecuOpState == ECU_OP_DTC_READ_RUN || ecuOpState == ECU_OP_DTC_CLEAR_RUN)
                    && ecuOpStartedAtMs > 0L && (now - ecuOpStartedAtMs) >= 15000L) {
                ecuOpState = ECU_OP_IDLE;
                lastDtcSummary = "DTC request timed out";
                dtcOpSeq++;
                return "ds2start";
            }

            if (calFlashStage == CAL_STOPPING_DS2) {
                if (!calStopSent) {
                    calStopSent = true;
                    calStopSentAtMs = now;
                    return "ds2stop";
                }
                if (calStopSentAtMs > 0L && (now - calStopSentAtMs) >= 500L) {
                    calFlashStage = CAL_STARTING;
                    calStageSinceMs = now;
                    calStatusDetail = "Sending flash request...";
                    calFlashSeq++;
                    return "run" + discoveredCalFlashPath + "," + calPendingTunePath;
                }
            } else if (calFlashStage == CAL_STARTING && calStageSinceMs > 0L && (now - calStageSinceMs) >= 15000L) {
                calFlashStage = CAL_ERROR;
                calStatusDetail = "Timed out waiting for DS1 flash prompt";
                calFlashSeq++;
                return "ds2start";
            } else if ((calFlashStage == CAL_PROMPT_CONFIRM || calFlashStage == CAL_PROMPT_FAULTS)
                    && calStageSinceMs > 0L && (now - calStageSinceMs) >= 90000L) {
                calFlashStage = CAL_ERROR;
                calStatusDetail = "Flash prompt timed out";
                calFlashSeq++;
                return "answerNo";
            } else if (calFlashStage == CAL_FLASHING && calStageSinceMs > 0L && (now - calStageSinceMs) >= 240000L) {
                calFlashStage = CAL_ERROR;
                calStatusDetail = "Flash timed out (check DS1/ignition)";
                calFlashSeq++;
            } else if (calFlashStage == CAL_CLEARING_DTCS && calStageSinceMs > 0L && (now - calStageSinceMs) >= 20000L) {
                calFlashStage = CAL_ERROR;
                calStatusDetail = "Clear fault codes timed out";
                calFlashSeq++;
            }
            return null;
        }
    }

    /** Uploads a .bin or .ben tune file to DS1 via HTTP POST / multipart/form-data (verified against upload_file_2.har). */
    public String uploadTuneFileToDs1(String fileName, String fileInfo, byte[] tuneBytes) {
        return uploadTuneFileToHost(getActiveDs1Host(), 80, fileName, fileInfo, tuneBytes);
    }

    public String uploadTuneFileToHost(String host, int port, String fileName, String fileInfo, byte[] tuneBytes) {
        if (fileName == null) return "Invalid filename";
        String fn = fileName.trim();
        String lfn = fn.toLowerCase();
        if (fn.length() < 5 || fn.length() > 96 || fn.indexOf("..") >= 0
                || fn.indexOf('/') >= 0 || fn.indexOf('\\') >= 0
                || fn.indexOf('\r') >= 0 || fn.indexOf('\n') >= 0 || fn.indexOf('"') >= 0
                || (!lfn.endsWith(".bin") && !lfn.endsWith(".ben"))) {
            return "Only safe .bin / .ben tune filenames allowed";
        }
        if (tuneBytes == null || tuneBytes.length == 0) return "Empty tune file";
        if (tuneBytes.length > 2 * 1024 * 1024) return "Tune exceeds 2 MB limit";
        if (host == null || host.trim().length() == 0) return "DS1 host unknown";

        String desc = (fileInfo != null) ? fileInfo.replace('\r', ' ').replace('\n', ' ').trim() : "";
        if (desc.length() > 255) desc = desc.substring(0, 255);

        uploadPauseActive = true;
        Socket sock = null;
        try {
            if (wsConnected || state == STATE_CONNECTED_STREAMING) {
                synchronized (ecuOpLock) {
                    if (ecuOpState == ECU_OP_IDLE && calFlashStage == CAL_IDLE) {
                        ecuOpPendingTx = "ds2stop";
                        ds2StreamStopped = true;
                    }
                }
                try { Thread.sleep(250L); } catch (InterruptedException ignored) {}
            }
            String boundary = "----A8D4TuneBoundary7F16";
            String head = "--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"file\"; filename=\"" + fn + "\"\r\n"
                    + "Content-Type: application/octet-stream\r\n\r\n";
            String tail = "\r\n--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"fileinfo\"\r\n\r\n"
                    + desc + "\r\n"
                    + "--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"submit\"\r\n\r\nSend\r\n"
                    + "--" + boundary + "--\r\n";
            byte[] hb = Ds1Protocol.ascii(head);
            byte[] tb = Ds1Protocol.ascii(tail);
            int totalLen = hb.length + tuneBytes.length + tb.length;

            sock = openSocketWithTimeout(host.trim(), port > 0 ? port : 80, 6000);
            sock.setSoTimeout(15000);
            OutputStream out = sock.getOutputStream();
            String hdr = "POST / HTTP/1.1\r\n"
                    + "Host: " + host.trim() + "\r\n"
                    + "Content-Type: multipart/form-data; boundary=" + boundary + "\r\n"
                    + "Content-Length: " + totalLen + "\r\n"
                    + "Connection: close\r\n\r\n";
            out.write(Ds1Protocol.ascii(hdr));
            out.write(hb);
            out.write(tuneBytes);
            out.write(tb);
            out.flush();

            InputStream in = sock.getInputStream();
            String status = Ds1Protocol.readHttpStatus(in, null, 12000L);
            if (status == null || status.indexOf(" 200") < 0) {
                return "DS1 upload failed (" + status + ")";
            }
            return "Uploaded " + fn + " to DS1 (" + (tuneBytes.length / 1024) + " KB)";
        } catch (Throwable t) {
            return "Upload failed: " + t.getMessage();
        } finally {
            if (sock != null) try { sock.close(); } catch (Throwable ignored) {}
            uploadPauseActive = false;
            if (wsConnected || state == STATE_CONNECTED_STREAMING) {
                synchronized (ecuOpLock) {
                    if (ecuOpState == ECU_OP_IDLE && calFlashStage == CAL_IDLE) {
                        ecuOpPendingTx = "ds2start";
                        pendingDirRefresh = true;
                    }
                }
            }
        }
    }

    private static String stripPromptText(String txt) {
        if (txt == null) return "";
        int br = txt.indexOf('[');
        String left = (br > 0) ? txt.substring(1, br) : (txt.startsWith("?") ? txt.substring(1) : txt);
        StringBuffer sb = new StringBuffer();
        boolean inTag = false;
        for (int i = 0; i < left.length(); i++) {
            char c = left.charAt(i);
            if (c == '<') { inTag = true; continue; }
            if (c == '>') { inTag = false; continue; }
            if (!inTag && c >= ' ' && c <= '~') sb.append(c);
        }
        return sb.toString().trim();
    }

    private void onEcuPromptLocked(String trimmed) {
        if (calFlashStage == CAL_IDLE) return;
        String prompt = stripPromptText(trimmed);
        calPromptText = prompt;
        calStageSinceMs = System.currentTimeMillis();
        String lp = prompt.toLowerCase();
        calFlashStage = (calSawFaultBanner || lp.indexOf("fault") >= 0 || lp.indexOf("dtc") >= 0)
                ? CAL_PROMPT_FAULTS : CAL_PROMPT_CONFIRM;
        calStatusDetail = prompt;
        calFlashSeq++;
    }

    private void onEcuStatusLocked(String trimmed) {
        String s = trimmed.length() > 1 ? trimmed.substring(1).trim() : "";
        boolean isFaultCode = s.startsWith("_z");
        if (s.startsWith("[")) s = s.substring(1).trim();
        else if (isFaultCode) s = s.substring(2).trim();
        if (s.length() == 0) return;

        if (calFlashStage != CAL_IDLE) {
            if (s.startsWith("Flashing:")) {
                int colon = s.indexOf(':');
                int slash = s.indexOf('/', Math.max(0, colon));
                if (slash > colon && colon >= 0) {
                    try {
                        calFlashCurKb = Integer.parseInt(s.substring(colon + 1, slash).trim());
                        String rest = s.substring(slash + 1).trim();
                        int sp = rest.indexOf(' ');
                        String totStr = (sp > 0) ? rest.substring(0, sp) : rest;
                        calFlashTotalKb = Integer.parseInt(totStr.trim());
                    } catch (Throwable ignored) {}
                }
                calStatusDetail = s;
                calStageSinceMs = System.currentTimeMillis();
            } else if (isFaultCode || s.indexOf("Number of DTCs") >= 0) {
                calSawFaultBanner = true;
                if (isFaultCode && s.length() > 0) {
                    calFaultCodes = (calFaultCodes.length() > 0) ? (calFaultCodes + ", " + s) : s;
                }
            } else if (s.toLowerCase().indexOf("flash completed") >= 0) {
                calFlashSawComplete = true;
                calFlashCurKb = calFlashTotalKb;
                calStatusDetail = "Flash completed! Turn off ignition for 10s.";
            } else {
                String cleanS = stripPromptText(s);
                if (cleanS.length() > 0) calStatusDetail = cleanS;
            }
            calFlashSeq++;
            return;
        }
        if (ecuOpState == ECU_OP_DTC_READ_RUN || ecuOpState == ECU_OP_DTC_CLEAR_RUN) {
            String cleanS = stripPromptText(s);
            if (cleanS.length() > 0 && ecuStarLines.size() < 40) {
                ecuStarLines.addElement(cleanS);
            }
        }
    }

    private void onEcuNotBusyLocked() {
        if (ecuOpState == ECU_OP_DTC_READ_RUN) {
            String[] lines = new String[ecuStarLines.size()];
            ecuStarLines.copyInto(lines);
            lastDtcLines = lines;
            if (lines.length == 0) {
                lastDtcSummary = "0 DTCs (Clean)";
            } else {
                lastDtcSummary = lines[0];
                if (lines.length == 2 && lines[0].indexOf(": 0") >= 0 && lines[1].indexOf(": 0") >= 0) {
                    lastDtcSummary = "0 DTCs (Clean)";
                }
            }
            ecuOpState = ECU_OP_IDLE;
            ecuOpPendingTx = "ds2start";
            dtcOpSeq++;
        } else if (ecuOpState == ECU_OP_DTC_CLEAR_RUN) {
            lastDtcLines = new String[0];
            lastDtcSummary = ecuStarLines.size() > 0 ? (String) ecuStarLines.elementAt(0) : "Completed clear fault codes";
            ecuOpState = ECU_OP_IDLE;
            ecuOpPendingTx = "ds2start";
            dtcOpSeq++;
        } else if (calFlashStage == CAL_FLASHING || calFlashStage == CAL_STARTING) {
            if (calFlashSawComplete) {
                calFlashStage = CAL_WAIT_IGN_OFF;
                calStatusDetail = "Flash completed! Press Start/Stop 2x, wait 10s, then 1x (Ign ON).";
            } else {
                calFlashStage = CAL_ERROR;
                if (calStatusDetail.length() == 0) calStatusDetail = "Calibration flash stopped before completion";
                ecuOpPendingTx = "ds2start";
            }
            calFlashSeq++;
        } else if (calFlashStage == CAL_CLEARING_DTCS) {
            calFlashStage = CAL_DONE;
            calStatusDetail = "Calibration flash & fault clear complete!";
            calFlashSeq++;
        }
    }

    private void handleTextMessage(String txt) {
        if (txt == null || txt.length() == 0) return;
        try {
            String trimmed = txt.trim();
            if (trimmed.length() == 0) return;
            char first = trimmed.charAt(0);
            if (first == '?') {
                boolean handledCal = false;
                synchronized (ecuOpLock) {
                    if (calFlashStage != CAL_IDLE) {
                        onEcuPromptLocked(trimmed);
                        handledCal = true;
                    }
                }
                if (!handledCal) {
                    synchronized (ethanolOpLock) {
                        if (ethanolOpState != ETH_OP_IDLE) {
                            onEthanolPromptLocked(trimmed);
                        }
                    }
                }
                return;
            }
            if (first == '*') {
                boolean handledEcu = false;
                synchronized (ecuOpLock) {
                    if (calFlashStage != CAL_IDLE || ecuOpState != ECU_OP_IDLE) {
                        onEcuStatusLocked(trimmed);
                        handledEcu = true;
                    }
                }
                if (!handledEcu) {
                    boolean handledEth = false;
                    synchronized (ethanolOpLock) {
                        if (ethanolOpState != ETH_OP_IDLE) {
                            onEthanolStatusLocked(trimmed);
                            handledEth = true;
                        }
                    }
                    if (!handledEth && launchOpState != LC_OP_IDLE) {
                        onLaunchRtTextReply(trimmed);
                    }
                }
                return;
            }
            if (trimmed.startsWith("notbusy")) {
                boolean handledEcu = false;
                synchronized (ecuOpLock) {
                    if (calFlashStage != CAL_IDLE || ecuOpState != ECU_OP_IDLE) {
                        onEcuNotBusyLocked();
                        handledEcu = true;
                    }
                }
                if (!handledEcu) {
                    synchronized (ethanolOpLock) {
                        if (ethanolOpState != ETH_OP_IDLE) {
                            onEthanolNotBusyLocked();
                        }
                    }
                }
                return;
            }
            if (first == '[') {
                Ds1Protocol.Channel[] parsed = Ds1Protocol.parseChannelLayout(txt);
                if (parsed != null) {
                    resetRasterBuffers();
                    foSeenLiveLpfp = false;
                    foSeenLiveHpfpB1 = false;
                    foSeenDualHpfp = false;
                    foResetEpoch++;
                    channels = parsed;
                    channelIndex = Ds1Protocol.indexChannels(parsed);
                    channelRefs = Ds1Protocol.resolveChannelRefs(channelIndex);
                    statusDetail = "Channel map ready (" + parsed.length + " ch)";
                    return;
                }
                Object j = Ds1Protocol.parseJson(txt);
                if (j instanceof Vector) {
                    Vector v = (Vector) j;
                    for (int i = 0; i < v.size(); i++) {
                        applyJsonMessageObj(v.elementAt(i));
                    }
                }
            } else if (first == '{') {
                Object j = Ds1Protocol.parseJson(txt);
                applyJsonMessageObj(j);
            } else if (launchOpState != LC_OP_IDLE) {
                onLaunchRtTextReply(trimmed);
            }
        } catch (Throwable ignored) {}
    }

    // =========================================================================
    // ECU-Native TCU Torque-Limit Release + Bosch MRESLC Launch Boost (Bank 1 RAM)
    // =========================================================================

    public static boolean isLaunchControlSupportedEcu(String ecuInfoStr) {
        if (ecuInfoStr == null || ecuInfoStr.length() == 0) return false;
        return ecuInfoStr.toUpperCase().indexOf("4H0906014L__0005") >= 0;
    }

    public static byte[] buildRtWriteU8(int addr32, int val8) {
        return new byte[] {
            (byte) (addr32 >>> 24),
            (byte) (addr32 >>> 16),
            (byte) (addr32 >>> 8),
            (byte) addr32,
            (byte) (val8 & 0xFF)
        };
    }

    public static byte[] buildLaunchUnlockFrame(int unlockNm) {
        int raw = Ds1Config.launchUnlockNmToRaw(unlockNm);
        if (raw != 0 && (raw < 48 || raw > 70)) raw = 0;
        return buildRtWriteU8(LC_ADDR_TRA_TRQ_UNLOCK, raw);
    }

    public static byte[] buildRtWriteLe16Array(int addr32, int val16, int count) {
        byte[] out = new byte[4 + (count * 2)];
        out[0] = (byte) (addr32 >>> 24);
        out[1] = (byte) (addr32 >>> 16);
        out[2] = (byte) (addr32 >>> 8);
        out[3] = (byte) addr32;
        byte lo = (byte) (val16 & 0xFF);
        byte hi = (byte) ((val16 >>> 8) & 0xFF);
        for (int i = 0; i < count; i++) {
            out[4 + i * 2] = lo;
            out[5 + i * 2] = hi;
        }
        return out;
    }

    public static String formatHexBytes(byte[] b, int off, int len) {
        if (b == null || len <= 0) return "";
        String hex = "0123456789ABCDEF";
        StringBuffer sb = new StringBuffer(len * 3);
        int end = Math.min(b.length, off + len);
        for (int i = off; i < end; i++) {
            if (i > off) sb.append(' ');
            int v = b[i] & 0xFF;
            sb.append(hex.charAt(v >>> 4));
            sb.append(hex.charAt(v & 0x0F));
        }
        return sb.toString();
    }

    public boolean isLaunchBank1Active() { return launchBank1Active; }
    public boolean isLaunchBusy() { return launchOpState != LC_OP_IDLE; }
    public boolean isLaunchAwaitingDs2Resume() { return launchAwaitingDs2Resume; }
    public boolean isLaunchSyncingUi() { return launchOpState != LC_OP_IDLE || launchAwaitingDs2Resume; }
    public boolean isLaunchDs2ResumeStuck(long nowMs) {
        long st = launchDs2ResumeStartedAtMs;
        return launchAwaitingDs2Resume && st > 0L && nowMs >= st && (nowMs - st) >= 5000L;
    }
    public boolean hasGearboxOilTempChannel() {
        Ds1Protocol.ChannelRefs r = channelRefs;
        return r != null && r.gbxTOilConv != null;
    }
    public boolean hasMapSwitchChannel() {
        Ds1Protocol.ChannelRefs r = channelRefs;
        return r != null && r.mapswitch != null;
    }
    public boolean isLaunchTelemetryReadyForUi(long nowMs) {
        if (state != STATE_CONNECTED_STREAMING) return false;
        if (launchOpState != LC_OP_IDLE || launchAwaitingDs2Resume) return false;
        if (ds2StreamStopped || ecuOpPendingTx != null || ethanolPendingTx != null) return false;
        if (isEcuOpHoldingTelemetry() || isEthanolOpBusy()) return false;
        long pktTs = lastPacketAtMs;
        if (pktTs > 0L) {
            if (lastDs2StartAtMs > pktTs) return false;
            if ((nowMs - pktTs) > 1500L) return false;
        }
        return true;
    }
    public int getLaunchOpState() { return launchOpState; }
    public int getLaunchActiveUnlockNm() { return launchActiveUnlockNm; }
    public int getLaunchActiveNm() { return launchActiveNm; }
    public int getLaunchStatFreeBytes() { synchronized (launchLock) { return launchStatFreeBytes; } }
    public int getLaunchWriteSuccessCount() { synchronized (launchLock) { return launchWriteSuccessCount; } }
    public String getLaunchLastRtReply() { return launchLastRtReply; }
    public String getLaunchLastEvent() { return launchLastEvent; }
    public String getLaunchLastError() { return launchLastError; }
    public boolean isLaunchAutoFailedThisSession() { return launchAutoFailedThisSession; }
    public boolean isLaunchAutoWaitingForIdle() { return launchAutoWaitingForIdle; }
    public boolean isLaunchManualStaged() { return launchManualStaged; }
    public boolean isLaunchManualRevertPending() { return launchManualRevertPending; }
    public boolean isLaunchManualSilentDisarm() { return launchManualSilentDisarm; }
    public boolean isLaunchManualDoneBannerActive(long nowMs) {
        if (!launchManualRevertPending || launchManualSilentDisarm) return false;
        long armed = launchManualRevertArmedAtMs;
        return armed <= 0L || (nowMs - armed) < LC_MANUAL_DONE_DISPLAY_MS;
    }
    public boolean isLaunchManualDoneBannerActiveWall(long wallNowMs) {
        if (!launchManualRevertPending || launchManualSilentDisarm) return false;
        long armed = launchManualRevertArmedWallMs;
        return armed <= 0L || (wallNowMs - armed) < LC_MANUAL_DONE_DISPLAY_MS;
    }
    public static boolean isLaunchFrameStopped(Ds1Protocol.TelemetryFrame f) {
        double spd = currentWheelOrVehSpeedMph(f);
        return !Double.isNaN(spd) && spd < LC_BOSCH_SPEED_GATE_MPH;
    }
    public boolean isLaunchAutoHotCooldown() { return launchAutoHotCooldown; }
    public int getLaunchAutoAttemptCount() { return launchAutoAttemptCount; }
    public long getLaunchAutoNextRetryAtMs() { return launchAutoNextRetryAtMs; }
    public int getLaunchSeq() { return launchSeq; }

    private void resetLaunchAutoSessionState() {
        synchronized (launchLock) {
            launchAutoAttemptedThisSession = false;
            launchAutoFailedThisSession = false;
            launchAutoWaitingForIdle = false;
            launchCurrentOpIsAuto = false;
            launchStreamingStartedAtMs = 0L;
            launchAutoAttemptCount = 0;
            launchAutoNextRetryAtMs = 0L;
            launchLastRtReply = "";
            launchIdleHoldStartMs = 0L;
            launchManualStaged = false;
            launchManualStagedAtMs = 0L;
            launchManualRevertPending = false;
            launchManualSilentDisarm = false;
            launchManualRevertHoldStartMs = 0L;
            launchManualRevertArmedAtMs = 0L;
            launchManualRevertArmedWallMs = 0L;
            launchAutoHotCooldown = false;
            launchAutoTempRevertHoldStartMs = 0L;
            launchLastError = "";
            launchSeq++;
        }
    }

    public String onLaunchSettingsChanged(boolean revertIfOff) {
        boolean doRevert = false;
        synchronized (launchLock) {
            launchAutoAttemptedThisSession = false;
            launchAutoFailedThisSession = false;
            launchAutoWaitingForIdle = false;
            launchAutoAttemptCount = 0;
            launchAutoNextRetryAtMs = 0L;
            launchIdleHoldStartMs = 0L;
            launchManualStaged = false;
            launchManualStagedAtMs = 0L;
            launchManualRevertPending = false;
            launchManualSilentDisarm = false;
            launchManualRevertHoldStartMs = 0L;
            launchManualRevertArmedAtMs = 0L;
            launchManualRevertArmedWallMs = 0L;
            launchAutoHotCooldown = false;
            launchAutoTempRevertHoldStartMs = 0L;
            launchAutoRevertNextRetryAtMs = 0L;
            launchLastError = "";
            if (revertIfOff && config != null
                    && Ds1Config.LAUNCH_ACT_OFF.equals(Ds1Config.validLaunchActivationMode(config.launchActivationMode))
                    && launchBank1Active && launchOpState == LC_OP_IDLE) {
                doRevert = true;
            }
            launchSeq++;
        }
        if (doRevert) {
            return requestLaunchRevertFlash();
        }
        return null;
    }

    public boolean isLaunchSynced(int cfgUnlockNm, int cfgBoostNm) {
        return launchBank1Active
                && launchActiveUnlockNm == Ds1Config.clampLaunchUnlockNm(cfgUnlockNm)
                && launchActiveNm == Ds1Config.clampLaunchBoostNm(cfgBoostNm);
    }

    public void setLaunchBoostStateForTest(boolean bank1Active, int activeUnlockNm, int activeBoostNm, String ecuInfoStr) {
        synchronized (launchLock) {
            this.ecuInfo = (ecuInfoStr == null) ? "" : ecuInfoStr;
            this.launchEcuSupported = isLaunchControlSupportedEcu(this.ecuInfo);
            this.launchBank1Active = bank1Active;
            this.launchAwaitingDs2Resume = false;
            this.launchDs2SawWheel = false;
            this.launchDs2ResumeFirstPktMs = 0L;
            this.launchDs2ResumeStartedAtMs = 0L;
            this.launchDs2ResumeRetryCount = 0;
            this.ds2StreamStopped = false;
            this.launchActiveUnlockNm = bank1Active ? Ds1Config.clampLaunchUnlockNm(activeUnlockNm) : -1;
            this.launchActiveNm = bank1Active ? Ds1Config.clampLaunchBoostNm(activeBoostNm) : -1;
            this.launchOpState = LC_OP_IDLE;
            this.launchOpSawError = false;
            this.launchOpSawPermError = false;
            this.launchOpSawReply = false;
            this.launchWriteSuccessCount = 0;
            this.launchExpectedWrites = 0;
            this.launchStatBank = -1;
            this.launchStatFreeBytes = -1;
            this.launchManualStaged = false;
            this.launchManualStagedAtMs = 0L;
            this.launchManualRevertPending = false;
            this.launchManualSilentDisarm = false;
            this.launchManualRevertHoldStartMs = 0L;
            this.launchManualRevertArmedAtMs = 0L;
            this.launchManualRevertArmedWallMs = 0L;
            this.launchAutoHotCooldown = false;
            this.launchAutoTempRevertHoldStartMs = 0L;
            this.launchLastEvent = bank1Active
                    ? ("B1 RAM: " + (this.launchActiveUnlockNm == 0 ? "Off" : String.valueOf(this.launchActiveUnlockNm))
                            + " / " + this.launchActiveNm + " Nm")
                    : "Bank 0 (FLASH / Tune)";
            this.launchSeq++;
        }
    }

    private static double currentWheelOrVehSpeedMph(Ds1Protocol.TelemetryFrame f) {
        if (f == null) return Double.NaN;
        if (!Double.isNaN(f.calWheelAvgMph)) return f.calWheelAvgMph;
        if (!Double.isNaN(f.rawWheelSpeedMph)) return f.rawWheelSpeedMph;
        return f.speedMph;
    }

    private String checkLaunchPreconditions(boolean requireStreaming) {
        if (requireStreaming) {
            if (state != STATE_CONNECTED_STREAMING) return "DS1 not streaming";
        } else {
            if (!wsConnected && state != STATE_CONNECTED_STREAMING) return "DS1 not connected";
        }
        if (!isLaunchControlSupportedEcu(ecuInfo)) {
            return "ECU not 4H0906014L__0005";
        }
        if (ecuOpState != ECU_OP_IDLE || calFlashStage != CAL_IDLE || isEthanolOpBusy() || uploadPauseActive) {
            return "Another DS1 operation active";
        }
        if (launchOpState != LC_OP_IDLE) return "Launch sync in progress";
        double spd = currentWheelOrVehSpeedMph(latest);
        if (!Double.isNaN(spd) && spd >= LC_IDLE_SPEED_MAX_MPH) return "Vehicle must be stationary";
        if (requireStreaming && !Double.isNaN(latest.rpm) && latest.rpm >= 1600.0) return "Engine must be at idle (<1600)";
        if (!Double.isNaN(latest.pedalPct) && latest.pedalPct >= 15.0) return "Release throttle pedal first";
        return null;
    }

    public static int classifyLaunchGearOilTemp(double gearOilTempF) {
        if (Double.isNaN(gearOilTempF)) return LC_TEMP_OK;
        if (gearOilTempF < LC_GEAR_OIL_GATE_F) return LC_TEMP_COLD;
        if (gearOilTempF > LC_GEAR_OIL_MAX_F) return LC_TEMP_HOT;
        return LC_TEMP_OK;
    }

    public String formatLaunchTempBlockMsg(int tempClass, double gearOilTempF) {
        boolean cMode = (config != null && "C".equals(config.tempUnit));
        long disp = cMode ? Math.round((gearOilTempF - 32.0) / 1.8) : Math.round(gearOilTempF);
        if (tempClass == LC_TEMP_COLD) {
            return cMode
                    ? ("Launch Off: Gear oil cold " + disp + "C (<54C)")
                    : ("Launch Off: Gear oil cold " + disp + "F (<130F)");
        }
        return cMode
                ? ("Launch Off: Gear oil hot " + disp + "C (>104C)")
                : ("Launch Off: Gear oil hot " + disp + "F (>220F)");
    }

    public String requestLaunchBoostApply(int unlockNm, int boostNm) {
        if (shutoffSilenceActive && state != STATE_PAUSED_RELEASED && config != null && config.autoConnect) {
            exitShutoffSilence("USER_LAUNCH_APPLY", false);
        }
        String err = checkLaunchPreconditions(true);
        if (err != null) return err;
        double gboxF = latest.gearboxOilTempF;
        Ds1Protocol.ChannelRefs lcRefs = channelRefs;
        if (lcRefs != null && lcRefs.gbxTOilConv != null && Double.isNaN(gboxF)) {
            return "Waiting for gearbox oil temp...";
        }
        int tc = classifyLaunchGearOilTemp(gboxF);
        if (tc != LC_TEMP_OK) {
            String msg = formatLaunchTempBlockMsg(tc, gboxF);
            if (launchBank1Active) {
                requestLaunchRevertFlash();
            }
            synchronized (launchLock) {
                launchLastError = msg;
                launchSeq++;
            }
            return msg;
        }
        int safeUnl = Ds1Config.clampLaunchUnlockNm(unlockNm);
        int safeBoost = Ds1Config.clampLaunchBoostNm(boostNm);
        synchronized (launchLock) {
            if (launchBank1Active && launchManualRevertPending && isLaunchSynced(safeUnl, safeBoost)) {
                launchManualRevertPending = false;
                launchManualSilentDisarm = false;
                launchManualRevertHoldStartMs = 0L;
                launchManualRevertArmedAtMs = 0L;
                launchManualRevertArmedWallMs = 0L;
                launchManualStaged = false;
                launchManualStagedAtMs = 0L;
                launchLastError = "";
                launchLastEvent = "Active";
                launchSeq++;
                return null;
            }
            launchCurrentOpIsAuto = false;
            launchAutoWaitingForIdle = false;
            launchIdleHoldStartMs = 0L;
            launchManualStaged = false;
            launchManualStagedAtMs = 0L;
            launchManualRevertPending = false;
            launchManualSilentDisarm = false;
            launchManualRevertHoldStartMs = 0L;
            launchManualRevertArmedAtMs = 0L;
            launchManualRevertArmedWallMs = 0L;
            launchLastError = "";
            launchPendingUnlockNm = safeUnl;
            launchPendingNm = safeBoost;
            launchOpSawError = false;
            launchOpSawPermError = false;
            launchOpSawReply = false;
            launchWriteSuccessCount = 0;
            launchExpectedWrites = 0;
            launchStatBank = -1;
            launchStatFreeBytes = -1;
            launchOpStepAtMs = System.currentTimeMillis();
            launchAutoRevertNextRetryAtMs = 0L;
            launchAwaitingDs2Resume = false;
            launchDs2SawWheel = false;
            launchDs2ResumeFirstPktMs = 0L;
            launchDs2ResumeStartedAtMs = 0L;
            launchDs2ResumeRetryCount = 0;
            launchOpState = LC_OP_APPLY_STOP_DS2;
            launchLastEvent = "Enabling Launch...";
            launchSeq++;
        }
        try { com.a8d4.mmi.Ds1HwgRenderer.diag("LC_APPLY_REQ unl=" + safeUnl + " boost=" + safeBoost); } catch (Throwable ignored) {}
        return null;
    }

    public String requestLaunchRevertFlash() {
        String err = checkLaunchPreconditions(false);
        if (err != null) return err;
        synchronized (launchLock) {
            launchOpSawError = false;
            launchOpSawPermError = false;
            launchOpSawReply = false;
            launchStatBank = -1;
            launchStatFreeBytes = -1;
            launchManualStaged = false;
            launchManualStagedAtMs = 0L;
            launchManualRevertPending = false;
            launchManualSilentDisarm = false;
            launchManualRevertHoldStartMs = 0L;
            launchManualRevertArmedAtMs = 0L;
            launchManualRevertArmedWallMs = 0L;
            launchOpStepAtMs = System.currentTimeMillis();
            launchAutoRevertNextRetryAtMs = 0L;
            launchAwaitingDs2Resume = false;
            launchDs2SawWheel = false;
            launchDs2ResumeFirstPktMs = 0L;
            launchDs2ResumeStartedAtMs = 0L;
            launchDs2ResumeRetryCount = 0;
            launchOpState = LC_OP_REVERT_STOP_DS2;
            launchLastEvent = "Reverting to FLASH (Bank 0)...";
            launchSeq++;
        }
        try { com.a8d4.mmi.Ds1HwgRenderer.diag("LC_REVERT_REQ"); } catch (Throwable ignored) {}
        return null;
    }

    private void resetLaunchOnDisconnect() {
        synchronized (launchLock) {
            boolean wasBusy = (launchOpState != LC_OP_IDLE);
            boolean wasB1 = launchBank1Active;
            launchOpState = LC_OP_IDLE;
            launchRevertRetryCount = 0;
            launchAutoRevertNextRetryAtMs = 0L;
            launchOpSawError = false;
            launchOpSawPermError = false;
            launchOpSawReply = false;
            launchWriteSuccessCount = 0;
            launchExpectedWrites = 0;
            launchStatBank = -1;
            launchStatFreeBytes = -1;
            launchBank1Active = false;
            launchAwaitingDs2Resume = false;
            launchDs2SawWheel = false;
            launchDs2ResumeFirstPktMs = 0L;
            launchDs2ResumeStartedAtMs = 0L;
            launchDs2ResumeRetryCount = 0;
            launchActiveUnlockNm = -1;
            launchActiveNm = -1;
            launchAutoAttemptedThisSession = false;
            launchAutoFailedThisSession = false;
            launchAutoWaitingForIdle = false;
            launchCurrentOpIsAuto = false;
            launchStreamingStartedAtMs = 0L;
            launchAutoAttemptCount = 0;
            launchAutoNextRetryAtMs = 0L;
            launchLastRtReply = "";
            launchIdleHoldStartMs = 0L;
            launchManualStaged = false;
            launchManualStagedAtMs = 0L;
            launchManualRevertPending = false;
            launchManualSilentDisarm = false;
            launchManualRevertHoldStartMs = 0L;
            launchManualRevertArmedAtMs = 0L;
            launchManualRevertArmedWallMs = 0L;
            launchAutoHotCooldown = false;
            launchAutoTempRevertHoldStartMs = 0L;
            launchLastError = "";
            launchLastEvent = wasBusy
                    ? "Disconnected during sync"
                    : (wasB1 ? "Link lost (active until key-off)" : "Standby");
            launchSeq++;
        }
    }

    private static boolean isRtErrorText(String txt) {
        if (txt == null) return false;
        String low = txt.toLowerCase();
        return low.indexOf("perm") >= 0
                || low.indexOf("denied") >= 0
                || low.indexOf("error") >= 0
                || low.indexOf("impossible") >= 0
                || low.indexOf("mismatch") >= 0
                || low.indexOf("unable") >= 0
                || low.indexOf("fail") >= 0;
    }

    private static boolean isRtPermErrorText(String txt) {
        if (txt == null) return false;
        String low = txt.toLowerCase();
        return low.indexOf("perm") >= 0 || low.indexOf("denied") >= 0;
    }

    private void parseRtStatReplyLocked(String txt) {
        if (txt == null) return;
        String low = txt.toLowerCase();
        if (low.indexOf("write success") >= 0) {
            launchWriteSuccessCount++;
        }
        int rbIdx = low.indexOf("realtime bytes:");
        if (rbIdx >= 0) {
            int p = rbIdx + "realtime bytes:".length();
            while (p < low.length() && (low.charAt(p) == ' ' || low.charAt(p) == '\t')) p++;
            int val = 0;
            boolean sawDigit = false;
            while (p < low.length()) {
                char ch = low.charAt(p);
                if (ch >= '0' && ch <= '9') {
                    val = val * 10 + (ch - '0');
                    sawDigit = true;
                    p++;
                } else {
                    break;
                }
            }
            if (sawDigit) launchStatFreeBytes = val;
        }
        int bkIdx = low.indexOf("bank:");
        if (bkIdx >= 0) {
            int p = bkIdx + "bank:".length();
            while (p < low.length() && (low.charAt(p) == ' ' || low.charAt(p) == '\t')) p++;
            if (p < low.length()) {
                char bch = low.charAt(p);
                if (bch == '0') launchStatBank = 0;
                else if (bch == '1') launchStatBank = 1;
            }
        }
    }

    private void onLaunchRtTextReply(String txt) {
        synchronized (launchLock) {
            launchLastRtReply = (txt.length() > 72) ? txt.substring(0, 72) : txt;
            launchOpSawReply = true;
            if (isRtErrorText(txt)) {
                launchOpSawError = true;
                if (isRtPermErrorText(txt)) {
                    launchOpSawPermError = true;
                }
            }
            parseRtStatReplyLocked(txt);
            launchSeq++;
        }
    }

    private static String sanitizeSingleLineReply(String s) {
        if (s == null) return "none";
        StringBuffer sb = new StringBuffer(Math.min(64, s.length()));
        for (int i = 0; i < s.length() && sb.length() < 64; i++) {
            char ch = s.charAt(i);
            if (ch == '\r' || ch == '\n' || ch == '\t') {
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != ' ') sb.append(' ');
            } else if (ch >= 0x20 && ch <= 0x7E) {
                sb.append(ch);
            }
        }
        String out = sb.toString().trim();
        return out.length() > 0 ? out : "none";
    }

    private void recordAutoApplyFailureLocked(boolean sawErr, boolean sawPermErr, long now, String manualMsg) {
        if (launchCurrentOpIsAuto) {
            if (!sawPermErr && launchAutoAttemptCount < LC_AUTO_MAX_ATTEMPTS) {
                launchAutoAttemptedThisSession = false;
                launchAutoFailedThisSession = false;
                launchAutoNextRetryAtMs = now + LC_AUTO_RETRY_COOLDOWN_MS;
                launchLastError = "";
                launchLastEvent = "Auto-Apply retry pending (" + launchAutoAttemptCount + "/" + LC_AUTO_MAX_ATTEMPTS + ")";
            } else {
                launchAutoAttemptedThisSession = true;
                launchAutoFailedThisSession = true;
                launchAutoNextRetryAtMs = 0L;
                launchLastError = sawPermErr ? "Auto-Apply failed (RTperm?)"
                        : (sawErr ? "Auto-Apply RT error" : "Auto-Apply timeout");
                launchLastEvent = launchLastError;
            }
        } else {
            launchLastError = manualMsg;
            launchLastEvent = launchLastError;
        }
        launchCurrentOpIsAuto = false;
    }

    private void driveLaunchRtTx(OutputStream out, Random rnd, long now, long[] timers) throws IOException {
        int opToRun = LC_OP_IDLE;
        int unlockTarget = 0;
        int boostTarget = 0;
        boolean sawErr = false;
        boolean sawPermErr = false;
        boolean sawReplySnap = false;
        String replySnap = "none";
        int writeCountSnap = 0;
        int statBankSnap = -1;
        synchronized (launchLock) {
            if (launchOpState == LC_OP_APPLY_STOP_DS2) {
                opToRun = LC_OP_APPLY_STOP_DS2;
                launchOpStepAtMs = now;
                launchOpState = LC_OP_APPLY_RTCONN;
            } else if (launchOpState == LC_OP_APPLY_RTCONN && (now - launchOpStepAtMs) >= LC_DS2STOP_SETTLE_MS) {
                opToRun = LC_OP_APPLY_RTCONN;
                launchOpStepAtMs = now;
                launchOpSawError = false;
                launchOpSawPermError = false;
                launchOpSawReply = false;
                launchLastRtReply = "";
                launchStatBank = -1;
                launchStatFreeBytes = -1;
                launchOpState = LC_OP_APPLY_WRITE;
            } else if (launchOpState == LC_OP_APPLY_WRITE
                    && (launchOpSawError || launchStatBank >= 0 || (now - launchOpStepAtMs) >= LC_RTCONN_TIMEOUT_MS)) {
                opToRun = LC_OP_APPLY_WRITE;
                sawErr = launchOpSawError;
                sawPermErr = launchOpSawPermError;
                sawReplySnap = launchOpSawReply;
                replySnap = sawReplySnap ? sanitizeSingleLineReply(launchLastRtReply) : "none";
                statBankSnap = launchStatBank;
                unlockTarget = launchPendingUnlockNm;
                boostTarget = launchPendingNm;
                launchOpStepAtMs = now;
                launchOpSawError = false;
                launchOpSawPermError = false;
                launchOpSawReply = false;
                if (sawErr || statBankSnap < 0) {
                    launchBank1Active = false;
                    launchAwaitingDs2Resume = false;
                    launchDs2SawWheel = false;
                    launchDs2ResumeFirstPktMs = 0L;
                    launchDs2ResumeStartedAtMs = 0L;
                    launchDs2ResumeRetryCount = 0;
                    launchActiveUnlockNm = -1;
                    launchActiveNm = -1;
                    launchOpState = LC_OP_IDLE;
                    recordAutoApplyFailureLocked(sawErr, sawPermErr, now,
                            sawErr ? (sawPermErr ? "RT error (enable RTperm in DS1)" : "RT error (check ign/ECU)") : "RTconn timeout");
                    launchSeq++;
                } else {
                    launchWriteSuccessCount = 0;
                    launchExpectedWrites = 2;
                    launchWriteStartMs = now;
                    launchOpState = LC_OP_APPLY_ACTIVATE;
                }
            } else if (launchOpState == LC_OP_APPLY_ACTIVATE
                    && (launchOpSawError || launchWriteSuccessCount >= launchExpectedWrites || (now - launchOpStepAtMs) >= 2500L)) {
                opToRun = LC_OP_APPLY_ACTIVATE;
                sawErr = launchOpSawError;
                sawPermErr = launchOpSawPermError;
                sawReplySnap = launchOpSawReply;
                replySnap = sawReplySnap ? sanitizeSingleLineReply(launchLastRtReply) : "none";
                writeCountSnap = launchWriteSuccessCount;
                unlockTarget = launchPendingUnlockNm;
                boostTarget = launchPendingNm;
                launchOpStepAtMs = now;
                launchOpSawError = false;
                launchOpSawPermError = false;
                launchOpSawReply = false;
                if (sawErr || writeCountSnap < launchExpectedWrites) {
                    launchBank1Active = false;
                    launchAwaitingDs2Resume = false;
                    launchDs2SawWheel = false;
                    launchDs2ResumeFirstPktMs = 0L;
                    launchDs2ResumeStartedAtMs = 0L;
                    launchDs2ResumeRetryCount = 0;
                    launchActiveUnlockNm = -1;
                    launchActiveNm = -1;
                    launchOpState = LC_OP_IDLE;
                    recordAutoApplyFailureLocked(sawErr, sawPermErr, now,
                            sawErr ? "RAM write failed (reverted)"
                                   : ("RAM write incomplete (" + writeCountSnap + "/" + launchExpectedWrites + ")"));
                    launchSeq++;
                } else {
                    launchStatBank = -1;
                    launchStatFreeBytes = -1;
                    launchOpState = LC_OP_APPLY_RESUME;
                }
            } else if (launchOpState == LC_OP_APPLY_RESUME
                    && (launchOpSawError || launchStatBank == 1 || (now - launchOpStepAtMs) >= 1500L)) {
                opToRun = LC_OP_APPLY_RESUME;
                sawErr = launchOpSawError;
                sawPermErr = launchOpSawPermError;
                sawReplySnap = launchOpSawReply;
                replySnap = sawReplySnap ? sanitizeSingleLineReply(launchLastRtReply) : "none";
                statBankSnap = launchStatBank;
                unlockTarget = launchPendingUnlockNm;
                boostTarget = launchPendingNm;
                launchOpStepAtMs = now;
                launchOpSawError = false;
                launchOpSawPermError = false;
                launchOpSawReply = false;
                if (sawErr || statBankSnap != 1) {
                    launchBank1Active = false;
                    launchAwaitingDs2Resume = false;
                    launchDs2SawWheel = false;
                    launchDs2ResumeFirstPktMs = 0L;
                    launchDs2ResumeStartedAtMs = 0L;
                    launchDs2ResumeRetryCount = 0;
                    launchActiveUnlockNm = -1;
                    launchActiveNm = -1;
                    launchOpState = LC_OP_IDLE;
                    recordAutoApplyFailureLocked(sawErr, sawPermErr, now, "Bank 1 not confirmed (reverted)");
                    launchSeq++;
                } else {
                    launchBank1Active = true;
                    launchAwaitingDs2Resume = true;
                    launchDs2SawWheel = false;
                    launchDs2ResumeFirstPktMs = 0L;
                    launchDs2ResumeStartedAtMs = now;
                    launchDs2ResumeRetryCount = 0;
                    launchActiveUnlockNm = unlockTarget;
                    launchActiveNm = boostTarget;
                    launchOpState = LC_OP_IDLE;
                    launchAutoFailedThisSession = false;
                    launchAutoAttemptCount = 0;
                    launchAutoNextRetryAtMs = 0L;
                    launchCurrentOpIsAuto = false;
                    launchManualStaged = false;
                    launchManualStagedAtMs = 0L;
                    launchManualRevertPending = false;
                    launchManualSilentDisarm = false;
                    launchManualRevertHoldStartMs = 0L;
                    launchManualRevertArmedAtMs = 0L;
                    launchManualRevertArmedWallMs = 0L;
                    launchLastError = "";
                    launchLastEvent = "Active";
                    launchSeq++;
                }
            } else if (launchOpState == LC_OP_REVERT_STOP_DS2) {
                opToRun = LC_OP_REVERT_STOP_DS2;
                launchRevertRetryCount = 0;
                launchOpStepAtMs = now;
                launchOpState = LC_OP_REVERT_SEND;
            } else if (launchOpState == LC_OP_REVERT_SEND && (now - launchOpStepAtMs) >= 300L) {
                opToRun = LC_OP_REVERT_SEND;
                launchOpStepAtMs = now;
                launchOpSawError = false;
                launchOpSawPermError = false;
                launchOpSawReply = false;
                launchStatBank = -1;
                launchStatFreeBytes = -1;
                launchOpState = LC_OP_REVERT_RESUME;
            } else if (launchOpState == LC_OP_REVERT_RESUME
                    && (launchStatBank == 0 || launchOpSawError || (now - launchOpStepAtMs) >= 1800L)) {
                sawErr = launchOpSawError;
                statBankSnap = launchStatBank;
                launchOpStepAtMs = now;
                launchOpSawError = false;
                launchOpSawPermError = false;
                launchOpSawReply = false;
                if (!sawErr && statBankSnap == 0) {
                    opToRun = LC_OP_REVERT_RESUME;
                    launchRevertRetryCount = 0;
                    launchAutoRevertNextRetryAtMs = 0L;
                    launchBank1Active = false;
                    launchAwaitingDs2Resume = false;
                    launchDs2SawWheel = false;
                    launchDs2ResumeFirstPktMs = 0L;
                    launchDs2ResumeStartedAtMs = 0L;
                    launchDs2ResumeRetryCount = 0;
                    launchActiveUnlockNm = -1;
                    launchActiveNm = -1;
                    launchOpState = LC_OP_IDLE;
                    launchLastError = "";
                    launchCurrentOpIsAuto = false;
                    launchManualStaged = false;
                    launchManualStagedAtMs = 0L;
                    launchManualRevertPending = false;
                    launchManualSilentDisarm = false;
                    launchManualRevertHoldStartMs = 0L;
                    launchManualRevertArmedAtMs = 0L;
                    launchManualRevertArmedWallMs = 0L;
                    launchLastEvent = "Standby";
                    launchSeq++;
                } else if (launchRevertRetryCount < 2) {
                    launchRevertRetryCount++;
                    launchOpState = LC_OP_REVERT_SEND;
                    launchStatBank = -1;
                    launchStatFreeBytes = -1;
                    launchLastEvent = "Retrying revert (" + launchRevertRetryCount + "/2)...";
                    launchSeq++;
                } else {
                    opToRun = LC_OP_REVERT_RESUME;
                    launchRevertRetryCount = 0;
                    launchAutoHotCooldown = false;
                    launchAutoRevertNextRetryAtMs = now + LC_AUTO_REVERT_RETRY_COOLDOWN_MS;
                    launchOpState = LC_OP_IDLE;
                    launchLastError = "Revert unconfirmed (retry)";
                    launchLastEvent = "Revert failed";
                    launchSeq++;
                }
            }
        }

        if (opToRun == LC_OP_APPLY_STOP_DS2 || opToRun == LC_OP_REVERT_STOP_DS2) {
            Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("ds2stop"), rnd);
            ds2StreamStopped = true;
        } else if (opToRun == LC_OP_APPLY_RTCONN) {
            Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("RTconn"), rnd);
            Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("RTstat"), rnd);
        } else if (opToRun == LC_OP_APPLY_WRITE) {
            if (sawErr || statBankSnap < 0) {
                Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("ds2start"), rnd);
                if (timers != null && timers.length > 1) timers[1] = now;
                lastDs2StartAtMs = now;
                try {
                    com.a8d4.mmi.Ds1HwgRenderer.diag("LC_RTCONN_ERR err=" + (sawErr ? "Y" : "N")
                            + " reply=" + (sawReplySnap ? replySnap : "none"));
                } catch (Throwable ignored) {}
            } else {
                byte[] bUnlock = buildLaunchUnlockFrame(unlockTarget);
                byte[] bMreslc = buildRtWriteLe16Array(LC_ADDR_MRESLC_MAPS_0_3, boostTarget * 10, LC_MRESLC_ELEMS);
                Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("RTbank0"), rnd);
                Ds1Protocol.sendFrame(out, Ds1Protocol.OP_BIN, bUnlock, rnd);
                Ds1Protocol.sendFrame(out, Ds1Protocol.OP_BIN, bMreslc, rnd);
            }
        } else if (opToRun == LC_OP_APPLY_ACTIVATE) {
            if (sawErr || writeCountSnap < 2) {
                Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("RTbank2"), rnd);
                Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("ds2start"), rnd);
                if (timers != null && timers.length > 1) timers[1] = now;
                lastDs2StartAtMs = now;
                try { com.a8d4.mmi.Ds1HwgRenderer.diag("LC_WRITE_ERR cnt=" + writeCountSnap + " reply=" + replySnap); } catch (Throwable ignored) {}
            } else {
                Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("RTbank1"), rnd);
                Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("RTstat"), rnd);
            }
        } else if (opToRun == LC_OP_APPLY_RESUME) {
            if (sawErr || statBankSnap != 1) {
                Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("RTbank2"), rnd);
                Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("ds2start"), rnd);
                if (timers != null && timers.length > 1) timers[1] = now;
                lastDs2StartAtMs = now;
                try { com.a8d4.mmi.Ds1HwgRenderer.diag("LC_BANK1_ERR bank=" + statBankSnap + " reply=" + replySnap); } catch (Throwable ignored) {}
            } else {
                Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("ds2start"), rnd);
                if (timers != null && timers.length > 1) timers[1] = now;
                lastDs2StartAtMs = now;
                try { com.a8d4.mmi.Ds1HwgRenderer.diag("LC_APPLY_OK unl=" + unlockTarget + " boost=" + boostTarget); } catch (Throwable ignored) {}
            }
        } else if (opToRun == LC_OP_REVERT_SEND) {
            Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("RTconn"), rnd);
            Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("RTbank2"), rnd);
            Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("RTstat"), rnd);
        } else if (opToRun == LC_OP_REVERT_RESUME) {
            Ds1Protocol.sendFrame(out, Ds1Protocol.OP_TEXT, Ds1Protocol.ascii("ds2start"), rnd);
            if (timers != null && timers.length > 1) timers[1] = now;
            lastDs2StartAtMs = now;
            try {
                com.a8d4.mmi.Ds1HwgRenderer.diag((!sawErr && statBankSnap == 0)
                        ? "LC_REVERT_OK bank=0"
                        : ("LC_REVERT_FAIL bank=" + statBankSnap + " err=" + (sawErr ? "Y" : "N")));
            } catch (Throwable ignored) {}
        }


    }

    public void startLaunchApplyForTest(int unlockNm, int boostNm, long nowMs) {
        synchronized (launchLock) {
            launchPendingUnlockNm = Ds1Config.clampLaunchUnlockNm(unlockNm);
            launchPendingNm = Ds1Config.clampLaunchBoostNm(boostNm);
            launchOpSawError = false;
            launchOpSawPermError = false;
            launchOpSawReply = false;
            launchWriteSuccessCount = 0;
            launchExpectedWrites = 0;
            launchStatBank = -1;
            launchStatFreeBytes = -1;
            launchManualStaged = false;
            launchManualStagedAtMs = 0L;
            launchManualRevertPending = false;
            launchManualSilentDisarm = false;
            launchManualRevertHoldStartMs = 0L;
            launchManualRevertArmedAtMs = 0L;
            launchManualRevertArmedWallMs = 0L;
            launchOpStepAtMs = nowMs;
            launchOpState = LC_OP_APPLY_STOP_DS2;
            launchLastEvent = "Syncing B1: " + (launchPendingUnlockNm == 0 ? "Off" : String.valueOf(launchPendingUnlockNm))
                    + " / " + launchPendingNm + " Nm";
            launchSeq++;
        }
    }

    public void startLaunchRevertForTest(long nowMs) {
        synchronized (launchLock) {
            launchOpSawError = false;
            launchOpSawPermError = false;
            launchOpSawReply = false;
            launchStatBank = -1;
            launchStatFreeBytes = -1;
            launchOpStepAtMs = nowMs;
            launchAutoRevertNextRetryAtMs = 0L;
            launchOpState = LC_OP_REVERT_STOP_DS2;
            launchLastEvent = "Reverting to FLASH (Bank 0)...";
            launchSeq++;
        }
    }

    public void driveLaunchRtTxForTest(OutputStream out, Random rnd, long nowMs) throws IOException {
        driveLaunchRtTx(out, rnd, nowMs, null);
    }

    public void injectLaunchRtReplyForTest(String txt) {
        onLaunchRtTextReply(txt);
    }

    /**
     * Evaluates Persistent (On Auto) Launch Control auto-apply on each telemetry frame.
     * Guardrails: 4H0906014L__0005 only, no other DS1 op or pending auto_wot,
     * 2.5s continuous settled idle (500<=rpm<1500, spd<0.5, pedal<10, batt>=12.5V), max 1 attempt/session.
     */
    public boolean evaluateLaunchAutoApply(Ds1Protocol.TelemetryFrame f, long nowMs) {
        if (config == null) return false;
        String rawAct = config.launchActivationMode;
        boolean isPersistent = Ds1Config.LAUNCH_ACT_PERSISTENT.equals(rawAct)
                || (rawAct != null
                    && !Ds1Config.LAUNCH_ACT_MANUAL.equals(rawAct)
                    && !Ds1Config.LAUNCH_ACT_OFF.equals(rawAct)
                    && Ds1Config.LAUNCH_ACT_PERSISTENT.equals(Ds1Config.validLaunchActivationMode(rawAct)));
        if (!isPersistent) {
            if (launchAutoWaitingForIdle || launchIdleHoldStartMs != 0L) {
                synchronized (launchLock) {
                    launchAutoWaitingForIdle = false;
                    launchIdleHoldStartMs = 0L;
                    launchSeq++;
                }
            }
            return false;
        }
        if (launchAutoAttemptedThisSession || launchOpState != LC_OP_IDLE) return false;
        if (!launchEcuSupported) return false;

        if (launchAutoHotCooldown && f != null && !Double.isNaN(f.gearboxOilTempF)
                && f.gearboxOilTempF <= LC_GEAR_OIL_HOT_REARM_F) {
            synchronized (launchLock) {
                launchAutoHotCooldown = false;
                launchSeq++;
            }
        }
        int targetUnl = Ds1Config.clampLaunchUnlockNm(config.launchUnlockNm);
        int targetBoost = Ds1Config.clampLaunchBoostNm(config.launchBoostNm);
        if (isLaunchSynced(targetUnl, targetBoost)) {
            if (launchAutoWaitingForIdle || launchIdleHoldStartMs != 0L) {
                synchronized (launchLock) {
                    launchAutoWaitingForIdle = false;
                    launchIdleHoldStartMs = 0L;
                    launchSeq++;
                }
            }
            return false;
        }

        boolean settled = true;
        synchronized (launchLock) {
            if (state == STATE_CONNECTED_STREAMING && launchStreamingStartedAtMs <= 0L) {
                launchStreamingStartedAtMs = nowMs;
            }
            if (state != STATE_CONNECTED_STREAMING
                    || launchStreamingStartedAtMs <= 0L
                    || (nowMs - launchStreamingStartedAtMs) < LC_AUTO_CONNECT_SETTLE_MS
                    || (launchAutoNextRetryAtMs > 0L && nowMs < launchAutoNextRetryAtMs)) {
                settled = false;
                launchIdleHoldStartMs = 0L;
                if (!launchAutoWaitingForIdle) {
                    launchAutoWaitingForIdle = true;
                    launchSeq++;
                }
            }
        }
        if (!settled) return false;

        boolean otherBusy = (ecuOpState != ECU_OP_IDLE || calFlashStage != CAL_IDLE
                || isEthanolOpBusy() || uploadPauseActive
                || dynoTracker.isDragRunInProgress()
                || (logger != null && logger.isAutoWotPending()));
        int tc = (f != null) ? classifyLaunchGearOilTemp(f.gearboxOilTempF) : LC_TEMP_OK;
        boolean tempOk = (tc == LC_TEMP_OK) && !launchAutoHotCooldown;
        double spd = currentWheelOrVehSpeedMph(f);
        Ds1Protocol.ChannelRefs lcRefs = channelRefs;
        boolean gboxReady = (lcRefs == null || lcRefs.gbxTOilConv == null)
                || (f != null && !Double.isNaN(f.gearboxOilTempF));
        long sysHoldAge = nowMs - lastSystemHoldAtMs;
        boolean sysHoldVeto = (lastSystemHoldAtMs > 0L && sysHoldAge >= -1000L && sysHoldAge < 5000L);
        long rpmAgeRef = fastRpmWallMs;
        boolean rpmFresh = (rpmAgeRef <= 0L || (nowMs - rpmAgeRef) <= 250L);
        boolean rpmSteady = (f != null && !Double.isNaN(f.rpm) && f.rpm >= 550.0 && f.rpm < 1500.0
                && (Double.isNaN(f.rpmRatePerSec) || f.rpmRatePerSec > -200.0));
        boolean idleOk = (!otherBusy
                && !standbySuspended
                && !shutoffSilenceActive
                && tempOk
                && gboxReady
                && !sysHoldVeto
                && rpmFresh
                && rpmSteady
                && state == STATE_CONNECTED_STREAMING
                && f != null
                && !Double.isNaN(spd) && spd < LC_IDLE_SPEED_MAX_MPH
                && !Double.isNaN(f.pedalPct) && f.pedalPct < 10.0
                && !Double.isNaN(f.battVolts) && f.battVolts >= 12.5);

        synchronized (launchLock) {
            if (!idleOk) {
                launchIdleHoldStartMs = 0L;
                if (!launchAutoWaitingForIdle) {
                    launchAutoWaitingForIdle = true;
                    launchSeq++;
                }
                return false;
            }
            if (launchIdleHoldStartMs <= 0L) {
                launchIdleHoldStartMs = nowMs;
                if (!launchAutoWaitingForIdle) {
                    launchAutoWaitingForIdle = true;
                    launchSeq++;
                }
                return false;
            }
            if ((nowMs - launchIdleHoldStartMs) < LC_AUTO_IDLE_HOLD_MS) {
                return false;
            }
            launchAutoAttemptedThisSession = true;
            launchAutoAttemptCount++;
            launchAutoNextRetryAtMs = 0L;
            launchIdleHoldStartMs = 0L;
            launchAutoWaitingForIdle = false;
            launchCurrentOpIsAuto = true;
            launchLastError = "";
            launchPendingUnlockNm = targetUnl;
            launchPendingNm = targetBoost;
            launchOpSawError = false;
            launchOpSawPermError = false;
            launchOpSawReply = false;
            launchWriteSuccessCount = 0;
            launchExpectedWrites = 0;
            launchStatBank = -1;
            launchStatFreeBytes = -1;
            launchManualStaged = false;
            launchManualStagedAtMs = 0L;
            launchManualRevertPending = false;
            launchManualSilentDisarm = false;
            launchManualRevertHoldStartMs = 0L;
            launchManualRevertArmedAtMs = 0L;
            launchManualRevertArmedWallMs = 0L;
            launchOpStepAtMs = nowMs;
            launchOpState = LC_OP_APPLY_STOP_DS2;
            launchLastEvent = "Auto-Applying Launch...";
            launchSeq++;
        }
        try { com.a8d4.mmi.Ds1HwgRenderer.diag("LC_AUTO_APPLY_START unl=" + targetUnl + " boost=" + targetBoost + " att=" + launchAutoAttemptCount); } catch (Throwable ignored) {}
        return true;
    }

    /**
     * Temperature safety auto-revert for On (Auto) / Persistent Launch Control.
     * Reverts Bank 1 to Bank 0 after 2.0s stationary idle if gearbox oil is outside 130-220F,
     * setting a 210F hot cooldown hysteresis when reverting from >220F so Bank 0/1 never ping-pong.
     */
    public boolean evaluateLaunchAutoTempRevert(Ds1Protocol.TelemetryFrame f, long nowMs) {
        if (!launchBank1Active || launchOpState != LC_OP_IDLE || config == null) {
            launchAutoTempRevertHoldStartMs = 0L;
            return false;
        }
        if (launchAutoRevertNextRetryAtMs > 0L && nowMs < launchAutoRevertNextRetryAtMs) {
            launchAutoTempRevertHoldStartMs = 0L;
            return false;
        }
        String rawAct = config.launchActivationMode;
        boolean isPersistent = Ds1Config.LAUNCH_ACT_PERSISTENT.equals(rawAct)
                || (rawAct != null
                    && !Ds1Config.LAUNCH_ACT_MANUAL.equals(rawAct)
                    && !Ds1Config.LAUNCH_ACT_OFF.equals(rawAct)
                    && Ds1Config.LAUNCH_ACT_PERSISTENT.equals(Ds1Config.validLaunchActivationMode(rawAct)));
        if (!isPersistent) {
            launchAutoTempRevertHoldStartMs = 0L;
            return false;
        }
        if (f == null) return false;
        int tc = classifyLaunchGearOilTemp(f.gearboxOilTempF);
        if (tc == LC_TEMP_OK || (tc == LC_TEMP_COLD && !Double.isNaN(f.gearboxOilTempF) && f.gearboxOilTempF >= LC_GEAR_OIL_COLD_REVERT_F)) {
            launchAutoTempRevertHoldStartMs = 0L;
            return false;
        }
        boolean busyOrLogging = (ecuOpState != ECU_OP_IDLE || calFlashStage != CAL_IDLE
                || isEthanolOpBusy() || uploadPauseActive
                || dynoTracker.isWotActive()
                || dynoTracker.isDragRunInProgress()
                || (logger != null && logger.isAutoWotPending()));
        double spd = currentWheelOrVehSpeedMph(f);
        long sysHoldAge = nowMs - lastSystemHoldAtMs;
        boolean sysHoldVeto = (lastSystemHoldAtMs > 0L && sysHoldAge >= -1000L && sysHoldAge < 5000L);
        long rpmAgeRef = fastRpmWallMs;
        boolean rpmFresh = (rpmAgeRef <= 0L || (nowMs - rpmAgeRef) <= 250L);
        boolean rpmSteady = (!Double.isNaN(f.rpm) && f.rpm >= 450.0 && f.rpm < 1600.0
                && (Double.isNaN(f.rpmRatePerSec) || f.rpmRatePerSec > -200.0));
        boolean stoppedIdle = (!busyOrLogging
                && !standbySuspended
                && !shutoffSilenceActive
                && !sysHoldVeto
                && rpmFresh
                && rpmSteady
                && state == STATE_CONNECTED_STREAMING
                && !Double.isNaN(spd) && spd < LC_IDLE_SPEED_MAX_MPH
                && !Double.isNaN(f.pedalPct) && f.pedalPct < 15.0);
        synchronized (launchLock) {
            if (!launchBank1Active || launchOpState != LC_OP_IDLE) {
                launchAutoTempRevertHoldStartMs = 0L;
                return false;
            }
            if (!stoppedIdle) {
                launchAutoTempRevertHoldStartMs = 0L;
                return false;
            }
            if (launchAutoTempRevertHoldStartMs <= 0L) {
                launchAutoTempRevertHoldStartMs = nowMs;
                return false;
            }
            if ((nowMs - launchAutoTempRevertHoldStartMs) < LC_MANUAL_REVERT_HOLD_MS) {
                return false;
            }
            launchAutoTempRevertHoldStartMs = 0L;
            launchAutoAttemptedThisSession = false;
            launchAutoAttemptCount = 0;
            launchAutoNextRetryAtMs = 0L;
            launchAutoWaitingForIdle = true;
            if (tc == LC_TEMP_HOT) {
                launchAutoHotCooldown = true;
            }
            launchCurrentOpIsAuto = false;
            launchOpSawError = false;
            launchOpSawPermError = false;
            launchOpSawReply = false;
            launchStatBank = -1;
            launchStatFreeBytes = -1;
            launchOpStepAtMs = nowMs;
            launchAutoRevertNextRetryAtMs = 0L;
            launchOpState = LC_OP_REVERT_STOP_DS2;
            launchLastEvent = (tc == LC_TEMP_HOT) ? "Auto-paused (Gear oil hot)" : "Auto-paused (Gear oil cold)";
            launchSeq++;
        }
        try { com.a8d4.mmi.Ds1HwgRenderer.diag("LC_AUTO_TEMP_REVERT_START tc=" + (tc == LC_TEMP_HOT ? "hot" : "cold")); } catch (Throwable ignored) {}
        return true;
    }

    /**
     * Per-run Manual Launch Control auto-revert.
     * Stages during brake+throttle launch hold (brake>=1.1 MPa, pedal>=30%, rpm>=1800, spd<2 mph),
     * arms revert once launch exceeds 8 mph (aborted stage clears cleanly after 5s at <2 mph),
     * and reverts to Bank 0 only after WOT/auto_wot/export finish and car holds idle (<0.5 mph) for 2.0s.
     * Never auto-reverts in On (Auto) / Persistent mode.
     */
    public boolean evaluateLaunchManualRevert(Ds1Protocol.TelemetryFrame f, long nowMs) {
        if (!launchBank1Active || config == null) {
            if (launchManualStaged || launchManualRevertPending || launchManualRevertHoldStartMs != 0L) {
                synchronized (launchLock) {
                    launchManualStaged = false;
                    launchManualStagedAtMs = 0L;
                    launchManualRevertPending = false;
                    launchManualSilentDisarm = false;
                    launchManualRevertHoldStartMs = 0L;
                    launchManualRevertArmedAtMs = 0L;
                    launchManualRevertArmedWallMs = 0L;
                    launchSeq++;
                }
            }
            return false;
        }
        if (launchOpState != LC_OP_IDLE) {
            return false;
        }
        String rawAct = config.launchActivationMode;
        boolean isManual = Ds1Config.LAUNCH_ACT_MANUAL.equals(rawAct)
                || (rawAct != null
                    && !Ds1Config.LAUNCH_ACT_PERSISTENT.equals(rawAct)
                    && !Ds1Config.LAUNCH_ACT_OFF.equals(rawAct)
                    && Ds1Config.LAUNCH_ACT_MANUAL.equals(Ds1Config.validLaunchActivationMode(rawAct)));
        boolean isOff = Ds1Config.LAUNCH_ACT_OFF.equals(rawAct)
                || (!isManual && !Ds1Config.LAUNCH_ACT_PERSISTENT.equals(rawAct)
                    && Ds1Config.LAUNCH_ACT_OFF.equals(Ds1Config.validLaunchActivationMode(rawAct)));
        if (!isManual && !isOff) {
            if (launchManualStaged || launchManualRevertPending || launchManualRevertHoldStartMs != 0L) {
                synchronized (launchLock) {
                    launchManualStaged = false;
                    launchManualStagedAtMs = 0L;
                    launchManualRevertPending = false;
                    launchManualSilentDisarm = false;
                    launchManualRevertHoldStartMs = 0L;
                    launchManualRevertArmedAtMs = 0L;
                    launchManualRevertArmedWallMs = 0L;
                    launchSeq++;
                }
            }
            return false;
        }
        if (f == null) return false;
        double spd = currentWheelOrVehSpeedMph(f);
        if (!isOff && !launchManualRevertPending) {
            boolean stagingNow = (!Double.isNaN(f.brakeMpa) && f.brakeMpa >= LC_BOSCH_BRAKE_GATE_MPA
                    && !Double.isNaN(f.pedalPct) && f.pedalPct >= 30.0
                    && !Double.isNaN(f.rpm) && f.rpm >= LC_MANUAL_STAGE_MIN_RPM
                    && !Double.isNaN(spd) && spd < LC_MANUAL_STAGE_MAX_MPH);
            if (stagingNow) {
                synchronized (launchLock) {
                    launchManualStagedAtMs = nowMs;
                    if (!launchManualStaged) {
                        launchManualStaged = true;
                        launchSeq++;
                    }
                }
                return false;
            }
            if (launchManualStaged) {
                if (!Double.isNaN(spd) && spd >= LC_MANUAL_LAUNCH_MPH) {
                    synchronized (launchLock) {
                        launchManualRevertPending = true;
                        launchManualSilentDisarm = false;
                        launchManualRevertArmedAtMs = nowMs;
                        launchManualRevertArmedWallMs = System.currentTimeMillis();
                        launchManualStaged = false;
                        launchManualStagedAtMs = 0L;
                        launchManualRevertHoldStartMs = 0L;
                        launchSeq++;
                    }
                    return false;
                } else if ((nowMs - launchManualStagedAtMs) > LC_MANUAL_STAGE_GRACE_MS
                        && (Double.isNaN(spd) || spd < LC_MANUAL_STAGE_MAX_MPH)) {
                    synchronized (launchLock) {
                        launchManualStaged = false;
                        launchManualStagedAtMs = 0L;
                        launchSeq++;
                    }
                    return false;
                }
            } else if (isManual && !Double.isNaN(spd) && spd >= LC_MANUAL_DRIVE_OFF_MPH) {
                synchronized (launchLock) {
                    launchManualRevertPending = true;
                    launchManualSilentDisarm = true;
                    launchManualRevertArmedAtMs = nowMs;
                    launchManualRevertArmedWallMs = System.currentTimeMillis();
                    launchManualStaged = false;
                    launchManualStagedAtMs = 0L;
                    launchManualRevertHoldStartMs = 0L;
                    launchSeq++;
                }
                try { com.a8d4.mmi.Ds1HwgRenderer.diag("LC_MANUAL_DRIVEOFF_DISARM spd=" + Math.round(spd)); } catch (Throwable ignored) {}
                return false;
            }
            return false;
        }

        boolean busyOrLogging = (ecuOpState != ECU_OP_IDLE || calFlashStage != CAL_IDLE
                || isEthanolOpBusy() || uploadPauseActive
                || dynoTracker.isWotActive()
                || dynoTracker.isDragRunInProgress()
                || (logger != null && logger.isAutoWotPending()));
        long sysHoldAge = nowMs - lastSystemHoldAtMs;
        boolean sysHoldVeto = (lastSystemHoldAtMs > 0L && sysHoldAge >= -1000L && sysHoldAge < 5000L);
        long rpmAgeRef = fastRpmWallMs;
        boolean rpmFresh = (rpmAgeRef <= 0L || (nowMs - rpmAgeRef) <= 250L);
        boolean rpmSteady = (!Double.isNaN(f.rpm) && f.rpm >= 450.0 && f.rpm < 1600.0
                && (Double.isNaN(f.rpmRatePerSec) || f.rpmRatePerSec > -200.0));
        boolean stoppedIdle = (!busyOrLogging
                && !standbySuspended
                && !shutoffSilenceActive
                && !sysHoldVeto
                && rpmFresh
                && rpmSteady
                && state == STATE_CONNECTED_STREAMING
                && !Double.isNaN(spd) && spd < LC_IDLE_SPEED_MAX_MPH
                && !Double.isNaN(f.pedalPct) && f.pedalPct < 15.0);
        synchronized (launchLock) {
            if ((!isOff && !launchManualRevertPending) || !launchBank1Active || launchOpState != LC_OP_IDLE) {
                return false;
            }
            if (!stoppedIdle) {
                launchManualRevertHoldStartMs = 0L;
                return false;
            }
            if (launchManualRevertHoldStartMs <= 0L) {
                launchManualRevertHoldStartMs = nowMs;
                return false;
            }
            if ((nowMs - launchManualRevertHoldStartMs) < LC_MANUAL_REVERT_HOLD_MS) {
                return false;
            }
            if (launchAutoRevertNextRetryAtMs > 0L && nowMs < launchAutoRevertNextRetryAtMs) {
                launchManualRevertHoldStartMs = 0L;
                return false;
            }
            boolean wasSilentDisarm = launchManualSilentDisarm;
            launchManualRevertHoldStartMs = 0L;
            launchManualStaged = false;
            launchManualStagedAtMs = 0L;
            launchCurrentOpIsAuto = false;
            launchOpSawError = false;
            launchOpSawPermError = false;
            launchOpSawReply = false;
            launchStatBank = -1;
            launchStatFreeBytes = -1;
            launchOpStepAtMs = nowMs;
            launchAutoRevertNextRetryAtMs = 0L;
            launchOpState = LC_OP_REVERT_STOP_DS2;
            launchLastEvent = isOff ? "Auto-reverting (Activation Off)..."
                    : (wasSilentDisarm ? "Auto-reverting (drive-off)..." : "Auto-reverting after launch...");
            launchSeq++;
        }
        try { com.a8d4.mmi.Ds1HwgRenderer.diag("LC_MANUAL_AUTO_REVERT_START"); } catch (Throwable ignored) {}
        return true;
    }

    public void resetLaunchAutoSessionForTest() {
        resetLaunchAutoSessionState();
    }
}
