package com.tablink;

import android.content.*;
import android.net.*;
import android.net.wifi.WifiManager;
import android.os.SystemClock;
import android.security.keystore.*;
import android.util.Base64;
import android.widget.Toast;
import java.io.*;
import java.net.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.util.*;
import javax.net.ssl.*;

final class Wireless implements Closeable {
    private static final int PORT=48577;
    private static final String ALIAS="tablink.wireless.v2";
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("wireless_v2",0);}
    static boolean paired(Context c){return prefs(c).contains("peer");}
    static void forget(Context c){prefs(c).edit().clear().apply();}

    private static synchronized KeyStore.PrivateKeyEntry identity(boolean create)throws Exception{
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if(!store.containsAlias(ALIAS)){
            if(!create)throw new IOException("Pair again using USB");
            KeyPairGenerator gen=KeyPairGenerator.getInstance("EC","AndroidKeyStore");
            gen.initialize(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_SIGN|KeyProperties.PURPOSE_VERIFY)
                    .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                    // Conscrypt hashes the TLS transcript before asking Android Keystore to sign.
                    .setDigests(KeyProperties.DIGEST_NONE,KeyProperties.DIGEST_SHA256,
                            KeyProperties.DIGEST_SHA384,KeyProperties.DIGEST_SHA512)
                    .setCertificateNotAfter(new Date(System.currentTimeMillis()+20L*365*86400000))
                    .build());
            gen.generateKeyPair();
        }
        return (KeyStore.PrivateKeyEntry)store.getEntry(ALIAS,null);
    }
    static void notice(Context c,String message){
        new android.os.Handler(c.getMainLooper()).post(()->Toast.makeText(c,message,Toast.LENGTH_LONG).show());
    }
    static void pair(Context c,Direct usb,long id,boolean tablet)throws Exception{
        if(usb.radio!=null||paired(c))throw new IOException("Forget the old pairing before pairing by cable");
        KeyStore.PrivateKeyEntry local=identity(true);
        try{CableTrust.checkSigner(local);}
        catch(GeneralSecurityException e){
            throw new IOException("Android TLS signing check failed • "+CableTrust.reason(e),e);
        }
        byte[] peer=CableTrust.exchange(usb.in,usb.out,id,tablet,local.getCertificate().getEncoded());
        if(!prefs(c).edit().putString("peer",Base64.encodeToString(peer,Base64.NO_WRAP)).commit())
            throw new IOException("Could not save wireless pairing");
        notice(c,"Wireless paired. Disconnect USB to use Wi-Fi.");
    }
    static String addresses()throws SocketException{
        ArrayList<String> ips=new ArrayList<>();
        for(NetworkInterface n:Collections.list(NetworkInterface.getNetworkInterfaces())){
            if(!n.isUp()||n.isLoopback()||n.getName().startsWith("rmnet"))continue;
            for(InetAddress a:Collections.list(n.getInetAddresses()))
                if(local(a))ips.add(a.getHostAddress());
        }
        return String.join("  ·  ",ips);
    }
    private static boolean local(InetAddress a){return a instanceof Inet4Address&&a.isSiteLocalAddress();}
    static InetAddress parse(String address)throws IOException{
        if(!address.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))throw new IOException("Enter the phone’s local IPv4 address");
        byte[] value=new byte[4];int i=0;
        for(String part:address.split("\\.")){
            int b=Integer.parseInt(part);
            if(b>255)throw new IOException("Invalid IP address");
            value[i++]=(byte)b;
        }
        InetAddress ip=InetAddress.getByAddress(value);
        if(!local(ip))throw new IOException("Use a private Wi-Fi address");
        return ip;
    }
    private Network wifi;
    private void findWifi(Context c)throws IOException{
        ConnectivityManager cm=c.getSystemService(ConnectivityManager.class);
        for(Network n:cm.getAllNetworks()){
            NetworkCapabilities caps=cm.getNetworkCapabilities(n);
            if(caps==null||!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    ||!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN))continue;
            wifi=n;
            return;
        }
        throw new IOException("Connect this tablet to the same Wi-Fi network as the phone");
    }
    /** Searches the Wi-Fi network, then tries the typed address if nothing answers. */
    private InetAddress locate(Context c)throws IOException{
        ArrayList<InetAddress> targets=new ArrayList<>();
        targets.add(InetAddress.getByName("255.255.255.255"));
        LinkProperties lp=c.getSystemService(ConnectivityManager.class).getLinkProperties(wifi);
        if(lp!=null)for(LinkAddress a:lp.getLinkAddresses())
            if(local(a.getAddress()))targets.add(Discovery.broadcast(a.getAddress().getAddress(),a.getPrefixLength()));
        try(DatagramSocket socket=new DatagramSocket()){
            wifi.bindSocket(socket);
            InetAddress found=Discovery.find(socket,targets,Discovery.PORT,900);
            if(found!=null&&local(found))return found;
        }
        return address.isEmpty()?null:parse(address);
    }

    final String address; // null on phone; typed fallback (may be empty) on tablet
    Wireless(String address){this.address=address;}
    private volatile ServerSocket listener;
    private volatile Socket transport;
    private volatile boolean closed;
    private WifiManager.WifiLock lock;
    private synchronized void boost(Context c){
        if(closed)return;
        try{
            WifiManager wm=c.getApplicationContext().getSystemService(WifiManager.class);
            lock=wm.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY,"TabLink:wireless");
            lock.acquire();
        }catch(RuntimeException ignored){lock=null;}
    }
    java.net.InetAddress peer(){
        Socket current=transport;
        return current==null?null:current.getInetAddress();
    }
    /** A UDP socket on the same Wi-Fi network as the secure connection (tablet only). */
    DatagramSocket datagrams()throws IOException{
        DatagramSocket socket=new DatagramSocket();
        try{if(wifi!=null)wifi.bindSocket(socket);}
        catch(IOException e){socket.close();throw e;}
        return socket;
    }
    private void check()throws IOException{if(closed)throw new IOException("Cancelled");}
    SSLSocket open(Context c)throws Exception{
        boolean tablet=address!=null;
        String pin=prefs(c).getString("peer",null);
        if(pin==null)throw new IOException("Pair both devices over USB first");
        SSLContext context=CableTrust.context(new CableTrust.Keys(identity(false)),Base64.decode(pin,Base64.NO_WRAP));
        InetAddress destination=null;
        if(tablet)findWifi(c);
        long until=SystemClock.elapsedRealtime()+(tablet?25000:90000);
        String lastFailure=null;
        Discovery.Responder responder=null;
        WifiManager.MulticastLock hearing=null;
        try{
            if(!tablet){
                listener=new ServerSocket();
                check();
                listener.setReuseAddress(true);
                listener.bind(new InetSocketAddress("0.0.0.0",PORT),3);
                listener.setSoTimeout(1000);
                try{
                    hearing=c.getApplicationContext().getSystemService(WifiManager.class).createMulticastLock("TabLink:find");
                    hearing.acquire();
                    responder=new Discovery.Responder();
                }catch(IOException|RuntimeException unavailable){
                    // The tablet can still use the address shown on this screen.
                    android.util.Log.i("TabLink","Phone search unavailable",unavailable);
                }
            }
            while(SystemClock.elapsedRealtime()<until){
                check();
                if(tablet){
                    destination=locate(c);
                    if(destination==null){check();Thread.sleep(350);continue;}
                    transport=new Socket();
                    check();
                    wifi.bindSocket(transport);
                    try{transport.connect(new InetSocketAddress(destination,PORT),1800);}
                    catch(IOException e){transport.close();check();Thread.sleep(450);continue;}
                }else{
                    try{transport=listener.accept();}catch(SocketTimeoutException e){continue;}
                    if(!local(transport.getInetAddress())||!local(transport.getLocalAddress())){transport.close();continue;}
                }
                check();
                try{
                    transport.setTcpNoDelay(true);
                    transport.setSendBufferSize(tablet?16384:131072);
                    SSLSocket tls=(SSLSocket)context.getSocketFactory().createSocket(transport,
                            transport.getInetAddress().getHostAddress(),transport.getPort(),true);
                    CableTrust.handshake(tls,tablet);
                    boost(c);
                    return tls;
                }catch(IOException e){
                    String localIp=transport.getLocalAddress().getHostAddress();
                    transport.close();
                    lastFailure=CableTrust.reason(e);
                    if(tablet)throw new IOException("Secure connection to "+destination.getHostAddress()+" failed • "+lastFailure,e);
                    if(!closed&&c instanceof Host)((Host)c).status("Waiting for paired tablet…\nPhone IP  "+
                            localIp+"\nLast connection • "+lastFailure);
                }
            }
            if(lastFailure!=null)throw new IOException("Secure connection failed • "+lastFailure);
            throw new IOException(tablet?"Phone not found. Start Wireless DeX on the phone and check both are on the same Wi-Fi. If it still fails, enter the phone’s IP address in Settings.":"No paired tablet connected. Check Wi-Fi and retry.");
        }finally{
            if(listener!=null)listener.close();
            if(responder!=null)responder.close();
            if(hearing!=null&&hearing.isHeld())hearing.release();
        }
    }
    public synchronized void close(){
        closed=true;
        try{if(listener!=null)listener.close();}catch(IOException ignored){}
        try{if(transport!=null)transport.close();}catch(IOException ignored){}
        if(lock!=null&&lock.isHeld())lock.release();
        lock=null;
    }
}
