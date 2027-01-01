package com.a8d4.net;

import com.a8d4.ds1.Ds1Config;
import com.a8d4.ds1.Ds1State;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * Background NMEA-0183 external GPS receiver for A8 D4 MMI 3G+.
 * Option B (V6.62): supports hardwired AMI USB serial receivers via isolated
 * QNX devc-serusb (name=/dev/sergps -> /dev/sergps1) with zero-allocation
 * byte parsing, plus dormant Wi-Fi UDP/TCP :10110 fallback when selected.
 * Java 1.4 / IBM J9 2.3 compatible.
 */
public final class ExternalGpsClient {
    public static final long FIX_STALE_MS = 2500L;
    public static final int TIMING_GOOD_MIN_SATS = 7;
    public static final int TIMING_GOOD_MAX_HDOP_TENTHS = 20;
    public static final int TIMING_GOOD_MIN_SNR_DB = 28;
    public static final String DEFAULT_USB_DEV_PATH = "/dev/sergps1";
    public static final String USB_DEV_BASENAME = "/dev/sergps";
    public static final long USB_STICKY_GRACE_MS = 12000L;
    public static final long USB_ALT_PROBE_MS = 3500L;
    public static final long USB_IDLE_RESWEEP_MS = 60000L;
    public static final long USB_IDLE_PIDIN_MS = 60000L;
    private static final long USB_POLL_DEV_MS = 500L;
    private static final long USB_PARKED_POLL_MS = 2500L;
    private static final long SHELL_TIMEOUT_MS = 2000L;

    private static final double MPH_PER_KNOT = 1.15077945;
    private static final double MPH_PER_KMH = 0.621371;
    private static final int SERIAL_READ_BUF_SIZE = 512;
    private static final int SERIAL_LINE_BUF_SIZE = 128;
    private static final int[] AUTO_BAUD_CYCLE = new int[] { 115200, 38400, 9600 };

    public interface SpeedListener {
        void onGpsSpeed(double speedMph, long nowMs);
    }

    public interface SpeedSampleListener {
        void onGpsSpeedSample(double speedMph, long gpsTimeMs, long wallNowMs);
    }

    public interface AltitudeListener {
        void onGpsAltitude(double altitudeM, long nowMs);
    }

    public interface AltitudeSampleListener {
        void onGpsAltitudeSample(double altitudeM, long gpsTimeMs, long wallNowMs);
    }

    public static final class NmeaSample {
        public String sentenceType = "";
        public boolean isFixLine = false;
        public boolean fixValid = false;
        public boolean hasSpeed = false;
        public double speedMph = Double.NaN;
        public int satellites = -1;
        public boolean hasAltitude = false;
        public double altitudeM = Double.NaN;
        public int utcKey = -1;
        public int utcMsOfDay = -1;
        public int talkerId = 0;
        public int gsvMsgNum = 0;
        public int gsvSnr0 = -1;
        public int gsvSnr1 = -1;
        public int gsvSnr2 = -1;
        public int gsvSnr3 = -1;
        public int hdopTenths = -1;
    }

    private final Ds1Config config;
    private volatile Ds1State ds1State;
    private volatile SpeedListener listener;
    private volatile SpeedSampleListener speedSampleListener;
    private volatile AltitudeListener altListener;
    private volatile AltitudeSampleListener altSampleListener;
    private volatile boolean signalMonitorEnabled = false;
    private volatile boolean signalCapturePaused = false;
    private volatile boolean lowSnrDegraded = false;

    private volatile boolean running = false;
    private volatile boolean tempListenRequested = false;
    private volatile int sessionGen = 0;
    private volatile boolean usbActive = false;
    private volatile boolean wifiActive = false;
    private volatile String activeUsbSource = "";
    private volatile String activeUsbChip = "";
    private volatile int activeUsbBaud = 0;
    private volatile boolean usbDriverRunning = false;

    private Thread workerThread;
    private Thread tcpInThread;
    private volatile DatagramSocket activeUdp;
    private volatile Socket activeTcp;
    private volatile ServerSocket activeTcpServer;
    private volatile InputStream activeSerialIn;
    private volatile FileOutputStream activeSerialOut;

    private final byte[] serialReadBuf = new byte[SERIAL_READ_BUF_SIZE];
    private final byte[] serialLineBuf = new byte[SERIAL_LINE_BUF_SIZE];
    private int serialLineLen = 0;
    private boolean serialInLine = false;
    private final NmeaSample serialSampleScratch = new NmeaSample();
    private long lastRmcAtMs = 0L;
    private int lastRmcUtcKey = -1;
    private long lastGpsUtcMonotonicMs = 0L;
    private int lastGpsUtcMsOfDay = -1;
    private int lastSpeedUtcMsOfDay = -1;

    private volatile int sigAvgSnrDb = -1;
    private volatile int sigPeakSnrDb = -1;
    private volatile int sigSnrSatCount = 0;
    private volatile long lastSigSnrAtMs = 0L;
    private volatile int hdopTenths = -1;
    private volatile long lastHdopAtMs = 0L;
    private long gsvBurstStartMs = 0L;
    private int gsvBurstFirstTalker = 0;
    private int gsvTop0 = 0;
    private int gsvTop1 = 0;
    private int gsvTop2 = 0;
    private int gsvTop3 = 0;
    private int gsvValidCount = 0;

    private volatile long lastPacketAtMs = 0L;
    private volatile long lastFixAtMs = 0L;
    private volatile long lastSpeedAtMs = 0L;
    private volatile long lastAltAtMs = 0L;
    private volatile boolean hasFix = false;
    private volatile double speedMph = Double.NaN;
    private volatile double altitudeM = Double.NaN;
    private volatile int satellites = 0;
    private volatile long lastSatAtMs = 0L;
    private volatile int hz = 0;
    private volatile String sourceIp = "";
    private volatile String statusDetail = "Off";

    private final Object rateLock = new Object();
    private long rateWindowStartMs = 0L;
    private int rateCount = 0;
    private volatile boolean pfUdpConfirmedOpen = false;
    private volatile boolean pfTcpConfirmedOpen = false;
    private volatile boolean apRebound = false;
    private long lastApWaitCheckMs = 0L;
    private long lastPfCheckMs = 0L;
    private int pfCheckAttempts = 0;
    private volatile boolean pfDiagLogged = false;
    private volatile boolean firstRxDiagLogged = false;
    private long lastDriverCheckMs = 0L;
    private String lastUsbDiagState = "";

    public ExternalGpsClient(Ds1Config config, Ds1State ds1State) {
        this.config = config;
        this.ds1State = ds1State;
    }

    public void setDs1State(Ds1State ds1State) { this.ds1State = ds1State; }
    public void setSpeedListener(SpeedListener listener) { this.listener = listener; }
    public void setSpeedSampleListener(SpeedSampleListener listener) { this.speedSampleListener = listener; }
    public void setAltitudeListener(AltitudeListener listener) { this.altListener = listener; }
    public void setAltitudeSampleListener(AltitudeSampleListener listener) { this.altSampleListener = listener; }
    public void setSignalMonitorEnabled(boolean enabled) { this.signalMonitorEnabled = enabled; }
    public boolean isSignalMonitorEnabled() { return signalMonitorEnabled; }
    public void setSignalCapturePaused(boolean paused) { this.signalCapturePaused = paused; }

    private boolean isSignalCaptureActive() {
        if (signalCapturePaused) return false;
        if (!signalMonitorEnabled && !lowSnrDegraded) return false;
        Ds1State s = ds1State;
        return s == null || !s.getDynoTracker().isDragRunInProgress();
    }

    private String getEffectiveSource() {
        return (config != null) ? config.getEffectiveGpsSource() : Ds1Config.GPS_SRC_WIFI;
    }

    private String resolveUsbDevPath() {
        if (config != null && config.gpsUsbDevicePath != null) {
            String p = Ds1Config.validGpsUsbDevicePath(config.gpsUsbDevicePath);
            if (p.length() > 0) return p;
        }
        return DEFAULT_USB_DEV_PATH;
    }

    private boolean isAutoBaudEligible(String usbSource, int cfgBaud) {
        return !Ds1Config.GPS_SRC_USB_UBLOX.equals(usbSource) && cfgBaud == 0;
    }

    private int resolveInitialUsbBaud(String usbSource) {
        int cfgBaud = (config != null) ? Ds1Config.validGpsUsbBaud(config.gpsUsbBaud) : 0;
        if (Ds1Config.GPS_SRC_USB_UBLOX.equals(usbSource)) {
            return (cfgBaud > 0) ? cfgBaud : 115200;
        }
        return (cfgBaud > 0) ? cfgBaud : AUTO_BAUD_CYCLE[0];
    }

    private boolean shouldRun() {
        return tempListenRequested || config == null || config.isGpsEnabled();
    }

    public synchronized void setTempListen(boolean on) {
        tempListenRequested = on;
        if (on) {
            start();
        } else if (config != null && !config.isGpsEnabled()) {
            if (!running && !usbActive && !usbDriverRunning) return;
            stop();
        }
    }

    public synchronized void start() {
        if (!shouldRun()) {
            stop();
            return;
        }
        if (running) return;
        String src = getEffectiveSource();
        if (Ds1Config.GPS_SRC_OFF.equals(src)) {
            src = Ds1Config.GPS_SRC_WIFI;
        }
        running = true;
        firstRxDiagLogged = false;
        lastRmcAtMs = 0L;
        lastRmcUtcKey = -1;
        lastGpsUtcMonotonicMs = 0L;
        lastGpsUtcMsOfDay = -1;
        serialLineLen = 0;
        serialInLine = false;
        final int gen = ++sessionGen;
        int prio = Thread.NORM_PRIORITY;

        if (Ds1Config.isGpsUsbSource(src)) {
            final String sticky = (config != null)
                    ? Ds1Config.validGpsUsbChip(config.gpsUsbLastChip) : Ds1Config.GPS_SRC_USB_FTDI;
            usbActive = true;
            wifiActive = false;
            activeUsbSource = Ds1Config.GPS_SRC_USB;
            activeUsbChip = sticky;
            activeUsbBaud = resolveInitialUsbBaud(sticky);
            pfUdpConfirmedOpen = false;
            pfTcpConfirmedOpen = false;
            apRebound = false;
            lastDriverCheckMs = 0L;
            statusDetail = "USB Wait (" + Ds1Config.formatGpsUsbChipShort(sticky) + ")";
            workerThread = new Thread(new Runnable() {
                public void run() { runUsbSerialLoop(gen); }
            }, "a8d4-ext-gps");
            workerThread.setPriority(prio);
            workerThread.setDaemon(true);
            workerThread.start();
            tcpInThread = null;
            return;
        }

        usbActive = false;
        wifiActive = true;
        activeUsbSource = "";
        activeUsbBaud = 0;
        pfUdpConfirmedOpen = false;
        pfTcpConfirmedOpen = false;
        apRebound = false;
        lastApWaitCheckMs = 0L;
        lastPfCheckMs = 0L;
        pfCheckAttempts = 0;
        pfDiagLogged = false;
        String proto = (config != null) ? Ds1Config.validGpsProtocol(config.gpsProtocol) : Ds1Config.GPS_PROTO_UDP;
        int port = (config != null && config.gpsPort > 0) ? config.gpsPort : 10110;
        statusDetail = Ds1Config.GPS_PROTO_TCP.equals(proto)
                ? ("Scanning TCP :" + port)
                : ("Listening UDP :" + port);
        workerThread = new Thread(new Runnable() {
            public void run() { runLoop(gen); }
        }, "a8d4-ext-gps");
        workerThread.setPriority(prio);
        workerThread.setDaemon(true);
        workerThread.start();

        tcpInThread = new Thread(new Runnable() {
            public void run() { runTcpServerLoop(gen); }
        }, "a8d4-ext-gps-tcpin");
        tcpInThread.setPriority(prio);
        tcpInThread.setDaemon(true);
        tcpInThread.start();
    }

