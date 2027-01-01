package com.a8d4.ds1;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Calendar;
import java.util.Vector;

/**
 * Datazap-compatible CSV datalogger for A8 D4 MMI 3G+ SD / local storage.
 * Java 1.4 / IBM J9 2.3 compatible.
 */
public final class Ds1Logger {
    public static final class LogEntry {
        public String fileName;
        public String fullPath;
        public long rows;
        public long bytes;
        public long durationSec;
    }

    public static final long MAX_ROWS_PER_FILE = 10800L; // 3 minutes @ up to ~60-90 Hz default rolling cap
    public static final int SEGMENT_ROWS = 2700;   // 30 seconds @ ~90 Hz (or 30s wall clock @ 20 Hz) per RAM segment
    public static final int MAX_SEGMENTS = 7;      // default 3 min: 3*2 + 1 30-second segments
    public static final int MAX_LOG_FILES = 20;
    public static final String TMP_STAGING_DIR = "/tmp/ds1gauges_stage";
    public static final String SHMEM_STAGING_DIR = "/dev/shmem/ds1gauges_stage";
    public static final String SHMEM_FLAT_DIR = "/dev/shmem";
    public static final long MAX_RAM_STAGING_BYTES = 4L * 1024L * 1024L;
    public static final long AUTO_WOT_DELAY_MS = 15000L;
    public static final long AUTO_WOT_MIN_MS = 300L;
    public static final double AUTO_WOT_PEDAL_PCT = 90.0;
    public static final double WOT_RATE_BOOST_PEDAL_PCT = 85.0;
    public static final int RING_CAPACITY = 512 * 1024;

    private static final class SegmentInfo {
        File file;
        long rows;
        long bytes;
        long startWallMs;
    }

    private final Ds1Config config;
    private final Vector history = new Vector();
    private volatile boolean active = false;
    private volatile boolean paused = false;
    private volatile boolean writerReady = false;
    private volatile boolean savedToCsv = false;
    private volatile String currentFile = "";
    private volatile String lastError = "";
    private long rows = 0L;
    private long bytes = 0L;
    private long droppedRows = 0L;
    private volatile long lastExportedRows = 0L;
    private volatile long lastExportDurationMs = 0L;
    private volatile long startedAtMs = 0L;

    private static final long REMOUNT_COOLDOWN_MS = 10000L;
    private static final long START_RETRY_MIN_MS = 3000L;
    private static final long START_RETRY_MAX_MS = 30000L;
    private static final long WRITABLE_CACHE_TTL_MS = 30000L;
    private static final long TOOLS_ROOTS_CACHE_TTL_MS = 30000L;
    private static final long FREE_BYTES_CACHE_TTL_MS = 60000L;
    private static final long FREE_BYTES_CACHE_MIN_SAFE = 64L * 1024L * 1024L;
    private static final Object freeBytesCacheLock = new Object();
    private static String cachedFreeBytesPath = null;
    private static long cachedFreeBytesVal = -1L;
    private static long cachedFreeBytesAtMs = 0L;
    private static final java.util.Hashtable lastRemountAttempts = new java.util.Hashtable();
    private static final boolean IS_QNX = new File("/bin/ksh").isFile();

    // Lock hierarchy (strictly outer -> inner): exportLock -> this -> ringLock
    private BufferedOutputStream outStream;
    private volatile Ds1Protocol.Channel[] activeCols;
    private String activeEcuInfo = "";
    private String headerStatusLine = "DS1 firmware:unknown,,VAG MED17_1_1,Unknown,Last flash:Pending VER";
    private String activeColHeader = "";
    private String activeHeader = "";
    private volatile String stagingKind = "Pending";
    private volatile boolean usingRamStaging = false;
    private long ramStagingByteLimit = MAX_RAM_STAGING_BYTES;
    private File sessionDir;
    private File stagingDir;
    private File stagingDirOverride = null;
    private final Vector segments = new Vector();
    private final Vector deferredDeleteFiles = new Vector();
    private SegmentInfo activeSeg;
    private int nextSegSeq = 0;
    private int segmentRowLimit = SEGMENT_ROWS;
    private int maxSegmentCount = MAX_SEGMENTS;
    private boolean testWindowOverride = false;
    private File finalizedFile;
    private long lastStartAttemptMs = 0L;
    private long nextStartRetryDelayMs = START_RETRY_MIN_MS;
    private byte[] lastRaster2;
    private boolean seenRaster2;
    private boolean r2Fresh;
    private long lastRowStampMs = -1L;
    private long lastRawStampMs = -1L;
    private long stampOffsetMs = 0L;
    private long lastRowWallMs = 0L;
    private long wotBoostUntilStampMs = -1L;
    private int pedalColIdx = -1;
    private boolean pedalColChecked = false;
    private long lastFlushMs;
    private final Object autoWotLock = new Object();
    private boolean autoWotInPull = false;
    private long autoWotStartMs = 0L;
    private boolean autoWotArmed = false;
    private long autoWotEndMs = 0L;
    private long lastAutoWotStreamObsMs = 0L;
    private volatile long autoWotTriggeredAtMs = 0L;
    private volatile boolean liveWotActive = false;
    private final StringBuffer rowBuf = new StringBuffer(2048);
    private byte[] rowBytes = new byte[4096];
    private byte[] r2Copy;
    private final Object ringLock = new Object();
    private byte[] ringBytes;
    private int ringHead = 0;
    private int ringTail = 0;
    private int ringUsed = 0;
    private int ringQueuedRows = 0;
    private volatile int sessionEpoch = 0;
    private int producerEpoch = -1;
    private final byte[] drainBuf = new byte[65536];
    private final int[] drainLens = new int[512];
    private Thread writerThread;
    private volatile boolean writerStop = false;
    private volatile long lastWriteMs = 0L;
    private volatile long maxWriteMs = 0L;
    private final Object exportLock = new Object();
    private final Object auxFileLock = new Object();
    private volatile String cachedWritableDir = null;
    private volatile long cachedWritableAtMs = 0L;
    private volatile File cachedToolsDataRoot = null;
    private volatile long cachedToolsRootAtMs = 0L;
    private volatile File[] cachedReadableToolsRoots = null;
    private volatile long cachedReadableToolsRootsAtMs = 0L;
    private volatile String cachedReadableToolsRootsLogDir = null;
    private volatile String cachedDirSummary = "none";
    private volatile String cachedActiveOrResolvedDir = null;
    private volatile boolean exporting = false;

