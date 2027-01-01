package de.audi.tghu.hmi.view;

import de.audi.atip.hmi.HMITerminal;
import de.audi.atip.hmi.IRootWindow;

public class HMITerminalImpl implements HMITerminal {
    public int getTerminalID() { return 0; }
    public HWGManager getHWGManager() { return null; }
    public FontLoader getFontLoader() { return null; }
    public IRootWindow getRootWindow() { return null; }
}
