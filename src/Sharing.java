package io.flowvpn.mobile;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

// Own each TCP relay so disabling one adapter also drops its established clients.
final class Sharing {
 final Map<String,Relay> relays=new HashMap<>();
 synchronized String sync(JSONObject ips,int port){
  JSONObject result=new JSONObject();
  for(String key:new String[]{"hot","usb","adb"}){
   String ip=ips.optString(key);
   Relay old=relays.get(key);
   if(old!=null&&(!ip.equals(old.ip)||port!=old.port||old.server.isClosed())){
    old.close();relays.remove(key);
   }
   if(ip.isEmpty())continue;
   try{
    if(!relays.containsKey(key))relays.put(key,new Relay(ip,port));
    result.put(key,ip);
   }catch(Exception ignored){}
  }
  return result.toString();
 }
 void stop(){sync(new JSONObject(),0);}
 static class Relay {
  final String ip;
  final int port;
  final ServerSocket server;
  final Set<Socket> sockets=ConcurrentHashMap.newKeySet();
  Relay(String host,int dest)throws IOException{
   ip=host;port=dest;
   server=new ServerSocket(7897,24,InetAddress.getByName(host));
   Check.workers.execute(()->{
    try{
     while(!server.isClosed()){
      Socket client=server.accept();
      if(sockets.size()>=128){client.close();continue;}
      sockets.add(client);
      Check.workers.execute(()->connect(client));
     }
    }catch(IOException e){close();}
   });
  }
  void connect(Socket client){
   Socket core=new Socket();sockets.add(core);
   try{
    if(server.isClosed())return;
    core.connect(new InetSocketAddress("127.0.0.1",port),2000);
    client.setSoTimeout(180000);core.setSoTimeout(180000);
    Check.workers.execute(()->copy(client,core));copy(core,client);
   }catch(IOException ignored){}finally{drop(client);drop(core);}
  }
  void copy(Socket a,Socket b){
   try{
    InputStream in=a.getInputStream();OutputStream out=b.getOutputStream();
    byte[] buf=new byte[32768];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
   }catch(IOException ignored){}finally{drop(a);drop(b);}
  }
  void drop(Socket s){sockets.remove(s);try{s.close();}catch(IOException ignored){}}
  void close(){try{server.close();}catch(IOException ignored){}for(Socket s:sockets)drop(s);}
 }
}
