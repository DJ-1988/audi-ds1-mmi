package de.audi.tghu.fwhmi;

import de.audi.atip.hmi.event.JoystickEvent;
import de.audi.atip.hmi.event.KeyEvent;
import de.audi.atip.hmi.event.MoveEvent;
import de.audi.atip.hmi.event.TouchEvent;
import de.audi.atip.hmi.event.WheelButtonEvent;
import java.util.Vector;

public class KeyEventDistributor {
    private Vector b;
    private Vector c;
    private IRootWindowImpl d;

    public int superKeyPressedCount = 0;
    public int superKeyReleasedCount = 0;
    public int superKeyTurnedCount = 0;
    public int superKeyMovedCount = 0;
    public int superTouchPadCount = 0;
    public int lastSuperKeyCode = -1;
    public int lastSuperWheelKeyCode = -1;

    public KeyEventDistributor(Vector hardkeyListeners, IRootWindowImpl rootWindow) {
        this.b = hardkeyListeners;
        this.d = rootWindow;
    }

    public void setTouchpadListeners(Vector v) {
        this.c = v;
    }

    public void keyPressed(KeyEvent e) {
        superKeyPressedCount++;
        lastSuperKeyCode = (e != null) ? e.getKeyCode() : -1;
    }

    public void keyReleased(KeyEvent e) {
        superKeyReleasedCount++;
        lastSuperKeyCode = (e != null) ? e.getKeyCode() : -1;
    }

    public void keyTurned(WheelButtonEvent e) {
        superKeyTurnedCount++;
        lastSuperWheelKeyCode = (e != null) ? e.getKeyCode() : -1;
    }

    public void keyMoved(JoystickEvent e) {
        superKeyMovedCount++;
    }

    public void touchPadPressed(TouchEvent e) {
        superTouchPadCount++;
    }

    public void touchPadReleased(TouchEvent e) {
        superTouchPadCount++;
    }

    public void touchPadApproached(TouchEvent e) {
        superTouchPadCount++;
    }

    public void touchPadAbandoned(TouchEvent e) {
        superTouchPadCount++;
    }

    public void touchPadCharactersRecognized(TouchEvent e) {
        superTouchPadCount++;
    }

    public void touchPadPositionMoved(MoveEvent e) {
        superTouchPadCount++;
    }
}