    public synchronized void stop() {
        stopInternal(true, false);
    }

    public synchronized void restart() {
        boolean keepTemp = tempListenRequested;
        String nextSrc = getEffectiveSource();
        boolean keepUsbDriver = Ds1Config.isGpsUsbSource(nextSrc) && usbActive;
        stopInternal(!keepUsbDriver, keepTemp);
        if (shouldRun()) {
            start();
        }
    }

    private synchronized void stopInternal(boolean stopUsbDriver, boolean keepTempListen) {
        running = false;
        if (!keepTempListen) {
            tempListenRequested = false;
        }
        sessionGen++;
        DatagramSocket u = activeUdp;
        activeUdp = null;
        if (u != null) { try { u.close(); } catch (Throwable ignored) {} }
        ServerSocket ss = activeTcpServer;
        activeTcpServer = null;
        if (ss != null) { try { ss.close(); } catch (Throwable ignored) {} }
        Socket s = activeTcp;
        activeTcp = null;
        if (s != null) { try { s.close(); } catch (Throwable ignored) {} }
        InputStream sin = activeSerialIn;
        activeSerialIn = null;
        if (sin != null) { try { sin.close(); } catch (Throwable ignored) {} }
        FileOutputStream sout = activeSerialOut;
        activeSerialOut = null;
        if (sout != null) { try { sout.close(); } catch (Throwable ignored) {} }

        Thread t = workerThread;
        workerThread = null;
        if (t != null && t != Thread.currentThread()) {
            try { t.join(750L); } catch (InterruptedException ignored) {}
        }
        Thread tin = tcpInThread;
        tcpInThread = null;
        if (tin != null && tin != Thread.currentThread()) {
            try { tin.join(500L); } catch (InterruptedException ignored) {}
        }
        boolean hadUsb = usbActive || usbDriverRunning;
        if (stopUsbDriver && hadUsb) {
            stopOwnedUsbDriverIfRunning();
        }
        usbActive = false;
        wifiActive = false;
        activeUsbSource = "";
        activeUsbChip = "";
        activeUsbBaud = 0;
        clearLiveFixState();
        serialLineLen = 0;
        serialInLine = false;
        sourceIp = "";
        statusDetail = (config != null && !config.isGpsEnabled()) ? "Off" : "Disconnected";
    }

    private void clearLiveFixState() {
        hasFix = false;
        speedMph = Double.NaN;
        altitudeM = Double.NaN;
        hz = 0;
        satellites = 0;
        lastSatAtMs = 0L;
        lastPacketAtMs = 0L;
        lastFixAtMs = 0L;
        lastSpeedAtMs = 0L;
        lastAltAtMs = 0L;
        lastRmcAtMs = 0L;
        lastRmcUtcKey = -1;
        lastGpsUtcMonotonicMs = 0L;
        lastGpsUtcMsOfDay = -1;
        lastSpeedUtcMsOfDay = -1;
        sigAvgSnrDb = -1;
        sigPeakSnrDb = -1;
        sigSnrSatCount = 0;
        lastSigSnrAtMs = 0L;
        lowSnrDegraded = false;
        hdopTenths = -1;
        lastHdopAtMs = 0L;
        gsvBurstStartMs = 0L;
        gsvBurstFirstTalker = 0;
        gsvTop0 = 0;
        gsvTop1 = 0;
        gsvTop2 = 0;
        gsvTop3 = 0;
        gsvValidCount = 0;
        synchronized (rateLock) {
            rateWindowStartMs = 0L;
            rateCount = 0;
        }
        Ds1State s = ds1State;
        if (s != null) {
            s.setExternalGpsSignalGood(false);
            com.a8d4.ds1.Ds1DynoTracker tr = s.getDynoTracker();
            if (tr != null) tr.setExternalGpsSignalGood(false);
        }
    }

    public boolean isRunning() { return running; }
    public boolean isWifiActive() { return wifiActive; }
    public boolean isUsbActive() { return usbActive; }
    public String getActiveUsbChip() { return activeUsbChip; }
    public int getSatellites() { return satellites; }
    public int getHz() { return hz; }
    public String getSourceIp() { return sourceIp; }
    public double getSpeedMph() { return speedMph; }
    public double getAltitudeM() { return altitudeM; }
    public boolean isPfUdpConfirmedOpen() { return pfUdpConfirmedOpen; }

    public boolean hasFreshFix(long nowMs) {
        long ts = lastFixAtMs;
        return hasFix && ts > 0L && (nowMs - ts) <= FIX_STALE_MS;
    }

    public boolean hasFreshSpeed(long nowMs) {
        long ts = lastSpeedAtMs;
        return hasFix && !Double.isNaN(speedMph) && ts > 0L && (nowMs - ts) <= FIX_STALE_MS;
    }

    public boolean hasFreshAltitude(long nowMs) {
        long ts = lastAltAtMs;
        return hasFix && !Double.isNaN(altitudeM) && ts > 0L && (nowMs - ts) <= 4500L;
    }

    public boolean hasFreshPacket(long nowMs) {
        long ts = lastPacketAtMs;
        return ts > 0L && (nowMs - ts) <= 4500L;
    }

    public int getFreshSigAvgSnrDb(long nowMs) {
        long ts = lastSigSnrAtMs;
        return (ts > 0L && (nowMs - ts) <= 4500L) ? sigAvgSnrDb : -1;
    }

    public int getFreshSigPeakSnrDb(long nowMs) {
        long ts = lastSigSnrAtMs;
        return (ts > 0L && (nowMs - ts) <= 4500L) ? sigPeakSnrDb : -1;
    }

    public int getFreshHdopTenths(long nowMs) {
        long ts = lastHdopAtMs;
        return (ts > 0L && (nowMs - ts) <= 4500L) ? hdopTenths : -1;
    }

    public int getFreshSatellites(long nowMs) {
        long ts = lastSatAtMs;
        return (ts > 0L && (nowMs - ts) <= 4500L) ? satellites : 0;
    }

    public boolean isSignalGoodForTiming(long nowMs) {
        if (!hasFreshFix(nowMs)) return false;
        if (getFreshSatellites(nowMs) < TIMING_GOOD_MIN_SATS) return false;
        int h = getFreshHdopTenths(nowMs);
        if (h > 0 && h > TIMING_GOOD_MAX_HDOP_TENTHS) return false;
        int snr = getFreshSigAvgSnrDb(nowMs);
        if (snr > 0) {
            if (snr < TIMING_GOOD_MIN_SNR_DB) return false;
        } else if (lowSnrDegraded) {
            return false;
        }
        return true;
    }

    private void syncTimingSignalQuality(long nowMs) {
        Ds1State s = ds1State;
        if (s != null) {
            boolean good = isSignalGoodForTiming(nowMs);
            s.setExternalGpsSignalGood(good);
            com.a8d4.ds1.Ds1DynoTracker tr = s.getDynoTracker();
            if (tr != null) tr.setExternalGpsSignalGood(good);
        }
    }

    public String getStatusText() {
        long now = System.currentTimeMillis();
        if (!shouldRun()) return "Off";
        if (!running) return statusDetail;
        if (usbActive) {
            if (lastPacketAtMs > 0L && (now - lastPacketAtMs) <= FIX_STALE_MS) {
                String chipShort = (activeUsbChip != null && activeUsbChip.length() > 0)
                        ? Ds1Config.formatGpsUsbChipShort(activeUsbChip) : "";
                if (hasFix) {
                    StringBuffer sb = new StringBuffer("USB Lock");
                    if (chipShort.length() > 0) sb.append(" (").append(chipShort).append(')');
                    if (hz > 0) sb.append(' ').append(hz).append("Hz");
                    if (satellites > 0) sb.append(" (").append(satellites).append(" sat)");
                    return sb.toString();
                }
                if (chipShort.length() > 0) {
                    return "USB No Fix (" + chipShort + ", " + satellites + " sat)";
                }
                return "USB No Fix (" + satellites + " sat)";
            }
            return statusDetail;
        }
        if (lastPacketAtMs > 0L && (now - lastPacketAtMs) <= FIX_STALE_MS) {
            if (hasFix) {
                StringBuffer sb = new StringBuffer("Lock");
                if (hz > 0) sb.append(' ').append(hz).append("Hz");
                if (satellites > 0) sb.append(" (").append(satellites).append(" sat)");
                return sb.toString();
            }
            return "Waiting GPS Fix...";
        }
        if (pfUdpConfirmedOpen || pfTcpConfirmedOpen) {
            int port = (config != null && config.gpsPort > 0) ? config.gpsPort : 10110;
            return "Ready :" + port;
        }
        return statusDetail;
    }

    /** Returns deterministic Method B USB probe order with the sticky chipset first. */
    public static String[] buildUsbProbeOrder(String stickyChip) {
        String first = Ds1Config.validGpsUsbChip(stickyChip);
        String[] all = Ds1Config.GPS_USB_CHIPS;
        String[] out = new String[all.length];
        out[0] = first;
        int w = 1;
        for (int i = 0; i < all.length; i++) {
            if (!all[i].equals(first) && w < out.length) {
                out[w++] = all[i];
            }
        }
        return out;
    }

    /** Returns the QNX devc-serusb -d match token for a specific USB chip ID, or empty string if unsupported. */
    public static String expectedVidTokenForSource(String usbChip) {
        if (usbChip == null) return "";
        String t = usbChip.trim();
        if (Ds1Config.GPS_SRC_USB_UBLOX.equalsIgnoreCase(t)) {
            return "vid=0x1546,module=cdc,name=" + USB_DEV_BASENAME;
        }
        if (Ds1Config.GPS_SRC_USB_CP2102.equalsIgnoreCase(t)) {
            return "vid=0x10c4,did=0xea60,name=" + USB_DEV_BASENAME;
        }
        if (Ds1Config.GPS_SRC_USB_FTDI.equalsIgnoreCase(t)) {
            return "vid=0x0403,did=0x6001,name=" + USB_DEV_BASENAME;
        }
        return "";
    }

    /** Builds the isolated QNX devc-serusb launch command for K0942_3 (never touches /dev/serusb1..4). */
    public static String buildDevSerUsbCmd(String usbSource, int initBaud) {
        String spec = expectedVidTokenForSource(usbSource);
        if (spec.length() == 0) return "";
        int b = (initBaud > 0) ? initBaud : 115200;
        return "/sbin/devc-serusb -b " + b + " -E -F -S -I 4096 -O 512 -d path=/dev/io-usb/io-usb," + spec;
    }

    /** Builds the K0942_3 /bin/stty raw-mode command (+raw and 2-digit hex min/time verified on firmware). */
    public static String buildSttyCmd(String devPath, int baud) {
        String p = (devPath != null && devPath.trim().length() > 0) ? devPath.trim() : DEFAULT_USB_DEV_PATH;
        int b = (baud > 0) ? baud : 115200;
        return "/bin/stty baud=" + b + " bits=8 stopb=1 par=none -ihflow -ohflow -isflow -osflow +raw min=00 time=05 < " + p;
    }

