package org.echoreborn.display;

import org.echoreborn.display.core.recipe.Recipe;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Temporary, explicitly opened, private-LAN-only drop from a phone: one recipe, or one search key. No other commands are accepted. */
final class RecipeReceiver implements AutoCloseable {
    private final ServerSocket server;
    private volatile Socket client;
    private final AtomicBoolean closed=new AtomicBoolean(false);
    private final String pin=String.format(Locale.ROOT,"%08d",new SecureRandom().nextInt(100000000));
    private final long deadline=android.os.SystemClock.elapsedRealtime()+300000;
    /** Checks the text, or throws IllegalArgumentException with a message for the phone; returns what to do once the phone has its answer. */
    interface Drop{Runnable accept(String text);}
    private final Drop drop;
    private final String form,thanks;
    private final Runnable ended;
    private int failures=0;
    RecipeReceiver(InetAddress address,Consumer<Recipe> received,Runnable ended)throws IOException{
        this(address,text->{
            Recipe r;try{r=Recipe.parse(text);}catch(IllegalArgumentException e){throw new IllegalArgumentException("Recipe format not recognised. Go back and check the template.");}
            return ()->received.accept(r);
        },recipeForm(),"Recipe delivered",ended);
    }
    /** For the YouTube search key: a key that can only search, sent once over the home Wi-Fi. */
    static RecipeReceiver forKey(InetAddress address,Drop drop,Runnable ended)throws IOException{return new RecipeReceiver(address,drop,keyForm(),"Key delivered",ended);}
    private RecipeReceiver(InetAddress address,Drop drop,String form,String thanks,Runnable ended)throws IOException{
        this.drop=drop;this.form=form;this.thanks=thanks;this.ended=ended;
        server=new ServerSocket();
        server.bind(new InetSocketAddress(address,0));server.setSoTimeout(1000);
    }
    String address(){return "http://"+server.getInetAddress().getHostAddress()+":"+server.getLocalPort();}
    String pin(){return pin;}
    static InetAddress localAddress()throws SocketException{
        InetAddress fallback=null;
        Enumeration<NetworkInterface> all=NetworkInterface.getNetworkInterfaces();
        while(all.hasMoreElements()){
            NetworkInterface n=all.nextElement();
            if(!n.isUp()||n.isLoopback())continue;
            for(Enumeration<InetAddress> e=n.getInetAddresses();e.hasMoreElements();){
                InetAddress a=e.nextElement();
                if(a instanceof Inet4Address&&a.isSiteLocalAddress()){
                    if(n.getName().startsWith("wlan")||n.getName().startsWith("wifi"))return a;
                    if(fallback==null)fallback=a;
                }
            }
        }
        return fallback;
    }
    void start(){
        Thread t=new Thread(()->{
            try{
                while(!closed.get()&&android.os.SystemClock.elapsedRealtime()<deadline&&failures<6){
                    try(Socket s=server.accept()){
                        client=s;s.setSoTimeout(2000);
                        if(s.getInetAddress().isSiteLocalAddress()) handle(s);
                    }catch(SocketTimeoutException ignored){}catch(IOException ignored){}
                    finally{client=null;}
                }
            }finally{close();ended.run();}
        },"recipe-drop");t.setDaemon(true);t.start();
    }
    @Override public void close(){
        if(closed.compareAndSet(false,true)){
            try{server.close();}catch(IOException ignored){}
            Socket s=client;if(s!=null)try{s.close();}catch(IOException ignored){}
        }
    }
    private void handle(Socket socket)throws IOException{
        InputStream in=socket.getInputStream();OutputStream out=socket.getOutputStream();
        String request=line(in,1024);if(request==null)return;
        String[] parts=request.split(" ");if(parts.length!=3)return;
        int length=-1;boolean encoded=false,transferEncoding=false;String header;
        int headers=0;
        while((header=line(in,2048))!=null&&!header.isEmpty()){
            if(++headers>30)return;
            int colon=header.indexOf(':');if(colon<1)return;
            String key=header.substring(0,colon).trim().toLowerCase(Locale.ROOT),value=header.substring(colon+1).trim();
            if(key.equals("content-length")){if(length>=0)return;try{length=Integer.parseInt(value);}catch(NumberFormatException e){return;}}
            if(key.equals("content-type"))encoded=value.toLowerCase(Locale.ROOT).startsWith("application/x-www-form-urlencoded");
            if(key.equals("transfer-encoding"))transferEncoding=true;
        }
        if(!parts[1].equals("/")||transferEncoding){reply(out,404,"Not found");return;}
        if(parts[0].equals("GET")){reply(out,200,form);return;}
        if(!parts[0].equals("POST")||!encoded||length<1||length>180000){reply(out,400,"Invalid request");return;}
        byte[] body=new byte[length];int at=0;
        while(at<length){if(android.os.SystemClock.elapsedRealtime()>=deadline)return;int n=in.read(body,at,length-at);if(n<0)return;at+=n;}
        Map<String,String> fields=new HashMap<>();
        try{
            for(String part:new String(body,StandardCharsets.UTF_8).split("&")){
                int eq=part.indexOf('=');if(eq<1)continue;
                fields.put(URLDecoder.decode(part.substring(0,eq),"UTF-8"),URLDecoder.decode(part.substring(eq+1),"UTF-8"));
            }
        }catch(IllegalArgumentException e){reply(out,400,"Invalid form");return;}
        if(closed.get()||android.os.SystemClock.elapsedRealtime()>=deadline)return;
        if(!pin.equals(fields.get("pin"))){failures++;reply(out,403,"Wrong code. Go back and check the display.");return;}
        Runnable then;
        try{then=drop.accept(fields.getOrDefault("text",""));}
        catch(IllegalArgumentException e){reply(out,400,e.getMessage());return;}
        reply(out,200,"<h1>"+thanks+"</h1><p>Look at your kitchen display.</p>");
        then.run();close();
    }
    private String line(InputStream in,int limit)throws IOException{
        ByteArrayOutputStream buf=new ByteArrayOutputStream();
        for(int i=0;i<limit;i++){
            if(closed.get()||android.os.SystemClock.elapsedRealtime()>=deadline)throw new IOException("Expired");
            int b=in.read();if(b<0)return null;
            if(b=='\n')return new String(buf.toByteArray(),StandardCharsets.US_ASCII);
            if(b!='\r')buf.write(b);
        }
        throw new IOException("Header too long");
    }
    private static String recipeForm(){
        return "<h1>Send to Echo Reborn</h1><p>Paste a formatted recipe and enter the code on the display.</p>"
             +"<form method='post' action='/'><label>One-time code<input name='pin' inputmode='numeric' maxlength='8' required></label>"
             +"<label>Recipe<textarea name='text' rows='13' maxlength='24000' required placeholder='ECHO RECIPE 1'></textarea></label>"
             +"<button>Send recipe</button></form><p>This temporary connection is unencrypted. Use only your trusted home Wi-Fi.</p>";
    }
    private static String keyForm(){
        return "<h1>YouTube search key</h1><p>Paste the key and enter the code on the display.</p>"
             +"<form method='post' action='/'><label>One-time code<input name='pin' inputmode='numeric' maxlength='8' required></label>"
             +"<label>Key<input name='text' maxlength='140' required placeholder='AIza…' autocapitalize='off' autocorrect='off' autocomplete='off' spellcheck='false'></label>"
             +"<button>Send key</button></form><p>This temporary connection is unencrypted. Use only your trusted home Wi-Fi, and a key limited to YouTube Data API v3.</p>";
    }
    private static void reply(OutputStream out,int code,String body)throws IOException{
        String html="<!doctype html><html lang='en'><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'><title>Echo Reborn</title>"
                +"<style>body{max-width:32rem;margin:2rem auto;padding:1.25rem;font:17px system-ui;background:#eae4d9;color:#302e28}label{display:block;margin:1rem 0}input,textarea,button{display:block;width:100%;box-sizing:border-box;font:inherit;padding:.9rem;border:1px solid #756c5a;border-radius:.6rem;margin-top:.4rem}button{background:#4a5246;color:white}</style>"+body+"</html>";
        byte[] data=html.getBytes(StandardCharsets.UTF_8);
        String h="HTTP/1.1 "+code+" "+(code==200?"OK":"Error")+"\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: "+data.length+"\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nContent-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'\r\nConnection: close\r\n\r\n";
        out.write(h.getBytes(StandardCharsets.US_ASCII));out.write(data);out.flush();
    }
}
