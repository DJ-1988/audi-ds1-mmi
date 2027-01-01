package de.audi.tghu.fwhmi;

import de.audi.atip.hmi.IRootWindow;
import de.audi.atip.hmi.event.KeyListener;
import de.audi.atip.hmi.view.Screen;
import java.util.Vector;

public class IRootWindowImpl implements IRootWindow {
    protected int terminalID;
    private Vector a = new Vector();
    private Vector b = new Vector();
    private KeyEventDistributor c;
    protected Screen currentScreen;

    public IRootWindowImpl() {
        this(0);
    }

    public IRootWindowImpl(int tid) {
        this.terminalID = tid;
        this.c = new KeyEventDistributor(this.a, this);
        this.c.setTouchpadListeners(this.b);
    }

    public static IRootWindow getInstance(int id) {
        return null;
    }

    public void addHardkeyListener(KeyListener listener) {
        if (listener != null) this.a.addElement(listener);
    }

    public void setCurrentScreen(Screen s) {
        this.currentScreen = s;
    }

    public Screen getCurrentScreen() {
        return this.currentScreen;
    }

    public KeyEventDistributor getKeyEventDistributor() {
        return this.c;
    }

    public void repaint() {
    }
}
