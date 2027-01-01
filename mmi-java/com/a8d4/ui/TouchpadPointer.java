package com.a8d4.ui;

/**
 * Capacitive MMI 3G+ touchpad pointer with 2.5-second idle timeout.
 * Appears on touch/move, hides automatically when finger is off the pad
 * for IDLE_TIMEOUT_MS, and yields click priority back to rotary knob.
 * Java 1.4 / IBM J9 2.3 compatible.
 */
public final class TouchpadPointer {
    public static final int SCREEN_W = 800;
    public static final int SCREEN_H = 480;
    public static final long IDLE_TIMEOUT_MS = 2500L;
    public static final long TAP_MAX_MS = 230L;
    public static final int TAP_MAX_TRAVEL_PX = 10;

    private int x = SCREEN_W / 2;
    private int y = SCREEN_H / 2;
    private int restX = 0;
    private int restY = 0;
    private int speedQuarterPx = 8; // 2 px per pad unit
    private long lastTouchAtMs = 0L;
    private long lastKnobAtMs = 0L;
    private long touchDownAtMs = 0L;
    private int travelPx = 0;
    private boolean wasVisibleOnDown = false;
    private boolean fingerDown = false;

    public synchronized void onTouchStart() {
        long now = System.currentTimeMillis();
        wasVisibleOnDown = (lastTouchAtMs > 0L) && ((now - lastTouchAtMs) < IDLE_TIMEOUT_MS);
        fingerDown = true;
        restX = 0;
        restY = 0;
        travelPx = 0;
        touchDownAtMs = now;
        lastTouchAtMs = now;
    }

    public synchronized void onTouchMove(int dxUnits, int dyUnits) {
        fingerDown = true;
        restX += dxUnits * speedQuarterPx;
        restY += dyUnits * speedQuarterPx;
        int dx = restX / 4;
        int dy = restY / 4;
        restX -= dx * 4;
        restY -= dy * 4;
        travelPx += Math.abs(dx) + Math.abs(dy);
        x = Math.max(0, Math.min(SCREEN_W - 1, x + dx));
        y = Math.max(0, Math.min(SCREEN_H - 1, y + dy));
        lastTouchAtMs = System.currentTimeMillis();
    }

    /**
     * Ends a touchpad gesture.
     * @return true ONLY when this was a fast tap and cursor was ALREADY visible before the 2.5s timeout elapsed.
     */
    public synchronized boolean onTouchRelease() {
        long now = System.currentTimeMillis();
        boolean fastTap = wasVisibleOnDown
                && (now - touchDownAtMs) <= TAP_MAX_MS
                && travelPx <= TAP_MAX_TRAVEL_PX;
        fingerDown = false;
        wasVisibleOnDown = false;
        lastTouchAtMs = now;
        return fastTap;
    }

    public synchronized void onKnobTurn() {
        lastKnobAtMs = System.currentTimeMillis();
    }

    /** True while finger is on pad or within IDLE_TIMEOUT_MS after release. */
    public synchronized boolean isVisible() {
        if (fingerDown) return true;
        if (lastTouchAtMs <= 0L) return false;
        return (System.currentTimeMillis() - lastTouchAtMs) < IDLE_TIMEOUT_MS;
    }

    /** True when pointer was used more recently than knob and is still visible. */
    public synchronized boolean pointerWinsClick() {
        return isVisible() && lastTouchAtMs >= lastKnobAtMs;
    }

    public synchronized int getX() { return x; }
    public synchronized int getY() { return y; }
    public synchronized void setSpeedQuarterPx(int s) { speedQuarterPx = Math.max(1, s); }
}
