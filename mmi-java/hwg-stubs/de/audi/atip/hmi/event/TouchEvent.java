package de.audi.atip.hmi.event;

public class TouchEvent extends ATIPEvent {
    private int code;
    private int x;
    private int y;

    public TouchEvent() {
    }

    public TouchEvent(int code, int x, int y) {
        this.code = code;
        this.x = x;
        this.y = y;
    }

    public int getCode() {
        return this.code;
    }

    public int getX() {
        return this.x;
    }

    public int getY() {
        return this.y;
    }
}
