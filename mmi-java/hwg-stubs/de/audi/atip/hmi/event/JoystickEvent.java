package de.audi.atip.hmi.event;

public class JoystickEvent extends KeyEvent {
    public JoystickEvent() {
    }

    public JoystickEvent(int keyCode) {
        super(null, 0, 0L, 0, keyCode, 0);
    }
}
