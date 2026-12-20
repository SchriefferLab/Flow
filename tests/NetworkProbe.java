package io.flowvpn.mobile;
import android.util.Log;
import java.net.*;
import java.io.*;
import org.json.*;

// Exercise the real HTTP inbound and outbound with a fixed HTTPS destination.
// No VPN permission, installed profiles or LAN listeners are used.
public class NetworkProbe extends android.app.Activity {
 static void pipe(Socket from,Socket to){
  try{
   byte[] buf=new byte[8192];int n;
   while((n=from.getInputStream().read(buf))!=-1)to.getOutputStream().write(buf,0,n);
   to.shutdownOutput();
  }catch(IOException ignored){}
 }
 static void forward(ServerSocket listener,String host){
  try(Socket local=listener.accept();Socket target=new Socket()){
   local.setSoTimeout(9000);
   String first=Check.line(local.getInputStream());
   if(!first.startsWith("CONNECT "+host+":443 "))throw new IOException("unexpected destination");
   while(!Check.line(local.getInputStream()).isEmpty()){}
   target.connect(new InetSocketAddress(host,443),5000);
   target.setSoTimeout(9000);
   local.getOutputStream().write("HTTP/1.1 200 OK\r\n\r\n".getBytes("US-ASCII"));
   Check.workers.execute(()->pipe(local,target));
   pipe(target,local);
  }catch(Exception e){Log.w("FlowNet","relay "+e.getClass().getSimpleName());}
 }
 // System and Mixed must bind a real local address even in this isolated test.
 // Exercise a synthetic TUN without registering an Android VPN or changing routes.
 static void testTun(String stack)throws Exception{
  android.os.ParcelFileDescriptor[] pair=android.os.ParcelFileDescriptor.createSocketPair();
  try(android.os.ParcelFileDescriptor peer=pair[1]){
   Profile.core.nativeStartTun(pair[0].detachFd(),stack,"127.0.0.1/30","127.0.0.2","0.0.0.0",
    new com.github.kr328.clash.core.bridge.TunInterface(){
     public int querySocketUid(int proto,String src,String dst){return -1;}
     public void markSocket(int fd){}
    });
   try{
    byte[] query=android.util.Base64.decode("RQAAOAABAABAESKLrBMAAawTAAKx3QA1ACQAABI0AQAAAQAAAAAAAAVzcGVlZAR0ZXN0AAABAAE=",0),response=new byte[2048];
    android.system.Os.write(peer.getFileDescriptor(),query,0,query.length);
    android.system.StructPollfd poll=new android.system.StructPollfd();
    poll.fd=peer.getFileDescriptor();poll.events=(short)android.system.OsConstants.POLLIN;
    if(android.system.Os.poll(new android.system.StructPollfd[]{poll},2500)<=0)throw new AssertionError(stack+" timeout");
    int n=android.system.Os.read(poll.fd,response,0,response.length);
    if(n<=query.length||response[28]!=18||response[29]!=52||response[35]!=1)throw new AssertionError(stack+" DNS "+n);
    Log.i("FlowNet",stack+" synthetic TUN DNS passed");
   }finally{Profile.core.nativeStopTun();}
  }
 }
 // Loopback fixture for the real USB Link CONNECT path. No tethering or VPN changes.
 void linkTest(){
  Sharing sharing=new Sharing();
  try(ServerSocket target=new ServerSocket(0,2,InetAddress.getByName("127.0.0.1"))){
   InetAddress local=InetAddress.getByName("192.168.42.129");
   InetAddress low=InetAddress.getByName("192.168.42.69"),high=InetAddress.getByName("192.168.42.207");
   if(!Sharing.usbPeer(low,high,24)||!Sharing.usbPeer(high,low,24)
     ||Sharing.usbPeer(low,high,25)||Sharing.usbPeer(high,low,25)
     ||Sharing.usbPeer(low,InetAddress.getByName("192.168.42.255"),24)
     ||Sharing.usbPeer(low,InetAddress.getByName("192.168.42.0"),24))throw new AssertionError("IPv4 unsigned octets");
   if(!Sharing.usbPeer(local,InetAddress.getByName("192.168.42.130"),24)
     ||Sharing.usbPeer(local,local,24)||Sharing.usbPeer(local,InetAddress.getByName("192.168.43.130"),24)
     ||Sharing.usbPeer(local,InetAddress.getByName("192.168.42.128"),30)
     ||Sharing.usbPeer(local,InetAddress.getByName("192.168.42.131"),30)
     ||Sharing.usbPeer(local,InetAddress.getByName("192.168.42.135"),30))throw new AssertionError("subnet");
   if(Tunnel.addresses(this,new JSONObject().put("usbLink",true)).has("usbLink"))throw new AssertionError("unexpected tether");
   Log.i("FlowLink","USB subnet and no-interface checks passed");
   int port=Check.port();
   JSONObject p=Profile.parse("proxies:\n - {name: Demo, type: http, server: 127.0.0.1, port: "+target.getLocalPort()+"}");
   Profile.load(this,p,new JSONObject().put("relayPort",port),new JSONObject().put("relay","127.0.0.1"));
   Sharing.Relay relay=new Sharing.Relay("127.0.0.1",port,24){
    boolean accepts(Socket client){return client.getInetAddress().isLoopbackAddress();}
   };
   sharing.relays.put("usbLink",relay);
   target.setSoTimeout(25000);
   Log.i("FlowLink","ready");
   try(Socket server=target.accept()){
    server.setSoTimeout(6000);
    InputStream in=server.getInputStream();
    if(!Check.line(in).startsWith("CONNECT example.invalid:443 "))throw new IOException("destination");
    for(String header;(header=Check.line(in)).length()>0;){
     if(header.toLowerCase(java.util.Locale.ROOT).startsWith("proxy-authorization:"))throw new IOException("unexpected credentials");
    }
    server.getOutputStream().write("HTTP/1.1 200 OK\r\n\r\n".getBytes("US-ASCII"));
    if(!"ping".equals(Check.line(in)))throw new IOException("payload");
    server.getOutputStream().write("Flow-Link-ok\r\n".getBytes("US-ASCII"));
    if(!"close".equals(Check.line(in)))throw new IOException("close");
    sharing.stop();
    if(!relay.server.isClosed())throw new AssertionError("port still open");
    Log.i("FlowLink","CONNECT, payload, credential isolation and close passed");
   }
  }catch(Throwable t){Log.e("FlowLink","failed",t);}
  finally{sharing.stop();if(Profile.core!=null)Profile.core.nativeReset();runOnUiThread(this::finish);}
 }
 public void onCreate(android.os.Bundle b){
  super.onCreate(b);
  if(getIntent().getBooleanExtra("linkTest",false)){Profile.work.execute(this::linkTest);return;}
  if(getIntent().getBooleanExtra("cloud",false)){
   new Thread(()->{
    try{
     android.net.ConnectivityManager cm=getSystemService(android.net.ConnectivityManager.class);
     for(String host:new String[]{"codex-cloud-backend.chatgpt.com","chatgpt.com","ab.chatgpt.com","auth.openai.com"}){
      if(!cm.getNetworkCapabilities(cm.getActiveNetwork()).hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN))return;
      HttpURLConnection h=(HttpURLConnection)new URL("https://"+host+"/").openConnection();
      try{
       h.setInstanceFollowRedirects(false);h.setConnectTimeout(6000);h.setReadTimeout(6500);
       Log.i("FlowCloud",host+" "+h.getResponseCode()+" "+h.getContentType()+" challenge="+h.getHeaderField("cf-mitigated"));
      }catch(Exception e){Log.i("FlowCloud",host+" "+e.getClass().getSimpleName());}
      finally{h.disconnect();}
     }
    }catch(Exception error){Log.i("FlowCloud",error.getClass().getSimpleName());}finally{runOnUiThread(this::finish);}
   }).start();
   return;
  }
  if(getIntent().getBooleanExtra("benchmark",false)){
   new Thread(()->{
    try{
     android.net.ConnectivityManager cm=getSystemService(android.net.ConnectivityManager.class);
     if(!cm.getNetworkCapabilities(cm.getActiveNetwork()).hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)){
      Log.w("FlowBench","No VPN for probe");return;
     }
     for(int i=0;i<2;i++){
      HttpURLConnection h=(HttpURLConnection)new URL("https://speed.cloudflare.com/__down?bytes=2000000").openConnection();
      h.setConnectTimeout(7500);h.setReadTimeout(8000);h.setUseCaches(false);
      h.setRequestProperty("Accept-Encoding","identity");
      long start=System.nanoTime();int size=0;
      try(InputStream in=h.getInputStream()){
       long first=System.nanoTime();byte[] buf=new byte[32768];int n;
       while((n=in.read(buf))>0&&size<2000000)size+=n;
       Log.i("FlowBench","bytes="+size+" header_ms="+(first-start)/1000000+" total_ms="+(System.nanoTime()-start)/1000000);
      }finally{h.disconnect();}
     }
    }catch(Exception e){Log.e("FlowBench",e.getClass().getSimpleName());}
    finally{runOnUiThread(this::finish);}
   }).start();
   return;
  }
  Profile.work.execute(()->{
   try(ServerSocket listener=new ServerSocket(0,2,InetAddress.getByName("127.0.0.1"))){
    listener.setSoTimeout(10000);
    java.util.Map<Integer,Integer> samples=new java.util.LinkedHashMap<>();
    for(int k=0;k<5;k++)samples.put(k,k);
    JSONArray delays=new JSONArray("[12,25,41,48,-1]");
    if(Check.choose(samples,delays,4,k->k==1)!=1||Check.choose(samples,delays,4,k->k>=3)!=0
      ||Check.choose(samples,new JSONArray(),4,k->true)!=4)throw new AssertionError("auto selection");
    Log.i("FlowNet","auto selection and fallback passed");
    int port=Check.port();
    JSONObject p=Profile.parse("proxies:\n - {name: Test, type: http, server: 127.0.0.1, port: "+listener.getLocalPort()+"}");
    Profile.load(this,p,new JSONObject().put("doh",true),new JSONObject());
    String selected=getIntent().getStringExtra("stack");
    if(selected==null){for(String stack:Policy.STACKS)testTun(stack);}
    else if(java.util.Arrays.asList(Policy.STACKS).contains(selected)){
     testTun(selected);return;
    }
    Profile.core.nativeReset();
    Profile.load(this,p,new JSONObject().put("probePort",port).put("fallback",false),new JSONObject());
    Check.workers.execute(()->forward(listener,"speed.cloudflare.com"));
    Log.i("FlowNet","HTTPS: "+Check.request(port,false));
    Check.workers.execute(()->{
     try(Socket blocked=listener.accept()){
      blocked.setSoTimeout(3000);
      if(!Check.line(blocked.getInputStream()).startsWith("CONNECT speed.cloudflare.com:443 "))throw new AssertionError();
      while(!Check.line(blocked.getInputStream()).isEmpty()){}
      blocked.getOutputStream().write("HTTP/1.1 200 OK\r\n\r\n".getBytes("US-ASCII"));
      blocked.getInputStream().read();
     }catch(Exception e){Log.e("FlowNet","simulated outage",e);return;}
     forward(listener,"www.gstatic.com");
    });
    Check.Result result=Check.verify(port);
    Log.i("FlowNet","backup: "+result.description);
    if(!result.ok||!result.description.startsWith("备用"))throw new AssertionError();
   }catch(Throwable e){Log.e("FlowNet","request",e);}
   finally{if(Profile.core!=null)Profile.core.nativeReset();runOnUiThread(this::finish);}
  });
 }
}
