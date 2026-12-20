package io.flowvpn.mobile;
import java.io.*;
import android.os.*;
import android.util.Log;
import org.json.*;
public class UiProbe extends Main {
 public void onCreate(Bundle b){
  super.onCreate(b);
  ui.postDelayed(()->{
   names="[\"香港 01\",\"东京 01\",\"新加坡 01\"]";linkCount=2;
   js("refreshFlow();document.querySelector('[data-a=split]').click();goBack()");
  },7000);
  ui.postDelayed(()->js("document.querySelector('[data-a=line]').click()"),7600);
  ui.postDelayed(()->js("document.querySelector('[data-a=multi]').click()"),8200);
  ui.postDelayed(()->web.evaluateJavascript("[document.querySelectorAll('button[data-a^=via]').length,JSON.parse(FlowNative.state()).multi]",v->Log.i("FlowUI","candidates and enabled="+v)),8800);
  ui.postDelayed(()->js("goBack()"),10000);
  ui.postDelayed(()->web.evaluateJavascript("document.querySelector('[data-a=multi]').getAttribute('aria-checked')",v->Log.i("FlowUI","after cancel="+v)),10600);
  ui.postDelayed(()->{
   Log.i("FlowUI","alpha="+web.getAlpha()+" ready="+ready+" enabled="+web.isEnabled());
   web.evaluateJavascript("document.querySelector('[data-a=settings]').click();JSON.parse(FlowNative.apps()).length>0",v->Log.i("FlowUI","apps="+v));
  },2300);
  ui.postDelayed(()->web.evaluateJavascript("document.getAnimations().forEach(a=>a.finish());let im=new Image();im.src='https://icons.flow.invalid/'+JSON.parse(FlowNative.apps())[0][0];window.probeImage=im",null),2700);
  ui.postDelayed(()->web.evaluateJavascript("document.querySelector('[data-a=apps]').click()",null),3000);
  ui.postDelayed(()->web.evaluateJavascript("document.getAnimations().forEach(a=>a.finish());let sw=document.querySelector('[data-a=split]');if(sw&&sw.getAttribute('aria-checked')==='false')sw.click();document.querySelectorAll('.appIcon').forEach(x=>x.loading='eager')",null),3800);
  ui.postDelayed(()->web.evaluateJavascript("[document.querySelectorAll('.appIcon').length,probeImage.naturalWidth,document.querySelector('.sheet').getAttribute('aria-label')]",v->Log.i("FlowUI","page="+v+" alpha="+web.getAlpha()+" enabled="+web.isEnabled())),6100);
  ui.postDelayed(()->web.evaluateJavascript("Array.from(document.querySelectorAll('.appIcon')).map(x=>x.naturalWidth).filter(x=>x>0).length",v->Log.i("FlowUI","loaded icons="+v)),6600);
  Profile.work.execute(()->{
   try{
    for(boolean keep:new boolean[]{true,false}){
     JSONObject options=new JSONObject().put("hot",true).put("usb",true).put("adb",true).put("usbLink",true).put("keepSharing",keep);
     Tunnel.afterDisconnect(options);
     if(options.getBoolean("hot")!=keep||options.getBoolean("usb")!=keep||options.getBoolean("adb")!=keep||options.getBoolean("usbLink")!=keep)throw new AssertionError();
    }
    Log.i("FlowUI","sharing preferences passed");
    Profile.sharePassword(this,true,true,true);
    String retained=Profile.secret;
    Profile.secret="";
    Profile.sharePassword(this,true,true,false);
    if(!retained.equals(Profile.secret))throw new AssertionError();
    Profile.sharePassword(this,false,true,false);
    if(retained.equals(Profile.secret))throw new AssertionError();
    Log.i("FlowUI","encrypted password restore and reset passed");
    String yaml="proxies:\n - {name: Test, type: http, server: 127.0.0.1, port: 18080}\n - {name: Second, type: http, server: 127.0.0.1, port: 18081}";
    Profile.importStream(this,new ByteArrayInputStream(yaml.getBytes("UTF-8")),"");
    try{Profile.importStream(this,new ByteArrayInputStream("proxies: []".getBytes()),"");throw new AssertionError();}
    catch(IOException expected){}
    Profile.data=null;
    Log.i("FlowUI","saved after rejection="+Profile.read(this).getJSONArray("nodes").length());
    String nativeYaml=yaml+"\nproxy-groups:\n - {name: Choose, type: select, proxies: [Test, Second]}\nrules:\n - DOMAIN-SUFFIX,example.com,DIRECT\n - DOMAIN,route.test,Choose\n - GEOIP,CN,DIRECT\n - GEOSITE,cn,DIRECT\n - PROCESS-NAME,io.flowvpn.probe,DIRECT\n - MATCH,Choose\ndns: {enable: true, listen: '0.0.0.0:5454', nameserver: [223.5.5.5]}\nexternal-controller: 0.0.0.0:9999\n";
    JSONObject sample=Profile.parse(nativeYaml);
    JSONObject policy=sample.getJSONObject("policy");
    if(Policy.count(policy)!=6||policy.has("external-controller")||policy.getJSONObject("dns").has("listen"))throw new AssertionError();
    JSONObject embedded=Profile.parse("proxy-providers:\n  Demo:\n    type: inline\n    payload:\n      - {name: Only, type: http, server: 127.0.0.1, port: 18081}\nproxy-groups:\n - {name: Choose, type: select, use: [Demo]}");
    if(!"Only".equals(embedded.getJSONObject("policy").getJSONArray("proxy-groups").getJSONObject(0).getJSONArray("proxies").getString(0)))throw new AssertionError();
    int relay=Check.port();
    Profile.load(this,sample,new JSONObject().put("node",1).put("relayPort",relay),new JSONObject().put("relay","127.0.0.1"));
    String now=new JSONObject(Profile.core.nativeQueryGroup("Choose","default")).getString("now");
    if(!"Second".equals(now))throw new AssertionError("manual choice");
    try(java.net.ServerSocket target=new java.net.ServerSocket(18081,2,java.net.InetAddress.getByName("127.0.0.1"));
        java.net.Socket client=new java.net.Socket("127.0.0.1",relay)){
     target.setSoTimeout(3000);
     String auth=android.util.Base64.encodeToString(("flow:"+Profile.secret).getBytes("UTF-8"),android.util.Base64.NO_WRAP);
     client.getOutputStream().write(("CONNECT route.test:443 HTTP/1.1\r\nHost: route.test:443\r\nProxy-Authorization: Basic "+auth+"\r\n\r\n").getBytes("UTF-8"));
     try(java.net.Socket incoming=target.accept()){
      incoming.setSoTimeout(2000);
      if(!Check.line(incoming.getInputStream()).startsWith("CONNECT route.test:443 "))throw new AssertionError();
      Log.i("FlowUI","rule to selected proxy via authenticated loopback passed");
     }
    }
    Profile.core.nativeReset();
    Profile.load(this,sample,new JSONObject().put("node",1).put("followGroups",true),new JSONObject());
    if(!"Test".equals(new JSONObject(Profile.core.nativeQueryGroup("Choose","default")).getString("now")))throw new AssertionError("subscription choice");
    Profile.core.nativeReset();
    Log.i("FlowUI","native groups, manual override, GEOIP and GEOSITE passed");
    String linked="dns: {proxy-server-nameserver: ['https://dns.alidns.com/dns-query', 'http://example.invalid', '127.0.0.1']}\n"+yaml;
    Profile.importStream(this,new ByteArrayInputStream(linked.getBytes("UTF-8")),"https://example.invalid/list");
    Profile.importStream(this,new ByteArrayInputStream(yaml.getBytes("UTF-8")),"");
    JSONObject merged=Profile.read(this);
    if(merged.getJSONArray("linkDns").length()!=1||merged.has("fileDns"))throw new AssertionError();
    if(Profile.linkCount(merged)!=2||merged.getJSONArray("nodes").length()!=4)throw new AssertionError();
    try{Profile.remove(this,new JSONArray("[0,4]"),3);throw new AssertionError();}
    catch(IOException expected){}
    if(Profile.read(this).getJSONArray("nodes").length()!=4)throw new AssertionError();
    prefs.edit().putString("ui",new JSONObject(prefs.getString("ui","{}"))
      .put("multi",true).put("entry",2).put("node",1).toString()).apply();
    if(Profile.remove(this,new JSONArray("[3,0]"),1)!=0)throw new AssertionError();
    JSONObject after=new JSONObject(prefs.getString("ui","{}"));
    if(!after.getBoolean("multi")||after.getInt("entry")!=1||Profile.linkCount(Profile.read(this))!=1)throw new AssertionError();
    if(Profile.remove(this,new JSONArray("[1]"),0)!=0||new JSONObject(prefs.getString("ui","{}")).getBoolean("multi"))throw new AssertionError();
    Profile.importStream(this,new ByteArrayInputStream(yaml.getBytes("UTF-8")),"");
    Profile.remove(this,new JSONArray("[0]"),1);
    Profile.data=null;
    JSONObject restored=Profile.read(this);
    if(restored.has("linkDns"))throw new AssertionError();
    if(Profile.linkCount(restored)!=0||restored.getJSONArray("nodes").length()!=2||!restored.optString("url").isEmpty())throw new AssertionError();
    if(Profile.linkCount(new JSONObject().put("nodes",new JSONArray().put(new JSONObject())).put("url","https://example.invalid"))!=1)throw new AssertionError();
    Log.i("FlowUI","groups, replace, delete, legacy, encrypted reload passed");
    JSONObject preview=Profile.stage(this,new ByteArrayInputStream(yaml.getBytes("UTF-8")),"https://example.invalid/new");
    if(Profile.read(this).getJSONArray("nodes").length()!=2||preview.getInt("added")!=2)throw new AssertionError();
    Profile.staged=null;
    JSONObject cfg=new JSONObject().put("node",1).put("entry",0).put("multi",true).put("v6",true).put("doh",true)
      .put("fallback",false).put("probePort",Check.port()).put("relayPort",Check.port());
    Profile.load(this,restored,cfg,new JSONObject().put("relay","127.0.0.1"));
    Profile.core.nativeQueryTrafficTotal();Profile.core.nativeQueryTrafficNow();
    if(Check.unpack(0x40000064)!=1024)throw new AssertionError();
    try(java.net.ServerSocket input=new java.net.ServerSocket(18080,2,java.net.InetAddress.getByName("127.0.0.1"))){
     input.setSoTimeout(3500);
     Check.workers.execute(()->{try{Check.request(cfg.optInt("probePort"),false);}catch(Exception expected){}});
     try(java.net.Socket socket=input.accept()){
      socket.setSoTimeout(2000);
      String request=Check.line(socket.getInputStream());
      if(!request.startsWith("CONNECT 127.0.0.1:18081 "))throw new AssertionError(request);
      Log.i("FlowUI","DNS dual-stack config, stats, preview, probe via two hops passed");
     }
    }finally{Profile.core.nativeReset();}
   }catch(Throwable t){Log.e("FlowUI","error",t);}
  });
 }

}
