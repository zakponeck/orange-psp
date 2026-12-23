package org.ppsspp.ppsspp;

// Orange PSP Extras (código propio de zakponeck, GPL-2.0+ como el resto
// del proyecto). El emulador es PPSSPP de Henrik Rydgård y contribuidores,
// bajo GPL-2.0 o posterior; ver LICENSE.TXT y README-ORANGE.md.
// Sin juegos ni BIOS incluidos.
import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.graphics.drawable.ColorDrawable;
import android.view.Window;
import android.view.WindowManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public class OrangeExtrasActivity extends Activity {
    private static final int REQ_TEXTURE_ZIP = 41;
    private static final int REQ_PATCH_IMPORT = 42;
    private static final int REQ_PATCH_GAME = 43;
    private static final int REQ_RESTORE_ZIP = 44;

    private TextView status;
    private ServerSocket senderServer;
    private String senderPin = "";
    private String roomCode = "";
    private File pendingTextureZip;
    private File pendingPatch;
    private String cachedIp = "";
    private long lastTapMs = 0;
    // Un solo hilo para el trabajo pesado (escaneos, ZIP, WebDAV):
    // tocar dos botones ya no lanza dos escaneos compitiendo por
    // CPU/bateria; se hacen en orden. Sender va aparte (acepta
    // conexiones) y se apaga solo a los 10 min sin uso.
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "orange-extras-io");
        t.setDaemon(true);
        return t;
    });

    // Píxeles independientes de densidad: la pantalla se ve igual de
    // grande en cualquier teléfono (antes todo iba en px crudos).
    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
    // No mostrar diálogos ni tocar la UI si ya saliste de Extras
    // (los hilos de biblioteca/respaldo terminan cuando terminan).
    private void ui(Runnable r) {
        runOnUiThread(() -> { if (!isFinishing() && !isDestroyed()) r.run(); });
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setSmoothScrollingEnabled(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        scroll.setScrollbarFadingEnabled(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(18), dp(18), dp(28));
        // Insets reales: nada queda bajo la barra de estado ni bajo la
        // barra de navegación (gestos o 3 botones), en vertical u
        // horizontal. La rotación no recrea la pantalla (manifest).
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            root.setPadding(dp(18) + insets.getSystemWindowInsetLeft(),
                dp(18) + insets.getSystemWindowInsetTop(),
                dp(18) + insets.getSystemWindowInsetRight(),
                dp(28) + insets.getSystemWindowInsetBottom());
            return insets;
        });
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{Color.rgb(24,10,2), Color.rgb(43,18,3), Color.rgb(18,8,3), Color.rgb(64,26,4)});
        root.setBackground(bg);
        scroll.addView(root);

        // Portada premium propia (nada de menús del sistema).
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setPadding(dp(20), dp(18), dp(20), dp(18));
        GradientDrawable heroBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{Color.rgb(154,52,18), Color.rgb(234,88,12), Color.rgb(249,115,22), Color.rgb(251,146,60)});
        heroBg.setCornerRadius(dp(20));
        heroBg.setStroke(3, Color.rgb(254,215,170));
        hero.setBackground(heroBg);
        hero.setElevation(16f);
        TextView title = text("🍊 Orange PSP", 32, Color.WHITE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        hero.addView(title);
        TextView sub = text("Extras · texturas HD · parches · logros · sync · multijugador", 15, Color.rgb(255,237,213));
        hero.addView(sub);
        hero.addView(text("Sin juegos ni BIOS: usa tus copias (ISO/CSO/CHD/PBP).", 13, Color.rgb(255,237,213)));
        hero.addView(text("Orange PSP v" + appVersion() + " · creado por zakponeck (vargvikernes05@gmail.com)", 13, Color.WHITE));
        root.addView(hero);
        // Estado justo bajo la portada: se ve sin bajar hasta el final.
        status = text("", 14, Color.rgb(255, 200, 140));
        status.setPadding(dp(6), dp(10), dp(6), 0);
        root.addView(status);
        io.execute(this::localIp); // IP lista antes de abrir Multijugador

        root.addView(section("JUEGA"));
        root.addView(button("🎮  Biblioteca de juegos", v -> library()));
        root.addView(button("👥  Multijugador WiFi · sala e invitación", v -> multiplayer()));
        root.addView(section("MEJORA TUS JUEGOS"));
        root.addView(button("🖼  Texturas HD · packs por juego", v -> textures()));
        root.addView(button("🌐  Parches de traducción", v -> patches()));
        root.addView(button("🧩  Cheats y estados: dónde están", v -> cheatsInfo()));
        root.addView(button("🎛  Controles", v -> info("Controles",
            "En Orange PSP: Ajustes → Controles. Ahí mueves y redimensionas los botones "
            + "táctiles, remapeas mando Bluetooth/USB (ShanWan, Terios, Xbox, PlayStation) "
            + "y activas turbo. Los estados se guardan en el menú de pausa del juego.")));
        root.addView(section("TU PROGRESO Y RESPALDOS"));
        root.addView(button("🏆  Perfil y logros locales", v -> profile()));
        root.addView(button("💾  Respaldo ZIP · partidas, estados, cheats", v -> backup(true)));
        root.addView(button("🔄  Sincronización · WebDAV y versiones", v -> syncMenu()));
        root.addView(button("📡  Sender: enviar respaldo por WiFi", v -> sender()));
        root.addView(button("ℹ  Créditos y licencia", v -> info("Créditos",
            "Orange PSP creado por zakponeck (vargvikernes05@gmail.com).\n\n"
            + "Usa PPSSPP, emulador PSP libre de Henrik Rydgård y contribuidores, "
            + "licencia GPL-2.0 o posterior. Código fuente completo en "
            + "github.com/zakponeck/orange-psp. No incluye juegos ni BIOS; usa tus copias.")));
        setContentView(scroll);
        scroll.requestApplyInsets();
    }

    private String appVersion() {
        try {
            String v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            if (v != null && !v.isEmpty()) return v;
        } catch (Exception ignored) {}
        return "1.4.4";
    }
    private TextView section(String s) {
        TextView t = text(s, 13, Color.rgb(251, 146, 60));
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLetterSpacing(0.18f);
        t.setPadding(dp(4), dp(18), 0, dp(2));
        return t;
    }
    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        t.setSingleLine(false); // textos completos, nunca cortados con …
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }
    private Button button(String s, View.OnClickListener l) {
        Button btn = new Button(this);
        btn.setText(s); btn.setTextSize(17); btn.setAllCaps(false);
        btn.setTextColor(Color.rgb(255,247,237)); btn.setGravity(Gravity.CENTER_VERTICAL);
        btn.setSingleLine(false); btn.setEllipsize(null);
        btn.setLineSpacing(0f, 1.05f);
        btn.setPadding(dp(18), dp(12), dp(18), dp(12)); btn.setElevation(dp(4));
        GradientDrawable card = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            new int[]{Color.rgb(67,20,7), Color.rgb(124,45,18), Color.rgb(194,65,12)});
        card.setCornerRadius(dp(16)); card.setStroke(2, Color.rgb(253,186,116));
        // Ripple naranja al tocar: respuesta inmediata, diseño propio.
        btn.setBackground(new RippleDrawable(
            ColorStateList.valueOf(Color.argb(90, 255, 180, 100)), card, null));
        btn.setMinHeight(dp(58));
        btn.setOnClickListener(v -> {
            long now = android.os.SystemClock.uptimeMillis();
            if (now - lastTapMs < 400) return; // doble toque: no encolar dos veces
            lastTapMs = now;
            l.onClick(v);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(5), 0, dp(5)); btn.setLayoutParams(lp);
        return btn;
    }
    private void info(String title, String msg) {
        if (isFinishing() || isDestroyed()) return;
        new Dlg().setTitle(title).setMessage(msg)
            .setPositiveButton("OK", null).show();
    }
    // Diálogo propio Orange PSP: fondo oscuro naranja, título y botones
    // de la casa, objetivos táctiles grandes; nada de diálogos del
    // sistema (negros/grises de Android). Misma forma de uso que un
    // builder clásico: título, mensaje, lista, vista y botones.
    private class Dlg {
        private String title, msg, pos, neg, neu;
        private String[] items;
        private View view;
        private DialogInterface.OnClickListener itemsL, posL, negL, neuL;
        Dlg setTitle(String t) { title = t; return this; }
        Dlg setMessage(String m) { msg = m; return this; }
        Dlg setItems(String[] it, DialogInterface.OnClickListener l) { items = it; itemsL = l; return this; }
        Dlg setView(View v) { view = v; return this; }
        Dlg setPositiveButton(String t, DialogInterface.OnClickListener l) { pos = t; posL = l; return this; }
        Dlg setNegativeButton(String t, DialogInterface.OnClickListener l) { neg = t; negL = l; return this; }
        Dlg setNeutralButton(String t, DialogInterface.OnClickListener l) { neu = t; neuL = l; return this; }
        void show() {
            if (isFinishing() || isDestroyed()) return;
            Dialog dlg = new Dialog(OrangeExtrasActivity.this);
            dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
            LinearLayout box = new LinearLayout(OrangeExtrasActivity.this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(20), dp(18), dp(20), dp(14));
            GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(43,18,3), Color.rgb(67,20,7), Color.rgb(24,10,2)});
            bg.setCornerRadius(dp(20));
            bg.setStroke(2, Color.rgb(253,186,116));
            box.setBackground(bg);
            if (title != null) {
                TextView t = text(title, 20, Color.rgb(255,237,213));
                t.setTypeface(Typeface.DEFAULT_BOLD);
                box.addView(t);
            }
            ScrollView sv = new ScrollView(OrangeExtrasActivity.this);
            sv.setVerticalScrollBarEnabled(false);
            sv.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
            LinearLayout inner = new LinearLayout(OrangeExtrasActivity.this);
            inner.setOrientation(LinearLayout.VERTICAL);
            if (msg != null) inner.addView(text(msg, 15, Color.rgb(255,247,237)));
            if (view != null) inner.addView(view);
            if (items != null) {
                for (int i = 0; i < items.length; i++) {
                    final int idx = i;
                    Button b = button(items[i], v -> {
                        dlg.dismiss();
                        if (itemsL != null) itemsL.onClick(dlg, idx);
                    });
                    b.setTextSize(15);
                    inner.addView(b);
                }
            }
            sv.addView(inner);
            int maxH = (int) (getResources().getDisplayMetrics().heightPixels * 0.62f);
            box.addView(sv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            sv.post(() -> { if (sv.getHeight() > maxH) {
                sv.getLayoutParams().height = maxH; sv.requestLayout(); } });
            // Acciones a todo lo ancho, una por fila: fáciles de tocar y
            // sin textos cortados aunque la etiqueta sea larga.
            addAction(box, dlg, pos, posL, true);
            addAction(box, dlg, neu, neuL, false);
            addAction(box, dlg, neg, negL, false);
            dlg.setContentView(box);
            Window w = dlg.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.92f),
                    WindowManager.LayoutParams.WRAP_CONTENT);
                w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
            dlg.show();
            if (view != null) view.requestFocus();
        }
        private void addAction(LinearLayout box, Dialog dlg, String label,
                DialogInterface.OnClickListener l, boolean primary) {
            if (label == null) return;
            Button b = button(label, v -> { dlg.dismiss(); if (l != null) l.onClick(dlg, 0); });
            b.setTextSize(16);
            b.setGravity(Gravity.CENTER);
            if (!primary) b.setTextColor(Color.rgb(254,215,170));
            box.addView(b);
        }
    }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
    private File appFilesDir() {
        File d = getExternalFilesDir(null);
        return d != null ? d : getFilesDir();
    }
    private SharedPreferences prefs() { return getSharedPreferences("orange_extras", MODE_PRIVATE); }
    private int counter(String k) { return prefs().getInt(k, 0); }
    private void incCounter(String k) { prefs().edit().putInt(k, counter(k) + 1).apply(); }
    private void copyText(String label, String s) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText(label, s));
        toast("Copiado");
    }
    private EditText input(String hint, String value, boolean password) {
        EditText e = new EditText(this);
        e.setHint(hint); e.setText(value); e.setSingleLine(true);
        e.setTextColor(Color.rgb(255,247,237));
        e.setHintTextColor(Color.rgb(217,164,110));
        e.setTextSize(16);
        e.setMinHeight(dp(52));
        e.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable field = new GradientDrawable();
        field.setColor(Color.rgb(24,10,2));
        field.setCornerRadius(dp(12));
        field.setStroke(2, Color.rgb(194,65,12));
        e.setBackground(field);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(5), 0, dp(5));
        e.setLayoutParams(lp);
        if (password) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return e;
    }
    private String displayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (i >= 0) return c.getString(i);
            }
        } catch (Exception ignored) {}
        return "archivo-" + System.currentTimeMillis();
    }
    private void copyStream(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[65536]; int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }
    private File copyUriTo(Uri uri, File dest) throws IOException {
        dest.getParentFile().mkdirs();
        try (InputStream in = getContentResolver().openInputStream(uri);
             FileOutputStream out = new FileOutputStream(dest)) {
            if (in == null) throw new IOException("No se pudo abrir el archivo elegido.");
            copyStream(in, out);
        }
        return dest;
    }
    private String human(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1048576) return (bytes / 1024) + " KB";
        if (bytes < 1073741824L) return String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
        return String.format(Locale.US, "%.2f GB", bytes / 1073741824.0);
    }
    private long[] dirStats(File dir) { // [archivos, bytes], iterativo
        long[] r = {0, 0};
        if (dir == null) return r;
        ArrayDeque<File> stack = new ArrayDeque<>();
        stack.push(dir);
        while (!stack.isEmpty()) {
            File[] files = stack.pop().listFiles();
            if (files == null) continue;
            for (File f : files) {
                if (f.isDirectory()) stack.push(f);
                else { r[0]++; r[1] += f.length(); }
            }
        }
        return r;
    }
    private void pickFile(int req, String... types) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(types.length == 1 ? types[0] : "*/*");
        if (types.length > 1) i.putExtra(Intent.EXTRA_MIME_TYPES, types);
        try { startActivityForResult(i, req); }
        catch (Exception e) { toast("No hay selector de archivos: " + e.getMessage()); }
    }

    @Override protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (req == REQ_TEXTURE_ZIP) importTextureZip(uri);
        else if (req == REQ_PATCH_IMPORT) importPatch(uri);
        else if (req == REQ_PATCH_GAME) applyPendingPatch(uri);
        else if (req == REQ_RESTORE_ZIP) restoreFromUri(uri);
    }

    // ---- Biblioteca: busca ISO/CSO/CHD/PBP en carpetas típicas ----
    private void library() {
        status.setText("Buscando juegos…");
        io.execute(() -> {
            List<File> games = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            File ext = Environment.getExternalStorageDirectory();
            // Sin escanear "PSP" entero: ya cubren PSP/ISO y PSP/GAME,
            // así cada juego se revisa una sola vez (más rápido).
            String[] dirs = {"PSP/ISO", "PSP/GAME", "ISO", "Download", "Downloads", "Games"};
            for (String d : dirs) scan(new File(ext, d), games, seen, 2);
            Collections.sort(games, (a, b2) -> a.getName().compareToIgnoreCase(b2.getName()));
            prefs().edit().putInt("last_library_count", games.size()).apply();
            ui(() -> {
                if (games.isEmpty()) {
                    status.setText("");
                    info("Biblioteca", "No encontré juegos en PSP/ISO, ISO, Download o Games.\n\n"
                        + "Abre Orange PSP y elige tu carpeta de juegos: quedan con carátula "
                        + "en su biblioteca. Formatos: ISO, CSO, CHD, PBP.");
                    return;
                }
                String[] names = new String[games.size()];
                for (int i = 0; i < games.size(); i++)
                    names[i] = games.get(i).getName() + "  (" + human(games.get(i).length()) + ")";
                status.setText(games.size() + " juego(s) encontrados");
                new Dlg().setTitle("🎮 Biblioteca Orange PSP")
                    .setItems(names, (d, which) -> launch(games.get(which))).show();
            });
        });
    }
    private void scan(File dir, List<File> out, Set<String> seen, int depth) {
        if (dir == null || depth < 0) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) scan(f, out, seen, depth - 1);
            else {
                String n = f.getName().toLowerCase(Locale.US);
                if (n.endsWith(".iso") || n.endsWith(".cso") || n.endsWith(".chd") || n.endsWith(".pbp")) {
                    // Dedupe por ruta canónica en O(1), no contains() O(n).
                    try { if (seen.add(f.getCanonicalPath())) out.add(f); }
                    catch (IOException e) { if (seen.add(f.getAbsolutePath())) out.add(f); }
                }
            }
        }
    }
    private void launch(File game) {
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setClassName(this, "org.ppsspp.ppsspp.PpssppActivity");
        i.setData(Uri.fromFile(game));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(i); }
        catch (Exception e) { toast("No se pudo abrir: " + e.getMessage()); }
    }

    // ---- Multijugador: sala con código, invitación completa y unirse por IP ----
    private String newRoomCode() {
        String chars = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
        StringBuilder sb = new StringBuilder("OPSP-");
        Random r = new Random();
        for (int i = 0; i < 6; i++) sb.append(chars.charAt(r.nextInt(chars.length())));
        return sb.toString();
    }
    private String inviteText() {
        return "🍊 Sala Orange PSP: " + roomCode + "\n"
            + "IP del anfitrión: " + localIp() + "\n"
            + "Mismo WiFi: abre el mismo juego, Ajustes → Red → activa WLAN y "
            + "multijugador adhoc; el invitado escribe esa IP en «IP del servidor adhoc» "
            + "y dentro del juego eligen multijugador adhoc.";
    }
    private void multiplayer() {
        if (roomCode.isEmpty()) roomCode = newRoomCode();
        String[] opts = {
            "📋 Copiar invitación completa (código + IP + pasos)",
            "📤 Compartir invitación",
            "🔁 Generar otro código de sala",
            "🚪 Unirme: escribir IP del anfitrión",
            "🌍 Jugar por internet (VPN / puertos)",
            "ℹ Cómo funciona y límites"
        };
        new Dlg()
            .setTitle("👥 Sala " + roomCode + " · tu IP " + localIp())
            .setItems(opts, (d, w) -> {
                if (w == 0) { copyText("Orange PSP", inviteText()); incCounter("rooms_shared"); }
                else if (w == 1) {
                    incCounter("rooms_shared");
                    Intent i = new Intent(Intent.ACTION_SEND);
                    i.setType("text/plain");
                    i.putExtra(Intent.EXTRA_TEXT, inviteText());
                    startActivity(Intent.createChooser(i, "Invitar a sala Orange PSP"));
                } else if (w == 2) { roomCode = newRoomCode(); multiplayer(); }
                else if (w == 3) joinByIp();
                else if (w == 4) info("Internet", "La forma fácil y gratis: instala una VPN tipo "
                    + "Tailscale en ambos teléfonos, entra con la misma cuenta/red y usa la IP VPN "
                    + "del anfitrión (100.x.x.x) como «IP del servidor adhoc».\n\nSin VPN toca reenviar "
                    + "puertos en el router del anfitrión y puede fallar si su internet tiene CGNAT. "
                    + "El código de sala sirve para identificar su partida al compartirla; no hay "
                    + "salas con código propias, la conexión real es por IP adhoc.");
                else info("Multijugador", "Es el adhoc de Orange PSP: ambos con el mismo juego y "
                    + "versión, Ajustes → Red → «Habilitar red / WLAN» y «Multijugador adhoc» activos. "
                    + "El anfitrión deja el servidor adhoc en automático; el invitado pone la IP del "
                    + "anfitrión. No todos los juegos soportan adhoc igual y algunos exigen misma región.");
            }).show();
    }
    private void joinByIp() {
        EditText e = input("IP del anfitrión, ej. 192.168.1.25", "", false);
        e.setInputType(InputType.TYPE_CLASS_PHONE);
        new Dlg().setTitle("🚪 Unirme a una sala")
            .setMessage("Escribe la IP que te compartió el anfitrión (la de su WiFi o su VPN).")
            .setView(e)
            .setPositiveButton("Copiar y ver pasos", (d, w) -> {
                String ip = e.getText().toString().trim();
                if (!ip.matches("\\d{1,3}(\\.\\d{1,3}){3}")) { toast("Esa IP no se ve válida"); return; }
                copyText("Orange PSP IP", ip);
                info("Sigue así", "1) Abre el mismo juego en Orange PSP.\n"
                    + "2) Ajustes → Red: activa WLAN y multijugador adhoc.\n"
                    + "3) En «IP del servidor adhoc» pega " + ip + " (ya quedó copiada).\n"
                    + "4) Dentro del juego entra a multijugador adhoc y busca la partida.");
            }).setNegativeButton("Cancelar", null).show();
    }
    private String localIp() {
        if (!cachedIp.isEmpty()) return cachedIp;
        try {
            Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
            while (ifs.hasMoreElements()) {
                Enumeration<InetAddress> addrs = ifs.nextElement().getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (!a.isLoopbackAddress() && a instanceof Inet4Address) {
                        cachedIp = a.getHostAddress();
                        return cachedIp;
                    }
                }
            }
        } catch (Exception ignored) {}
        return "sin WiFi";
    }

    // ---- Rutas de datos PPSSPP (memstick por defecto) ----
    private List<File> dataRoots() {
        List<File> roots = new ArrayList<>();
        File extFiles = getExternalFilesDir(null);
        if (extFiles != null) roots.add(new File(extFiles, "PSP"));
        roots.add(new File(Environment.getExternalStorageDirectory(), "PSP"));
        return roots;
    }
    private File pspRoot() {
        for (File r : dataRoots()) if (r.isDirectory()) return r;
        File r = dataRoots().get(0);
        r.mkdirs();
        return r;
    }

    // ---- Texturas HD: listar packs, importar ZIP, activar por juego ----
    // PPSSPP lee PSP/TEXTURES/<ID-del-juego>/textures.ini y el ajuste por
    // juego vive en PSP/SYSTEM/<ID>_ppsspp.ini ([Graphics] ReplaceTextures).
    private Map<String, File> texturePacks() {
        Map<String, File> packs = new LinkedHashMap<>();
        for (File root : dataRoots()) {
            File[] subs = new File(root, "TEXTURES").listFiles();
            if (subs == null) continue;
            for (File s : subs) if (s.isDirectory() && !packs.containsKey(s.getName())) packs.put(s.getName(), s);
        }
        return packs;
    }
    private Boolean textureEnabled(String gameId) { // null = por defecto (activado en PPSSPP)
        for (File root : dataRoots()) {
            File ini = new File(root, "SYSTEM/" + gameId + "_ppsspp.ini");
            if (!ini.isFile()) continue;
            try (BufferedReader br = new BufferedReader(new InputStreamReader(
                    new FileInputStream(ini), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    String t = line.trim();
                    if (t.toLowerCase(Locale.US).startsWith("replacetextures")) {
                        String v = t.substring(t.indexOf('=') + 1).trim().toLowerCase(Locale.US);
                        return v.equals("true") || v.equals("1");
                    }
                }
            } catch (Exception ignored) {}
            return null;
        }
        return null;
    }
    private void setTextureEnabled(String gameId, boolean on) throws IOException {
        File ini = new File(pspRoot(), "SYSTEM/" + gameId + "_ppsspp.ini");
        ini.getParentFile().mkdirs();
        List<String> lines = new ArrayList<>();
        if (ini.isFile()) {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(
                    new FileInputStream(ini), StandardCharsets.UTF_8))) {
                String line; while ((line = br.readLine()) != null) lines.add(line);
            }
        }
        boolean inGraphics = false, done = false;
        for (int i = 0; i < lines.size(); i++) {
            String t = lines.get(i).trim();
            if (t.startsWith("[")) {
                if (inGraphics && !done) { lines.add(i, "ReplaceTextures = " + (on ? "True" : "False")); done = true; i++; }
                inGraphics = t.equalsIgnoreCase("[Graphics]");
            } else if (inGraphics && t.toLowerCase(Locale.US).startsWith("replacetextures")) {
                lines.set(i, "ReplaceTextures = " + (on ? "True" : "False")); done = true;
            }
        }
        if (!done) {
            if (!inGraphics) lines.add("[Graphics]");
            lines.add("ReplaceTextures = " + (on ? "True" : "False"));
        }
        try (FileOutputStream out = new FileOutputStream(ini)) {
            StringBuilder joined = new StringBuilder();
            for (String l : lines) joined.append(l).append("\n");
            out.write(joined.toString().getBytes(StandardCharsets.UTF_8));
        }
    }
    private void textures() {
        status.setText("Revisando packs de texturas…");
        io.execute(() -> {
            Map<String, File> packs = texturePacks();
            List<String> ids = new ArrayList<>(packs.keySet());
            Collections.sort(ids);
            List<String> labels = new ArrayList<>();
            for (String id : ids) {
                long[] s = dirStats(packs.get(id));
                boolean hasIni = new File(packs.get(id), "textures.ini").isFile();
                Boolean en = textureEnabled(id);
                labels.add(id + " · " + s[0] + " archivos · " + human(s[1])
                    + (hasIni ? "" : " · ⚠ sin textures.ini")
                    + " · " + (en == null ? "activado (defecto)" : en ? "✅ activado" : "⛔ desactivado"));
            }
            ui(() -> {
                status.setText(ids.size() + " pack(s) de texturas HD");
                Dlg b = new Dlg()
                    .setTitle("🖼 Texturas HD por juego")
                    .setPositiveButton("📥 Importar pack ZIP", (d, w) -> pickFile(REQ_TEXTURE_ZIP, "application/zip"))
                    .setNeutralButton("Guía", (d, w) -> info("Texturas HD",
                        "Un pack válido trae textures.ini y las imágenes HD. Al importarlo queda en "
                        + "PSP/TEXTURES/<ID-del-juego>/ y puedes activarlo o desactivarlo solo para ese "
                        + "juego (se escribe su config por juego).\n\nEl ID es el del disco, ej. "
                        + "ULUS12345 o UCES12345; el pack debe ser para ese ID y región. Si el ZIP trae "
                        + "textures.ini suelto te pediré el ID. Reinicia el juego para que aplique. "
                        + "Packs enormes pueden bajar el rendimiento en teléfonos modestos."))
                    .setNegativeButton("Cerrar", null);
                if (ids.isEmpty())
                    b.setMessage("Aún no hay packs. Importa un ZIP de texturas HD de tu juego "
                        + "(con textures.ini) y aquí lo activas por juego.");
                else b.setItems(labels.toArray(new String[0]), (d, w) -> texturePackMenu(ids.get(w)));
                b.show();
            });
        });
    }
    private void texturePackMenu(String gameId) {
        Boolean en = textureEnabled(gameId);
        boolean on = en == null || en;
        String[] opts = {
            on ? "⛔ Desactivar texturas para " + gameId : "✅ Activar texturas para " + gameId,
            "ℹ Dónde quedó instalado"
        };
        new Dlg().setTitle("🖼 " + gameId)
            .setItems(opts, (d, w) -> {
                if (w == 0) {
                    try {
                        setTextureEnabled(gameId, !on);
                        toast((!on ? "Activadas" : "Desactivadas") + " para " + gameId + ". Reinicia el juego.");
                        textures();
                    } catch (Exception e) { info("Texturas", "No se pudo guardar: " + e.getMessage()); }
                } else info("Ubicación", "Pack: PSP/TEXTURES/" + gameId + "/\n"
                    + "Ajuste por juego: PSP/SYSTEM/" + gameId + "_ppsspp.ini\n\n"
                    + "Si moviste la carpeta de datos (memstick) en Ajustes, Extras usa la "
                    + "ruta por defecto; deja ahí tus packs o vuelve a la ruta por defecto.");
            }).show();
    }
    private void importTextureZip(Uri uri) {
        status.setText("Importando pack de texturas…");
        io.execute(() -> {
            try {
                File tmp = copyUriTo(uri, new File(getCacheDir(), "pack-texturas.zip"));
                List<String> names = new ArrayList<>();
                try (ZipFile zf = new ZipFile(tmp)) {
                    Enumeration<? extends ZipEntry> en = zf.entries();
                    while (en.hasMoreElements()) names.add(en.nextElement().getName().replace('\\', '/'));
                }
                boolean rootIni = names.contains("textures.ini");
                String top = null; boolean singleTop = true;
                for (String n : names) {
                    String t = n.contains("/") ? n.substring(0, n.indexOf('/')) : "";
                    if (top == null) top = t;
                    else if (!top.equals(t)) { singleTop = false; break; }
                }
                if (rootIni) {
                    pendingTextureZip = tmp;
                    ui(() -> {
                        status.setText("");
                        EditText e = input("ID del juego, ej. ULUS12345", "", false);
                        new Dlg().setTitle("🖼 ¿Para qué juego es?")
                            .setMessage("El ZIP trae textures.ini suelto. Escribe el ID del disco "
                                + "(ULUS/UCES/NPJH… + 5 dígitos) para instalarlo en su carpeta.")
                            .setView(e)
                            .setPositiveButton("Instalar", (d, w) -> {
                                String id = e.getText().toString().trim().toUpperCase(Locale.US);
                                if (!id.matches("[A-Z]{4}[0-9]{5}")) { toast("ID no válido"); return; }
                                extractTextureZip(pendingTextureZip, id);
                            }).setNegativeButton("Cancelar", null).show();
                    });
                } else if (singleTop && top != null && !top.isEmpty()
                        && names.contains(top + "/textures.ini")) {
                    extractTextureZip(tmp, null); // ya trae carpeta <ID>/textures.ini
                } else {
                    ui(() -> { status.setText(""); info("Texturas",
                        "Ese ZIP no parece un pack HD: no encontré textures.ini ni en la raíz ni "
                        + "dentro de una carpeta <ID-del-juego>. No instalé nada."); });
                }
            } catch (Exception e) {
                ui(() -> { status.setText(""); info("Texturas", "No se pudo importar: " + e.getMessage()); });
            }
        });
    }
    private void extractTextureZip(File zip, String gameIdOrNull) {
        status.setText("Instalando texturas…");
        io.execute(() -> {
            try {
                File destRoot = new File(pspRoot(), "TEXTURES");
                if (gameIdOrNull != null) destRoot = new File(destRoot, gameIdOrNull);
                int count = unzipSafe(zip, destRoot);
                incCounter("texture_packs_imported");
                ui(() -> {
                    status.setText("Pack instalado: " + count + " archivos");
                    toast("Texturas instaladas. Actívalas por juego si hace falta y reinicia el juego.");
                    textures();
                });
            } catch (Exception e) {
                ui(() -> { status.setText(""); info("Texturas", "Falló la instalación: " + e.getMessage()); });
            }
        });
    }
    private int unzipSafe(File zip, File destRoot) throws IOException {
        destRoot.mkdirs();
        String base = destRoot.getCanonicalPath();
        int count = 0;
        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zip))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String name = entry.getName().replace('\\', '/');
                File dest = new File(destRoot, name);
                if (!dest.getCanonicalPath().startsWith(base + File.separator)
                        && !dest.getCanonicalPath().equals(base))
                    throw new IOException("ZIP con ruta insegura: " + name);
                if (entry.isDirectory()) { dest.mkdirs(); continue; }
                dest.getParentFile().mkdirs();
                try (FileOutputStream out = new FileOutputStream(dest)) { copyStream(zis, out); }
                count++;
            }
        }
        if (count == 0) throw new IOException("El ZIP estaba vacío.");
        return count;
    }

    // ---- Parches de traducción: gestionar + aplicar IPS a una copia ----
    private File patchesDir() {
        File d = new File(appFilesDir(), "OrangePatches");
        d.mkdirs();
        return d;
    }
    private void patches() {
        io.execute(() -> ui(() -> patchesNow()));
    }
    private void patchesNow() {
        File[] files = patchesDir().listFiles();
        List<File> list = new ArrayList<>();
        if (files != null) for (File f : files) if (f.isFile()) list.add(f);
        Collections.sort(list, (a, b2) -> a.getName().compareToIgnoreCase(b2.getName()));
        List<String> labels = new ArrayList<>();
        for (File f : list) {
            String n = f.getName().toLowerCase(Locale.US);
            String kind = n.endsWith(".ips") ? "IPS · se puede aplicar aquí"
                : n.endsWith(".xdelta") || n.endsWith(".vcdiff") ? "xdelta · ver guía"
                : n.endsWith(".ppf") ? "PPF · ver guía"
                : n.endsWith(".bps") || n.endsWith(".ups") ? "BPS/UPS · ver guía" : "parche";
            labels.add(f.getName() + "  (" + human(f.length()) + ") · " + kind);
        }
        Dlg b = new Dlg()
            .setTitle("🌐 Parches de traducción")
            .setPositiveButton("📥 Importar parche", (d, w) -> pickFile(REQ_PATCH_IMPORT, "*/*"))
            .setNeutralButton("Guía", (d, w) -> info("Parches de traducción",
                "Aquí aplico parches IPS directamente sobre una COPIA de tu juego (el original no se "
                + "toca) y el resultado queda listo para jugar.\n\n"
                + "xdelta / PPF / BPS / UPS: Orange PSP no los aplica en vivo y tampoco los aplica "
                + "todavía; se aplican una vez a la ISO con la herramienta que indique el parche "
                + "(en PC o web) y luego juegas la ISO ya parcheada. Aquí puedes guardarlos y "
                + "organizarlos junto a tus IPS.\n\n"
                + "Ojo: el parche debe ser para tu misma región/versión del juego; si no, puede no "
                + "arrancar. Hazlo siempre sobre copia y conserva tu ISO original."))
            .setNegativeButton("Cerrar", null);
        if (list.isEmpty())
            b.setMessage("Aún no hay parches guardados. Importa un .ips (se aplica aquí) o un "
                + ".xdelta/.ppf de traducción para tenerlo a mano con su guía.");
        else b.setItems(labels.toArray(new String[0]), (d, w) -> patchMenu(list.get(w)));
        b.show();
    }
    private void patchMenu(File patch) {
        boolean ips = patch.getName().toLowerCase(Locale.US).endsWith(".ips");
        String[] opts = ips
            ? new String[]{"🛠 Aplicar IPS a una copia de mi juego", "🗑 Borrar este parche"}
            : new String[]{"ℹ Cómo se aplica este formato", "🗑 Borrar este parche"};
        new Dlg().setTitle("🌐 " + patch.getName())
            .setItems(opts, (d, w) -> {
                if (w == 1) {
                    new Dlg().setTitle("Borrar parche")
                        .setMessage("¿Borrar " + patch.getName() + " de Orange PSP? Tu juego no se toca.")
                        .setPositiveButton("Borrar", (d2, w2) -> { patch.delete(); patches(); })
                        .setNegativeButton("Cancelar", null).show();
                } else if (ips) {
                    pendingPatch = patch;
                    info("Aplicar IPS", "Elige tu juego (ISO/PBP). Trabajo sobre una copia: el "
                        + "original queda intacto. Necesitas espacio libre del tamaño del juego.");
                    pickFile(REQ_PATCH_GAME, "*/*");
                } else info("Formato", "Este parche no se aplica dentro de Orange PSP todavía. "
                    + "Aplícalo una vez a una copia de tu ISO con la herramienta que indique su "
                    + "autor (xdelta3, PPF-O-Matic, etc.) y luego abre la ISO parcheada en la "
                    + "biblioteca. Queda guardado aquí para que no se te pierda.");
            }).show();
    }
    private void importPatch(Uri uri) {
        status.setText("Importando parche…");
        io.execute(() -> {
            try {
                String name = displayName(uri).replaceAll("[^A-Za-z0-9._-]", "_");
                File dest = copyUriTo(uri, new File(patchesDir(), name));
                ui(() -> { status.setText("Parche guardado: " + dest.getName()); patches(); });
            } catch (Exception e) {
                ui(() -> { status.setText(""); info("Parches", "No se pudo importar: " + e.getMessage()); });
            }
        });
    }
    private void applyPendingPatch(Uri gameUri) {
        if (pendingPatch == null) { toast("Primero elige un parche IPS"); return; }
        File patch = pendingPatch;
        status.setText("Copiando tu juego y aplicando el parche… (puede tardar)");
        io.execute(() -> {
            try {
                String name = displayName(gameUri);
                int dot = name.lastIndexOf('.');
                String base = dot > 0 ? name.substring(0, dot) : name;
                String ext = dot > 0 ? name.substring(dot) : ".iso";
                File outDir = new File(appFilesDir(), "Patched");
                File out = copyUriTo(gameUri, new File(outDir, base + "_parcheado" + ext));
                applyIps(patch, out);
                incCounter("patches_applied");
                ui(() -> {
                    status.setText("Listo: " + out.getName() + " (" + human(out.length()) + ")");
                    new Dlg().setTitle("✅ Parche aplicado")
                        .setMessage("Copia parcheada: " + out.getAbsolutePath()
                            + "\n\nTu juego original no se tocó. Si no arranca, el parche era para "
                            + "otra región/versión.")
                        .setPositiveButton("🎮 Jugar ahora", (d, w) -> launch(out))
                        .setNegativeButton("Cerrar", null).show();
                });
            } catch (Exception e) {
                ui(() -> { status.setText(""); info("Parches", "No se pudo aplicar: " + e.getMessage()); });
            }
        });
    }
    // IPS: cabecera PATCH, registros offset(3)+tamaño(2) [0=RLE: cuenta(2)+byte], fin EOF.
    private void applyIps(File patch, File target) throws IOException {
        byte[] p = new byte[(int) patch.length()];
        try (FileInputStream in = new FileInputStream(patch)) {
            int off = 0, n;
            while (off < p.length && (n = in.read(p, off, p.length - off)) > 0) off += n;
        }
        if (p.length < 8 || !(p[0] == 'P' && p[1] == 'A' && p[2] == 'T' && p[3] == 'C' && p[4] == 'H'))
            throw new IOException("No es un parche IPS válido (falta cabecera PATCH).");
        try (RandomAccessFile raf = new RandomAccessFile(target, "rw")) {
            int i = 5;
            while (true) {
                if (i + 3 > p.length) throw new IOException("IPS truncado.");
                if (p[i] == 'E' && p[i + 1] == 'O' && p[i + 2] == 'F') { i += 3; break; }
                long offset = ((p[i] & 0xFFL) << 16) | ((p[i + 1] & 0xFFL) << 8) | (p[i + 2] & 0xFFL);
                i += 3;
                if (i + 2 > p.length) throw new IOException("IPS truncado.");
                int size = ((p[i] & 0xFF) << 8) | (p[i + 1] & 0xFF);
                i += 2;
                raf.seek(offset);
                if (size == 0) {
                    if (i + 3 > p.length) throw new IOException("IPS truncado (RLE).");
                    int count = ((p[i] & 0xFF) << 8) | (p[i + 1] & 0xFF);
                    byte val = p[i + 2];
                    i += 3;
                    byte[] fill = new byte[count];
                    java.util.Arrays.fill(fill, val);
                    raf.write(fill);
                } else {
                    if (i + size > p.length) throw new IOException("IPS truncado (datos).");
                    raf.write(p, i, size);
                    i += size;
                }
            }
            if (i + 3 <= p.length) { // tamaño final opcional
                long trunc = ((p[i] & 0xFFL) << 16) | ((p[i + 1] & 0xFFL) << 8) | (p[i + 2] & 0xFFL);
                if (trunc > 0) raf.setLength(trunc);
            }
        }
    }

    // ---- Perfil y logros locales (derivados de tus datos reales) ----
    private int countIn(String sub, boolean dirsOnly) {
        int n = 0;
        for (File root : dataRoots()) {
            File[] f = new File(root, sub).listFiles();
            if (f == null) continue;
            for (File x : f) if (!dirsOnly || x.isDirectory()) n++;
        }
        return n;
    }
    private void profile() {
        status.setText("Armando tu perfil…");
        io.execute(() -> {
            int saves = countIn("SAVEDATA", true);
            int states = countIn("PPSSPP_STATE", false);
            int cheats = countIn("Cheats", false);
            int packs = texturePacks().size();
            File[] pf = patchesDir().listFiles();
            int patchCount = pf == null ? 0 : pf.length;
            int games = counter("last_library_count");
            int backups = counter("backups_made");
            int rooms = counter("rooms_shared");
            int applied = counter("patches_applied");
            String[][] ach = {
                {"🎮 Coleccionista", "5+ juegos en tu biblioteca", games >= 5 ? "1" : "0"},
                {"💾 Primer respaldo", "Crea tu primer respaldo ZIP", backups >= 1 ? "1" : "0"},
                {"🛡 Previsor", "5 respaldos creados", backups >= 5 ? "1" : "0"},
                {"🖼 Texturizador", "1 pack HD instalado", packs >= 1 ? "1" : "0"},
                {"🌐 Traductor", "1 parche IPS aplicado", applied >= 1 ? "1" : "0"},
                {"👥 Anfitrión", "Comparte una sala multijugador", rooms >= 1 ? "1" : "0"},
                {"⏱ Viajero del tiempo", "10 estados guardados", states >= 10 ? "1" : "0"},
                {"🧩 Tramposo con estilo", "1 archivo de cheats", cheats >= 1 ? "1" : "0"},
                {"📚 Archivo vivo", "10 partidas guardadas (SAVEDATA)", saves >= 10 ? "1" : "0"},
            };
            int unlocked = 0;
            StringBuilder sb = new StringBuilder();
            for (String[] a : ach) {
                boolean ok = a[2].equals("1");
                if (ok) unlocked++;
                sb.append(ok ? "🏆 " : "🔒 ").append(a[0]).append(" — ").append(a[1]).append("\n");
            }
            int xp = unlocked * 100 + saves * 5 + states * 2 + backups * 10 + packs * 20 + applied * 30;
            int level = 1 + xp / 300;
            String name = prefs().getString("profile_name", "Jugador Orange");
            String msg = "🍊 " + name + " · Nivel " + level + " · " + xp + " XP\n"
                + "Logros: " + unlocked + "/" + ach.length + "\n\n"
                + "Juegos en biblioteca: " + games + " · Partidas: " + saves
                + " · Estados: " + states + " · Cheats: " + cheats + "\n"
                + "Packs HD: " + packs + " · Parches guardados: " + patchCount
                + " · Aplicados: " + applied + "\n"
                + "Respaldos: " + backups + " · Salas compartidas: " + rooms + "\n\n"
                + sb
                + "\nLogros locales de Orange PSP (salen de tus archivos y acciones aquí). "
                + "Los de RetroAchievements son aparte: están en Ajustes.";
            ui(() -> {
                status.setText("");
                new Dlg().setTitle("🏆 Perfil Orange PSP")
                    .setMessage(msg)
                    .setPositiveButton("✏ Cambiar mi nombre", (d, w) -> {
                        EditText e = input("Tu nombre de jugador", name, false);
                        new Dlg().setTitle("Nombre de perfil")
                            .setView(e)
                            .setPositiveButton("Guardar", (d2, w2) -> {
                                String n = e.getText().toString().trim();
                                if (!n.isEmpty()) prefs().edit().putString("profile_name", n).apply();
                                profile();
                            }).setNegativeButton("Cancelar", null).show();
                    })
                    .setNegativeButton("Cerrar", null).show();
            });
        });
    }

    // ---- Respaldo / sync: ZIP, versiones locales y WebDAV ----
    private File makeBackup() throws IOException {
        File zip = new File(getCacheDir(), "orange-psp-respaldo.zip");
        int count = 0;
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zip))) {
            String[] subs = {"SAVEDATA", "PPSSPP_STATE", "Cheats", "TEXTURES"};
            for (File root : dataRoots())
                for (String s : subs) count += zipDir(zos, new File(root, s), s);
        }
        if (count == 0) throw new IOException("Aún no hay partidas/estados/cheats que respaldar. Juega primero.");
        return zip;
    }
    private int zipDir(ZipOutputStream zos, File dir, String prefix) throws IOException {
        File[] files = dir.listFiles();
        if (files == null) return 0;
        int count = 0;
        byte[] buf = new byte[65536];
        for (File f : files) {
            if (f.isDirectory()) { count += zipDir(zos, f, prefix + "/" + f.getName()); continue; }
            try {
                zos.putNextEntry(new ZipEntry(prefix + "/" + f.getName()));
            } catch (java.util.zip.ZipException dup) { continue; } // misma ruta en dos raíces
            try (FileInputStream in = new FileInputStream(f)) {
                int n; while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
            }
            zos.closeEntry(); count++;
        }
        return count;
    }
    private File versionsDir() {
        File d = new File(appFilesDir(), "OrangeBackups");
        d.mkdirs();
        return d;
    }
    private File saveVersionedCopy(File zip) throws IOException {
        String ts = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        File dest = new File(versionsDir(), "orange-psp-" + ts + ".zip");
        try (FileInputStream in = new FileInputStream(zip);
             FileOutputStream out = new FileOutputStream(dest)) { copyStream(in, out); }
        return dest;
    }
    private void backup(boolean share) {
        status.setText("Creando respaldo…");
        io.execute(() -> {
            try {
                File zip = makeBackup();
                File version = saveVersionedCopy(zip);
                incCounter("backups_made");
                ui(() -> {
                    status.setText("Respaldo listo: " + human(zip.length())
                        + " · copia versionada " + version.getName());
                    if (share) shareFile(zip, "Enviar respaldo Orange PSP");
                });
            } catch (Exception e) {
                ui(() -> { status.setText(""); info("Respaldo", e.getMessage()); });
            }
        });
    }
    private void shareFile(File f, String title) {
        Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", f);
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("application/zip");
        i.putExtra(Intent.EXTRA_STREAM, uri);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(i, title));
    }
    private void syncMenu() {
        String[] opts = {
            "☁ WebDAV: subir / bajar respaldo",
            "🗂 Versiones guardadas en el teléfono",
            "📥 Restaurar desde un ZIP que elija",
            "ℹ Cómo funciona la sincronización"
        };
        new Dlg().setTitle("🔄 Sincronización Orange PSP")
            .setItems(opts, (d, w) -> {
                if (w == 0) webdavDialog();
                else if (w == 1) versionsList();
                else if (w == 2) pickFile(REQ_RESTORE_ZIP, "application/zip");
                else info("Sync", "Cada respaldo deja una copia con fecha en OrangeBackups "
                    + "(versiones). Con WebDAV subes ese ZIP a tu nube compatible (Nextcloud, "
                    + "ownCloud, Koofr, etc.) y lo bajas en otro teléfono para restaurar partidas, "
                    + "estados, cheats y texturas.\n\nNo es sync automática en segundo plano: subes "
                    + "y bajas cuando tú tocas el botón, para no gastar datos ni batería. Tu clave "
                    + "WebDAV no se guarda; solo la dirección y el usuario.");
            }).show();
    }
    private void versionsList() {
        io.execute(() -> ui(() -> versionsListNow()));
    }
    private void versionsListNow() {
        File[] files = versionsDir().listFiles((dir, n) -> n.endsWith(".zip"));
        List<File> list = new ArrayList<>();
        if (files != null) Collections.addAll(list, files);
        Collections.sort(list, (a, b2) -> Long.compare(b2.lastModified(), a.lastModified()));
        if (list.isEmpty()) {
            info("Versiones", "Aún no hay versiones. Crea un respaldo y quedará una copia con fecha aquí.");
            return;
        }
        String[] labels = new String[list.size()];
        SimpleDateFormat fmt = new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US);
        for (int i = 0; i < list.size(); i++)
            labels[i] = fmt.format(new Date(list.get(i).lastModified())) + " · " + human(list.get(i).length())
                + (i == 0 ? " · más reciente" : "");
        new Dlg().setTitle("🗂 Versiones de respaldo")
            .setItems(labels, (d, w) -> {
                File f = list.get(w);
                String[] opts = {"↩ Restaurar esta versión", "📤 Compartir esta versión", "🗑 Borrar esta versión"};
                new Dlg().setTitle(f.getName())
                    .setItems(opts, (d2, w2) -> {
                        if (w2 == 0) confirmRestore(f);
                        else if (w2 == 1) shareFile(f, "Compartir respaldo Orange PSP");
                        else { f.delete(); versionsList(); }
                    }).show();
            }).show();
    }
    private void confirmRestore(File zip) {
        new Dlg().setTitle("↩ Restaurar respaldo")
            .setMessage("Se copiarán partidas, estados, cheats y texturas del ZIP sobre los "
                + "actuales (lo que coincida se sobrescribe). Cierra el juego antes de restaurar.")
            .setPositiveButton("Restaurar", (d, w) -> restoreZip(zip))
            .setNegativeButton("Cancelar", null).show();
    }
    private void restoreFromUri(Uri uri) {
        status.setText("Preparando restauración…");
        io.execute(() -> {
            try {
                File tmp = copyUriTo(uri, new File(getCacheDir(), "restaurar.zip"));
                ui(() -> confirmRestore(tmp));
            } catch (Exception e) {
                ui(() -> { status.setText(""); info("Restaurar", e.getMessage()); });
            }
        });
    }
    private void restoreZip(File zip) {
        status.setText("Restaurando…");
        io.execute(() -> {
            try {
                int count = restoreZipNow(zip);
                ui(() -> {
                    status.setText("Restaurado: " + count + " archivos");
                    toast("Respaldo restaurado (" + count + " archivos)");
                });
            } catch (Exception e) {
                ui(() -> { status.setText(""); info("Restaurar", "Falló: " + e.getMessage()); });
            }
        });
    }
    private int restoreZipNow(File zip) throws IOException {
        File root = pspRoot();
        String base = root.getCanonicalPath();
        int count = 0;
        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zip))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String name = entry.getName().replace('\\', '/');
                String top = name.contains("/") ? name.substring(0, name.indexOf('/')) : name;
                if (!(top.equals("SAVEDATA") || top.equals("PPSSPP_STATE")
                        || top.equals("Cheats") || top.equals("TEXTURES"))) continue;
                File dest = new File(root, name);
                if (!dest.getCanonicalPath().startsWith(base + File.separator))
                    throw new IOException("ZIP con ruta insegura: " + name);
                if (entry.isDirectory()) { dest.mkdirs(); continue; }
                dest.getParentFile().mkdirs();
                try (FileOutputStream out = new FileOutputStream(dest)) { copyStream(zis, out); }
                count++;
            }
        }
        if (count == 0) throw new IOException("Ese ZIP no trae partidas/estados/cheats/texturas de Orange PSP.");
        return count;
    }
    private void webdavDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(6), 0, dp(4));
        EditText url = input("URL WebDAV (carpeta), ej. https://nube.ejemplo/remote.php/dav/files/tu-usuario/OrangePSP/",
            prefs().getString("webdav_url", ""), false);
        EditText user = input("Usuario", prefs().getString("webdav_user", ""), false);
        EditText pass = input("Clave o clave de aplicación (no se guarda)", "", true);
        box.addView(url); box.addView(user); box.addView(pass);
        new Dlg().setTitle("☁ WebDAV")
            .setMessage("Sube/baja orange-psp-respaldo.zip en esa carpeta. Compatible con "
                + "Nextcloud/ownCloud/Koofr y similares.")
            .setView(box)
            .setPositiveButton("⬆ Subir respaldo", (d, w) -> webdav(url, user, pass, true))
            .setNeutralButton("⬇ Bajar y restaurar", (d, w) -> webdav(url, user, pass, false))
            .setNegativeButton("Cancelar", null).show();
    }
    private void webdav(EditText urlE, EditText userE, EditText passE, boolean upload) {
        String base = urlE.getText().toString().trim();
        String user = userE.getText().toString().trim();
        String pass = passE.getText().toString();
        if (!base.startsWith("http")) { toast("Escribe la URL WebDAV completa"); return; }
        if (!base.endsWith("/")) base += "/";
        prefs().edit().putString("webdav_url", base).putString("webdav_user", user).apply();
        String target = base + "orange-psp-respaldo.zip";
        status.setText(upload ? "Subiendo respaldo a WebDAV…" : "Bajando respaldo de WebDAV…");
        io.execute(() -> {
            try {
                String auth = "Basic " + Base64.encodeToString(
                    (user + ":" + pass).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
                if (upload) {
                    File zip = makeBackup();
                    saveVersionedCopy(zip);
                    incCounter("backups_made");
                    HttpURLConnection c = (HttpURLConnection) new URL(target).openConnection();
                    c.setRequestMethod("PUT");
                    c.setDoOutput(true);
                    c.setConnectTimeout(20000); c.setReadTimeout(120000);
                    c.setRequestProperty("Authorization", auth);
                    c.setRequestProperty("Content-Type", "application/zip");
                    c.setFixedLengthStreamingMode(zip.length());
                    try (FileInputStream in = new FileInputStream(zip);
                         OutputStream out = c.getOutputStream()) { copyStream(in, out); }
                    int code = c.getResponseCode();
                    if (code < 200 || code >= 300)
                        throw new IOException("El servidor respondió " + code + ". Revisa URL, usuario y clave.");
                    ui(() -> status.setText("☁ Respaldo subido a WebDAV (" + human(zip.length()) + ")"));
                } else {
                    HttpURLConnection c = (HttpURLConnection) new URL(target).openConnection();
                    c.setConnectTimeout(20000); c.setReadTimeout(120000);
                    c.setRequestProperty("Authorization", auth);
                    int code = c.getResponseCode();
                    if (code != 200)
                        throw new IOException("El servidor respondió " + code + ". ¿Ya subiste un respaldo a esa carpeta?");
                    File tmp = new File(getCacheDir(), "webdav-respaldo.zip");
                    try (InputStream in = c.getInputStream();
                         FileOutputStream out = new FileOutputStream(tmp)) { copyStream(in, out); }
                    ui(() -> { status.setText("Respaldo bajado: " + human(tmp.length())); confirmRestore(tmp); });
                }
            } catch (Exception e) {
                ui(() -> { status.setText(""); info("WebDAV", "Falló: " + e.getMessage()); });
            }
        });
    }

    // ---- Sender: servidor HTTP local con PIN en la ruta ----
    private void sender() {
        if (senderServer != null && !senderServer.isClosed()) {
            info("Sender", "Ya está activo:\nhttp://" + localIp() + ":8765/" + senderPin
                + "/orange-psp-respaldo.zip\n\nÁbrelo en el otro teléfono/PC del mismo WiFi.");
            return;
        }
        status.setText("Preparando Sender…");
        io.execute(() -> {
            try {
                File zip = makeBackup();
                senderPin = String.valueOf(1000 + new Random().nextInt(9000));
                senderServer = new ServerSocket(8765);
                senderServer.setSoTimeout(10 * 60 * 1000); // se apaga solo sin uso
                ui(() -> status.setText("📡 Sender activo. En el otro equipo abre:\nhttp://"
                    + localIp() + ":8765/" + senderPin + "/orange-psp-respaldo.zip"));
                Thread accept = new Thread(() -> {
                    try {
                        while (!senderServer.isClosed()) {
                            Socket s = senderServer.accept();
                            new Thread(() -> serve(s, zip)).start();
                        }
                    } catch (SocketTimeoutException idle) {
                        try { senderServer.close(); } catch (Exception ignored) {}
                        ui(() -> status.setText("📡 Sender se apagó solo tras 10 min sin uso (batería)."));
                    } catch (Exception ignored) {}
                }, "orange-sender");
                accept.setDaemon(true);
                accept.start();
            } catch (Exception e) {
                ui(() -> { status.setText(""); info("Sender", String.valueOf(e.getMessage())); });
            }
        });
    }
    private void serve(Socket s, File zip) {
        try {
            s.setSoTimeout(30000);
            byte[] req = new byte[4096];
            int n = s.getInputStream().read(req);
            String line = n > 0 ? new String(req, 0, n, StandardCharsets.UTF_8) : "";
            OutputStream out = s.getOutputStream();
            if (line.contains("/" + senderPin + "/")) {
                out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/zip\r\nContent-Length: "
                    + zip.length() + "\r\nContent-Disposition: attachment; filename=orange-psp-respaldo.zip\r\n\r\n")
                    .getBytes(StandardCharsets.UTF_8));
                try (FileInputStream in = new FileInputStream(zip)) { copyStream(in, out); }
            } else {
                out.write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.UTF_8));
            }
            out.flush();
        } catch (Exception ignored) {
        } finally {
            try { s.close(); } catch (Exception ignored) {}
        }
    }

    private void cheatsInfo() {
        status.setText("Revisando cheats y estados…");
        io.execute(() -> {
            StringBuilder sb = new StringBuilder();
            String[][] subs = {{"SAVEDATA", "Partidas guardadas"}, {"PPSSPP_STATE", "Estados guardados"},
                {"Cheats", "Cheats"}, {"TEXTURES", "Texturas HD"}};
            for (File root : dataRoots()) {
                sb.append(root.getAbsolutePath()).append("\n");
                for (String[] s : subs) {
                    File[] f = new File(root, s[0]).listFiles();
                    sb.append("• ").append(s[1]).append(": ")
                      .append(f == null ? 0 : f.length).append(" elemento(s)\n");
                }
            }
            sb.append("\nCheats: en el juego, menú de pausa → Cheats (actívalos antes en Ajustes → Sistema). "
                + "Los archivos .ini van en PSP/Cheats. Estados: menú de pausa → Guardar/Cargar estado, "
                + "varios espacios por juego.");
            String msg = sb.toString();
            ui(() -> { status.setText(""); info("🧩 Cheats y estados", msg); });
        });
    }

    @Override protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
        try { if (senderServer != null) senderServer.close(); } catch (Exception ignored) {}
    }
}
