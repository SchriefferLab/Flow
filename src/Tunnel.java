package io.flowvpn.mobile;
import android.app.*;
import android.content.*;
import android.net.*;
import android.os.*;
import java.net.*;
import java.util.*;
import org.json.*;
import com.github.kr328.clash.core.bridge.TunInterface;

public final class Tunnel extends VpnService implements TunInterface {
 static volatile long since;
 static volatile boolean pending;
 static volatile String health="未连接",test="",detail="等待连接";
 static volatile int active=-1,probePort;

 static volatile boolean verified;
 static volatile Tunnel current;
 final Sharing sharing=new Sharing();
 int relayPort,epoch,failures,switches;
 long nextCheck;
 boolean checking,initialChoice;

 Network upstream;
 String upstreamDns;
 static boolean requested(JSONObject s){return s.optBoolean("hot")||s.optBoolean("usb")||s.optBoolean("adb")||s.optBoolean("usbLink");}
 void stopSharing(){sharing.stop();endpoints="{}";}
 static void afterDisconnect(JSONObject s)throws JSONException{
  if(!s.optBoolean("keepSharing"))s.put("hot",false).put("usb",false).put("adb",false).put("usbLink",false);
 }
 void syncSharing()throws Exception{
  JSONObject s=settings();
  if(!verified||!requested(s)){stopSharing();return;}
  endpoints=sharing.sync(addresses(this,s),relayPort);
 }
 JSONObject settings()throws Exception{return new JSONObject(getSharedPreferences("flow",0).getString("ui","{}"));}
 void verify(){
  if(checking||pending||since==0)return;
  checking=true;
  int generation=epoch,port=probePort;
  Check.workers.execute(()->{
   Check.Result result=Check.verify(port);
   handler.post(()->{
    if(generation!=epoch||since==0)return;
    checking=false;
    verified=result.ok;
    health=verified?"线路可用":"验证失败";
    detail=result.description;
    if(verified){initialChoice=false;failures=0;switches=0;}else{failures++;stopSharing();}
    nextCheck=SystemClock.elapsedRealtime()+(verified?45000:15000);
    notifyState(health);
    try{
     JSONObject s=settings();
     if(verified)syncSharing();
     else if((s.optBoolean("failover")&&failures>=2||initialChoice&&s.optBoolean("auto")&&switches==0)&&switches<3){
      int n=Profile.read(this).getJSONArray("nodes").length();
      int candidate=(active+1)%n;
      if(s.optBoolean("multi")&&candidate==s.optInt("entry"))candidate=(candidate+1)%n;
      if(candidate!=active){
       switches++;failures=0;
       startService(new Intent(this,Tunnel.class).setAction(START).putExtra("candidate",candidate));
      }
     }
    }catch(Exception e){stopSharing();}
   });
  });
 }
 static volatile String error="", endpoints="{}";
 static final String STOP="io.flowvpn.STOP", START="io.flowvpn.START";
 private boolean live;
 private String filter="";
 private final Handler handler=new Handler(Looper.getMainLooper());
 final ConnectivityManager.NetworkCallback networkEvents=new ConnectivityManager.NetworkCallback(){
  private void refresh(){
   if(since==0||pending)return;
   handler.removeCallbacks(watch);
   handler.postDelayed(watch,120);
  }
  public void onAvailable(Network n){refresh();}
  public void onLost(Network n){refresh();}
  public void onLinkPropertiesChanged(Network n,LinkProperties lp){refresh();}
 };
 public void onCreate(){
  super.onCreate();
  try{getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(networkEvents,handler);}
  catch(RuntimeException ignored){} // The periodic check remains active.
 }
 public void markSocket(int fd){protect(fd);}
 static InetSocketAddress endpoint(String address)throws Exception{
  int colon=address.lastIndexOf(':');
  String ip=address.substring(0,colon);
  if(ip.startsWith("["))ip=ip.substring(1,ip.length()-1);
  return new InetSocketAddress(android.net.InetAddresses.parseNumericAddress(ip),Integer.parseInt(address.substring(colon+1)));
 }
 public int querySocketUid(int proto,String src,String dst){
  if(Build.VERSION.SDK_INT>=29)try{
   return getSystemService(ConnectivityManager.class).getConnectionOwnerUid(proto,endpoint(src),endpoint(dst));
  }catch(Exception ignored){}
  return -1;
 }
 static JSONObject addresses(Context c,JSONObject s)throws Exception{
  JSONObject out=new JSONObject();
  if(s.optBoolean("adb"))out.put("adb","127.0.0.1");
  if(!s.optBoolean("usb")&&!s.optBoolean("hot")&&!s.optBoolean("usbLink"))return out;
  ConnectivityManager cm=c.getSystemService(ConnectivityManager.class);
  HashSet<String> upstream=new HashSet<>();
  for(Network n:cm.getAllNetworks()){
   LinkProperties lp=cm.getLinkProperties(n);if(lp!=null)upstream.add(lp.getInterfaceName());
  }
  for(NetworkInterface face:Collections.list(NetworkInterface.getNetworkInterfaces())){
   String name=face.getName();
   if(upstream.contains(name)||!face.isUp())continue;
   String key=name.matches("(rndis|usb|ncm)[0-9]+")?"usb":name.matches("(ap|wlan|swlan|softap)[0-9]+")?"hot":"";
   if(key.isEmpty())continue;
   for(InterfaceAddress address:face.getInterfaceAddresses()){
    InetAddress ip=address.getAddress();
    if(!(ip instanceof Inet4Address)||!ip.isSiteLocalAddress())continue;
    if(s.optBoolean(key))out.put(key,ip.getHostAddress());
    int prefix=address.getNetworkPrefixLength();
    if("usb".equals(key)&&s.optBoolean("usbLink")&&prefix>=24&&prefix<=30)
     out.put("usbLink",ip.getHostAddress()).put("usbPrefix",prefix);
   }
  }
  return out;
 }
 void notifyState(String text){
  NotificationManager nm=getSystemService(NotificationManager.class);
  nm.createNotificationChannel(new NotificationChannel("vpn","VPN",NotificationManager.IMPORTANCE_LOW));
  PendingIntent stop=PendingIntent.getService(this,0,new Intent(this,Tunnel.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE);
  Notification n=new Notification.Builder(this,"vpn").setSmallIcon(R.drawable.logo).setContentTitle("Flow").setContentText(text)
    .setContentIntent(PendingIntent.getActivity(this,1,new Intent(this,Main.class),PendingIntent.FLAG_IMMUTABLE)).setOngoing(true)
    .addAction(new Notification.Action.Builder(null,"断开",stop).build()).build();
  startForeground(7,n);
 }
 public int onStartCommand(Intent i,int flags,int id){
  if(i==null||STOP.equals(i.getAction())){shutdown(id);return START_NOT_STICKY;}
  pending=true;epoch++;checking=false;verified=false;stopSharing();health="正在配置";notifyState(health);
  boolean first=since==0;
  if(first){switches=0;failures=0;initialChoice=true;test="";}
  Profile.work.execute(()->{
   try{
    if(prepare(this)!=null)throw new Exception();
    JSONObject s=new JSONObject(getSharedPreferences("flow",0).getString("ui","{}"));
    boolean rotate=i.getBooleanExtra("rotate",false);
    if(first||rotate)Profile.sharePassword(this,s.optBoolean("keepSharing"),first,rotate);
    JSONArray options=Profile.read(this).getJSONArray("nodes");
    probePort=Check.port();do{relayPort=Check.port();}while(relayPort==probePort);
    test="";

    int entry=s.optBoolean("multi")?s.optInt("entry",-1):-1;
    int index=i.getIntExtra("candidate",!first&&active>=0&&!i.getBooleanExtra("pick",false)?active:s.optInt("node"));
    if(i.getBooleanExtra("pick",false)){switches=0;failures=0;initialChoice=false;}
    if(index==entry)index=s.optInt("node");
    if(s.optBoolean("auto")&&first)index=Check.fastest(this,Profile.read(this),s,index);
    if(index==entry||index<0||index>=options.length())throw new Exception();
    s.put("node",index).put("probePort",probePort).put("relayPort",relayPort);
    JSONObject ips=new JSONObject().put("relay","127.0.0.1");
    boolean split=s.optBoolean("split"),exclude=s.optBoolean("exclude");
    JSONArray selected=s.optJSONArray("selected");
    boolean v6=s.optBoolean("v6");
    String stack=Policy.stack(s);
    String wanted=(split?exclude+String.valueOf(selected):"all")+v6+stack;
    Builder b=new Builder().setSession("Flow").setMtu(9000).addAddress("172.19.0.1",30).addDnsServer("172.19.0.2").addRoute("0.0.0.0",0);
    if(Build.VERSION.SDK_INT>=29)b.setMetered(false);
    if(v6)b.addAddress("fdfe:dcba:9876::1",126).addRoute("::",0).addDnsServer("fdfe:dcba:9876::2");
    if(split&&!exclude){
     if(selected==null||selected.length()==0)throw new IllegalArgumentException();
     for(int x=0;x<selected.length();x++)b.addAllowedApplication(selected.getString(x));
    }else{
     b.addDisallowedApplication(getPackageName());
     if(split&&selected!=null)for(int x=0;x<selected.length();x++)b.addDisallowedApplication(selected.getString(x));
    }
    Profile.load(this,Profile.read(this),s,ips);
    if(!live||!wanted.equals(filter)){
     ParcelFileDescriptor fd=b.establish();if(fd==null)throw new Exception();
     Profile.core.nativeStartTun(fd.detachFd(),stack,"172.19.0.1/30"+(v6?",fdfe:dcba:9876::1/126":""),"172.19.0.2"+(v6?",fdfe:dcba:9876::2":""),"0.0.0.0"+(v6?",::":""),this);
     live=true;filter=wanted;
    }
    current=this;active=index;nextCheck=0;detail="正在验证代理链路";
    if(since==0)since=System.currentTimeMillis();
    health="隧道已启动";notifyState(health);pending=false;
    handler.removeCallbacks(watch);handler.post(watch);
   }catch(Throwable t){error="启动失败，请检查节点、应用名单和 VPN 授权";closeCore();stopSelf(id);}
  });
  return START_NOT_STICKY;
 }
 final Runnable watch=new Runnable(){public void run(){
  if(since==0||pending)return;
  try{
   Network now=getSystemService(ConnectivityManager.class).getActiveNetwork();
   String dns=Profile.systemDns(Tunnel.this,now);
   if(!Objects.equals(now,upstream)||!dns.equals(upstreamDns)){
    upstream=now;upstreamDns=dns;epoch++;checking=false;verified=false;
    health="验证中";detail="网络变化，重新验证";nextCheck=0;stopSharing();
    Profile.core.nativeNotifyDnsChanged(dns);
   }
   if(now==null){health="网络不可用";detail="未检测到上游网络";verified=false;stopSharing();}
   else{
    if(SystemClock.elapsedRealtime()>=nextCheck)verify();
    if(verified)syncSharing();
   }
  }catch(Exception e){stopSharing();}
  handler.postDelayed(this,2000);
 }};
 void closeCore(){
  handler.removeCallbacks(watch);stopSharing();active=-1;current=null;verified=false;health="未连接";detail="等待连接";
  if(Profile.core!=null){if(live)Profile.core.nativeStopTun();Profile.core.nativeReset();}
  try{
   JSONObject prefs=settings();afterDisconnect(prefs);
   getSharedPreferences("flow",0).edit().putString("ui",prefs.toString()).apply();
  }catch(Exception ignored){}
  live=false;since=0;pending=false;endpoints="{}";stopForeground(true);
 }
 void shutdown(int id){epoch++;stopSharing();pending=true;Profile.work.execute(()->{closeCore();if(id==0)stopSelf();else stopSelf(id);});}
 public void onRevoke(){shutdown(0);}
 public void onDestroy(){
  try{getSystemService(ConnectivityManager.class).unregisterNetworkCallback(networkEvents);}
  catch(RuntimeException ignored){}
  epoch++;stopSharing();handler.removeCallbacks(watch);super.onDestroy();}
}
