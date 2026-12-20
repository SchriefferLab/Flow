package io.flowvpn.mobile;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.net.*;
import java.util.*;
import org.json.*;

// A policy belongs to one import source. Only pass data-plane options to Mihomo.
final class Policy {
 static final String[] STACKS={"mips","system","mixed","gvisor"};
 static String stack(JSONObject settings){
  String value=settings.optString("stack","mips");
  return Arrays.asList(STACKS).contains(value)?value:"mips";
 }
 static JSONObject copy(JSONObject src,String fields)throws JSONException{
  JSONObject dest=new JSONObject();
  for(String key:fields.split(" "))if(src.has(key))dest.put(key,src.get(key));
  return dest;
 }
 static boolean reserved(String name){
  return name.matches("Flow(Node|Entry|Checks)|Check[0-9]+");
 }
 @SuppressWarnings({"rawtypes","unchecked"})
 static List expand(Map root)throws IOException{
  List<Object> nodes=new ArrayList<>();
  if(root.get("proxies") instanceof List)nodes.addAll((List)root.get("proxies"));
  if(root.get("proxy-providers") instanceof Map){
   Map<String,List<String>> providers=new LinkedHashMap<>();
   Map sources=(Map)root.get("proxy-providers");
   for(Object key:sources.keySet()){
    Map item=(Map)sources.get(key);
    if(!"inline".equals(item.get("type"))||!(item.get("payload") instanceof List)||item.containsKey("override")||item.containsKey("filter"))throw new IOException();
    List<String> names=new ArrayList<>();
    for(Object proxy:(List)item.get("payload")){
     nodes.add(proxy);names.add(String.valueOf(((Map)proxy).get("name")));
    }
    providers.put(key.toString(),names);
   }
   if(root.get("proxy-groups") instanceof List)for(Object value:(List)root.get("proxy-groups")){
    Map group=(Map)value;
    List<Object> members=new ArrayList<>();
    if(group.get("proxies") instanceof List)members.addAll((List)group.get("proxies"));
    Collection use=Boolean.TRUE.equals(group.get("include-all-providers"))?providers.keySet():(List)group.get("use");
    if(use!=null){
     for(Object ref:use){
      if(!providers.containsKey(ref))throw new IOException();
      members.addAll(providers.get(ref));
     }
     group.put("proxies",members);
    }
   }
  }
  return nodes;
 }
 static JSONObject parse(Map root)throws Exception{
  JSONObject input=new JSONObject();
  for(String key:"rules sub-rules hosts tcp-concurrent unified-delay sniffer dns proxy-groups rule-providers".split(" ")){
   if(root.containsKey(key))input.put(key,JSONObject.wrap(root.get(key)));
  }
  JSONObject out=copy(input,"rules sub-rules hosts tcp-concurrent unified-delay sniffer");
  JSONObject dns=input.optJSONObject("dns");
  if(dns!=null&&dns.optBoolean("enable",true)&&dns.optJSONArray("nameserver")!=null){
   out.put("dns",copy(dns,"enable ipv6 use-hosts use-system-hosts enhanced-mode fake-ip-range fake-ip-filter fake-ip-filter-mode default-nameserver nameserver fallback fallback-filter nameserver-policy proxy-server-nameserver proxy-server-nameserver-policy direct-nameserver direct-nameserver-follow-policy respect-rules prefer-h3 cache-algorithm").put("enable",true));
  }
  JSONArray groups=input.optJSONArray("proxy-groups");
  if(groups!=null){
   JSONArray safe=new JSONArray();
   for(int i=0;i<groups.length();i++){
    JSONObject g=groups.getJSONObject(i);
    if(reserved(g.getString("name")))throw new IOException();
    safe.put(copy(g,"name type proxies url interval timeout lazy tolerance strategy filter exclude-filter exclude-type expected-status disable-udp max-failed-times include-all include-all-proxies"));
   }
   out.put("proxy-groups",safe);
  }
  JSONObject providers=input.optJSONObject("rule-providers");
  if(providers!=null){
   JSONObject safe=new JSONObject();
   for(Iterator<String> it=providers.keys();it.hasNext();){
    String name=it.next();
    JSONObject item=providers.getJSONObject(name);
    String type=item.optString("type");
    if("http".equals(type)){
     if(!"https".equals(new URL(item.getString("url")).getProtocol()))throw new IOException();
    }else if(!"inline".equals(type))throw new IOException();
    safe.put(name,copy(item,"type behavior format url interval payload size-limit"));
   }
   out.put("rule-providers",safe);
  }
  return out;
 }
 static JSONObject source(JSONObject profile,int index)throws JSONException{
  if(profile.has("policy"))return profile.getJSONObject("policy");
  return profile.optJSONObject(index<Profile.linkCount(profile)?"linkPolicy":"filePolicy");
 }
 static int count(JSONObject policy){
  JSONArray rules=policy==null?null:policy.optJSONArray("rules");
  return rules==null?0:rules.length();
 }
 static void installGeo(Context c,File home)throws Exception{
  for(String name:new String[]{"geoip.metadb","geosite.dat","ASN.mmdb"}){
   File dest=new File(home,name);
   if(dest.length()>0)continue;
   AtomicFile file=new AtomicFile(dest);
   try(InputStream in=c.getAssets().open(name)){
    FileOutputStream out=file.startWrite();
    try{
     byte[] buffer=new byte[65536];int n;
     while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
     file.finishWrite(out);
    }catch(Exception e){file.failWrite(out);throw e;}
   }
  }
 }
 static void apply(JSONObject profile,JSONObject s,JSONObject config,JSONArray rules)throws Exception{
  int index=s.optInt("node");
  JSONObject original=source(profile,index);
  if(original==null||!s.optBoolean("usePolicy",true))return;
  JSONObject policy=new JSONObject(original.toString());
  boolean routing=!s.optBoolean("global")&&!s.optBoolean("multi");
  for(String key:new String[]{"tcp-concurrent","unified-delay","hosts"})if(policy.has(key))config.put(key,policy.get(key));
  JSONObject dns=policy.optJSONObject("dns");
  if(routing&&dns!=null&&!s.optBoolean("doh")){
   dns.put("ipv6",s.optBoolean("v6"));
   config.put("dns",dns);
  }
  if(!routing)return;
  for(String key:new String[]{"rule-providers","sub-rules","sniffer"})if(policy.has(key))config.put(key,policy.get(key));
  JSONArray nodes=profile.getJSONArray("nodes"),proxies=config.getJSONArray("proxies");
  int split=Profile.linkCount(profile);
  String selected=nodes.getJSONObject(index).getString("name");
  LinkedHashSet<String> names=new LinkedHashSet<>();
  for(int i=0;i<nodes.length();i++){
   if(!profile.has("policy")&&(i<split)!=(index<split))continue;
   JSONObject proxy=nodes.getJSONObject(i);
   names.add(proxy.getString("name"));
   proxies.put(proxy);
  }
  JSONArray groups=policy.optJSONArray("proxy-groups");
  JSONArray combined=config.optJSONArray("proxy-groups");
  if(combined==null)combined=new JSONArray();
  if(groups!=null)for(int i=0;i<groups.length();i++){
   JSONObject group=groups.getJSONObject(i);
   LinkedHashSet<String> members=new LinkedHashSet<>();
   JSONArray items=group.optJSONArray("proxies");
   if(items!=null)for(int j=0;j<items.length();j++)members.add(items.getString(j));
   if(group.optBoolean("include-all")||group.optBoolean("include-all-proxies"))members.addAll(names);
   group.remove("include-all");group.remove("include-all-proxies");
   if(members.isEmpty())members.add("REJECT");
   JSONArray ordered=new JSONArray();
   if("select".equals(group.optString("type"))&&members.contains(selected)&&
      !s.optBoolean("followGroups")&&!Arrays.asList("DIRECT","REJECT","REJECT-DROP","PASS").contains(members.iterator().next())){
    members.remove(selected);ordered.put(selected);
   }
   for(String m:members)ordered.put(m);
   group.put("proxies",ordered);
   combined.put(group);
  }
  if(combined.length()>0)config.put("proxy-groups",combined);
  JSONArray subscription=policy.optJSONArray("rules");
  if(subscription!=null)for(int i=0;i<subscription.length();i++){
   String rule=subscription.getString(i).trim();
   if(rule.regionMatches(true,0,"MATCH,",0,6)&&!s.optBoolean("fallback",true))break;
   rules.put(rule);
  }
 }
 static JSONObject prune(JSONObject policy,Set<String> removed)throws JSONException{
  if(policy==null||removed.isEmpty())return policy;
  JSONObject result=new JSONObject(policy.toString());
  JSONArray groups=result.optJSONArray("proxy-groups");
  if(groups!=null)for(int i=0;i<groups.length();i++){
   JSONObject group=groups.getJSONObject(i);
   JSONArray members=group.optJSONArray("proxies");
   if(members!=null)for(int j=members.length()-1;j>=0;j--)if(removed.contains(members.optString(j)))members.remove(j);
  }
  pruneRules(result.optJSONArray("rules"),removed);
  JSONObject sub=result.optJSONObject("sub-rules");
  if(sub!=null)for(Iterator<String> it=sub.keys();it.hasNext();)pruneRules(sub.optJSONArray(it.next()),removed);
  return result;
 }
 static void pruneRules(JSONArray rules,Set<String> removed)throws JSONException{
  if(rules==null)return;
  for(int i=0;i<rules.length();i++){
   String[] parts=rules.getString(i).split(",");
   int j=parts.length-1;
   while(j>0&&Arrays.asList("no-resolve","src").contains(parts[j].trim()))j--;
   if(j>0&&removed.contains(parts[j].trim())){parts[j]="FlowNode";rules.put(i,String.join(",",parts));}
  }
 }
}
