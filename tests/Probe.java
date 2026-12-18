package io.flowvpn.mobile;
import android.app.*;
import java.net.*;
import java.io.*;
import org.json.*;
public class Probe extends Main {
 public void onCreate(android.os.Bundle b){
  super.onCreate(b);
  ui.postDelayed(()->web.evaluateJavascript("JSON.stringify([typeof refreshFlow,typeof vpnState,!!document.querySelector('.power'),JSON.parse(FlowNative.apps()).length>0])",v->android.util.Log.i("FlowTest","UI "+v)),2400);
  new Thread(()->{
   try{
    android.util.Log.i("FlowTest","usb="+Tunnel.addresses(this,new JSONObject().put("usb",true)).has("usb"));
    JSONObject p=Profile.parse("proxies:\n - {name: Test, type: http, server: 127.0.0.1, port: 17998}");
    Profile.load(this,p,new JSONObject(),new JSONObject().put("test","127.0.0.1"));
    android.util.Log.i("FlowTest","loaded "+Profile.core.nativeCoreVersion());
    try(ServerSocket dest=new ServerSocket(17998,1,InetAddress.getByName("127.0.0.1"))){
     dest.setSoTimeout(3500);
     for(boolean auth:new boolean[]{false,true}){
      try(Socket s=new Socket("127.0.0.1",7897)){
       s.setSoTimeout(3500);
       String header=auth?"Proxy-Authorization: Basic "+android.util.Base64.encodeToString(("flow:"+Profile.secret).getBytes(),2)+"\r\n":"";
       s.getOutputStream().write(("CONNECT example.invalid:443 HTTP/1.1\r\nHost: example.invalid:443\r\n"+header+"\r\n").getBytes());
       if(!auth)android.util.Log.i("FlowTest","blocked "+new BufferedReader(new InputStreamReader(s.getInputStream())).readLine());
       else try(Socket a=dest.accept()){a.setSoTimeout(2500);android.util.Log.i("FlowTest","forward "+new BufferedReader(new InputStreamReader(a.getInputStream())).readLine());}
      }
     }
    }
    JSONObject usb=Tunnel.addresses(this,new JSONObject().put("usb",true));
    if(usb.has("usb")){
     Profile.secret="localTestOnly";
     p.getJSONArray("nodes").getJSONObject(0).put("port",17999);
     int port=Check.port();
     Profile.load(this,p,new JSONObject().put("relayPort",port),new JSONObject().put("relay","127.0.0.1"));
     Sharing relay=new Sharing();relay.sync(usb,port);
     try(ServerSocket dst=new ServerSocket(17999,1,InetAddress.getByName("127.0.0.1"))){
      dst.setSoTimeout(7000);
      try(Socket a=dst.accept()){
       a.setSoTimeout(2500);
       BufferedReader in=new BufferedReader(new InputStreamReader(a.getInputStream()));
       if(!in.readLine().startsWith("CONNECT example.invalid:443 "))throw new IOException();
       while(!in.readLine().isEmpty()){}
       a.getOutputStream().write("HTTP/1.1 200 OK\r\n\r\n".getBytes());
       if("ping".equals(in.readLine()))a.getOutputStream().write("Flow-USB-ok\r\n".getBytes());
      }
     }finally{relay.stop();}
    }
   }catch(Throwable t){android.util.Log.e("FlowTest","error",t);}
   finally{if(Profile.core!=null)Profile.core.nativeReset();ui.postDelayed(this::finish,5000);}
  }).start();
 }
}
