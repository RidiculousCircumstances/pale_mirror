import org.junit.platform.launcher.*;
import org.junit.platform.launcher.core.*;
import org.junit.platform.engine.discovery.*;
import java.util.*;
class Discover {
 public static void main(String[] args){
 var b=LauncherDiscoveryRequestBuilder.request();
 for(String name:args)b.selectors(DiscoverySelectors.selectClass(name));
 var plan=LauncherFactory.create().discover(b.build());
 for(var r:plan.getRoots())for(var t:plan.getDescendants(r))if(t.isTest())System.out.println(t.getUniqueId());
 }}
