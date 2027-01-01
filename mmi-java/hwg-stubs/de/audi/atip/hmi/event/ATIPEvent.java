package de.audi.atip.hmi.event;

public class ATIPEvent {
    private boolean consumed;

    public void consume() {
        this.consumed = true;
    }

    public boolean isConsumed() {
        return this.consumed;
    }

    public void setConsumed(boolean c) {
        this.consumed = c;
    }

    public int getID() {
        return 0;
    }
}