    /**
     * Parses `pidin -p devc-serusb ar` output and returns the first numeric PID whose command line
     * explicitly owns `name=/dev/sergps` (and contains requiredToken if non-empty).
     * Never matches the stock cellular modem on /dev/serusb1..4.
     */
    public static int parseOwnedDriverPid(String pidinOutput, String requiredToken) {
        if (pidinOutput == null || pidinOutput.length() == 0) return -1;
        String nameMarker = "name=" + USB_DEV_BASENAME;
        int n = pidinOutput.length();
        int start = 0;
        while (start < n) {
            int nl = pidinOutput.indexOf('\n', start);
            String line = (nl >= 0) ? pidinOutput.substring(start, nl) : pidinOutput.substring(start);
            start = (nl >= 0) ? (nl + 1) : n;
            if (line.indexOf("devc-serusb") < 0) continue;
            if (!containsNameTokenExact(line, nameMarker)) continue;
            if (requiredToken != null && requiredToken.length() > 0 && line.indexOf(requiredToken) < 0) {
                continue;
            }
            int pid = parseLeadingPid(line);
            if (pid > 0) return pid;
        }
        return -1;
    }

    private static boolean containsNameTokenExact(String line, String marker) {
        int from = 0;
        while (from < line.length()) {
            int idx = line.indexOf(marker, from);
            if (idx < 0) return false;
            int after = idx + marker.length();
            if (after >= line.length()) return true;
            char ch = line.charAt(after);
            if (ch == ' ' || ch == '\t' || ch == '\r' || ch == ',') return true;
            from = after;
        }
        return false;
    }

