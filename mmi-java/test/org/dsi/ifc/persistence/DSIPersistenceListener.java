package org.dsi.ifc.persistence;

import org.dsi.ifc.base.DSIListener;

public interface DSIPersistenceListener extends DSIListener {
    void readInt(int namespace, long key, int value, int status);
}
