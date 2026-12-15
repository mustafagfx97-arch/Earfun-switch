package com.earfun.switcher;
import android.bluetooth.*;
import android.content.Context;
import android.os.Binder;
import java.util.concurrent.*;
import org.lsposed.hiddenapibypass.HiddenApiBypass;

public final class BluetoothControl extends IBluetoothControl.Stub {
 private final Context context;
 private BluetoothAdapter adapter;
 private final ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();
 private String sessionAddress=null;
 private boolean seenConnected=false;
 private long sessionStart=0, disconnectedSince=0;
 private String lastMonitorError="";
 private String adapterDiagnostic="not initialized";
 private static final int[] PROFILES={BluetoothProfile.A2DP,BluetoothProfile.HEADSET};
 public BluetoothControl(Context c){
  HiddenApiBypass.addHiddenApiExemptions("");
  Context shell=c;
  try{shell=c.createPackageContext("com.android.shell",0);}catch(Throwable ignored){}
  context=shell;
  initializeFramework();
  timer.scheduleWithFixedDelay(this::monitor,2,2,TimeUnit.SECONDS);
 }
 private void initializeFramework(){
  try{
   Class<?> initializer=Class.forName("android.bluetooth.BluetoothFrameworkInitializer");
   Class<?> manager=Class.forName("android.os.BluetoothServiceManager");
   java.lang.reflect.Constructor<?> constructor=manager.getDeclaredConstructor();
   constructor.setAccessible(true);
   Object instance=constructor.newInstance();
   java.lang.reflect.Method setter=initializer.getDeclaredMethod("setBluetoothServiceManager",manager);
   setter.setAccessible(true);
   setter.invoke(null,instance);
  }catch(Throwable ignored){}
  try{BluetoothAdapter.class.getMethod("disableBluetoothGetStateCache").invoke(null);}catch(Throwable ignored){}
 }
 private BluetoothAdapter resolveAdapter(){
  if(adapter!=null)try{if(adapter.getState()==BluetoothAdapter.STATE_ON)return adapter;}catch(Throwable ignored){}
  initializeFramework();
  StringBuilder details=new StringBuilder("uid=").append(android.os.Process.myUid());
  for(int attempt=0;attempt<3;attempt++){
   for(int i=0;i<3;i++){
    try{
     BluetoothAdapter candidate=null;
     if(i==0){
      android.content.AttributionSource source=new android.content.AttributionSource.Builder(android.os.Process.myUid()).setPackageName("com.android.shell").build();
      candidate=(BluetoothAdapter)BluetoothAdapter.class.getDeclaredMethod("createAdapter",android.content.AttributionSource.class).invoke(null,source);
     }else if(i==1){
      BluetoothManager m=(BluetoothManager)context.getSystemService(Context.BLUETOOTH_SERVICE);
      if(m!=null)candidate=m.getAdapter();
     }else candidate=BluetoothAdapter.getDefaultAdapter();
     if(candidate==null){details.append("; tier ").append(i).append(" null");continue;}
     int state=candidate.getState();
     details.append("; tier ").append(i).append(" state=").append(state);
     if(state==BluetoothAdapter.STATE_ON){adapterDiagnostic=details.toString();return candidate;}
    }catch(Throwable e){while(e.getCause()!=null)e=e.getCause();details.append("; tier ").append(i).append(" ").append(e.getClass().getSimpleName()).append(":").append(e.getMessage());}
   }
   if(attempt<2)android.os.SystemClock.sleep(500);
  }
  adapterDiagnostic=details.toString();
  return null;
 }
 private BluetoothDevice device(String addr){
  adapter=resolveAdapter();
  if(adapter==null)throw new IllegalStateException("Cannot access Bluetooth service: "+adapterDiagnostic);
  BluetoothDevice d=adapter.getRemoteDevice(addr);
  if(d.getBondState()!=BluetoothDevice.BOND_BONDED)throw new IllegalArgumentException("Not paired according to privileged service; "+adapterDiagnostic);
  return d;
 }
 private BluetoothProfile proxy(int id)throws Exception{
  CountDownLatch latch=new CountDownLatch(1);BluetoothProfile[] out=new BluetoothProfile[1];
  if(!adapter.getProfileProxy(context,new BluetoothProfile.ServiceListener(){
   public void onServiceConnected(int p,BluetoothProfile v){out[0]=v;latch.countDown();}
   public void onServiceDisconnected(int p){latch.countDown();}
  },id))throw new IllegalStateException("Profile unavailable");
  if(!latch.await(4,TimeUnit.SECONDS)||out[0]==null)throw new IllegalStateException("Profile timeout");
  return out[0];
 }
 private int policy(BluetoothProfile p,BluetoothDevice d)throws Exception{
  return (Integer)p.getClass().getMethod("getConnectionPolicy",BluetoothDevice.class).invoke(p,d);
 }
 private void set(BluetoothProfile p,BluetoothDevice d,int v)throws Exception{
  Object result=p.getClass().getMethod("setConnectionPolicy",BluetoothDevice.class,int.class).invoke(p,d,v);
  if(!Boolean.TRUE.equals(result)||policy(p,d)!=v)throw new IllegalStateException("Policy not confirmed");
 }
 private void close(BluetoothProfile[] ps){for(int i=0;i<ps.length;i++)if(ps[i]!=null)try{adapter.closeProfileProxy(PROFILES[i],ps[i]);}catch(Exception ignored){}}
 private String error(Throwable t){while(t.getCause()!=null)t=t.getCause();return "ERROR|"+t.getClass().getSimpleName()+": "+t.getMessage();}
 @Override public synchronized String status(String addr){
  long token=Binder.clearCallingIdentity();BluetoothProfile[] ps=new BluetoothProfile[2];
  try{BluetoothDevice d=device(addr);boolean connected=false,connecting=false,blocked=true,allowed=true;
   for(int i=0;i<2;i++){ps[i]=proxy(PROFILES[i]);int s=ps[i].getConnectionState(d),p=policy(ps[i],d);connected|=s==2;connecting|=s==1||s==3;blocked&=p==0;allowed&=p==100;}
   return "OK|"+(connected?"CONNECTED":connecting?"CONNECTING":"DISCONNECTED")+"|"+(blocked?"BLOCKED":allowed?"ALLOWED":"MIXED")+"|"+(addr.equals(sessionAddress)?"TEMP":"NORMAL")+"|"+lastMonitorError;
  }catch(Throwable e){return error(e);}finally{close(ps);Binder.restoreCallingIdentity(token);}
 }
 private void resetSession(){sessionAddress=null;seenConnected=false;sessionStart=0;disconnectedSince=0;}
 private String applyMode(String addr,int mode){
  long token=Binder.clearCallingIdentity();BluetoothProfile[] ps=new BluetoothProfile[2];int[] old=new int[2];boolean[] changed=new boolean[2];BluetoothDevice d=null;
  try{
   if(mode<0||mode>2)throw new IllegalArgumentException("Unknown mode");
   d=device(addr);
   for(int i=0;i<2;i++){ps[i]=proxy(PROFILES[i]);old[i]=policy(ps[i],d);}
   for(int i=0;i<2;i++){changed[i]=true;set(ps[i],d,mode==0?0:100);}
   if(mode==0){
    for(BluetoothProfile profile:ps){
     if(profile.getConnectionState(d)!=BluetoothProfile.STATE_DISCONNECTED){
      try{profile.getClass().getMethod("disconnect",BluetoothDevice.class).invoke(profile,d);}catch(NoSuchMethodException ignored){}
     }
    }
   }else if(mode==1){
    try{BluetoothDevice.class.getMethod("connect").invoke(d);}catch(NoSuchMethodException ignored){}
   }
   return "OK|REQUESTED";
  }catch(Throwable e){
   boolean restored=true;
   if(mode!=0&&d!=null)for(int i=0;i<2;i++)if(changed[i])try{set(ps[i],d,old[i]==0?0:100);}catch(Throwable ignored){restored=false;}
   return error(e)+(mode==0?"; block may be partial":restored?"":"; rollback incomplete");
  }finally{close(ps);Binder.restoreCallingIdentity(token);}
 }
 @Override public synchronized String setMode(String addr,int mode){
  if(sessionAddress!=null&&!sessionAddress.equals(addr))return "ERROR|Finish the current session before choosing another device";
  lastMonitorError="";
  if(mode==1){
   // Arm the monitor BEFORE allowing connection, so failed requests also get re-blocked.
   sessionAddress=addr;sessionStart=android.os.SystemClock.elapsedRealtime();seenConnected=false;disconnectedSince=0;
   String result=applyMode(addr,mode);
   if(!result.startsWith("OK|")){
    String safe=applyMode(addr,0);
    if(safe.startsWith("OK|"))resetSession();
    else lastMonitorError=safe;
   }
   return result;
  }
  String result=applyMode(addr,mode);
  if(result.startsWith("OK|"))resetSession();
  return result;
 }
 private synchronized void monitor(){
  if(sessionAddress==null)return;
  try{
   String addr=sessionAddress;
   long now=android.os.SystemClock.elapsedRealtime();
   String r=status(addr);
   if(!r.startsWith("OK|")){
    lastMonitorError=r;
    // If the radio is off or inaccessible, retry after it becomes available.
    if(now-sessionStart>35000){
     String safe=applyMode(addr,0);
     if(safe.startsWith("OK|")){resetSession();lastMonitorError="";}else lastMonitorError=safe;
    }
    return;
   }
   lastMonitorError="";
   String[] fields=r.split("\\|",5);
   String connection=fields[1];
   if("CONNECTED".equals(connection)){seenConnected=true;disconnectedSince=0;return;}
   if("CONNECTING".equals(connection)&&now-sessionStart<35000){disconnectedSince=0;return;}
   if(disconnectedSince==0)disconnectedSince=now;
   boolean finished=(seenConnected&&now-disconnectedSince>=3000)||(!seenConnected&&now-sessionStart>=35000);
   if(!finished)return;
   String safe=applyMode(addr,0);
   if(safe.startsWith("OK|")){
    String check=status(addr);
    if(check.startsWith("OK|DISCONNECTED|BLOCKED")){resetSession();lastMonitorError="";}
    else lastMonitorError="Block not verified: "+check;
   }else lastMonitorError=safe;
  }catch(Throwable e){lastMonitorError=error(e);}
 }
 @Override public synchronized void destroy(){
  if(sessionAddress!=null)try{applyMode(sessionAddress,0);}catch(Throwable ignored){}
  timer.shutdownNow();System.exit(0);
 }
}