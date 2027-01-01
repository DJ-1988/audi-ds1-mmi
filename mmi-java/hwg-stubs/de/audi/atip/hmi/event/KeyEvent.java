package de.audi.atip.hmi.event;

public class KeyEvent extends ATIPEvent {
    private int keyCode;

    public KeyEvent() {
    }

    public KeyEvent(ATIPEventListener src, int a, long t, int b, int code, int c) {
        this.keyCode = code;
    }

    public int getKeyCode() {
        return this.keyCode;
    }

    protected void setKeyCodeInternal(int code) {
        this.keyCode = code;
    }
}