    private static int parseLeadingPid(String line) {
        int len = line.length();
        int i = 0;
        while (i < len && (line.charAt(i) == ' ' || line.charAt(i) == '\t')) i++;
        int dStart = i;
        while (i < len && line.charAt(i) >= '0' && line.charAt(i) <= '9') i++;
        if (i == dStart) return -1;
        if (i < len && line.charAt(i) != ' ' && line.charAt(i) != '\t') return -1;
        try {
            int v = Integer.parseInt(line.substring(dStart, i));
            return (v > 0) ? v : -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    /** Builds a 14-byte RAM-only u-blox UBX-CFG-RATE packet (never sends CFG-CFG / Flash write). */
    public static byte[] buildUbxCfgRate(int measRateMs) {
        if (measRateMs < 20 || measRateMs > 10000) return null;
        byte[] msg = new byte[14];
        msg[0] = (byte) 0xB5;
        msg[1] = (byte) 0x62;
        msg[2] = (byte) 0x06; // CFG
        msg[3] = (byte) 0x08; // RATE
        msg[4] = (byte) 0x06; // length LSB
        msg[5] = (byte) 0x00; // length MSB
        msg[6] = (byte) (measRateMs & 0xFF);
        msg[7] = (byte) ((measRateMs >> 8) & 0xFF);
        msg[8] = (byte) 0x01; // navRate = 1
        msg[9] = (byte) 0x00;
        msg[10] = (byte) 0x01; // timeRef = GPS time
        msg[11] = (byte) 0x00;
        int ckA = 0;
        int ckB = 0;
        for (int i = 2; i < 12; i++) {
            ckA = (ckA + (msg[i] & 0xFF)) & 0xFF;
            ckB = (ckB + ckA) & 0xFF;
        }
        msg[12] = (byte) ckA;
        msg[13] = (byte) ckB;
        return msg;
    }

    private void diagUsbOnce(String stateKey, String msg) {
        if (stateKey != null && stateKey.equals(lastUsbDiagState)) return;
        lastUsbDiagState = (stateKey != null) ? stateKey : "";
        try {
            com.a8d4.mmi.Ds1HwgRenderer.diag(msg);
        } catch (Throwable ignoredDiag) {}
    }

    /**
     * Returns true when ensureUsbDriverSupervised should skip respawning devc-serusb:
     * - pidOut is null (pidin timed out or failed under load), OR
     * - passive check (!forceCheck) finds no PID match while /dev/sergps1 already exists for the same chip.
     */
    public static boolean shouldSkipRespawnOnPidinResult(String pidOut, boolean forceCheck,
                                                         boolean devExists, boolean chipMatches) {
        if (pidOut == null) return true;
        if (!forceCheck && devExists && chipMatches) return true;
        return false;
    }

    private String execShellCapture(String cmd) {
        Process p = null;
        InputStream in = null;
        boolean exited = false;
        try {
            p = Runtime.getRuntime().exec(new String[] { "/bin/sh", "-c", cmd });
            in = p.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream(256);
            byte[] buf = new byte[256];
            long deadline = System.currentTimeMillis() + SHELL_TIMEOUT_MS;
            while (System.currentTimeMillis() < deadline) {
                try {
                    while (in.available() > 0 && out.size() < 4096) {
                        int r = in.read(buf, 0, Math.min(buf.length, 4096 - out.size()));
                        if (r <= 0) break;
                        out.write(buf, 0, r);
                    }
                } catch (Throwable ignoredRead) {}
                try {
                    p.exitValue();
                    exited = true;
                    break;
                } catch (IllegalThreadStateException waitEx) {
                    try { Thread.sleep(25L); } catch (InterruptedException ie) { break; }
                }
            }
            if (!exited) return null;
            try {
                while (out.size() < 4096) {
                    int r = in.read(buf, 0, Math.min(buf.length, 4096 - out.size()));
                    if (r <= 0) break;
                    out.write(buf, 0, r);
                }
            } catch (Throwable ignoredTail) {}
            return new String(out.toByteArray(), "ISO-8859-1");
        } catch (Throwable ignored) {
            return null;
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

    private void execShellQuiet(String cmd) {
        Process p = null;
        boolean exited = false;
        try {
            p = Runtime.getRuntime().exec(new String[] { "/bin/sh", "-c", cmd });
            long deadline = System.currentTimeMillis() + SHELL_TIMEOUT_MS;
            while (System.currentTimeMillis() < deadline) {
                try {
                    p.exitValue();
                    exited = true;
                    break;
                } catch (IllegalThreadStateException waitEx) {
                    try { Thread.sleep(25L); } catch (InterruptedException ie) { break; }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (p != null) {
                try { p.getInputStream().close(); } catch (Throwable ignored) {}
                try { p.getErrorStream().close(); } catch (Throwable ignored) {}
                try { p.getOutputStream().close(); } catch (Throwable ignored) {}
                if (!exited) {
                    try { p.destroy(); } catch (Throwable ignored) {}
                }
            }
        }
    }

    private void stopOwnedUsbDriverIfRunning() {
        if (!new File("/bin/ksh").isFile()) {
            usbDriverRunning = false;
            return;
        }
        String out = execShellCapture("/bin/pidin -p devc-serusb ar 2>/dev/null");
        if (out == null) {
            try { Thread.sleep(150L); } catch (InterruptedException ignored) {}
            out = execShellCapture("/bin/pidin -p devc-serusb ar 2>/dev/null");
        }
        boolean slayedAny = false;
        for (int tries = 0; tries < 3 && out != null; tries++) {
            int pid = parseOwnedDriverPid(out, null);
            if (pid <= 0) break;
            execShellQuiet("/bin/slay " + pid + " >/dev/null 2>&1");
            slayedAny = true;
            diagUsbOnce("stop_" + pid, "GPS_USB_DRV stop pid=" + pid);
            try { Thread.sleep(150L); } catch (InterruptedException ignored) { break; }
            out = execShellCapture("/bin/pidin -p devc-serusb ar 2>/dev/null");
        }
        if (slayedAny) {
            File defaultNode = new File(DEFAULT_USB_DEV_PATH);
            long waitEnd = System.currentTimeMillis() + 1500L;
            while (System.currentTimeMillis() < waitEnd) {
                String chkOut = execShellCapture("/bin/pidin -p devc-serusb ar 2>/dev/null");
                boolean pidGone = (chkOut != null) && (parseOwnedDriverPid(chkOut, null) <= 0);
                if (pidGone && !defaultNode.exists()) break;
                try { Thread.sleep(150L); } catch (InterruptedException ignored) { break; }
            }
        }
        usbDriverRunning = false;
    }

    private void ensureUsbDriverSupervised(String usbChip, int initBaud, boolean forceCheck, int gen) {
        if (!running || gen != sessionGen) return;
        long now = System.currentTimeMillis();
        if (!forceCheck && lastDriverCheckMs > 0L && (now - lastDriverCheckMs) < USB_IDLE_PIDIN_MS
                && usbDriverRunning && usbChip.equals(activeUsbChip)) {
            return;
        }
        lastDriverCheckMs = now;
        String token = expectedVidTokenForSource(usbChip);
        if (token.length() == 0) {
            usbDriverRunning = false;
            return;
        }
        String pidOut = execShellCapture("/bin/pidin -p devc-serusb ar 2>/dev/null");
        if (!running || gen != sessionGen) return;
        boolean devExistsNow = new File(DEFAULT_USB_DEV_PATH).exists();
        boolean chipMatches = usbChip.equals(activeUsbChip);
        if (pidOut == null) {
            if (devExistsNow) {
                usbDriverRunning = true;
                activeUsbChip = usbChip;
            }
            return;
        }
        int matchPid = parseOwnedDriverPid(pidOut, token);
        int anyPid = parseOwnedDriverPid(pidOut, null);
        if (matchPid > 0) {
            usbDriverRunning = true;
            activeUsbChip = usbChip;
            return;
        }
        if (anyPid <= 0 && shouldSkipRespawnOnPidinResult(pidOut, forceCheck, devExistsNow, chipMatches)) {
            usbDriverRunning = true;
            return;
        }
        if (anyPid > 0) {
            if (!running || gen != sessionGen) return;
            execShellQuiet("/bin/slay " + anyPid + " >/dev/null 2>&1");
            diagUsbOnce("swap_" + anyPid + "_" + usbChip, "GPS_USB_DRV swap pid=" + anyPid + " chip=" + usbChip);
            // Confirm old PID exited and /dev/sergps1 unlinked before spawning next driver (max 1500 ms)
            File defaultNode = new File(DEFAULT_USB_DEV_PATH);
            long waitEnd = System.currentTimeMillis() + 1500L;
            while (System.currentTimeMillis() < waitEnd) {
                if (!running || gen != sessionGen) return;
                try { Thread.sleep(150L); } catch (InterruptedException ignored) { break; }
                String chkOut = execShellCapture("/bin/pidin -p devc-serusb ar 2>/dev/null");
                if (chkOut != null && parseOwnedDriverPid(chkOut, null) <= 0 && !defaultNode.exists()) {
                    break;
                }
            }
        }
        if (!running || gen != sessionGen) return;
        String launchCmd = buildDevSerUsbCmd(usbChip, initBaud);
        if (launchCmd.length() == 0) {
            usbDriverRunning = false;
            return;
        }
        execShellQuiet(launchCmd + " </dev/null >/dev/null 2>&1 &");
        try { Thread.sleep(350L); } catch (InterruptedException ignored) {}
        if (!running || gen != sessionGen) {
            if (!running || !usbActive) {
                stopOwnedUsbDriverIfRunning();
            }
            return;
        }
        String postOut = execShellCapture("/bin/pidin -p devc-serusb ar 2>/dev/null");
        int startedPid = (postOut != null) ? parseOwnedDriverPid(postOut, token) : -1;
        usbDriverRunning = (postOut != null) ? (startedPid > 0) : new File(DEFAULT_USB_DEV_PATH).exists();
        if (usbDriverRunning) {
            activeUsbChip = usbChip;
        }
        diagUsbOnce("drv_" + usbChip + "_" + (usbDriverRunning ? "ok" : "fail"),
                "GPS_USB_DRV chip=" + usbChip + " ok=" + (usbDriverRunning ? "Y" : "N")
                        + " pid=" + startedPid + " baud=" + initBaud);
    }

    private void maybeSendUbxRateInit(String usbSource, String devPath) {
        if (!Ds1Config.GPS_SRC_USB_UBLOX.equals(usbSource) || config == null) return;
        String initMode = Ds1Config.validGpsUsbRateInit(config.gpsUsbRateInit);
        int measMs = 0;
        if (Ds1Config.GPS_INIT_10HZ.equals(initMode)) measMs = 100;
        else if (Ds1Config.GPS_INIT_25HZ.equals(initMode)) measMs = 40;
        if (measMs <= 0) return;
        byte[] pkt = buildUbxCfgRate(measMs);
        if (pkt == null) return;
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(devPath);
            activeSerialOut = out;
            out.write(pkt);
            out.flush();
            diagUsbOnce("ubx_" + measMs, "GPS_USB_UBX rateMs=" + measMs);
        } catch (Throwable t) {
            diagUsbOnce("ubx_err", "GPS_USB_UBX err=" + t.getClass().getName());
        } finally {
            activeSerialOut = null;
            if (out != null) try { out.close(); } catch (Throwable ignored) {}
        }
    }

    private void runUsbSerialLoop(int gen) {
        boolean isQnxHost = new File("/bin/ksh").isFile();
        String stickyChip = (config != null)
                ? Ds1Config.validGpsUsbChip(config.gpsUsbLastChip) : Ds1Config.GPS_SRC_USB_FTDI;
        String[] probeOrder = buildUsbProbeOrder(stickyChip);
        String curChip = stickyChip;
        activeUsbChip = curChip;
        boolean parkedOnSticky = false;
        boolean firstSweep = true;
        long lastSweepDoneMs = 0L;
        int baudIdx = 0;
        while (running && gen == sessionGen) {
            if (!Ds1Config.isGpsUsbSource(getEffectiveSource())) {
                break;
            }
            String devPath = resolveUsbDevPath();
            boolean isDefaultDev = DEFAULT_USB_DEV_PATH.equals(devPath);
            int cfgBaud = (config != null) ? Ds1Config.validGpsUsbBaud(config.gpsUsbBaud) : 0;
            File devFile = new File(devPath);

            if (isQnxHost && isDefaultDev) {
                if (!devFile.exists()) {
                    if (!parkedOnSticky) {
                        boolean foundNode = false;
                        for (int idx = 0; idx < probeOrder.length && running && gen == sessionGen; idx++) {
                            if (!Ds1Config.isGpsUsbSource(getEffectiveSource())) break;
                            String candChip = probeOrder[idx];
                            String shortNm = Ds1Config.formatGpsUsbChipShort(candChip);
                            int candBaud = (cfgBaud > 0) ? cfgBaud
                                    : (Ds1Config.GPS_SRC_USB_UBLOX.equals(candChip) ? 115200 : AUTO_BAUD_CYCLE[0]);
                            statusDetail = (idx == 0) ? ("USB Wait (" + shortNm + ")") : ("USB Probe (" + shortNm + ")");
                            ensureUsbDriverSupervised(candChip, candBaud, true, gen);
                            long waitMs = (idx == 0 && firstSweep) ? USB_STICKY_GRACE_MS : USB_ALT_PROBE_MS;
                            long waitEnd = System.currentTimeMillis() + waitMs;
                            while (running && gen == sessionGen) {
                                if (devFile.exists()) {
                                    foundNode = true;
                                    curChip = candChip;
                                    activeUsbChip = candChip;
                                    firstSweep = false;
                                    parkedOnSticky = false;
                                    break;
                                }
                                if (System.currentTimeMillis() >= waitEnd) break;
                                sleepQuiet(USB_POLL_DEV_MS, gen);
                            }
                            if (foundNode) break;
                        }
                        if (!foundNode) {
                            if (!running || gen != sessionGen || !Ds1Config.isGpsUsbSource(getEffectiveSource())) {
                                break;
                            }
                            int parkBaud = (cfgBaud > 0) ? cfgBaud
                                    : (Ds1Config.GPS_SRC_USB_UBLOX.equals(stickyChip) ? 115200 : AUTO_BAUD_CYCLE[0]);
                            ensureUsbDriverSupervised(stickyChip, parkBaud, true, gen);
                            activeUsbChip = stickyChip;
                            curChip = stickyChip;
                            parkedOnSticky = true;
                            firstSweep = false;
                            lastSweepDoneMs = System.currentTimeMillis();
                            statusDetail = usbDriverRunning
                                    ? ("USB Wait (" + Ds1Config.formatGpsUsbChipShort(stickyChip) + ")")
                                    : "USB No Driver";
                            sleepQuiet(USB_PARKED_POLL_MS, gen);
                            continue;
                        }
                    } else {
                        int parkBaud = (cfgBaud > 0) ? cfgBaud
                                : (Ds1Config.GPS_SRC_USB_UBLOX.equals(stickyChip) ? 115200 : AUTO_BAUD_CYCLE[0]);
                        ensureUsbDriverSupervised(stickyChip, parkBaud, false, gen);
                        if (!devFile.exists()) {
                            statusDetail = usbDriverRunning
                                    ? ("USB Wait (" + Ds1Config.formatGpsUsbChipShort(stickyChip) + ")")
                                    : "USB No Driver";
                            sleepQuiet(USB_PARKED_POLL_MS, gen);
                            long nowChk = System.currentTimeMillis();
                            boolean dragBusy = (ds1State != null && ds1State.getDynoTracker() != null
                                    && ds1State.getDynoTracker().isDragRunInProgress());
                            if (!dragBusy && (nowChk - lastSweepDoneMs) >= USB_IDLE_RESWEEP_MS) {
                                parkedOnSticky = false;
                            }
                            continue;
                        }
                        curChip = stickyChip;
                        activeUsbChip = stickyChip;
                    }
                } else {
                    int initBaud = (cfgBaud > 0) ? cfgBaud
                            : (Ds1Config.GPS_SRC_USB_UBLOX.equals(curChip) ? 115200 : AUTO_BAUD_CYCLE[0]);
                    ensureUsbDriverSupervised(curChip, initBaud, false, gen);
                }
            } else {
                if (!devFile.exists()) {
                    statusDetail = "USB Wait (" + devPath + ")";
                    sleepQuiet(USB_PARKED_POLL_MS, gen);
                    continue;
                }
                curChip = (config != null) ? Ds1Config.validGpsUsbChip(config.gpsUsbLastChip) : curChip;
                activeUsbChip = curChip;
            }

            boolean autoBaud = isAutoBaudEligible(curChip, cfgBaud);
            int tryBaud = autoBaud
                    ? AUTO_BAUD_CYCLE[baudIdx % AUTO_BAUD_CYCLE.length]
                    : ((cfgBaud > 0) ? cfgBaud : 115200);
            activeUsbBaud = tryBaud;

            if (isQnxHost && isDefaultDev) {
                execShellQuiet(buildSttyCmd(devPath, tryBaud) + " >/dev/null 2>&1");
                maybeSendUbxRateInit(curChip, devPath);
            }

            FileInputStream in = null;
            long openAtMs = System.currentTimeMillis();
            long lastValidAtMs = 0L;
            long totalValid = 0L;
            boolean stickySavedThisOpen = false;
            boolean hitFileEof = false;
            boolean reopenedForBaud = false;
            serialLineLen = 0;
            serialInLine = false;
            try {
                in = new FileInputStream(devFile);
                activeSerialIn = in;
                if (lastPacketAtMs == 0L) {
                    statusDetail = autoBaud ? ("USB Baud " + tryBaud) : "USB No Data";
                }
                while (running && gen == sessionGen) {
                    int n = in.read(serialReadBuf);
                    long nowMs = System.currentTimeMillis();
                    if (n < 0) {
                        if (!isQnxHost || !isDefaultDev) {
                            if (serialInLine && serialLineLen >= 6) {
                                if (parseNmeaBytes(serialLineBuf, 0, serialLineLen, true, serialSampleScratch)) {
                                    dispatchSerialSample(serialSampleScratch, "USB", nowMs);
                                    totalValid++;
                                }
                            }
                            serialLineLen = 0;
                            serialInLine = false;
                            hitFileEof = true;
                            statusDetail = "USB EOF";
                            break;
                        }
                        // On K0942_3 QNX with stty +raw min=00 time=05, -1 indicates a 0.5s read timeout
                        if (!devFile.exists()) {
                            clearLiveFixState();
                            diagUsbOnce("unplug", "GPS_USB_UNPLUG dev=" + devPath + " chip=" + curChip);
                            parkedOnSticky = true;
                            lastSweepDoneMs = nowMs;
                            statusDetail = "USB Wait (" + Ds1Config.formatGpsUsbChipShort(stickyChip) + ")";
                            break;
                        }
                    } else if (n > 0) {
                        int got = feedSerialBytes(serialReadBuf, n, "USB", nowMs);
                        if (got > 0) {
                            if (totalValid == 0L) {
                                lastUsbDiagState = "";
                            }
                            totalValid += got;
                            lastValidAtMs = nowMs;
                            if (!stickySavedThisOpen && isQnxHost && isDefaultDev) {
                                stickySavedThisOpen = true;
                                if (config != null && !curChip.equals(Ds1Config.validGpsUsbChip(config.gpsUsbLastChip))) {
                                    config.gpsUsbLastChip = curChip;
                                    config.save();
                                    stickyChip = curChip;
                                    probeOrder = buildUsbProbeOrder(stickyChip);
                                    diagUsbOnce("sticky_" + curChip, "GPS_USB_STICKY chip=" + curChip);
                                }
                            }
                        }
                    }

                    if (isQnxHost && isDefaultDev) {
                        if (totalValid == 0L) {
                            if (autoBaud && (nowMs - openAtMs) >= 2500L) {
                                baudIdx = (baudIdx + 1) % AUTO_BAUD_CYCLE.length;
                                reopenedForBaud = true;
                                statusDetail = "USB Baud " + AUTO_BAUD_CYCLE[baudIdx];
                                break;
                            }
                            if ((nowMs - openAtMs) >= 5000L) {
                                statusDetail = "USB No Data";
                                break;
                            }
                        } else if ((nowMs - lastValidAtMs) >= 4000L) {
                            clearLiveFixState();
                            statusDetail = "USB No Data";
                            break;
                        }
                    }
                }
            } catch (IOException ioe) {
                if (running && gen == sessionGen) {
                    clearLiveFixState();
                    statusDetail = "USB Err";
                    diagUsbOnce("ioe_" + ioe.getClass().getName(),
                            "GPS_USB_ERR " + ioe.getClass().getName() + ":" + ioe.getMessage());
                    sleepQuiet(1500L, gen);
                }
            } catch (Throwable t) {
                if (running && gen == sessionGen) {
                    clearLiveFixState();
                    statusDetail = "USB Err";
                    diagUsbOnce("thr_" + t.getClass().getName(),
                            "GPS_USB_ERR " + t.getClass().getName());
                    sleepQuiet(1500L, gen);
                }
            } finally {
                activeSerialIn = null;
                if (in != null) try { in.close(); } catch (Throwable ignored) {}
            }

            if (hitFileEof) {
                while (running && gen == sessionGen) {
                    sleepQuiet(500L, gen);
                }
                break;
            }
            if (running && gen == sessionGen) {
                sleepQuiet(reopenedForBaud ? 150L : 500L, gen);
            }
        }
    }

    /** Zero-allocation byte feeder for serial NMEA streams; resyncs on '$' and ignores binary UBX bytes. */
    private int feedSerialBytes(byte[] buf, int n, String fromLabel, long nowMs) {
        int parsed = 0;
        for (int i = 0; i < n; i++) {
            int b = buf[i] & 0xFF;
            if (b == '$') {
                serialLineBuf[0] = (byte) '$';
                serialLineLen = 1;
                serialInLine = true;
            } else if (b == '\r' || b == '\n') {
                if (serialInLine && serialLineLen >= 6) {
                    if (parseNmeaBytes(serialLineBuf, 0, serialLineLen, true, serialSampleScratch, isSignalCaptureActive())) {
                        dispatchSerialSample(serialSampleScratch, fromLabel, nowMs);
                        parsed++;
                    }
                }
                serialLineLen = 0;
                serialInLine = false;
            } else if (serialInLine) {
                if (b < 0x20 || b > 0x7E) {
                    serialLineLen = 0;
                    serialInLine = false;
                } else if (serialLineLen < SERIAL_LINE_BUF_SIZE) {
                    serialLineBuf[serialLineLen++] = (byte) b;
                } else {
                    serialLineLen = 0;
                    serialInLine = false;
                }
            }
        }
        return parsed;
    }

    private long resolveEpochGpsTimeMs(int utcMsOfDay, long wallNowMs) {
        if (utcMsOfDay >= 0) {
            if (lastGpsUtcMsOfDay < 0) {
                lastGpsUtcMonotonicMs = wallNowMs;
                lastGpsUtcMsOfDay = utcMsOfDay;
                return lastGpsUtcMonotonicMs;
            }
            int delta = utcMsOfDay - lastGpsUtcMsOfDay;
            if (delta < -43200000) {
                delta += 86400000;
            } else if (delta > 43200000) {
                delta -= 86400000;
            }
            if (delta == 0) {
                return lastGpsUtcMonotonicMs;
            }
            if (delta < 0 && delta >= -10000) {
                return -1L;
            }
            if (delta > 0 && delta <= 10000) {
                lastGpsUtcMonotonicMs += delta;
                lastGpsUtcMsOfDay = utcMsOfDay;
                return lastGpsUtcMonotonicMs;
            }
            lastGpsUtcMonotonicMs = (wallNowMs > lastGpsUtcMonotonicMs) ? wallNowMs : lastGpsUtcMonotonicMs;
            lastGpsUtcMsOfDay = utcMsOfDay;
            return lastGpsUtcMonotonicMs;
        }
        return (lastGpsUtcMonotonicMs > 0L) ? lastGpsUtcMonotonicMs : wallNowMs;
    }

    private void emitGpsAltitude(double altM, long gpsTimeMs, long wallNowMs) {
        altitudeM = altM;
        lastAltAtMs = wallNowMs;
        syncTimingSignalQuality(wallNowMs);
        AltitudeSampleListener scb = altSampleListener;
        if (scb != null) {
            scb.onGpsAltitudeSample(altM, gpsTimeMs, wallNowMs);
        }
        AltitudeListener altCb = altListener;
        if (altCb != null) {
            altCb.onGpsAltitude(altM, wallNowMs);
        }
    }

    private void insertGsvTop(int snr) {
        if (snr <= 0 || snr > 99) return;
        gsvValidCount++;
        if (snr >= gsvTop0) {
            gsvTop3 = gsvTop2; gsvTop2 = gsvTop1; gsvTop1 = gsvTop0; gsvTop0 = snr;
        } else if (snr >= gsvTop1) {
            gsvTop3 = gsvTop2; gsvTop2 = gsvTop1; gsvTop1 = snr;
        } else if (snr >= gsvTop2) {
            gsvTop3 = gsvTop2; gsvTop2 = snr;
        } else if (snr > gsvTop3) {
            gsvTop3 = snr;
        }
    }

    private void commitGsvBurst(long burstAtMs) {
        if (gsvValidCount <= 0) return;
        int n = (gsvValidCount >= 4) ? 4 : gsvValidCount;
        int sum = gsvTop0;
        if (n >= 2) sum += gsvTop1;
        if (n >= 3) sum += gsvTop2;
        if (n >= 4) sum += gsvTop3;
        sigAvgSnrDb = (sum + (n >> 1)) / n;
        sigPeakSnrDb = gsvTop0;
        sigSnrSatCount = gsvValidCount;
        lastSigSnrAtMs = burstAtMs;
        lowSnrDegraded = (sigAvgSnrDb > 0 && sigAvgSnrDb < TIMING_GOOD_MIN_SNR_DB);
    }

    private void recordGsvSample(NmeaSample s, long nowMs) {
        if (gsvBurstStartMs == 0L
                || (nowMs - gsvBurstStartMs) > 450L
                || (s.gsvMsgNum == 1 && s.talkerId == gsvBurstFirstTalker && (nowMs - gsvBurstStartMs) >= 150L)) {
            if (gsvValidCount > 0) {
                commitGsvBurst(gsvBurstStartMs > 0L ? gsvBurstStartMs : nowMs);
            }
            gsvBurstStartMs = nowMs;
            gsvBurstFirstTalker = s.talkerId;
            gsvTop0 = 0; gsvTop1 = 0; gsvTop2 = 0; gsvTop3 = 0;
            gsvValidCount = 0;
        }
        if (s.gsvSnr0 > 0) insertGsvTop(s.gsvSnr0);
        if (s.gsvSnr1 > 0) insertGsvTop(s.gsvSnr1);
        if (s.gsvSnr2 > 0) insertGsvTop(s.gsvSnr2);
        if (s.gsvSnr3 > 0) insertGsvTop(s.gsvSnr3);
        if (gsvValidCount > 0 && (lastSigSnrAtMs == 0L || lastSigSnrAtMs == gsvBurstStartMs || (nowMs - lastSigSnrAtMs) >= 1500L)) {
            commitGsvBurst(gsvBurstStartMs);
        }
        syncTimingSignalQuality(nowMs);
    }

    private void emitGpsSpeed(double mph, long gpsTimeMs, long wallNowMs) {
        speedMph = mph;
        lastSpeedAtMs = wallNowMs;
        hasFix = true;
        lastFixAtMs = wallNowMs;
        syncTimingSignalQuality(wallNowMs);
        recordHzSample((gpsTimeMs > 0L) ? gpsTimeMs : wallNowMs);
        SpeedSampleListener scb = speedSampleListener;
        if (scb != null) {
            scb.onGpsSpeedSample(mph, gpsTimeMs, wallNowMs);
        }
        SpeedListener cb = listener;
        if (cb != null) {
            cb.onGpsSpeed(mph, wallNowMs);
        }
    }

    private void dispatchSerialSample(NmeaSample s, String fromLabel, long nowMs) {
        lastPacketAtMs = nowMs;
        if (fromLabel != null && fromLabel.length() > 0) sourceIp = fromLabel;
        if (!firstRxDiagLogged) {
            firstRxDiagLogged = true;
            try {
                com.a8d4.mmi.Ds1HwgRenderer.diag("GPS_RX_FIRST type=" + s.sentenceType
                        + " from=" + (sourceIp != null ? sourceIp : ""));
            } catch (Throwable ignoredDiag) {}
        }
        if ("GSV".equals(s.sentenceType)) {
            if (isSignalCaptureActive()) {
                recordGsvSample(s, nowMs);
            }
            return;
        }
        if (s.satellites >= 0) {
            satellites = s.satellites;
            lastSatAtMs = nowMs;
        }
        if (s.hdopTenths > 0) {
            hdopTenths = s.hdopTenths;
            lastHdopAtMs = nowMs;
        }
        if (s.isFixLine) {
            if (s.fixValid) {
                hasFix = true;
                lastFixAtMs = nowMs;
            } else if ("RMC".equals(s.sentenceType) || "GGA".equals(s.sentenceType)) {
                hasFix = false;
            }
        }
        syncTimingSignalQuality(nowMs);
        if ("GGA".equals(s.sentenceType) && s.hasAltitude && !Double.isNaN(s.altitudeM)) {
            long gpsTimeMs = resolveEpochGpsTimeMs(s.utcMsOfDay, nowMs);
            if (gpsTimeMs >= 0L) {
                emitGpsAltitude(s.altitudeM, gpsTimeMs, nowMs);
            }
        }
        if ("RMC".equals(s.sentenceType) && s.hasSpeed && !Double.isNaN(s.speedMph)) {
            if (s.utcMsOfDay >= 0 && s.utcMsOfDay == lastSpeedUtcMsOfDay) return;
            long gpsTimeMs = resolveEpochGpsTimeMs(s.utcMsOfDay, nowMs);
            if (gpsTimeMs < 0L) return;
            lastSpeedUtcMsOfDay = s.utcMsOfDay;
            lastRmcAtMs = nowMs;
            lastRmcUtcKey = s.utcKey;
            emitGpsSpeed(s.speedMph, gpsTimeMs, nowMs);
        } else if ("VTG".equals(s.sentenceType) && s.hasSpeed && !Double.isNaN(s.speedMph)) {
            if (lastRmcAtMs == 0L || (nowMs - lastRmcAtMs) > 1500L) {
                long gpsTimeMs = (nowMs > lastGpsUtcMonotonicMs) ? nowMs : lastGpsUtcMonotonicMs;
                lastGpsUtcMonotonicMs = gpsTimeMs;
                emitGpsSpeed(s.speedMph, gpsTimeMs, nowMs);
            }
        }
    }

    /** Processes one or more CR/LF-separated NMEA sentences (used by Wi-Fi UDP/TCP readers and tests). */
    public void processNmeaPayload(String payload, String fromIp, long nowMs) {
        if (payload == null || payload.length() == 0) return;
        boolean wantGsv = isSignalCaptureActive();
        int n = payload.length();
        int start = 0;
        boolean burstHasSpeed = false;
        double burstSpeedMph = Double.NaN;
        int burstUtcMsOfDay = -1;
        boolean burstFromRmc = false;
        boolean burstHasAlt = false;
        double burstAltM = Double.NaN;
        int burstAltUtcMsOfDay = -1;
        while (start < n) {
            int nl = payload.indexOf('\n', start);
            String line = (nl >= 0) ? payload.substring(start, nl) : payload.substring(start);
            start = (nl >= 0) ? (nl + 1) : n;
            NmeaSample s = parseNmeaLine(line, wantGsv);
            if (s == null) continue;

            lastPacketAtMs = nowMs;
            if (fromIp != null && fromIp.length() > 0) sourceIp = fromIp;
            if (!firstRxDiagLogged) {
                firstRxDiagLogged = true;
                try {
                    com.a8d4.mmi.Ds1HwgRenderer.diag("GPS_RX_FIRST type=" + s.sentenceType
                            + " from=" + (sourceIp != null ? sourceIp : ""));
                } catch (Throwable ignoredDiag) {}
            }
            if ("GSV".equals(s.sentenceType)) {
                if (wantGsv) recordGsvSample(s, nowMs);
                continue;
            }

            if (s.satellites >= 0) {
                satellites = s.satellites;
                lastSatAtMs = nowMs;
            }
            if (s.hdopTenths > 0) {
                hdopTenths = s.hdopTenths;
                lastHdopAtMs = nowMs;
            }
            if (s.isFixLine) {
                if (s.fixValid) {
                    hasFix = true;
                    lastFixAtMs = nowMs;
                } else if ("RMC".equals(s.sentenceType) || "GGA".equals(s.sentenceType)) {
                    hasFix = false;
                }
            }
            syncTimingSignalQuality(nowMs);
            if ("RMC".equals(s.sentenceType) && s.hasSpeed && !Double.isNaN(s.speedMph)) {
                if (burstHasSpeed && (burstFromRmc || s.utcMsOfDay < 0 || s.utcMsOfDay != burstUtcMsOfDay)) {
                    if (burstHasAlt) {
                        long aTs = resolveEpochGpsTimeMs(burstAltUtcMsOfDay, nowMs);
                        if (aTs >= 0L) emitGpsAltitude(burstAltM, aTs, nowMs);
                        burstHasAlt = false;
                        burstAltUtcMsOfDay = -1;
                    }
                    if (!burstFromRmc || burstUtcMsOfDay < 0 || burstUtcMsOfDay != lastSpeedUtcMsOfDay) {
                        long prevGpsTs = burstFromRmc
                                ? resolveEpochGpsTimeMs(burstUtcMsOfDay, nowMs)
                                : ((nowMs > lastGpsUtcMonotonicMs) ? (lastGpsUtcMonotonicMs = nowMs) : lastGpsUtcMonotonicMs);
                        if (prevGpsTs >= 0L) {
                            if (burstFromRmc) lastSpeedUtcMsOfDay = burstUtcMsOfDay;
                            emitGpsSpeed(burstSpeedMph, prevGpsTs, nowMs);
                        }
                    }
                }
                lastRmcAtMs = nowMs;
                lastRmcUtcKey = s.utcKey;
                burstHasSpeed = true;
                burstFromRmc = true;
                burstSpeedMph = s.speedMph;
                burstUtcMsOfDay = s.utcMsOfDay;
            } else if ("VTG".equals(s.sentenceType) && s.hasSpeed && !Double.isNaN(s.speedMph)) {
                if (!burstFromRmc && (lastRmcAtMs == 0L || (nowMs - lastRmcAtMs) > 1500L)) {
                    burstHasSpeed = true;
                    burstSpeedMph = s.speedMph;
                    burstUtcMsOfDay = -1;
                }
            }
            if (s.hasAltitude && !Double.isNaN(s.altitudeM)) {
                if (burstHasSpeed && burstFromRmc && s.utcMsOfDay >= 0 && s.utcMsOfDay != burstUtcMsOfDay) {
                    if (burstHasAlt) {
                        long aTs = resolveEpochGpsTimeMs(burstAltUtcMsOfDay, nowMs);
                        if (aTs >= 0L) emitGpsAltitude(burstAltM, aTs, nowMs);
                    }
                    if (burstUtcMsOfDay < 0 || burstUtcMsOfDay != lastSpeedUtcMsOfDay) {
                        long prevGpsTs = resolveEpochGpsTimeMs(burstUtcMsOfDay, nowMs);
                        if (prevGpsTs >= 0L) {
                            lastSpeedUtcMsOfDay = burstUtcMsOfDay;
                            emitGpsSpeed(burstSpeedMph, prevGpsTs, nowMs);
                        }
                    }
                    burstHasSpeed = false;
                    burstFromRmc = false;
                    burstUtcMsOfDay = -1;
                }
                burstHasAlt = true;
                burstAltM = s.altitudeM;
                burstAltUtcMsOfDay = s.utcMsOfDay;
            }
        }
        if (burstHasAlt) {
            long aTs = resolveEpochGpsTimeMs(burstAltUtcMsOfDay, nowMs);
            if (aTs >= 0L) emitGpsAltitude(burstAltM, aTs, nowMs);
        }
        if (burstHasSpeed) {
            if (!burstFromRmc || burstUtcMsOfDay < 0 || burstUtcMsOfDay != lastSpeedUtcMsOfDay) {
                long gpsTimeMs = burstFromRmc
                        ? resolveEpochGpsTimeMs(burstUtcMsOfDay, nowMs)
                        : ((nowMs > lastGpsUtcMonotonicMs) ? (lastGpsUtcMonotonicMs = nowMs) : lastGpsUtcMonotonicMs);
                if (gpsTimeMs >= 0L) {
                    if (burstFromRmc) lastSpeedUtcMsOfDay = burstUtcMsOfDay;
                    emitGpsSpeed(burstSpeedMph, gpsTimeMs, nowMs);
                }
            }
        }
    }

    /** Opens QNX pf inbound UDP+TCP ports once uap0 (192.168.1.1) is up after boot (Wi-Fi mode only). */
    public void ensureApPfOpen() {
        if (!running || !wifiActive) return;
        if (!new java.io.File("/bin/ksh").isFile()) return;
        boolean needPf = (!pfUdpConfirmedOpen || !pfTcpConfirmedOpen) && pfCheckAttempts < 6;
        if (apRebound && !needPf) return;

        long now = System.currentTimeMillis();
        if (lastApWaitCheckMs > 0L && (now - lastApWaitCheckMs) < 5000L) return;
        lastApWaitCheckMs = now;

        String[] ips = Ds1State.discoverLocalIpv4Addresses();
        boolean hasAp = false;
        for (int i = 0; ips != null && i < ips.length; i++) {
            if ("192.168.1.1".equals(ips[i])) { hasAp = true; break; }
        }
        if (!hasAp) return;

        if (!apRebound) {
            apRebound = true;
            if (lastPacketAtMs == 0L) {
                DatagramSocket u = activeUdp;
                activeUdp = null;
                if (u != null) { try { u.close(); } catch (Throwable ignored) {} }
            }
        }

        if (needPf && (lastPfCheckMs == 0L || (now - lastPfCheckMs) >= 15000L)) {
            lastPfCheckMs = now;
            pfCheckAttempts++;
            int port = (config != null && config.gpsPort > 0) ? config.gpsPort : 10110;
            if (!pfUdpConfirmedOpen) {
                pfUdpConfirmedOpen = SdLogHttpServer.ensureQnxPfPortOpen(port, "udp");
            }
            if (!pfTcpConfirmedOpen) {
                pfTcpConfirmedOpen = SdLogHttpServer.ensureQnxPfPortOpen(port, "tcp");
            }
            if (!pfDiagLogged || (pfUdpConfirmedOpen && pfTcpConfirmedOpen)) {
                pfDiagLogged = true;
                try {
                    com.a8d4.mmi.Ds1HwgRenderer.diag("GPS_PF udp=" + (pfUdpConfirmedOpen ? "Y" : "N")
                            + " tcp=" + (pfTcpConfirmedOpen ? "Y" : "N") + " port=" + port);
                } catch (Throwable ignoredDiag) {}
            }
        }
    }

    private void recordHzSample(long sampleTsMs) {
        synchronized (rateLock) {
            if (rateWindowStartMs == 0L || sampleTsMs < rateWindowStartMs
                    || (sampleTsMs - rateWindowStartMs) > 5000L) {
                rateWindowStartMs = sampleTsMs;
                rateCount = 0;
                return;
            }
            rateCount++;
            long dt = sampleTsMs - rateWindowStartMs;
            if (dt >= 1000L) {
                hz = (int) Math.max(1L, Math.round((rateCount * 1000.0) / dt));
                rateWindowStartMs = sampleTsMs;
                rateCount = 0;
            }
        }
    }

    private void runLoop(int gen) {
        byte[] pktBuf = new byte[512];
        while (running && gen == sessionGen) {
            String proto = (config != null) ? Ds1Config.validGpsProtocol(config.gpsProtocol) : Ds1Config.GPS_PROTO_UDP;
            int port = (config != null && config.gpsPort > 0) ? config.gpsPort : 10110;
            if (Ds1Config.GPS_PROTO_TCP.equals(proto)) {
                runTcpCycle(gen, port);
            } else {
                runUdpCycle(gen, port, pktBuf);
            }
        }
    }

    private void runUdpCycle(int gen, int port, byte[] pktBuf) {
        DatagramSocket sock = null;
        try {
            sock = new DatagramSocket(port);
            try { sock.setBroadcast(true); } catch (Throwable ignoredBc) {}
            sock.setSoTimeout(1000);
            activeUdp = sock;
            ensureApPfOpen();
            statusDetail = "Listening UDP :" + port;
            DatagramPacket pkt = new DatagramPacket(pktBuf, pktBuf.length);
            while (running && gen == sessionGen) {
                try {
                    pkt.setLength(pktBuf.length);
                    sock.receive(pkt);
                    int len = pkt.getLength();
                    if (len > 0) {
                        String text = new String(pkt.getData(), pkt.getOffset(), len, "ISO-8859-1");
                        String from = (pkt.getAddress() != null) ? pkt.getAddress().getHostAddress() : "";
                        processNmeaPayload(text, from, System.currentTimeMillis());
                    }
                } catch (java.io.InterruptedIOException timeoutIgnored) {
                    // 1s timeout so stop()/restart() wakes cleanly without spinning CPU
                }
            }
        } catch (Throwable t) {
            if (running && gen == sessionGen) {
                statusDetail = "UDP :" + port + " err";
                sleepQuiet(2500L, gen);
            }
        } finally {
            activeUdp = null;
            if (sock != null) {
                try { sock.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private void runTcpCycle(int gen, int port) {
        statusDetail = "Scanning TCP :" + port;
        String ex1 = (config != null) ? config.ds1Host : "192.168.4.1";
        String ex2 = (ds1State != null && ds1State.getActiveHost() != null)
                ? ds1State.getActiveHost()
                : ((config != null) ? config.lastDs1Host : null);
        String[] peers = Ds1State.discoverArpPeersExcluding(ex1, ex2);
        Socket sock = null;
        String peerHost = null;
        for (int i = 0; peers != null && i < peers.length && running && gen == sessionGen; i++) {
            String h = peers[i];
            if (h == null || h.length() == 0) continue;
            try {
                sock = Ds1State.connectWithTimeoutForGps(h, port, 550);
                peerHost = h;
                break;
            } catch (Throwable ignored) {}
        }
        if (sock == null) {
            sleepQuiet(3000L, gen);
            return;
        }

        activeTcp = sock;
        statusDetail = "TCP " + peerHost + ":" + port;
        streamTcpSocket(sock, peerHost, gen);
        activeTcp = null;
        sleepQuiet(1500L, gen);
    }

    private void runTcpServerLoop(int gen) {
        while (running && gen == sessionGen) {
            int port = (config != null && config.gpsPort > 0) ? config.gpsPort : 10110;
            ServerSocket ss = null;
            boolean failed = false;
            try {
                ss = new ServerSocket(port, 4);
                ss.setSoTimeout(1500);
                activeTcpServer = ss;
                while (running && gen == sessionGen) {
                    int curPort = (config != null && config.gpsPort > 0) ? config.gpsPort : 10110;
                    if (curPort != port) break;
                    Socket cli = null;
                    try {
                        cli = ss.accept();
                    } catch (java.io.InterruptedIOException timeoutIgnored) {
                        continue;
                    }
                    if (cli != null) {
                        String from = (cli.getInetAddress() != null) ? cli.getInetAddress().getHostAddress() : "";
                        streamTcpSocket(cli, from, gen);
                    }
                }
            } catch (Throwable ignored) {
                failed = true;
            } finally {
                if (activeTcpServer == ss) activeTcpServer = null;
                if (ss != null) { try { ss.close(); } catch (Throwable ignored) {} }
            }
            if (failed && running && gen == sessionGen) {
                sleepQuiet(2500L, gen);
            }
        }
    }

    private void streamTcpSocket(Socket sock, String peerHost, int gen) {
        InputStream in = null;
        try {
            sock.setSoTimeout(1000);
            in = sock.getInputStream();
            byte[] buf = new byte[512];
            StringBuffer acc = new StringBuffer(256);
            while (running && gen == sessionGen) {
                int n;
                try {
                    n = in.read(buf);
                } catch (java.io.InterruptedIOException timeoutIgnored) {
                    continue;
                }
                if (n < 0) break;
                for (int i = 0; i < n; i++) {
                    char ch = (char) (buf[i] & 0xFF);
                    if (ch == '\n' || ch == '\r') {
                        if (acc.length() > 0) {
                            processNmeaPayload(acc.toString(), peerHost, System.currentTimeMillis());
                            acc.setLength(0);
                        }
                    } else if (acc.length() < 240) {
                        acc.append(ch);
                    } else {
                        acc.setLength(0);
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
            try { sock.close(); } catch (Throwable ignored) {}
        }
    }

    private void sleepQuiet(long ms, int gen) {
        long end = System.currentTimeMillis() + ms;
        while (running && gen == sessionGen && System.currentTimeMillis() < end) {
            try { Thread.sleep(200L); } catch (InterruptedException ignored) { break; }
        }
    }

    /**
     * Zero-allocation byte-buffer NMEA-0183 parser ($xxRMC, $xxVTG, $xxGGA, and on-demand $xxGSV).
     * Checks the 3-byte sentence tag BEFORE checksum XOR scanning so unwanted sentences exit in O(1).
     */
    public static boolean parseNmeaBytes(byte[] buf, int off, int len, boolean requireChecksum, NmeaSample out) {
        return parseNmeaBytes(buf, off, len, requireChecksum, out, false);
    }

    public static boolean parseNmeaBytes(byte[] buf, int off, int len, boolean requireChecksum,
                                         NmeaSample out, boolean parseGsv) {
        if (buf == null || out == null || off < 0 || len < 6 || off + len > buf.length) return false;
        int start = off;
        int end = off + len;
        while (start < end && (buf[start] & 0xFF) <= 0x20) start++;
        while (end > start && (buf[end - 1] & 0xFF) <= 0x20) end--;
        int dollar = -1;
        for (int i = start; i < end; i++) {
            if ((buf[i] & 0xFF) == '$') { dollar = i; break; }
        }
        if (dollar < 0) return false;
        start = dollar;
        int span = end - start;
        if (span < 6 || span > SERIAL_LINE_BUF_SIZE) return false;

        int c0 = indexOfByte(buf, start, end, (byte) ',');
        int tagEnd = (c0 >= 0) ? c0 : end;
        int starInTag = indexOfByte(buf, start + 1, tagEnd, (byte) '*');
        if (starInTag >= 0) tagEnd = starInTag;
        if (tagEnd - start < 6) return false;
        int t0 = toUpperAscii(buf[tagEnd - 3] & 0xFF);
        int t1 = toUpperAscii(buf[tagEnd - 2] & 0xFF);
        int t2 = toUpperAscii(buf[tagEnd - 1] & 0xFF);
        boolean isRmc = (t0 == 'R' && t1 == 'M' && t2 == 'C');
        boolean isVtg = (t0 == 'V' && t1 == 'T' && t2 == 'G');
        boolean isGga = (t0 == 'G' && t1 == 'G' && t2 == 'A');
        boolean isGsv = parseGsv && (t0 == 'G' && t1 == 'S' && t2 == 'V');
        if (!isRmc && !isVtg && !isGga && !isGsv) return false;

        for (int i = start; i < end; i++) {
            int b = buf[i] & 0xFF;
            if (b < 0x20 || b > 0x7E) return false;
        }

        int star = -1;
        for (int i = start + 1; i < end; i++) {
            if ((buf[i] & 0xFF) == '*') { star = i; break; }
        }
        int bodyEnd = end;
        if (star >= 0) {
            if (star + 3 > end) return false;
            int hi = hexDigit(buf[star + 1] & 0xFF);
            int lo = hexDigit(buf[star + 2] & 0xFF);
            if (hi < 0 || lo < 0) return false;
            int expected = (hi << 4) | lo;
            int sum = 0;
            for (int i = start + 1; i < star; i++) {
                sum ^= (buf[i] & 0xFF);
            }
            if ((sum & 0xFF) != expected) return false;
            bodyEnd = star;
        } else if (requireChecksum) {
            return false;
        }
        if (bodyEnd - start < 6) return false;

        if (isRmc) {
            resetSample(out, "RMC", true);
            int field = 0;
            int fs = start;
            while (fs <= bodyEnd) {
                int comma = indexOfByte(buf, fs, bodyEnd, (byte) ',');
                int fe = (comma >= 0) ? comma : bodyEnd;
                if (field == 1) {
                    out.utcKey = parseAsciiUtcKey(buf, fs, fe - fs);
                    out.utcMsOfDay = parseAsciiUtcMsOfDay(buf, fs, fe - fs);
                } else if (field == 2) {
                    int ts = trimStart(buf, fs, fe);
                    int te = trimEnd(buf, ts, fe);
                    out.fixValid = (te - ts == 1 && toUpperAscii(buf[ts] & 0xFF) == 'A');
                } else if (field == 7 && out.fixValid) {
                    double knots = parseAsciiDouble(buf, fs, fe - fs);
                    if (!Double.isNaN(knots) && knots >= 0.0 && knots < 400.0) {
                        out.hasSpeed = true;
                        out.speedMph = knots * MPH_PER_KNOT;
                    }
                    break;
                }
                if (comma < 0) break;
                fs = comma + 1;
                field++;
            }
            return true;
        }

        if (isVtg) {
            double knots = Double.NaN;
            double kmh = Double.NaN;
            boolean badMode = false;
            int field = 0;
            int fs = start;
            while (fs <= bodyEnd) {
                int comma = indexOfByte(buf, fs, bodyEnd, (byte) ',');
                int fe = (comma >= 0) ? comma : bodyEnd;
                if (field == 5) {
                    knots = parseAsciiDouble(buf, fs, fe - fs);
                } else if (field == 7) {
                    kmh = parseAsciiDouble(buf, fs, fe - fs);
                } else if (field == 9) {
                    int ts = trimStart(buf, fs, fe);
                    int te = trimEnd(buf, ts, fe);
                    if (te - ts == 1 && toUpperAscii(buf[ts] & 0xFF) == 'N') {
                        badMode = true;
                    }
                    break;
                }
                if (comma < 0) break;
                fs = comma + 1;
                field++;
            }
            if (badMode) return false;
            double mph = Double.NaN;
            if (!Double.isNaN(kmh) && kmh >= 0.0 && kmh < 600.0) {
                mph = kmh * MPH_PER_KMH;
            } else if (!Double.isNaN(knots) && knots >= 0.0 && knots < 400.0) {
                mph = knots * MPH_PER_KNOT;
            }
            if (Double.isNaN(mph)) return false;
            resetSample(out, "VTG", true);
            out.fixValid = true;
            out.hasSpeed = true;
            out.speedMph = mph;
            return true;
        }

        if (isGga) {
            resetSample(out, "GGA", true);
            boolean hasAltField = false;
            int altFs = 0;
            int altFe = 0;
            boolean unitOk = true;
            int field = 0;
            int fs = start;
            while (fs <= bodyEnd) {
                int comma = indexOfByte(buf, fs, bodyEnd, (byte) ',');
                int fe = (comma >= 0) ? comma : bodyEnd;
                if (field == 1) {
                    out.utcKey = parseAsciiUtcKey(buf, fs, fe - fs);
                    out.utcMsOfDay = parseAsciiUtcMsOfDay(buf, fs, fe - fs);
                } else if (field == 6) {
                    int qual = parseAsciiInt(buf, fs, fe - fs, 0);
                    out.fixValid = (qual > 0);
                } else if (field == 7) {
                    int sats = parseAsciiInt(buf, fs, fe - fs, -1);
                    if (sats >= 0) out.satellites = sats;
                } else if (field == 8 && out.fixValid) {
                    out.hdopTenths = parseAsciiTenths(buf, fs, fe - fs);
                } else if (field == 9) {
                    hasAltField = true;
                    altFs = fs;
                    altFe = fe;
                } else if (field == 10) {
                    int ts = trimStart(buf, fs, fe);
                    int te = trimEnd(buf, ts, fe);
                    unitOk = (te == ts) || (te - ts == 1 && toUpperAscii(buf[ts] & 0xFF) == 'M');
                    break;
                }
                if (comma < 0) break;
                fs = comma + 1;
                field++;
            }
            if (!out.fixValid && out.satellites < 0) out.satellites = 0;
            if (out.fixValid && hasAltField && unitOk) {
                double alt = parseAsciiDouble(buf, altFs, altFe - altFs);
                if (!Double.isNaN(alt) && alt >= -500.0 && alt <= 9000.0) {
                    out.hasAltitude = true;
                    out.altitudeM = alt;
                }
            }
            return true;
        }

        // $xxGSV (on-demand only): fields 7, 11, 15, 19 hold C/N0 SNR dB-Hz (immune to NMEA 4.10 signalId)
        resetSample(out, "GSV", false);
        out.talkerId = (toUpperAscii(buf[start + 1] & 0xFF) << 8) | toUpperAscii(buf[start + 2] & 0xFF);
        int field = 0;
        int fs = start;
        while (fs <= bodyEnd) {
            int comma = indexOfByte(buf, fs, bodyEnd, (byte) ',');
            int fe = (comma >= 0) ? comma : bodyEnd;
            if (field == 2) {
                out.gsvMsgNum = parseAsciiInt(buf, fs, fe - fs, 0);
            } else if (field == 7) {
                out.gsvSnr0 = parseAsciiInt(buf, fs, fe - fs, -1);
            } else if (field == 11) {
                out.gsvSnr1 = parseAsciiInt(buf, fs, fe - fs, -1);
            } else if (field == 15) {
                out.gsvSnr2 = parseAsciiInt(buf, fs, fe - fs, -1);
            } else if (field == 19) {
                out.gsvSnr3 = parseAsciiInt(buf, fs, fe - fs, -1);
                break;
            }
            if (comma < 0) break;
            fs = comma + 1;
            field++;
        }
        return true;
    }

    private static int parseAsciiTenths(byte[] buf, int off, int len) {
        double v = parseAsciiDouble(buf, off, len);
        if (Double.isNaN(v) || v <= 0.0 || v > 99.9) return -1;
        int t = (int) Math.round(v * 10.0);
        return (t > 0 && t <= 999) ? t : -1;
    }

    private static void resetSample(NmeaSample out, String type, boolean isFixLine) {
        out.sentenceType = type;
        out.isFixLine = isFixLine;
        out.fixValid = false;
        out.hasSpeed = false;
        out.speedMph = Double.NaN;
        out.satellites = -1;
        out.hasAltitude = false;
        out.altitudeM = Double.NaN;
        out.utcKey = -1;
        out.utcMsOfDay = -1;
        out.talkerId = 0;
        out.gsvMsgNum = 0;
        out.gsvSnr0 = -1;
        out.gsvSnr1 = -1;
        out.gsvSnr2 = -1;
        out.gsvSnr3 = -1;
        out.hdopTenths = -1;
    }

    private static int indexOfByte(byte[] buf, int from, int end, byte target) {
        for (int i = from; i < end; i++) {
            if (buf[i] == target) return i;
        }
        return -1;
    }

    private static int trimStart(byte[] buf, int from, int end) {
        while (from < end && (buf[from] & 0xFF) <= 0x20) from++;
        return from;
    }

    private static int trimEnd(byte[] buf, int from, int end) {
        while (end > from && (buf[end - 1] & 0xFF) <= 0x20) end--;
        return end;
    }

    private static int toUpperAscii(int b) {
        if (b >= 'a' && b <= 'z') return b - 32;
        return b;
    }

    private static int hexDigit(int b) {
        if (b >= '0' && b <= '9') return b - '0';
        if (b >= 'A' && b <= 'F') return 10 + (b - 'A');
        if (b >= 'a' && b <= 'f') return 10 + (b - 'a');
        return -1;
    }

    private static int parseAsciiInt(byte[] buf, int off, int len, int def) {
        int s = trimStart(buf, off, off + len);
        int e = trimEnd(buf, s, off + len);
        if (s >= e) return def;
        boolean neg = false;
        int i = s;
        int first = buf[i] & 0xFF;
        if (first == '-') { neg = true; i++; }
        else if (first == '+') { i++; }
        if (i >= e) return def;
        long val = 0L;
        for (; i < e; i++) {
            int d = (buf[i] & 0xFF) - '0';
            if (d < 0 || d > 9) return def;
            val = val * 10L + d;
            if (val > 2147483647L) return def;
        }
        return neg ? (int) -val : (int) val;
    }

    private static double parseAsciiDouble(byte[] buf, int off, int len) {
        int s = trimStart(buf, off, off + len);
        int e = trimEnd(buf, s, off + len);
        if (s >= e) return Double.NaN;
        boolean neg = false;
        int i = s;
        int first = buf[i] & 0xFF;
        if (first == '-') { neg = true; i++; }
        else if (first == '+') { i++; }
        if (i >= e) return Double.NaN;
        double whole = 0.0;
        double frac = 0.0;
        double scale = 1.0;
        boolean seenDot = false;
        int digits = 0;
        for (; i < e; i++) {
            int b = buf[i] & 0xFF;
            if (b == '.' && !seenDot) {
                seenDot = true;
                continue;
            }
            int d = b - '0';
            if (d < 0 || d > 9) return Double.NaN;
            digits++;
            if (!seenDot) {
                whole = whole * 10.0 + d;
            } else {
                scale *= 0.1;
                frac += d * scale;
            }
        }
        if (digits == 0) return Double.NaN;
        double out = whole + frac;
        return neg ? -out : out;
    }

    private static int parseAsciiUtcKey(byte[] buf, int off, int len) {
        int s = trimStart(buf, off, off + len);
        int e = trimEnd(buf, s, off + len);
        if (e - s < 6) return -1;
        int hhmmss = 0;
        for (int i = 0; i < 6; i++) {
            int d = (buf[s + i] & 0xFF) - '0';
            if (d < 0 || d > 9) return -1;
            hhmmss = hhmmss * 10 + d;
        }
        int hh = hhmmss / 10000;
        int mm = (hhmmss / 100) % 100;
        int ss = hhmmss % 100;
        if (hh > 23 || mm > 59 || ss > 59) return -1;
        int ms = 0;
        int p = s + 6;
        if (p < e) {
            if ((buf[p] & 0xFF) != '.') return -1;
            p++;
            int mul = 100;
            while (p < e) {
                int d = (buf[p] & 0xFF) - '0';
                if (d < 0 || d > 9) return -1;
                if (mul > 0) {
                    ms += d * mul;
                    mul /= 10;
                }
                p++;
            }
        }
        return hhmmss * 1000 + ms;
    }

    private static int parseAsciiUtcMsOfDay(byte[] buf, int off, int len) {
        int s = trimStart(buf, off, off + len);
        int e = trimEnd(buf, s, off + len);
        if (e - s < 6) return -1;
        int hhmmss = 0;
        for (int i = 0; i < 6; i++) {
            int d = (buf[s + i] & 0xFF) - '0';
            if (d < 0 || d > 9) return -1;
            hhmmss = hhmmss * 10 + d;
        }
        int hh = hhmmss / 10000;
        int mm = (hhmmss / 100) % 100;
        int ss = hhmmss % 100;
        if (hh > 23 || mm > 59 || ss > 59) return -1;
        int ms = 0;
        int p = s + 6;
        if (p < e) {
            if ((buf[p] & 0xFF) != '.') return -1;
            p++;
            int mul = 100;
            while (p < e) {
                int d = (buf[p] & 0xFF) - '0';
                if (d < 0 || d > 9) return -1;
                if (mul > 0) {
                    ms += d * mul;
                    mul /= 10;
                }
                p++;
            }
        }
        return ((hh * 3600) + (mm * 60) + ss) * 1000 + ms;
    }

    /**
     * Parses a single NMEA-0183 sentence ($GPRMC/$GNRMC, $GPVTG/$GNVTG, $GPGGA/$GNGGA)
     * validating optional *XX XOR checksum. Returns null if malformed or checksum fails.
     * Kept intact as golden reference for Wi-Fi path and parity tests.
     */
    public static NmeaSample parseNmeaLine(String raw) {
        return parseNmeaLine(raw, false);
    }

    public static NmeaSample parseNmeaLine(String raw, boolean parseGsv) {
        if (raw == null) return null;
        String s = raw.trim();
        int dollar = s.indexOf('$');
        if (dollar < 0) return null;
        if (dollar > 0) s = s.substring(dollar);
        if (s.length() < 6) return null;

        int c0 = s.indexOf(',');
        int tagEnd = (c0 >= 0) ? c0 : s.length();
        int starInTag = s.indexOf('*');
        if (starInTag >= 0 && starInTag < tagEnd) tagEnd = starInTag;
        if (tagEnd < 6) return null;
        int t0 = toUpperAscii(s.charAt(tagEnd - 3) & 0xFF);
        int t1 = toUpperAscii(s.charAt(tagEnd - 2) & 0xFF);
        int t2 = toUpperAscii(s.charAt(tagEnd - 1) & 0xFF);
        boolean isRmc = (t0 == 'R' && t1 == 'M' && t2 == 'C');
        boolean isVtg = (t0 == 'V' && t1 == 'T' && t2 == 'G');
        boolean isGga = (t0 == 'G' && t1 == 'G' && t2 == 'A');
        boolean isGsv = parseGsv && (t0 == 'G' && t1 == 'S' && t2 == 'V');
        if (!isRmc && !isVtg && !isGga && !isGsv) return null;

        int star = s.indexOf('*');
        if (star >= 0) {
            if (star + 3 > s.length()) return null;
            int expected = parseHexByte(s.substring(star + 1, star + 3));
            if (expected < 0) return null;
            int sum = 0;
            for (int i = 1; i < star; i++) {
                sum ^= (s.charAt(i) & 0xFF);
            }
            if ((sum & 0xFF) != expected) return null;
            s = s.substring(0, star);
        }
        if (s.length() < 6) return null;

        String[] f = splitComma(s);
        if (f.length == 0 || f[0].length() < 6) return null;
        if (isRmc) {
            NmeaSample out = new NmeaSample();
            out.sentenceType = "RMC";
            out.isFixLine = true;
            if (f.length > 1) {
                try {
                    byte[] tb = f[1].getBytes("ISO-8859-1");
                    out.utcKey = parseAsciiUtcKey(tb, 0, tb.length);
                    out.utcMsOfDay = parseAsciiUtcMsOfDay(tb, 0, tb.length);
                } catch (Throwable ignored) {}
            }
            out.fixValid = (f.length > 2 && "A".equalsIgnoreCase(f[2].trim()));
            if (out.fixValid && f.length > 7) {
                double knots = parseNmeaDouble(f[7]);
                if (!Double.isNaN(knots) && knots >= 0.0 && knots < 400.0) {
                    out.hasSpeed = true;
                    out.speedMph = knots * MPH_PER_KNOT;
                }
            }
            return out;
        }
        if (isVtg) {
            // FAA mode field 9 (if present): 'N' means Data Not Valid
            if (f.length > 9 && "N".equalsIgnoreCase(f[9].trim())) {
                return null;
            }
            double mph = Double.NaN;
            if (f.length > 7) {
                double kmh = parseNmeaDouble(f[7]);
                if (!Double.isNaN(kmh) && kmh >= 0.0 && kmh < 600.0) {
                    mph = kmh * MPH_PER_KMH;
                }
            }
            if (Double.isNaN(mph) && f.length > 5) {
                double knots = parseNmeaDouble(f[5]);
                if (!Double.isNaN(knots) && knots >= 0.0 && knots < 400.0) {
                    mph = knots * MPH_PER_KNOT;
                }
            }
            if (Double.isNaN(mph)) return null;
            NmeaSample out = new NmeaSample();
            out.sentenceType = "VTG";
            out.isFixLine = true;
            out.fixValid = true;
            out.hasSpeed = true;
            out.speedMph = mph;
            return out;
        }
        if (isGga) {
            NmeaSample out = new NmeaSample();
            out.sentenceType = "GGA";
            out.isFixLine = true;
            if (f.length > 1) {
                try {
                    byte[] tb = f[1].getBytes("ISO-8859-1");
                    out.utcKey = parseAsciiUtcKey(tb, 0, tb.length);
                    out.utcMsOfDay = parseAsciiUtcMsOfDay(tb, 0, tb.length);
                } catch (Throwable ignored) {}
            }
            int qual = (f.length > 6) ? parseNmeaInt(f[6], 0) : 0;
            out.fixValid = qual > 0;
            if (f.length > 7) {
                int sats = parseNmeaInt(f[7], -1);
                if (sats >= 0) out.satellites = sats;
            }
            if (!out.fixValid && out.satellites < 0) out.satellites = 0;
            if (out.fixValid && f.length > 8) {
                double hd = parseNmeaDouble(f[8]);
                if (!Double.isNaN(hd) && hd > 0.0 && hd <= 99.9) {
                    int t = (int) Math.round(hd * 10.0);
                    if (t > 0 && t <= 999) out.hdopTenths = t;
                }
            }
            if (out.fixValid && f.length > 9) {
                boolean unitOk = (f.length <= 10 || f[10].trim().length() == 0 || "M".equalsIgnoreCase(f[10].trim()));
                if (unitOk) {
                    double alt = parseNmeaDouble(f[9]);
                    if (!Double.isNaN(alt) && alt >= -500.0 && alt <= 9000.0) {
                        out.hasAltitude = true;
                        out.altitudeM = alt;
                    }
                }
            }
            return out;
        }
        NmeaSample out = new NmeaSample();
        out.sentenceType = "GSV";
        out.isFixLine = false;
        out.talkerId = (toUpperAscii(f[0].charAt(1) & 0xFF) << 8) | toUpperAscii(f[0].charAt(2) & 0xFF);
        if (f.length > 2) out.gsvMsgNum = parseNmeaInt(f[2], 0);
        if (f.length > 7) out.gsvSnr0 = parseNmeaInt(f[7], -1);
        if (f.length > 11) out.gsvSnr1 = parseNmeaInt(f[11], -1);
        if (f.length > 15) out.gsvSnr2 = parseNmeaInt(f[15], -1);
        if (f.length > 19) out.gsvSnr3 = parseNmeaInt(f[19], -1);
        return out;
    }

    private static String[] splitComma(String s) {
        int count = 1;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == ',') count++;
        }
        String[] parts = new String[count];
        int p = 0;
        int start = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == ',') {
                parts[p++] = s.substring(start, i);
                start = i + 1;
            }
        }
        parts[p] = s.substring(start);
        return parts;
    }

    private static int parseHexByte(String hex) {
        if (hex == null || hex.length() != 2) return -1;
        int hi = Character.digit(hex.charAt(0), 16);
        int lo = Character.digit(hex.charAt(1), 16);
        return (hi < 0 || lo < 0) ? -1 : ((hi << 4) | lo);
    }

    private static double parseNmeaDouble(String s) {
        if (s == null) return Double.NaN;
        String t = s.trim();
        if (t.length() == 0) return Double.NaN;
        try {
            return Double.parseDouble(t);
        } catch (Throwable ignored) {
            return Double.NaN;
        }
    }

    private static int parseNmeaInt(String s, int def) {
        if (s == null) return def;
        String t = s.trim();
        if (t.length() == 0) return def;
        try {
            return Integer.parseInt(t);
        } catch (Throwable ignored) {
            return def;
        }
    }
}
