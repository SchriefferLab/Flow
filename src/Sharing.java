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
  for(String key:new String[]{"hot","usb","usbLink"}){
   String ip=ips.optString(key);
   int prefix="usbLink".equals(key)?ips.optInt("usbPrefix",-1):0;
   if("usbLink".equals(key)&&(prefix<24||prefix>30))ip="";
   Relay old=relays.get(key);
   if(old!=null&&(!ip.equals(old.ip)||port!=old.port||prefix!=old.prefix||old.server.isClosed())){
    old.close();relays.remove(key);
   }
   if(ip.isEmpty())continue;
   try{
    if(!relays.containsKey(key))relays.put(key,new Relay(ip,port,prefix));
    result.put(key,ip);
   }catch(Exception ignored){}
  }
  return result.toString();
 }
 void stop(){sync(new JSONObject(),0);}
 // USB Link speaks plain HTTP proxy to the RNDIS gateway, without credentials.
 // Restrict this opt-in listener to the USB subnet. Never accept the phone itself.
 static boolean usbPeer(InetAddress local,InetAddress peer,int prefix){
  if(prefix<24||prefix>30||!(local instanceof Inet4Address)||!(peer instanceof Inet4Address)
    ||!local.isSiteLocalAddress()||local.equals(peer))return false;
  byte[] a=local.getAddress(),b=peer.getAddress();
  int mask=(1<<(32-prefix))-1;
  // Convert before XOR so IPv4 octets on opposite sides of 127 stay in the same /24.
  int gateway=a[3]&255,client=b[3]&255;
  return a[0]==b[0]&&a[1]==b[1]&&a[2]==b[2]&&((gateway^client)&~mask)==0
    &&(client&mask)!=0&&(client&mask)!=mask;
 }
 static void authorizeHttp(InputStream from,OutputStream to)throws IOException{
  // Only the private loopback hop receives Flow's authorization header.
  ByteArrayOutputStream request=new ByteArrayOutputStream();
  int end=0;
  while(end!=0x0d0a0d0a){
   int ch=from.read();
   if(ch<0||ch==0||request.size()>=32768)throw new IOException();
   request.write(ch);end=(end<<8)|ch;
  }
  String[] lines=request.toString("ISO-8859-1").split("\r\n");
  if(lines.length==0||!lines[0].matches("(CONNECT [^\\s/]+:[0-9]{1,5}|[A-Z]+ http://\\S+) HTTP/1\\.[01]"))throw new IOException();
  StringBuilder header=new StringBuilder(lines[0]).append("\r\n");
  for(int i=1;i<lines.length;i++){
   String field=lines[i];
   int colon=field.indexOf(':');
   if(colon<1||field.contains("\r")||field.contains("\n")||Character.isWhitespace(field.charAt(0)))throw new IOException();
   if(!"Proxy-Authorization".equalsIgnoreCase(field.substring(0,colon).trim()))header.append(field).append("\r\n");
  }
  String auth=android.util.Base64.encodeToString(("flow:"+Profile.secret).getBytes("UTF-8"),android.util.Base64.NO_WRAP);
  header.append("Proxy-Authorization: Basic ").append(auth).append("\r\n\r\n");
  to.write(header.toString().getBytes("ISO-8859-1"));
 }
 static class Relay {
  final String ip;
  final int port,prefix;
  final ServerSocket server;
  final Set<Socket> sockets=ConcurrentHashMap.newKeySet();
  Relay(String host,int dest,int prefix)throws IOException{
   this.prefix=prefix;
   ip=host;port=dest;
   server=new ServerSocket(prefix==0?7897:27890,24,InetAddress.getByName(host));
   Check.workers.execute(()->{
    try{
     while(!server.isClosed()){
      Socket client=server.accept();
      if(sockets.size()>=128||!accepts(client)){client.close();continue;}
      sockets.add(client);
      Check.workers.execute(()->connect(client));
     }
    }catch(IOException e){close();}
   });
  }
  boolean accepts(Socket client){
   return prefix==0||usbPeer(client.getLocalAddress(),client.getInetAddress(),prefix);
  }
  void connect(Socket client){
   Socket core=new Socket();sockets.add(core);
   try{
    if(server.isClosed())return;
    client.setTcpNoDelay(true);
    core.setTcpNoDelay(true);
    core.connect(new InetSocketAddress("127.0.0.1",port),2000);
    InputStream incoming=new BufferedInputStream(client.getInputStream(),8192);
    if(prefix!=0){
     client.setSoTimeout(8000);
     authorizeHttp(incoming,core.getOutputStream());
    }
    client.setSoTimeout(180000);core.setSoTimeout(180000);
    InputStream outgoing=core.getInputStream();
    Check.workers.execute(()->copy(incoming,client,core));copy(outgoing,core,client);
   }catch(IOException ignored){}finally{drop(client);drop(core);}
  }
  void copy(InputStream in,Socket a,Socket b){
   try{
    OutputStream out=b.getOutputStream();
    byte[] buf=new byte[32768];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
   }catch(IOException ignored){}finally{drop(a);drop(b);}
  }
  void drop(Socket s){sockets.remove(s);try{s.close();}catch(IOException ignored){}}
  void close(){try{server.close();}catch(IOException ignored){}for(Socket s:sockets)drop(s);}
 }
}
