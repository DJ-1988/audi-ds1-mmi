package de.audi.atip.hmi.event;

public interface KeyListener {
    void keyPressed(KeyEvent e);
    void keyReleased(KeyEvent e);
    void keyTurned(WheelButtonEvent e);
    void keyMoved(JoystickEvent e);
}
