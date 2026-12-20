package io.flowvpn.mobile;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.VpnService;
import android.os.*;
import android.webkit.*;
import android.widget.Toast;
import android.widget.*;
import android.view.*;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

public class Main extends Activity {
 WebView web;
 SharedPreferences prefs;
 Handler ui=new Handler(Looper.getMainLooper());
 String last="";
 volatile String apps="[]",names="[]";
 boolean ready,waiting;
 boolean nodesReady,revealed,animating;
 volatile boolean onlineSource;
 volatile int linkCount,linkRules,fileRules;
 FrameLayout frame;
 ImageView logo;
 Runnable dismissSplash;
 long launch;
 android.animation.ValueAnimator palette;
 final Set<String> visibleApps=ConcurrentHashMap.newKeySet();
 final android.util.LruCache<String,byte[]> icons=new android.util.LruCache<>(150);
 void theme(boolean dark){
  int bg=dark?0xff151b36:0xfff4f7fc;
  if(palette!=null)palette.cancel();
  if(Build.VERSION.SDK_INT>=29){
   getWindow().setNavigationBarContrastEnforced(false);
   getWindow().setStatusBarContrastEnforced(false);
  }
  getWindow().setNavigationBarDividerColor(Color.TRANSPARENT);
  if(web==null){paintBars(bg);return;}
  palette=android.animation.ValueAnimator.ofArgb(barBase,bg);
  palette.setDuration(360);
  palette.addUpdateListener(a->paintBars((int)a.getAnimatedValue()));
  palette.start();
 }
 int barBase;
 float shade;
 android.animation.ValueAnimator dimmer;
 void paintBars(int bg){
  barBase=bg;
  int nav=bg;
  if(shade>0)nav=Color.rgb(Math.round(Color.red(bg)*(1-shade)+7*shade),Math.round(Color.green(bg)*(1-shade)+19*shade),Math.round(Color.blue(bg)*(1-shade)+50*shade));
  getWindow().setStatusBarColor(Color.TRANSPARENT);getWindow().setNavigationBarColor(nav);
  int bars=View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
  if(Color.luminance(bg)>=.36)bars|=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
  if(getWindow().getDecorView().getSystemUiVisibility()!=bars)getWindow().getDecorView().setSystemUiVisibility(bars);
  frame.setBackgroundColor(bg);
 }
 void reveal(){
  if(!nodesReady||!ready||revealed||isDestroyed())return;
  revealed=true;
  web.evaluateJavascript("refreshFlow()",v->{
   web.postVisualStateCallback(1,new WebView.VisualStateCallback(){
    public void onComplete(long id){showHome();}
   });
   ui.postDelayed(this::showHome,900);
  });
 }
 void showHome(){
  if(animating||isDestroyed())return;
  animating=true;
  ui.postDelayed(()->{
   if(isDestroyed())return;
   if(dismissSplash!=null)dismissSplash.run();
   android.animation.ValueAnimator intro=android.animation.ValueAnimator.ofFloat(0,1);
   intro.setDuration(360);intro.setInterpolator(new android.view.animation.LinearInterpolator());
   float offset=web.getTranslationY();
   intro.addUpdateListener(anim->{
    float t=anim.getAnimatedFraction();
    if(logo!=null)logo.setAlpha(Math.max(0,1-2*t));
    float remaining=Math.min(1,(1-t)/.76f);
    web.setAlpha(1-remaining*remaining);
    web.setTranslationY(offset*remaining*remaining);
   });
   intro.addListener(new android.animation.AnimatorListenerAdapter(){
    public void onAnimationEnd(android.animation.Animator a){
     if(logo!=null)frame.removeView(logo);
     web.setAlpha(1);web.setTranslationY(0);web.setEnabled(true);
    }
   });
   intro.start();
   // A hidden activity can stop receiving frame callbacks while the phone is locked.
   ui.postDelayed(()->{if(intro.isStarted())intro.end();},650);
  },Math.max(0,380-SystemClock.uptimeMillis()+launch));
 }
 WebResourceResponse icon(String pkg){
  if(pkg==null||!visibleApps.contains(pkg))return new WebResourceResponse("image/png",null,null);
  byte[] bytes=icons.get(pkg);
  if(bytes==null){
   PackageManager pm=getPackageManager();
   Drawable d;
   try{d=pm.getApplicationIcon(pkg);}catch(Exception e){d=pm.getDefaultActivityIcon();}
   Bitmap b=Bitmap.createBitmap(96,96,Bitmap.Config.ARGB_8888);
   d.setBounds(0,0,96,96);d.draw(new Canvas(b));
   ByteArrayOutputStream out=new ByteArrayOutputStream();
   b.compress(Bitmap.CompressFormat.PNG,100,out);b.recycle();
   bytes=out.toByteArray();icons.put(pkg,bytes);
  }
  return new WebResourceResponse("image/png",null,new ByteArrayInputStream(bytes));
 }
 void toast(String s){ui.post(()->Toast.makeText(this,s,Toast.LENGTH_LONG).show());}
 void js(String line){ui.post(()->{if(!isDestroyed()&&ready)web.evaluateJavascript(line,null);});}
 void listNodes()throws Exception{
  JSONArray nodes=Profile.read(this).getJSONArray("nodes"),out=new JSONArray();
  for(int i=0;i<nodes.length();i++)out.put(nodes.getJSONObject(i).getString("name"));
  onlineSource=!Profile.read(this).optString("url").isEmpty();
  linkCount=Profile.linkCount(Profile.read(this));
  linkRules=Policy.count(Profile.read(this).optJSONObject("linkPolicy"));
  fileRules=Policy.count(Profile.read(this).optJSONObject("filePolicy"));
  names=out.toString();
 }
 public void onCreate(Bundle state){
  super.onCreate(state);
  Profile.work.execute(()->{
   new File(getFilesDir(),"config.yaml").delete();
   new File(getFilesDir(),"engine/config.yaml").delete();
  });
  prefs=getSharedPreferences("flow",0);
  frame=new FrameLayout(this);setContentView(frame);
  frame.setOnApplyWindowInsetsListener((view,insets)->{
   int top=insets.getSystemWindowInsetTop();
   if(top!=statusInset){
    statusInset=top;
    if(ready)js("applyInset("+top+")");
   }
   return insets;
  });
  boolean dark=prefs.getBoolean("night",false);theme(dark);
  int size=Math.round(76*getResources().getDisplayMetrics().density);
  launch=SystemClock.uptimeMillis();
  if(Build.VERSION.SDK_INT>=31){
   getSplashScreen().setOnExitAnimationListener(view->{
    // Keep the actual system artwork, including its OEM-specific mask and size.
    dismissSplash=()->{
     dismissSplash=null;
     view.animate().alpha(0).setDuration(240).withEndAction(view::remove).start();
     ui.postDelayed(()->{if(view.getParent()!=null)view.remove();},600);
    };
    if(animating)dismissSplash.run();
   });
  }else{
   logo=new ImageView(this);logo.setImageResource(R.drawable.logo);
   frame.addView(logo,new FrameLayout.LayoutParams(size,size,Gravity.CENTER));
  }
  web=new WebView(this);web.setAlpha(.01f);web.setEnabled(false);
  web.setTranslationY(size*.18f);frame.addView(web,0,new FrameLayout.LayoutParams(-1,-1));
  web.setBackgroundColor(dark?0xff151b36:0xfff4f7fc);
  WebSettings cfg=web.getSettings();cfg.setJavaScriptEnabled(true);cfg.setAllowFileAccess(false);cfg.setAllowContentAccess(false);
  cfg.setTextZoom(100);
  web.setWebViewClient(new WebViewClient(){
   public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
    android.net.Uri u=r.getUrl();
    if("icons.flow.invalid".equals(u.getHost()))return icon(u.getLastPathSegment());
    if("file:///android_asset/index.html".equals(u.toString())||"file:///android_asset/author.jpg".equals(u.toString()))return null;
    return new WebResourceResponse("text/plain",null,null);
   }
   public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return true;}
   public void onPageFinished(WebView v,String url){ready=true;last="";v.evaluateJavascript("applyInset("+statusInset+")",null);reveal();Tunnel t=Tunnel.current;if(t!=null&&t.upstream!=null)t.verify();}
  });
  web.addJavascriptInterface(new Api(),"FlowNative");
  web.loadUrl("file:///android_asset/index.html");
  Profile.work.execute(()->{
   try{
    try{listNodes();}finally{ui.post(()->{nodesReady=true;reveal();});}
    PackageManager pm=getPackageManager();TreeMap<String,String> map=new TreeMap<>();
    for(ResolveInfo r:pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)){
     String pkg=r.activityInfo.packageName;
     if(!pkg.equals(getPackageName()))map.put(pkg,r.loadLabel(pm).toString());
    }
    JSONArray arr=new JSONArray();
    for(String pkg:map.keySet())arr.put(new JSONArray().put(pkg).put(map.get(pkg)));
    visibleApps.addAll(map.keySet());apps=arr.toString();js("refreshFlow()");
   }catch(Exception e){toast("无法读取订阅或应用列表");}
  });
 }
 void start(){
  waiting=false;
  Tunnel.pending=true;
  startForegroundService(new Intent(this,Tunnel.class).setAction(Tunnel.START));
 }
 protected void onActivityResult(int req,int res,Intent d){
  super.onActivityResult(req,res,d);
  if(req==43){
   android.net.Uri uri=d==null?null:d.getData();
   if(res!=RESULT_OK||uri==null||!"content".equals(uri.getScheme())){js("importDone(false)");return;}
   Profile.work.execute(()->{
    if(Tunnel.since!=0||Tunnel.pending){toast("请先断开 Flow 再导入");js("importDone(false)");return;}
    try(InputStream in=getContentResolver().openInputStream(uri)){
     js("previewUpdate("+Profile.stage(this,in,"")+")");
    }catch(Exception|StackOverflowError e){toast("导入失败，请选择含 proxies 的 Clash 文件（最大 3 MB）");js("importDone(false)");}
   });
  }
  if(req==42){waiting=false;if(res==RESULT_OK)start();else toast("未授予 VPN 权限");}
 }
 int statusInset;
 long statsAt;
 final Runnable poll=new Runnable(){public void run(){
  Tunnel tunnel=Tunnel.current;
  String value=Tunnel.since+","+(waiting||Tunnel.pending)+","+Tunnel.endpoints+",'"+Profile.secret+"','"+Tunnel.health+"',"+Tunnel.active+",'"+Tunnel.detail+"','"+Tunnel.test+"',"+(tunnel!=null&&tunnel.checking);
  if(ready&&!value.equals(last)){last=value;js("vpnState("+value+")");}
  if(ready&&Tunnel.since!=0&&!Tunnel.pending&&SystemClock.elapsedRealtime()>statsAt){
   statsAt=SystemClock.elapsedRealtime()+1000;
   long total=Profile.core.nativeQueryTrafficTotal(),now=Profile.core.nativeQueryTrafficNow();
   js("traffic("+Check.unpack(total>>>32)+","+Check.unpack(total)+","+Check.unpack(now>>>32)+","+Check.unpack(now)+")");
  }
  if(!Tunnel.error.isEmpty()){toast(Tunnel.error);Tunnel.error="";}
  ui.postDelayed(this,300);
 }};
 protected void onResume(){super.onResume();web.onResume();ui.post(poll);if(ready)js("homeOpened()");}
 protected void onPause(){ui.removeCallbacks(poll);web.onPause();super.onPause();}
 public void onBackPressed(){web.evaluateJavascript("window.goBack && goBack()",v->{if(!"true".equals(v))moveTaskToBack(true);});}
 protected void onDestroy(){ready=false;if(dimmer!=null)dimmer.cancel();if(palette!=null)palette.cancel();web.destroy();super.onDestroy();}
 public class Api {
  @JavascriptInterface public int longPressTimeout(){return ViewConfiguration.getLongPressTimeout();}
  @JavascriptInterface public void copy(String text){
   ui.post(()->{getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Flow",text));toast("已复制诊断");});
  }
  @JavascriptInterface public void applyUpdate(boolean yes){
   Profile.work.execute(()->{
    if(!yes){Profile.staged=null;return;}
    try{
     if(Tunnel.since!=0||Tunnel.pending)throw new IOException();
     int index=Profile.commit(Main.this);listNodes();js("importDone(true,"+index+")");
    }catch(Exception e){toast("未应用，请断开后重新导入");js("importDone(false)");}
   });
  }
  @JavascriptInterface public void openAuthor(){
   ui.post(()->{
    try{startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://github.com/SchriefferLab")));}
    catch(ActivityNotFoundException e){toast("未找到可打开 GitHub 的应用");}
   });
  }
  @JavascriptInterface public void helpShade(boolean open,boolean instant){
   ui.post(()->{
    if(isDestroyed())return;
    if(dimmer!=null)dimmer.cancel();
    dimmer=android.animation.ValueAnimator.ofFloat(shade,open?.4f:0f);
    dimmer.setDuration(instant?0:open?360:220);
    dimmer.addUpdateListener(a->{shade=(float)a.getAnimatedValue();paintBars(barBase);});
    dimmer.start();
   });
  }
  @JavascriptInterface public void tool(String action){
   ui.post(()->{
    Tunnel t=Tunnel.current;
    if(action.equals("home")){
     if(t!=null&&t.upstream!=null)t.verify();
     last="";
     return;
    }
    if(action.equals("tetherSettings")){
     try{startActivity(new Intent("android.settings.TETHER_SETTINGS"));}
     catch(RuntimeException unavailable){
      try{startActivity(new Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS));}
      catch(RuntimeException ignored){toast("请在系统设置中打开 USB 网络共享");}
     }
     return;
    }
    if(action.equals("sharing")){
     if(t!=null&&!Tunnel.pending)try{
      t.syncSharing();
     }catch(Exception e){t.stopSharing();}
     return;
    }
    if(action.equals("diagnose")&&t==null&&!Tunnel.pending){
     if(Tunnel.detail.equals("正在测试当前节点…"))return;
     Tunnel.detail="正在测试当前节点…";
     Profile.work.execute(()->{
      if(Tunnel.pending||Tunnel.since!=0)return;
      String result;
      try{
       JSONObject profile=Profile.read(Main.this);
       if(profile.getJSONArray("nodes").length()==0){Tunnel.detail="请先导入节点";return;}
       int port=Check.port();
       JSONObject settings=new JSONObject(state()).put("probePort",port);
       Profile.load(Main.this,profile,settings,new JSONObject());
       Check.Result r=Check.verify(port);
       result=(r.ok?"节点可用 · ":"节点检测失败 · ")+r.description;
      }catch(Exception e){result="节点配置加载失败";}
      finally{if(Profile.core!=null)Profile.core.nativeReset();}
      if(!Tunnel.pending&&Tunnel.since==0)Tunnel.detail=result;
     });
     return;
    }
    if(t==null||Tunnel.pending){toast("请先连接 Flow");return;}
    if(action.equals("diagnose")){t.nextCheck=0;t.verify();return;}
    if(action.equals("rotate")||action.equals("pick")){
     startService(new Intent(Main.this,Tunnel.class).setAction(Tunnel.START).putExtra(action,true));return;
    }
    if(action.equals("speed")&&!Tunnel.test.equals("测速中…")){
     int port=Tunnel.probePort;
     Tunnel.test="测速中…";
     Check.workers.execute(()->{
      String result;
      try{result=Check.request(port,true);}catch(Exception e){result="测速未完成";}
      if(port==Tunnel.probePort)Tunnel.test=result;
     });
    }
   });
  }
  @JavascriptInterface public boolean online(){return onlineSource;}
  @JavascriptInterface public int ruleCount(boolean link){return link?linkRules:fileRules;}
  @JavascriptInterface public int links(){return linkCount;}
  @JavascriptInterface public void deleteNodes(String indices,int selected){
   Profile.work.execute(()->{
    if(Tunnel.since!=0||Tunnel.pending){toast("请先断开 Flow 再删除节点");js("deleted(false)");return;}
    try{
     int next=Profile.remove(Main.this,new JSONArray(indices),selected);
     listNodes();js("deleted(true,"+next+")");
    }catch(Exception e){toast("删除失败");js("deleted(false)");}
   });
  }
  @JavascriptInterface public boolean night(){return prefs.getBoolean("night",false);}
  @JavascriptInterface public void appearance(boolean dark){
   prefs.edit().putBoolean("night",dark).apply();ui.post(()->theme(dark));
  }
  @JavascriptInterface public void pickFile(){
   ui.post(()->{
    try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),43);}
    catch(ActivityNotFoundException e){toast("未找到系统文件选择器");js("importDone(false)");}
   });
  }
  @JavascriptInterface public String state(){return prefs.getString("ui","{}");}
  @JavascriptInterface public String apps(){return apps;}
  @JavascriptInterface public String nodes(){return names;}
  @JavascriptInterface public void store(String state,boolean apply){
   try{
    boolean keep=new JSONObject(state).optBoolean("keepSharing");
    if(keep!=new JSONObject(prefs.getString("ui","{}")).optBoolean("keepSharing")){
     Profile.work.execute(()->{
      try{Profile.sharePassword(Main.this,keep,false,false);}
      catch(Exception e){toast("共享密码未能保存");}
     });
    }
   }catch(JSONException e){return;}
   prefs.edit().putString("ui",state).apply();
   if(apply)ui.post(new Runnable(){
    public void run(){
     if(isDestroyed())return;
     if(Tunnel.pending){ui.removeCallbacks(this);ui.postDelayed(this,300);}
     else if(Tunnel.since!=0)start();
    }
   });
  }
  @JavascriptInterface public void power(){
   ui.post(()->{
    if(waiting||Tunnel.pending)return;
    if(Tunnel.since!=0){startService(new Intent(Main.this,Tunnel.class).setAction(Tunnel.STOP));return;}
    Intent i=VpnService.prepare(Main.this);
    if(i!=null){waiting=true;startActivityForResult(i,42);}else start();
   });
  }
  @JavascriptInterface public void download(String address){
   Profile.work.execute(()->{
    try{
     if(Tunnel.since!=0||Tunnel.pending){toast("请先断开 Flow 再更新订阅");js("importDone(false)");return;}
     js("previewUpdate("+Profile.download(Main.this,address.trim())+")");
    }catch(Throwable t){toast("导入失败，请检查 HTTPS 地址、网络及 Clash 的 proxies 列表");js("importDone(false)");}
   });
  }
  @JavascriptInterface public void measure(){
   Profile.work.execute(()->{
    if(Tunnel.pending){js("measured([])");return;}
    boolean temporary=Tunnel.since==0;
    try{
     JSONObject profile=Profile.read(Main.this);
     int count=profile.getJSONArray("nodes").length();
     if(!temporary){
      int generation=Tunnel.probePort;
      Check.workers.execute(()->{
       try{
        JSONArray values=Check.measure(count);
        js(generation==Tunnel.probePort&&Tunnel.since!=0?"measured("+values+")":"measured([])");
       }catch(Exception e){js("measured([])");}
      });
      return;
     }
     Profile.load(Main.this,profile,new JSONObject(state()),new JSONObject());
     JSONArray values=Check.measure(count);
     js("measured("+values+")");
    }catch(Exception e){toast("节点测试未完成");js("measured([])");}
    finally{if(temporary&&Profile.core!=null)Profile.core.nativeReset();}
   });
  }
 }
}
