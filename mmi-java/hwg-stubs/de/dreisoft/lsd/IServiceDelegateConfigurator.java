package de.dreisoft.lsd;

import java.util.Dictionary;
import org.osgi.framework.ServiceRegistration;

public interface IServiceDelegateConfigurator {
    void initConfigurator() throws Exception;
    ServiceRegistration getServiceRegistration(IServiceDelegator delegator, String[] clazzes, Object service, Dictionary properties);
}
