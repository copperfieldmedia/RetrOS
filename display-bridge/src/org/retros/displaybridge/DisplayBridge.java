package org.retros.displaybridge;

import android.os.*;
import android.content.AttributionSource;
import java.io.*;
import java.lang.reflect.*;
import java.util.concurrent.*;

/** Optional ADB-shell process. Never loaded by the normal Android application. */
public final class DisplayBridge {
    private static final String DESCRIPTOR="org.retros.display.v1";
    private static final String AUTHORITY="org.retros.console.displaybridge";
    private static final long LEASE_MS=6000;
    private static final Class<?> SURFACE=type("android.view.SurfaceControl");
    private static IBinder panel;
    private static boolean off;
    private static File lease;
    private static long expiry;
    private static java.lang.Process guardianProcess;
    private static Class<?> type(String name) {try{return Class.forName(name);}catch(Exception e){throw new IllegalStateException(e);}}
    private static Object call(Class<?> owner,String name,Class<?>[] types,Object... args)throws Exception {Method m=owner.getDeclaredMethod(name,types);m.setAccessible(true);return m.invoke(null,args);}
    private static Object field(Object value,String name)throws Exception {Field f=value.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(value);}
    private static Object display(int id)throws Exception {
        Class<?> c=type("android.hardware.display.DisplayManagerGlobal");Object global=call(c,"getInstance",new Class<?>[]{});
        Method m=c.getMethod("getDisplayInfo",int.class);return m.invoke(global,id);
    }
    private static IBinder identifyPanel()throws Exception {
        // Match the default logical display's INTERNAL type and physical unique ID.
        // Never iterate and power down every physical display (which would include HDMI).
        Object d=display(0);if(d==null || ((Integer)field(d,"type"))!=1)throw new IOException("No unambiguous internal panel");
        String unique=(String)field(d,"uniqueId");if(!unique.startsWith("local:"))throw new IOException("Unsupported panel identity");
        long id=Long.parseLong(unique.substring(6));long[] ids=(long[])call(SURFACE,"getPhysicalDisplayIds",new Class<?>[]{});
        int matches=0;for(long candidate:ids)if(candidate==id)matches++;
        if(matches!=1)throw new IOException("Ambiguous physical panel");
        IBinder token=(IBinder)call(SURFACE,"getPhysicalDisplayToken",new Class<?>[]{long.class},id);
        if(token==null)throw new IOException("No internal panel token");return token;
    }
    private static boolean externalAvailable(int id) {
        try {Object d=display(id);return id!=0 && d!=null && ((Integer)field(d,"type"))==2 && (((Integer)field(d,"flags"))&8)!=0 && ((String)field(d,"uniqueId")).startsWith("local:");}
        catch(Exception e){return false;}
    }
    private static synchronized void writeLease(long value)throws IOException {
        File next=new File(lease.getPath()+".next");
        try(FileWriter writer=new FileWriter(next,false)){writer.write(Long.toString(value));}
        if(!next.renameTo(lease))throw new IOException("Atomic lease update failed");
    }
    private static void setPower(boolean enabled)throws Exception {call(SURFACE,"setDisplayPowerMode",new Class<?>[]{IBinder.class,int.class},panel,enabled?2:0);}
    private static synchronized boolean restore() {
        if(off)try{setPower(true);off=false;}catch(Exception ignored){}
        expiry=0;try{if(lease!=null)writeLease(0);}catch(IOException ignored){}
        return !off;
    }
    private static synchronized void renew(int displayId)throws Exception {
        if(guardianProcess==null || !guardianProcess.isAlive()){restore();throw new IOException("Restore guardian unavailable");}
        if(!externalAvailable(displayId)){restore();throw new IOException("External display unavailable");}
        if(off && SystemClock.elapsedRealtime()>expiry){setPower(true);off=false;}
        expiry=SystemClock.elapsedRealtime()+LEASE_MS;
        // Arm the independent guardian before touching panel power.
        writeLease(expiry);if(!off){off=true;setPower(false);}
    }
    private static void guard(int parent,File state)throws Exception {
        panel=identifyPanel();File ready=new File(state.getPath()+".ready");ready.createNewFile();boolean armed=false;
        long until=0;
        while(true) {
            try(BufferedReader r=new BufferedReader(new FileReader(state))){until=Long.parseLong(r.readLine());}catch(Exception ignored){}
            boolean alive=new File("/proc/"+parent).exists();
            if(until>0)armed=true;
            if(armed && (!alive || until==0 || SystemClock.elapsedRealtime()>until)) {try{setPower(true);armed=false;}catch(Exception ignored){}}
            if(!alive && !armed){ready.delete();state.delete();return;}
            Thread.sleep(500);
        }
    }
    /** Shell-only external provider acquisition; the normal APK uses only public Binder APIs. */
    private static void offerBinder(IBinder binder)throws Exception {
        Object manager=call(type("android.app.ActivityManager"),"getService",new Class<?>[]{});
        Class<?> api=type("android.app.IActivityManager");
        IBinder token=new Binder();
        Object holder=api.getMethod("getContentProviderExternal",String.class,int.class,IBinder.class,String.class)
            .invoke(manager,AUTHORITY,0,token,"RetrOS display helper");
        if(holder==null)throw new IOException("RetrOS display provider unavailable");
        try {
            Object provider=field(holder,"provider");Bundle extras=new Bundle();extras.putBinder("bridge",binder);
            Class<?> ipc=type("android.content.IContentProvider");
            if(Build.VERSION.SDK_INT>=31) {
                AttributionSource caller=new AttributionSource.Builder(android.os.Process.myUid()).setPackageName("com.android.shell").build();
                ipc.getMethod("call",AttributionSource.class,String.class,String.class,String.class,Bundle.class)
                    .invoke(provider,caller,AUTHORITY,"connect",null,extras);
            }else if(Build.VERSION.SDK_INT>=30) {
                ipc.getMethod("call",String.class,String.class,String.class,String.class,String.class,Bundle.class)
                    .invoke(provider,"com.android.shell",null,AUTHORITY,"connect",null,extras);
            }else {
                ipc.getMethod("call",String.class,String.class,String.class,String.class,Bundle.class)
                    .invoke(provider,"com.android.shell",AUTHORITY,"connect",null,extras);
            }
        }finally {
            api.getMethod("removeContentProviderExternalAsUser",String.class,IBinder.class,int.class).invoke(manager,AUTHORITY,token,0);
        }
    }
    public static void main(String[] args)throws Exception {
        int uid=android.os.Process.myUid();if(uid!=2000 && uid!=0)throw new SecurityException("ADB shell required");
        if(args.length==3 && args[0].equals("--guard")){guard(Integer.parseInt(args[1]),new File(args[2]));return;}
        panel=identifyPanel();
        if(args.length==1 && args[0].equals("--restore")){setPower(true);System.out.println("Internal panel restored");return;}
        if(args.length!=1)throw new IllegalArgumentException("Expected authorised application UID");
        int appUid=Integer.parseInt(args[0]);if(appUid<10000)throw new SecurityException("Invalid application UID");
        // Exclusive process lock prevents duplicate helpers from changing panel power.
        try(RandomAccessFile lockFile=new RandomAccessFile("/data/local/tmp/retros-display-bridge.lock","rw");
            java.nio.channels.FileLock lock=lockFile.getChannel().tryLock()) {
            if(lock==null)throw new IOException("Display helper already running");
            lease=new File("/data/local/tmp/retros-display-"+android.os.Process.myPid()+".lease");writeLease(0);
            File ready=new File(lease.getPath()+".ready");if(ready.exists() && !ready.delete())throw new IOException("Stale guardian state");
            ProcessBuilder guardian=new ProcessBuilder("/system/bin/app_process","/",DisplayBridge.class.getName(),"--guard",Integer.toString(android.os.Process.myPid()),lease.getPath());
            guardian.environment().put("CLASSPATH",System.getenv("CLASSPATH"));guardian.redirectErrorStream(true);guardian.redirectOutput(new File("/dev/null"));guardianProcess=guardian.start();
            long deadline=SystemClock.elapsedRealtime()+5000;
            while(!ready.exists() && SystemClock.elapsedRealtime()<deadline)Thread.sleep(50);
            if(!ready.exists())throw new IOException("Restore guardian unavailable");
            Runtime.getRuntime().addShutdownHook(new Thread(DisplayBridge::restore));
            ScheduledExecutorService watchdog=Executors.newSingleThreadScheduledExecutor();
            final int[] selected={-1};watchdog.scheduleAtFixedRate(()->{synchronized(DisplayBridge.class){if(off && (SystemClock.elapsedRealtime()>expiry || !externalAvailable(selected[0])))restore();}},500,500,TimeUnit.MILLISECONDS);
            Binder bridge=new Binder() {
                {attachInterface(null,DESCRIPTOR);}
                @Override protected boolean onTransact(int code,Parcel data,Parcel reply,int flags)throws RemoteException {
                    if(Binder.getCallingUid()!=appUid)throw new SecurityException("Unauthorised display client");
                    if((flags & IBinder.FLAG_ONEWAY)!=0 || reply==null)throw new SecurityException("Acknowledgement required");
                    if(code==IBinder.INTERFACE_TRANSACTION)return super.onTransact(code,data,reply,flags);
                    if(code!=1 && code!=2)return false;
                    data.enforceInterface(DESCRIPTOR);
                    int displayId=code==2?data.readInt():-1;
                    if(data.dataAvail()!=0)throw new SecurityException("Unexpected command data");
                    boolean accepted;
                    long identity=Binder.clearCallingIdentity();
                    try {
                        if(code==1)accepted=restore();
                        else {selected[0]=displayId;renew(displayId);accepted=true;}
                    }catch(Exception e){restore();accepted=false;}finally{Binder.restoreCallingIdentity(identity);}
                    reply.writeNoException();reply.writeInt(accepted?1:0);return true;
                }
            };
            String previousError=null;boolean readyPrinted=false;
            try {while(true) {
                try {
                    offerBinder(bridge);previousError=null;
                    if(!readyPrinted){System.out.println("RetrOS display bridge ready; internal panel only; 6 second lease");readyPrinted=true;}
                }catch(Exception e){
                    restore();Throwable reason=e instanceof InvocationTargetException?e.getCause():e;
                    String error=reason.getClass().getSimpleName()+": "+reason.getMessage();
                    if(!error.equals(previousError)){System.err.println("Display provider unavailable: "+error);previousError=error;}
                }
                Thread.sleep(3000);
            }}finally{restore();watchdog.shutdownNow();}
        }
    }
}
