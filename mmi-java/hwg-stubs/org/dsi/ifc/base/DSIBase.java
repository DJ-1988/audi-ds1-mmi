package org.dsi.ifc.base;

public interface DSIBase {
    void setNotification(short[] attrIds, DSIListener listener);
    void setNotification(short attrId, DSIListener listener);
    void setNotification(DSIListener listener);
}
