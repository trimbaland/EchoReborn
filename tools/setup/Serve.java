import org.echoreborn.display.core.setup.PhoneLink; import org.echoreborn.display.core.util.Json; import java.net.*;
public class Serve { public static void main(String[] a) throws Exception {
 PhoneLink l=new PhoneLink(InetAddress.getByName(a[0]),a[1].equals("es"),()->System.nanoTime()/1000000,(k,f)->{System.out.println("GOT "+k+" "+Json.write(f)); if(k.equals("youtube"))throw new IllegalArgumentException("Google did not accept that key."); if(k.equals("tapo"))throw new IllegalStateException("x"); return "Saved: "+k;},()->System.out.println("ENDED"));
 System.out.println("LINK "+l.link(a.length>2?a[2]:"")+" "+l.code()); l.start(); Thread.sleep(60000); l.close(); }}
