package de.audi.atip.timer;

public class Timer {
    public Timer(long delayMs, boolean singleShot, TimerListener listener) {}
    public void start() {}
    public void restart() {}
    public void cancel() {}
    public boolean isRunning() { return false; }
    public void setDelay(long delayMs) {}
}
