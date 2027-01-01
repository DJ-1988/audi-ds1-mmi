package de.audi.atip.hmi.event;

public class WheelButtonEvent extends KeyEvent {
    private int direction;
    private int clickCount;

    public WheelButtonEvent() {
        setKeyCodeInternal(17);
    }

    public WheelButtonEvent(int direction, int clickCount) {
        this(17, direction, clickCount);
    }

    public WheelButtonEvent(int keyCode, int direction, int clickCount) {
        super(null, 0, 0L, 0, keyCode, 0);
        this.direction = direction;
        this.clickCount = clickCount;
    }

    public int getDirection() {
        return this.direction;
    }

    public int getClickCount() {
        return this.clickCount;
    }
}
