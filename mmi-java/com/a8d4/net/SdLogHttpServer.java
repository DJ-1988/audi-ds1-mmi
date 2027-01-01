package com.a8d4.net;

import com.a8d4.ds1.Ds1Config;
import com.a8d4.ds1.Ds1DiagLog;
import com.a8d4.ds1.Ds1Logger;
import com.a8d4.ds1.Ds1State;
import com.a8d4.mmi.Ds1HwgRenderer;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Enumeration;
import java.util.Hashtable;
import java.util.Properties;
import java.util.Vector;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Lightweight zero-dependency HTTP server for MMI 3G+ AP hotspot (http://192.168.1.1:8080/logs).
 * Streams CSV logs from SD1 without loading entire files into Java heap.
 * Started when DS1 Wi-Fi client is released so MMI AP (uap0) and DS1 (192.168.4.1) never conflict.
 * Java 1.4 / IBM J9 2.3 compatible.
 */
public final class SdLogHttpServer {
    public static final int DEFAULT_PORT = 8080;
    public static final String OTA_JAR_PATH = "/mnt/mediadisk/ds1gauges/ds1-gauges.jar";
    public static final String OTA_STATE_DIR = "/mnt/efs-persist/ds1gauges";
    public static final int OTA_DEFAULT_MIN_BYTES = 50 * 1024;
    public static final int OTA_MAX_BYTES = 5 * 1024 * 1024;
    private static final String[] OTA_REQUIRED_ENTRIES = new String[] {
        "de/audi/tghu/dsitrace/TraceConfigurator.class",
        "com/a8d4/mmi/Ds1RuntimeHook.class",
        "com/a8d4/mmi/Ds1HwgApp.class",
        "com/a8d4/mmi/Ds1HwgRenderer.class",
        "com/a8d4/net/SdLogHttpServer.class"
    };

    private static final String WEB_HEAD_ICONS =
            "<link rel=\"manifest\" href=\"/manifest.webmanifest?v=2\">"
            + "<link rel=\"icon\" type=\"image/x-icon\" href=\"/favicon.ico?v=2\">"
            + "<link rel=\"shortcut icon\" type=\"image/x-icon\" href=\"/favicon.ico?v=2\">"
            + "<link rel=\"icon\" type=\"image/png\" sizes=\"48x48\" href=\"/icon-48.png?v=2\">"
            + "<link rel=\"icon\" type=\"image/png\" sizes=\"192x192\" href=\"/icon-192.png?v=2\">"
            + "<link rel=\"icon\" type=\"image/png\" sizes=\"512x512\" href=\"/icon-512.png?v=2\">"
            + "<link rel=\"apple-touch-icon\" href=\"/apple-touch-icon.png?v=2\">"
            + "<link rel=\"apple-touch-icon\" sizes=\"180x180\" href=\"/icon-180.png?v=2\">"
            + "<link rel=\"apple-touch-icon\" sizes=\"192x192\" href=\"/icon-192.png?v=2\">"
            + "<meta name=\"theme-color\" content=\"#0a0c10\">"
            + "<meta name=\"mobile-web-app-capable\" content=\"yes\">"
            + "<meta name=\"application-name\" content=\"DS1 MMI\">"
            + "<meta name=\"apple-mobile-web-app-title\" content=\"DS1 MMI\">";

    // Separate "any" and "maskable" entries (Android Firefox WebAppManifestParser can skip combined "any maskable")
    private static final String WEB_MANIFEST_JSON =
            "{\"name\":\"A8 D4 DS1 MMI\",\"short_name\":\"DS1 MMI\",\"start_url\":\"/MMI\","
            + "\"scope\":\"/\",\"display\":\"standalone\",\"background_color\":\"#0a0c10\","
            + "\"theme_color\":\"#0a0c10\",\"icons\":["
            + "{\"src\":\"/icon-192.png?v=2\",\"sizes\":\"192x192\",\"type\":\"image/png\",\"purpose\":\"any\"},"
            + "{\"src\":\"/icon-192.png?v=2\",\"sizes\":\"192x192\",\"type\":\"image/png\",\"purpose\":\"maskable\"},"
            + "{\"src\":\"/icon-512.png?v=2\",\"sizes\":\"512x512\",\"type\":\"image/png\",\"purpose\":\"any\"},"
            + "{\"src\":\"/icon-512.png?v=2\",\"sizes\":\"512x512\",\"type\":\"image/png\",\"purpose\":\"maskable\"}"
            + "]}";

    private static volatile byte[] cachedIcon48 = null;
    private static volatile byte[] cachedIcon180 = null;
    private static volatile byte[] cachedIcon192 = null;
    private static volatile byte[] cachedIcon512 = null;
    private static volatile byte[] cachedFaviconIco = null;
    private static final int CSV_DUR_CACHE_MAX = 128;
    private static final Hashtable csvDurCache = new Hashtable();
    private static final long RECENT_HTTP_CLIENT_TTL_MS = 30L * 60L * 1000L;
    private static volatile String recentClientIp = "";
    private static volatile long recentClientAtMs = 0L;

    public static void clearCsvDurationCacheForTest() {
        synchronized (csvDurCache) {
            csvDurCache.clear();
        }
    }

    public static boolean isRecentHttpClientIp(String ip, long nowMs) {
        if (ip == null || ip.length() == 0) return false;
        String recent = recentClientIp;
        long at = recentClientAtMs;
        if (recent == null || recent.length() == 0 || at <= 0L) return false;
        if ((nowMs - at) > RECENT_HTTP_CLIENT_TTL_MS) return false;
        return recent.equals(ip);
    }

    public static void resetRecentHttpClientForTest() {
        recentClientIp = "";
        recentClientAtMs = 0L;
    }

    private final Ds1Config config;
    private final String bindHost;
    private final int port;
    private volatile boolean running = false;
    private volatile int boundPort = -1;
    private ServerSocket serverSocket;
    private Thread acceptThread;
    private volatile String overrideLogDir = null;
    private volatile File otaTargetJarOverride = null;
    private volatile File otaStateDirOverride = null;
    private volatile int otaMinBytesOverride = OTA_DEFAULT_MIN_BYTES;
    private final Object otaLock = new Object();
    private final Object ipScanLock = new Object();
    private volatile int acceptRebindCount = 0;
    private volatile int acceptErrLogCount = 0;
    private volatile String lastBindError = "";
    private volatile int requestCount = 0;
    private volatile boolean apRebound = false;
    private volatile int pfCheckAttempts = 0;
    private long lastPfCheckMs = 0L;
    private volatile boolean pfPortConfirmedOpen = false;
    private volatile long lastIpScanMs = 0L;
    private long lastApCheckMs = 0L;
    private volatile String[] cachedIps = new String[0];
    private volatile Ds1State ds1State = null;
    private volatile Ds1Logger loggerRef = null;
    private volatile Ds1DiagLog diagLogRef = null;
    private final Object tuneUploadLock = new Object();
    private boolean tuneUploadBusy = false;

    public void setDs1State(Ds1State ds1) {
        this.ds1State = ds1;
    }

    public void setLogger(Ds1Logger logger) {
        this.loggerRef = logger;
    }

    public void setDiagLog(Ds1DiagLog diagLog) {
        this.diagLogRef = diagLog;
    }

    public SdLogHttpServer(Ds1Config config) {
        this(config, null, DEFAULT_PORT);
    }

    public SdLogHttpServer(Ds1Config config, String bindHost, int port) {
        this.config = config;
        this.bindHost = bindHost;
        this.port = port;
    }

    public void setOverrideLogDir(String dir) { this.overrideLogDir = dir; }
    public void setOtaTargetJarOverride(File jarFile) { this.otaTargetJarOverride = jarFile; }
    public void setOtaStateDirOverride(File stateDir) { this.otaStateDirOverride = stateDir; }
    public void setOtaMinBytesOverride(int minBytes) { this.otaMinBytesOverride = minBytes > 0 ? minBytes : 1; }
    public boolean isRunning() { return running; }

    public int getBoundPort() {
        return boundPort;
    }

    private static boolean isWifiIpv4(String ip) {
        return ip != null && (ip.startsWith("192.168.") || ip.startsWith("172."));
    }

    private static boolean containsIp(String[] ips, String target) {
        if (ips == null || target == null) return false;
        for (int i = 0; i < ips.length; i++) {
            if (target.equals(ips[i])) return true;
        }
        return false;
    }

    private static boolean hasWifiIp(String[] ips) {
        if (ips == null) return false;
        for (int i = 0; i < ips.length; i++) {
            if (isWifiIpv4(ips[i])) return true;
        }
        return false;
    }

    public static boolean shouldUpdateCachedIps(String[] current, String[] candidate) {
        return candidate != null && candidate.length > 0 && (!hasWifiIp(current) || hasWifiIp(candidate));
    }

    public String getLastBindError() { return lastBindError; }
    public int getRequestCount() { return requestCount; }
    public int getAcceptRebindCount() { return acceptRebindCount; }
    public int getAcceptErrLogCount() { return acceptErrLogCount; }

    /** Strictly non-blocking read of cached local IPs (never forks shells on UI/render thread). */
    public String[] getLocalIpsCached() {
        return cachedIps;
    }

    public void refreshLocalIpsBackground(boolean force) {
        if (!force && isApMaintSettled() && containsIp(cachedIps, "192.168.1.1")) {
            return;
        }
        synchronized (ipScanLock) {
            if (!force && isApMaintSettled() && containsIp(cachedIps, "192.168.1.1")) {
                return;
            }
            long now = System.currentTimeMillis();
            if (!force && lastIpScanMs > 0L && (now - lastIpScanMs) < 15000L) {
                return;
            }
            lastIpScanMs = now;
            try {
                String[] found = Ds1State.discoverLocalIpv4Addresses();
                if (shouldUpdateCachedIps(cachedIps, found)) {
                    cachedIps = found;
                }
            } catch (Throwable ignored) {}
        }
    }

    private String getPrimaryBaseUrl() {
        String[] ips = getLocalIpsCached();
        String pick = null;
        for (int i = 0; ips != null && i < ips.length; i++) {
            String ip = ips[i];
            if (ip == null) continue;
            if ("192.168.1.1".equals(ip)) { pick = ip; break; }
            if (pick == null && isWifiIpv4(ip)) pick = ip;
        }
        if (pick == null || pick.length() == 0) pick = "192.168.1.1";
        int p = getBoundPort();
        if (p <= 0) p = port;
        return "http://" + pick + ":" + p;
    }

    public String getPrimaryPortalUrl() {
        return getPrimaryBaseUrl() + "/MMI";
    }

    public String getPrimaryLogsUrl() {
        return getPrimaryBaseUrl() + "/logs";
    }

    public String getStatusSummary() {
        if (!running) {
            return "HTTP OFF" + (lastBindError.length() > 0 ? (" (" + lastBindError + ")") : "");
        }
        String[] ips = getLocalIpsCached();
        StringBuffer sb = new StringBuffer();
        sb.append("HTTP :").append(getBoundPort());
        sb.append(" rx=").append(requestCount);
        if (ips != null && ips.length > 0) {
            sb.append(" [");
            for (int i = 0; i < ips.length && i < 3; i++) {
                if (i > 0) sb.append(',');
                sb.append(ips[i]);
            }
            sb.append(']');
        }
        return sb.toString();
    }

    private ServerSocket createBoundServerSocket() throws IOException {
        if (bindHost != null && bindHost.length() > 0) {
            return new ServerSocket(port, 8, InetAddress.getByName(bindHost));
        }
        return new ServerSocket(port, 8);
    }

    public synchronized boolean start() {
        if (running) return true;
        try {
            serverSocket = createBoundServerSocket();
            boundPort = serverSocket.getLocalPort();
            lastBindError = "";
            running = true;
            final ServerSocket bound = serverSocket;
            acceptThread = new Thread(new Runnable() {
                public void run() { acceptLoop(bound); }
            }, "a8d4-sd-http");
            int prio = Thread.NORM_PRIORITY - 1;
            if (prio < Thread.MIN_PRIORITY) prio = Thread.MIN_PRIORITY;
            acceptThread.setPriority(prio);
            acceptThread.setDaemon(true);
            acceptThread.start();
            try { Ds1HwgRenderer.diag("HTTP_START " + getStatusSummary()); } catch (Throwable ignoredDiag) {}
            return true;
        } catch (Throwable t) {
            lastBindError = t.getClass().getName() + ":" + t.getMessage();
            stop();
            return false;
        }
    }

    public synchronized void stop() {
        running = false;
        boundPort = -1;
        if (serverSocket != null) {
            try { serverSocket.close(); } catch (Throwable ignored) {}
            serverSocket = null;
        }
    }

    public boolean isApAndPfConfirmed() {
        return apRebound && pfPortConfirmedOpen;
    }

    public boolean isApMaintSettled() {
        return apRebound && (pfPortConfirmedOpen || pfCheckAttempts >= 4);
    }

    /** Re-binds after uap0 (192.168.1.1) comes online, opens TCP :port in pf safely, and logs diagnostics. */
    public void ensureApBoundAndDiagnose() {
        if (!new File("/bin/ksh").isFile()) return;
        if (apRebound && (pfPortConfirmedOpen || pfCheckAttempts >= 4)) return;
        long now = System.currentTimeMillis();
        if (lastApCheckMs > 0L && (now - lastApCheckMs) < 15000L) return;
        lastApCheckMs = now;

        String[] ips = Ds1State.discoverLocalIpv4Addresses();
        synchronized (ipScanLock) {
            lastIpScanMs = now;
            if (shouldUpdateCachedIps(cachedIps, ips)) {
                cachedIps = ips;
            }
        }
        boolean hasAp = containsIp(ips, "192.168.1.1");
        if (!hasAp) return;

        boolean firstAp = !apRebound;
        apRebound = true;
        if (firstAp && requestCount == 0) {
            stop();
            start();
        }

        if (!pfPortConfirmedOpen && pfCheckAttempts < 4 && (firstAp || (now - lastPfCheckMs) >= 30000L)) {
            pfCheckAttempts++;
            lastPfCheckMs = now;
            pfPortConfirmedOpen = ensurePfAllowsUapHttpPort(port);
        }
    }

    private static boolean ensurePfAllowsUapHttpPort(int targetPort) {
        return ensureQnxPfPortOpen(targetPort, "tcp");
    }

    /**
     * Safely inserts `pass in quick on uap0 proto <proto> from any to (uap0) port <port> keep state`
     * right before the first `block ... uap0` filter rule without touching outbound DS1 rules.
     * Strictly dry-run gated (`pfctl -n`) before applying. Never flushes (`-F`) or disables (`-d`).
     */
    public static synchronized boolean ensureQnxPfPortOpen(int targetPort, String proto) {
        if (targetPort <= 0 || !new File("/bin/ksh").isFile()) return false;
        String safeProto = "udp".equalsIgnoreCase(proto) ? "udp" : "tcp";
        String[] srOut = runShellRaw("pfctl -sr", 32768);
        String rules = srOut[1];
        if (rules == null || rules.length() == 0) {
            diagSafe("PF_OPEN skip empty pfctl -sr rc=" + srOut[0]);
            return false;
        }
        if (rules.length() > 32768) {
            diagSafe("PF_OPEN skip truncated pfctl -sr len=" + rules.length());
            return false;
        }
        if (rules.indexOf("uap0") < 0 || rules.indexOf("pass out") < 0) {
            diagSafe("PF_OPEN skip missing uap0/pass out");
            return false;
        }
        String portStr = String.valueOf(targetPort);
        String[] existingLines = splitLines(rules);
        for (int i = 0; i < existingLines.length; i++) {
            String ln = existingLines[i];
            String trimmed = ln.trim();
            if (!trimmed.startsWith("pass in")) continue;
            if (trimmed.indexOf("proto " + safeProto) >= 0 && (trimmed.indexOf("port " + portStr) >= 0
                    || trimmed.indexOf("port = " + portStr) >= 0
                    || ("tcp".equals(safeProto) && targetPort == 8080 && trimmed.indexOf("http-alt") >= 0))) {
                return true;
            }
        }

        String[] lines = existingLines;
        int insertAt = -1;
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            if (t.startsWith("block ") && t.indexOf("uap0") >= 0) {
                insertAt = i;
                break;
            }
        }
        if (insertAt < 0) {
            diagSafe("PF_OPEN skip no uap0 block line");
            return false;
        }

        String dstSpec = "udp".equals(safeProto) ? "any" : "(uap0)";
        String passLine = "pass in quick on uap0 proto " + safeProto + " from any to " + dstSpec + " port " + targetPort + " keep state";
        StringBuffer fullConf = new StringBuffer();
        StringBuffer filterOnlyConf = new StringBuffer();
        StringBuffer scrubConf = new StringBuffer();
        for (int i = 0; i < lines.length; i++) {
            if (i == insertAt) {
                fullConf.append(passLine).append('\n');
                filterOnlyConf.append(passLine).append('\n');
            }
            String ln = lines[i].trim();
            if (ln.length() == 0) continue;
            fullConf.append(ln).append('\n');
            if (ln.startsWith("scrub ")) {
                scrubConf.append(ln).append('\n');
            } else {
                filterOnlyConf.append(ln).append('\n');
            }
        }

        // Try 1: pfctl -R with full pfctl -sr output
        if (tryValidateAndApplyPf("/tmp/ds1_pf_r.conf", fullConf.toString(), true)) {
            diagSafe("PF_OPEN ok method=-R_full port=" + targetPort);
            return true;
        }
        // Try 2: pfctl -R with filter rules only (no scrub lines)
        if (tryValidateAndApplyPf("/tmp/ds1_pf_f.conf", filterOnlyConf.toString(), true)) {
            diagSafe("PF_OPEN ok method=-R_filter port=" + targetPort);
            return true;
        }
        // Try 3: full pfctl -f preserving scrub + pfctl -sn NAT/RDR + filter rules (pass out preserved)
        String[] snOut = runShellRaw("pfctl -sn", 16384);
        String natRaw = snOut[1];
        if (natRaw != null && natRaw.length() > 16384) {
            diagSafe("PF_OPEN skip truncated pfctl -sn len=" + natRaw.length());
            return false;
        }
        String natRules = (natRaw != null) ? natRaw.trim() : "";
        StringBuffer allConf = new StringBuffer();
        allConf.append(scrubConf.toString());
        if (natRules.length() > 0) allConf.append(natRules).append('\n');
        allConf.append(filterOnlyConf.toString());
        String allStr = allConf.toString();
        if (allStr.indexOf("pass out") >= 0 && tryValidateAndApplyPf("/tmp/ds1_pf_all.conf", allStr, false)) {
            diagSafe("PF_OPEN ok method=-f_all port=" + targetPort);
            return true;
        }

        diagSafe("PF_OPEN all dry-runs failed for port=" + targetPort);
        return false;
    }

    private static boolean tryValidateAndApplyPf(String filePath, String content, boolean useRFlag) {
        if (content == null || content.indexOf("pass out") < 0) return false;
        if (!writeAsciiFile(filePath, content)) return false;
        String rOpt = useRFlag ? "-R " : "";
        String[] dry = runShellRaw("pfctl -n " + rOpt + "-f " + filePath + " 2>&1", 512);
        if (!"0".equals(dry[0])) {
            diagSafe("PF_DRY_FAIL " + rOpt + "rc=" + dry[0] + " msg=" + flattenForDiag(dry[1]));
            return false;
        }
        String[] appRes = runShellRaw("pfctl " + rOpt + "-f " + filePath + " 2>&1", 512);
        if (!"0".equals(appRes[0])) {
            diagSafe("PF_APPLY_FAIL " + rOpt + "rc=" + appRes[0] + " msg=" + flattenForDiag(appRes[1]));
            return false;
        }
        return true;
    }

    private static boolean writeAsciiFile(String path, String content) {
        FileOutputStream fos = null;
        try {
            fos = new FileOutputStream(path);
            fos.write(content.getBytes("ISO-8859-1"));
            fos.flush();
            return true;
        } catch (Throwable t) {
            diagSafe("PF_WRITE_ERR " + t.getMessage());
            return false;
        } finally {
            if (fos != null) try { fos.close(); } catch (Throwable ignored) {}
        }
    }

    private static String[] splitLines(String s) {
        Vector v = new Vector();
        int start = 0;
        int len = s.length();
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            if (c == '\n' || c == '\r') {
                if (i > start) v.addElement(s.substring(start, i));
                start = i + 1;
            }
        }
        if (start < len) v.addElement(s.substring(start));
        String[] out = new String[v.size()];
        v.copyInto(out);
        return out;
    }

    private static String flattenForDiag(String s) {
        if (s == null) return "";
        StringBuffer sb = new StringBuffer();
        for (int i = 0; i < s.length() && sb.length() < 200; i++) {
            char c = s.charAt(i);
            sb.append((c == '\n' || c == '\r') ? '|' : c);
        }
        return sb.toString().trim();
    }

    private static void diagSafe(String msg) {
        try { Ds1HwgRenderer.diag(msg); } catch (Throwable ignored) {}
    }

    private static String probeTcpHttp(String host, int p) {
        Socket s = null;
        try {
            s = new Socket(host, p);
            return "OK";
        } catch (Throwable t) {
            return t.getClass().getName() + ":" + t.getMessage();
        } finally {
            if (s != null) try { s.close(); } catch (Throwable ignored) {}
        }
    }

    private static String runQuickShell(String cmd, int maxChars) {
        return flattenForDiagLong(runShellRaw(cmd, maxChars)[1], maxChars);
    }

    private static String flattenForDiagLong(String s, int maxChars) {
        if (s == null) return "";
        StringBuffer sb = new StringBuffer();
        for (int i = 0; i < s.length() && sb.length() < maxChars; i++) {
            char c = s.charAt(i);
            sb.append((c == '\n' || c == '\r') ? '|' : c);
        }
        return sb.toString().trim();
    }

    private static String[] runShellRaw(String cmd, int maxChars) {
        Process p = null;
        InputStream in = null;
        boolean exited = false;
        int rc = -1;
        try {
            p = Runtime.getRuntime().exec(new String[] { "/bin/sh", "-c", cmd });
            in = p.getInputStream();
            StringBuffer sb = new StringBuffer();
            byte[] buf = new byte[512];
            int limit = maxChars + 1;
            long deadline = System.currentTimeMillis() + 2500L;
            while (System.currentTimeMillis() < deadline) {
                while (sb.length() < limit && in.available() > 0) {
                    int want = Math.min(buf.length, Math.min(in.available(), limit - sb.length()));
                    if (want <= 0) break;
                    int r = in.read(buf, 0, want);
                    if (r <= 0) break;
                    for (int i = 0; i < r && sb.length() < limit; i++) {
                        sb.append((char) (buf[i] & 0xFF));
                    }
                }
                if (!exited) {
                    try {
                        rc = p.exitValue();
                        exited = true;
                        break;
                    } catch (IllegalThreadStateException waitEx) {
                        // Still running
                    }
                }
                if (sb.length() >= limit) {
                    break;
                }
                try { Thread.sleep(20L); } catch (InterruptedException ie) { break; }
            }
            if (exited) {
                while (sb.length() < limit) {
                    int want = Math.min(buf.length, limit - sb.length());
                    if (want <= 0) break;
                    int r = in.read(buf, 0, want);
                    if (r <= 0) break;
                    for (int i = 0; i < r && sb.length() < limit; i++) {
                        sb.append((char) (buf[i] & 0xFF));
                    }
                }
            }
            return new String[] { String.valueOf(rc), sb.toString() };
        } catch (Throwable t) {
            return new String[] { "-1", "ERR:" + t.getMessage() };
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

    private final Object handlerLock = new Object();
    private int activeHandlers = 0;

    private void acceptLoop(ServerSocket ss) {
        refreshLocalIpsBackground(true);
        int consecErr = 0;
        boolean outageLogged = false;
        long backoffMs = 2000L;
        while (running && ss != null && ss == serverSocket) {
            try {
                final Socket client = ss.accept();
                consecErr = 0;
                outageLogged = false;
                backoffMs = 2000L;
                boolean spawn = false;
                synchronized (handlerLock) {
                    if (activeHandlers < 8) {
                        activeHandlers++;
                        spawn = true;
                    }
                }
                if (spawn) {
                    Thread t = new Thread(new Runnable() {
                        public void run() {
                            try {
                                client.setSoTimeout(5000);
                                handleClient(client);
                            } catch (java.io.InterruptedIOException ste) {
                                // Benign idle keepalive / browser pre-connect close
                            } catch (Throwable err) {
                                diagSafe("HTTP_ERR " + err.toString());
                            } finally {
                                try { client.close(); } catch (Throwable ignored2) {}
                                synchronized (handlerLock) {
                                    activeHandlers = Math.max(0, activeHandlers - 1);
                                }
                            }
                        }
                    }, "a8d4-http-req");
                    int reqPrio = Thread.NORM_PRIORITY - 2;
                    if (reqPrio < Thread.MIN_PRIORITY) reqPrio = Thread.MIN_PRIORITY;
                    t.setPriority(reqPrio);
                    t.setDaemon(true);
                    try {
                        t.start();
                    } catch (Throwable startErr) {
                        diagSafe("HTTP_START_ERR " + startErr.toString());
                        try { client.close(); } catch (Throwable ignored2) {}
                        synchronized (handlerLock) {
                            activeHandlers = Math.max(0, activeHandlers - 1);
                        }
                    }
                } else {
                    try { client.close(); } catch (Throwable ignored2) {}
                }
            } catch (Throwable t) {
                if (!running || ss != serverSocket) break;
                consecErr++;
                String msg = t.getMessage();
                boolean badSock = (msg != null && msg.toLowerCase().indexOf("bad socket") >= 0);
                if (!outageLogged) {
                    outageLogged = true;
                    acceptErrLogCount++;
                    diagSafe("HTTP_ACCEPT_ERR " + t.toString());
                }
                if (badSock || consecErr >= 3) {
                    synchronized (this) {
                        if (ss == serverSocket) boundPort = -1;
                    }
                    try { ss.close(); } catch (Throwable ignored2) {}
                    long waitEnd = System.currentTimeMillis() + backoffMs;
                    while (running && ss == serverSocket && System.currentTimeMillis() < waitEnd) {
                        try { Thread.sleep(200L); } catch (InterruptedException ie) { break; }
                    }
                    if (!running || ss != serverSocket) break;
                    synchronized (this) {
                        if (!running || ss != serverSocket) break;
                        try {
                            ServerSocket fresh = createBoundServerSocket();
                            serverSocket = fresh;
                            boundPort = fresh.getLocalPort();
                            ss = fresh;
                            acceptRebindCount++;
                            consecErr = 0;
                            outageLogged = false;
                            backoffMs = 2000L;
                            lastBindError = "";
                            diagSafe("HTTP_REBIND_OK :" + fresh.getLocalPort());
                        } catch (Throwable rebindErr) {
                            boundPort = -1;
                            lastBindError = rebindErr.getClass().getName() + ":" + rebindErr.getMessage();
                            backoffMs = Math.min(5000L, backoffMs + 1000L);
                        }
                    }
                } else {
                    try { Thread.sleep(200L); } catch (Throwable ignored3) {}
                }
            }
        }
    }

    private void handleClient(Socket client) throws IOException {
        BufferedInputStream in = new BufferedInputStream(client.getInputStream(), 4096);
        String reqLine = readAsciiLine(in, 2048);
        if (reqLine == null || reqLine.length() == 0) return;
        long reqStartMs = System.currentTimeMillis();
        requestCount++;
        try {
            InetAddress ra = client.getInetAddress();
            if (ra != null) {
                String rip = ra.getHostAddress();
                if (rip != null && rip.length() > 0 && !"127.0.0.1".equals(rip) && !rip.startsWith("0.")) {
                    recentClientIp = rip;
                    recentClientAtMs = reqStartMs;
                }
            }
        } catch (Throwable ignored) {}
        if (!reqLine.startsWith("GET /tunes/state")
                && !reqLine.startsWith("GET /diag")
                && !reqLine.startsWith("GET /favicon.ico")
                && !reqLine.startsWith("GET /icon-")
                && !reqLine.startsWith("GET /apple-touch-icon")
                && !reqLine.startsWith("GET /manifest.webmanifest")) {
            try {
                InetAddress ra = client.getInetAddress();
                Ds1HwgRenderer.diag("HTTP_REQ #" + requestCount + " " + reqLine + " from=" + (ra != null ? ra.getHostAddress() : "?"));
            } catch (Throwable ignored) {}
        }

        long contentLength = -1L;
        String xFileName = null;
        String hdr;
        int n = 0;
        while (n < 32 && (hdr = readAsciiLine(in, 2048)) != null && hdr.length() > 0) {
            n++;
            int col = hdr.indexOf(':');
            if (col > 0) {
                String hk = hdr.substring(0, col).trim().toLowerCase();
                String hv = hdr.substring(col + 1).trim();
                if ("content-length".equals(hk)) {
                    try { contentLength = Long.parseLong(hv); } catch (Throwable ignored) {}
                } else if ("x-file-name".equals(hk)) {
                    xFileName = hv;
                }
            }
        }

        int sp1 = reqLine.indexOf(' ');
        String method = sp1 > 0 ? reqLine.substring(0, sp1) : "GET";
        boolean headOnly = "HEAD".equalsIgnoreCase(method);
        boolean isPost = "POST".equalsIgnoreCase(method);
        int sp2 = sp1 >= 0 ? reqLine.indexOf(' ', sp1 + 1) : -1;
        String fullPath = (sp1 >= 0 && sp2 > sp1) ? reqLine.substring(sp1 + 1, sp2) : "/";
        String path = fullPath;
        String query = "";
        int qm = fullPath.indexOf('?');
        if (qm >= 0) {
            path = fullPath.substring(0, qm);
            query = fullPath.substring(qm + 1);
        }

        OutputStream out = client.getOutputStream();
        if ("/manifest.webmanifest".equals(path) || "/manifest.json".equals(path)) {
            byte[] mf = utf8Bytes(WEB_MANIFEST_JSON);
            writeHeadersCache(out, 200, "OK", "application/manifest+json; charset=utf-8", mf.length, null, "public, max-age=3600");
            if (!headOnly) out.write(mf);
            out.flush();
            return;
        }

        if ("/favicon.ico".equals(path)) {
            byte[] ico = getBundledFaviconIco();
            if (ico != null && ico.length > 0) {
                writeHeadersCache(out, 200, "OK", "image/x-icon", ico.length, null, "public, max-age=86400");
                if (!headOnly) out.write(ico);
                out.flush();
                return;
            }
            writeHeaders(out, 204, "No Content", "text/plain", 0, null);
            out.flush();
            return;
        }

        if ("/icon-48.png".equals(path)) {
            byte[] png = getBundledIcon48();
            if (png != null && png.length > 0) {
                writeHeadersCache(out, 200, "OK", "image/png", png.length, null, "public, max-age=86400");
                if (!headOnly) out.write(png);
                out.flush();
                return;
            }
        }

        if ("/icon-180.png".equals(path) || "/apple-touch-icon.png".equals(path)
                || "/apple-touch-icon-precomposed.png".equals(path)
                || "/apple-touch-icon-180x180.png".equals(path)) {
            byte[] png = getBundledIcon180();
            if (png == null || png.length == 0) png = getBundledIcon192();
            if (png != null && png.length > 0) {
                writeHeadersCache(out, 200, "OK", "image/png", png.length, null, "public, max-age=86400");
                if (!headOnly) out.write(png);
                out.flush();
                return;
            }
        }

        if ("/icon-192.png".equals(path)) {
            byte[] png = getBundledIcon192();
            if (png != null && png.length > 0) {
                writeHeadersCache(out, 200, "OK", "image/png", png.length, null, "public, max-age=86400");
                if (!headOnly) out.write(png);
                out.flush();
                return;
            }
        }

        if ("/icon-512.png".equals(path)) {
            byte[] png = getBundledIcon512();
            if (png != null && png.length > 0) {
                writeHeadersCache(out, 200, "OK", "image/png", png.length, null, "public, max-age=86400");
                if (!headOnly) out.write(png);
                out.flush();
                return;
            }
        }

        if ("/update".equals(path) || "/update/".equals(path)) {
            if (isPost) {
                handleOtaUpdatePost(client, in, out, contentLength, xFileName, query);
            } else {
                byte[] html = utf8Bytes(buildUpdateHtml(resolveOtaTargetJar()));
                writeHeaders(out, 200, "OK", "text/html; charset=utf-8", html.length, null);
                if (!headOnly) out.write(html);
                out.flush();
            }
            return;
        }

        if ("/tunes".equals(path) || "/tunes/".equals(path)) {
            byte[] html = utf8Bytes(buildTunesHtml());
            writeHeaders(out, 200, "OK", "text/html; charset=utf-8", html.length, null);
            if (!headOnly) out.write(html);
            out.flush();
            return;
        }

        if ("/tunes/state".equals(path)) {
            byte[] js = utf8Bytes(buildTunesStateJson());
            writeHeaders(out, 200, "OK", "application/json; charset=utf-8", js.length, null);
            if (!headOnly) out.write(js);
            out.flush();
            return;
        }

        if ("/tunes/upload".equals(path)) {
            if (!isPost) {
                writeTextResponse(out, 405, "Method Not Allowed", "POST required");
            } else {
                handleTuneUploadPost(client, in, out, contentLength, xFileName, query);
            }
            return;
        }

        File[] logDirs = resolveAllReadableLogDirs();

        if (path.startsWith("/tools/delete/dyno/") && path.length() > 19) {
            handleToolDeleteRequest(out, headOnly, isPost, path.substring(19), "dyno_runs", ".dyno");
            return;
        }
        if (path.startsWith("/tools/delete/drag/") && path.length() > 19) {
            handleToolDeleteRequest(out, headOnly, isPost, path.substring(19), "drag_slips", ".drag");
            return;
        }
        if (path.startsWith("/tools/dyno/") && path.length() > 12) {
            handleToolDownloadRequest(out, headOnly, path.substring(12), "dyno_runs", ".dyno");
            return;
        }
        if (path.startsWith("/tools/drag/") && path.length() > 12) {
            handleToolDownloadRequest(out, headOnly, path.substring(12), "drag_slips", ".drag");
            return;
        }

        if ("/logs/delete-all".equals(path)) {
            if (!isPost) {
                byte[] ma = utf8Bytes("Method Not Allowed");
                writeHeaders(out, 405, "Method Not Allowed", "text/plain; charset=utf-8", ma.length, null);
                if (!headOnly) out.write(ma);
                out.flush();
                return;
            }
            Ds1DiagLog dLog = this.diagLogRef;
            String activeDiag = (dLog != null && dLog.isRunning()) ? dLog.getActiveFileName() : null;
            String activeDiagBase = (activeDiag != null) ? Ds1Logger.stripLeadingDot(activeDiag) : null;
            Ds1Logger lRef = this.loggerRef;
            if (lRef != null) {
                lRef.deleteAllSavedCsvFiles();
            }
            if (logDirs != null) {
                for (int d = 0; d < logDirs.length; d++) {
                    String[] list = logDirs[d].list();
                    for (int i = 0; list != null && i < list.length; i++) {
                        String entry = list[i];
                        if (!isAllowedLogFile(entry)) continue;
                        if (activeDiagBase != null && activeDiagBase.equalsIgnoreCase(Ds1Logger.stripLeadingDot(entry))) {
                            continue;
                        }
                        File cand = new File(logDirs[d], entry);
                        if (cand.isFile()) {
                            deleteSdFile(cand);
                        }
                    }
                }
            }
            writeRedirect(out, "/logs");
            return;
        }

        if (path.startsWith("/logs/delete/") && path.length() > 13) {
            if (!isPost) {
                byte[] ma = utf8Bytes("Method Not Allowed");
                writeHeaders(out, 405, "Method Not Allowed", "text/plain; charset=utf-8", ma.length, null);
                if (!headOnly) out.write(ma);
                out.flush();
                return;
            }
            String rawName = decodeSimpleUrlComponent(path.substring(13));
            String safeName = sanitizeFileName(rawName);
            if (safeName != null && isAllowedLogFile(safeName)) {
                String targetBase = Ds1Logger.stripLeadingDot(safeName);
                Ds1DiagLog dLog = this.diagLogRef;
                String activeDiag = (dLog != null && dLog.isRunning()) ? dLog.getActiveFileName() : null;
                if (activeDiag != null && activeDiag.length() > 0
                        && Ds1Logger.stripLeadingDot(activeDiag).equalsIgnoreCase(targetBase)) {
                    writeTextResponse(out, 409, "Conflict", "Cannot delete active Self-Diag log while recording.");
                    return;
                }
                Ds1Logger lRef = this.loggerRef;
                if (lRef != null && targetBase.toLowerCase().endsWith(".csv")) {
                    lRef.deleteSavedCsvFile(safeName);
                }
                if (logDirs != null) {
                    for (int d = 0; d < logDirs.length; d++) {
                        File cand = findFileByExactOrStrippedName(logDirs[d], safeName, targetBase);
                        if (cand != null && cand.isFile()) {
                            deleteSdFile(cand);
                        }
                    }
                }
                writeRedirect(out, "/logs");
                return;
            }
            byte[] nfDel = utf8Bytes("Not Found");
            writeHeaders(out, 404, "Not Found", "text/plain; charset=utf-8", nfDel.length, null);
            out.write(nfDel);
            out.flush();
            return;
        }

        if ("/diag".equals(path)) {
            byte[] txt = utf8Bytes(Ds1HwgRenderer.getDiagText());
            writeHeaders(out, 200, "OK", "text/plain; charset=utf-8", txt.length, null);
            if (!headOnly) out.write(txt);
            out.flush();
            return;
        }

        if ("/".equals(path) || "/MMI".equals(path) || "/MMI/".equals(path)
                || "/mmi".equals(path) || "/mmi/".equals(path)) {
            byte[] html = utf8Bytes(buildMmiPortalHtml());
            writeHeaders(out, 200, "OK", "text/html; charset=utf-8", html.length, null);
            if (!headOnly) out.write(html);
            out.flush();
            return;
        }

        if ("/logs".equals(path) || "/logs/".equals(path)) {
            File[] dynoDirs = resolveAllReadableToolSubDirs("dyno_runs", logDirs);
            File[] dragDirs = resolveAllReadableToolSubDirs("drag_slips", logDirs);
            byte[] html = utf8Bytes(buildIndexHtml(logDirs, dynoDirs, dragDirs));
            writeHeaders(out, 200, "OK", "text/html; charset=utf-8", html.length, null);
            if (!headOnly) out.write(html);
            out.flush();
            long elapsed = System.currentTimeMillis() - reqStartMs;
            if (elapsed > 500L) diagSafe("HTTP_SLOW " + path + " ms=" + elapsed);
            return;
        }

        if (path.startsWith("/logs/") && path.length() > 6 && logDirs != null) {
            String rawName = decodeSimpleUrlComponent(path.substring(6));
            String safeName = sanitizeFileName(rawName);
            if (safeName != null && isAllowedLogFile(safeName)) {
                String targetBase = Ds1Logger.stripLeadingDot(safeName);
                File found = null;
                for (int d = 0; d < logDirs.length; d++) {
                    File cand = findFileByExactOrStrippedName(logDirs[d], safeName, targetBase);
                    if (cand != null && cand.isFile()) { found = cand; break; }
                }
                if (found != null) {
                    long len = found.length();
                    String cleanName = Ds1Logger.stripLeadingDot(found.getName());
                    String mime = cleanName.toLowerCase().endsWith(".txt") ? "text/plain; charset=utf-8" : "text/csv; charset=utf-8";
                    writeHeaders(out, 200, "OK", mime, len, cleanName);
                    if (!headOnly) {
                        FileInputStream fis = null;
                        try {
                            fis = new FileInputStream(found);
                            byte[] buf = new byte[8192];
                            int r;
                            while ((r = fis.read(buf)) > 0) {
                                out.write(buf, 0, r);
                            }
                            out.flush();
                        } finally {
                            if (fis != null) try { fis.close(); } catch (Throwable ignored) {}
                        }
                    } else {
                        out.flush();
                    }
                    long elapsed = System.currentTimeMillis() - reqStartMs;
                    if (elapsed > 500L) diagSafe("HTTP_SLOW " + path + " ms=" + elapsed);
                    return;
                }
            }
        }

        byte[] nf = utf8Bytes("Not Found");
        writeHeaders(out, 404, "Not Found", "text/plain; charset=utf-8", nf.length, null);
        if (!headOnly) out.write(nf);
        out.flush();
    }

    private static byte[] getBundledIcon48() {
        byte[] b = cachedIcon48;
        if (b != null) return b;
        b = loadBundledResource("/resources/web/ds1-icon-48.png");
        if (b != null) cachedIcon48 = b;
        return b;
    }

    private static byte[] getBundledIcon180() {
        byte[] b = cachedIcon180;
        if (b != null) return b;
        b = loadBundledResource("/resources/web/ds1-icon-180.png");
        if (b != null) cachedIcon180 = b;
        return b;
    }

    private static byte[] getBundledIcon192() {
        byte[] b = cachedIcon192;
        if (b != null) return b;
        b = loadBundledResource("/resources/web/ds1-icon-192.png");
        if (b != null) cachedIcon192 = b;
        return b;
    }

    private static byte[] getBundledIcon512() {
        byte[] b = cachedIcon512;
        if (b != null) return b;
        b = loadBundledResource("/resources/web/ds1-icon-512.png");
        if (b != null) cachedIcon512 = b;
        return b;
    }

    private static byte[] getBundledFaviconIco() {
        byte[] ico = cachedFaviconIco;
        if (ico != null) return ico;
        byte[] png = getBundledIcon48();
        int dim = 48;
        if (png == null || png.length == 0) {
            png = getBundledIcon192();
            dim = 192;
        }
        if (png == null || png.length == 0) return null;
        // Standard 22-byte ICO container wrapping PNG payload (valid in Firefox, Chrome, Android, Windows)
        byte[] out = new byte[22 + png.length];
        out[0] = 0; out[1] = 0; // reserved
        out[2] = 1; out[3] = 0; // type = ICO
        out[4] = 1; out[5] = 0; // count = 1
        out[6] = (byte) (dim >= 256 ? 0 : dim);
        out[7] = (byte) (dim >= 256 ? 0 : dim);
        out[8] = 0; out[9] = 0; // palette / reserved
        out[10] = 1; out[11] = 0; // color planes = 1
        out[12] = 32; out[13] = 0; // bits per pixel = 32
        int sz = png.length;
        out[14] = (byte) (sz & 0xFF);
        out[15] = (byte) ((sz >> 8) & 0xFF);
        out[16] = (byte) ((sz >> 16) & 0xFF);
        out[17] = (byte) ((sz >> 24) & 0xFF);
        out[18] = 22; out[19] = 0; out[20] = 0; out[21] = 0; // image data offset = 22
        System.arraycopy(png, 0, out, 22, png.length);
        cachedFaviconIco = out;
        return out;
    }

    private static byte[] loadBundledResource(String resPath) {
        InputStream in = null;
        try {
            in = SdLogHttpServer.class.getResourceAsStream(resPath);
            if (in == null && resPath.startsWith("/")) {
                ClassLoader cl = SdLogHttpServer.class.getClassLoader();
                if (cl != null) in = cl.getResourceAsStream(resPath.substring(1));
            }
            if (in == null) return null;
            ByteArrayOutputStream bos = new ByteArrayOutputStream(8192);
            byte[] buf = new byte[4096];
            int r;
            while ((r = in.read(buf)) > 0) {
                bos.write(buf, 0, r);
            }
            return bos.toByteArray();
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
        }
    }

    private static byte[] utf8Bytes(String s) {
        if (s == null) return new byte[0];
        try {
            return s.getBytes("UTF-8");
        } catch (Throwable ignored) {
            try { return s.getBytes("ISO-8859-1"); } catch (Throwable ignored2) { return s.getBytes(); }
        }
    }

    private static boolean isAllowedLogFile(String name) {
        if (name == null || name.length() == 0 || name.startsWith("._") || Ds1Logger.isTempLogFile(name)) {
            return false;
        }
        String base = Ds1Logger.stripLeadingDot(name);
        String low = base.toLowerCase();
        return low.endsWith(".csv") || "car_gps_probe.txt".equals(low)
                || (base.startsWith("DTC_") && low.endsWith(".txt"))
                || (base.startsWith("DIAG_") && low.endsWith(".txt"));
    }

    private static boolean isAllowedToolFile(String name, String reqExt) {
        if (name == null || name.length() == 0 || reqExt == null || name.startsWith("._")) return false;
        String base = Ds1Logger.stripLeadingDot(name);
        String low = base.toLowerCase();
        return !low.endsWith(".tmp") && low.endsWith(reqExt.toLowerCase());
    }

    private static File findFileByExactOrStrippedName(File dir, String rawName, String baseName) {
        if (dir == null || !dir.isDirectory()) return null;
        File direct = new File(dir, rawName);
        if (direct.isFile()) return direct;
        String[] list = dir.list();
        if (list == null) return null;
        for (int i = 0; i < list.length; i++) {
            if (list[i] != null && baseName.equalsIgnoreCase(Ds1Logger.stripLeadingDot(list[i]))) {
                File cand = new File(dir, list[i]);
                if (cand.isFile()) return cand;
            }
        }
        return null;
    }

    private void handleToolDeleteRequest(OutputStream out, boolean headOnly, boolean isPost,
                                         String rawSeg, String subName, String reqExt) throws IOException {
        if (!isPost) {
            byte[] ma = utf8Bytes("Method Not Allowed");
            writeHeaders(out, 405, "Method Not Allowed", "text/plain; charset=utf-8", ma.length, null);
            if (!headOnly) out.write(ma);
            out.flush();
            return;
        }
        String safeName = sanitizeFileName(decodeSimpleUrlComponent(rawSeg));
        if (safeName != null && isAllowedToolFile(safeName, reqExt)) {
            File[] logDirs = resolveAllReadableLogDirs();
            File[] subDirs = resolveAllReadableToolSubDirs(subName, logDirs);
            String targetBase = Ds1Logger.stripLeadingDot(safeName);
            for (int d = 0; d < subDirs.length; d++) {
                File cand = findFileByExactOrStrippedName(subDirs[d], safeName, targetBase);
                if (cand != null && cand.isFile()) {
                    deleteSdFile(cand);
                }
            }
            writeRedirect(out, "/logs");
            return;
        }
        byte[] nfDel = utf8Bytes("Not Found");
        writeHeaders(out, 404, "Not Found", "text/plain; charset=utf-8", nfDel.length, null);
        if (!headOnly) out.write(nfDel);
        out.flush();
    }

    private void handleToolDownloadRequest(OutputStream out, boolean headOnly,
                                           String rawSeg, String subName, String reqExt) throws IOException {
        String safeName = sanitizeFileName(decodeSimpleUrlComponent(rawSeg));
        if (safeName != null && isAllowedToolFile(safeName, reqExt)) {
            File[] logDirs = resolveAllReadableLogDirs();
            File[] subDirs = resolveAllReadableToolSubDirs(subName, logDirs);
            String targetBase = Ds1Logger.stripLeadingDot(safeName);
            File found = null;
            for (int d = 0; d < subDirs.length; d++) {
                File cand = findFileByExactOrStrippedName(subDirs[d], safeName, targetBase);
                if (cand != null && cand.isFile()) { found = cand; break; }
            }
            if (found != null) {
                String cleanName = Ds1Logger.stripLeadingDot(found.getName());
                writeHeaders(out, 200, "OK", "text/plain; charset=utf-8", found.length(), cleanName);
                if (!headOnly) {
                    FileInputStream fis = null;
                    try {
                        fis = new FileInputStream(found);
                        byte[] buf = new byte[4096];
                        int r;
                        while ((r = fis.read(buf)) > 0) {
                            out.write(buf, 0, r);
                        }
                        out.flush();
                    } finally {
                        if (fis != null) try { fis.close(); } catch (Throwable ignored) {}
                    }
                } else {
                    out.flush();
                }
                return;
            }
        }
        byte[] nf = utf8Bytes("Not Found");
        writeHeaders(out, 404, "Not Found", "text/plain; charset=utf-8", nf.length, null);
        if (!headOnly) out.write(nf);
        out.flush();
    }

    private static String sanitizeFileName(String s) {
        if (s == null || s.length() == 0) return null;
        if (s.indexOf('/') >= 0 || s.indexOf('\\') >= 0 || s.indexOf("..") >= 0) return null;
        return s;
    }

    private static boolean deleteSdFile(File f) {
        if (f == null) return false;
        try {
            if (f.delete() || !f.exists()) return true;
        } catch (Throwable ignored) {}
        if (new File("/bin/ksh").isFile()) {
            try {
                File parent = f.getParentFile();
                String rootPath = (parent != null) ? Ds1Logger.extractMountRoot(parent.getPath()) : null;
                if (rootPath != null && rootPath.length() > 0 && !Ds1Logger.isInternalStoragePath(rootPath)) {
                    Ds1Logger.tryRemountRw(rootPath);
                    return f.delete() || !f.exists();
                }
            } catch (Throwable ignored) {}
        }
        return false;
    }

    private static final String HEX_UPPER = "0123456789ABCDEF";

    private static String encodeSimpleUrlComponent(String s) {
        if (s == null) return "";
        StringBuffer sb = new StringBuffer(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean safe = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '-' || c == '_' || c == '.' || c == '~';
            if (safe) {
                sb.append(c);
            } else {
                int b = c & 0xFF;
                sb.append('%');
                sb.append(HEX_UPPER.charAt((b >> 4) & 0x0F));
                sb.append(HEX_UPPER.charAt(b & 0x0F));
            }
        }
        return sb.toString();
    }

    private static String decodeSimpleUrlComponent(String s) {
        if (s == null) return null;
        if (s.indexOf('%') < 0 && s.indexOf('+') < 0) return s;
        StringBuffer sb = new StringBuffer(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '+') {
                sb.append(' ');
            } else if (c == '%' && i + 2 < s.length()) {
                int hi = hexVal(s.charAt(i + 1));
                int lo = hexVal(s.charAt(i + 2));
                if (hi >= 0 && lo >= 0) {
                    sb.append((char) ((hi << 4) | lo));
                    i += 2;
                } else {
                    sb.append(c);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static int hexVal(char c) {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= 'a' && c <= 'f') return 10 + (c - 'a');
        if (c >= 'A' && c <= 'F') return 10 + (c - 'A');
        return -1;
    }

    private static String escapeHtml(String s) {
        if (s == null) return "";
        StringBuffer sb = new StringBuffer(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '&') sb.append("&amp;");
            else if (c == '<') sb.append("&lt;");
            else if (c == '>') sb.append("&gt;");
            else if (c == '"') sb.append("&quot;");
            else if (c == '\'') sb.append("&#39;");
            else sb.append(c);
        }
        return sb.toString();
    }

    private static String escapeJsSingle(String s) {
        if (s == null) return "";
        StringBuffer sb = new StringBuffer(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') sb.append("\\\\");
            else if (c == '\'') sb.append("\\'");
            else if (c == '"') sb.append("\\\"");
            else sb.append(c);
        }
        return sb.toString();
    }

    private static void writeRedirect(OutputStream out, String location) throws IOException {
        StringBuffer h = new StringBuffer();
        h.append("HTTP/1.1 303 See Other\r\n");
        h.append("Location: ").append(location).append("\r\n");
        h.append("Content-Length: 0\r\n");
        h.append("Cache-Control: no-store\r\n");
        h.append("Connection: close\r\n\r\n");
        out.write(h.toString().getBytes("ISO-8859-1"));
        out.flush();
    }

    private File[] resolveAllReadableLogDirs() {
        Vector dirs = new Vector();
        if (overrideLogDir != null && !Ds1Logger.isInternalStoragePath(overrideLogDir)) {
            addDirIfUnique(dirs, overrideLogDir);
        }
        Ds1Logger lg = this.loggerRef;
        if (lg != null) {
            File[] lgDirs = lg.resolveAllReadableLogDirs();
            for (int i = 0; lgDirs != null && i < lgDirs.length; i++) {
                if (lgDirs[i] != null) addDirIfUnique(dirs, lgDirs[i].getPath());
            }
        }
        String[] fixed = new String[] {
            "/mnt/sdcard10t12/DS1_logs",
            "/mnt/sdcard10t11/DS1_logs",
            "/mnt/sdcard10t6/DS1_logs",
            "/fs/sda0/DS1_logs",
            "/fs/sd0/DS1_logs",
            "/mnt/sdcard20t12/DS1_logs",
            "/mnt/sdcard20t11/DS1_logs",
            "/mnt/sdcard20t6/DS1_logs",
            "/fs/sdb0/DS1_logs",
            "/fs/sd1/DS1_logs",
            (config != null && !Ds1Logger.isInternalStoragePath(config.logDir)) ? config.logDir : null
        };
        for (int i = 0; i < fixed.length; i++) {
            addDirIfUnique(dirs, fixed[i]);
        }
        if (new File("/bin/ksh").isFile()) {
            String[] parents = new String[] { "/mnt", "/fs" };
            for (int p = 0; p < parents.length; p++) {
                File pd = new File(parents[p]);
                String[] list = pd.isDirectory() ? pd.list() : null;
                for (int i = 0; list != null && i < list.length; i++) {
                    if (list[i].startsWith("sdcard") || list[i].startsWith("sd")) {
                        addDirIfUnique(dirs, parents[p] + "/" + list[i] + "/DS1_logs");
                    }
                }
            }
        }
        File[] res = new File[dirs.size()];
        dirs.copyInto(res);
        return res;
    }

    private static void addDirIfUnique(Vector dirs, String path) {
        if (path == null || path.length() == 0) return;
        File d = new File(path);
        if (!d.isDirectory()) return;
        String canon;
        try { canon = d.getCanonicalPath(); } catch (Throwable ignored) { canon = d.getAbsolutePath(); }
        for (int i = 0; i < dirs.size(); i++) {
            File ex = (File) dirs.elementAt(i);
            String ec;
            try { ec = ex.getCanonicalPath(); } catch (Throwable ignored) { ec = ex.getAbsolutePath(); }
            if (canon.equals(ec)) return;
        }
        dirs.addElement(d);
    }

    private File[] resolveAllReadableToolSubDirs(String subName, File[] logDirs) {
        Vector roots = new Vector();
        Ds1Logger lg = this.loggerRef;
        if (lg != null) {
            File[] lgRoots = lg.resolveAllReadableToolsRoots();
            for (int i = 0; lgRoots != null && i < lgRoots.length; i++) {
                if (lgRoots[i] != null && !Ds1Logger.isInternalStoragePath(lgRoots[i].getPath())) {
                    addDirIfUnique(roots, lgRoots[i].getPath());
                }
            }
        }
        if (overrideLogDir != null && !Ds1Logger.isInternalStoragePath(overrideLogDir)) {
            File od = new File(overrideLogDir);
            File parent = od.getParentFile();
            if (parent != null && !Ds1Logger.isInternalStoragePath(parent.getPath())) {
                addDirIfUnique(roots, new File(parent, "ds1_tools").getPath());
                addDirIfUnique(roots, new File(parent, "DS1_tools").getPath());
            }
            addDirIfUnique(roots, new File(od, "ds1_tools").getPath());
        }
        if (config != null && config.logDir != null && !Ds1Logger.isInternalStoragePath(config.logDir)) {
            File cd = new File(config.logDir);
            File parent = cd.getParentFile();
            if (parent != null && !Ds1Logger.isInternalStoragePath(parent.getPath())) {
                addDirIfUnique(roots, new File(parent, "ds1_tools").getPath());
                addDirIfUnique(roots, new File(parent, "DS1_tools").getPath());
            }
        }
        for (int i = 0; logDirs != null && i < logDirs.length; i++) {
            File d = logDirs[i];
            if (d == null || Ds1Logger.isInternalStoragePath(d.getPath())) continue;
            File parent = d.getParentFile();
            if (parent != null && !Ds1Logger.isInternalStoragePath(parent.getPath())) {
                addDirIfUnique(roots, new File(parent, "ds1_tools").getPath());
                addDirIfUnique(roots, new File(parent, "DS1_tools").getPath());
            }
            addDirIfUnique(roots, new File(d, "ds1_tools").getPath());
        }
        if (new File("/bin/ksh").isFile()) {
            String[] parents = new String[] { "/mnt", "/fs" };
            for (int p = 0; p < parents.length; p++) {
                File pd = new File(parents[p]);
                String[] list = pd.isDirectory() ? pd.list() : null;
                for (int i = 0; list != null && i < list.length; i++) {
                    String low = list[i].toLowerCase();
                    if (low.startsWith("sdcard") || low.startsWith("sd")) {
                        addDirIfUnique(roots, parents[p] + "/" + list[i] + "/ds1_tools");
                        addDirIfUnique(roots, parents[p] + "/" + list[i] + "/DS1_tools");
                    }
                }
            }
        }

        Vector subDirs = new Vector();
        for (int i = 0; i < roots.size(); i++) {
            File r = (File) roots.elementAt(i);
            addDirIfUnique(subDirs, new File(r, subName).getPath());
            String[] list = r.isDirectory() ? r.list() : null;
            for (int j = 0; list != null && j < list.length; j++) {
                if (list[j] != null && list[j].equalsIgnoreCase(subName)) {
                    addDirIfUnique(subDirs, new File(r, list[j]).getPath());
                }
            }
        }
        File[] res = new File[subDirs.size()];
        subDirs.copyInto(res);
        return res;
    }

    private static Vector collectSortedToolFiles(File[] dirs, String reqExt, int maxItems) {
        Vector files = new Vector();
        if (dirs == null || dirs.length == 0) return files;
        Vector seenBase = new Vector();
        for (int d = 0; d < dirs.length; d++) {
            String[] list = dirs[d].list();
            for (int i = 0; list != null && i < list.length; i++) {
                String nm = list[i];
                if (!isAllowedToolFile(nm, reqExt)) continue;
                String base = Ds1Logger.stripLeadingDot(nm);
                if (seenBase.contains(base)) continue;
                File f = new File(dirs[d], nm);
                if (f.isFile()) {
                    seenBase.addElement(base);
                    files.addElement(f);
                }
            }
        }
        for (int i = 0; i < files.size() - 1; i++) {
            for (int j = i + 1; j < files.size(); j++) {
                File a = (File) files.elementAt(i);
                File b = (File) files.elementAt(j);
                long am = a.lastModified();
                long bm = b.lastModified();
                if (bm > am || (bm == am && Ds1Logger.stripLeadingDot(a.getName()).compareTo(Ds1Logger.stripLeadingDot(b.getName())) < 0)) {
                    files.setElementAt(b, i);
                    files.setElementAt(a, j);
                }
            }
        }
        if (maxItems > 0) {
            while (files.size() > maxItems) files.removeElementAt(files.size() - 1);
        }
        return files;
    }

    private static String summarizeToolMeta(File f, boolean isDyno) {
        long kb = Math.max(1L, (f.length() + 1023L) / 1024L);
        FileInputStream in = null;
        try {
            Properties p = new Properties();
            in = new FileInputStream(f);
            p.load(in);
            if (isDyno) {
                String hp = p.getProperty("peakHp", "");
                String tq = p.getProperty("peakTq", "");
                if (hp.length() > 0 && tq.length() > 0) {
                    boolean isWheel = "roadload_v1".equals(p.getProperty("calc", ""));
                    return kb + " KB &middot; " + escapeHtml(hp) + (isWheel ? " WHP / " : " HP / ") + escapeHtml(tq) + " lb-ft";
                }
            } else {
                String t060 = p.getProperty("t060", "");
                String maxMph = p.getProperty("maxMph", "");
                if (t060.length() > 0 && !"0.0".equals(t060) && !"0".equals(t060)) {
                    return kb + " KB &middot; 0-60: " + escapeHtml(t060) + "s";
                }
                if (maxMph.length() > 0) {
                    return kb + " KB &middot; Max " + escapeHtml(maxMph) + " mph";
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
        }
        return kb + " KB";
    }

    private static String buildIndexHtml(File[] dirs, File[] dynoDirs, File[] dragDirs) {
        StringBuffer sb = new StringBuffer();
        sb.append("<!doctype html><html><head><meta charset='utf-8'>")
          .append("<meta name='viewport' content='width=device-width,initial-scale=1'>")
          .append(WEB_HEAD_ICONS)
          .append("<title>A8 D4 MMI SD1 DS1 Logs</title>")
          .append("<style>body{background:#0b0d12;color:#e8eaee;font-family:sans-serif;padding:18px;max-width:680px;margin:auto}")
          .append("h2{margin:0 0 6px;color:#fff}h3{margin:22px 0 8px;color:#e5e7eb;font-size:16px}p{color:#9ca3af;font-size:13px}")
          .append(".item{display:flex;align-items:center;gap:8px;margin:8px 0}")
          .append(".item form{margin:0}")
          .append("a.dl{flex:1;min-width:0;display:flex;flex-direction:column;gap:4px;padding:10px 14px;background:#141821;border:1px solid #2b313e;border-radius:6px;color:#f3f4f6;text-decoration:none}")
          .append(".fn{font-size:14px;font-weight:600;color:#f3f4f6;word-break:break-all}")
          .append(".meta{font-size:12px;color:#9ca3af}")
          .append("button.del{background:#3a0d12;color:#fca5a5;border:1px solid #991b1b;border-radius:6px;padding:10px 12px;font-size:13px;font-weight:600;cursor:pointer}")
          .append(".delall-form{margin-top:18px}")
          .append("button.delall{width:100%;padding:12px;background:#450a0a;color:#fecaca;border:1px solid #dc2626;border-radius:6px;font-size:14px;font-weight:700;cursor:pointer}")
          .append(".nav{display:flex;flex-wrap:wrap;gap:6px 10px;margin-top:20px;padding-top:12px;border-top:1px solid #1e2430;font-size:13px;color:#4b5563}")
          .append("a.back{color:#93c5fd;text-decoration:none;font-size:13px}")
          .append("</style></head><body><h2>A8 D4 MMI &middot; SD1 DS1 Logs</h2>")
          .append("<p>Served over MMI AP (http://192.168.1.1:8080/MMI) while DS1 Wi-Fi client is active.</p>");
        if (dirs == null || dirs.length == 0) {
            sb.append("<p>No readable SD log folder found.</p>");
        } else {
            StringBuffer dirListSb = new StringBuffer();
            for (int d = 0; d < dirs.length; d++) {
                if (d > 0) dirListSb.append(", ");
                dirListSb.append(dirs[d].getPath());
            }
            sb.append("<p>SD Folders: ").append(escapeHtml(dirListSb.toString())).append("</p>");
            Vector files = new Vector();
            Vector seenNames = new Vector();
            for (int d = 0; d < dirs.length; d++) {
                String[] list = dirs[d].list();
                for (int i = 0; list != null && i < list.length; i++) {
                    String nm = list[i];
                    if (!isAllowedLogFile(nm)) continue;
                    String baseNm = Ds1Logger.stripLeadingDot(nm);
                    if (seenNames.contains(baseNm)) continue;
                    File f = new File(dirs[d], nm);
                    if (f.isFile()) {
                        seenNames.addElement(baseNm);
                        files.addElement(f);
                    }
                }
            }
            // Sort newest-first by filename (ignoring any legacy QNX FAT32 leading dot)
            for (int i = 0; i < files.size() - 1; i++) {
                for (int j = i + 1; j < files.size(); j++) {
                    File a = (File) files.elementAt(i);
                    File b = (File) files.elementAt(j);
                    if (Ds1Logger.stripLeadingDot(a.getName()).compareTo(Ds1Logger.stripLeadingDot(b.getName())) < 0) {
                        files.setElementAt(b, i);
                        files.setElementAt(a, j);
                    }
                }
            }
            for (int i = 0; i < files.size(); i++) {
                File f = (File) files.elementAt(i);
                String rawName = f.getName();
                String cleanName = Ds1Logger.stripLeadingDot(rawName);
                String nameHtml = escapeHtml(cleanName);
                String nameUrl = escapeHtml(encodeSimpleUrlComponent(rawName));
                String nameJs = escapeHtml(escapeJsSingle(cleanName));
                String durStr = cleanName.toLowerCase().endsWith(".csv") ? readCsvDurationMmSs(f) : "TXT";
                sb.append("<div class='item'><a class='dl' href='/logs/").append(nameUrl).append("'>")
                  .append("<span class='fn'>").append(nameHtml).append("</span>")
                  .append("<span class='meta'>").append((f.length() + 1023L) / 1024L).append(" KB &middot; ").append(durStr).append("</span>")
                  .append("</a><form method='post' action='/logs/delete/").append(nameUrl)
                  .append("' onsubmit=\"return confirm('Delete ").append(nameJs)
                  .append("?')\"><button class='del' type='submit'>Delete</button></form></div>");
            }
            if (files.size() == 0) {
                sb.append("<p>No CSV logs found yet.</p>");
            } else {
                sb.append("<form class='delall-form' method='post' action='/logs/delete-all' onsubmit=\"return confirm('Delete ALL ")
                  .append(files.size()).append(" log files? This cannot be undone.')\">")
                  .append("<button class='delall' type='submit'>Delete All Log Files (")
                  .append(files.size()).append(")</button></form>");
            }
        }
        Vector dynoFiles = collectSortedToolFiles(dynoDirs, ".dyno", 12);
        if (dynoFiles.size() > 0) {
            sb.append("<h3>Saved Dyno Runs (.dyno)</h3>");
            for (int i = 0; i < dynoFiles.size(); i++) {
                File f = (File) dynoFiles.elementAt(i);
                String rawName = f.getName();
                String cleanName = Ds1Logger.stripLeadingDot(rawName);
                String nameHtml = escapeHtml(cleanName);
                String nameUrl = escapeHtml(encodeSimpleUrlComponent(rawName));
                String nameJs = escapeHtml(escapeJsSingle(cleanName));
                sb.append("<div class='item'><a class='dl' href='/tools/dyno/").append(nameUrl).append("'>")
                  .append("<span class='fn'>").append(nameHtml).append("</span>")
                  .append("<span class='meta'>").append(summarizeToolMeta(f, true)).append("</span>")
                  .append("</a><form method='post' action='/tools/delete/dyno/").append(nameUrl)
                  .append("' onsubmit=\"return confirm('Delete ").append(nameJs)
                  .append("?')\"><button class='del' type='submit'>Delete</button></form></div>");
            }
        }
        Vector dragFiles = collectSortedToolFiles(dragDirs, ".drag", 12);
        if (dragFiles.size() > 0) {
            sb.append("<h3>Saved Drag Slips (.drag)</h3>");
            for (int i = 0; i < dragFiles.size(); i++) {
                File f = (File) dragFiles.elementAt(i);
                String rawName = f.getName();
                String cleanName = Ds1Logger.stripLeadingDot(rawName);
                String nameHtml = escapeHtml(cleanName);
                String nameUrl = escapeHtml(encodeSimpleUrlComponent(rawName));
                String nameJs = escapeHtml(escapeJsSingle(cleanName));
                sb.append("<div class='item'><a class='dl' href='/tools/drag/").append(nameUrl).append("'>")
                  .append("<span class='fn'>").append(nameHtml).append("</span>")
                  .append("<span class='meta'>").append(summarizeToolMeta(f, false)).append("</span>")
                  .append("</a><form method='post' action='/tools/delete/drag/").append(nameUrl)
                  .append("' onsubmit=\"return confirm('Delete ").append(nameJs)
                  .append("?')\"><button class='del' type='submit'>Delete</button></form></div>");
            }
        }
        sb.append("<div class='nav'><a class='back' href='/MMI'>&larr; /MMI Portal</a><span>|</span><a class='back' href='/tunes'>DS1 Tunes</a><span>|</span><a class='back' href='/update'>Wi-Fi Update</a><span>|</span><a class='back' href='/diag'>Diagnostics</a></div>")
          .append("</body></html>");
        return sb.toString();
    }

    private static String readCsvDurationMmSs(File f) {
        if (f == null || !f.isFile()) return "--.--";
        long len = f.length();
        if (len <= 0L) return "--.--";
        long mod = f.lastModified();
        String cacheKey = f.getPath() + "|" + len + "|" + mod;
        synchronized (csvDurCache) {
            String cached = (String) csvDurCache.get(cacheKey);
            if (cached != null) return cached;
        }
        RandomAccessFile raf = null;
        String result = "--.--";
        try {
            raf = new RandomAccessFile(f, "r");
            // Single buffered 16 KB head read avoids thousands of 1-byte QNX IPC reads across 7 KB CSV headers
            int headLen = (int) Math.min(len, 16384L);
            byte[] headBuf = new byte[headLen];
            int headGot = 0;
            while (headGot < headLen) {
                int r = raf.read(headBuf, headGot, headLen - headGot);
                if (r <= 0) break;
                headGot += r;
            }
            double firstSec = Double.NaN;
            int lineStart = 0;
            int lineIdx = 0;
            for (int i = 0; i <= headGot && lineIdx < 8; i++) {
                if (i == headGot || headBuf[i] == '\n' || headBuf[i] == '\r') {
                    if (i > lineStart) {
                        double t = parseFirstCsvNumBytes(headBuf, lineStart, i);
                        if (!Double.isNaN(t) && t >= 0.0) {
                            firstSec = t;
                            break;
                        }
                        lineIdx++;
                    }
                    lineStart = i + 1;
                }
            }
            if (!Double.isNaN(firstSec)) {
                long tailOff = Math.max(0L, len - 4096L);
                raf.seek(tailOff);
                int rem = (int) (len - tailOff);
                byte[] buf = new byte[rem];
                int got = 0;
                while (got < rem) {
                    int r = raf.read(buf, got, rem - got);
                    if (r <= 0) break;
                    got += r;
                }
                double lastSec = Double.NaN;
                int end = got;
                for (int i = got - 1; i >= -1; i--) {
                    if (i < 0 || buf[i] == '\n' || buf[i] == '\r') {
                        int start = i + 1;
                        if (end > start) {
                            double t = parseFirstCsvNumBytes(buf, start, end);
                            if (!Double.isNaN(t) && t >= 0.0) {
                                lastSec = t;
                                break;
                            }
                        }
                        end = i;
                    }
                }
                if (!Double.isNaN(lastSec)) {
                    double dur = (lastSec >= firstSec) ? (lastSec - firstSec) : 0.0;
                    long totalSec = Math.round(dur);
                    long mins = totalSec / 60L;
                    long secs = totalSec % 60L;
                    result = (mins < 10L ? "0" : "") + mins + "." + (secs < 10L ? "0" : "") + secs;
                }
            }
        } catch (Throwable ignored) {
            result = "--.--";
        } finally {
            if (raf != null) try { raf.close(); } catch (Throwable ignored) {}
        }
        synchronized (csvDurCache) {
            if (csvDurCache.size() >= CSV_DUR_CACHE_MAX) csvDurCache.clear();
            csvDurCache.put(cacheKey, result);
        }
        return result;
    }

    private static double parseFirstCsvNumBytes(byte[] buf, int start, int end) {
        while (start < end && (buf[start] == ' ' || buf[start] == '\t')) start++;
        if (start >= end) return Double.NaN;
        int c0 = buf[start] & 0xFF;
        if ((c0 < '0' || c0 > '9') && c0 != '.') return Double.NaN;
        int tokEnd = start;
        int limit = Math.min(end, start + 32);
        while (tokEnd < limit && buf[tokEnd] != ',') tokEnd++;
        while (tokEnd > start && (buf[tokEnd - 1] == ' ' || buf[tokEnd - 1] == '\t')) tokEnd--;
        if (tokEnd <= start) return Double.NaN;
        try {
            String tok = new String(buf, start, tokEnd - start, "ISO-8859-1");
            double v = Double.parseDouble(tok);
            return (Double.isNaN(v) || Double.isInfinite(v)) ? Double.NaN : v;
        } catch (Throwable ignored) {
            return Double.NaN;
        }
    }

    private static String readAsciiLine(InputStream in, int maxLen) throws IOException {
        StringBuffer sb = new StringBuffer(128);
        int b = -1;
        while (sb.length() < maxLen && (b = in.read()) >= 0) {
            if (b == '\n') break;
            if (b != '\r') sb.append((char) (b & 0xFF));
        }
        if (b < 0 && sb.length() == 0) return null;
        return sb.toString();
    }

    private File resolveOtaTargetJar() {
        if (otaTargetJarOverride != null) return otaTargetJarOverride;
        return new File(OTA_JAR_PATH);
    }

    private File resolveOtaStateDir() {
        if (otaStateDirOverride != null) return otaStateDirOverride;
        return new File(OTA_STATE_DIR);
    }

    private static String extractQueryParam(String query, String key) {
        if (query == null || key == null) return null;
        String prefix = key + "=";
        int start = 0;
        while (start <= query.length()) {
            int amp = query.indexOf('&', start);
            String pair = (amp >= 0) ? query.substring(start, amp) : query.substring(start);
            if (pair.startsWith(prefix)) {
                return decodeSimpleUrlComponent(pair.substring(prefix.length()));
            }
            if (amp < 0) break;
            start = amp + 1;
        }
        return null;
    }

    private static String buildUpdateHtml(File targetJar) {
        String curSize = (targetJar != null && targetJar.isFile())
                ? (((targetJar.length() + 1023L) / 1024L) + " KB installed")
                : "Not installed";
        StringBuffer sb = new StringBuffer();
        sb.append("<!doctype html><html><head><meta charset='utf-8'>")
          .append("<meta name='viewport' content='width=device-width,initial-scale=1'>")
          .append(WEB_HEAD_ICONS)
          .append("<title>A8 D4 MMI &middot; OTA JAR Update</title>")
          .append("<style>body{background:#0b0d12;color:#e8eaee;font-family:sans-serif;padding:18px;max-width:540px;margin:auto}")
          .append("h2{margin:0 0 6px;color:#fff}p{color:#9ca3af;font-size:13px;line-height:1.45}")
          .append(".card{background:#141821;border:1px solid #2b313e;border-radius:8px;padding:16px;margin:14px 0}")
          .append(".pick{display:block;text-align:center;padding:13px;background:#1f2937;border:1px dashed #4b5563;border-radius:6px;color:#f3f4f6;font-weight:600;cursor:pointer}")
          .append("input[type=file]{display:none}")
          .append("button.go{width:100%;margin-top:12px;padding:13px;background:#991b1b;color:#fff;border:1px solid #ef4444;border-radius:6px;font-size:15px;font-weight:700;cursor:pointer}")
          .append("button.go:disabled{opacity:.45;cursor:not-allowed}")
          .append(".bar{height:10px;background:#090b10;border-radius:5px;overflow:hidden;margin-top:12px;border:1px solid #2b313e}")
          .append(".fill{height:100%;width:0%;background:#ef4444;transition:width .15s}")
          .append(".msg{margin-top:10px;font-size:13px;color:#d1d5db;word-break:break-word}")
          .append(".nav{display:flex;flex-wrap:wrap;gap:6px 10px;margin-top:20px;padding-top:12px;border-top:1px solid #1e2430;font-size:13px;color:#4b5563}")
          .append("a.back{color:#93c5fd;text-decoration:none;font-size:13px}")
          .append("</style></head><body>")
          .append("<h2>A8 D4 MMI &middot; Wi-Fi Update</h2>")
          .append("<p>Current module: <b>ds1-gauges.jar</b> (").append(escapeHtml(curSize)).append("). SD1 card updates remain completely unchanged.</p>")
          .append("<div class='card'>")
          .append("<label class='pick' id='pickLbl'>Select ds1-gauges.jar<input id='jarFile' type='file' accept='.jar'></label>")
          .append("<button class='go' id='upBtn' type='button' disabled>Upload &amp; Install</button>")
          .append("<div class='bar'><div class='fill' id='pFill'></div></div>")
          .append("<div class='msg' id='statusMsg'>Choose exact file <b>ds1-gauges.jar</b> from phone storage.</div>")
          .append("</div>")
          .append("<div class='nav'><a class='back' href='/MMI'>&larr; /MMI Portal</a><span>|</span><a class='back' href='/logs'>DS1 Logs</a><span>|</span><a class='back' href='/tunes'>DS1 Tunes</a><span>|</span><a class='back' href='/diag'>Diagnostics</a></div>")
          .append("<script>")
          .append("var fEl=document.getElementById('jarFile'),lbl=document.getElementById('pickLbl'),btn=document.getElementById('upBtn'),")
          .append("msg=document.getElementById('statusMsg'),fill=document.getElementById('pFill'),sel=null;")
          .append("fEl.onchange=function(){var f=fEl.files&&fEl.files[0];if(!f){sel=null;btn.disabled=true;return;}")
          .append("if(f.name!=='ds1-gauges.jar'){sel=null;btn.disabled=true;lbl.textContent='Select ds1-gauges.jar';msg.style.color='#fca5a5';")
          .append("msg.textContent='Rejected: file must be named exactly ds1-gauges.jar (got '+f.name+').';return;}")
          .append("sel=f;btn.disabled=false;lbl.textContent='Selected: '+f.name+' ('+Math.round(f.size/1024)+' KB)';msg.style.color='#86efac';msg.textContent='Ready to upload.';};")
          .append("btn.onclick=function(){if(!sel)return;btn.disabled=true;fill.style.width='0%';msg.style.color='#fde047';msg.textContent='Uploading...';")
          .append("var xhr=new XMLHttpRequest();xhr.open('POST','/update?name='+encodeURIComponent(sel.name),true);")
          .append("xhr.setRequestHeader('X-File-Name',sel.name);xhr.setRequestHeader('Content-Type','application/octet-stream');")
          .append("xhr.upload.onprogress=function(e){if(e.lengthComputable)fill.style.width=Math.round((e.loaded/e.total)*100)+'%';};")
          .append("xhr.onload=function(){btn.disabled=false;msg.style.color=(xhr.status===200)?'#86efac':'#fca5a5';msg.textContent=xhr.responseText||('HTTP '+xhr.status);};")
          .append("xhr.onerror=function(){btn.disabled=false;msg.style.color='#fca5a5';msg.textContent='Upload failed (network error).';};")
          .append("xhr.send(sel);};")
          .append("</script></body></html>");
        return sb.toString();
    }

    private void handleOtaUpdatePost(Socket client, InputStream in, OutputStream out, long contentLength, String xFileName, String query) throws IOException {
        synchronized (otaLock) {
            try { client.setSoTimeout(20000); } catch (Throwable ignored) {}
            String reqName = (xFileName != null && xFileName.trim().length() > 0)
                    ? xFileName.trim() : extractQueryParam(query, "name");
            if (!"ds1-gauges.jar".equals(reqName)) {
                drainUpTo(in, contentLength, 8192L);
                writeTextResponse(out, 400, "Bad Request", "Rejected: exact filename ds1-gauges.jar required");
                return;
            }
            int minBytes = otaMinBytesOverride;
            if (contentLength < minBytes || contentLength > OTA_MAX_BYTES) {
                drainUpTo(in, contentLength, 16384L);
                writeTextResponse(out, contentLength > OTA_MAX_BYTES ? 413 : 400,
                        contentLength > OTA_MAX_BYTES ? "Payload Too Large" : "Bad Request",
                        "Invalid ds1-gauges.jar size (" + contentLength + " bytes)");
                return;
            }

            File targetJar = resolveOtaTargetJar();
            File modDir = targetJar.getParentFile();
            if (modDir == null) {
                writeTextResponse(out, 500, "Internal Server Error", "Missing target module directory");
                return;
            }
            if (!modDir.exists()) modDir.mkdirs();
            if (new File("/bin/ksh").isFile()) {
                Ds1Logger.tryRemountRw("/mnt/mediadisk", true);
                Ds1Logger.tryRemountRw("/mnt/efs-persist", true);
            }
            if (!modDir.isDirectory()) {
                writeTextResponse(out, 500, "Internal Server Error", "Target directory unavailable: " + modDir.getPath());
                return;
            }

            File newJar = new File(modDir, "ds1-gauges.jar.new");
            File prevJar = new File(modDir, "ds1-gauges.jar.prev");
            if (newJar.exists()) newJar.delete();

            long freeBytes = Ds1Logger.queryFreeBytes(modDir);
            if (freeBytes >= 0L && freeBytes < contentLength + 65536L) {
                drainUpTo(in, contentLength, 16384L);
                diagSafe("OTA_NOSPC free=" + freeBytes + " need=" + (contentLength + 65536L));
                writeTextResponse(out, 507, "Insufficient Storage",
                        "Not enough free space on MMI storage (" + (freeBytes / 1024L) + " KB free)");
                return;
            }

            FileOutputStream fos = null;
            try {
                fos = new FileOutputStream(newJar);
                byte[] buf = new byte[4096];
                long remaining = contentLength;
                while (remaining > 0L) {
                    int want = (int) Math.min(buf.length, remaining);
                    int r = in.read(buf, 0, want);
                    if (r < 0) throw new IOException("Unexpected EOF during upload");
                    fos.write(buf, 0, r);
                    remaining -= r;
                }
                fos.flush();
                try { fos.getFD().sync(); } catch (Throwable ignored) {}
                fos.close();
                fos = null;

                String valErr = validateOtaJar(newJar);
                if (valErr != null) {
                    newJar.delete();
                    diagSafe("OTA_REJECT " + valErr);
                    writeTextResponse(out, 400, "Bad Request", "OTA validation failed: " + valErr);
                    return;
                }

                // Single rollback slot (.prev) + atomic replacement: zero old-file buildup
                if (prevJar.exists()) prevJar.delete();
                boolean movedPrev = false;
                if (targetJar.exists()) {
                    if (!targetJar.renameTo(prevJar)) {
                        newJar.delete();
                        writeTextResponse(out, 500, "Internal Server Error", "Failed moving live JAR to .prev rollback slot");
                        return;
                    }
                    movedPrev = true;
                }
                if (!newJar.renameTo(targetJar)) {
                    if (movedPrev && prevJar.exists()) prevJar.renameTo(targetJar);
                    if (newJar.exists()) newJar.delete();
                    writeTextResponse(out, 500, "Internal Server Error", "Failed activating validated ds1-gauges.jar");
                    return;
                }
                if (newJar.exists()) newJar.delete();

                // Clear Safe-Start fail counters for fresh 2-strike boot
                File stateDir = resolveOtaStateDir();
                String stateWarn = "";
                if (stateDir != null && stateDir.isDirectory()) {
                    String[] flags = new String[] { "boot.fails", "boot.marker", "suspended" };
                    for (int fi = 0; fi < flags.length; fi++) {
                        File ff = new File(stateDir, flags[fi]);
                        if (ff.exists() && !ff.delete()) {
                            stateWarn += " Warning: could not remove " + flags[fi] + ".";
                        }
                    }
                }
                if (new File("/bin/ksh").isFile()) {
                    runShellRaw("sync", 64);
                }
                diagSafe("OTA_OK bytes=" + targetJar.length() + (stateWarn.length() > 0 ? " warn=state_flags" : ""));
                writeTextResponse(out, 200, "OK",
                        "Installed ds1-gauges.jar (" + ((targetJar.length() + 1023L) / 1024L)
                        + " KB). Perform 3-finger MMI reboot to load new version." + stateWarn);
            } catch (Throwable t) {
                if (fos != null) try { fos.close(); } catch (Throwable ignored) {}
                if (newJar.exists()) newJar.delete();
                if (Ds1Logger.isNoSpaceError(t)) {
                    diagSafe("OTA_NOSPC " + t.getMessage());
                    writeTextResponse(out, 507, "Insufficient Storage", "Not enough free space on MMI storage");
                } else {
                    diagSafe("OTA_ERR " + t.getMessage());
                    writeTextResponse(out, 400, "Bad Request", "OTA upload failed: " + t.getMessage());
                }
            } finally {
                if (fos != null) try { fos.close(); } catch (Throwable ignored) {}
            }
        }
    }

    public static String validateOtaJar(File jarFile) {
        if (jarFile == null || !jarFile.isFile()) return "Missing JAR file";
        ZipFile zf = null;
        try {
            zf = new ZipFile(jarFile);
            for (int i = 0; i < OTA_REQUIRED_ENTRIES.length; i++) {
                if (zf.getEntry(OTA_REQUIRED_ENTRIES[i]) == null) {
                    return "Missing required entry: " + OTA_REQUIRED_ENTRIES[i];
                }
            }
            byte[] buf = new byte[4096];
            byte[] clsHdr = new byte[8];
            Enumeration en = zf.entries();
            int classCount = 0;
            while (en.hasMoreElements()) {
                ZipEntry ze = (ZipEntry) en.nextElement();
                if (ze.isDirectory()) continue;
                InputStream zin = zf.getInputStream(ze);
                try {
                    boolean isClass = ze.getName().endsWith(".class");
                    int hdrRead = 0;
                    CRC32 crc = new CRC32();
                    int r;
                    while ((r = zin.read(buf)) > 0) {
                        crc.update(buf, 0, r);
                        if (isClass && hdrRead < 8) {
                            int cp = Math.min(r, 8 - hdrRead);
                            System.arraycopy(buf, 0, clsHdr, hdrRead, cp);
                            hdrRead += cp;
                        }
                    }
                    long expectedCrc = ze.getCrc();
                    if (expectedCrc >= 0L && crc.getValue() != expectedCrc) {
                        return "CRC mismatch: " + ze.getName();
                    }
                    if (isClass) {
                        classCount++;
                        if (hdrRead < 8
                                || (clsHdr[0] & 0xFF) != 0xCA
                                || (clsHdr[1] & 0xFF) != 0xFE
                                || (clsHdr[2] & 0xFF) != 0xBA
                                || (clsHdr[3] & 0xFF) != 0xBE) {
                            return "Corrupt class header: " + ze.getName();
                        }
                        int major = ((clsHdr[6] & 0xFF) << 8) | (clsHdr[7] & 0xFF);
                        if (major < 45 || major > 48) {
                            return "Incompatible bytecode v" + major + " (need <=48 Java 1.4): " + ze.getName();
                        }
                    }
                } finally {
                    zin.close();
                }
            }
            if (classCount == 0) return "No Java classes found in JAR";
            return null;
        } catch (Throwable t) {
            return "Corrupt JAR/ZIP: " + t.getMessage();
        } finally {
            if (zf != null) try { zf.close(); } catch (Throwable ignored) {}
        }
    }

    private static void drainUpTo(InputStream in, long contentLength, long maxDrain) {
        if (contentLength <= 0L) return;
        long left = Math.min(contentLength, maxDrain);
        byte[] skip = new byte[512];
        try {
            while (left > 0L) {
                int r = in.read(skip, 0, (int) Math.min(skip.length, left));
                if (r <= 0) break;
                left -= r;
            }
        } catch (Throwable ignored) {}
    }

    private static void writeTextResponse(OutputStream out, int code, String reason, String body) throws IOException {
        byte[] data = utf8Bytes(body);
        writeHeaders(out, code, reason, "text/plain; charset=utf-8", data.length, null);
        out.write(data);
        out.flush();
    }

    private static void writeHeaders(OutputStream out, int code, String reason, String contentType, long contentLength, String downloadName) throws IOException {
        writeHeadersCache(out, code, reason, contentType, contentLength, downloadName, "no-store");
    }

    private static void writeHeadersCache(OutputStream out, int code, String reason, String contentType,
                                          long contentLength, String downloadName, String cacheCtrl) throws IOException {
        StringBuffer h = new StringBuffer();
        h.append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n");
        h.append("Content-Type: ").append(contentType).append("\r\n");
        h.append("Content-Length: ").append(contentLength).append("\r\n");
        h.append("Cache-Control: ").append(cacheCtrl != null ? cacheCtrl : "no-store").append("\r\n");
        if (downloadName != null) {
            h.append("Content-Disposition: attachment; filename=\"").append(downloadName).append("\"\r\n");
        }
        h.append("Connection: close\r\n\r\n");
        out.write(h.toString().getBytes("ISO-8859-1"));
    }

    private static byte[] readFixedBody(InputStream in, int len) throws IOException {
        byte[] out = new byte[len];
        int off = 0;
        while (off < len) {
            int r = in.read(out, off, len - off);
            if (r < 0) throw new IOException("Truncated request body");
            off += r;
        }
        return out;
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        StringBuffer sb = new StringBuffer();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') sb.append("\\\\");
            else if (c == '"') sb.append("\\\"");
            else if (c == '\r') sb.append("\\r");
            else if (c == '\n') sb.append("\\n");
            else if (c < 0x20) sb.append(' ');
            else sb.append(c);
        }
        return sb.toString();
    }

    private String buildMmiPortalHtml() {
        StringBuffer sb = new StringBuffer();
        sb.append("<!doctype html><html><head><meta charset='utf-8'>")
          .append("<meta name='viewport' content='width=device-width,initial-scale=1'>")
          .append(WEB_HEAD_ICONS)
          .append("<title>Audi D4 MMI &middot; Web Portal</title>")
          .append("<style>")
          .append("*{box-sizing:border-box}body{margin:0;background:#0a0c10;color:#e8eaee;font-family:-apple-system,Segoe UI,Roboto,sans-serif;padding:18px;max-width:640px;margin:auto}")
          .append("h2{margin:0 0 6px;color:#fff;font-size:21px}p.sub{margin:0 0 16px;color:#9ca3af;font-size:13px}")
          .append(".grid{display:grid;grid-template-columns:1fr;gap:10px}")
          .append("a.card{display:flex;justify-content:space-between;align-items:center;padding:14px 16px;background:#141821;border:1px solid #2b313e;border-radius:9px;color:#f3f4f6;text-decoration:none}")
          .append("a.card:hover{border-color:#dc2626}.ttl{font-size:15px;font-weight:700;color:#fff}.dsc{font-size:12px;color:#9ca3af;margin-top:3px}")
          .append(".tag{padding:4px 9px;border-radius:5px;font-size:11px;font-weight:700;background:#2b090c;border:1px solid #dc2626;color:#fecaca}")
          .append("</style></head><body>")
          .append("<h2>Audi MMI &middot; Web Portal (/MMI)</h2>")
          .append("<p class='sub'>Served over MMI Wi-Fi AP (").append(escapeHtml(getPrimaryPortalUrl())).append(")</p>")
          .append("<div class='grid'>")
          .append("<a class='card' href='/logs'><div><div class='ttl'>DS1 Data Logs (/logs)</div><div class='dsc'>Download or delete SD1 CSV &amp; WOT logs</div></div><span class='tag'>LOGS</span></a>")
          .append("<a class='card' href='/tunes'><div><div class='ttl'>DS1 Tune Upload &amp; Calibration Status (/tunes)</div><div class='dsc'>Upload .bin/.ben tunes to DS1 &amp; view calibration files</div></div><span class='tag'>TUNES</span></a>")
          .append("<a class='card' href='/update'><div><div class='ttl'>Wi-Fi JAR Update (/update)</div><div class='dsc'>OTA upload ds1-gauges.jar to MMI HDD</div></div><span class='tag'>OTA</span></a>")
          .append("<a class='card' href='/diag'><div><div class='ttl'>Live MMI Diagnostics (/diag)</div><div class='dsc'>Inspect QNX boot, DS1 &amp; HTTP telemetry</div></div><span class='tag'>DIAG</span></a>")
          .append("</div>")
          .append("</body></html>");
        return sb.toString();
    }

    private String buildTunesStateJson() {
        Ds1State d = this.ds1State;
        boolean conn = (d != null) && (d.isWsConnected() || d.getState() == Ds1State.STATE_CONNECTED_STREAMING);
        String activeHost = (d != null && d.getActiveDs1Host() != null) ? d.getActiveDs1Host() : "";
        String activeFlash = (d != null && d.getVerEcuTxt() != null) ? d.getVerEcuTxt() : "";
        String calScript = (d != null && d.getDiscoveredCalFlashPath() != null) ? d.getDiscoveredCalFlashPath() : "";
        long freeBytes = (d != null) ? d.getDirFreeBytes() : 0L;
        long totalBytes = (d != null) ? d.getDirTotalBytes() : 0L;
        int calStage = (d != null) ? d.getCalFlashStage() : Ds1State.CAL_IDLE;
        String calStatus = (d != null && d.getCalStatusDetail() != null) ? d.getCalStatusDetail() : "";
        double rpm = Double.NaN;
        double batt = Double.NaN;
        if (d != null) {
            com.a8d4.ds1.Ds1Protocol.TelemetryFrame snap = d.snapshot();
            rpm = snap.rpm;
            batt = snap.battVolts;
        }

        StringBuffer sb = new StringBuffer();
        sb.append("{")
          .append("\"connected\":").append(conn ? "true" : "false").append(",")
          .append("\"activeHost\":\"").append(escapeJson(activeHost)).append("\",")
          .append("\"activeFlash\":\"").append(escapeJson(activeFlash)).append("\",")
          .append("\"calScript\":\"").append(escapeJson(calScript)).append("\",")
          .append("\"freeBytes\":").append(freeBytes).append(",")
          .append("\"totalBytes\":").append(totalBytes).append(",")
          .append("\"calStage\":").append(calStage).append(",")
          .append("\"calStatus\":\"").append(escapeJson(calStatus)).append("\",")
          .append("\"rpm\":").append(Double.isNaN(rpm) ? -1 : Math.round(rpm)).append(",")
          .append("\"battVolts\":").append(Double.isNaN(batt) ? -1.0 : (Math.round(batt * 10.0) / 10.0)).append(",")
          .append("\"tunes\":[");

        Ds1State.DirEntry[] entries = (d != null) ? d.getDirEntries() : null;
        int outCount = 0;
        for (int i = 0; entries != null && i < entries.length; i++) {
            Ds1State.DirEntry e = entries[i];
            if (e == null || e.path == null) continue;
            String lp = e.path.toLowerCase();
            if ((!lp.endsWith(".bin") && !lp.endsWith(".ben")) || lp.endsWith("_stock.bin")) continue;
            if (outCount > 0) sb.append(',');
            sb.append("{")
              .append("\"path\":\"").append(escapeJson(e.path)).append("\",")
              .append("\"size\":").append(e.size).append(",")
              .append("\"info\":\"").append(escapeJson(e.info != null ? e.info : "")).append("\"")
              .append("}");
            outCount++;
        }
        sb.append("]}");
        return sb.toString();
    }

    private void handleTuneUploadPost(Socket client, InputStream in, OutputStream out,
                                      long contentLength, String xFileName, String query) throws IOException {
        try { client.setSoTimeout(25000); } catch (Throwable ignored) {}
        String rawName = extractQueryParam(query, "filename");
        if (rawName == null || rawName.trim().length() == 0) rawName = xFileName;
        String safeName = sanitizeFileName(rawName != null ? rawName.trim() : "");
        String lowName = (safeName != null) ? safeName.toLowerCase() : "";
        if (safeName == null || (!lowName.endsWith(".bin") && !lowName.endsWith(".ben"))) {
            drainUpTo(in, contentLength, 16384L);
            writeSimpleJson(out, 400, "Bad Request", false, "Only safe .bin or .ben tune filenames allowed");
            return;
        }
        int maxBytes = 2 * 1024 * 1024;
        if (contentLength < 1L || contentLength > maxBytes) {
            drainUpTo(in, contentLength, 16384L);
            writeSimpleJson(out, 400, "Bad Request", false, "Tune size out of bounds (max 2 MB)");
            return;
        }
        Ds1State d = this.ds1State;
        if (d == null || !d.isWsConnected()) {
            drainUpTo(in, contentLength, 16384L);
            writeSimpleJson(out, 503, "Service Unavailable", false, "Connect DS1 before uploading tunes");
            return;
        }
        synchronized (tuneUploadLock) {
            if (tuneUploadBusy) {
                drainUpTo(in, contentLength, 16384L);
                writeSimpleJson(out, 503, "Service Unavailable", false, "Another tune upload is already running");
                return;
            }
            tuneUploadBusy = true;
        }
        try {
            byte[] raw;
            try {
                raw = readFixedBody(in, (int) contentLength);
            } catch (OutOfMemoryError oom) {
                drainUpTo(in, contentLength, 16384L);
                writeSimpleJson(out, 503, "Service Unavailable", false, "MMI memory busy - retry upload");
                return;
            }
            String fileInfo = extractQueryParam(query, "fileinfo");
            if (fileInfo == null) fileInfo = "";
            String msg = d.uploadTuneFileToDs1(safeName, fileInfo, raw);
            boolean ok = msg != null && msg.startsWith("Uploaded ");
            writeSimpleJson(out, ok ? 200 : 400, ok ? "OK" : "Bad Request", ok, msg != null ? msg : "Upload failed");
        } finally {
            synchronized (tuneUploadLock) {
                tuneUploadBusy = false;
            }
        }
    }

    private void writeSimpleJson(OutputStream out, int code, String reason, boolean ok, String msg) throws IOException {
        StringBuffer sb = new StringBuffer();
        sb.append("{\"ok\":").append(ok ? "true" : "false")
          .append(",\"msg\":\"").append(escapeJson(msg)).append("\"}");
        byte[] data = utf8Bytes(sb.toString());
        writeHeaders(out, code, reason, "application/json; charset=utf-8", data.length, null);
        out.write(data);
        out.flush();
    }

    private String buildTunesHtml() {
        StringBuffer sb = new StringBuffer();
        sb.append("<!doctype html><html><head><meta charset='utf-8'>")
          .append("<meta name='viewport' content='width=device-width,initial-scale=1'>")
          .append(WEB_HEAD_ICONS)
          .append("<title>A8 D4 MMI &middot; DS1 Tune Upload &amp; Flash Status</title>")
          .append("<style>")
          .append("*{box-sizing:border-box}body{margin:0;background:#0a0c10;color:#e8eaee;font-family:-apple-system,Segoe UI,Roboto,sans-serif;padding:16px;max-width:680px;margin:auto}")
          .append("h2{margin:0 0 4px;color:#fff;font-size:20px}p.sub{margin:0 0 12px;color:#9ca3af;font-size:12px}")
          .append(".sec{background:#12161f;border:1px solid #262b36;border-radius:9px;padding:12px;margin-bottom:11px}")
          .append(".lbl{font-size:11px;font-weight:700;color:#9ca3af;text-transform:uppercase;letter-spacing:.7px;margin-bottom:8px}")
          .append(".row{display:flex;justify-content:space-between;padding:4px 0;font-size:13px;border-bottom:1px solid #1e2430}")
          .append(".row b{color:#fff}.warn{background:#2b090c;border:1px solid #dc2626;border-radius:7px;padding:9px 11px;font-size:12px;color:#fecaca;margin-bottom:11px}")
          .append("label.pick{display:block;text-align:center;padding:12px;background:#1f2937;border:1px dashed #4b5563;border-radius:6px;font-weight:600;font-size:13px;cursor:pointer}")
          .append("input[type=file]{display:none}input[type=text]{width:100%;margin-top:9px;padding:9px 10px;background:#0b0e14;border:1px solid #374151;border-radius:6px;color:#fff;font-size:13px}")
          .append("button.go{width:100%;margin-top:10px;padding:11px;background:#991b1b;color:#fff;border:1px solid #ef4444;border-radius:6px;font-size:14px;font-weight:700;cursor:pointer}")
          .append("button.go:disabled{opacity:.45;cursor:not-allowed}")
          .append(".bar{height:9px;background:#090b10;border-radius:5px;overflow:hidden;margin-top:10px;border:1px solid #2b313e}")
          .append(".fill{height:100%;width:0%;background:#ef4444;transition:width .15s}")
          .append("#stMsg{margin-top:8px;font-size:12px;color:#93c5fd}.tune{padding:7px 0;border-bottom:1px solid #1e2430;font-size:13px}")
          .append(".nav{display:flex;flex-wrap:wrap;gap:6px 10px;margin:18px 0 8px;padding-top:12px;border-top:1px solid #1e2430;font-size:13px;color:#4b5563}")
          .append("a.back{color:#93c5fd;text-decoration:none;font-size:13px}")
          .append("</style></head><body>")
          .append("<h2>DS1 Tune Manager &amp; Upload (/tunes)</h2>")
          .append("<p class='sub'>Upload custom .bin/.ben calibration files directly to DS1 storage over Wi-Fi.</p>")
          .append("<div class='warn'><b>Calibration Flash Only:</b> Full flash &amp; Stock flash remain in the DS1 Web UI for maximum safety. Start calibration flashes directly from MMI &rarr; Tools &rarr; Tune Manager with Ignition ON / Engine OFF (&ge;11.2V, 12V+ rec).</div>")
          .append("<div class='sec'><div class='lbl'>DS1 Live Status</div><div id='stRows'>Loading...</div></div>")
          .append("<div class='sec'><div class='lbl'>Upload Tune to DS1 (.bin / .ben)</div>")
          .append("<label class='pick' id='pickLbl'>Select .bin or .ben tune file<input id='tuneFile' type='file' accept='.bin,.ben'></label>")
          .append("<input id='tuneInfo' type='text' maxlength='120' placeholder='Optional file note (e.g. E40 v7 Cal)'>")
          .append("<button class='go' id='upBtn' type='button' disabled>Upload to DS1</button>")
          .append("<div class='bar'><div class='fill' id='pFill'></div></div>")
          .append("<div id='stMsg'>Select a .bin or .ben file from phone storage.</div></div>")
          .append("<div class='sec'><div class='lbl'>Tunes On DS1 (Calibration Candidates)</div><div id='tuneList'>Loading...</div></div>")
          .append("<div class='nav'><a class='back' href='/MMI'>&larr; /MMI Portal</a><span>|</span><a class='back' href='/logs'>DS1 Logs</a><span>|</span><a class='back' href='/update'>Wi-Fi Update</a><span>|</span><a class='back' href='/diag'>Diagnostics</a></div>")
          .append("<script>")
          .append("var fEl=document.getElementById('tuneFile'),lbl=document.getElementById('pickLbl'),infoEl=document.getElementById('tuneInfo'),btn=document.getElementById('upBtn'),msg=document.getElementById('stMsg'),fill=document.getElementById('pFill'),sel=null;")
          .append("function fmtKb(b){return b>0?(Math.max(1,Math.round(b/1024))+' KB'):'--';}")
          .append("function fmtSpiKb(v,tot){if(!(v>=0))return '--';var k=(tot>0&&tot<=65536)?Math.round(v):Math.round(v/1024);return k+' KB';}")
          .append("function esc(s){return String(s==null?'':s).replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/\"/g,'&quot;');}")
          .append("function refreshState(){fetch('/tunes/state').then(function(r){return r.json();}).then(function(d){")
          .append("document.getElementById('stRows').innerHTML=")
          .append("'<div class=\"row\"><span>DS1 Connection</span><b>'+(d.connected?('Connected ('+esc(d.activeHost||'DS1')+')'):'Disconnected')+'</b></div>'")
          .append("+'<div class=\"row\"><span>Active ECU Flash</span><b>'+esc(d.activeFlash||'Unknown')+'</b></div>'")
          .append("+'<div class=\"row\"><span>Cal Flash Script</span><b>'+esc(d.calScript||'Not discovered yet')+'</b></div>'")
          .append("+'<div class=\"row\"><span>DS1 Free Space</span><b>'+fmtSpiKb(d.freeBytes,d.totalBytes)+' / '+fmtSpiKb(d.totalBytes,d.totalBytes)+'</b></div>';")
          .append("var tl=document.getElementById('tuneList'),ts=d.tunes||[];")
          .append("if(!ts.length){tl.innerHTML='<div style=\"color:#9ca3af;font-size:12px\">No .bin/.ben tune files found (connect DS1 or refresh DIR on MMI).</div>';}else{")
          .append("tl.innerHTML=ts.map(function(t){return '<div class=\"tune\"><b>'+esc(t.path)+'</b> <span style=\"color:#9ca3af\">('+fmtKb(t.size)+')</span>'+(t.info?'<div style=\"color:#9ca3af;font-size:11px\">'+esc(t.info)+'</div>':'')+'</div>';}).join('');}")
          .append("}).catch(function(){msg.style.color='#fca5a5';msg.textContent='Failed to load DS1 tune state';});}")
          .append("fEl.onchange=function(){var f=fEl.files&&fEl.files[0];if(!f){sel=null;btn.disabled=true;return;}")
          .append("var low=f.name.toLowerCase();if(!low.endsWith('.bin')&&!low.endsWith('.ben')){sel=null;btn.disabled=true;msg.style.color='#fca5a5';msg.textContent='Rejected: only .bin or .ben tune files allowed.';return;}")
          .append("sel=f;btn.disabled=false;lbl.textContent='Selected: '+f.name+' ('+Math.round(f.size/1024)+' KB)';msg.style.color='#86efac';msg.textContent='Ready to upload to DS1.';};")
          .append("btn.onclick=function(){if(!sel)return;btn.disabled=true;fill.style.width='0%';msg.style.color='#fde047';msg.textContent='Uploading to DS1...';")
          .append("var xhr=new XMLHttpRequest();xhr.open('POST','/tunes/upload?filename='+encodeURIComponent(sel.name)+'&fileinfo='+encodeURIComponent(infoEl.value||''),true);")
          .append("xhr.setRequestHeader('X-File-Name',sel.name);xhr.setRequestHeader('Content-Type','application/octet-stream');")
          .append("xhr.upload.onprogress=function(e){if(e.lengthComputable)fill.style.width=Math.round((e.loaded/e.total)*100)+'%';};")
          .append("xhr.onload=function(){btn.disabled=false;try{var res=JSON.parse(xhr.responseText);msg.style.color=res.ok?'#86efac':'#fca5a5';msg.textContent=res.msg;if(res.ok)refreshState();}catch(e){msg.style.color='#fca5a5';msg.textContent=xhr.responseText||('HTTP '+xhr.status);}};")
          .append("xhr.onerror=function(){btn.disabled=false;msg.style.color='#fca5a5';msg.textContent='Upload failed (network error).';};")
          .append("xhr.send(sel);};")
          .append("refreshState();")
          .append("</script></body></html>");
        return sb.toString();
    }
}
