package de.audi.atip.hmi.event;

import de.audi.atip.timer.Timer;
import de.audi.atip.timer.TimerListener;

public class TimerSyncer implements TimerListener {
    private final TimerListener target;
    public TimerSyncer(TimerListener target) { this.target = target; }
    public void fireTimer(Timer timer) { if (target != null) target.fireTimer(timer); }
    public void cancelTimer(Timer timer) { if (target != null) target.cancelTimer(timer); }
}
