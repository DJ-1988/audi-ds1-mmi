package org.dsi.ifc.navigation;

import org.dsi.ifc.base.DSIListener;

public interface DSINavigationListener extends DSIListener {
    void updateSoPosPosition(Object pos, int validFlag);
}
