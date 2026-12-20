package io.flowvpn.mobile;
import java.net.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;
import org.json.*;
import android.os.SystemClock;

final class Check {
 static final ExecutorService workers=Executors.newCachedThreadPool();
 static int port()throws Exception{
  try(ServerSocket socket=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){return socket.getLocalPort();}
 }
 static String line(InputStream in)throws Exception{
  StringBuilder s=new StringBuilder();
  for(int i=0;i<8192;i++){int ch=in.read();if(ch<0)throw new EOFException();if(ch==10)return s.toString().trim();s.append((char)ch);}
  throw new IOException();
 }
 static void headers(InputStream in,int expected)throws Exception{
  String status=line(in);
  if(!status.matches("HTTP/1\\.[01] "+expected+"( .*)?"))throw new IOException();
  for(int i=0;i<80;i++)if(line(in).isEmpty())return;
  throw new IOException();
 }
 static final class Result {
  final boolean ok;
  final String description;
  Result(boolean ok,String description){this.ok=ok;this.description=description;}
 }
 static Result verify(int port){
  Result first=probe(port,false,false);
  if(first.ok||first.description.startsWith("本地"))return first;
  Result second=probe(port,false,true);
  if(second.ok||first.description.equals(second.description))return second;
  return new Result(false,first.description+" / "+second.description);
 }
 static String request(int port,boolean full)throws Exception{
  Result result=probe(port,full,false);
  if(!result.ok)throw new IOException(result.description);
  return result.description;
 }
 static Result probe(int port,boolean full,boolean backup){
  return probe(port,full,backup,full?5000000:256);
 }
 static Result probe(int port,boolean full,boolean backup,int bytes){
  long t=SystemClock.elapsedRealtime();
  String host=backup?"www.gstatic.com":"speed.cloudflare.com";
  String stage="本地检测端口";

  try(Socket raw=new Socket()){
   raw.connect(new InetSocketAddress("127.0.0.1",port),1500);raw.setSoTimeout(5500);
   String token=android.util.Base64.encodeToString(("probe:"+Profile.checkKey).getBytes("UTF-8"),2);
   raw.getOutputStream().write(("CONNECT "+host+":443 HTTP/1.1\r\nHost: "+host+":443\r\nProxy-Authorization: Basic "+token+"\r\n\r\n").getBytes("US-ASCII"));
   stage="代理握手";
   headers(raw.getInputStream(),200);
   stage="代理链路或 TLS 握手";
   try(SSLSocket ssl=(SSLSocket)((SSLSocketFactory)SSLSocketFactory.getDefault()).createSocket(raw,host,443,true)){
    SSLParameters params=ssl.getSSLParameters();params.setEndpointIdentificationAlgorithm("HTTPS");ssl.setSSLParameters(params);
    ssl.setSoTimeout(6000);ssl.startHandshake();
    stage="检测站点响应";
    String path=backup?"/generate_204":"/__down?bytes="+bytes;
    ssl.getOutputStream().write(("GET "+path+" HTTP/1.1\r\nHost: "+host+"\r\nAccept-Encoding: identity\r\nConnection: close\r\n\r\n").getBytes("US-ASCII"));
    InputStream in=new BufferedInputStream(ssl.getInputStream());headers(in,backup?204:200);
    if(backup)return new Result(true,"备用 HTTPS · "+(SystemClock.elapsedRealtime()-t)+" ms");
    long start=SystemClock.elapsedRealtime();
    byte[] buf=new byte[16384];int read=0;
    while(read<bytes){
     int n=in.read(buf,0,Math.min(buf.length,bytes-read));if(n<0)throw new IOException();
     read+=n;if(SystemClock.elapsedRealtime()-t>(full?45000:12000))throw new IOException();
    }
    return new Result(true,(full?"":"代理 HTTPS · ")+(start-t)+" ms"+(full?" · "+String.format(Locale.US,"%.2f Mbps",bytes*.008/Math.max(1,SystemClock.elapsedRealtime()-start)):""));
   }
  }catch(SSLHandshakeException e){return new Result(false,"代理链路或 TLS 握手失败");}
  catch(SocketTimeoutException e){return new Result(false,stage+"超时");}
  catch(Exception e){return new Result(false,stage+"失败");}
 }
 static JSONArray measure(int count)throws Exception{
  kotlinx.coroutines.CompletableDeferred callback=new kotlinx.coroutines.CompletableDeferred();
  Profile.core.nativeHealthCheck(callback,"FlowChecks");
  callback.done.get(60,TimeUnit.SECONDS);
  JSONArray results=new JSONObject(Profile.core.nativeQueryGroup("FlowChecks","default")).getJSONArray("proxies");
  JSONArray values=new JSONArray();
  for(int n=0;n<count;n++)values.put(-1);
  for(int n=0;n<results.length();n++){
   JSONObject item=results.getJSONObject(n);
   int i=Integer.parseInt(item.getString("name").substring(5));
   int delay=item.optInt("delay",-1);
   if(i>=0&&i<count&&delay>0&&delay<65535)values.put(i,delay);
  }
  return values;
 }
 static int fastest(android.content.Context c,JSONObject profile,JSONObject settings,int current)throws Exception{
  JSONObject test=new JSONObject(settings.toString()).put("testLimit",12).put("node",current);
  test.remove("relayPort");test.remove("probePort");
  Map<Integer,Integer> trials=new LinkedHashMap<>();
  try{
   Profile.load(c,profile,test,new JSONObject(),trials);
   JSONArray delays=measure(profile.getJSONArray("nodes").length());
   return choose(trials,delays,current,port->probe(port,false,false,65536).ok);
  }catch(Exception unavailable){return current;}
  finally{if(Profile.core!=null)Profile.core.nativeReset();}
 }
 static int choose(Map<Integer,Integer> trials,JSONArray delays,int current,java.util.function.IntPredicate download)throws Exception{
  List<Integer> ranked=new ArrayList<>();
  for(int i:trials.keySet())if(delays.optInt(i)>0)ranked.add(i);
  ranked.sort(Comparator.comparingInt(i->delays.optInt(i)));
  if(ranked.size()<2)return ranked.isEmpty()?current:ranked.get(0);
  CompletionService<Integer> done=new ExecutorCompletionService<>(workers);
  List<Future<Integer>> jobs=new ArrayList<>();
  long deadline=SystemClock.elapsedRealtime()+3500;
  try{
   for(int i:ranked.subList(0,Math.min(3,ranked.size()))){
    int port=trials.get(i);
    jobs.add(done.submit(()->download.test(port)?i:-1));
   }
   for(int n=0;n<jobs.size();n++){
    Future<Integer> next=done.poll(deadline-SystemClock.elapsedRealtime(),TimeUnit.MILLISECONDS);
    if(next==null)break;
    try{int winner=next.get();if(winner>=0)return winner;}catch(ExecutionException ignored){}
   }
   return ranked.get(0);
  }finally{for(Future<?> job:jobs)job.cancel(true);}
 }
 static long unpack(long n){
  long value=n&0x3fffffffL;int shift=(int)((n>>>30)&3);
  return shift==0?value:(value<<(10*shift))/100;
 }
}
