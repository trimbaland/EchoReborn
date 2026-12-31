package org.echoreborn.display;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.util.Log;

import org.echoreborn.display.core.setup.HomeDoor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The phones that may share here without a code, and the door they use, open only while the display is showing and there is one. */
final class LinkedPhones {
    static final String SERVICE = "_echoreborn._tcp.";
    private static final int MOST = 8;
    private final Context context;
    private final SharedPreferences prefs;
    private final PrivateTokenVault vault = new PrivateTokenVault("echo_phones");
    private final HomeDoor.Inbox inbox;
    private volatile List<HomeDoor.Phone> phones = Collections.emptyList();
    private boolean showing;
    private HomeDoor door;
    private NsdManager.RegistrationListener notice;

    LinkedPhones(Context context, HomeDoor.Inbox inbox) {
        this.context = context.getApplicationContext(); this.inbox = inbox;
        prefs = this.context.getSharedPreferences("linked_phones", Context.MODE_PRIVATE);
        String saved = prefs.getString("phones", "");
        if (!saved.isEmpty()) try { phones = HomeDoor.decode(vault.decrypt(saved)); } catch (Exception e) { Log.w("EchoRebornPhone", "linked phones unreadable", e); }
    }
    List<HomeDoor.Phone> all() { return new ArrayList<>(phones); }
    private HomeDoor.Phone find(String id) { for (HomeDoor.Phone p : phones) if (p.id.equals(id)) return p; return null; }
    /** From any thread. False if it could not be stored safely, and then it is not linked. */
    synchronized boolean add(HomeDoor.Phone p) {
        List<HomeDoor.Phone> next = new ArrayList<>(phones);
        next.add(0, p); while (next.size() > MOST) next.remove(next.size() - 1);
        return keep(next);
    }
    synchronized void remove(String id) { List<HomeDoor.Phone> next = new ArrayList<>(phones); next.removeIf(p -> p.id.equals(id)); keep(next); }
    private boolean keep(List<HomeDoor.Phone> next) {
        try { if (!prefs.edit().putString("phones", next.isEmpty() ? "" : vault.encrypt(HomeDoor.encode(next))).commit()) return false; }
        catch (Exception e) { Log.w("EchoRebornPhone", "linked phones not stored", e); return false; }
        phones = next; settle(); return true;
    }
    synchronized void open(boolean on) { showing = on; settle(); }
    private void settle() {
        boolean want = showing && !phones.isEmpty();
        if (want == (door != null)) return;
        NsdManager nsd = context.getSystemService(NsdManager.class);
        if (!want) {
            door.close(); door = null;
            if (nsd != null && notice != null) try { nsd.unregisterService(notice); } catch (RuntimeException ignored) { }
            notice = null; return;
        }
        try { door = new HomeDoor(HomeDoor.PORT, this::find, inbox); door.start(); }
        catch (java.io.IOException e) { Log.w("EchoRebornPhone", "no door for phones", e); return; }
        // How a phone finds the display again after the router has given it another address. It says nothing about the household.
        NsdServiceInfo info = new NsdServiceInfo(); info.setServiceName("Echo Reborn"); info.setServiceType(SERVICE); info.setPort(HomeDoor.PORT);
        notice = new NsdManager.RegistrationListener() {
            @Override public void onRegistrationFailed(NsdServiceInfo i, int code) { Log.w("EchoRebornPhone", "not announced: " + code); }
            @Override public void onUnregistrationFailed(NsdServiceInfo i, int code) { }
            @Override public void onServiceRegistered(NsdServiceInfo i) { }
            @Override public void onServiceUnregistered(NsdServiceInfo i) { }
        };
        try { if (nsd != null) nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, notice); } catch (RuntimeException e) { notice = null; }
    }
}
