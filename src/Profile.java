package io.flowvpn.mobile;
import android.content.*;
import android.net.*;
import android.security.keystore.*;
import android.util.AtomicFile;
import java.io.*;
import java.net.*;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.*;
import org.yaml.snakeyaml.*;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import com.github.kr328.clash.core.bridge.Bridge;
import kotlinx.coroutines.CompletableDeferred;

final class Profile {
 static final java.util.concurrent.ExecutorService work=java.util.concurrent.Executors.newSingleThreadExecutor();
 static Bridge core;
 static JSONObject data;
 static volatile String secret=password();
 static String password(){return UUID.randomUUID().toString().replace("-","").substring(0,16);}
 static final String checkKey=password()+password();
 static synchronized void sharePassword(Context context,boolean keep,boolean restore,boolean rotate)throws Exception{
  SharedPreferences prefs=context.getSharedPreferences("flow",0);
  String stored=prefs.getString("sharedSecret",null);
  if(!keep){
   if(stored!=null)prefs.edit().remove("sharedSecret").apply();
   if(restore||rotate)secret=password();
   return;
  }
  Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
  byte[] aad="Flow/Sharing".getBytes("UTF-8");
  if(restore&&!rotate&&stored!=null){
   byte[] raw=android.util.Base64.decode(stored,2);
   cipher.init(2,key(),new GCMParameterSpec(128,raw,0,12));
   cipher.updateAAD(aad);
   secret=new String(cipher.doFinal(raw,12,raw.length-12),"UTF-8");
   return;
  }
  if(rotate||restore)secret=password();
  cipher.init(1,key());cipher.updateAAD(aad);
  ByteArrayOutputStream bytes=new ByteArrayOutputStream();
  bytes.write(cipher.getIV());bytes.write(cipher.doFinal(secret.getBytes("UTF-8")));
  prefs.edit().putString("sharedSecret",android.util.Base64.encodeToString(bytes.toByteArray(),2)).apply();
 }
 static File dir(Context c){return c.getFilesDir();}
 static SecretKey key()throws Exception{
  KeyStore k=KeyStore.getInstance("AndroidKeyStore");k.load(null);
  if(k.containsAlias("flow"))return (SecretKey)k.getKey("flow",null);
  KeyGenerator g=KeyGenerator.getInstance("AES","AndroidKeyStore");
  g.init(new KeyGenParameterSpec.Builder("flow",3).setBlockModes("GCM").setEncryptionPaddings("NoPadding").build());
  return g.generateKey();
 }
 static synchronized JSONObject read(Context c)throws Exception{
  if(data==null){
   File f=new File(dir(c),"subscription");
   if(!f.exists())return new JSONObject().put("nodes",new JSONArray());
   byte[] b=new AtomicFile(f).readFully();
   Cipher x=Cipher.getInstance("AES/GCM/NoPadding");
   x.init(2,key(),new GCMParameterSpec(128,b,0,12));
   data=new JSONObject(new String(x.doFinal(b,12,b.length-12),"UTF-8"));
  }
  return data;
 }
 static JSONObject parse(String raw)throws Exception{
  LoaderOptions opts=new LoaderOptions();opts.setMaxAliasesForCollections(24);opts.setNestingDepthLimit(32);
  Object doc=new Yaml(new SafeConstructor(opts)).load(raw);
  if(!(doc instanceof Map))throw new IOException();
  List list=Policy.expand((Map)doc);
  JSONArray nodes=new JSONArray();Set<String> seen=new HashSet<>();
  for(Object item:list){
   JSONObject n=new JSONObject((Map)item);
   String name=n.getString("name");
   if(Policy.reserved(name)||name.isEmpty()||name.length()>180||!seen.add(name)||n.optString("server").isEmpty()||n.optInt("port")<1||n.optInt("port")>65535||!n.has("type"))throw new IOException();
   if(Arrays.asList("direct","reject","pass","dns","compatible").contains(n.getString("type").toLowerCase(Locale.ROOT)))throw new IOException();
   for(String forbidden:new String[]{"dialer-proxy","interface-name","routing-mark","certificate","private-key-file","ca","ca-str"})n.remove(forbidden);
   nodes.put(n);
  }
  if(nodes.length()==0)throw new IOException();
  JSONObject parsed=new JSONObject().put("nodes",nodes);
  Object dns=((Map)doc).get("dns");
  if(dns instanceof Map){
   // Retain a restricted resolver list for Flow modes that bypass subscription DNS.
   Object listDns=((Map)dns).get("proxy-server-nameserver");
   JSONArray servers=new JSONArray();
   if(listDns instanceof List)for(Object item:(List)listDns){
    if(Arrays.asList("https://doh.pub/dns-query","https://dns.alidns.com/dns-query",
      "https://1.1.1.1/dns-query","https://dns.google/dns-query","tls://119.29.29.29","tls://223.5.5.5",
      "119.29.29.29","223.5.5.5","1.1.1.1","8.8.8.8").contains(item)&&servers.length()<8)servers.put(item);
   }
   if(servers.length()>0)parsed.put("nodeDns",servers);
  }
  return parsed.put("policy",Policy.parse((Map)doc));
 }
 static JSONObject download(Context c,String address)throws Exception{
  if(address.isEmpty())address=read(c).getString("url");
  URL url=new URL(address);
  if(!url.getProtocol().equals("https"))throw new IOException();
  HttpURLConnection h=(HttpURLConnection)url.openConnection();
  h.setConnectTimeout(12000);h.setReadTimeout(15000);h.setRequestProperty("User-Agent","clash.meta/Flow-1.0.4");
  try(InputStream in=h.getInputStream()){
   return stage(c,in,address);
  }finally{h.disconnect();}
 }
 static void importStream(Context c,InputStream in,String address)throws Exception{
  stage(c,in,address);commit(c);
 }
 static JSONObject staged;
 static int choice;
 static JSONObject stage(Context c,InputStream in,String address)throws Exception{
   staged=null;
   ByteArrayOutputStream buf=new ByteArrayOutputStream();
   byte[] b=new byte[16384];int n;
   while((n=in.read(b))!=-1){if(buf.size()+n>3145728)throw new IOException();buf.write(b,0,n);}
  JSONObject incoming=parse(buf.toString("UTF-8"));
  try{load(c,incoming,new JSONObject().put("validateAll",true),new JSONObject());}
  finally{if(core!=null)core.nativeReset();}
  JSONObject old=read(c);
  int split=linkCount(old);
  JSONArray existing=old.getJSONArray("nodes"),fresh=incoming.getJSONArray("nodes");
  JSONArray merged=new JSONArray();
  boolean local=address.isEmpty();
  for(int i=0;local&&i<split;i++)merged.put(existing.get(i));
  for(int i=0;i<fresh.length();i++)merged.put(fresh.get(i));
  for(int i=split;!local&&i<existing.length();i++)merged.put(existing.get(i));
  int previous=new JSONObject(c.getSharedPreferences("flow",0).getString("ui","{}")).optInt("node",0);
  boolean lost=false;
  choice=local?split:0;
  if(previous>=0&&previous<existing.length()){
   if(local!=(previous>=split))choice=local?previous:fresh.length()+previous-split;
   else{
    lost=true;
    for(int i=0;i<fresh.length();i++)if(fresh.getJSONObject(i).getString("name").equals(existing.getJSONObject(previous).getString("name"))){
     choice=(local?split:0)+i;lost=false;break;
    }
   }
  }
  Set<String> before=new HashSet<>(),after=new HashSet<>();
  for(int i=local?split:0;i<(local?existing.length():split);i++)before.add(existing.getJSONObject(i).getString("name"));
  for(int i=0;i<fresh.length();i++)after.add(fresh.getJSONObject(i).getString("name"));
  int count=before.size();before.retainAll(after);
  staged=new JSONObject().put("nodes",merged).put("links",local?split:fresh.length()).put("url",local?old.optString("url"):address);
  staged.put("linkPolicy",local?old.optJSONObject("linkPolicy"):incoming.optJSONObject("policy"));
  staged.put("filePolicy",local?incoming.optJSONObject("policy"):old.optJSONObject("filePolicy"));
  staged.put("linkDns",local?old.optJSONArray("linkDns"):incoming.optJSONArray("nodeDns"));
  staged.put("fileDns",local?incoming.optJSONArray("nodeDns"):old.optJSONArray("fileDns"));
  return new JSONObject().put("policyCount",Policy.count(incoming.optJSONObject("policy"))).put("local",local).put("added",after.size()-before.size()).put("removed",count-before.size())
   .put("total",fresh.length()).put("lost",lost).put("changed",!local&&split>0&&!address.equals(old.optString("url")));
 }
 static int commit(Context c)throws Exception{
  if(staged==null)throw new IOException();
  persist(c,staged);staged=null;select(c,choice);return choice;
 }
 // Profiles from 0.2 have only one source, identified by the saved URL.
 static int linkCount(JSONObject profile)throws JSONException{
  return profile.optInt("links",profile.optString("url").isEmpty()?0:profile.getJSONArray("nodes").length());
 }
 static void select(Context c,int index)throws JSONException{
  SharedPreferences prefs=c.getSharedPreferences("flow",0);
  JSONObject state=new JSONObject(prefs.getString("ui","{}")).put("node",index);
  state.put("multi",false).put("entry",-1);
  prefs.edit().putString("ui",state.toString()).apply();
 }
 static synchronized int remove(Context c,JSONArray indices,int selected)throws Exception{
  JSONObject old=read(c);
  JSONArray nodes=old.getJSONArray("nodes"),remaining=new JSONArray();
  int split=linkCount(old),links=0,next=0;
  if(indices.length()==0||indices.length()>nodes.length()||selected<0||selected>=nodes.length())throw new IOException();
  Set<String> deletedLinks=new HashSet<>(),deletedFiles=new HashSet<>();
  BitSet removed=new BitSet(nodes.length());
  for(int i=0;i<indices.length();i++){
   int index=indices.getInt(i);
   if(index<0||index>=nodes.length()||removed.get(index))throw new IOException();
   removed.set(index);
   (index<split?deletedLinks:deletedFiles).add(nodes.getJSONObject(index).getString("name"));
  }
  SharedPreferences prefs=c.getSharedPreferences("flow",0);
  JSONObject state=new JSONObject(prefs.getString("ui","{}"));
  int entry=state.optInt("entry",-1),newEntry=-1;
  for(int i=0;i<nodes.length();i++){
   if(removed.get(i))continue;
   if(i<split)links++;
   if(i<selected)next++;
   if(i==entry)newEntry=remaining.length();
   remaining.put(nodes.get(i));
  }
  next=Math.max(0,Math.min(next,remaining.length()-1));
  state.put("node",next);
  if(newEntry<0||newEntry==next)state.put("multi",false).put("entry",-1);
  else state.put("entry",newEntry);
  persist(c,new JSONObject().put("nodes",remaining).put("links",links)
    .put("linkPolicy",links==0?null:Policy.prune(old.optJSONObject("linkPolicy"),deletedLinks))
    .put("filePolicy",links==remaining.length()?null:Policy.prune(old.optJSONObject("filePolicy"),deletedFiles))
    .put("linkDns",links==0?null:old.optJSONArray("linkDns"))
    .put("fileDns",links==remaining.length()?null:old.optJSONArray("fileDns"))
    .put("url",links==0?"":old.optString("url")));
  prefs.edit().putString("ui",state.toString()).apply();
  return next;
 }
 static synchronized void persist(Context c,JSONObject next)throws Exception{
  Cipher x=Cipher.getInstance("AES/GCM/NoPadding");x.init(1,key());
  AtomicFile f=new AtomicFile(new File(dir(c),"subscription"));FileOutputStream out=f.startWrite();
  try{out.write(x.getIV());out.write(x.doFinal(next.toString().getBytes("UTF-8")));f.finishWrite(out);data=next;}
  catch(Exception e){f.failWrite(out);throw e;}
 }
 // Do not feed the VPN virtual DNS interface back into its own resolver.
 static String systemDns(Context c,Network network){
  if(network==null)return "";
  ConnectivityManager cm=c.getSystemService(ConnectivityManager.class);
  NetworkCapabilities caps=cm.getNetworkCapabilities(network);
  if(caps==null||!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN))return "";
  LinkProperties props=cm.getLinkProperties(network);
  if(props==null)return "";
  LinkedHashSet<String> dns=new LinkedHashSet<>();
  for(InetAddress addr:props.getDnsServers()){
   if(addr.isAnyLocalAddress()||addr.isLoopbackAddress()||addr.isLinkLocalAddress())continue;
   String ip=addr.getHostAddress();
   if("172.19.0.2".equals(ip)||"fdfe:dcba:9876:0:0:0:0:2".equals(ip))continue;
   dns.add((addr instanceof Inet6Address?"["+ip+"]":ip)+":53");
  }
  return String.join(",",dns);
 }
 static void load(Context c,JSONObject profile,JSONObject s,JSONObject shares)throws Exception{
  load(c,profile,s,shares,null);
 }
 static JSONObject probeListener(String name,int port)throws JSONException{
  return new JSONObject().put("name",name).put("type","http").put("listen","127.0.0.1").put("port",port)
    .put("users",new JSONArray().put(new JSONObject().put("username","probe").put("password",checkKey)));
 }
 static synchronized void load(Context c,JSONObject profile,JSONObject s,JSONObject shares,Map<Integer,Integer> trials)throws Exception{
  File home=new File(dir(c),"engine");
  if(!home.isDirectory()&&!home.mkdirs())throw new IOException();
  Policy.installGeo(c,home);
  if(core==null){core=new Bridge();core.nativeInit(home.getPath(),"1.0.4",android.os.Build.VERSION.SDK_INT);}
  core.nativeNotifyDnsChanged(systemDns(c,c.getSystemService(ConnectivityManager.class).getActiveNetwork()));
  JSONArray nodes=profile.getJSONArray("nodes");
  JSONObject node=nodes.getJSONObject(s.optInt("node",0));
  JSONObject exit=new JSONObject(node.toString()).put("name","FlowNode");
  JSONArray proxies=new JSONArray().put(exit);

  if(s.optBoolean("multi")){
   int entry=s.getInt("entry");
   if(entry==s.getInt("node"))throw new IOException();
   proxies.put(new JSONObject(nodes.getJSONObject(entry).toString()).put("name","FlowEntry"));
   exit.put("dialer-proxy","FlowEntry");
  }
  boolean v6=s.optBoolean("v6");
  JSONObject config=new JSONObject().put("proxies",proxies)
    .put("mode","rule").put("log-level","silent").put("ipv6",v6);
  int firstHop=s.optBoolean("multi")?s.getInt("entry"):s.optInt("node");
  JSONArray nodeDns=profile.optJSONArray(firstHop<linkCount(profile)?"linkDns":"fileDns");
  if(nodeDns==null)nodeDns=profile.optJSONArray("nodeDns");
  if(s.optBoolean("doh")||v6){
   String resolver=s.optBoolean("doh")?"https://1.1.1.1/dns-query#FlowNode":"https://1.1.1.1/dns-query";
   config.put("dns",new JSONObject().put("enable",true).put("ipv6",v6).put("enhanced-mode","fake-ip")
     .put("fake-ip-range","198.18.0.1/16").put("nameserver",new JSONArray().put(resolver))
     .put("proxy-server-nameserver",new JSONArray().put("https://1.1.1.1/dns-query").put("https://1.0.0.1/dns-query")));
  }
  if(nodeDns!=null&&nodeDns.length()>0){
   JSONArray allowed=new JSONArray();
   for(int i=0;i<nodeDns.length();i++){
    String resolver=nodeDns.getString(i);
    if(!config.has("dns")||resolver.startsWith("https://")||resolver.startsWith("tls://"))allowed.put(resolver);
   }
   if(!config.has("dns"))config.put("dns",new JSONObject().put("enable",true).put("ipv6",false)
     .put("enhanced-mode","fake-ip").put("fake-ip-range","198.18.0.1/16").put("nameserver",allowed));
   if(allowed.length()>0)config.getJSONObject("dns").put("proxy-server-nameserver",allowed);
  }
  JSONArray listeners=new JSONArray(),rules=new JSONArray();
  if(!s.optBoolean("validateAll")){
   JSONArray candidates=new JSONArray();
   int limit=Math.min(nodes.length(),s.optInt("testLimit",nodes.length()));
   for(int offset=0;offset<limit;offset++){
    int i=(s.optInt("node")+offset)%nodes.length();
    if(s.optBoolean("multi")&&s.getInt("entry")==i)continue;
    String name="Check"+i;
    JSONObject candidate=new JSONObject(nodes.getJSONObject(i).toString()).put("name",name);
    if(s.optBoolean("multi"))candidate.put("dialer-proxy","FlowEntry");
    proxies.put(candidate);candidates.put(name);
    if(trials!=null){
     int port;
     do{port=Check.port();}while(trials.containsValue(port));
     trials.put(i,port);
     listeners.put(probeListener("trial"+i,port));
     rules.put("IN-NAME,trial"+i+","+name);
    }
   }
   config.put("proxy-groups",new JSONArray().put(new JSONObject().put("name","FlowChecks")
    .put("type","select").put("url","https://cp.cloudflare.com/generate_204")
    .put("timeout",5000).put("interval",0).put("proxies",candidates)));
  }
  if(s.has("probePort"))rules.put("IN-NAME,flowCheck,FlowNode");
  JSONArray domains=s.optJSONArray("domains");
  if(!s.optBoolean("global")&&domains!=null){
   ArrayList<JSONArray> ordered=new ArrayList<>();
   for(int i=0;i<domains.length();i++)ordered.add(domains.getJSONArray(i));
   ordered.sort((a,b)->b.optString(0).length()-a.optString(0).length());
   for(JSONArray r:ordered)rules.put("DOMAIN-SUFFIX,"+r.getString(0)+","+(r.getBoolean(1)?"FlowNode":"DIRECT"));
  }
  Policy.apply(profile,s,config,rules);
  rules.put("MATCH,"+(s.optBoolean("global")||s.optBoolean("fallback",true)?"FlowNode":"DIRECT"));
  config.put("rules",rules);
  if(rules.toString().contains("PROCESS-")||config.optString("sub-rules").contains("PROCESS-")||config.has("rule-providers")){
   Map<Integer,String> apps=new LinkedHashMap<>();
   for(android.content.pm.PackageInfo pkg:c.getPackageManager().getInstalledPackages(0)){
    if(pkg.applicationInfo==null)continue;
    int uid=pkg.applicationInfo.uid;
    apps.put(uid,apps.containsKey(uid)&&pkg.sharedUserId!=null?pkg.sharedUserId:pkg.packageName);
   }
   StringJoiner mapping=new StringJoiner(",");
   for(Map.Entry<Integer,String> app:apps.entrySet())mapping.add(app.getKey()+":"+app.getValue());
   core.nativeNotifyInstalledAppChanged(mapping.toString());
  }
  if(s.has("probePort"))listeners.put(probeListener("flowCheck",s.getInt("probePort")));
  for(Iterator<String> it=shares.keys();it.hasNext();){
   String id=it.next();
   listeners.put(new JSONObject().put("name",id).put("type","mixed").put("listen",shares.getString(id)).put("port",s.optInt("relayPort",7897))
    .put("users",new JSONArray().put(new JSONObject().put("username","flow").put("password",secret))));
  }
  config.put("listeners",listeners);
  File file=new File(home,"config.yaml");
  try{
   try(FileOutputStream out=new FileOutputStream(file)){out.write(config.toString().replace("\\/","/").getBytes("UTF-8"));}
   CompletableDeferred cb=new CompletableDeferred();core.nativeLoad(cb,home.getPath());cb.done.get();
  }finally{file.delete();}
 }
}
