package org.dsi.ifc.persistence;

import org.dsi.ifc.base.DSIBase;

public interface DSIPersistence extends DSIBase {
    void readInt(int namespace, long key, boolean force);
}
