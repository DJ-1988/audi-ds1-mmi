package de.dreisoft.lsd;

import java.util.Dictionary;
import org.osgi.framework.ServiceRegistration;

public interface IServiceDelegator {
    ServiceRegistration createServiceRegistration(String clazz, Object service, Dictionary properties);
    ServiceRegistration createServiceRegistration(String[] clazzes, Object service, Dictionary properties);
}
