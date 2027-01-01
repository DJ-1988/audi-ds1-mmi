package de.audi.tghu.dsitrace;

import com.a8d4.ds1.CarGpsMonitor;
import com.a8d4.mmi.Ds1RuntimeHook;
import de.dreisoft.lsd.IServiceDelegateConfigurator;
import de.dreisoft.lsd.IServiceDelegator;
import java.io.PrintWriter;
import java.util.Dictionary;
import java.util.Enumeration;
import org.osgi.framework.ServiceRegistration;

/**
 * Bootclasspath TraceConfigurator implementation for MMI 3G+ K0942_3.
 * Intercepts DSINavigation and DSIPersistence service registrations cleanly (returning
 * null so OSGi service wiring stays 100% stock) while keeping stock DSITracer inactive.
 * Java 1.4 / IBM J9 2.3 compatible.
 */
public class TraceConfigurator implements IServiceDelegateConfigurator {
    /** Checked by stock K0942_3 TraceActivator.start(); true disables trace file spam cleanly. */
    public static volatile boolean DEACTIVATED = true;

    public TraceConfigurator() {
    }

    public void initConfigurator() throws Exception {
        try {
            Ds1RuntimeHook.getInstance().startAsync();
        } catch (Throwable ignored) {
        }
    }

    public ServiceRegistration getServiceRegistration(IServiceDelegator delegator, String[] clazzes,
                                                      Object service, Dictionary properties) {
        try {
            if (delegator != null && clazzes != null && service != null) {
                for (int i = 0; i < clazzes.length; i++) {
                    String cls = clazzes[i];
                    if ("org.dsi.ifc.navigation.DSINavigation".equals(cls)
                            || "org.dsi.ifc.persistence.DSIPersistence".equals(cls)) {
                        CarGpsMonitor.getInstance().onDsiServiceRegistered(delegator, cls, service, properties);
                    }
                }
            }
        } catch (Throwable ignored) {
            // NEVER throw into ServiceDelegator or wrap any stock service registration.
        }
        return null;
    }

    // Stock K0942_3 TraceActivator compatibility methods
    public Enumeration getAllAppenders() {
        try {
            Ds1RuntimeHook.getInstance().startAsync();
        } catch (Throwable ignored) {
        }
        return null;
    }

    public boolean isEnabled_PrintingConfiguration() {
        return false;
    }

    public boolean getBooleanOption(String key) {
        return false;
    }

    public void printScopeConfiguration(PrintWriter pw) {
    }
}
