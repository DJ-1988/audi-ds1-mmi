package de.audi.atip.hmi.modelaccess;

public interface ChoiceModelGUI {
    int getValue();
    void itemSelected(int index, int terminalId);
}
