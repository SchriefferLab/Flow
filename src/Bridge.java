package com.github.kr328.clash.core.bridge;
import kotlinx.coroutines.CompletableDeferred;
public class Bridge {
 static {System.loadLibrary("bridge");}
 public native void nativeInit(String home,String version,int sdk);
 public native void nativeReset();
 public native void nativeHealthCheck(CompletableDeferred callback,String group);
 public native String nativeQueryGroup(String group,String sort);
 public native void nativeNotifyInstalledAppChanged(String apps);
 public native void nativeNotifyDnsChanged(String servers);
 public native long nativeQueryTrafficTotal();
 public native long nativeQueryTrafficNow();
 public native void nativeLoad(CompletableDeferred callback,String dir);
 public native void nativeStartTun(int fd,String stack,String gateway,String portal,String dns,TunInterface cb);
 public native void nativeStopTun();
 public native String nativeCoreVersion();
}
interface FetchCallback {void report(String s);void complete(String s);}
interface LogcatInterface {void received(String s);}
class ClashException extends Exception {public ClashException(String s){super(s);}}
class Content {public static int open(String s){return -1;}}
