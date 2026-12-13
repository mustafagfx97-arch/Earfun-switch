package com.earfun.switcher;
import android.bluetooth.*;
import android.content.Context;
import android.os.Binder;
import java.util.concurrent.*;
import org.lsposed.hiddenapibypass.HiddenApiBypass;

public final class BluetoothControl extends IBluetoothControl.Stub {
 private final Context context;
 private BluetoothAdapter adapter;
 private String adapterDiagnostic="not initialized";
 private static final int[] PROFILES={BluetoothProfile.A2DP,BluetoothProfile.HEADSET};
 public BluetoothControl(Context c){
  HiddenApiBypass.addHiddenApiExemptions("");
  Context shell=c;
  try{shell=c.createPackageContext("com.android.shell",0);}catch(Throwable ignored){}
  context=shell;
  initializeFramework();
 }
 private void initializeFramework(){
  try{
   Class<?> initializer=Class.forName("android.bluetooth.BluetoothFrameworkInitializer");
   Class<?> manager=Class.forName("android.os.BluetoothServiceManager");
   Object instance=manager.getDeclaredConstructor().newInstance();
   initializer.getDeclaredMethod("setBluetoothServiceManager",manager).invoke(null,instance);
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
   for(int i=0;i<2;i++){ps[i]=proxy(PROFILES[i]);int s=ps[i].getConnectionState(d),p=policy(ps[i],d);connected|=s==2;connecting|=s==1;blocked&=p==0;allowed&=p==100;}
   return "OK|"+(connected?"CONNECTED":connecting?"CONNECTING":"DISCONNECTED")+"|"+(blocked?"BLOCKED":allowed?"ALLOWED":"MIXED");
  }catch(Throwable e){return error(e);}finally{close(ps);Binder.restoreCallingIdentity(token);}
 }
 @Override public synchronized String setMode(String addr,int mode){
  long token=Binder.clearCallingIdentity();BluetoothProfile[] ps=new BluetoothProfile[2];int[] old=new int[2];boolean[] changed=new boolean[2];BluetoothDevice d=null;
  try{if(mode<0||mode>2)throw new IllegalArgumentException("Unknown mode");d=device(addr);
   for(int i=0;i<2;i++){ps[i]=proxy(PROFILES[i]);old[i]=policy(ps[i],d);}
   for(int i=0;i<2;i++){changed[i]=true;set(ps[i],d,mode==0?0:100);}
   if(mode==1){try{BluetoothDevice.class.getMethod("connect").invoke(d);}catch(NoSuchMethodException ignored){}}
   return "OK|REQUESTED";
  }catch(Throwable e){boolean restored=true;if(d!=null)for(int i=0;i<2;i++)if(changed[i])try{set(ps[i],d,old[i]==0?0:100);}catch(Throwable ignored){restored=false;}return error(e)+(restored?"":"; rollback incomplete");}
  finally{close(ps);Binder.restoreCallingIdentity(token);}
 }
 @Override public void destroy(){System.exit(0);}
}