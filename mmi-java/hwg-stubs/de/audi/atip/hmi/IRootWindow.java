package de.audi.atip.hmi;

import de.audi.atip.hmi.event.KeyListener;
import de.audi.atip.hmi.view.Screen;

public interface IRootWindow {
    void addHardkeyListener(KeyListener listener);
    Screen getCurrentScreen();
    void repaint();
}