    public Ds1Logger(Ds1Config config) {
        this.config = config;
        cleanupStaleTempFiles();
        scanHistory();
        try {
            Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
                public void run() {
                    cleanupOnShutdown();
                }
            }, "a8d4-log-cleanup"));
        } catch (Throwable ignored) {}
    }

    public synchronized void setRollingWindowForTest(int rowsPerSegment, int maxSegments) {
        this.testWindowOverride = true;
        this.segmentRowLimit = rowsPerSegment < 1 ? 1 : rowsPerSegment;
        this.maxSegmentCount = maxSegments < 1 ? 1 : maxSegments;
    }

    public synchronized void setStagingDirOverrideForTest(File dir) {
        this.stagingDirOverride = dir;
    }

    public synchronized File getStagingDir() {
        return stagingDir;
    }

    public synchronized void setRamStagingForTest(boolean ram) {
        this.usingRamStaging = ram;
    }

    public synchronized void setMaxRamStagingBytesForTest(long limitBytes) {
        this.ramStagingByteLimit = limitBytes;
    }

    public boolean isUsingRamStaging() {
        return usingRamStaging;
    }

    public String getStagingModeSummary() {
        return stagingKind;
    }

    public synchronized String getHeaderStatusLine() {
        return headerStatusLine;
    }

    public synchronized void updateHeaderStatusLine(String statusLine) {
        String norm = normalizeStatusLine(statusLine);
        if (norm.equals(this.headerStatusLine)) return;
        this.headerStatusLine = norm;
        if (this.activeColHeader != null && this.activeColHeader.length() > 0) {
            this.activeHeader = norm + "\r\n" + this.activeColHeader;
        }
    }

    public static final class InternalFileEntry {
        public final String fullPath;
        public final String displayName;
        public final long sizeBytes;
        public InternalFileEntry(String fullPath, String displayName, long sizeBytes) {
            this.fullPath = fullPath;
            this.displayName = displayName;
            this.sizeBytes = sizeBytes;
        }
    }

    private File[] legacyInternalRootsOverride = null;

    public void setLegacyInternalRootsOverrideForTest(File[] roots) {
        this.legacyInternalRootsOverride = roots;
    }

    public long getLastExportDurationMs() {
        return lastExportDurationMs;
    }

    public void invalidateToolsRootsCache() {
        cachedReadableToolsRoots = null;
        cachedReadableToolsRootsAtMs = 0L;
        cachedReadableToolsRootsLogDir = null;
    }

    public static void invalidateFreeBytesCache() {
        synchronized (freeBytesCacheLock) {
            cachedFreeBytesPath = null;
            cachedFreeBytesVal = -1L;
            cachedFreeBytesAtMs = 0L;
        }
    }

    private static boolean isQnxSlotAliasSkipped(String path, boolean hasSd1Primary, boolean hasSd2Primary) {
        if (path == null) return false;
        if (hasSd1Primary && (path.equals("/fs/sd0") || path.startsWith("/fs/sd0/"))) return true;
        if (hasSd2Primary && (path.equals("/fs/sd1") || path.startsWith("/fs/sd1/"))) return true;
        return false;
    }

    public File[] resolveAllReadableToolsRoots() {
        long now = System.currentTimeMillis();
        String curLogDir = (config != null && config.logDir != null) ? config.logDir : "";
        boolean useCache = (candidateDirsOverrideForTest == null);
        if (useCache) {
            File[] cached = cachedReadableToolsRoots;
            if (cached != null
                    && curLogDir.equals(cachedReadableToolsRootsLogDir)
                    && now >= cachedReadableToolsRootsAtMs
                    && (now - cachedReadableToolsRootsAtMs) < TOOLS_ROOTS_CACHE_TTL_MS) {
                return cached;
            }
        }
        Vector dirs = new Vector();
        Vector seenCanon = new Vector();
        Vector seenParents = new Vector();
        boolean hasSd1Primary = false;
        boolean hasSd2Primary = false;

        File cachedRoot = cachedToolsDataRoot;
        if (cachedRoot != null && !isInternalStoragePath(cachedRoot.getPath())) {
            if (addExistingToolsRootUnique(dirs, seenCanon, cachedRoot)) {
                String cp = cachedRoot.getPath();
                if (IS_QNX && useCache) {
                    if (cp.startsWith("/mnt/sdcard10t")) hasSd1Primary = true;
                    if (cp.startsWith("/mnt/sdcard20t")) hasSd2Primary = true;
                }
            }
        }

        Vector logCandidates = new Vector();
        String activeDir = (sessionDir != null && sessionDir.isDirectory()) ? sessionDir.getPath() : null;
        if (activeDir != null && !isInternalStoragePath(activeDir)) addUnique(logCandidates, activeDir);
        String cw = cachedWritableDir;
        if (cw != null && cw.length() > 0 && !isInternalStoragePath(cw)) addUnique(logCandidates, cw);
        String ca = cachedActiveOrResolvedDir;
        if (ca != null && ca.length() > 0 && !isInternalStoragePath(ca)) addUnique(logCandidates, ca);
        String[] candidates = collectCandidateLogDirs(true);
        for (int i = 0; i < candidates.length; i++) {
            if (!isInternalStoragePath(candidates[i])) addUnique(logCandidates, candidates[i]);
        }

        for (int i = 0; i < logCandidates.size(); i++) {
            String cp = (String) logCandidates.elementAt(i);
            if (cp == null || cp.length() == 0 || isInternalStoragePath(cp)) continue;
            if (IS_QNX && useCache && isQnxSlotAliasSkipped(cp, hasSd1Primary, hasSd2Primary)) continue;
            File d = new File(cp);
            boolean dExists = d.isDirectory();
            if (dExists && IS_QNX && useCache) {
                if (cp.startsWith("/mnt/sdcard10t")) hasSd1Primary = true;
                if (cp.startsWith("/mnt/sdcard20t")) hasSd2Primary = true;
            }
            File parent = d.getParentFile();
            if (parent != null && !isInternalStoragePath(parent.getPath())) {
                String pPath = parent.getPath();
                if (!(IS_QNX && useCache && isQnxSlotAliasSkipped(pPath, hasSd1Primary, hasSd2Primary))) {
                    String pKey = pPath.toLowerCase();
                    if (!seenParents.contains(pKey)) {
                        seenParents.addElement(pKey);
                        if (parent.isDirectory()) {
                            boolean foundLower = addExistingToolsRootUnique(dirs, seenCanon, new File(parent, "ds1_tools"));
                            boolean foundUpper = false;
                            if (!foundLower) {
                                foundUpper = addExistingToolsRootUnique(dirs, seenCanon, new File(parent, "DS1_tools"));
                            }
                            if ((foundLower || foundUpper) && IS_QNX && useCache) {
                                if (pPath.startsWith("/mnt/sdcard10t")) hasSd1Primary = true;
                                if (pPath.startsWith("/mnt/sdcard20t")) hasSd2Primary = true;
                            }
                        }
                    }
                }
            }
            if (dExists) {
                addExistingToolsRootUnique(dirs, seenCanon, new File(d, "ds1_tools"));
            }
        }
        File[] res = new File[dirs.size()];
        dirs.copyInto(res);
        if (useCache) {
            cachedReadableToolsRoots = res;
            cachedReadableToolsRootsAtMs = System.currentTimeMillis();
            cachedReadableToolsRootsLogDir = curLogDir;
        }
        return res;
    }

    private static boolean addExistingToolsRootUnique(Vector out, Vector seenCanon, File dir) {
        if (dir == null || isInternalStoragePath(dir.getPath()) || !dir.isDirectory()) return false;
        String canon;
        try { canon = dir.getCanonicalPath(); } catch (Throwable ignored) { canon = dir.getAbsolutePath(); }
        String canonKey = canon.toLowerCase();
        if (!seenCanon.contains(canonKey)) {
            seenCanon.addElement(canonKey);
            out.addElement(dir);
        }
        return true;
    }

    public File getToolsDataRootDir() {
        long now = System.currentTimeMillis();
        File cachedRoot = cachedToolsDataRoot;
        if (cachedRoot != null && cachedWritableDir != null && (now - cachedToolsRootAtMs) < WRITABLE_CACHE_TTL_MS) {
            return cachedRoot;
        }
        String dir = resolveWritableLogDir();
        if (dir == null) dir = getActiveOrResolvedDirPath();
        if (dir != null && isAllowedSdWritePath(dir)) {
            File d = new File(dir);
            File parent = d.getParentFile();
            File resolved = null;
            if (parent != null && parent.isDirectory() && new File(parent, "ds1_tools").isDirectory()) {
                resolved = new File(parent, "ds1_tools");
            } else if (parent != null && parent.isDirectory() && (parent.canWrite() || canProbeWriteDirect(parent))) {
                resolved = new File(parent, "ds1_tools");
            } else if (d.canWrite() || canProbeWriteDirect(d)) {
                resolved = new File(d, "ds1_tools");
            } else if (parent != null && parent.isDirectory()) {
                resolved = new File(parent, "ds1_tools");
            } else {
                resolved = new File(d, "ds1_tools");
            }
            if (resolved != null) {
                cachedToolsDataRoot = resolved;
                cachedToolsRootAtMs = now;
            }
            return resolved;
        }
        File[] existing = resolveAllReadableToolsRoots();
        if (existing.length > 0) {
            // Do not cache as writable root; still enables read-only access when SD is RO
            return existing[0];
        }
        return null;
    }

    public void setLiveWotActive(boolean wot) {
        this.liveWotActive = wot;
    }

    private int effectiveMaxSegments() {
        if (testWindowOverride) return maxSegmentCount;
        int mins = Ds1Config.validLogMinutes(config != null ? config.logMinutes : 3);
        return (mins * 2) + 1;
    }

    private void trimExcessSegments() {
        if (exporting) return;
        int limit = effectiveMaxSegments();
        while (segments.size() > limit) {
            SegmentInfo old = (SegmentInfo) segments.elementAt(0);
            segments.removeElementAt(0);
            if (old != null) {
                synchronized (ringLock) {
                    rows = Math.max(0L, rows - old.rows);
                    bytes = Math.max(0L, bytes - old.bytes);
                }
                if (old.file != null && old.file.exists()) {
                    try { old.file.delete(); } catch (Throwable ignored) {}
                }
            }
        }
        if (usingRamStaging && ramStagingByteLimit > 0L && segments.size() > 2) {
            long totalSegBytes = 0L;
            for (int i = 0; i < segments.size(); i++) {
                SegmentInfo s = (SegmentInfo) segments.elementAt(i);
                if (s != null) totalSegBytes += s.bytes;
            }
            while (segments.size() > 2 && totalSegBytes > ramStagingByteLimit) {
                SegmentInfo old = (SegmentInfo) segments.elementAt(0);
                segments.removeElementAt(0);
                if (old != null) {
                    totalSegBytes = Math.max(0L, totalSegBytes - old.bytes);
                    synchronized (ringLock) {
                        rows = Math.max(0L, rows - old.rows);
                        bytes = Math.max(0L, bytes - old.bytes);
                    }
                    if (old.file != null && old.file.exists()) {
                        try { old.file.delete(); } catch (Throwable ignored) {}
                    }
                }
            }
        }
    }

    public synchronized void applyRollingConfig() {
        trimExcessSegments();
    }

    public boolean isAutoWotPending() {
        synchronized (autoWotLock) {
            if (exporting || autoWotInPull || autoWotArmed) return true;
            long trigAt = autoWotTriggeredAtMs;
            return trigAt > 0L && (System.currentTimeMillis() - trigAt) < 2000L;
        }
    }

    public void cancelPendingAutoWot() {
        cancelPendingAutoWot(null);
    }

    public void cancelPendingAutoWot(String reason) {
        boolean wasPending;
        synchronized (autoWotLock) {
            wasPending = (autoWotInPull || autoWotArmed);
            autoWotInPull = false;
            autoWotStartMs = 0L;
            autoWotArmed = false;
            autoWotEndMs = 0L;
            autoWotTriggeredAtMs = 0L;
            lastAutoWotStreamObsMs = 0L;
        }
        if (wasPending && reason != null && reason.length() > 0) {
            Ds1DiagLog.appendGlobalEvent("AUTO_WOT_CANCEL reason=" + reason);
        }
    }

    private boolean updateAutoWotStateLocked(boolean isWot, long nowMs) {
        if (isWot) {
            if (!autoWotInPull) {
                autoWotInPull = true;
                autoWotStartMs = nowMs;
                autoWotEndMs = 0L;
            } else if (nowMs < autoWotStartMs) {
                autoWotStartMs = nowMs;
            }
            if (!autoWotArmed && (nowMs - autoWotStartMs) >= AUTO_WOT_MIN_MS) {
                autoWotArmed = true;
                return true;
            }
            return false;
        }
        if (autoWotInPull) {
            autoWotInPull = false;
            if (autoWotArmed) {
                autoWotEndMs = nowMs;
            }
        } else if (autoWotArmed && autoWotEndMs > 0L && nowMs < autoWotEndMs) {
            autoWotEndMs = nowMs;
        }
        return false;
    }

    /** Feeds 100 Hz streaming pedal samples so bg-sampler jitter/SD stalls cannot miss a WOT pull. */
    public void observeAutoWotPedal(double pedalPct, long nowMs) {
        boolean isWot = !Double.isNaN(pedalPct) && pedalPct >= AUTO_WOT_PEDAL_PCT;
        liveWotActive = isWot;
        if (config == null || !Ds1Config.LOG_SAVE_AUTO_WOT.equals(config.logSaveMode)) {
            cancelPendingAutoWot("MODE_OFF");
            return;
        }
        if (!active || paused) {
            return;
        }
        boolean armedNow;
        synchronized (autoWotLock) {
            lastAutoWotStreamObsMs = nowMs;
            armedNow = updateAutoWotStateLocked(isWot, nowMs);
        }
        if (armedNow) {
            Ds1DiagLog.appendGlobalEvent("AUTO_WOT_ARM rows=" + getRows());
        }
    }

    /**
     * Evaluates WOT auto-save readiness without blocking caller on file copy.
     * Arms after sustained WOT (>= 300ms), resets timer if another WOT begins before 15s,
     * and stays armed if an earlier export is still in flight so back-to-back pulls are never dropped.
     */
    public boolean pollAutoWotTrigger(double pedalPct, long nowMs) {
        return pollAutoWotTrigger(pedalPct, nowMs, false);
    }

    public boolean pollAutoWotTrigger(double pedalPct, long nowMs, boolean externalExportBusy) {
        boolean isWot = !Double.isNaN(pedalPct) && pedalPct >= AUTO_WOT_PEDAL_PCT;
        if (config == null || !Ds1Config.LOG_SAVE_AUTO_WOT.equals(config.logSaveMode) || !active || paused) {
            liveWotActive = isWot;
            cancelPendingAutoWot(paused ? "PAUSED" : (!active ? "INACTIVE" : "MANUAL_MODE"));
            return false;
        }
        boolean armedNow = false;
        boolean fired = false;
        long fireRows = 0L;
        synchronized (autoWotLock) {
            boolean streamFresh = (lastAutoWotStreamObsMs > 0L && nowMs >= lastAutoWotStreamObsMs
                    && (nowMs - lastAutoWotStreamObsMs) < 500L);
            if (!streamFresh) {
                liveWotActive = isWot;
                armedNow = updateAutoWotStateLocked(isWot, nowMs);
            }
            if ((streamFresh || !isWot) && !autoWotInPull && autoWotArmed && autoWotEndMs > 0L) {
                if (nowMs < autoWotEndMs) {
                    autoWotEndMs = nowMs;
                }
                if ((nowMs - autoWotEndMs) >= AUTO_WOT_DELAY_MS && !exporting && !externalExportBusy) {
                    autoWotArmed = false;
                    autoWotEndMs = 0L;
                    long r = getRows();
                    if (r > 0L) {
                        autoWotTriggeredAtMs = System.currentTimeMillis();
                        fired = true;
                        fireRows = r;
                    }
                }
            }
        }
        if (armedNow) {
            Ds1DiagLog.appendGlobalEvent("AUTO_WOT_ARM rows=" + getRows());
        }
        if (fired) {
            Ds1DiagLog.appendGlobalEvent("AUTO_WOT_FIRE rows=" + fireRows);
        }
        return fired;
    }

    /**
     * Polls WOT auto-save state synchronously (used by CLI/self-tests); UI background thread
     * uses pollAutoWotTrigger() + async export thread.
     */
    public String pollAutoWotSave(double pedalPct, long nowMs) {
        if (pollAutoWotTrigger(pedalPct, nowMs)) {
            return saveAutoWotCsv();
        }
        return null;
    }

    public void cleanupStaleTempFiles() {
        String[] candidates = collectCandidateLogDirs(true);
        for (int i = 0; i < candidates.length; i++) {
            File d = new File(candidates[i]);
            if (d.isDirectory()) {
                deleteStaleTempFilesInDir(d);
            }
        }
        if (IS_QNX) {
            File tmpStage = new File(TMP_STAGING_DIR);
            if (tmpStage.isDirectory()) deleteStaleTempFilesInDir(tmpStage);
            File shmemStage = new File(SHMEM_STAGING_DIR);
            if (shmemStage.isDirectory()) deleteStaleTempFilesInDir(shmemStage);
            File shmemFlat = new File(SHMEM_FLAT_DIR);
            if (shmemFlat.isDirectory()) deleteStaleTempFilesInDir(shmemFlat);
            File hddStage = new File("/mnt/mediadisk/ds1gauges/.staging");
            if (hddStage.isDirectory()) deleteStaleTempFilesInDir(hddStage);
        }
        if (stagingDirOverride != null && stagingDirOverride.isDirectory()) {
            deleteStaleTempFilesInDir(stagingDirOverride);
        }
    }

    public void cleanupOnShutdown() {
        Thread wt;
        synchronized (ringLock) {
            writerStop = true;
            active = false;
            writerReady = false;
            sessionEpoch++;
            wt = writerThread;
            ringLock.notifyAll();
        }
        if (wt != null && wt != Thread.currentThread()) {
            try { wt.join(1500L); } catch (InterruptedException ignored) {}
        }
        synchronized (exportLock) {
            synchronized (this) {
                cancelPendingAutoWot();
                closeQuietly();
                synchronized (ringLock) {
                    ringHead = 0;
                    ringTail = 0;
                    ringUsed = 0;
                    ringQueuedRows = 0;
                    rows = 0L;
                    bytes = 0L;
                    writerThread = null;
                }
                deleteTrackedSegments();
                deleteDeferredFilesLocked();
                if (sessionDir != null) {
                    File tmpOut = new File(sessionDir, "ds1_export.tmp");
                    if (tmpOut.exists()) {
                        try { tmpOut.delete(); } catch (Throwable ignored) {}
                    }
                    File legacyTmp = new File(sessionDir, ".ds1_export.tmp");
                    if (legacyTmp.exists()) {
                        try { legacyTmp.delete(); } catch (Throwable ignored) {}
                    }
                }
                if (stagingDir != null) {
                    deleteStaleTempFilesInDir(stagingDir);
                }
                activeSeg = null;
                active = false;
                writerReady = false;
            }
        }
    }

    private void deleteTrackedSegments() {
        for (int i = 0; i < segments.size(); i++) {
            SegmentInfo seg = (SegmentInfo) segments.elementAt(i);
            if (seg != null && seg.file != null && seg.file.exists()) {
                try { seg.file.delete(); } catch (Throwable ignored) {}
            }
        }
        segments.removeAllElements();
    }

    private void deleteDeferredFilesLocked() {
        for (int i = 0; i < deferredDeleteFiles.size(); i++) {
            File f = (File) deferredDeleteFiles.elementAt(i);
            if (f != null && f.exists()) {
                try { f.delete(); } catch (Throwable ignored) {}
            }
        }
        deferredDeleteFiles.removeAllElements();
    }

    public static boolean isTempLogFile(String name) {
        if (name == null) return false;
        if (".ds1_session.tmp".equals(name) || ".ds1_export.tmp".equals(name)
                || "ds1_export.tmp".equals(name) || ".ds1_write_probe".equals(name)
                || "ds1_write_probe.tmp".equals(name)) {
            return true;
        }
        if (name.startsWith("DTC_") && name.endsWith(".txt.tmp")) return true;
        return (name.startsWith(".ds1_seg_") || name.startsWith("ds1_seg_")) && name.endsWith(".tmp");
    }

    private static void deleteStaleTempFilesInDir(File dir) {
        try {
            String[] list = dir.list();
            for (int i = 0; list != null && i < list.length; i++) {
                if (!isTempLogFile(list[i])) continue;
                File f = new File(dir, list[i]);
                if (f.isFile()) {
                    try { f.delete(); } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
    }

    public boolean isActive() { return active && !paused; }
    public boolean isPaused() { return paused; }
    public boolean isExporting() { return exporting; }
    public boolean hasSavedCsv() { return savedToCsv && finalizedFile != null; }
    public String getCurrentFile() { return currentFile; }
    public String getLastError() { return lastError; }
    public long getRows() { synchronized (ringLock) { return rows; } }
    public long getBytes() { synchronized (ringLock) { return bytes; } }
    public long getDroppedRows() { synchronized (ringLock) { return droppedRows; } }
    public long getLastExportedRows() { return lastExportedRows; }
    public long getLastWriteMs() { return lastWriteMs; }
    public long getMaxWriteMs() { return maxWriteMs; }

    /** Resets displayed row/byte counters and clears unsaved staging without erasing saved CSV files. */
    public void resetRowCounter() {
        resetSession(false);
    }

    /** Fast unlocked check on the hot DS1 receive path; acquires this only when starting/resuming. */
    public boolean ensureRecording(Ds1Protocol.Channel[] layout, String ecuInfo) {
        if (layout == null || layout.length == 0) return false;
        if (active && !paused && layout == activeCols && writerReady) return true;
        return ensureRecordingSlow(layout, ecuInfo);
    }

    public static boolean sameChannelLayout(Ds1Protocol.Channel[] a, Ds1Protocol.Channel[] b) {
        if (a == b) return true;
        if (a == null || b == null || a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) {
            Ds1Protocol.Channel ca = a[i];
            Ds1Protocol.Channel cb = b[i];
            if (ca == cb) continue;
            if (ca == null || cb == null) return false;
            if (ca.raster != cb.raster || ca.offset != cb.offset || ca.size != cb.size
                    || ca.mask != cb.mask || ca.shift != cb.shift || ca.signed != cb.signed
                    || ca.scale != cb.scale || ca.add != cb.add) {
                return false;
            }
            if (ca.var == null ? cb.var != null : !ca.var.equals(cb.var)) return false;
        }
        return true;
    }

    private synchronized boolean ensureRecordingSlow(Ds1Protocol.Channel[] layout, String ecuInfo) {
        if (layout == null || layout.length == 0) return false;
        if (active) {
            if (layout != activeCols) {
                if (sameChannelLayout(layout, activeCols)) {
                    activeCols = layout;
                } else {
                    resetSessionLocked(false);
                    return startInternal(layout, ecuInfo, false);
                }
            }
            if (paused || outStream == null || !writerReady) {
                return resumeWriter(ecuInfo);
            }
            return true;
        }
        long now = System.currentTimeMillis();
        if (now - lastStartAttemptMs < nextStartRetryDelayMs) return false;
        boolean ok = startInternal(layout, ecuInfo, false);
        if (ok) {
            nextStartRetryDelayMs = START_RETRY_MIN_MS;
        } else {
            nextStartRetryDelayMs = (nextStartRetryDelayMs < 10000L) ? 10000L : START_RETRY_MAX_MS;
        }
        return ok;
    }

    public synchronized boolean start(Ds1Protocol.Channel[] layout, String ecuInfo) {
        return startInternal(layout, ecuInfo, true);
    }

    private boolean startInternal(Ds1Protocol.Channel[] layout, String ecuInfo, boolean allowRemount) {
        if (active && layout == activeCols) {
            return resumeWriter(ecuInfo);
        }
        if (layout == null || layout.length == 0) {
            lastError = "No DS1 channel layout yet";
            return false;
        }
        lastStartAttemptMs = System.currentTimeMillis();
        lastError = "";
        String dirPath = resolveWritableDir(allowRemount);
        if (dirPath == null) {
            if (lastError == null || lastError.length() == 0) {
                lastError = "No writable SD or local log folder";
            }
            refreshCachedDirSummaryFromError();
            return false;
        }
        nextStartRetryDelayMs = START_RETRY_MIN_MS;
        try {
            writerReady = false;
            closeQuietly();
            File dir = new File(dirPath);
            File stage = resolveStagingDir(dir);
            if (exporting) {
                for (int i = 0; i < segments.size(); i++) {
                    SegmentInfo seg = (SegmentInfo) segments.elementAt(i);
                    if (seg != null && seg.file != null) deferredDeleteFiles.addElement(seg.file);
                }
                segments.removeAllElements();
            } else {
                deleteTrackedSegments();
                deleteStaleTempFilesInDir(dir);
                if (stage != null && !stage.equals(dir)) {
                    deleteStaleTempFilesInDir(stage);
                }
            }

            nextSegSeq = 0;
            activeEcuInfo = ecuInfo != null ? ecuInfo : "";
            headerStatusLine = normalizeStatusLine(ecuInfo);
            activeColHeader = buildColumnHeader(layout);
            activeHeader = headerStatusLine + "\r\n" + activeColHeader;
            openNextSegment(stage);

            sessionDir = dir;
            stagingDir = stage;
            finalizedFile = null;
            savedToCsv = false;
            activeCols = layout;
            synchronized (ringLock) {
                if (ringBytes == null) {
                    ringBytes = new byte[RING_CAPACITY];
                }
                ringHead = 0;
                ringTail = 0;
                ringUsed = 0;
                ringQueuedRows = 0;
                rows = 0L;
                bytes = 0L;
                droppedRows = 0L;
                sessionEpoch++;
            }
            lastFlushMs = System.currentTimeMillis();
            startedAtMs = lastFlushMs;
            currentFile = "";
            lastError = "";
            ensureWriterThreadLocked();
            paused = false;
            active = true;
            writerReady = true;
            return true;
        } catch (Throwable t) {
            lastError = "Open failed: " + t.getMessage();
            writerReady = false;
            closeQuietly();
            return false;
        }
    }

    private File resolveStagingDir(File exportDir) {
        if (stagingDirOverride != null) {
            if (!stagingDirOverride.exists()) {
                try { stagingDirOverride.mkdirs(); } catch (Throwable ignored) {}
            }
            String ovPath = stagingDirOverride.getPath();
            boolean ovRam = IS_QNX && (ovPath.startsWith("/dev/shmem") || ovPath.startsWith("/tmp"));
            usingRamStaging = ovRam;
            stagingKind = ovRam ? ("RAM (" + ovPath + ")") : "Override";
            return stagingDirOverride;
        }
        if (IS_QNX) {
            // Try direct write probes (skipping File.canWrite() which can return false on QNX /dev/shmem & /tmp)
            File tmpStage = new File(TMP_STAGING_DIR);
            try {
                if (!tmpStage.exists()) tmpStage.mkdirs();
                if (canProbeWriteDirect(tmpStage)) {
                    usingRamStaging = true;
                    stagingKind = "RAM (/tmp)";
                    return tmpStage;
                }
            } catch (Throwable ignored) {}
            File tmpFlat = new File("/tmp");
            try {
                if (canProbeWriteDirect(tmpFlat)) {
                    usingRamStaging = true;
                    stagingKind = "RAM (/tmp)";
                    return tmpFlat;
                }
            } catch (Throwable ignored) {}
            File shmemStage = new File(SHMEM_STAGING_DIR);
            try {
                if (!shmemStage.exists()) shmemStage.mkdirs();
                if (canProbeWriteDirect(shmemStage)) {
                    usingRamStaging = true;
                    stagingKind = "RAM (/dev/shmem)";
                    return shmemStage;
                }
            } catch (Throwable ignored) {}
            File shmemFlat = new File(SHMEM_FLAT_DIR);
            try {
                if (canProbeWriteDirect(shmemFlat)) {
                    usingRamStaging = true;
                    stagingKind = "RAM (/dev/shmem)";
                    return shmemFlat;
                }
            } catch (Throwable ignored) {}
        }
        usingRamStaging = false;
        stagingKind = "SD Card";
        return exportDir;
    }

    private boolean resumeWriter(String ecuInfo) {
        if (ecuInfo != null && ecuInfo.length() > 0) activeEcuInfo = ecuInfo;
        if (outStream == null) {
            if (activeSeg == null || activeSeg.file == null || !activeSeg.file.isFile()) {
                active = false;
                paused = false;
                writerReady = false;
                writerStreamOpen = false;
                return startInternal(activeCols, activeEcuInfo, false);
            }
            try {
                outStream = new BufferedOutputStream(new FileOutputStream(activeSeg.file.getPath(), true), 32768);
                writerStreamOpen = true;
            } catch (Throwable t) {
                writerStreamOpen = false;
                lastError = "Resume failed: " + t.getMessage();
                return false;
            }
        }
        ensureWriterThreadLocked();
        paused = false;
        active = true;
        writerReady = true;
        lastFlushMs = System.currentTimeMillis();
        return true;
    }

    private void openNextSegment(File dir) throws java.io.IOException {
            if (dir != null && !dir.exists()) dir.mkdirs();
            File segFile = new File(dir, ".ds1_seg_" + fourDigits(nextSegSeq++) + ".tmp");
            if (segFile.exists()) segFile.delete();
            try {
                outStream = new BufferedOutputStream(new FileOutputStream(segFile), 32768);
                writerStreamOpen = true;
            } catch (java.io.IOException ioe) {
                writerStreamOpen = false;
                try { if (segFile.exists() && segFile.length() == 0L) segFile.delete(); } catch (Throwable ignored) {}
                throw ioe;
            }
            SegmentInfo seg = new SegmentInfo();
        seg.file = segFile;
        seg.rows = 0L;
        seg.bytes = 0L;
        seg.startWallMs = System.currentTimeMillis();
        segments.addElement(seg);
        activeSeg = seg;
    }

    private void rollToNextSegment() throws java.io.IOException {
        closeQuietly();
        File dir = (stagingDir != null) ? stagingDir : sessionDir;
        openNextSegment(dir);
        trimExcessSegments();
        lastFlushMs = System.currentTimeMillis();
    }

    private static String fourDigits(int n) {
        String s = String.valueOf(n < 0 ? 0 : n);
        while (s.length() < 4) s = "0" + s;
        return s;
    }

    public synchronized void setPaused(boolean p) {
        if (p) {
            cancelPendingAutoWot("PAUSED");
            liveWotActive = false;
            paused = true;
            writerReady = false;
            drainRingToDiskLocked(true);
        } else if (active) {
            resumeWriter(activeEcuInfo);
        }
    }

    /** Flushes & closes open stream on disconnect/release while keeping rows & staging session so reconnect/Save CSV works. */
    public synchronized void stop(String reason) {
        cancelPendingAutoWot("STOP");
        liveWotActive = false;
        writerReady = false;
        if (!active && outStream == null) return;
        drainRingToDiskLocked(true);
        closeQuietly();
        paused = true;
    }

    /** Explicitly saves the active rolling segment buffer into one permanent .csv file. */
    public String saveExplicitCsv() {
        return writeCsvSnapshot(false, true);
    }

    /** Auto-saves the rolling segment buffer to a new timestamped .csv file after WOT completion. */
    public String saveAutoWotCsv() {
        return writeCsvSnapshot(true, false);
    }

    private String writeCsvSnapshot(boolean isAutoWot, boolean markSessionSaved) {
        synchronized (exportLock) {
            long exportStartMs = System.currentTimeMillis();
            lastError = "";
            File dirCopy;
            File dst;
            String hdrCopy;
            File[] snapFiles;
            long snapRowsCount = 0L;
            String alreadySavedPath = null;
            synchronized (this) {
                drainRingToDiskLocked(true);
                long curRows = getRows();
                if (sessionDir == null || segments.size() == 0 || curRows <= 0L) {
                    if (!isAutoWot && savedToCsv && finalizedFile != null && finalizedFile.isFile()) {
                        currentFile = finalizedFile.getPath();
                        alreadySavedPath = currentFile;
                        snapFiles = null;
                        dirCopy = null;
                        dst = null;
                        hdrCopy = null;
                    } else {
                        return null;
                    }
                } else {
                    dirCopy = sessionDir;
                    File stageCopy = (stagingDir != null) ? stagingDir : dirCopy;
                    dst = (!isAutoWot && savedToCsv && finalizedFile != null)
                            ? finalizedFile
                            : nextUniqueCsvFile(dirCopy, isAutoWot);
                    hdrCopy = activeHeader;
                    boolean reopen = (active && !paused && outStream != null);
                    closeQuietly();
                    snapFiles = new File[segments.size()];
                    for (int i = 0; i < snapFiles.length; i++) {
                        SegmentInfo seg = (SegmentInfo) segments.elementAt(i);
                        if (seg != null) {
                            snapFiles[i] = seg.file;
                            snapRowsCount += seg.rows;
                        }
                    }
                    exporting = true;
                    if (reopen) {
                        try {
                            openNextSegment(stageCopy);
                        } catch (Throwable openErr) {
                            lastError = "Reopen failed: " + openErr.getMessage();
                            active = false;
                            writerReady = false;
                            writerStreamOpen = false;
                            synchronized (ringLock) {
                                ringHead = 0;
                                ringTail = 0;
                                ringUsed = 0;
                                ringQueuedRows = 0;
                                ringLock.notifyAll();
                            }
                        }
                    }
                }
            }
            if (snapFiles == null) {
                scanHistory();
                return alreadySavedPath;
            }
            java.io.OutputStream out = null;
            // No leading dot: on QNX fs-dos.so (FAT32), creating a dotfile sets ATTR_HIDDEN,
            // which persists across renameTo() and causes readdir() to expose ".2026-...csv"
            File tmpOut = new File(dirCopy, "ds1_export.tmp");
            String exportedPath = null;
            try {
                long expectedBytes = hdrCopy.length();
                for (int i = 0; i < snapFiles.length; i++) {
                    File sf = snapFiles[i];
                    if (sf != null && sf.isFile()) {
                        long sLen = sf.length();
                        if (sLen > 0L) expectedBytes += sLen;
                    }
                }
                long freeBytes = queryFreeBytes(dirCopy, false);
                if (freeBytes >= 0L && freeBytes < expectedBytes + 65536L) {
                    if (isAutoWot || !savedToCsv || finalizedFile == null || !dst.equals(finalizedFile)) {
                        trimOldestFilesToLimit(dirCopy, null, MAX_LOG_FILES - 1);
                        freeBytes = queryFreeBytes(dirCopy, true);
                    }
                }
                if (freeBytes >= 0L && freeBytes < expectedBytes + 65536L) {
                    lastError = "SD card full (" + (freeBytes / 1024L) + " KB free)";
                    return null;
                }
                if (tmpOut.exists()) tmpOut.delete();
                out = new BufferedOutputStream(new FileOutputStream(tmpOut), 65536);
                out.write(hdrCopy.getBytes("ISO-8859-1"));
                byte[] buf = new byte[65536];
                long copiedSinceYield = 0L;
                for (int i = 0; i < snapFiles.length; i++) {
                    File sf = snapFiles[i];
                    if (sf == null || !sf.isFile()) continue;
                    java.io.FileInputStream in = null;
                    try {
                        in = new java.io.FileInputStream(sf);
                        int r;
                        while ((r = in.read(buf)) > 0) {
                            out.write(buf, 0, r);
                            copiedSinceYield += r;
                            if (IS_QNX) {
                                if (liveWotActive) {
                                    copiedSinceYield = 0L;
                                    try { Thread.sleep(25L); } catch (InterruptedException ignored) {}
                                } else if (isAutoWot) {
                                    if (copiedSinceYield >= 131072L) {
                                        copiedSinceYield = 0L;
                                        Thread.yield();
                                        try { Thread.sleep(4L); } catch (InterruptedException ignored) {}
                                    }
                                } else if (copiedSinceYield >= 262144L) {
                                    copiedSinceYield = 0L;
                                    Thread.yield();
                                }
                            }
                        }
                    } finally {
                        if (in != null) try { in.close(); } catch (Throwable ignored) {}
                    }
                }
                out.flush();
                out.close();
                out = null;

                if (!tmpOut.renameTo(dst)) {
                    boolean dstExisted = dst.exists();
                    if (dstExisted) dst.delete();
                    if (!tmpOut.renameTo(dst)) {
                        try {
                            copyFileBytes(tmpOut, dst);
                        } catch (Throwable copyErr) {
                            if (dst.exists()) try { dst.delete(); } catch (Throwable ignored) {}
                            throw copyErr;
                        }
                        tmpOut.delete();
                    }
                }
                trimOldestFiles(dirCopy, dst.getName());
                exportedPath = dst.getPath();
            } catch (Throwable t) {
                invalidateFreeBytesCache();
                lastError = formatWriteError("Save failed", t);
                if (tmpOut.exists()) try { tmpOut.delete(); } catch (Throwable ignored) {}
                exportedPath = null;
            } finally {
                if (out != null) try { out.close(); } catch (Throwable ignored) {}
                lastExportDurationMs = Math.max(0L, System.currentTimeMillis() - exportStartMs);
                synchronized (this) {
                    exporting = false;
                    autoWotTriggeredAtMs = 0L;
                    deleteDeferredFilesLocked();
                    if (exportedPath != null) {
                        lastExportedRows = snapRowsCount;
                        if (markSessionSaved) {
                            finalizedFile = dst;
                            savedToCsv = true;
                        }
                        currentFile = exportedPath;
                    }
                    trimExcessSegments();
                }
            }
            if (exportedPath != null) {
                scanHistory();
            }
            return exportedPath;
        }
    }

    /** Clears trace CSV counter and unsaved staging immediately without waiting on background CSV export. */
    public synchronized void resetSession(boolean restartIfStreaming) {
        resetSessionLocked(restartIfStreaming);
    }

    private void resetSessionLocked(boolean restartIfStreaming) {
        cancelPendingAutoWot("RESET");
        writerReady = false;
        closeQuietly();
        synchronized (ringLock) {
            ringHead = 0;
            ringTail = 0;
            ringUsed = 0;
            ringQueuedRows = 0;
            rows = 0L;
            bytes = 0L;
            droppedRows = 0L;
            sessionEpoch++;
        }
        if (exporting) {
            for (int i = 0; i < segments.size(); i++) {
                SegmentInfo seg = (SegmentInfo) segments.elementAt(i);
                if (seg != null && seg.file != null) deferredDeleteFiles.addElement(seg.file);
            }
            segments.removeAllElements();
        } else {
            deleteTrackedSegments();
            if (sessionDir != null) {
                File tmpOut = new File(sessionDir, "ds1_export.tmp");
                if (tmpOut.exists()) {
                    try { tmpOut.delete(); } catch (Throwable ignored) {}
                }
                File oldTmpOut = new File(sessionDir, ".ds1_export.tmp");
                if (oldTmpOut.exists()) {
                    try { oldTmpOut.delete(); } catch (Throwable ignored) {}
                }
            }
        }
        activeSeg = null;
        finalizedFile = null;
        savedToCsv = false;
        currentFile = "";
        paused = false;
        active = false;
        if (restartIfStreaming && activeCols != null) {
            startInternal(activeCols, activeEcuInfo, false);
        }
    }

    private static String normalizeStatusLine(String statusOrEcu) {
        if (statusOrEcu != null) {
            String t = statusOrEcu.trim();
            if (t.startsWith("DS1 firmware:")) return t;
            if (t.length() > 0) {
                return "DS1 firmware:unknown,," + t + ",Unknown,Last flash:Pending VER";
            }
        }
        return "DS1 firmware:unknown,,VAG MED17_1_1,Unknown,Last flash:Pending VER";
    }

    private static String buildColumnHeader(Ds1Protocol.Channel[] layout) {
        StringBuffer head = new StringBuffer();
        head.append("Time(s)");
        for (int i = 0; i < layout.length; i++) {
            String u = (layout[i].unit == null || layout[i].unit.length() == 0) ? "-" : layout[i].unit;
            String nm = (layout[i].name != null && layout[i].name.indexOf('(') >= 0)
                      ? layout[i].name
                      : (layout[i].name + "(" + layout[i].var + ")");
            head.append(',').append(nm).append('(').append(u).append(')');
        }
        head.append("\r\n");
        return head.toString();
    }

    private static void copyFileBytes(File src, File dst) throws java.io.IOException {
        java.io.FileInputStream in = null;
        FileOutputStream out = null;
        try {
            in = new java.io.FileInputStream(src);
            out = new FileOutputStream(dst);
            byte[] buf = new byte[65536];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
            if (out != null) try { out.close(); } catch (Throwable ignored) {}
        }
    }

    /** Non-blocking producer hot path: encodes row to ASCII & pushes into 512 KB RAM ring buffer. */
    public void onRaster(int rasterId, long stampMs, byte[] data, Ds1Protocol.Channel[] layout) {
        if (!active || paused || !writerReady) return;
        Ds1Protocol.Channel[] cols = activeCols;
        if (cols == null) return;
        if (layout != cols) {
            resetSession(true);
            return;
        }
        int curEpoch = sessionEpoch;
        if (curEpoch != producerEpoch) {
            seenRaster2 = false;
            r2Fresh = false;
            lastRowStampMs = -1L;
            lastRawStampMs = -1L;
            stampOffsetMs = 0L;
            lastRowWallMs = 0L;
            wotBoostUntilStampMs = -1L;
            pedalColIdx = -1;
            pedalColChecked = false;
            producerEpoch = curEpoch;
        }
        long effStampMs = stampMs + stampOffsetMs;
        if (rasterId == 1 && lastRawStampMs >= 0L && stampMs < lastRawStampMs) {
            long prevOutMs = (lastRowStampMs >= 0L) ? lastRowStampMs : (lastRawStampMs + stampOffsetMs);
            long nowWall = System.currentTimeMillis();
            long wallGap = (lastRowWallMs > 0L && nowWall > lastRowWallMs) ? (nowWall - lastRowWallMs) : 50L;
            if (wallGap < 50L) wallGap = 50L;
            else if (wallGap > 60000L) wallGap = 60000L;
            stampOffsetMs = (prevOutMs + wallGap) - stampMs;
            effStampMs = stampMs + stampOffsetMs;
            if (wotBoostUntilStampMs >= 0L && wotBoostUntilStampMs < effStampMs) {
                wotBoostUntilStampMs = -1L;
            }
        }
        if (!pedalColChecked) {
            pedalColChecked = true;
            for (int i = 0; i < cols.length; i++) {
                if ("wped_w".equals(cols[i].var)) {
                    pedalColIdx = i;
                    break;
                }
            }
        }
        if (pedalColIdx >= 0 && cols[pedalColIdx].raster == rasterId && data != null) {
            double ped = Ds1Protocol.decodeChannel(cols[pedalColIdx], data);
            if (!Double.isNaN(ped)) {
                if (ped >= WOT_RATE_BOOST_PEDAL_PCT) {
                    wotBoostUntilStampMs = effStampMs + 3000L;
                }
                liveWotActive = (ped >= AUTO_WOT_PEDAL_PCT);
            }
        }
        if (rasterId == 2) {
            if (data != null) {
                if (r2Copy == null || r2Copy.length != data.length) {
                    r2Copy = new byte[data.length];
                }
                System.arraycopy(data, 0, r2Copy, 0, data.length);
                lastRaster2 = r2Copy;
                r2Fresh = true;
                seenRaster2 = true;
            }
            return;
        }
        if (rasterId != 1 || !seenRaster2) return;

        lastRawStampMs = stampMs;
        if (lastRowStampMs >= 0L) {
            if (effStampMs < lastRowStampMs) {
                effStampMs = lastRowStampMs + 50L;
                stampOffsetMs = effStampMs - stampMs;
            } else if ((effStampMs - lastRowStampMs) > 60000L) {
                wotBoostUntilStampMs = -1L;
            }
        }
        String rateMode = Ds1Config.validLogRateMode(config != null ? config.logRateMode : null);
        long minInterval;
        if (Ds1Config.LOG_RATE_FULL.equals(rateMode)) {
            minInterval = 0L;
        } else if (Ds1Config.LOG_RATE_AUTO_WOT.equals(rateMode)) {
            boolean boostWot = liveWotActive || (wotBoostUntilStampMs >= 0L && effStampMs <= wotBoostUntilStampMs);
            minInterval = boostWot ? 0L : 50L;
        } else if (Ds1Config.LOG_RATE_30.equals(rateMode)) {
            minInterval = 33L;
        } else {
            minInterval = 50L;
        }
        if (minInterval > 0L && lastRowStampMs >= 0L && (effStampMs - lastRowStampMs) < minInterval) return;
        lastRowStampMs = effStampMs;
        lastRowWallMs = System.currentTimeMillis();

        rowBuf.setLength(0);
        appendFixed(rowBuf, effStampMs * 0.001, 3);
        byte[] r2Use = r2Fresh ? lastRaster2 : null;
        r2Fresh = false;

        for (int i = 0; i < cols.length; i++) {
            rowBuf.append(',');
            byte[] src = (cols[i].raster == 1) ? data : (cols[i].raster == 2 ? r2Use : null);
            if (src != null) {
                double val = Ds1Protocol.decodeChannel(cols[i], src);
                if (!Double.isNaN(val) && !Double.isInfinite(val)) {
                    appendFixed(rowBuf, val, cols[i].format);
                }
            }
        }
        rowBuf.append("\r\n");
        int lineLen = rowBuf.length();
        if (lineLen > rowBytes.length) {
            rowBytes = new byte[lineLen + 512];
        }
        for (int i = 0; i < lineLen; i++) {
            rowBytes[i] = (byte) rowBuf.charAt(i);
        }

        synchronized (ringLock) {
            if (!active || paused || !writerReady || producerEpoch != sessionEpoch || ringBytes == null) return;
            int cap = ringBytes.length;
            int need = 2 + lineLen;
            if (lineLen <= 0 || lineLen > 65535 || cap < need || need > (cap - ringUsed)) {
                droppedRows++;
                return;
            }
            writeRingByteLocked((lineLen >> 8) & 0xFF);
            writeRingByteLocked(lineLen & 0xFF);
            writeRingBytesLocked(rowBytes, lineLen);
            ringQueuedRows++;
            rows++;
            bytes += lineLen;
            if (ringUsed >= 8192) {
                ringLock.notifyAll();
            }
        }
    }

    private void writeRingByteLocked(int b) {
        ringBytes[ringHead] = (byte) b;
        ringHead = (ringHead + 1) % ringBytes.length;
        ringUsed++;
    }

    private void writeRingBytesLocked(byte[] src, int len) {
        int cap = ringBytes.length;
        int first = cap - ringHead;
        if (len <= first) {
            System.arraycopy(src, 0, ringBytes, ringHead, len);
            ringHead = (ringHead + len) % cap;
        } else {
            System.arraycopy(src, 0, ringBytes, ringHead, first);
            int rem = len - first;
            System.arraycopy(src, first, ringBytes, 0, rem);
            ringHead = rem;
        }
        ringUsed += len;
    }

    private int readRingByteLocked(int offset) {
        return ringBytes[(ringTail + offset) % ringBytes.length] & 0xFF;
    }

    private void advanceRingTailLocked(int n) {
        ringTail = (ringTail + n) % ringBytes.length;
        ringUsed -= n;
    }

    private void readRingBytesLocked(byte[] dst, int dstOff, int len) {
        int cap = ringBytes.length;
        int first = cap - ringTail;
        if (len <= first) {
            System.arraycopy(ringBytes, ringTail, dst, dstOff, len);
            ringTail = (ringTail + len) % cap;
        } else {
            System.arraycopy(ringBytes, ringTail, dst, dstOff, first);
            int rem = len - first;
            System.arraycopy(ringBytes, 0, dst, dstOff + first, rem);
            ringTail = rem;
        }
        ringUsed -= len;
    }

    private void ensureWriterThreadLocked() {
        synchronized (ringLock) {
            if (writerThread != null && !writerStop) return;
            writerStop = false;
            writerThread = new Thread(new Runnable() {
                public void run() { runWriterLoop(); }
            }, "a8d4-log-writer");
            int prio = Thread.NORM_PRIORITY - 1;
            if (prio < Thread.MIN_PRIORITY) prio = Thread.MIN_PRIORITY;
            writerThread.setPriority(prio);
            writerThread.setDaemon(true);
            writerThread.start();
        }
    }

    private volatile boolean writerStreamOpen = false;

    private void runWriterLoop() {
        while (true) {
            synchronized (ringLock) {
                while ((ringUsed == 0 || !writerStreamOpen) && !writerStop) {
                    try {
                        ringLock.wait(400L);
                    } catch (InterruptedException ie) {
                        if (writerStop) return;
                    }
                }
                if (writerStop && (ringUsed == 0 || !writerStreamOpen)) return;
            }
            synchronized (this) {
                if (writerStop && (!active || outStream == null)) {
                    return;
                }
                drainRingToDiskLocked(false);
            }
        }
    }

    private void drainRingToDiskLocked(boolean forceFlush) {
        if (outStream == null) {
            writerStreamOpen = false;
            synchronized (ringLock) {
                ringHead = 0;
                ringTail = 0;
                ringUsed = 0;
                ringQueuedRows = 0;
            }
            return;
        }
        boolean wroteAny = false;
        long w0 = System.currentTimeMillis();
        try {
            while (true) {
                int batchCount = 0;
                int bufUsed = 0;
                synchronized (ringLock) {
                    while (ringUsed > 0 && batchCount < drainLens.length) {
                        if (ringUsed < 2) {
                            ringHead = 0; ringTail = 0; ringUsed = 0; ringQueuedRows = 0;
                            break;
                        }
                        int len = (readRingByteLocked(0) << 8) | readRingByteLocked(1);
                        int need = 2 + len;
                        if (len <= 0 || need > ringUsed || len > drainBuf.length) {
                            if (len > drainBuf.length && need <= ringUsed) {
                                advanceRingTailLocked(need);
                                if (ringQueuedRows > 0) ringQueuedRows--;
                                continue;
                            }
                            ringHead = 0; ringTail = 0; ringUsed = 0; ringQueuedRows = 0;
                            break;
                        }
                        if (bufUsed + len > drainBuf.length) {
                            break;
                        }
                        advanceRingTailLocked(2);
                        readRingBytesLocked(drainBuf, bufUsed, len);
                        if (ringQueuedRows > 0) ringQueuedRows--;
                        drainLens[batchCount++] = len;
                        bufUsed += len;
                    }
                }
                if (batchCount == 0) break;
                long batchNow = (!testWindowOverride) ? System.currentTimeMillis() : 0L;
                int pos = 0;
                for (int i = 0; i < batchCount; i++) {
                    int rlen = drainLens[i];
                    outStream.write(drainBuf, pos, rlen);
                    pos += rlen;
                    if (activeSeg != null) {
                        activeSeg.rows++;
                        activeSeg.bytes += rlen;
                        long segAgeMs = (batchNow > 0L && activeSeg.startWallMs > 0L)
                                ? (batchNow - activeSeg.startWallMs) : 0L;
                        if (activeSeg.rows >= segmentRowLimit || (segAgeMs >= 30000L && activeSeg.rows > 0L)) {
                            rollToNextSegment();
                        }
                    }
                    wroteAny = true;
                }
            }
            long now = System.currentTimeMillis();
            if (forceFlush || (wroteAny && (now - lastFlushMs >= 5000L))) {
                if (outStream != null) {
                    outStream.flush();
                }
                lastFlushMs = now;
            }
            if (wroteAny) {
                long wdt = now - w0;
                lastWriteMs = wdt;
                if (wdt > maxWriteMs) maxWriteMs = wdt;
            }
        } catch (Throwable t) {
            lastError = formatWriteError("Log write error", t);
            active = false;
            writerReady = false;
            writerStreamOpen = false;
            lastStartAttemptMs = System.currentTimeMillis();
            nextStartRetryDelayMs = START_RETRY_MAX_MS;
            closeQuietly();
            synchronized (ringLock) {
                ringHead = 0;
                ringTail = 0;
                ringUsed = 0;
                ringQueuedRows = 0;
                ringLock.notifyAll();
            }
            if (activeSeg != null && activeSeg.file != null && activeSeg.rows == 0L) {
                try { if (activeSeg.file.exists()) activeSeg.file.delete(); } catch (Throwable ignored) {}
                segments.removeElement(activeSeg);
                activeSeg = null;
            }
        }
    }

    public void scanHistory() {
        history.removeAllElements();
        String dirPath = resolveReadableDir();
        refreshCachedDirSummaryWithResolved(dirPath);
        if (dirPath == null) return;
        File dir = new File(dirPath);
        String[] files = dir.list();
        if (files == null) return;
        for (int i = files.length - 1; i >= 0 && history.size() < 15; i--) {
            if (!files[i].endsWith(".csv")) continue;
            File f = new File(dir, files[i]);
            if (!f.isFile()) continue;
            LogEntry e = new LogEntry();
            e.fileName = files[i];
            e.fullPath = f.getPath();
            e.bytes = f.length();
            history.addElement(e);
        }
    }

    public synchronized boolean flushNow() {
        if (!active || outStream == null) return false;
        drainRingToDiskLocked(true);
        return outStream != null;
    }

    private void refreshCachedDirSummaryWithResolved(String resolved) {
        if (sessionDir != null && sessionDir.isDirectory()) {
            String sp = sessionDir.getPath();
            cachedActiveOrResolvedDir = sp;
            cachedDirSummary = sp;
        } else if (resolved != null && resolved.length() > 0) {
            cachedActiveOrResolvedDir = resolved;
            cachedDirSummary = resolved;
        } else {
            cachedActiveOrResolvedDir = null;
            cachedDirSummary = (lastError != null && lastError.length() > 0) ? lastError : "none";
        }
    }

    private void refreshCachedDirSummaryFromError() {
        if (sessionDir != null && sessionDir.isDirectory()) {
            String sp = sessionDir.getPath();
            cachedActiveOrResolvedDir = sp;
            cachedDirSummary = sp;
        } else if (cachedActiveOrResolvedDir == null) {
            cachedDirSummary = (lastError != null && lastError.length() > 0) ? lastError : "none";
        }
    }

    public void refreshCachedDirSummaryBackground() {
        refreshCachedDirSummaryWithResolved(resolveReadableDir());
    }

    public String getResolvedDirSummary() {
        return cachedDirSummary;
    }

    public String getActiveOrResolvedDirPath() {
        File sd = sessionDir;
        if (sd != null) return sd.getPath();
        return cachedActiveOrResolvedDir;
    }

    public File[] resolveAllReadableLogDirs() {
        Vector dirs = new Vector();
        String activeDir = (sessionDir != null && sessionDir.isDirectory()) ? sessionDir.getPath() : null;
        if (activeDir != null && !isInternalStoragePath(activeDir)) addUnique(dirs, activeDir);
        String cw = cachedWritableDir;
        if (cw != null && cw.length() > 0 && !isInternalStoragePath(cw)) addUnique(dirs, cw);
        String ca = cachedActiveOrResolvedDir;
        if (ca != null && ca.length() > 0 && !isInternalStoragePath(ca)) addUnique(dirs, ca);
        String resolved = resolveReadableDir();
        refreshCachedDirSummaryWithResolved(resolved);
        if (resolved != null && !isInternalStoragePath(resolved)) addUnique(dirs, resolved);
        String[] candidates = collectCandidateLogDirs(true);
        for (int i = 0; i < candidates.length; i++) {
            if (!isInternalStoragePath(candidates[i])) addUnique(dirs, candidates[i]);
        }

        Vector existing = new Vector();
        Vector seenCanon = new Vector();
        boolean hasSd1Primary = false;
        boolean hasSd2Primary = false;
        boolean applyQnxAliasSkip = (IS_QNX && candidateDirsOverrideForTest == null);
        for (int i = 0; i < dirs.size(); i++) {
            String dirPath = (String) dirs.elementAt(i);
            if (dirPath == null || dirPath.length() == 0) continue;
            if (applyQnxAliasSkip && isQnxSlotAliasSkipped(dirPath, hasSd1Primary, hasSd2Primary)) continue;
            File d = new File(dirPath);
            if (!d.isDirectory()) continue;
            if (applyQnxAliasSkip) {
                if (dirPath.startsWith("/mnt/sdcard10t")) hasSd1Primary = true;
                if (dirPath.startsWith("/mnt/sdcard20t")) hasSd2Primary = true;
            }
            String canon;
            try { canon = d.getCanonicalPath(); } catch (Throwable ignored) { canon = d.getAbsolutePath(); }
            String canonKey = canon.toLowerCase();
            if (!seenCanon.contains(canonKey)) {
                seenCanon.addElement(canonKey);
                existing.addElement(d);
            }
        }
        File[] res = new File[existing.size()];
        existing.copyInto(res);
        return res;
    }

    public static String stripLeadingDot(String name) {
        if (name == null) return "";
        return (name.length() > 1 && name.charAt(0) == '.') ? name.substring(1) : name;
    }

    private File[] listSavedFilesByFilter(String reqPrefix, String reqSuffix) {
        File[] dirs = resolveAllReadableLogDirs();
        String lowSuffix = (reqSuffix != null) ? reqSuffix.toLowerCase() : null;
        Vector list = new Vector();
        Vector seenNames = new Vector();
        for (int dIdx = 0; dIdx < dirs.length; dIdx++) {
            File dir = dirs[dIdx];
            if (dir == null || !dir.isDirectory()) continue;
            String[] names = dir.list();
            if (names == null) continue;
            for (int i = 0; i < names.length; i++) {
                String n = names[i];
                if (n == null || n.length() == 0 || isTempLogFile(n) || n.startsWith("._")) continue;
                String baseNm = stripLeadingDot(n);
                if (reqPrefix != null && !baseNm.startsWith(reqPrefix)) continue;
                if (lowSuffix != null && !baseNm.toLowerCase().endsWith(lowSuffix)) continue;
                File f = new File(dir, n);
                if (f.isFile() && !seenNames.contains(n)) {
                    seenNames.addElement(n);
                    list.addElement(f);
                }
            }
        }
        int count = list.size();
        File[] arr = new File[count];
        list.copyInto(arr);
        // Sort newest-first by filename (ignoring any legacy QNX FAT32 leading dot)
        for (int i = 1; i < count; i++) {
            File key = arr[i];
            String keyNm = stripLeadingDot(key.getName());
            int j = i - 1;
            while (j >= 0) {
                if (stripLeadingDot(arr[j].getName()).compareTo(keyNm) >= 0) break;
                arr[j + 1] = arr[j];
                j--;
            }
            arr[j + 1] = key;
        }
        return arr;
    }

    public File[] listSavedCsvFiles() {
        return listSavedFilesByFilter(null, ".csv");
    }

    public File[] listSavedDtcFiles() {
        return listSavedFilesByFilter("DTC_", ".txt");
    }

    public File[] listSavedDiagFiles() {
        return listSavedFilesByFilter("DIAG_", ".txt");
    }

    private File findSavedFileByName(String fileName, String reqPrefix, String reqSuffix) {
        String dirPath = getActiveOrResolvedDirPath();
        if (dirPath != null) {
            File direct = new File(dirPath, fileName);
            if (direct.isFile()) return direct;
        }
        File[] all = listSavedFilesByFilter(reqPrefix, reqSuffix);
        for (int i = 0; i < all.length; i++) {
            if (fileName.equals(all[i].getName())) return all[i];
        }
        return null;
    }

    private synchronized boolean deleteSavedFileByFilter(String fileName, String reqPrefix, String reqSuffix, boolean isCsv) {
        if (fileName == null || fileName.length() == 0 || fileName.indexOf('/') >= 0
                || fileName.indexOf('\\') >= 0 || fileName.indexOf("..") >= 0) {
            return false;
        }
        String baseFn = stripLeadingDot(fileName);
        if (reqPrefix != null && !baseFn.startsWith(reqPrefix)) return false;
        if (reqSuffix != null && !baseFn.toLowerCase().endsWith(reqSuffix.toLowerCase())) return false;
        File f = findSavedFileByName(fileName, reqPrefix, reqSuffix);
        if (f == null || !f.isFile()) return false;
        boolean ok = f.delete();
        if (!ok && IS_QNX) {
            String rootPath = extractMountRoot(f.getParent());
            if (rootPath != null && tryRemountRw(rootPath)) {
                ok = f.delete();
            }
        }
        if (ok && isCsv) {
            if (finalizedFile != null && finalizedFile.equals(f)) {
                finalizedFile = null;
                savedToCsv = false;
                currentFile = "";
            }
            scanHistory();
        }
        return ok;
    }

    public synchronized boolean deleteSavedCsvFile(String fileName) {
        return deleteSavedFileByFilter(fileName, null, ".csv", true);
    }

    public synchronized boolean deleteSavedDtcFile(String fileName) {
        return deleteSavedFileByFilter(fileName, "DTC_", ".txt", false);
    }

    public synchronized boolean deleteSavedDiagFile(String fileName) {
        return deleteSavedFileByFilter(fileName, "DIAG_", ".txt", false);
    }

    public synchronized int deleteAllSavedCsvFiles() {
        return deleteAllSavedFilesByFilter(null, ".csv", true, null);
    }

    public int deleteAllSavedDtcFiles() {
        synchronized (auxFileLock) {
            return deleteAllSavedFilesByFilter("DTC_", ".txt", false, null);
        }
    }

    public int deleteAllSavedDiagFiles(String skipFileName) {
        synchronized (auxFileLock) {
            return deleteAllSavedFilesByFilter("DIAG_", ".txt", false, skipFileName);
        }
    }

    private int deleteAllSavedFilesByFilter(String reqPrefix, String reqSuffix, boolean isCsv, String skipFileName) {
        File[] files = listSavedFilesByFilter(reqPrefix, reqSuffix);
        int deleted = 0;
        for (int i = 0; i < files.length; i++) {
            try {
                if (skipFileName != null && skipFileName.equals(files[i].getName())) continue;
                boolean ok = files[i].delete();
                if (!ok && IS_QNX) {
                    String rootPath = extractMountRoot(files[i].getParent());
                    if (rootPath != null && tryRemountRw(rootPath)) {
                        ok = files[i].delete();
                    }
                }
                if (ok) deleted++;
            } catch (Throwable ignored) {}
        }
        if (deleted > 0 && isCsv) {
            finalizedFile = null;
            savedToCsv = false;
            currentFile = "";
            scanHistory();
        }
        return deleted;
    }

    public String resolveWritableLogDir() {
        if (forceNoWritableDirForTest) return null;
        synchronized (auxFileLock) {
            return resolveWritableDir();
        }
    }

    private static String twoDigits(int v) {
        return (v < 10) ? ("0" + v) : Integer.toString(v);
    }

    public String saveDtcReport(String vin, String activeTune, String[] dtcLines) {
        synchronized (auxFileLock) {
            String dirPath = resolveWritableDir();
            if (dirPath == null) return null;
            File dir = new File(dirPath);
            if (!dir.isDirectory() && !dir.mkdirs()) return null;

            Calendar cal = readCurrentCalendar();
            int yr = cal.get(Calendar.YEAR);
            int mo = cal.get(Calendar.MONTH) + 1;
            int dy = cal.get(Calendar.DAY_OF_MONTH);
            int hr = cal.get(Calendar.HOUR_OF_DAY);
            int mn = cal.get(Calendar.MINUTE);
            int sc = cal.get(Calendar.SECOND);
            String stamp = yr + "-" + twoDigits(mo) + "-" + twoDigits(dy)
                    + "_" + twoDigits(hr) + "-" + twoDigits(mn) + "-" + twoDigits(sc);
            File dst = new File(dir, "DTC_" + stamp + ".txt");
            int uniq = 1;
            while (dst.exists() && uniq < 100) {
                dst = new File(dir, "DTC_" + stamp + "_" + uniq + ".txt");
                uniq++;
            }

            StringBuffer sb = new StringBuffer();
            sb.append("# A8 D4 DS1 DTC Report\n");
            sb.append("Timestamp: ").append(yr).append('-').append(twoDigits(mo)).append('-').append(twoDigits(dy))
              .append(' ').append(twoDigits(hr)).append(':').append(twoDigits(mn)).append(':').append(twoDigits(sc)).append('\n');
            sb.append("VIN: ").append(vin != null && vin.length() > 0 ? vin : "unknown").append('\n');
            sb.append("Active Flash: ").append(activeTune != null && activeTune.length() > 0 ? activeTune : "unknown").append("\n\n");
            if (dtcLines == null || dtcLines.length == 0) {
                sb.append("No fault codes reported.\n");
            } else {
                for (int i = 0; i < dtcLines.length; i++) {
                    if (dtcLines[i] != null && dtcLines[i].length() > 0) {
                        sb.append(dtcLines[i]).append('\n');
                    }
                }
            }
            byte[] data = null;
            File tmp = new File(dir, dst.getName() + ".tmp");
            FileOutputStream fos = null;
            try {
                data = sb.toString().getBytes("ISO-8859-1");
                long freeBytes = queryFreeBytes(dir);
                if (freeBytes >= 0L && freeBytes < (long) data.length + 16384L) {
                    lastError = "SD card full (" + (freeBytes / 1024L) + " KB free)";
                    return null;
                }
                if (tmp.exists()) tmp.delete();
                fos = new FileOutputStream(tmp);
                fos.write(data);
                fos.flush();
                try { fos.getFD().sync(); } catch (Throwable ignored) {}
                fos.close();
                fos = null;
                boolean ok = tmp.renameTo(dst);
                if (!ok) {
                    if (dst.exists()) dst.delete();
                    ok = tmp.renameTo(dst);
                }
                if (!ok) {
                    lastError = "DTC save error: rename failed";
                    return null;
                }
                return dst.getName();
            } catch (Throwable t) {
                lastError = formatWriteError("DTC save error", t);
                return null;
            } finally {
                if (fos != null) try { fos.close(); } catch (Throwable ignored) {}
                if (tmp.exists()) try { tmp.delete(); } catch (Throwable ignored) {}
            }
        }
    }

    private String resolveReadableDir() {
        String[] candidates = collectCandidateLogDirs(true);
        for (int i = 0; i < candidates.length; i++) {
            File d = new File(candidates[i]);
            if (d.isDirectory()) return candidates[i];
        }
        return null;
    }

    private static volatile boolean allowNonSdWritePathsForTest = false;
    private volatile boolean forceNoWritableDirForTest = false;
    private volatile String[] candidateDirsOverrideForTest = null;

    public static void setAllowNonSdWritePathsForTest(boolean allow) {
        allowNonSdWritePathsForTest = allow;
    }

    public void setForceNoWritableDirForTest(boolean force) {
        this.forceNoWritableDirForTest = force;
    }

    public void setCandidateDirsOverrideForTest(String[] dirs) {
        this.candidateDirsOverrideForTest = dirs;
    }

    public static boolean isInternalStoragePath(String p) {
        if (p == null) return false;
        String n = p.replace('\\', '/');
        return hasPathPrefix(n, "/mnt/mediadisk")
                || hasPathPrefix(n, "/mnt/efs-persist")
                || hasPathPrefix(n, "/mnt/efs-system")
                || hasPathPrefix(n, "/lsd")
                || hasPathPrefix(n, "/HBpersistence");
    }

    private static boolean hasPathPrefix(String norm, String prefix) {
        return norm.equals(prefix) || norm.startsWith(prefix + "/");
    }

    private static boolean hasParentTraversal(String norm) {
        return norm.equals("..") || norm.startsWith("../")
                || norm.endsWith("/..") || norm.indexOf("/../") >= 0;
    }

    private static boolean matchesQnxSdMountPrefix(String norm) {
        if (norm == null || norm.length() == 0) return false;
        int segStart;
        boolean allowSdcard;
        if (norm.startsWith("/mnt/")) {
            segStart = 5;
            allowSdcard = true;
        } else if (norm.startsWith("/media/")) {
            segStart = 7;
            allowSdcard = true;
        } else if (norm.startsWith("/fs/")) {
            segStart = 4;
            allowSdcard = false;
        } else {
            return false;
        }
        int slash = norm.indexOf('/', segStart);
        String seg = (slash >= 0 ? norm.substring(segStart, slash) : norm.substring(segStart)).toLowerCase();
        if (seg.length() < 3 || !seg.startsWith("sd")) return false;
        if (allowSdcard && seg.startsWith("sdcard") && seg.length() > 6) {
            for (int i = 6; i < seg.length(); i++) {
                char c = seg.charAt(i);
                if (!((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-')) return false;
            }
            return true;
        }
        boolean hasDigit = false;
        for (int i = 2; i < seg.length(); i++) {
            char c = seg.charAt(i);
            if (c >= '0' && c <= '9') hasDigit = true;
            else if (!(c >= 'a' && c <= 'z')) {
                if (!allowSdcard || (c != '_' && c != '-')) return false;
            }
        }
        return hasDigit;
    }

    public static boolean isAllowedSdWritePath(String p) {
        return isAllowedSdWritePath(p, IS_QNX && !allowNonSdWritePathsForTest);
    }

    private static volatile String lastRejectedSdPath = "";

    public static boolean isAllowedSdWritePath(String p, boolean enforceQnxAllowList) {
        if (p == null) return false;
        String trimmed = p.trim();
        if (trimmed.length() == 0) return false;
        String norm = trimmed.replace('\\', '/');
        if (hasParentTraversal(norm) || isInternalStoragePath(norm)) return false;
        if (enforceQnxAllowList && !matchesQnxSdMountPrefix(norm)) {
            logSdPathRejectedOnce(norm, norm);
            return false;
        }
        String canon = norm;
        try {
            canon = new File(trimmed).getCanonicalPath().replace('\\', '/');
        } catch (Throwable ignored) {}
        if (!IS_QNX && canon.length() >= 3 && canon.charAt(1) == ':' && canon.charAt(2) == '/') {
            canon = canon.substring(2);
        }
        if (hasParentTraversal(canon) || isInternalStoragePath(canon)) {
            logSdPathRejectedOnce(norm, canon);
            return false;
        }
        if (enforceQnxAllowList && (hasPathPrefix(canon, "/tmp") || hasPathPrefix(canon, "/dev/shmem"))) {
            logSdPathRejectedOnce(norm, canon);
            return false;
        }
        return true;
    }

    private static void logSdPathRejectedOnce(String norm, String canon) {
        if (!IS_QNX) return;
        String key = norm + "->" + canon;
        if (key.equals(lastRejectedSdPath)) return;
        lastRejectedSdPath = key;
        try {
            com.a8d4.mmi.Ds1HwgRenderer.diag("SD_PATH_REJECTED " + norm + " -> " + canon);
        } catch (Throwable ignored) {}
    }

    private void invalidateWritableCache() {
        cachedWritableDir = null;
        cachedWritableAtMs = 0L;
        cachedToolsDataRoot = null;
        cachedToolsRootAtMs = 0L;
        invalidateToolsRootsCache();
    }

    private String resolveWritableDir() {
        return resolveWritableDir(true);
    }

    private String resolveWritableDir(boolean allowRemount) {
        boolean customCfgRejected = false;
        if (config.logDir != null && config.logDir.length() > 0
                && !"/fs/sdb0/DS1_logs".equals(config.logDir)) {
            if (!isAllowedSdWritePath(config.logDir)) {
                customCfgRejected = true;
            } else {
                if (config.logDir.equals(cachedWritableDir) && (System.currentTimeMillis() - cachedWritableAtMs) < WRITABLE_CACHE_TTL_MS) {
                    return config.logDir;
                }
                File cfgDir = new File(config.logDir);
                if (!cfgDir.exists()) {
                    try { cfgDir.mkdirs(); } catch (Throwable ignored) {}
                }
                if (canProbeWrite(cfgDir)) {
                    cachedWritableDir = config.logDir;
                    cachedWritableAtMs = System.currentTimeMillis();
                    cachedActiveOrResolvedDir = config.logDir;
                    cachedDirSummary = config.logDir;
                    return config.logDir;
                }
            }
        }
        // Fast path: reuse already-proven writable SD directory within TTL (zero SD probe writes)
        String cached = cachedWritableDir;
        long now = System.currentTimeMillis();
        if (cached != null && isAllowedSdWritePath(cached)) {
            if ((now - cachedWritableAtMs) < WRITABLE_CACHE_TTL_MS && new File(cached).isDirectory()) {
                return cached;
            }
            if (canProbeWrite(new File(cached))) {
                cachedWritableAtMs = now;
                cachedActiveOrResolvedDir = cached;
                cachedDirSummary = cached;
                return cached;
            }
            invalidateWritableCache();
        }
        File sDir = sessionDir;
        if (sDir != null && isAllowedSdWritePath(sDir.getPath()) && sDir.isDirectory() && canProbeWrite(sDir)) {
            cachedWritableDir = sDir.getPath();
            cachedWritableAtMs = now;
            cachedActiveOrResolvedDir = sDir.getPath();
            cachedDirSummary = sDir.getPath();
            return sDir.getPath();
        }

        String[] candidates = collectCandidateLogDirs(false);
        // Pass 1 (Zero Runtime.exec): strict SD-only writable directory scan (<2 ms)
        for (int i = 0; i < candidates.length; i++) {
            String dirPath = candidates[i];
            if (!isAllowedSdWritePath(dirPath)) continue;
            try {
                File d = new File(dirPath);
                File parent = d.getParentFile();
                if (!d.exists()) {
                    if (parent == null || !parent.isDirectory()) continue;
                    if (parent.canWrite()) d.mkdirs();
                }
                if (canProbeWrite(d)) {
                    cachedWritableDir = dirPath;
                    cachedWritableAtMs = now;
                    cachedActiveOrResolvedDir = dirPath;
                    cachedDirSummary = dirPath;
                    return dirPath;
                }
            } catch (Throwable ignored) {}
        }

        // Pass 2 (QNX only, skipped on hot RX thread): check space before remounting populated SD mounts
        StringBuffer probeErr = new StringBuffer();
        long fullSdFreeBytes = -1L;
        if (allowRemount && !IS_QNX && simulatedFreeBytesForTest >= 0L && simulatedFreeBytesForTest < 65536L) {
            if (!customCfgRejected && config.logDir != null && config.logDir.length() > 0
                    && new File(config.logDir).isDirectory()) {
                fullSdFreeBytes = simulatedFreeBytesForTest;
            }
        }
        if (IS_QNX && allowRemount) {
            for (int i = 0; i < candidates.length; i++) {
                String dirPath = candidates[i];
                if (!isAllowedSdWritePath(dirPath)) continue;
                try {
                    File d = new File(dirPath);
                    File parent = d.getParentFile();
                    if (parent == null || !parent.isDirectory()) continue;
                    String[] entries = parent.list();
                    if (entries == null || entries.length == 0) continue; // skip empty mount stub
                    String rootPath = extractMountRoot(dirPath);
                    if (rootPath != null && new File(rootPath).isDirectory()) {
                        long fb = queryFreeBytes(new File(rootPath));
                        if (fb >= 0L && fb < 65536L) {
                            fullSdFreeBytes = fb;
                            continue;
                        }
                        if (tryRemountRw(rootPath)) {
                            if (!d.exists()) d.mkdirs();
                            if (canProbeWrite(d)) {
                                cachedWritableDir = dirPath;
                                cachedWritableAtMs = System.currentTimeMillis();
                                cachedActiveOrResolvedDir = dirPath;
                                cachedDirSummary = dirPath;
                                return dirPath;
                            }
                        }
                    }
                    if (probeErr.length() < 96) {
                        if (probeErr.length() > 0) probeErr.append(',');
                        probeErr.append(rootPath != null ? rootPath : dirPath).append(":ro");
                    }
                } catch (Throwable ignored) {}
            }
        }

        if (fullSdFreeBytes >= 0L) {
            lastError = "SD card full (" + (fullSdFreeBytes / 1024L) + " KB free)";
        } else if (probeErr.length() > 0) {
            lastError = "SD ro (" + probeErr.toString() + ")";
        } else if (customCfgRejected) {
            lastError = "Log folder not on SD";
        } else {
            lastError = "Insert writable SD card";
        }
        return null;
    }

    private String[] collectCandidateLogDirs(boolean includeCustomConfig) {
        String[] ov = candidateDirsOverrideForTest;
        if (ov != null) return ov;
        Vector out = new Vector();
        String[] known = new String[] {
            "/mnt/sdcard10t12/DS1_logs",
            "/mnt/sdcard10t11/DS1_logs",
            "/mnt/sdcard10t6/DS1_logs",
            "/fs/sda0/DS1_logs",
            "/fs/sd0/DS1_logs",
            "/mnt/sdcard20t12/DS1_logs",
            "/mnt/sdcard20t11/DS1_logs",
            "/mnt/sdcard20t6/DS1_logs",
            "/mnt/sdcard11t11/DS1_logs",
            "/mnt/sdcard11t12/DS1_logs",
            "/fs/sdb0/DS1_logs",
            "/fs/sd1/DS1_logs"
        };
        for (int i = 0; i < known.length; i++) addUnique(out, known[i]);
        addDiscoveredSdDirs(out, "/mnt");
        addDiscoveredSdDirs(out, "/fs");
        addDiscoveredSdDirs(out, "/media");
        if (includeCustomConfig || (config.logDir != null && !"/fs/sdb0/DS1_logs".equals(config.logDir))) {
            if (!isInternalStoragePath(config.logDir) && !hasParentTraversal(config.logDir)) {
                addUnique(out, config.logDir);
            }
        }
        String[] res = new String[out.size()];
        out.copyInto(res);
        return res;
    }

    private static boolean isAllowedLegacyInternalFile(String relSubDir, String name) {
        if (name == null || name.length() == 0 || name.startsWith(".ds1_write_probe")) return false;
        if ("logs".equals(relSubDir)) {
            return name.endsWith(".csv")
                    || (name.startsWith("DTC_") && name.endsWith(".txt"))
                    || (name.startsWith("DIAG_") && name.endsWith(".txt"))
                    || "car_gps_probe.txt".equals(name);
        }
        if ("ds1_tools/dyno_runs".equals(relSubDir) || "dyno_runs".equals(relSubDir)) {
            return name.endsWith(".dyno");
        }
        if ("ds1_tools/drag_slips".equals(relSubDir) || "drag_slips".equals(relSubDir)) {
            return name.endsWith(".drag");
        }
        if (".staging".equals(relSubDir)) {
            return name.startsWith(".ds1_seg_") && name.endsWith(".tmp");
        }
        return false;
    }

    public InternalFileEntry[] listLegacyInternalFiles() {
        File[] roots = legacyInternalRootsOverride;
        if (roots == null) {
            roots = new File[] {
                new File("/mnt/mediadisk/ds1gauges"),
                new File("/mnt/efs-persist/ds1gauges")
            };
        }
        String[] subDirs = new String[] {
            "logs", "ds1_tools/dyno_runs", "ds1_tools/drag_slips", "dyno_runs", "drag_slips", ".staging"
        };
        Vector foundFiles = new Vector();
        Vector foundLabels = new Vector();
        Vector seenPaths = new Vector();
        for (int r = 0; r < roots.length; r++) {
            File root = roots[r];
            if (root == null || !root.isDirectory()) continue;
            String rootTag = (root.getPath().indexOf("efs-persist") >= 0) ? "[EFS] " : "[HDD] ";
            for (int s = 0; s < subDirs.length; s++) {
                String rel = subDirs[s];
                File sub = new File(root, rel);
                if (!sub.isDirectory()) continue;
                String[] names = sub.list();
                if (names == null) continue;
                for (int i = 0; i < names.length; i++) {
                    String n = names[i];
                    if (!isAllowedLegacyInternalFile(rel, n)) continue;
                    File f = new File(sub, n);
                    String fp = f.getPath();
                    if (f.isFile() && !seenPaths.contains(fp)) {
                        seenPaths.addElement(fp);
                        foundFiles.addElement(f);
                        foundLabels.addElement(rootTag + n);
                    }
                }
            }
        }
        int n = foundFiles.size();
        InternalFileEntry[] arr = new InternalFileEntry[n];
        long[] mods = new long[n];
        for (int i = 0; i < n; i++) {
            File f = (File) foundFiles.elementAt(i);
            String lbl = (String) foundLabels.elementAt(i);
            mods[i] = f.lastModified();
            arr[i] = new InternalFileEntry(f.getPath(), lbl, f.length());
        }
        for (int i = 1; i < n; i++) {
            InternalFileEntry key = arr[i];
            long keyMod = mods[i];
            int j = i - 1;
            while (j >= 0) {
                if (mods[j] > keyMod || (mods[j] == keyMod && arr[j].displayName.compareTo(key.displayName) >= 0)) break;
                arr[j + 1] = arr[j];
                mods[j + 1] = mods[j];
                j--;
            }
            arr[j + 1] = key;
            mods[j + 1] = keyMod;
        }
        return arr;
    }

    public boolean deleteLegacyInternalFile(String fullPath) {
        if (fullPath == null || fullPath.length() == 0) return false;
        synchronized (auxFileLock) {
            InternalFileEntry[] allowed = listLegacyInternalFiles();
            boolean match = false;
            for (int i = 0; i < allowed.length; i++) {
                if (fullPath.equals(allowed[i].fullPath)) {
                    match = true;
                    break;
                }
            }
            if (!match) return false;
            File f = new File(fullPath);
            if (!f.isFile()) return false;
            boolean ok = f.delete();
            if (!ok && IS_QNX) {
                String rootPath = extractMountRoot(f.getPath());
                if (rootPath != null && tryRemountRw(rootPath, true)) {
                    ok = f.delete();
                }
            }
            return ok;
        }
    }

    public int deleteAllLegacyInternalFiles() {
        synchronized (auxFileLock) {
            InternalFileEntry[] allowed = listLegacyInternalFiles();
            int deleted = 0;
            for (int i = 0; i < allowed.length; i++) {
                try {
                    File f = new File(allowed[i].fullPath);
                    if (!f.isFile()) continue;
                    boolean ok = f.delete();
                    if (!ok && IS_QNX) {
                        String rootPath = extractMountRoot(f.getPath());
                        if (rootPath != null && tryRemountRw(rootPath, true)) {
                            ok = f.delete();
                        }
                    }
                    if (ok) deleted++;
                } catch (Throwable ignored) {}
            }
            return deleted;
        }
    }

    private static void addDiscoveredSdDirs(Vector out, String parentPath) {
        try {
            File pd = new File(parentPath);
            if (!pd.isDirectory()) return;
            String[] names = pd.list();
            if (names == null) return;
            for (int i = 0; i < names.length; i++) {
                String low = names[i].toLowerCase();
                if (low.startsWith("sdcard") || low.startsWith("sd")) {
                    addUnique(out, parentPath + "/" + names[i] + "/DS1_logs");
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void addUnique(Vector v, String val) {
        if (val != null && val.length() > 0 && !v.contains(val)) {
            v.addElement(val);
        }
    }

    public static String extractMountRoot(String logDirPath) {
        if (logDirPath == null) return null;
        String norm = logDirPath.replace('\\', '/');
        if (norm.startsWith("/mnt/mediadisk")) return "/mnt/mediadisk";
        if (norm.startsWith("/mnt/efs-persist")) return "/mnt/efs-persist";
        String[] markers = new String[] { "/DS1_logs", "/ds1_tools", "/DS1_tools", "/dyno_runs", "/drag_slips" };
        for (int i = 0; i < markers.length; i++) {
            int idx = norm.indexOf(markers[i]);
            if (idx > 0) {
                return norm.substring(0, idx);
            }
        }
        return norm;
    }

    public static boolean tryRemountRw(String mountRoot) {
        return tryRemountRw(mountRoot, false);
    }

    public static boolean tryRemountRw(String mountRoot, boolean allowInternal) {
        if (mountRoot == null || mountRoot.length() == 0) return false;
        for (int i = 0; i < mountRoot.length(); i++) {
            char c = mountRoot.charAt(i);
            if (c == '\'' || c < ' ') return false;
        }
        String normRoot = mountRoot.replace('\\', '/');
        while (normRoot.length() > 1 && normRoot.endsWith("/")) {
            normRoot = normRoot.substring(0, normRoot.length() - 1);
        }
        if (hasParentTraversal(normRoot)) return false;
        int s2 = normRoot.indexOf('/', 1);
        boolean singleSeg = (s2 > 0 && normRoot.indexOf('/', s2 + 1) < 0);
        boolean isSd = singleSeg && matchesQnxSdMountPrefix(normRoot);
        boolean isAllowedInternal = allowInternal
                && ("/mnt/mediadisk".equals(normRoot) || "/mnt/efs-persist".equals(normRoot));
        if (!isSd && !isAllowedInternal) {
            return false;
        }
        if (!IS_QNX) return false;
        long now = System.currentTimeMillis();
        synchronized (lastRemountAttempts) {
            Long prev = (Long) lastRemountAttempts.get(normRoot);
            if (prev != null && (now - prev.longValue()) < REMOUNT_COOLDOWN_MS) {
                return false;
            }
            lastRemountAttempts.put(normRoot, new Long(now));
        }
        Process proc = null;
        boolean exited = false;
        int rc = -1;
        try {
            String cmd = "mount -uw '" + normRoot + "' >/dev/null 2>&1 || mount -u '" + normRoot + "' >/dev/null 2>&1";
            proc = Runtime.getRuntime().exec(new String[] { "/bin/ksh", "-c", cmd });
            long deadline = System.currentTimeMillis() + 2000L;
            while (System.currentTimeMillis() < deadline) {
                try {
                    rc = proc.exitValue();
                    exited = true;
                    break;
                } catch (IllegalThreadStateException waitEx) {
                    try { Thread.sleep(25L); } catch (InterruptedException ie) { break; }
                }
            }
            return exited && rc == 0;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (proc != null) {
                try { proc.getInputStream().close(); } catch (Throwable ignored2) {}
                try { proc.getErrorStream().close(); } catch (Throwable ignored2) {}
                try { proc.getOutputStream().close(); } catch (Throwable ignored2) {}
                if (!exited) {
                    try { proc.destroy(); } catch (Throwable ignored2) {}
                }
            }
        }
    }

    private static boolean canProbeWrite(File d) {
        if (d == null || !d.isDirectory() || !d.canWrite()) return false;
        return canProbeWriteDirect(d);
    }

    private static boolean canProbeWriteDirect(File d) {
        if (d == null) return false;
        File probe = new File(d, "ds1_write_probe.tmp");
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(probe);
            out.write('1');
            out.close();
            out = null;
            probe.delete();
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (out != null) {
                try { out.close(); } catch (Throwable ignored2) {}
            }
            try { if (probe.exists()) probe.delete(); } catch (Throwable ignored3) {}
        }
    }

    public static Calendar readCurrentCalendar() {
        try {
            Calendar mmi = com.a8d4.mmi.Ds1HwgRenderer.readMmiClock();
            if (mmi != null) return mmi;
        } catch (Throwable ignored) {}
        return Calendar.getInstance();
    }

    private static File nextUniqueCsvFile(File dir, boolean autoWot) {
        String base = nextFileName(dir, autoWot);
        File cand = new File(dir, base);
        if (!cand.exists()) return cand;
        String stem = base.endsWith(".csv") ? base.substring(0, base.length() - 4) : base;
        for (int n = 1; n < 1000; n++) {
            File alt = new File(dir, stem + "_" + n + ".csv");
            if (!alt.exists()) return alt;
        }
        return cand;
    }

    private static String nextFileName(File dir, boolean autoWot) {
        String tag = autoWot ? "_WOT" : "_M";
        Calendar cal = readCurrentCalendar();
        if (cal.get(Calendar.YEAR) >= 2020) {
            return cal.get(Calendar.YEAR) + "-"
                 + two(cal.get(Calendar.MONTH) + 1) + "-"
                 + two(cal.get(Calendar.DAY_OF_MONTH)) + "_"
                 + two(cal.get(Calendar.HOUR_OF_DAY)) + "."
                 + two(cal.get(Calendar.MINUTE)) + "."
                 + two(cal.get(Calendar.SECOND)) + "_log" + tag + ".csv";
        }
        int max = 0;
        String[] list = dir.list();
        for (int i = 0; list != null && i < list.length; i++) {
            if (list[i].startsWith("DS1_log_") && list[i].endsWith(".csv")) {
                try {
                    int end = 8;
                    while (end < list[i].length() && list[i].charAt(end) >= '0' && list[i].charAt(end) <= '9') end++;
                    if (end > 8) {
                        int n = Integer.parseInt(list[i].substring(8, end));
                        if (n > max) max = n;
                    }
                } catch (Throwable ignored) {}
            }
        }
        String num = String.valueOf(max + 1);
        while (num.length() < 4) num = "0" + num;
        return "DS1_log_" + num + tag + ".csv";
    }

    private static String two(int n) { return n < 10 ? "0" + n : String.valueOf(n); }

    private static final long VALID_CLOCK_EPOCH_MS = 1577836800000L; // 2020-01-01 00:00:00 UTC

    private static boolean allDigits(String s, int from, int to) {
        if (s == null || from < 0 || to > s.length() || from >= to) return false;
        for (int i = from; i < to; i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    public static boolean isDatedLogCsvName(String name) {
        if (name == null || name.length() < 15) return false;
        if (!name.toLowerCase().endsWith(".csv")) return false;
        return name.charAt(4) == '-' && name.charAt(7) == '-' && name.charAt(10) == '_'
                && allDigits(name, 0, 4) && allDigits(name, 5, 7) && allDigits(name, 8, 10);
    }

    public static boolean isFallbackLogCsvName(String name) {
        if (name == null || name.length() < 13) return false;
        if (!name.toLowerCase().endsWith(".csv")) return false;
        return name.startsWith("DS1_log_") && name.charAt(8) >= '0' && name.charAt(8) <= '9';
    }

    public static boolean isOwnLogCsvName(String name) {
        return isDatedLogCsvName(name) || isFallbackLogCsvName(name);
    }

    private static int parseFallbackLogSeq(String name) {
        int end = 8;
        while (end < name.length() && name.charAt(end) >= '0' && name.charAt(end) <= '9') end++;
        if (end <= 8) return -1;
        try { return Integer.parseInt(name.substring(8, end)); } catch (Throwable ignored) { return -1; }
    }

    private static boolean isOlderOwnLogCsv(File dir, String a, String b) {
        boolean aDated = isDatedLogCsvName(a);
        boolean bDated = isDatedLogCsvName(b);
        if (aDated && bDated) {
            return a.compareTo(b) < 0;
        }
        if (!aDated && !bDated) {
            int sa = parseFallbackLogSeq(a);
            int sb = parseFallbackLogSeq(b);
            if (sa >= 0 && sb >= 0 && sa != sb) return sa < sb;
            return a.compareTo(b) < 0;
        }
        long aMod = new File(dir, a).lastModified();
        long bMod = new File(dir, b).lastModified();
        boolean aValid = aMod >= VALID_CLOCK_EPOCH_MS;
        boolean bValid = bMod >= VALID_CLOCK_EPOCH_MS;
        if (aValid && bValid) {
            if (aMod != bMod) return aMod < bMod;
            return !aDated;
        }
        if (aValid != bValid) return !aValid;
        return !aDated;
    }

    private static volatile long simulatedFreeBytesForTest = -1L;

    public static void setSimulatedFreeBytesForTest(long bytes) {
        simulatedFreeBytesForTest = bytes;
    }

    public static boolean isNoSpaceError(Throwable t) {
        Throwable cur = t;
        for (int depth = 0; cur != null && depth < 4; depth++) {
            String m = cur.getMessage();
            String s = cur.toString();
            String low = ((m != null ? m : "") + " " + (s != null ? s : "")).toLowerCase();
            if (low.indexOf("no space") >= 0
                    || low.indexOf("enospc") >= 0
                    || low.indexOf("disk full") >= 0
                    || low.indexOf("not enough space") >= 0
                    || low.indexOf("insufficient space") >= 0
                    || low.indexOf("insufficient storage") >= 0) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }

    public static String formatWriteError(String prefix, Throwable t) {
        if (isNoSpaceError(t)) {
            return "SD card full (free space in File Mgr)";
        }
        String msg = null;
        if (t != null) {
            msg = t.getMessage();
            if (msg == null || msg.trim().length() == 0) {
                msg = t.getClass().getName();
            } else {
                msg = msg.trim();
            }
        } else {
            msg = "write failed";
        }
        return prefix + ": " + msg;
    }

    /** Parses POSIX / QNX `df -k` output (single-line or wrapped 2-line) into available bytes, or -1 if unparseable. */
    public static long parseDfAvailBytes(String dfOut) {
        if (dfOut == null || dfOut.length() == 0) return -1L;
        Vector tokens = new Vector();
        int n = dfOut.length();
        int start = 0;
        while (start < n) {
            int nl = dfOut.indexOf('\n', start);
            String line = (nl >= 0) ? dfOut.substring(start, nl) : dfOut.substring(start);
            start = (nl >= 0) ? (nl + 1) : n;
            line = line.trim();
            if (line.length() == 0) continue;
            String low = line.toLowerCase();
            if (low.startsWith("filesystem") || low.indexOf("1k-blocks") >= 0
                    || low.indexOf("1024-blocks") >= 0 || low.indexOf("available") >= 0
                    || low.indexOf("capacity") >= 0) {
                continue;
            }
            int i = 0;
            int ln = line.length();
            while (i < ln) {
                while (i < ln && line.charAt(i) <= ' ') i++;
                if (i >= ln) break;
                int b = i;
                while (i < ln && line.charAt(i) > ' ') i++;
                tokens.addElement(line.substring(b, i));
            }
        }
        if (tokens.size() < 4) return -1L;
        int availIdx = -1;
        for (int i = 3; i < tokens.size(); i++) {
            String tok = (String) tokens.elementAt(i);
            if (tok.length() >= 2 && tok.charAt(tok.length() - 1) == '%' && allDigits(tok, 0, tok.length() - 1)) {
                String tTok = (String) tokens.elementAt(i - 3);
                String uTok = (String) tokens.elementAt(i - 2);
                String aTok = (String) tokens.elementAt(i - 1);
                if (allDigits(tTok, 0, tTok.length())
                        && allDigits(uTok, 0, uTok.length())
                        && allDigits(aTok, 0, aTok.length())) {
                    availIdx = i - 1;
                    break;
                }
            }
        }
        if (availIdx < 0) return -1L;
        String availTok = (String) tokens.elementAt(availIdx);
        String totalTok = (String) tokens.elementAt(availIdx - 2);
        String usedTok = (String) tokens.elementAt(availIdx - 1);
        if (!allDigits(totalTok, 0, totalTok.length())
                || !allDigits(usedTok, 0, usedTok.length())
                || !allDigits(availTok, 0, availTok.length())) {
            return -1L;
        }
        try {
            long kb = Long.parseLong(availTok);
            if (kb < 0L) return -1L;
            if (kb > (Long.MAX_VALUE / 1024L)) return Long.MAX_VALUE;
            return kb * 1024L;
        } catch (Throwable ignored) {
            return -1L;
        }
    }

    /** Off-hot-path free-space query (QNX `df -k` with 1 s timeout and 60 s safe cache, or test override). Returns -1 if unknown. */
    public static long queryFreeBytes(File path) {
        return queryFreeBytes(path, false);
    }

    public static long queryFreeBytes(File path, boolean bypassCache) {
        long sim = simulatedFreeBytesForTest;
        if (sim >= 0L) return sim;
        if (path == null || !IS_QNX) return -1L;
        File target = path;
        while (target != null && !target.exists()) {
            target = target.getParentFile();
        }
        if (target == null) return -1L;
        String p = target.getPath();
        if (p == null || p.length() == 0) return -1L;
        for (int i = 0; i < p.length(); i++) {
            char c = p.charAt(i);
            if (c == '\'' || c < ' ') return -1L;
        }
        long now = System.currentTimeMillis();
        if (!bypassCache) {
            synchronized (freeBytesCacheLock) {
                if (p.equals(cachedFreeBytesPath)
                        && cachedFreeBytesVal >= FREE_BYTES_CACHE_MIN_SAFE
                        && now >= cachedFreeBytesAtMs
                        && (now - cachedFreeBytesAtMs) < FREE_BYTES_CACHE_TTL_MS) {
                    return cachedFreeBytesVal;
                }
            }
        }
        Process proc = null;
        java.io.InputStream in = null;
        try {
            proc = Runtime.getRuntime().exec(new String[] { "/bin/ksh", "-c", "df -kP '" + p + "' 2>/dev/null || df -k '" + p + "' 2>/dev/null" });
            in = proc.getInputStream();
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream(256);
            byte[] buf = new byte[256];
            long deadline = System.currentTimeMillis() + 1000L;
            boolean exited = false;
            while (System.currentTimeMillis() < deadline) {
                try {
                    while (in.available() > 0 && bos.size() < 2048) {
                        int r = in.read(buf, 0, Math.min(buf.length, 2048 - bos.size()));
                        if (r <= 0) break;
                        bos.write(buf, 0, r);
                    }
                } catch (Throwable ignoredRead) {}
                try {
                    proc.exitValue();
                    exited = true;
                    break;
                } catch (IllegalThreadStateException waitEx) {
                    try { Thread.sleep(20L); } catch (InterruptedException ie) { break; }
                }
            }
            if (!exited) return -1L;
            try {
                while (bos.size() < 2048) {
                    int r = in.read(buf, 0, Math.min(buf.length, 2048 - bos.size()));
                    if (r <= 0) break;
                    bos.write(buf, 0, r);
                }
            } catch (Throwable ignoredTail) {}
            long avail = parseDfAvailBytes(new String(bos.toByteArray(), "ISO-8859-1"));
            if (avail >= 0L) {
                synchronized (freeBytesCacheLock) {
                    cachedFreeBytesPath = p;
                    cachedFreeBytesVal = avail;
                    cachedFreeBytesAtMs = System.currentTimeMillis();
                }
            }
            return avail;
        } catch (Throwable ignored) {
            return -1L;
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
            if (proc != null) {
                try { proc.getErrorStream().close(); } catch (Throwable ignored) {}
                try { proc.getOutputStream().close(); } catch (Throwable ignored) {}
                try { proc.destroy(); } catch (Throwable ignored) {}
            }
        }
    }

    public static void trimOldestFiles(File dir, String keepFileName) {
        trimOldestFilesToLimit(dir, keepFileName, MAX_LOG_FILES);
    }

    public static void trimOldestFilesToLimit(File dir, String keepFileName, int maxFiles) {
        try {
            if (maxFiles < 0) maxFiles = 0;
            String[] list = dir.list();
            if (list == null || list.length <= maxFiles) return;
            Vector csvs = new Vector();
            for (int i = 0; i < list.length; i++) {
                if (isOwnLogCsvName(list[i])) csvs.addElement(list[i]);
            }
            while (csvs.size() > maxFiles) {
                int oldIdx = -1;
                for (int i = 0; i < csvs.size(); i++) {
                    String cand = (String) csvs.elementAt(i);
                    if (keepFileName != null && keepFileName.equals(cand)) continue;
                    if (oldIdx < 0 || isOlderOwnLogCsv(dir, cand, (String) csvs.elementAt(oldIdx))) {
                        oldIdx = i;
                    }
                }
                if (oldIdx < 0) break;
                String oldName = (String) csvs.elementAt(oldIdx);
                csvs.removeElementAt(oldIdx);
                if (new File(dir, oldName).delete()) {
                    invalidateFreeBytesCache();
                }
            }
        } catch (Throwable ignored) {}
    }

    private void closeQuietly() {
        BufferedOutputStream s = outStream;
        outStream = null;
        writerStreamOpen = false;
        if (s != null) {
            try { s.flush(); } catch (Throwable ignored) {}
            try { s.close(); } catch (Throwable ignored) {}
        }
    }

    private static void appendFixed(StringBuffer sb, double v, int digits) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return;
        if (digits < 0) digits = 0;
        if (digits > 4) digits = 4;
        long p = 1;
        for (int i = 0; i < digits; i++) p *= 10;
        boolean neg = v < 0;
        long m = (long) Math.floor(Math.abs(v) * p + 0.5);
        if (neg && m != 0) sb.append('-');
        sb.append(m / p);
        if (digits > 0) {
            long rem = m % p;
            sb.append('.');
            if (digits == 1) {
                sb.append(rem);
            } else if (digits == 2) {
                if (rem < 10) sb.append('0');
                sb.append(rem);
            } else if (digits == 3) {
                if (rem < 10) sb.append("00");
                else if (rem < 100) sb.append('0');
                sb.append(rem);
            } else {
                if (rem < 10) sb.append("000");
                else if (rem < 100) sb.append("00");
                else if (rem < 1000) sb.append('0');
                sb.append(rem);
            }
        }
    }
}
