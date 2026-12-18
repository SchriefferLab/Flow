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
 static void headers(InputStream in)throws Exception{
  if(!line(in).matches("HTTP/1\\.[01] 200.*"))throw new IOException();
  for(int i=0;i<80;i++)if(line(in).isEmpty())return;
  throw new IOException();
 }
 static String request(int port,boolean full)throws Exception{
  long t=SystemClock.elapsedRealtime();
  String host="speed.cloudflare.com";
  int bytes=full?5000000:256;
  try(Socket raw=new Socket()){
   raw.connect(new InetSocketAddress("127.0.0.1",port),1500);raw.setSoTimeout(5500);
   String token=android.util.Base64.encodeToString(("probe:"+Profile.checkKey).getBytes("UTF-8"),2);
   raw.getOutputStream().write(("CONNECT "+host+":443 HTTP/1.1\r\nHost: "+host+":443\r\nProxy-Authorization: Basic "+token+"\r\n\r\n").getBytes("US-ASCII"));
   headers(raw.getInputStream());
   try(SSLSocket ssl=(SSLSocket)((SSLSocketFactory)SSLSocketFactory.getDefault()).createSocket(raw,host,443,true)){
    SSLParameters params=ssl.getSSLParameters();params.setEndpointIdentificationAlgorithm("HTTPS");ssl.setSSLParameters(params);
    ssl.setSoTimeout(6000);ssl.startHandshake();
    ssl.getOutputStream().write(("GET /__down?bytes="+bytes+" HTTP/1.1\r\nHost: "+host+"\r\nAccept-Encoding: identity\r\nConnection: close\r\n\r\n").getBytes("US-ASCII"));
    InputStream in=new BufferedInputStream(ssl.getInputStream());headers(in);
    long start=SystemClock.elapsedRealtime();
    byte[] buf=new byte[16384];int read=0;
    while(read<bytes){
     int n=in.read(buf,0,Math.min(buf.length,bytes-read));if(n<0)throw new IOException();
     read+=n;if(SystemClock.elapsedRealtime()-t>(full?45000:12000))throw new IOException();
    }
    return (start-t)+" ms"+(full?" · "+String.format(Locale.US,"%.2f Mbps",bytes*.008/Math.max(1,SystemClock.elapsedRealtime()-start)):"");
   }
  }
 }
 static int fastest(JSONArray nodes,int current,int entry){
  CompletionService<Integer> jobs=new ExecutorCompletionService<>(workers);
  int count=Math.min(nodes.length(),12);
  for(int i=0;i<count;i++){
   final int index=(current+i)%nodes.length();
   jobs.submit(()->{
    if(index==entry)return -1;
    JSONObject n=nodes.getJSONObject(index);
    try(Socket socket=new Socket()){socket.connect(new InetSocketAddress(n.getString("server"),n.getInt("port")),2000);return index;}
   });
  }
  long until=SystemClock.elapsedRealtime()+2400;
  for(int i=0;i<count;i++)try{
   Future<Integer> f=jobs.poll(Math.max(1,until-SystemClock.elapsedRealtime()),TimeUnit.MILLISECONDS);
   if(f==null)break;int n=f.get();if(n>=0)return n;
  }catch(Exception ignored){}
  return current;
 }
 static long unpack(long n){
  long value=n&0x3fffffffL;int shift=(int)((n>>>30)&3);
  return shift==0?value:(value<<(10*shift))/100;
 }
}
