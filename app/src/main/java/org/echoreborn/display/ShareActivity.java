package org.echoreborn.display;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.util.Log;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;

import org.echoreborn.display.core.music.YouTube;
import org.echoreborn.display.core.setup.DisplayClient;
import org.echoreborn.display.core.util.Json;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Runs on a phone: the Share button's way to the kitchen display, and the one-time link to it. */
public final class ShareActivity extends Activity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final PrivateTokenVault vault = new PrivateTokenVault("echo_display");
    private final boolean es = Locale.getDefault().getLanguage().equals("es");
    private AlertDialog dialog;
    private DisplayClient display;
    private interface Then { void accept(String message); }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        String kept = prefs().getString("display", "");
        if (!kept.isEmpty()) try { display = DisplayClient.decode(vault.decrypt(kept)); } catch (Exception e) { Log.w("EchoRebornShare", "link unreadable", e); }
        act(getIntent());
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); act(i); }
    @Override protected void onDestroy() { io.shutdownNow(); if (dialog != null) { dialog.setOnDismissListener(null); dialog.dismiss(); } super.onDestroy(); }
    private SharedPreferences prefs() { return getSharedPreferences("linked_display", Context.MODE_PRIVATE); }
    private boolean keep(DisplayClient d) {
        try { if (!prefs().edit().putString("display", vault.encrypt(d.encode())).commit()) return false; } catch (Exception e) { Log.w("EchoRebornShare", "link not stored", e); return false; }
        display = d; return true;
    }

    private void act(Intent i) {
        Uri link = i.getData();
        if (Intent.ACTION_VIEW.equals(i.getAction()) && link != null) { link(link.getQueryParameter("at"), link.getQueryParameter("code")); return; }
        CharSequence raw = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
        String text = raw == null ? "" : raw.toString().trim();
        if (text.isEmpty()) { finish(); return; }
        String list = YouTube.playlistIn(text);
        if (display == null) { notLinked(list.isEmpty()); return; }
        boolean song = !YouTube.songIn(text).isEmpty();
        // A song opened from inside a playlist carries both.
        if (song && !list.isEmpty()) show(new AlertDialog.Builder(this).setTitle(es ? "¿Qué quieres compartir?" : "What would you like to share?")
                .setItems(es ? new String[]{"Esta canción", "La lista entera"} : new String[]{"This song", "The whole playlist"}, (d, which) -> { if (which == 0) song(text); else playlist(text); })
                .setNegativeButton(es ? "Cancelar" : "Cancel", null));
        else if (song) song(text);
        else if (!list.isEmpty()) playlist(text);
        else show(new AlertDialog.Builder(this).setTitle(es ? "Enviar a la pantalla como" : "Send to the display as")
                    .setItems(es ? new String[]{"Receta", "Lista de la compra"} : new String[]{"Recipe", "Shopping list"}, (d, which) -> send(UUID.randomUUID().toString(), which == 0 ? "recipe" : "shopping", Json.o("text", text), this::say))
                    .setNegativeButton(es ? "Cancelar" : "Cancel", null));
    }

    // ------------------------------------------------------------ linking, once

    private void link(String at, String code) {
        if (!DisplayClient.plausible(at, code)) { say(es ? "Ese enlace no es de tu pantalla. Vuelve a escanear su código." : "That link isn't from your display. Scan its code again."); return; }
        show(new AlertDialog.Builder(this).setTitle(es ? "¿Vincular este móvil?" : "Link this phone?")
                .setMessage((es ? "Desde ahora, Compartir en YouTube enviará canciones y listas a la pantalla de la cocina (" : "From now on, Share in YouTube will send songs and playlists to the kitchen display (") + at.split(":")[0] + ").")
                .setNegativeButton(es ? "Cancelar" : "Cancel", null)
                .setPositiveButton(es ? "Vincular" : "Link", (d, w) -> {
                    working(es ? "Vinculando…" : "Linking…");
                    io.execute(() -> {
                        String said;
                        try { said = keep(DisplayClient.link(at, code, phoneName())) ? (es ? "Listo. En YouTube, abre una canción o una lista, toca Compartir y elige Pantalla de la cocina." : "Done. In YouTube, open a song or playlist, tap Share and choose Kitchen display.")
                                : es ? "Este móvil no pudo guardar el vínculo." : "This phone couldn't store the link."; }
                        catch (IllegalArgumentException refused) { said = refused.getMessage(); }
                        catch (Exception e) { Log.w("EchoRebornShare", "not linked", e); said = es ? "No hay respuesta. Comprueba que la pantalla sigue mostrando el código y que estáis en la misma Wi-Fi." : "No answer. Check the display is still showing the code, and that this phone is on the same Wi-Fi."; }
                        final String s = said; main.post(() -> say(s));
                    });
                }));
    }
    private String phoneName() { String n = Settings.Global.getString(getContentResolver(), "device_name"); return n == null || n.trim().isEmpty() ? Build.MODEL : n; }
    private void notLinked(boolean offerHere) {
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(es ? "Vincula este móvil una vez" : "Link this phone once")
                .setMessage(es ? "En la pantalla de la cocina: Ajustes → Compartir desde el móvil → Vincular un móvil. Escanea el código con la cámara y toca «Vincular este móvil»." : "On the kitchen display: Settings → Share from your phone → Link a phone. Scan the code with the camera and tap “Link this phone”.")
                .setPositiveButton("OK", null);
        // Sharing on the display itself, or using this device as one.
        if (offerHere) b.setNeutralButton(es ? "Abrir aquí" : "Open here", (d, w) -> startActivity(new Intent(getIntent()).setComponent(null).setClass(this, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        show(b);
    }

    // ------------------------------------------------------------ sharing

    private void playlist(String text) {
        send(UUID.randomUUID().toString(), "playlist-name", Json.o("text", text), suggested -> name(text, suggested));
    }
    private void song(String text) {
        send(UUID.randomUUID().toString(), "song-name", Json.o("text", text), title -> show(new AlertDialog.Builder(this).setTitle(title)
                .setItems(es ? new String[]{"Poner ahora", "Añadir a favoritas"} : new String[]{"Play now", "Add to favourites"}, (d, which) -> send(UUID.randomUUID().toString(), which == 0 ? "song-play" : "song-keep", Json.o("text", text), this::say))
                .setNegativeButton(es ? "Cancelar" : "Cancel", null)));
    }
    private void name(String text, String suggested) {
        EditText name = new EditText(this);
        name.setSingleLine(); name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES); name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(40)});
        name.setHint(es ? "Guitarra tranquila" : "Chill house"); name.setText(suggested); name.setSelection(name.getText().length());
        FrameLayout box = new FrameLayout(this); int gap = Math.round(20 * getResources().getDisplayMetrics().density); box.setPadding(gap, 0, gap, 0); box.addView(name);
        show(new AlertDialog.Builder(this).setTitle(es ? "¿Cómo la llamarás?" : "What will you call it?").setMessage(es ? "“Oye Pepe, pon mi lista …”" : "“Hey Pepe, play my … playlist”").setView(box)
                .setNegativeButton(es ? "Cancelar" : "Cancel", null)
                .setPositiveButton(es ? "Guardar" : "Save", (d, w) -> {
                    String n = name.getText().toString().trim();
                    if (n.isEmpty()) { again(es ? "Ponle un nombre." : "Give it a name.", () -> name(text, "")); return; }
                    send(UUID.randomUUID().toString(), "playlist", Json.o("text", text, "name", n), this::say, () -> name(text, n));
                }));
        if (dialog.getWindow() != null) dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
    }
    private void send(String id, String kind, Map<String, Object> fields, Then then) { send(id, kind, fields, then, null); }
    /** edit, if given, lets the person change what the display refused. */
    private void send(String id, String kind, Map<String, Object> fields, Then then, Runnable edit) {
        working(kind.endsWith("-name") ? (es ? "Buscando en YouTube…" : "Looking on YouTube…") : es ? "Enviando…" : "Sending…");
        io.execute(() -> {
            Runnable next;
            try {
                DisplayClient.Reply r = deliver(id, kind, fields);
                next = r.ok ? () -> then.accept(r.message) : edit != null ? () -> again(r.message, edit) : () -> say(r.message);
            } catch (DisplayClient.UnknownPhone e) { next = () -> notLinked(false); }
            catch (Exception e) {
                Log.w("EchoRebornShare", "not sent", e);
                next = () -> show(new AlertDialog.Builder(this).setMessage(es ? "No encuentro la pantalla de la cocina. Tiene que estar encendida con Echo Reborn abierto, y el móvil en la misma Wi-Fi." : "Can't find the kitchen display. It has to be on and showing Echo Reborn, with this phone on the same Wi-Fi.")
                        .setNegativeButton(es ? "Cerrar" : "Close", null).setPositiveButton(es ? "Reintentar" : "Try again", (d, w) -> send(id, kind, fields, then, edit)));
            }
            main.post(next);
        });
    }
    /** At the last known address, or wherever the display says it is now. */
    private DisplayClient.Reply deliver(String id, String kind, Map<String, Object> fields) throws Exception {
        try { return display.send(id, kind, fields); }
        catch (java.net.SocketTimeoutException | java.net.ConnectException | java.net.NoRouteToHostException moved) { return search(id, kind, fields, moved); }
        // Something else has the old address.
        catch (java.io.IOException other) { return search(id, kind, fields, other); }
    }
    private DisplayClient.Reply search(String id, String kind, Map<String, Object> fields, java.io.IOException why) throws Exception {
        NsdManager nsd = getSystemService(NsdManager.class);
        if (nsd == null) throw why;
        BlockingQueue<NsdServiceInfo> seen = new LinkedBlockingQueue<>();
        NsdManager.DiscoveryListener ear = new NsdManager.DiscoveryListener() {
            @Override public void onServiceFound(NsdServiceInfo i) { seen.add(i); }
            @Override public void onServiceLost(NsdServiceInfo i) { }
            @Override public void onDiscoveryStarted(String t) { }
            @Override public void onDiscoveryStopped(String t) { }
            @Override public void onStartDiscoveryFailed(String t, int code) { }
            @Override public void onStopDiscoveryFailed(String t, int code) { }
        };
        nsd.discoverServices(LinkedPhones.SERVICE, NsdManager.PROTOCOL_DNS_SD, ear);
        try {
            long until = System.nanoTime() + 6_000_000_000L; NsdServiceInfo i;
            while ((i = seen.poll(Math.max(0, until - System.nanoTime()), TimeUnit.NANOSECONDS)) != null) {
                LinkedBlockingQueue<NsdServiceInfo> found = new LinkedBlockingQueue<>();
                nsd.resolveService(i, new NsdManager.ResolveListener() {
                    @Override public void onResolveFailed(NsdServiceInfo x, int code) { }
                    @Override public void onServiceResolved(NsdServiceInfo x) { found.add(x); }
                });
                NsdServiceInfo where = found.poll(3, TimeUnit.SECONDS);
                if (where == null || where.getHost() == null || where.getHost().getHostAddress() == null) continue;
                DisplayClient there = display.at(where.getHost().getHostAddress());
                // Another household's display, or a neighbour pretending, cannot answer for this key.
                try { DisplayClient.Reply r = there.send(id, kind, fields); keep(there); return r; } catch (java.io.IOException notThatOne) { Log.i("EchoRebornShare", "not the linked display", notThatOne); }
            }
        } finally { try { nsd.stopServiceDiscovery(ear); } catch (RuntimeException ignored) { } }
        throw why;
    }

    // ------------------------------------------------------------ one dialog at a time; closing the last one ends this

    private void show(AlertDialog.Builder b) {
        if (isFinishing() || isDestroyed()) return;
        AlertDialog old = dialog; AlertDialog d = b.create(); dialog = d;
        if (old != null) old.dismiss();
        d.setOnDismissListener(x -> { if (dialog == d) finish(); });
        d.show();
    }
    private void say(String text) { show(new AlertDialog.Builder(this).setMessage(text).setPositiveButton("OK", null)); }
    private void again(String text, Runnable next) { show(new AlertDialog.Builder(this).setMessage(text).setPositiveButton("OK", (d, w) -> next.run())); }
    private void working(String text) { show(new AlertDialog.Builder(this).setMessage(text).setCancelable(false)); }
}
