package com.earfun.switcher;
import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {
 private final Handler ui=new Handler(Looper.getMainLooper());
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private IBluetoothControl remote; private boolean binding,busy;
 private BluetoothDevice selected;
 private TextView device,status,detail,permission;
 private Button choose,connect,block,restore,refresh;
 private Shizuku.UserServiceArgs args;
 private final int BG=0xff0c131f,PANEL=0xff182436,WHITE=0xffebf2ff,MUTED=0xff9daec7;
 private final Shizuku.OnBinderReceivedListener received=()->ui.post(this::prepare);
 private final Shizuku.OnBinderDeadListener dead=()->ui.post(()->{remote=null;binding=false;update();});
 private final Shizuku.OnRequestPermissionResultListener granted=(c,g)->ui.post(this::prepare);
 private final ServiceConnection service=new ServiceConnection(){
  public void onServiceConnected(ComponentName n,IBinder b){remote=IBluetoothControl.Stub.asInterface(b);binding=false;update();readStatus();}
  public void onServiceDisconnected(ComponentName n){remote=null;binding=false;update();}
 };
 @Override public void onCreate(Bundle b){super.onCreate(b);getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);buildUI();
  args=new Shizuku.UserServiceArgs(new ComponentName(this,BluetoothControl.class)).processNameSuffix("bluetooth").daemon(true).version(3);
  Shizuku.addBinderReceivedListenerSticky(received);Shizuku.addBinderDeadListener(dead);Shizuku.addRequestPermissionResultListener(granted);
  if(!hasPermission())requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT},11);else loadDevice();prepare();
 }
 private int dp(int n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
 private GradientDrawable round(int c){GradientDrawable d=new GradientDrawable();d.setColor(c);d.setCornerRadius(dp(16));return d;}
 private TextView text(String s,int size,int c){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(c);t.setGravity(Gravity.CENTER);t.setPadding(dp(8),dp(6),dp(8),dp(6));return t;}
 private Button button(String s,int c,Runnable r){Button b=new Button(this);b.setText(s);b.setTextColor(WHITE);b.setAllCaps(false);b.setTextSize(16);b.setBackground(round(c));b.setMinHeight(dp(55));b.setOnClickListener(v->r.run());return b;}
 private void add(LinearLayout l,View v,int top){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(top);l.addView(v,p);}
 private void buildUI(){ScrollView scroll=new ScrollView(this);scroll.setBackgroundColor(BG);scroll.setFillViewport(true);LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);root.setPadding(dp(22),dp(20),dp(22),dp(24));scroll.addView(root);setContentView(scroll);
  TextView title=text("EarFun Switch",28,WHITE);title.setTypeface(null,Typeface.BOLD);add(root,title,0);add(root,text("تحكم يدوي بالسماعة • بدون إنترنت",14,MUTED),0);
  LinearLayout panel=new LinearLayout(this);panel.setOrientation(1);panel.setBackground(round(PANEL));panel.setPadding(dp(12),dp(14),dp(12),dp(14));add(root,panel,20);
  ImageView img=new ImageView(this);img.setImageResource(R.drawable.ic_headphones);LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(dp(76),dp(76));ip.gravity=Gravity.CENTER;panel.addView(img,ip);
  device=text("EarFun Free Pro 2",21,WHITE);add(panel,device,6);status=text("الحالة غير مؤكدة",18,WHITE);add(panel,status,0);detail=text("اختر السماعة المقترنة",14,MUTED);add(panel,detail,0);
  choose=button("اختيار السماعة",PANEL,this::chooseDevice);add(panel,choose,8);
  connect=button("اتصال لجلسة واحدة",0xff2c64cf,()->operate(1));add(root,connect,20);
  block=button("فصل ومنع الاتصال التلقائي",0xff7e2f3f,()->operate(0));add(root,block,12);
  add(root,text("بعد وضع السماعة في العلبة يعاد المنع تلقائياً. طبّق المنع على الهاتفين أولاً.",14,MUTED),4);
  refresh=button("تحديث الحالة",PANEL,this::readStatus);add(root,refresh,8);
  permission=text("التحقق من الصلاحيات",14,MUTED);add(root,permission,12);
  add(root,button("إعداد الصلاحيات",PANEL,this::setup),4);
  restore=button("استعادة الاتصال التلقائي",PANEL,()->new AlertDialog.Builder(this).setMessage("استعادة الاتصال العادي؟").setPositiveButton("استعادة",(d,w)->operate(2)).setNegativeButton("إلغاء",null).show());add(root,restore,10);
  add(root,button("إعدادات البلوتوث",PANEL,()->startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS))),8);
  add(root,text("قبل حذف التطبيق استعد الاتصال التلقائي. نسخة تجريبية 0.3",12,MUTED),10);
 }
 private boolean hasPermission(){return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED;}
 private BluetoothAdapter adapter(){BluetoothManager m=getSystemService(BluetoothManager.class);return m==null?null:m.getAdapter();}
 private boolean btOn(){try{return hasPermission()&&adapter()!=null&&adapter().isEnabled();}catch(Exception e){return false;}}
 private boolean ready(){try{return Shizuku.pingBinder()&&Shizuku.checkSelfPermission()==PackageManager.PERMISSION_GRANTED;}catch(Exception e){return false;}}
 private void prepare(){if(isDestroyed())return;if(ready()&&remote==null&&!binding){try{binding=true;Shizuku.bindUserService(args,service);ui.postDelayed(()->{if(remote==null){binding=false;update();}},8000);}catch(Exception e){binding=false;detail.setText(e.toString());}}update();}
 private void setup(){
  if(!hasPermission()){requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT},11);return;}
  if(!btOn()){startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));return;}
  try{if(Shizuku.pingBinder()){if(!ready())Shizuku.requestPermission(12);else prepare();return;}}catch(Exception ignored){}
  new AlertDialog.Builder(this).setTitle("إعداد Shizuku").setMessage("١. ثبّت Shizuku الرسمي.\n٢. فعّل خيارات المطور وتصحيح الأخطاء اللاسلكي عبر Wi-Fi.\n٣. افتح Shizuku واختر Pairing ثم Start.\n٤. عد هنا واضغط إعداد الصلاحيات ثم سماح.\nقد يلزم تشغيل Shizuku مجدداً بعد إعادة تشغيل الهاتف.").setPositiveButton("فتح Shizuku",(d,w)->{Intent i=getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");if(i!=null)startActivity(i);else new AlertDialog.Builder(this).setMessage("حمّل Shizuku من shizuku.rikka.app/download/").setPositiveButton("حسناً",null).show();}).setNegativeButton("إغلاق",null).show();
 }
 private void select(BluetoothDevice d){selected=d;getPreferences(0).edit().putString("device",d.getAddress()).apply();device.setText(d.getName());update();}
 private void loadDevice(){if(!btOn())return;String saved=getPreferences(0).getString("device","");selected=null;for(BluetoothDevice d:adapter().getBondedDevices()){String n=d.getName();if(d.getAddress().equals(saved)||(saved.isEmpty()&&n!=null&&n.toLowerCase(Locale.ROOT).contains("earfun")&&n.toLowerCase(Locale.ROOT).contains("free pro 2"))){select(d);break;}}update();}
 private void chooseDevice(){if(!btOn()){setup();return;}List<BluetoothDevice> list=new ArrayList<>(adapter().getBondedDevices());if(list.isEmpty()){detail.setText("اربط السماعة من إعدادات البلوتوث أولاً");return;}String[] names=new String[list.size()];for(int i=0;i<names.length;i++)names[i]=list.get(i).getName()+"\n"+list.get(i).getAddress();new AlertDialog.Builder(this).setTitle("اختر السماعة").setItems(names,(d,w)->{select(list.get(w));readStatus();}).show();}
 private void update(){if(isDestroyed())return;boolean ok=remote!=null&&ready()&&btOn()&&selected!=null&&!busy;connect.setEnabled(ok);block.setEnabled(ok);restore.setEnabled(ok);refresh.setEnabled(ok);choose.setEnabled(!busy);permission.setText(!hasPermission()?"يلزم إذن الأجهزة القريبة":!btOn()?"البلوتوث مغلق":!ready()?"يلزم تشغيل Shizuku ومنح الإذن":remote==null?"خدمة التحكم لم تتصل بعد":"خدمة التحكم جاهزة");}
 private void showStatus(String r){
  String[] a=r.split("\\|",5);
  if(a.length<4||!a[0].equals("OK")){status.setText("تعذر التحقق");detail.setText(r);return;}
  boolean connected=a[1].equals("CONNECTED"),blocked=a[2].equals("BLOCKED"),temporary=a[3].equals("TEMP");
  status.setText(connected?"متصلة بهذا الهاتف":a[1].equals("CONNECTING")?"جاري الاتصال أو الفصل":"غير متصلة بهذا الهاتف");
  status.setTextColor(connected?0xff65dfad:WHITE);
  String message=temporary?"جلسة مؤقتة: سيعاد المنع عند انتهاء الاتصال":blocked&&!connected&&a[1].equals("DISCONNECTED")?"المنع مؤكد للصوت والمكالمات في النظام":blocked?"السياسة ممنوعة لكن الاتصال لم ينته بعد":a[2].equals("ALLOWED")?"الاتصال التلقائي مسموح — اضغط فصل ومنع":"سياسات غير موحدة — المنع غير مؤكد";
  if(a.length==5&&!a[4].isEmpty())message+="\nالمراقبة: "+a[4];
  detail.setText(message);
 }
 private interface Work{String run()throws Exception;}
 private void submit(Work w,java.util.function.Consumer<String> done){busy=true;update();worker.execute(()->{String r;try{r=w.run();}catch(Exception e){r="ERROR|"+e;}String result=r;ui.post(()->{if(isDestroyed())return;busy=false;update();done.accept(result);});});}
 private final Runnable liveRefresh=new Runnable(){public void run(){if(!isDestroyed()){readStatus();ui.postDelayed(this,3500);}}};
 @Override protected void onStart(){super.onStart();ui.removeCallbacks(liveRefresh);ui.post(liveRefresh);}
 @Override protected void onStop(){ui.removeCallbacks(liveRefresh);super.onStop();}
 private void readStatus(){if(busy||remote==null||selected==null||!btOn())return;IBluetoothControl r=remote;String addr=selected.getAddress();submit(()->r.status(addr),this::showStatus);}
 private void operate(int mode){if(busy||remote==null||selected==null)return;IBluetoothControl r=remote;String addr=selected.getAddress();status.setText("جاري تنفيذ الطلب…");submit(()->r.setMode(addr,mode),res->{if(!res.startsWith("OK|")){status.setText("لم يكتمل الطلب");detail.setText(res);return;}status.setText("تم إرسال الطلب — نتحقق من الحالة");ui.postDelayed(this::readStatus,1600);});}
 @Override protected void onResume(){super.onResume();if(hasPermission())loadDevice();prepare();ui.postDelayed(this::readStatus,500);}
 @Override public void onRequestPermissionsResult(int c,String[] p,int[] g){super.onRequestPermissionsResult(c,p,g);if(hasPermission())loadDevice();prepare();}
 @Override protected void onDestroy(){Shizuku.removeBinderReceivedListener(received);Shizuku.removeBinderDeadListener(dead);Shizuku.removeRequestPermissionResultListener(granted);if(remote!=null||binding)try{Shizuku.unbindUserService(args,service,false);}catch(Exception ignored){}worker.shutdownNow();ui.removeCallbacksAndMessages(null);super.onDestroy();}
}