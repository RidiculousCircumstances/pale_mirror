import org.junit.platform.launcher.*;
import org.junit.platform.launcher.core.*;
import org.junit.platform.launcher.listeners.*;
import org.junit.platform.engine.*;
import org.junit.platform.engine.discovery.*;
import org.junit.platform.engine.support.descriptor.*;
import java.util.*;
import java.io.*;
public class Batch implements TestExecutionListener {
 static PrintWriter log;
 public static void main(String[] a)throws Exception {
 log=new PrintWriter(new FileOutputStream(a[0],true),true);
 var b=LauncherDiscoveryRequestBuilder.request().filters(TagFilter.excludeTags("annual-audit","scale-audit"));
 for(int i=1;i<a.length;i++) b.selectors(a[i].contains("#")?DiscoverySelectors.selectMethod(a[i]):DiscoverySelectors.selectClass(a[i]));
 LauncherFactory.create().execute(b.build(),new Batch());
 }
 public void executionFinished(TestIdentifier t,TestExecutionResult r){
 if(!t.isTest()&&r.getStatus()==TestExecutionResult.Status.SUCCESSFUL)return;
 var x=t.getSource().orElse(null);
 String c=x instanceof MethodSource m?m.getClassName():t.getUniqueId();
 String m=x instanceof MethodSource z?z.getMethodName():"CONTAINER";
 var err=r.getThrowable().orElse(null);
 String trace="";
 if(err!=null){
 var e=err;while(e.getCause()!=null&&e.getCause()!=e)e=e.getCause();
 trace=e.toString().replaceAll("[\\t\\n\\r]+"," ");trace=trace.substring(0,Math.min(220,trace.length()));
 for(var f:e.getStackTrace())if(f.getClassName().startsWith("io.farfrontier.")) trace+=" | "+f.getFileName()+":"+f.getLineNumber();
 }
 log.println(c+"\t"+m+"\t"+r.getStatus()+"\t"+trace);
 }
}
