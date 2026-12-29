package org.ppsspp.ppsspp;

// Orange PSP Extras (código propio de zakponeck, GPL-2.0+ como el resto
// del proyecto). El emulador es PPSSPP de Henrik Rydgård y contribuidores,
// bajo GPL-2.0 o posterior; ver LICENSE.TXT y README-ORANGE.md.
// Sin juegos ni BIOS incluidos.
import android.app.Activity;
import android.app.Dialog;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.view.Surface;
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
import java.io.ByteArrayOutputStream;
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
import java.security.SecureRandom;
import java.util.Random;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public class OrangeExtrasActivity extends Activity {
    private static final int REQ_TEXTURE_ZIP = 41;
    private static final int REQ_PATCH_IMPORT = 42;
    private static final int REQ_PATCH_GAME = 43;
    private static final int REQ_RESTORE_ZIP = 44;
    private static final int REQ_COVERS_MULTI = 45;
    private static final int REQ_COVERS_ZIP = 46;
    private static final int REQ_COVER_SINGLE = 47;
    private static final int AUTO_BACKUP_JOB_ID = 73145;

    private TextView status;
    private ScrollView mainScroll;
    private ServerSocket senderServer;
    private volatile boolean senderStarting = false;
    private long lastLaunchAt = 0;
    private final java.util.concurrent.atomic.AtomicInteger senderClients =
            new java.util.concurrent.atomic.AtomicInteger(0);
    private File senderSnapshot;
    private String senderPin = "";
    private String roomCode = "";
    private File pendingTextureZip;
    private File pendingPatch;
    private String cachedIp = "";
    private long cachedIpAtMs = 0;
    private final Map<Integer, Long> lastTapByView = new java.util.HashMap<>();
    private final List<DlgRef> openDialogs = new ArrayList<>();
    // Tema de Extras (0 naranja, 1 azul noche, 2 morado, 3 verde).
    private int themeIndex = 0;
    private static final class DlgRef {
        Dialog dialog; ScrollView scroll; int actions;
        DlgRef(Dialog d, ScrollView sv, int a) { dialog = d; scroll = sv; actions = a; }
    }
    private int themeColor(int slot) {
        // slot: 0 fondo oscuro, 1 fondo medio, 2 acento, 3 acento claro, 4 borde
        int[][] themes = {
            {Color.rgb(24,10,2), Color.rgb(67,20,7), Color.rgb(234,88,12), Color.rgb(249,115,22), Color.rgb(253,186,116)},
            {Color.rgb(4,12,28), Color.rgb(10,32,64), Color.rgb(37,99,235), Color.rgb(56,189,248), Color.rgb(147,197,253)},
            {Color.rgb(20,6,34), Color.rgb(52,16,84), Color.rgb(147,51,234), Color.rgb(192,132,252), Color.rgb(216,180,254)},
            {Color.rgb(4,24,14), Color.rgb(10,54,32), Color.rgb(22,163,74), Color.rgb(74,222,128), Color.rgb(134,239,172)},
        };
        return themes[Math.max(0, Math.min(themeIndex, themes.length - 1))][slot];
    }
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
        themeIndex = prefs().getInt("extras_theme", 0);
        if (b != null) {
            roomCode = b.getString("room_code", "");
            String pt = b.getString("pending_texture_zip", "");
            if (!pt.isEmpty()) pendingTextureZip = new File(pt);
            String pp = b.getString("pending_patch", "");
            if (!pp.isEmpty()) pendingPatch = new File(pp);
        }
        ScrollView scroll = new ScrollView(this);
        mainScroll = scroll;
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
            int l = insets.getSystemWindowInsetLeft(), t = insets.getSystemWindowInsetTop(),
                r = insets.getSystemWindowInsetRight(), bt = insets.getSystemWindowInsetBottom();
            if (android.os.Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
                android.view.DisplayCutout cut = insets.getDisplayCutout();
                l = Math.max(l, cut.getSafeInsetLeft());
                t = Math.max(t, cut.getSafeInsetTop());
                r = Math.max(r, cut.getSafeInsetRight());
                bt = Math.max(bt, cut.getSafeInsetBottom());
            }
            root.setPadding(dp(18) + l, dp(18) + t, dp(18) + r, dp(28) + bt);
            return insets;
        });
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{themeColor(0), themeColor(1), themeColor(0), themeColor(1)});
        root.setBackground(bg);
        scroll.addView(root);

        // Portada premium propia (nada de menús del sistema).
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setPadding(dp(20), dp(18), dp(20), dp(18));
        GradientDrawable heroBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{themeColor(1), themeColor(2), themeColor(3), themeColor(2)});
        heroBg.setCornerRadius(dp(20));
        heroBg.setStroke(3, themeColor(4));
        hero.setBackground(heroBg);
        hero.setElevation(16f);
        TextView title = text("🍊 Orange PSP", 32, Color.WHITE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        hero.addView(title);
        TextView sub = text("Extras · portadas · clips · colecciones · perfiles C75 · respaldo auto", 15, Color.rgb(255,237,213));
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
        root.addView(button("🗂  Colecciones de juegos", v -> collections()));
        root.addView(button("👥  Multijugador WiFi · sala e invitación", v -> multiplayer()));
        root.addView(section("MEJORA TUS JUEGOS"));
        root.addView(button("🖼  Portadas por lote · importar y generar", v -> covers()));
        root.addView(button("🎨  Texturas HD · packs por juego", v -> textures()));
        root.addView(button("🌐  Parches de traducción", v -> patches()));
        root.addView(button("🧩  Cheats: buscar y activar · estados", v -> cheatsMenu()));
        root.addView(button("⚡  Perfiles C75 por juego · rendimiento/calidad", v -> c75Profiles()));
        root.addView(button("🎬  Capturas y clips · GIF/MP4 para compartir", v -> captures()));
        root.addView(button("🎛  Controles", v -> info("Controles",
            "En Orange PSP: Ajustes → Controles. Ahí mueves y redimensionas los botones "
            + "táctiles, remapeas mando Bluetooth/USB (ShanWan, Terios, Xbox, PlayStation) "
            + "y activas turbo. Los estados se guardan en el menú de pausa del juego. "
            + "Si abres pausa con un dedo sobre un botón, ahora los controles se sueltan "
            + "solos y no quedan pegados al volver.")));
        root.addView(section("TU PROGRESO Y RESPALDOS"));
        root.addView(button("🏆  Perfil, estadísticas y logros locales", v -> profile()));
        root.addView(button("💾  Respaldo ZIP · partidas, estados, cheats", v -> backup(true)));
        root.addView(button("⏰  Respaldo automático · local y WebDAV", v -> autoBackupMenu()));
        root.addView(button("🔄  Sincronización · WebDAV y versiones", v -> syncMenu()));
        root.addView(button("📡  Sender: enviar respaldo por WiFi", v -> sender()));
        root.addView(button("🧹  Liberar espacio · caché y temporales", v -> freeSpace()));
        root.addView(section("ORANGE PSP"));
        root.addView(button("🆕  Novedades de esta versión", v -> info("Novedades",
            "Orange PSP v" + appVersion() + " (pulido): buscar trucos ahora ignora "
            + "acentos y acepta varias palabras (ej. «dinero infinito» encuentra "
            + "«Dinero Infinito» aunque lo escribas sin acentos). Todo lo demás "
            + "sigue igual: un solo diálogo a la vez, pausa siempre visible con "
            + "Reiniciar juego, Liberar espacio y juegos leídos en su sitio sin "
            + "duplicar. Multijugador adhoc por código/IP, sin venderlo como "
            + "Wi-Fi real. Sin juegos ni BIOS.")));
        root.addView(button("🌈  Tema de Extras", v -> themes()));
        root.addView(button("⬆  Buscar actualización Orange PSP", v -> checkUpdate()));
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
        return "1.4.8";
    }
    private TextView section(String s) {
        TextView t = text(s, 13, themeColor(3));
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
            new int[]{themeColor(1), themeColor(2), themeColor(1)});
        card.setCornerRadius(dp(16)); card.setStroke(2, themeColor(4));
        // Ripple naranja al tocar: respuesta inmediata, diseño propio.
        btn.setBackground(new RippleDrawable(
            ColorStateList.valueOf(Color.argb(90, 255, 180, 100)), card, null));
        btn.setMinHeight(dp(58));
        btn.setId(View.generateViewId());
        btn.setOnClickListener(v -> {
            long now = android.os.SystemClock.uptimeMillis();
            Long last = lastTapByView.get(v.getId());
            // Anti doble-toque por boton: tocar otro boton enseguida si vale.
            if (last != null && now - last < 400) return;
            lastTapByView.put(v.getId(), now);
            l.onClick(v);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(5), 0, dp(5)); btn.setLayoutParams(lp);
        return btn;
    }
    private void setStatus(String s) {
        if (status == null) return;
        status.setText(s);
        if (s != null && !s.isEmpty() && mainScroll != null) {
            mainScroll.post(() -> mainScroll.smoothScrollTo(0,
                Math.max(0, status.getTop() - dp(12))));
        }
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("room_code", roomCode);
        if (pendingTextureZip != null) out.putString("pending_texture_zip", pendingTextureZip.getAbsolutePath());
        if (pendingPatch != null) out.putString("pending_patch", pendingPatch.getAbsolutePath());
    }
    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // Redimensionar dialogos abiertos al rotar / pantalla dividida.
        for (DlgRef ref : new ArrayList<>(openDialogs)) {
            if (ref.dialog.isShowing()) sizeDialog(ref);
        }
    }
    private void sizeDialog(DlgRef ref) {
        Window w = ref.dialog.getWindow();
        if (w == null) return;
        int displayW = getResources().getDisplayMetrics().widthPixels;
        int displayH = getResources().getDisplayMetrics().heightPixels;
        int width = Math.min((int) (displayW * 0.92f), dp(560));
        w.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
        int maxScroll = Math.max(dp(110),
            (int) (displayH * 0.86f) - dp(120) - ref.actions * dp(64));
        ref.scroll.post(() -> {
            if (ref.scroll.getHeight() > maxScroll) {
                ref.scroll.getLayoutParams().height = maxScroll;
                ref.scroll.requestLayout();
            }
        });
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
            // Un solo diálogo a la vez: tocar dos opciones seguidas (o que
            // un trabajo en fondo termine mientras abres otro menú) ya no
            // apila diálogos; el nuevo reemplaza al anterior.
            for (DlgRef ref : new ArrayList<>(openDialogs)) {
                if (ref.dialog.isShowing()) ref.dialog.dismiss();
            }
            Dialog dlg = new Dialog(OrangeExtrasActivity.this);
            dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
            LinearLayout box = new LinearLayout(OrangeExtrasActivity.this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(20), dp(18), dp(20), dp(14));
            GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{themeColor(1), themeColor(0), themeColor(1)});
            bg.setCornerRadius(dp(20));
            bg.setStroke(2, themeColor(4));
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
            box.addView(sv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            // Acciones a todo lo ancho, una por fila: fáciles de tocar y
            // sin textos cortados aunque la etiqueta sea larga.
            addAction(box, dlg, pos, posL, true);
            addAction(box, dlg, neu, neuL, false);
            addAction(box, dlg, neg, negL, false);
            dlg.setContentView(box);
            Window w = dlg.getWindow();
            int actions = (pos != null ? 1 : 0) + (neu != null ? 1 : 0) + (neg != null ? 1 : 0);
            DlgRef ref = new DlgRef(dlg, sv, actions);
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
            openDialogs.add(ref);
            dlg.setOnDismissListener(d -> openDialogs.remove(ref));
            dlg.show();
            sizeDialog(ref);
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
        field.setColor(themeColor(0));
        field.setCornerRadius(dp(12));
        field.setStroke(2, themeColor(2));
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
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException("No se pudo abrir el archivo elegido.");
            OrangeBackup.atomicCopy(in, dest);
        }
        return dest;
    }
    private String human(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1048576) return (bytes / 1024) + " KB";
        if (bytes < 1073741824L) return String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
        return String.format(Locale.US, "%.2f GB", bytes / 1073741824.0);
    }
    private long[] dirStats(File dir) { // [archivos, bytes], sin ciclos
        long[] r = {0, 0};
        if (dir == null) return r;
        ArrayDeque<File> stack = new ArrayDeque<>();
        Set<String> visited = new HashSet<>();
        stack.push(dir);
        while (!stack.isEmpty()) {
            File current = stack.pop();
            String key;
            try { key = current.getCanonicalPath(); }
            catch (IOException e) { key = current.getAbsolutePath(); }
            if (!visited.add(key)) continue;
            File[] files = current.listFiles();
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

    private void pickMultipleImages() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try { startActivityForResult(i, REQ_COVERS_MULTI); }
        catch (Exception e) { toast("No hay selector de archivos: " + e.getMessage()); }
    }

    @Override protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (result != RESULT_OK || data == null) return;
        if (req == REQ_COVERS_MULTI) { importCoversMulti(data); return; }
        if (data.getData() == null) return;
        Uri uri = data.getData();
        if (req == REQ_TEXTURE_ZIP) importTextureZip(uri);
        else if (req == REQ_PATCH_IMPORT) importPatch(uri);
        else if (req == REQ_PATCH_GAME) applyPendingPatch(uri);
        else if (req == REQ_RESTORE_ZIP) restoreFromUri(uri);
        else if (req == REQ_COVERS_ZIP) importCoversZip(uri);
        else if (req == REQ_COVER_SINGLE) importCoverSingle(uri);
    }

    // ---- Biblioteca: busca ISO/CSO/CHD/PBP en carpetas típicas ----
    private void library() {
        setStatus("Buscando juegos…");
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
                    setStatus("");
                    info("Biblioteca", "No encontré juegos en PSP/ISO, ISO, Download o Games.\n\n"
                        + "Abre Orange PSP y elige tu carpeta de juegos: quedan con carátula "
                        + "en su biblioteca. Formatos: ISO, CSO, CHD, PBP.");
                    return;
                }
                String[] names = new String[games.size()];
                for (int i = 0; i < games.size(); i++)
                    names[i] = games.get(i).getName() + "  (" + human(games.get(i).length()) + ")";
                setStatus(games.size() + " juego(s) encontrados");
                new Dlg().setTitle("🎮 Biblioteca Orange PSP")
                    .setItems(names, (d, which) -> gameMenu(games.get(which))).show();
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
                    // Dedupe por ruta absoluta normalizada: la canonica por
                    // archivo es lenta en almacenamiento Android.
                    String key = f.getAbsolutePath().replace("/./", "/").toLowerCase(Locale.US);
                    if (seen.add(key)) out.add(f);
                }
            }
        }
    }
    private void gameMenu(File game) {
        String[] opts = {"🎮 Jugar ahora", "🗂 Añadir a una colección"};
        new Dlg().setTitle(game.getName())
            .setMessage(human(game.length()) + " · " + game.getAbsolutePath())
            .setItems(opts, (d, w) -> {
                if (w == 0) launch(game);
                else addToCollectionDialog(game);
            }).show();
    }
    private void launch(File game) {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastLaunchAt < 900) return; // doble toque: un solo arranque
        lastLaunchAt = now;
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setClassName(this, "org.ppsspp.ppsspp.PpssppActivity");
        try {
            i.setData(FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", game));
        } catch (Exception e) {
            i.setData(Uri.fromFile(game));
        }
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(i);
            incCounter("games_launched_extras");
        } catch (Exception e) { toast("No se pudo abrir: " + e.getMessage()); }
    }
    private List<File> scanGames() {
        List<File> games = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        File ext = Environment.getExternalStorageDirectory();
        String[] dirs = {"PSP/ISO", "PSP/GAME", "ISO", "Download", "Downloads", "Games"};
        for (String d : dirs) scan(new File(ext, d), games, seen, 2);
        Collections.sort(games, (a, b2) -> a.getName().compareToIgnoreCase(b2.getName()));
        return games;
    }

    // ---- Multijugador: sala con código, invitación completa y unirse por IP ----
    private String newRoomCode() {
        String chars = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
        StringBuilder sb = new StringBuilder("OPSP-");
        SecureRandom r = new SecureRandom();
        for (int i = 0; i < 6; i++) sb.append(chars.charAt(r.nextInt(chars.length())));
        return sb.toString();
    }
    private String roomName() {
        return prefs().getString("room_name", "Sala de " + prefs().getString("profile_name", "Jugador Orange"));
    }
    private String inviteText() {
        return "🍊 " + roomName() + " · Sala Orange PSP: " + roomCode + "\n"
            + "IP del anfitrión: " + localIp() + "\n"
            + "Mismo WiFi: abre el mismo juego, Ajustes → Red → activa WLAN y "
            + "multijugador adhoc; el invitado escribe esa IP en «IP del servidor adhoc» "
            + "y dentro del juego eligen multijugador adhoc.";
    }
    private void multiplayer() {
        if (roomCode.isEmpty()) roomCode = newRoomCode();
        String[] opts = {
            "📋 Copiar invitación completa (nombre + código + IP + pasos)",
            "📤 Compartir invitación",
            "✏ Nombre de mi sala: " + roomName(),
            "🔁 Generar otro código de sala",
            "🚪 Unirme: escribir IP del anfitrión",
            "🌍 Jugar por internet (VPN / puertos)",
            "ℹ Cómo funciona y límites (contraseña/espectador)"
        };
        new Dlg()
            .setTitle("👥 " + roomName() + " · " + roomCode + " · tu IP " + localIp())
            .setItems(opts, (d, w) -> {
                if (w == 0) { copyText("Orange PSP", inviteText()); incCounter("rooms_shared"); }
                else if (w == 1) {
                    incCounter("rooms_shared");
                    Intent i = new Intent(Intent.ACTION_SEND);
                    i.setType("text/plain");
                    i.putExtra(Intent.EXTRA_TEXT, inviteText());
                    try { startActivity(Intent.createChooser(i, "Invitar a sala Orange PSP")); }
                    catch (Exception e) { toast("No hay app para compartir: " + e.getMessage()); }
                } else if (w == 2) {
                    EditText e = input("Nombre de tu sala", roomName(), false);
                    new Dlg().setTitle("✏ Nombre de sala")
                        .setMessage("Se guarda y sale en tu invitación. Es el nombre visible "
                            + "para tus amigos; el nombre interno que anuncia el juego adhoc "
                            + "sigue siendo el del propio juego.")
                        .setView(e)
                        .setPositiveButton("Guardar", (d2, w2) -> {
                            String n = e.getText().toString().trim();
                            if (!n.isEmpty()) prefs().edit().putString("room_name", n).apply();
                            multiplayer();
                        }).setNegativeButton("Cancelar", null).show();
                } else if (w == 3) { roomCode = newRoomCode(); multiplayer(); }
                else if (w == 4) joinByIp();
                else if (w == 5) info("Internet", "La forma fácil y gratis: instala una VPN tipo "
                    + "Tailscale en ambos teléfonos, entra con la misma cuenta/red y usa la IP VPN "
                    + "del anfitrión (100.x.x.x) como «IP del servidor adhoc».\n\nSin VPN toca reenviar "
                    + "puertos en el router del anfitrión y puede fallar si su internet tiene CGNAT. "
                    + "El código de sala sirve para identificar su partida al compartirla; no hay "
                    + "salas con código propias, la conexión real es por IP adhoc.");
                else info("Multijugador", "Es el adhoc de Orange PSP: ambos con el mismo juego y "
                    + "versión, Ajustes → Red → «Habilitar red / WLAN» y «Multijugador adhoc» activos. "
                    + "El anfitrión deja el servidor adhoc en automático; el invitado pone la IP del "
                    + "anfitrión. No todos los juegos soportan adhoc igual y algunos exigen misma región."
                    + "\n\nContraseña de sala y modo espectador: no son viables de verdad sin un "
                    + "servidor/relay propio (Orange PSP no tiene servidor central y el adhoc del "
                    + "juego no acepta contraseña ni espectadores). Por eso no hay botón falso: "
                    + "quien tenga tu IP y esté en tu red/VPN podría intentar unirse; comparte la "
                    + "invitación solo con quien quieras y usa VPN privada para internet.");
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
                if (!validIpv4(ip)) { toast("Esa IP no se ve válida (ej. 192.168.1.25)"); return; }
                copyText("Orange PSP IP", ip);
                info("Sigue así", "1) Abre el mismo juego en Orange PSP.\n"
                    + "2) Ajustes → Red: activa WLAN y multijugador adhoc.\n"
                    + "3) En «IP del servidor adhoc» pega " + ip + " (ya quedó copiada).\n"
                    + "4) Dentro del juego entra a multijugador adhoc y busca la partida.");
            }).setNegativeButton("Cancelar", null).show();
    }
    private boolean validIpv4(String ip) {
        String[] parts = ip.split("\\.");
        if (parts.length != 4) return false;
        for (String part : parts) {
            if (part.isEmpty() || part.length() > 3) return false;
            for (int i = 0; i < part.length(); i++) {
                if (!Character.isDigit(part.charAt(i))) return false;
            }
            int v;
            try { v = Integer.parseInt(part); } catch (Exception e) { return false; }
            if (v < 0 || v > 255) return false;
        }
        return !ip.equals("0.0.0.0") && !ip.equals("255.255.255.255");
    }
    private String localIp() {
        long now = System.currentTimeMillis();
        if (!cachedIp.isEmpty() && now - cachedIpAtMs < 30000) return cachedIp;
        String best = "";
        int bestScore = -1;
        try {
            Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
            while (ifs.hasMoreElements()) {
                NetworkInterface ni = ifs.nextElement();
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                String name = ni.getName() == null ? "" : ni.getName().toLowerCase(Locale.US);
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (a.isLoopbackAddress() || !(a instanceof Inet4Address)) continue;
                    int score = 0;
                    if (name.startsWith("wlan") || name.startsWith("eth")) score += 40;
                    if (a.isSiteLocalAddress()) score += 20;
                    if (name.startsWith("tun") || name.startsWith("ppp")) score -= 10;
                    if (score > bestScore) {
                        bestScore = score;
                        best = a.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {}
        if (!best.isEmpty()) {
            cachedIp = best;
            cachedIpAtMs = now;
            return cachedIp;
        }
        cachedIp = "";
        return "sin WiFi";
    }

    // ---- Rutas de datos PPSSPP (memstick por defecto) ----
    private List<File> dataRoots() { return OrangeBackup.dataRoots(this); }
    private File pspRoot() { return OrangeBackup.pspRoot(this); }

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
        StringBuilder joined = new StringBuilder();
        for (String l : lines) joined.append(l).append("\n");
        OrangeBackup.atomicWrite(ini, joined.toString().getBytes(StandardCharsets.UTF_8));
    }
    private void textures() {
        setStatus("Revisando packs de texturas…");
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
                setStatus(ids.size() + " pack(s) de texturas HD");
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
        setStatus("Importando pack de texturas…");
        io.execute(() -> {
            try {
                File tmp = copyUriTo(uri, new File(getCacheDir(), "pack-texturas.zip"));
                List<String> names = new ArrayList<>();
                try (ZipFile zf = new ZipFile(tmp)) {
                    Enumeration<? extends ZipEntry> en = zf.entries();
                    while (en.hasMoreElements()) names.add(en.nextElement().getName().replace('\\', '/'));
                }
                boolean rootIni = names.contains("textures.ini");
                // Pack anidado: cualquier carpeta <ID>/textures.ini, aunque
                // venga dentro de una carpeta envolvente del ZIP.
                String nestedPrefix = null;
                String nestedId = null;
                for (String n : names) {
                    String[] parts = n.split("/");
                    for (int i = 0; i + 1 < parts.length; i++) {
                        if (parts[i].matches("[A-Z]{4}[0-9]{5}")
                                && parts[i + 1].equals("textures.ini")
                                && parts.length == i + 2) {
                            StringBuilder prefix = new StringBuilder();
                            for (int j = 0; j <= i; j++) {
                                if (j > 0) prefix.append('/');
                                prefix.append(parts[j]);
                            }
                            nestedPrefix = prefix.toString();
                            nestedId = parts[i];
                            break;
                        }
                    }
                    if (nestedPrefix != null) break;
                }
                if (nestedPrefix != null) {
                    extractTextureZip(tmp, nestedId, nestedPrefix);
                } else if (rootIni) {
                    pendingTextureZip = tmp;
                    ui(() -> {
                        setStatus("");
                        EditText e = input("ID del juego, ej. ULUS12345", "", false);
                        new Dlg().setTitle("🎨 ¿Para qué juego es?")
                            .setMessage("El ZIP trae textures.ini suelto. Escribe el ID del disco "
                                + "(ULUS/UCES/NPJH… + 5 dígitos) para instalarlo en su carpeta.")
                            .setView(e)
                            .setPositiveButton("Instalar", (d, w) -> {
                                String id = e.getText().toString().trim().toUpperCase(Locale.US);
                                if (!id.matches("[A-Z]{4}[0-9]{5}")) { toast("ID no válido"); return; }
                                extractTextureZip(pendingTextureZip, id, null);
                            }).setNegativeButton("Cancelar", null).show();
                    });
                } else {
                    ui(() -> { setStatus(""); info("Texturas",
                        "Ese ZIP no parece un pack HD: no encontré textures.ini ni en la raíz ni "
                        + "dentro de una carpeta <ID-del-juego>. No instalé nada."); });
                }
            } catch (Exception e) {
                ui(() -> { setStatus(""); info("Texturas", "No se pudo importar: " + e.getMessage()); });
            }
        });
    }
    private void extractTextureZip(File zip, String gameId, String stripPrefix) {
        setStatus("Instalando texturas…");
        io.execute(() -> {
            try {
                File destRoot = new File(pspRoot(), "TEXTURES/" + gameId);
                int count = OrangeBackup.extractZipAtomic(this, zip, destRoot, stripPrefix);
                incCounter("texture_packs_imported");
                ui(() -> {
                    setStatus("Pack instalado: " + count + " archivos");
                    toast("Texturas instaladas. Actívalas por juego si hace falta y reinicia el juego.");
                    textures();
                });
            } catch (Exception e) {
                ui(() -> { setStatus(""); info("Texturas", "Falló la instalación: " + e.getMessage()); });
            }
        });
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
        setStatus("Importando parche…");
        io.execute(() -> {
            try {
                String name = displayName(uri).replaceAll("[^A-Za-z0-9._-]", "_");
                while (name.startsWith(".")) name = name.substring(1);
                if (name.isEmpty() || name.equals(".") || name.equals("..")) {
                    throw new IOException("Nombre de parche no valido.");
                }
                File dest = copyUriTo(uri, new File(patchesDir(), name));
                ui(() -> { setStatus("Parche guardado: " + dest.getName()); patches(); });
            } catch (Exception e) {
                ui(() -> { setStatus(""); info("Parches", "No se pudo importar: " + e.getMessage()); });
            }
        });
    }
    private void applyPendingPatch(Uri gameUri) {
        if (pendingPatch == null) { toast("Primero elige un parche IPS"); return; }
        File patch = pendingPatch;
        setStatus("Copiando tu juego y aplicando el parche… (puede tardar)");
        io.execute(() -> {
            try {
                String name = displayName(gameUri);
                int dot = name.lastIndexOf('.');
                String base = dot > 0 ? name.substring(0, dot) : name;
                String ext = dot > 0 ? name.substring(dot).toLowerCase(Locale.US) : "";
                if (!ext.equals(".iso") && !ext.equals(".pbp")) {
                    throw new IOException("IPS solo se aplica a ISO/PBP. CSO/CHD estan "
                        + "comprimidos y el parche los corromperia; usa la ISO original.");
                }
                base = base.replaceAll("[^A-Za-z0-9._-]", "_");
                while (base.startsWith(".")) base = base.substring(1);
                if (base.isEmpty()) base = "juego";
                if (patch.length() > 64L * 1024 * 1024) {
                    throw new IOException("Parche IPS demasiado grande (maximo 64 MB).");
                }
                File outDir = new File(appFilesDir(), "Patched");
                outDir.mkdirs();
                File out = new File(outDir, base + "_parcheado" + ext);
                // Trabajar en temporal: si falla, una copia parcheada
                // anterior valida no se destruye.
                File tmpOut = new File(outDir, base + "_parcheado.tmp-" + System.currentTimeMillis() + ext);
                try {
                    copyUriTo(gameUri, tmpOut);
                    applyIps(patch, tmpOut);
                    OrangeBackup.atomicCopyFile(tmpOut, out);
                } finally {
                    tmpOut.delete();
                }
                incCounter("patches_applied");
                ui(() -> {
                    setStatus("Listo: " + out.getName() + " (" + human(out.length()) + ")");
                    new Dlg().setTitle("✅ Parche aplicado")
                        .setMessage("Copia parcheada: " + out.getAbsolutePath()
                            + "\n\nTu juego original no se tocó. Si no arranca, el parche era para "
                            + "otra región/versión.")
                        .setPositiveButton("🎮 Jugar ahora", (d, w) -> launch(out))
                        .setNegativeButton("Cerrar", null).show();
                });
            } catch (Exception e) {
                ui(() -> { setStatus(""); info("Parches", "No se pudo aplicar: " + e.getMessage()); });
            }
        });
    }
    // IPS: cabecera PATCH, registros offset(3)+tamaño(2) [0=RLE: cuenta(2)+byte], fin EOF.
    private void applyIps(File patch, File target) throws IOException {
        if (patch.length() > 64L * 1024 * 1024) {
            throw new IOException("Parche IPS demasiado grande (maximo 64 MB).");
        }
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
        Set<String> names = new HashSet<>();
        for (File root : dataRoots()) {
            File[] f = new File(root, sub).listFiles();
            if (f == null) continue;
            for (File x : f) {
                if (!dirsOnly || x.isDirectory()) names.add(x.getName().toLowerCase(Locale.US));
            }
        }
        return names.size();
    }
    private Set<String> discoveredGameIds() {
        Set<String> ids = new java.util.TreeSet<>();
        for (File root : dataRoots()) {
            File[] inis = new File(root, "SYSTEM").listFiles();
            if (inis != null) for (File f : inis) {
                String n = f.getName();
                if (n.endsWith("_ppsspp.ini") && n.length() > 11) {
                    String id = n.substring(0, n.length() - 11).toUpperCase(Locale.US);
                    if (id.matches("[A-Z]{4}[0-9]{5}")) ids.add(id);
                }
            }
            File[] cheats = new File(root, "Cheats").listFiles();
            if (cheats != null) for (File f : cheats) {
                String n = f.getName().toUpperCase(Locale.US);
                if (n.length() >= 9 && n.substring(0, 9).matches("[A-Z]{4}[0-9]{5}")) {
                    ids.add(n.substring(0, 9));
                }
            }
            File[] textures = new File(root, "TEXTURES").listFiles();
            if (textures != null) for (File f : textures) {
                String id = f.getName().toUpperCase(Locale.US);
                if (f.isDirectory() && id.matches("[A-Z]{4}[0-9]{5}")) ids.add(id);
            }
            File[] saves = new File(root, "SAVEDATA").listFiles();
            if (saves != null) for (File f : saves) {
                String n = f.getName().toUpperCase(Locale.US);
                if (n.length() >= 9 && n.substring(0, 9).matches("[A-Z]{4}[0-9]{5}")) {
                    ids.add(n.substring(0, 9));
                }
            }
            File[] shots = new File(root, "SCREENSHOT").listFiles();
            if (shots != null) for (File f : shots) {
                String n = f.getName().toUpperCase(Locale.US);
                if (n.length() >= 9 && n.substring(0, 9).matches("[A-Z]{4}[0-9]{5}")) {
                    ids.add(n.substring(0, 9));
                }
            }
        }
        return ids;
    }
    private void profile() {
        setStatus("Armando tu perfil…");
        io.execute(() -> {
            int saves = countIn("SAVEDATA", true);
            int states = countIn("PPSSPP_STATE", false);
            int cheats = countIn("Cheats", false);
            int packs = texturePacks().size();
            File[] pf = patchesDir().listFiles();
            int patchCount = pf == null ? 0 : pf.length;
            List<File> gamesList = scanGames();
            int games = gamesList.size();
            long gamesBytes = 0;
            for (File g : gamesList) gamesBytes += g.length();
            prefs().edit().putInt("last_library_count", games).apply();
            int backups = counter("backups_made");
            int rooms = counter("rooms_shared");
            int applied = counter("patches_applied");
            int launched = counter("games_launched_extras");
            int coversImported = counter("covers_imported");
            int clips = counter("clips_created");
            int collectionsCount = loadCollections().length();
            int ids = discoveredGameIds().size();
            File[] versions = versionsDir().listFiles((dir, n) -> n.endsWith(".zip"));
            int versionCount = versions == null ? 0 : versions.length;
            String lastAuto = prefs().getString("auto_backup_last", "nunca");
            String[][] ach = {
                {"🎮 Coleccionista", "5+ juegos en tu biblioteca", games >= 5 ? "1" : "0"},
                {"📚 Gran biblioteca", "20+ juegos en tu biblioteca", games >= 20 ? "1" : "0"},
                {"💾 Primer respaldo", "Crea tu primer respaldo ZIP", backups >= 1 ? "1" : "0"},
                {"🛡 Previsor", "5 respaldos creados", backups >= 5 ? "1" : "0"},
                {"⏰ Automático", "Respaldo automático activado", prefs().getBoolean("auto_backup_on", false) ? "1" : "0"},
                {"🖼 Texturizador", "1 pack HD instalado", packs >= 1 ? "1" : "0"},
                {"🎨 Portadista", "5 portadas importadas/generadas", coversImported >= 5 ? "1" : "0"},
                {"🌐 Traductor", "1 parche IPS aplicado", applied >= 1 ? "1" : "0"},
                {"👥 Anfitrión", "Comparte una sala multijugador", rooms >= 1 ? "1" : "0"},
                {"⏱ Viajero del tiempo", "10 estados guardados", states >= 10 ? "1" : "0"},
                {"🧩 Tramposo con estilo", "1 archivo de cheats", cheats >= 1 ? "1" : "0"},
                {"📁 Archivo vivo", "10 partidas guardadas (SAVEDATA)", saves >= 10 ? "1" : "0"},
                {"🗂 Organizador", "1 colección creada", collectionsCount >= 1 ? "1" : "0"},
                {"🎬 Director", "1 clip GIF/MP4 creado", clips >= 1 ? "1" : "0"},
                {"🚀 A jugar", "10 lanzamientos desde Extras", launched >= 10 ? "1" : "0"},
            };
            int unlocked = 0;
            StringBuilder sb = new StringBuilder();
            for (String[] a : ach) {
                boolean ok = a[2].equals("1");
                if (ok) unlocked++;
                sb.append(ok ? "🏆 " : "🔒 ").append(a[0]).append(" — ").append(a[1]).append("\n");
            }
            int xp = unlocked * 100 + saves * 5 + states * 2 + backups * 10 + packs * 20
                + applied * 30 + coversImported * 5 + clips * 20 + launched * 2;
            int level = 1 + xp / 300;
            String name = prefs().getString("profile_name", "Jugador Orange");
            String msg = "🍊 " + name + " · Nivel " + level + " · " + xp + " XP\n"
                + "Logros: " + unlocked + "/" + ach.length + "\n\n"
                + "Juegos: " + games + " (" + human(gamesBytes) + ") · IDs detectados: " + ids + "\n"
                + "Partidas: " + saves + " · Estados: " + states + " · Cheats: " + cheats + "\n"
                + "Packs HD: " + packs + " · Parches: " + patchCount + " guardados, "
                + applied + " aplicados\n"
                + "Respaldos: " + backups + " · Versiones locales: " + versionCount
                + " · Auto: " + lastAuto + "\n"
                + "Salas compartidas: " + rooms + " · Colecciones: " + collectionsCount
                + " · Clips: " + clips + "\n"
                + "Lanzamientos desde Extras: " + launched
                + " (no es tiempo total jugado)\n\n"
                + sb
                + "\nLogros locales de Orange PSP (salen de tus archivos y acciones aquí). "
                + "Los de RetroAchievements son aparte: están en Ajustes.";
            String shareText = "🍊 Mi perfil Orange PSP: " + name + " · Nivel " + level
                + " · " + xp + " XP · Logros " + unlocked + "/" + ach.length
                + " · " + games + " juegos · " + saves + " partidas · "
                + states + " estados. Creado por zakponeck.";
            ui(() -> {
                setStatus("");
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
                    .setNeutralButton("📤 Compartir mi perfil", (d, w) -> {
                        Intent i = new Intent(Intent.ACTION_SEND);
                        i.setType("text/plain");
                        i.putExtra(Intent.EXTRA_TEXT, shareText);
                        try { startActivity(Intent.createChooser(i, "Compartir perfil Orange PSP")); }
                        catch (Exception e) { toast("No hay app para compartir"); }
                    })
                    .setNegativeButton("Cerrar", null).show();
            });
        });
    }

    // ---- Respaldo / sync: ZIP atomico, versiones, WebDAV, auto ----
    private File makeBackup() throws IOException { return OrangeBackup.makeBackup(this); }
    private File versionsDir() { return OrangeBackup.versionsDir(this); }
    private File saveVersionedCopy(File zip) throws IOException {
        return OrangeBackup.saveVersionedCopy(this, zip);
    }
    private void backup(boolean share) {
        setStatus("Creando respaldo…");
        io.execute(() -> {
            try {
                File zip = makeBackup();
                File version = saveVersionedCopy(zip);
                OrangeBackup.pruneVersions(this, prefs().getInt("auto_backup_keep", 5));
                incCounter("backups_made");
                ui(() -> {
                    setStatus("Respaldo listo: " + human(zip.length())
                        + " · copia versionada " + version.getName());
                    if (share) shareFile(zip, "Enviar respaldo Orange PSP");
                });
            } catch (Exception e) {
                ui(() -> { setStatus(""); info("Respaldo", e.getMessage()); });
            }
        });
    }
    private void shareFile(File f, String title) {
        try {
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", f);
            Intent i = new Intent(Intent.ACTION_SEND);
            String n = f.getName().toLowerCase(Locale.US);
            i.setType(n.endsWith(".gif") ? "image/gif"
                : n.endsWith(".mp4") ? "video/mp4"
                : n.endsWith(".png") ? "image/png"
                : n.endsWith(".jpg") || n.endsWith(".jpeg") ? "image/jpeg"
                : "application/zip");
            i.putExtra(Intent.EXTRA_STREAM, uri);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, title));
        } catch (Exception e) {
            toast("No se pudo compartir: " + e.getMessage());
        }
    }
    private void syncMenu() {
        String[] opts = {
            "☁ WebDAV: subir / bajar respaldo",
            "⏰ Respaldo automático (local y WebDAV)",
            "🗂 Versiones guardadas en el teléfono",
            "📥 Restaurar desde un ZIP que elija",
            "ℹ Cómo funciona la sincronización"
        };
        new Dlg().setTitle("🔄 Sincronización Orange PSP")
            .setItems(opts, (d, w) -> {
                if (w == 0) webdavDialog();
                else if (w == 1) autoBackupMenu();
                else if (w == 2) versionsList();
                else if (w == 3) pickFile(REQ_RESTORE_ZIP, "application/zip");
                else info("Sync", "Cada respaldo deja una copia con fecha en OrangeBackups "
                    + "(versiones, con retención configurable) y se crea de forma atómica: "
                    + "si falla a mitad, el respaldo anterior no se corrompe. Incluye partidas, "
                    + "estados, cheats, texturas y ajustes por juego (no el ajuste general).\n\n"
                    + "Con WebDAV subes ese ZIP a tu nube compatible (Nextcloud, ownCloud, "
                    + "Koofr…) y lo bajas en otro teléfono. El respaldo automático local usa "
                    + "JobScheduler de Android (puede diferirse por batería). WebDAV automático "
                    + "solo si lo activas: tu clave se guarda cifrada con Android Keystore, "
                    + "nunca en claro.");
            }).show();
    }
    private void autoBackupMenu() {
        boolean on = prefs().getBoolean("auto_backup_on", false);
        boolean webdavAuto = prefs().getBoolean("auto_webdav", false);
        int hours = prefs().getInt("auto_backup_hours", 24);
        int keep = prefs().getInt("auto_backup_keep", 5);
        String last = prefs().getString("auto_backup_last", "nunca");
        String result = prefs().getString("auto_backup_result", "sin ejecutar todavía");
        String[] opts = {
            on ? "⛔ Desactivar respaldo automático local" : "✅ Activar respaldo automático local",
            "🕐 Frecuencia: cada " + hours + " h (tocar para cambiar)",
            "🗂 Conservar versiones: " + keep + " (tocar para cambiar)",
            webdavAuto ? "☁ WebDAV automático: ACTIVADO (tocar para desactivar)"
                       : "☁ WebDAV automático: desactivado (tocar para activar)",
            "💾 Respaldar ahora (local" + (webdavAuto ? " + WebDAV" : "") + ")",
            "ℹ Último automático: " + last + " · " + result
        };
        new Dlg().setTitle("⏰ Respaldo automático")
            .setMessage("Local: JobScheduler crea el ZIP y su versión con fecha, podando las "
                + "viejas. Android puede diferirlo por batería; no es hora exacta.")
            .setItems(opts, (d, w) -> {
                if (w == 0) {
                    boolean next = !on;
                    prefs().edit().putBoolean("auto_backup_on", next).apply();
                    scheduleAutoBackup();
                    toast(next ? "Respaldo automático activado" : "Respaldo automático desactivado");
                    autoBackupMenu();
                } else if (w == 1) {
                    int[] choices = {12, 24, 72, 168};
                    String[] labels = {"Cada 12 horas", "Cada día", "Cada 3 días", "Cada semana"};
                    new Dlg().setTitle("Frecuencia")
                        .setItems(labels, (d2, w2) -> {
                            prefs().edit().putInt("auto_backup_hours", choices[w2])
                                .putBoolean("auto_backup_on", true).apply();
                            scheduleAutoBackup();
                            autoBackupMenu();
                        }).show();
                } else if (w == 2) {
                    int[] choices = {3, 5, 10, 20};
                    String[] labels = {"Conservar 3", "Conservar 5", "Conservar 10", "Conservar 20"};
                    new Dlg().setTitle("Retención de versiones")
                        .setItems(labels, (d2, w2) -> {
                            prefs().edit().putInt("auto_backup_keep", choices[w2]).apply();
                            io.execute(() -> OrangeBackup.pruneVersions(this, choices[w2]));
                            autoBackupMenu();
                        }).show();
                } else if (w == 3) {
                    if (webdavAuto) {
                        prefs().edit().putBoolean("auto_webdav", false).apply();
                        try { OrangeBackup.saveWebDavPassword(this, ""); } catch (Exception ignored) {}
                        toast("WebDAV automático desactivado y clave borrada");
                        autoBackupMenu();
                    } else {
                        webdavAutoDialog();
                    }
                } else if (w == 4) {
                    backup(false);
                    if (webdavAuto) {
                        String pass = OrangeBackup.loadWebDavPassword(this);
                        String base = prefs().getString("webdav_url", "");
                        String user = prefs().getString("webdav_user", "");
                        if (!pass.isEmpty() && !base.isEmpty()) {
                            io.execute(() -> {
                                try {
                                    File zip = makeBackup();
                                    OrangeBackup.webDavUpload(
                                        OrangeBackup.normalizeWebDavBase(base), user, pass, zip);
                                    ui(() -> setStatus("☁ También subido a WebDAV"));
                                } catch (Exception e) {
                                    ui(() -> info("WebDAV", "Falló la subida: " + e.getMessage()));
                                }
                            });
                        }
                    }
                } else {
                    info("Último automático", last + "\n" + result);
                }
            }).show();
    }
    private void scheduleAutoBackup() {
        JobScheduler scheduler = (JobScheduler) getSystemService(JOB_SCHEDULER_SERVICE);
        if (scheduler == null) return;
        if (!prefs().getBoolean("auto_backup_on", false)) {
            scheduler.cancel(AUTO_BACKUP_JOB_ID);
            return;
        }
        int hours = prefs().getInt("auto_backup_hours", 24);
        JobInfo job = new JobInfo.Builder(AUTO_BACKUP_JOB_ID,
                new ComponentName(this, OrangeBackupJobService.class))
            .setPeriodic(hours * 60L * 60L * 1000L)
            .setPersisted(true)
            .setRequiresBatteryNotLow(true)
            .build();
        scheduler.schedule(job);
    }
    private void webdavAutoDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        EditText url = input("URL WebDAV (carpeta https)",
            prefs().getString("webdav_url", ""), false);
        EditText user = input("Usuario", prefs().getString("webdav_user", ""), false);
        EditText pass = input("Clave o clave de aplicación (se guarda cifrada)", "", true);
        box.addView(url); box.addView(user); box.addView(pass);
        new Dlg().setTitle("☁ WebDAV automático")
            .setMessage("Tras cada respaldo automático local se subirá el ZIP a esta carpeta. "
                + "La clave se guarda cifrada con Android Keystore (nunca en claro) y se "
                + "borra al desactivar. Usa clave de aplicación si tu nube la ofrece.")
            .setView(box)
            .setPositiveButton("Activar", (d, w) -> {
                String baseRaw = url.getText().toString();
                String userText = user.getText().toString().trim();
                String passText = pass.getText().toString();
                pass.setText("");
                io.execute(() -> {
                    try {
                        String base = OrangeBackup.normalizeWebDavBase(baseRaw);
                        if (OrangeBackup.isPlainHttpNonLocal(base)) {
                            ui(() -> info("WebDAV", "Esa URL es http sin cifrar fuera de tu red "
                                + "local: tu clave viajaría visible. Usa https."));
                            return;
                        }
                        if (passText.isEmpty()) throw new IOException("Escribe la clave.");
                        OrangeBackup.saveWebDavPassword(this, passText);
                        prefs().edit().putString("webdav_url", base)
                            .putString("webdav_user", userText)
                            .putBoolean("auto_webdav", true)
                            .putBoolean("auto_backup_on", true).apply();
                        ui(() -> { scheduleAutoBackup(); toast("WebDAV automático activado"); autoBackupMenu(); });
                    } catch (Exception e) {
                        ui(() -> info("WebDAV", e.getMessage()));
                    }
                });
            }).setNegativeButton("Cancelar", null).show();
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
                        else {
                            new Dlg().setTitle("Borrar versión")
                                .setMessage("¿Borrar " + f.getName() + "? No se puede deshacer.")
                                .setPositiveButton("Borrar", (d3, w3) -> { f.delete(); versionsList(); })
                                .setNegativeButton("Cancelar", null).show();
                        }
                    }).show();
            }).show();
    }
    private void confirmRestore(File zip) {
        new Dlg().setTitle("↩ Restaurar respaldo")
            .setMessage("Se copiarán partidas, estados, cheats, texturas y ajustes por juego "
                + "del ZIP sobre los actuales. La restauración es atómica con rollback: si "
                + "falla a mitad, lo anterior queda como estaba. Cierra el juego antes.")
            .setPositiveButton("Restaurar", (d, w) -> restoreZip(zip))
            .setNegativeButton("Cancelar", null).show();
    }
    private void restoreFromUri(Uri uri) {
        setStatus("Preparando restauración…");
        io.execute(() -> {
            try {
                File tmp = copyUriTo(uri, new File(getCacheDir(), "restaurar.zip"));
                ui(() -> confirmRestore(tmp));
            } catch (Exception e) {
                ui(() -> { setStatus(""); info("Restaurar", e.getMessage()); });
            }
        });
    }
    private void restoreZip(File zip) {
        setStatus("Restaurando…");
        io.execute(() -> {
            try {
                int count = OrangeBackup.restore(this, zip);
                ui(() -> {
                    setStatus("Restaurado: " + count + " archivos");
                    toast("Respaldo restaurado (" + count + " archivos)");
                });
            } catch (Exception e) {
                ui(() -> { setStatus(""); info("Restaurar", "Falló: " + e.getMessage()); });
            }
        });
    }
    private void webdavDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(6), 0, dp(4));
        EditText url = input("URL WebDAV (carpeta), ej. https://nube.ejemplo/remote.php/dav/files/tu-usuario/OrangePSP/",
            prefs().getString("webdav_url", ""), false);
        EditText user = input("Usuario", prefs().getString("webdav_user", ""), false);
        EditText pass = input("Clave o clave de aplicación (manual: no se guarda)", "", true);
        box.addView(url); box.addView(user); box.addView(pass);
        new Dlg().setTitle("☁ WebDAV")
            .setMessage("Sube/baja orange-psp-respaldo.zip en esa carpeta (se crea si no existe). "
                + "Compatible con Nextcloud/ownCloud/Koofr y similares.")
            .setView(box)
            .setPositiveButton("⬆ Subir respaldo", (d, w) -> webdav(url, user, pass, true))
            .setNeutralButton("⬇ Bajar y restaurar", (d, w) -> webdav(url, user, pass, false))
            .setNegativeButton("Cancelar", null).show();
    }
    private void webdav(EditText urlE, EditText userE, EditText passE, boolean upload) {
        String baseRaw = urlE.getText().toString();
        String user = userE.getText().toString().trim();
        String pass = passE.getText().toString();
        passE.setText(""); // la clave manual no queda en pantalla
        String base;
        try {
            base = OrangeBackup.normalizeWebDavBase(baseRaw);
        } catch (Exception e) {
            toast(e.getMessage());
            return;
        }
        if (OrangeBackup.isPlainHttpNonLocal(base)) {
            new Dlg().setTitle("⚠ HTTP sin cifrar")
                .setMessage("Esa URL es http fuera de tu red local: usuario y clave viajarían "
                    + "visibles. Mejor usa https. ¿Continuar de todos modos?")
                .setPositiveButton("Continuar", (d, w) -> webdavNow(base, user, pass, upload))
                .setNegativeButton("Cancelar", null).show();
            return;
        }
        webdavNow(base, user, pass, upload);
    }
    private void webdavNow(String base, String user, String pass, boolean upload) {
        prefs().edit().putString("webdav_url", base).putString("webdav_user", user).apply();
        setStatus(upload ? "Subiendo respaldo a WebDAV…" : "Bajando respaldo de WebDAV…");
        io.execute(() -> {
            try {
                if (upload) {
                    File zip = makeBackup();
                    saveVersionedCopy(zip);
                    OrangeBackup.pruneVersions(this, prefs().getInt("auto_backup_keep", 5));
                    incCounter("backups_made");
                    OrangeBackup.webDavUpload(base, user, pass, zip);
                    ui(() -> setStatus("☁ Respaldo subido a WebDAV (" + human(zip.length()) + ")"));
                } else {
                    File tmp = OrangeBackup.webDavDownload(this, base, user, pass);
                    ui(() -> { setStatus("Respaldo bajado: " + human(tmp.length())); confirmRestore(tmp); });
                }
            } catch (Exception e) {
                ui(() -> { setStatus(""); info("WebDAV", "Falló: " + e.getMessage()); });
            }
        });
    }

    // ---- Liberar espacio: solo caché y temporales propios ----
    // Los juegos ISO/CSO/CHD/PBP/ZIP se leen en su sitio, sin copiarlos a
    // los datos de la app. Esto borra únicamente la caché de Extras
    // (ZIP de texturas/portadas/restauración ya usados, clips GIF/MP4
    // temporales) y archivos .tmp- olvidados; nunca juegos, partidas,
    // estados ni versiones de respaldo.
    private void freeSpace() {
        setStatus("Midiendo caché y temporales…");
        io.execute(() -> {
            long[] cache = dirStats(getCacheDir());
            long[] versions = dirStats(versionsDir());
            long tmpBytes = 0; int tmpCount = 0;
            File[] appFiles = appFilesDir().listFiles();
            if (appFiles != null) for (File f : appFiles) {
                if (f.isFile() && f.getName().contains(".tmp-")) {
                    tmpCount++; tmpBytes += f.length();
                }
            }
            final long cacheBytes = cache[1], versionBytes = versions[1];
            final long tmpB = tmpBytes; final int tmpC = tmpCount;
            ui(() -> {
                setStatus("");
                new Dlg().setTitle("🧹 Liberar espacio")
                    .setMessage("Tus juegos se leen desde tu archivo original "
                        + "(ISO/CSO/CHD/PBP/ZIP), sin duplicarlos en los datos "
                        + "de Orange PSP.\n\n"
                        + "Caché de Extras: " + human(cacheBytes)
                        + "\nTemporales olvidados: " + tmpC + " · " + human(tmpB)
                        + "\nVersiones de respaldo (no se borran aquí): "
                        + human(versionBytes)
                        + "\n\n«Liberar» borra solo caché y temporales. No se "
                        + "tocan juegos, partidas, estados, texturas ni respaldos.")
                    .setPositiveButton("🧹 Liberar caché y temporales", (d, w) -> {
                        io.execute(() -> {
                            long freed = 0;
                            File[] cached = getCacheDir().listFiles();
                            if (cached != null) for (File f : cached) {
                                long size = f.isDirectory() ? dirStats(f)[1] : f.length();
                                OrangeBackup.deleteTree(f);
                                if (!f.exists()) freed += size;
                            }
                            File[] files = appFilesDir().listFiles();
                            if (files != null) for (File f : files) {
                                if (f.isFile() && f.getName().contains(".tmp-")) {
                                    long len = f.length();
                                    if (f.delete()) freed += len;
                                }
                            }
                            final long freedF = freed;
                            ui(() -> setStatus("🧹 Liberado: " + human(freedF)
                                + " (caché y temporales)"));
                        });
                    })
                    .setNegativeButton("Cancelar", null).show();
            });
        });
    }

    // ---- Sender: servidor HTTP local con PIN, copia inmutable ----
    private void sender() {
        if (senderServer != null && !senderServer.isClosed()) {
            // Antes no había forma de apagarlo sin salir de Extras o
            // esperar 10 min: quedaba sirviendo el respaldo en la red.
            new Dlg().setTitle("📡 Sender activo")
                .setMessage("http://" + localIp() + ":8765/" + senderPin
                    + "/orange-psp-respaldo.zip\n\nÁbrelo en el otro "
                    + "teléfono/PC del mismo WiFi.")
                .setPositiveButton("Seguir activo", null)
                .setNegativeButton("Apagar Sender", (d, w) -> {
                    try { senderServer.close(); } catch (Exception ignored) {}
                    senderPin = "";
                    setStatus("📡 Sender apagado.");
                }).show();
            return;
        }
        if (senderStarting) { toast("Sender ya se está preparando…"); return; }
        senderStarting = true;
        setStatus("Preparando Sender…");
        io.execute(() -> {
            try {
                File zip = makeBackup();
                // Copia versionada inmutable: crear otro respaldo mientras
                // Sender vive ya no cambia el archivo servido.
                senderSnapshot = saveVersionedCopy(zip);
                senderPin = String.valueOf(100000 + new SecureRandom().nextInt(900000));
                senderServer = new ServerSocket(8765);
                senderServer.setSoTimeout(10 * 60 * 1000);
                File snapshot = senderSnapshot;
                final String pin = senderPin;
                senderStarting = false;
                ui(() -> setStatus("📡 Sender activo. En el otro equipo abre:\nhttp://"
                    + localIp() + ":8765/" + senderPin + "/orange-psp-respaldo.zip"));
                Thread accept = new Thread(() -> {
                    try {
                        while (!senderServer.isClosed()) {
                            Socket s = senderServer.accept();
                            // Tope de conexiones: una ráfaga en la red no
                            // crea cientos de hilos en el teléfono.
                            if (senderClients.incrementAndGet() > 4) {
                                senderClients.decrementAndGet();
                                try { s.close(); } catch (Exception ignored) {}
                                continue;
                            }
                            Thread client = new Thread(() -> {
                                try { serve(s, snapshot, pin); }
                                finally { senderClients.decrementAndGet(); }
                            }, "orange-sender-client");
                            client.setDaemon(true);
                            client.start();
                        }
                    } catch (SocketTimeoutException idle) {
                        try { senderServer.close(); } catch (Exception ignored) {}
                        ui(() -> setStatus("📡 Sender se apagó solo tras 10 min sin uso (batería)."));
                    } catch (Exception ignored) {}
                }, "orange-sender");
                accept.setDaemon(true);
                accept.start();
            } catch (Exception e) {
                senderStarting = false;
                ui(() -> { setStatus(""); info("Sender", String.valueOf(e.getMessage())); });
            }
        });
    }
    private void serve(Socket s, File zip, String pin) {
        try {
            s.setSoTimeout(30000);
            byte[] req = new byte[4096];
            int n = s.getInputStream().read(req);
            String line = n > 0 ? new String(req, 0, n, StandardCharsets.UTF_8) : "";
            String firstLine = line.split("\r?\n")[0].trim();
            OutputStream out = s.getOutputStream();
            // PIN capturado al arrancar esta sesión (no el campo, que puede
            // cambiar si se apaga y se crea otro Sender) y ruta exacta.
            String expected = "GET /" + pin + "/orange-psp-respaldo.zip ";
            if (firstLine.startsWith(expected)) {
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


    // ---- Portadas por lote ----
    // La biblioteca principal usa PSP/TEXTURES/<ID>/icon.png como caratula
    // de reemplazo; ahi se instalan las portadas importadas/generadas.
    private File coverFile(String gameId) {
        return new File(pspRoot(), "TEXTURES/" + gameId + "/icon.png");
    }
    private void covers() {
        setStatus("Revisando portadas…");
        io.execute(() -> {
            Set<String> ids = discoveredGameIds();
            int withCover = 0;
            for (String id : ids) if (coverFile(id).isFile()) withCover++;
            String msg = "IDs detectados: " + ids.size() + " · con portada Orange: " + withCover
                + "\n\nImporta varias imágenes o un ZIP nombradas por ID del disco "
                + "(ULUS12345.png, UCES12345.jpg…). Quedan en PSP/TEXTURES/<ID>/icon.png "
                + "y la biblioteca principal las usa como carátula. Si un juego no tiene ID "
                + "detectado todavía, ábrelo una vez o usa «una imagen para un ID».";
            ui(() -> {
                setStatus("");
                String[] opts = {
                    "📥 Importar varias imágenes (nombre = ID)",
                    "🗜 Importar ZIP de portadas (nombre = ID)",
                    "🖼 Una imagen para un ID que escriba",
                    "✨ Generar portadas Orange para IDs sin portada",
                    "🗑 Quitar una portada Orange"
                };
                new Dlg().setTitle("🖼 Portadas por lote")
                    .setMessage(msg)
                    .setItems(opts, (d, w) -> {
                        if (w == 0) pickMultipleImages();
                        else if (w == 1) pickFile(REQ_COVERS_ZIP, "application/zip");
                        else if (w == 2) pickFile(REQ_COVER_SINGLE, "image/*");
                        else if (w == 3) generateCovers();
                        else removeCoverDialog();
                    }).show();
            });
        });
    }
    private boolean installCoverBitmap(String gameId, Bitmap bmp) throws IOException {
        if (bmp == null) return false;
        int maxW = 512, maxH = 290;
        float scale = Math.min((float) maxW / bmp.getWidth(), (float) maxH / bmp.getHeight());
        Bitmap scaled = bmp;
        if (scale < 1.0f) {
            scaled = Bitmap.createScaledBitmap(bmp,
                Math.max(1, Math.round(bmp.getWidth() * scale)),
                Math.max(1, Math.round(bmp.getHeight() * scale)), true);
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        boolean ok = scaled.compress(Bitmap.CompressFormat.PNG, 100, bytes);
        if (scaled != bmp) scaled.recycle();
        if (!ok) return false;
        OrangeBackup.atomicWrite(coverFile(gameId), bytes.toByteArray());
        return true;
    }
    private String coverIdFromName(String name) {
        String base = name;
        int slash = Math.max(base.lastIndexOf('/'), base.lastIndexOf('\\'));
        if (slash >= 0) base = base.substring(slash + 1);
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        base = base.trim().toUpperCase(Locale.US);
        return base.matches("[A-Z]{4}[0-9]{5}") ? base : null;
    }
    private void importCoversMulti(Intent data) {
        List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                uris.add(data.getClipData().getItemAt(i).getUri());
            }
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        if (uris.isEmpty()) return;
        setStatus("Importando portadas…");
        io.execute(() -> {
            int ok = 0, skipped = 0;
            for (Uri uri : uris) {
                try {
                    String id = coverIdFromName(displayName(uri));
                    if (id == null) { skipped++; continue; }
                    Bitmap bmp;
                    try (InputStream in = getContentResolver().openInputStream(uri)) {
                        bmp = BitmapFactory.decodeStream(in);
                    }
                    if (bmp != null && installCoverBitmap(id, bmp)) ok++;
                    else skipped++;
                    if (bmp != null) bmp.recycle();
                } catch (Exception e) { skipped++; }
            }
            final int okF = ok, skippedF = skipped;
            prefs().edit().putInt("covers_imported", counter("covers_imported") + okF).apply();
            ui(() -> {
                setStatus("Portadas instaladas: " + okF + " · omitidas: " + skippedF);
                info("Portadas", "Instaladas: " + okF + "\nOmitidas (nombre no era un ID "
                    + "ULUS12345 o imagen no válida): " + skippedF
                    + "\n\nVuelve a la biblioteca principal para verlas; si alguna no cambia, "
                    + "cierra y reabre Orange PSP para refrescar la caché.");
            });
        });
    }
    private void importCoversZip(Uri uri) {
        setStatus("Importando ZIP de portadas…");
        io.execute(() -> {
            int ok = 0, skipped = 0;
            try {
                File tmp = copyUriTo(uri, new File(getCacheDir(), "portadas.zip"));
                try (ZipFile zf = new ZipFile(tmp)) {
                    Enumeration<? extends ZipEntry> en = zf.entries();
                    int entries = 0;
                    while (en.hasMoreElements()) {
                        ZipEntry entry = en.nextElement();
                        if (++entries > 2000) break;
                        if (entry.isDirectory()) continue;
                        String id = coverIdFromName(entry.getName());
                        String lower = entry.getName().toLowerCase(Locale.US);
                        if (id == null || !(lower.endsWith(".png") || lower.endsWith(".jpg")
                                || lower.endsWith(".jpeg") || lower.endsWith(".webp"))) {
                            skipped++;
                            continue;
                        }
                        Bitmap bmp;
                        try (InputStream in = zf.getInputStream(entry)) {
                            bmp = BitmapFactory.decodeStream(in);
                        }
                        if (bmp != null && installCoverBitmap(id, bmp)) ok++;
                        else skipped++;
                        if (bmp != null) bmp.recycle();
                    }
                }
                final int okF = ok, skippedF = skipped;
                prefs().edit().putInt("covers_imported", counter("covers_imported") + okF).apply();
                ui(() -> {
                    setStatus("Portadas instaladas: " + okF + " · omitidas: " + skippedF);
                    info("Portadas", "Instaladas: " + okF + " · omitidas: " + skippedF
                        + "\nVuelve a la biblioteca principal para verlas.");
                });
            } catch (Exception e) {
                ui(() -> { setStatus(""); info("Portadas", "No se pudo importar: " + e.getMessage()); });
            }
        });
    }
    private void importCoverSingle(Uri uri) {
        EditText e = input("ID del juego, ej. ULUS12345", "", false);
        new Dlg().setTitle("🖼 Portada para un juego")
            .setMessage("Escribe el ID del disco de ese juego.")
            .setView(e)
            .setPositiveButton("Instalar", (d, w) -> {
                String id = e.getText().toString().trim().toUpperCase(Locale.US);
                if (!id.matches("[A-Z]{4}[0-9]{5}")) { toast("ID no válido"); return; }
                io.execute(() -> {
                    try {
                        Bitmap bmp;
                        try (InputStream in = getContentResolver().openInputStream(uri)) {
                            bmp = BitmapFactory.decodeStream(in);
                        }
                        boolean ok = bmp != null && installCoverBitmap(id, bmp);
                        if (bmp != null) bmp.recycle();
                        if (ok) incCounter("covers_imported");
                        ui(() -> {
                            setStatus(ok ? "Portada instalada para " + id : "");
                            if (!ok) info("Portadas", "Esa imagen no se pudo leer.");
                        });
                    } catch (Exception ex) {
                        ui(() -> info("Portadas", "No se pudo instalar: " + ex.getMessage()));
                    }
                });
            }).setNegativeButton("Cancelar", null).show();
    }
    private void generateCovers() {
        setStatus("Generando portadas Orange…");
        io.execute(() -> {
            int made = 0;
            for (String id : discoveredGameIds()) {
                if (coverFile(id).isFile()) continue;
                Bitmap bmp = Bitmap.createBitmap(512, 290, Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(bmp);
                Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                paint.setColor(themeColor(1));
                canvas.drawRect(0, 0, 512, 290, paint);
                paint.setColor(themeColor(2));
                canvas.drawCircle(430, 60, 120, paint);
                paint.setColor(themeColor(3));
                canvas.drawCircle(70, 250, 90, paint);
                paint.setColor(Color.WHITE);
                paint.setTextSize(54);
                paint.setTypeface(Typeface.DEFAULT_BOLD);
                canvas.drawText("🍊 Orange PSP", 36, 120, paint);
                paint.setTextSize(44);
                canvas.drawText(id, 36, 190, paint);
                paint.setTextSize(28);
                canvas.drawText("Portada generada", 36, 240, paint);
                try {
                    if (installCoverBitmap(id, bmp)) made++;
                } catch (Exception ignored) {}
                bmp.recycle();
            }
            final int madeF = made;
            prefs().edit().putInt("covers_imported", counter("covers_imported") + madeF).apply();
            ui(() -> {
                setStatus("Portadas generadas: " + madeF);
                info("Portadas", madeF == 0
                    ? "No había IDs sin portada Orange (o aún no se detecta ningún ID: abre tus juegos una vez)."
                    : "Generé " + madeF + " portada(s) Orange. Sustituyen la carátula del juego "
                        + "en la biblioteca; puedes quitarlas en «Quitar una portada Orange» "
                        + "para volver a la original.");
            });
        });
    }
    private void removeCoverDialog() {
        io.execute(() -> {
            List<String> ids = new ArrayList<>();
            for (String id : discoveredGameIds()) if (coverFile(id).isFile()) ids.add(id);
            ui(() -> {
                if (ids.isEmpty()) {
                    info("Portadas", "No hay portadas Orange instaladas para quitar.");
                    return;
                }
                new Dlg().setTitle("🗑 Quitar portada Orange")
                    .setItems(ids.toArray(new String[0]), (d, w) -> {
                        String id = ids.get(w);
                        new Dlg().setTitle("Quitar portada")
                            .setMessage("¿Quitar la portada Orange de " + id
                                + "? Volverá la carátula original del juego.")
                            .setPositiveButton("Quitar", (d2, w2) -> {
                                coverFile(id).delete();
                                toast("Portada quitada: " + id);
                            }).setNegativeButton("Cancelar", null).show();
                    }).show();
            });
        });
    }

    // ---- Cheats: buscar en tus .ini y activar/desactivar ----
    private static final class CheatHit {
        File file; int lineIndex; String name; boolean enabled;
    }
    private void cheatsMenu() {
        String[] opts = {
            "🔎 Buscar trucos en mis archivos (y activar/desactivar)",
            "🧩 Dónde están cheats y estados"
        };
        new Dlg().setTitle("🧩 Cheats y estados")
            .setMessage("La pantalla de cheats dentro del juego ya busca/descarga bases; "
                + "aquí buscas en tus .ini guardados sin abrir el juego.")
            .setItems(opts, (d, w) -> {
                if (w == 0) cheatSearchDialog();
                else cheatsInfo();
            }).show();
    }
    private void cheatSearchDialog() {
        EditText e = input("Texto o ID, ej. dinero o ULUS12345 (vacío = todos)", "", false);
        new Dlg().setTitle("🔎 Buscar trucos")
            .setView(e)
            .setPositiveButton("Buscar", (d, w) -> cheatSearch(e.getText().toString().trim()))
            .setNegativeButton("Cancelar", null).show();
    }
    // Búsqueda sin acentos y por palabras: «dinero infinito» encuentra
    // «Dinero Infinito» y también trucos cuyo nombre/ID contenga ambas.
    private static String normalizeSearch(String s) {
        if (s == null) return "";
        String n = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD);
        return n.replaceAll("\\p{M}+", "").toLowerCase(Locale.US).trim();
    }
    private static boolean matchesSearch(String normalizedQuery, String haystack) {
        if (normalizedQuery.isEmpty()) return true;
        String h = normalizeSearch(haystack);
        for (String word : normalizedQuery.split("\\s+")) {
            if (!word.isEmpty() && !h.contains(word)) return false;
        }
        return true;
    }
    private void cheatSearch(String query) {
        setStatus("Buscando trucos…");
        io.execute(() -> {
            List<CheatHit> hits = new ArrayList<>();
            String q = normalizeSearch(query);
            Set<String> seenFiles = new HashSet<>();
            for (File root : dataRoots()) {
                File[] files = new File(root, "Cheats").listFiles(
                    (dir, name) -> name.toLowerCase(Locale.US).endsWith(".ini"));
                if (files == null) continue;
                for (File f : files) {
                    if (!seenFiles.add(f.getName().toLowerCase(Locale.US))) continue;
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(
                            new FileInputStream(f), StandardCharsets.UTF_8))) {
                        String line;
                        int idx = 0;
                        while ((line = br.readLine()) != null) {
                            String t = line.trim();
                            if (t.startsWith("_C0") || t.startsWith("_C1")) {
                                String name = t.length() > 3 ? t.substring(3).trim() : "(sin nombre)";
                                if (matchesSearch(q, name + " " + f.getName())) {
                                    CheatHit hit = new CheatHit();
                                    hit.file = f;
                                    hit.lineIndex = idx;
                                    hit.name = name;
                                    hit.enabled = t.startsWith("_C1");
                                    hits.add(hit);
                                    if (hits.size() >= 200) break;
                                }
                            }
                            idx++;
                        }
                    } catch (Exception ignored) {}
                    if (hits.size() >= 200) break;
                }
            }
            ui(() -> {
                setStatus(hits.size() + " truco(s) encontrados");
                if (hits.isEmpty()) {
                    info("Trucos", "No encontré trucos" + (query.isEmpty() ? " en PSP/Cheats/*.ini."
                        : " para «" + query + "».")
                        + "\n\nDescarga/importa cheats desde el menú de pausa del juego → Cheats, "
                        + "y aquí podrás buscarlos y activarlos sin abrir el juego.");
                    return;
                }
                String[] labels = new String[hits.size()];
                for (int i = 0; i < hits.size(); i++) {
                    CheatHit h = hits.get(i);
                    labels[i] = (h.enabled ? "✅ " : "⛔ ") + h.name + " · " + h.file.getName();
                }
                new Dlg().setTitle("🔎 Trucos (" + hits.size() + ") · toca para activar/desactivar")
                    .setItems(labels, (d, w) -> toggleCheat(hits.get(w), query)).show();
            });
        });
    }
    private void toggleCheat(CheatHit hit, String query) {
        io.execute(() -> {
            try {
                List<String> lines = new ArrayList<>();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(
                        new FileInputStream(hit.file), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) lines.add(line);
                }
                if (hit.lineIndex >= lines.size()) throw new IOException("El archivo cambió; busca otra vez.");
                String line = lines.get(hit.lineIndex);
                String trimmed = line.trim();
                if (!trimmed.startsWith("_C0") && !trimmed.startsWith("_C1")) {
                    throw new IOException("El archivo cambió; busca otra vez.");
                }
                // Respaldo unico antes del primer cambio de Extras.
                File bak = new File(hit.file.getParentFile(), hit.file.getName() + ".bak-orange");
                if (!bak.exists()) OrangeBackup.atomicCopyFile(hit.file, bak);
                boolean next = !hit.enabled;
                lines.set(hit.lineIndex, (next ? "_C1" : "_C0") + trimmed.substring(3));
                StringBuilder joined = new StringBuilder();
                for (String l : lines) joined.append(l).append("\n");
                OrangeBackup.atomicWrite(hit.file, joined.toString().getBytes(StandardCharsets.UTF_8));
                ui(() -> {
                    toast((next ? "Activado: " : "Desactivado: ") + hit.name);
                    cheatSearch(query);
                });
            } catch (Exception e) {
                ui(() -> info("Trucos", "No se pudo cambiar: " + e.getMessage()));
            }
        });
    }
    private void cheatsInfo() {
        setStatus("Revisando cheats y estados…");
        io.execute(() -> {
            StringBuilder sb = new StringBuilder();
            String[][] subs = {{"SAVEDATA", "Partidas guardadas"}, {"PPSSPP_STATE", "Estados guardados"},
                {"Cheats", "Cheats"}, {"TEXTURES", "Texturas HD"}, {"SCREENSHOT", "Capturas y clips"}};
            for (File root : dataRoots()) {
                sb.append(root.getAbsolutePath()).append("\n");
                for (String[] sub : subs) {
                    File[] f = new File(root, sub[0]).listFiles();
                    sb.append("• ").append(sub[1]).append(": ")
                      .append(f == null ? 0 : f.length).append(" elemento(s)\n");
                }
            }
            sb.append("\nCheats: en el juego, menú de pausa → Cheats (actívalos antes en Ajustes → Sistema). "
                + "Los archivos .ini van en PSP/Cheats. Estados: menú de pausa → Guardar/Cargar estado, "
                + "varios espacios por juego. Clip: menú de pausa → Grabar clip 5 s, y en Extras "
                + "lo conviertes a GIF/MP4.");
            String msg = sb.toString();
            ui(() -> { setStatus(""); info("🧩 Cheats y estados", msg); });
        });
    }

    // ---- Capturas y clips GIF/MP4 ----
    private List<File> captureFrameDirs() {
        List<File> dirs = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (File root : dataRoots()) {
            File[] files = new File(root, "SCREENSHOT").listFiles();
            if (files == null) continue;
            for (File f : files) {
                if (f.isDirectory() && f.getName().startsWith("orange-capture-")
                        && seen.add(f.getName())) {
                    dirs.add(f);
                }
            }
        }
        Collections.sort(dirs, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return dirs;
    }
    private List<File> recentScreenshots() {
        List<File> shots = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (File root : dataRoots()) {
            File[] files = new File(root, "SCREENSHOT").listFiles();
            if (files == null) continue;
            for (File f : files) {
                String n = f.getName().toLowerCase(Locale.US);
                if (f.isFile() && (n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png"))
                        && seen.add(f.getName().toLowerCase(Locale.US))) {
                    shots.add(f);
                }
            }
        }
        Collections.sort(shots, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return shots;
    }
    private List<File> framesIn(File dir) {
        File[] files = dir.listFiles((d, name) -> {
            String n = name.toLowerCase(Locale.US);
            return n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png");
        });
        List<File> list = new ArrayList<>();
        if (files != null) Collections.addAll(list, files);
        Collections.sort(list, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        return list;
    }
    private void captures() {
        setStatus("Revisando capturas y clips…");
        io.execute(() -> {
            List<File> clips = captureFrameDirs();
            List<File> shots = recentScreenshots();
            int latestFrames = clips.isEmpty() ? 0 : framesIn(clips.get(0)).size();
            ui(() -> {
                setStatus("Clips: " + clips.size() + " · capturas: " + shots.size());
                List<String> opts = new ArrayList<>();
                List<Runnable> actions = new ArrayList<>();
                if (!clips.isEmpty()) {
                    File latest = clips.get(0);
                    opts.add("🎞 Último clip (" + latestFrames + " fotogramas) → GIF para compartir");
                    actions.add(() -> convertFrames(framesIn(latest), true, 10));
                    opts.add("🎬 Último clip (" + latestFrames + " fotogramas) → MP4 para compartir");
                    actions.add(() -> convertFrames(framesIn(latest), false, 10));
                }
                if (shots.size() >= 2) {
                    int n = Math.min(30, shots.size());
                    List<File> recent = new ArrayList<>(shots.subList(0, n));
                    Collections.reverse(recent); // orden cronologico
                    opts.add("🖼 Últimas " + n + " capturas → GIF (presentación)");
                    actions.add(() -> convertFrames(recent, true, 50));
                    opts.add("🎬 Últimas " + n + " capturas → MP4 (presentación)");
                    actions.add(() -> convertFrames(recent, false, 50));
                }
                if (!shots.isEmpty()) {
                    File latestShot = shots.get(0);
                    opts.add("📤 Compartir última captura");
                    actions.add(() -> shareFile(latestShot, "Compartir captura Orange PSP"));
                }
                opts.add("ℹ Cómo grabar un clip del juego");
                actions.add(() -> info("Clips", "En el juego: menú de pausa → «Grabar clip 5 s "
                    + "(GIF/MP4 en Extras)». Vuelves al juego, se capturan 5 segundos a 10 fps "
                    + "(480×272, sin audio ni controles) y aquí lo conviertes a GIF o MP4 para "
                    + "compartir.\n\nLas presentaciones de capturas usan tus capturas recientes "
                    + "como diapositivas; no son grabación de gameplay."));
                new Dlg().setTitle("🎬 Capturas y clips")
                    .setMessage(clips.isEmpty() && shots.isEmpty()
                        ? "Aún no hay capturas ni clips. Graba uno desde el menú de pausa del juego."
                        : "Clips grabados: " + clips.size() + " · capturas: " + shots.size())
                    .setItems(opts.toArray(new String[0]), (d, w) -> actions.get(w).run()).show();
            });
        });
    }
    private void convertFrames(List<File> frameFiles, boolean gif, int delayCs) {
        if (frameFiles == null || frameFiles.size() < 2) {
            info("Clips", "Hacen falta al menos 2 fotogramas/capturas.");
            return;
        }
        setStatus(gif ? "Creando GIF…" : "Creando MP4…");
        io.execute(() -> {
            List<Bitmap> bitmaps = new ArrayList<>();
            try {
                int maxFrames = Math.min(60, frameFiles.size());
                for (int i = 0; i < maxFrames; i++) {
                    Bitmap bmp = BitmapFactory.decodeFile(frameFiles.get(i).getAbsolutePath());
                    if (bmp == null) continue;
                    int targetW = gif ? 384 : 480;
                    int targetH = gif ? 218 : 272;
                    if (bmp.getWidth() != targetW || bmp.getHeight() != targetH) {
                        Bitmap scaled = Bitmap.createScaledBitmap(bmp, targetW, targetH, true);
                        bmp.recycle();
                        bmp = scaled;
                    }
                    bitmaps.add(bmp);
                }
                if (bitmaps.size() < 2) throw new IOException("No se pudieron leer los fotogramas.");
                File out = new File(getCacheDir(), gif ? "orange-clip.gif" : "orange-clip.mp4");
                if (gif) {
                    OrangeGifEncoder.encode(bitmaps, delayCs, out);
                } else {
                    encodeMp4(bitmaps, delayCs, out);
                }
                incCounter("clips_created");
                ui(() -> {
                    setStatus((gif ? "GIF" : "MP4") + " listo: " + human(out.length()));
                    shareFile(out, gif ? "Compartir GIF Orange PSP" : "Compartir MP4 Orange PSP");
                });
            } catch (Exception e) {
                ui(() -> { setStatus(""); info("Clips", "No se pudo crear: " + e.getMessage()); });
            } finally {
                for (Bitmap b : bitmaps) b.recycle();
            }
        });
    }
    private void encodeMp4(List<Bitmap> frames, int delayCs, File dest) throws Exception {
        int width = frames.get(0).getWidth();
        int height = frames.get(0).getHeight();
        // H.264 pide dimensiones pares.
        if (width % 2 != 0) width--;
        if (height % 2 != 0) height--;
        File tmp = new File(dest.getParentFile(), dest.getName() + ".tmp.mp4");
        MediaFormat format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height);
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        format.setInteger(MediaFormat.KEY_BIT_RATE, 1500000);
        format.setInteger(MediaFormat.KEY_FRAME_RATE, Math.max(1, 100 / Math.max(1, delayCs)));
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
        MediaCodec codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
        MediaMuxer muxer = null;
        Surface surface = null;
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            surface = codec.createInputSurface();
            codec.start();
            muxer = new MediaMuxer(tmp.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int track = -1;
            boolean muxerStarted = false;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long frameDurationUs = delayCs * 10000L;
            for (int i = 0; i < frames.size(); i++) {
                Canvas canvas = surface.lockCanvas(null);
                try {
                    canvas.drawBitmap(frames.get(i), null, new Rect(0, 0, width, height), null);
                } finally {
                    surface.unlockCanvasAndPost(canvas);
                }
                // Drenar salida disponible.
                while (true) {
                    int outIndex = codec.dequeueOutputBuffer(info, 10000);
                    if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = muxer.addTrack(codec.getOutputFormat());
                        muxer.start();
                        muxerStarted = true;
                    } else if (outIndex >= 0) {
                        java.nio.ByteBuffer buffer = codec.getOutputBuffer(outIndex);
                        if (buffer != null && info.size > 0 && muxerStarted
                                && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            buffer.position(info.offset);
                            buffer.limit(info.offset + info.size);
                            muxer.writeSampleData(track, buffer, info);
                        }
                        codec.releaseOutputBuffer(outIndex, false);
                        if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                    } else {
                        break;
                    }
                }
                Thread.sleep(Math.max(1, delayCs * 10L / 2));
            }
            codec.signalEndOfInputStream();
            while (true) {
                int outIndex = codec.dequeueOutputBuffer(info, 10000);
                if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (!muxerStarted) {
                        track = muxer.addTrack(codec.getOutputFormat());
                        muxer.start();
                        muxerStarted = true;
                    }
                } else if (outIndex >= 0) {
                    java.nio.ByteBuffer buffer = codec.getOutputBuffer(outIndex);
                    if (buffer != null && info.size > 0 && muxerStarted
                            && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        buffer.position(info.offset);
                        buffer.limit(info.offset + info.size);
                        muxer.writeSampleData(track, buffer, info);
                    }
                    codec.releaseOutputBuffer(outIndex, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                } else if (outIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    break;
                }
            }
            if (!muxerStarted) throw new IOException("El codificador MP4 no produjo video.");
        } catch (Exception e) {
            tmp.delete();
            throw e;
        } finally {
            try { codec.stop(); } catch (Exception ignored) {}
            codec.release();
            if (surface != null) surface.release();
            if (muxer != null) {
                try { muxer.stop(); } catch (Exception ignored) {}
                muxer.release();
            }
        }
        if (dest.exists()) dest.delete();
        if (!tmp.renameTo(dest)) {
            tmp.delete();
            throw new IOException("No se pudo guardar el MP4.");
        }
    }

    // ---- Colecciones ----
    private JSONArray loadCollections() {
        try {
            return new JSONArray(prefs().getString("collections_json", "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }
    private void saveCollections(JSONArray collections) {
        prefs().edit().putString("collections_json", collections.toString()).apply();
    }
    private void collections() {
        JSONArray collections = loadCollections();
        List<String> labels = new ArrayList<>();
        for (int i = 0; i < collections.length(); i++) {
            JSONObject c = collections.optJSONObject(i);
            if (c == null) continue;
            JSONArray ps = c.optJSONArray("paths");
            labels.add("🗂 " + c.optString("name", "Colección")
                + " · " + (ps == null ? 0 : ps.length()) + " juego(s)");
        }
        Dlg dlg = new Dlg().setTitle("🗂 Colecciones Orange PSP")
            .setMessage("Colecciones propias de Extras (la biblioteca principal sigue con "
                + "sus favoritos). Añade juegos desde la biblioteca o desde cada colección.")
            .setPositiveButton("➕ Nueva colección", (d, w) -> {
                EditText e = input("Nombre de la colección", "", false);
                new Dlg().setTitle("Nueva colección").setView(e)
                    .setPositiveButton("Crear", (d2, w2) -> {
                        String name = e.getText().toString().trim();
                        if (name.isEmpty()) { toast("Escribe un nombre"); return; }
                        try {
                            JSONArray all = loadCollections();
                            JSONObject c = new JSONObject();
                            c.put("name", name);
                            c.put("paths", new JSONArray());
                            all.put(c);
                            saveCollections(all);
                            collections();
                        } catch (Exception ex) { toast(ex.getMessage()); }
                    }).setNegativeButton("Cancelar", null).show();
            })
            .setNegativeButton("Cerrar", null);
        if (!labels.isEmpty()) {
            dlg.setItems(labels.toArray(new String[0]), (d, w) -> collectionMenu(w));
        }
        dlg.show();
    }
    private void collectionMenu(int index) {
        JSONArray collections = loadCollections();
        JSONObject collection = collections.optJSONObject(index);
        if (collection == null) { collections(); return; }
        String name = collection.optString("name", "Colección");
        JSONArray paths = collection.optJSONArray("paths");
        List<File> games = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        if (paths != null) {
            for (int i = 0; i < paths.length(); i++) {
                File f = new File(paths.optString(i));
                games.add(f);
                labels.add((f.isFile() ? "🎮 " : "⚠ no encontrado · ") + f.getName());
            }
        }
        String[] opts = {"➕ Añadir juegos de la biblioteca", "✏ Renombrar", "🗑 Borrar colección"};
        Dlg dlg = new Dlg().setTitle("🗂 " + name)
            .setMessage(games.isEmpty() ? "Vacía todavía. Añade juegos de tu biblioteca."
                : "Toca un juego para jugarlo o quitarlo.")
            .setPositiveButton(opts[0], (d, w) -> addGamesToCollection(index))
            .setNeutralButton(opts[1], (d, w) -> {
                EditText e = input("Nuevo nombre", name, false);
                new Dlg().setTitle("Renombrar colección").setView(e)
                    .setPositiveButton("Guardar", (d2, w2) -> {
                        String n = e.getText().toString().trim();
                        if (n.isEmpty()) return;
                        try {
                            JSONArray all = loadCollections();
                            all.optJSONObject(index).put("name", n);
                            saveCollections(all);
                            collectionMenu(index);
                        } catch (Exception ignored) {}
                    }).setNegativeButton("Cancelar", null).show();
            })
            .setNegativeButton(opts[2], (d, w) -> {
                new Dlg().setTitle("Borrar colección")
                    .setMessage("¿Borrar «" + name + "»? Los juegos no se borran.")
                    .setPositiveButton("Borrar", (d2, w2) -> {
                        JSONArray all = loadCollections();
                        all.remove(index);
                        saveCollections(all);
                        collections();
                    }).setNegativeButton("Cancelar", null).show();
            });
        if (!labels.isEmpty()) {
            dlg.setItems(labels.toArray(new String[0]), (d, w) -> {
                File game = games.get(w);
                String[] gameOpts = {"🎮 Jugar ahora", "➖ Quitar de la colección"};
                new Dlg().setTitle(game.getName())
                    .setItems(gameOpts, (d2, w2) -> {
                        if (w2 == 0) {
                            if (game.isFile()) launch(game);
                            else toast("Ese juego ya no está en esa ruta");
                        } else {
                            JSONArray all = loadCollections();
                            JSONObject c = all.optJSONObject(index);
                            if (c != null) {
                                JSONArray ps = c.optJSONArray("paths");
                                if (ps != null && w < ps.length()) ps.remove(w);
                                saveCollections(all);
                            }
                            collectionMenu(index);
                        }
                    }).show();
            });
        }
        dlg.show();
    }
    private void addGamesToCollection(int index) {
        setStatus("Buscando juegos…");
        io.execute(() -> {
            List<File> games = scanGames();
            ui(() -> {
                setStatus("");
                if (games.isEmpty()) {
                    info("Colecciones", "No encontré juegos en las carpetas típicas.");
                    return;
                }
                String[] labels = new String[games.size()];
                for (int i = 0; i < games.size(); i++) labels[i] = games.get(i).getName();
                new Dlg().setTitle("➕ Añadir a la colección")
                    .setItems(labels, (d, w) -> {
                        addPathToCollection(index, games.get(w));
                        collectionMenu(index);
                    }).show();
            });
        });
    }
    private void addPathToCollection(int index, File game) {
        try {
            JSONArray all = loadCollections();
            JSONObject c = all.optJSONObject(index);
            if (c == null) return;
            JSONArray paths = c.optJSONArray("paths");
            if (paths == null) {
                paths = new JSONArray();
                c.put("paths", paths);
            }
            String path = game.getAbsolutePath();
            for (int i = 0; i < paths.length(); i++) {
                if (paths.optString(i).equals(path)) {
                    toast("Ya estaba en la colección");
                    return;
                }
            }
            paths.put(path);
            saveCollections(all);
            toast("Añadido a " + c.optString("name", "la colección"));
        } catch (Exception e) {
            toast("No se pudo añadir: " + e.getMessage());
        }
    }
    private void addToCollectionDialog(File game) {
        JSONArray collections = loadCollections();
        if (collections.length() == 0) {
            info("Colecciones", "Primero crea una colección en Extras → Colecciones.");
            return;
        }
        String[] labels = new String[collections.length()];
        for (int i = 0; i < collections.length(); i++) {
            labels[i] = "🗂 " + collections.optJSONObject(i).optString("name", "Colección");
        }
        new Dlg().setTitle("Añadir " + game.getName())
            .setItems(labels, (d, w) -> addPathToCollection(w, game)).show();
    }

    // ---- Perfiles C75 por juego ----
    private void c75Profiles() {
        io.execute(() -> {
            List<String> ids = new ArrayList<>(discoveredGameIds());
            ui(() -> {
                Dlg dlg = new Dlg().setTitle("⚡ Perfiles C75 por juego")
                    .setMessage("Ajustes reales por juego en PSP/SYSTEM/<ID>_ppsspp.ini, "
                        + "pensados para un teléfono modesto tipo realme C75. Se guarda copia "
                        + "del ajuste anterior y puedes restaurarlo. Aplica al reiniciar el juego. "
                        + "No promete FPS: cada juego responde distinto.")
                    .setPositiveButton("✏ Escribir un ID", (d, w) -> {
                        EditText e = input("ID del juego, ej. ULUS12345", "", false);
                        new Dlg().setTitle("Perfil C75").setView(e)
                            .setPositiveButton("Seguir", (d2, w2) -> {
                                String id = e.getText().toString().trim().toUpperCase(Locale.US);
                                if (!id.matches("[A-Z]{4}[0-9]{5}")) { toast("ID no válido"); return; }
                                c75ProfileMenu(id);
                            }).setNegativeButton("Cancelar", null).show();
                    })
                    .setNegativeButton("Cerrar", null);
                if (!ids.isEmpty()) {
                    dlg.setItems(ids.toArray(new String[0]), (d, w) -> c75ProfileMenu(ids.get(w)));
                }
                dlg.show();
            });
        });
    }
    private void c75ProfileMenu(String gameId) {
        String[] opts = {
            "🚀 Rendimiento C75 · 1x, auto-frameskip, sin MSAA/aniso",
            "⚖ Equilibrado · 2x, lineal, aniso 2x",
            "✨ Calidad · 3x, aniso 8x, MSAA 2x (puede bajar FPS)",
            "↩ Restaurar ajuste anterior a mi perfil",
            "ℹ Qué escribe exactamente"
        };
        new Dlg().setTitle("⚡ Perfil C75 · " + gameId)
            .setItems(opts, (d, w) -> {
                if (w <= 2) applyC75Profile(gameId, w);
                else if (w == 3) restoreC75Profile(gameId);
                else info("Perfil C75", "Escribe en PSP/SYSTEM/" + gameId + "_ppsspp.ini:\n\n"
                    + "Rendimiento: InternalResolution=1, AutoFrameSkip=True, FrameSkip=0, "
                    + "TextureFiltering=0, AnisotropyLevel=0, MultiSampleLevel=0, "
                    + "TexScalingLevel=1, SkipBufferEffects=False, CPUCore=1, IOTimingMethod=0.\n\n"
                    + "Equilibrado: InternalResolution=2, AutoFrameSkip=False, "
                    + "TextureFiltering=2, AnisotropyLevel=1, MultiSampleLevel=0.\n\n"
                    + "Calidad: InternalResolution=3, TextureFiltering=2, AnisotropyLevel=3, "
                    + "MultiSampleLevel=1.\n\nAntes de aplicar se guarda copia "
                    + "<ID>_ppsspp.ini.orange-bak para restaurar. No toca tus texturas HD "
                    + "ni tus controles.");
            }).show();
    }
    private void applyC75Profile(String gameId, int preset) {
        io.execute(() -> {
            try {
                File ini = new File(pspRoot(), "SYSTEM/" + gameId + "_ppsspp.ini");
                ini.getParentFile().mkdirs();
                File bak = new File(ini.getParentFile(), ini.getName() + ".orange-bak");
                if (ini.isFile() && !bak.exists()) OrangeBackup.atomicCopyFile(ini, bak);
                Map<String, Map<String, String>> values = new LinkedHashMap<>();
                Map<String, String> graphics = new LinkedHashMap<>();
                Map<String, String> cpu = new LinkedHashMap<>();
                if (preset == 0) {
                    graphics.put("InternalResolution", "1");
                    graphics.put("AutoFrameSkip", "True");
                    graphics.put("FrameSkip", "0");
                    graphics.put("TextureFiltering", "0");
                    graphics.put("AnisotropyLevel", "0");
                    graphics.put("MultiSampleLevel", "0");
                    graphics.put("TexScalingLevel", "1");
                    graphics.put("SkipBufferEffects", "False");
                    graphics.put("HardwareTransformDebug", "True");
                    cpu.put("CPUCore", "1");
                    cpu.put("IOTimingMethod", "0");
                    cpu.put("CPUSpeed", "0");
                } else if (preset == 1) {
                    graphics.put("InternalResolution", "2");
                    graphics.put("AutoFrameSkip", "False");
                    graphics.put("FrameSkip", "0");
                    graphics.put("TextureFiltering", "2");
                    graphics.put("AnisotropyLevel", "1");
                    graphics.put("MultiSampleLevel", "0");
                    graphics.put("TexScalingLevel", "1");
                    graphics.put("SkipBufferEffects", "False");
                    cpu.put("CPUCore", "1");
                    cpu.put("IOTimingMethod", "0");
                } else {
                    graphics.put("InternalResolution", "3");
                    graphics.put("AutoFrameSkip", "False");
                    graphics.put("FrameSkip", "0");
                    graphics.put("TextureFiltering", "2");
                    graphics.put("AnisotropyLevel", "3");
                    graphics.put("MultiSampleLevel", "1");
                    graphics.put("TexScalingLevel", "1");
                    graphics.put("SkipBufferEffects", "False");
                    cpu.put("CPUCore", "1");
                }
                values.put("Graphics", graphics);
                values.put("CPU", cpu);
                setIniValues(ini, values);
                prefs().edit().putString("c75_profile_" + gameId,
                    preset == 0 ? "Rendimiento" : preset == 1 ? "Equilibrado" : "Calidad").apply();
                ui(() -> {
                    setStatus("Perfil aplicado a " + gameId);
                    toast("Perfil C75 aplicado a " + gameId + ". Reinicia el juego.");
                });
            } catch (Exception e) {
                ui(() -> info("Perfil C75", "No se pudo aplicar: " + e.getMessage()));
            }
        });
    }
    private void restoreC75Profile(String gameId) {
        io.execute(() -> {
            try {
                File ini = new File(pspRoot(), "SYSTEM/" + gameId + "_ppsspp.ini");
                File bak = new File(ini.getParentFile(), ini.getName() + ".orange-bak");
                if (!bak.isFile()) {
                    ui(() -> info("Perfil C75", "No hay copia anterior guardada para " + gameId + "."));
                    return;
                }
                OrangeBackup.atomicCopyFile(bak, ini);
                ui(() -> toast("Ajuste anterior restaurado para " + gameId + ". Reinicia el juego."));
            } catch (Exception e) {
                ui(() -> info("Perfil C75", "No se pudo restaurar: " + e.getMessage()));
            }
        });
    }
    private void setIniValues(File ini, Map<String, Map<String, String>> values) throws IOException {
        List<String> lines = new ArrayList<>();
        if (ini.isFile()) {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(
                    new FileInputStream(ini), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) lines.add(line);
            }
        }
        for (Map.Entry<String, Map<String, String>> section : values.entrySet()) {
            for (Map.Entry<String, String> kv : section.getValue().entrySet()) {
                boolean inSection = false;
                boolean done = false;
                for (int i = 0; i < lines.size(); i++) {
                    String t = lines.get(i).trim();
                    if (t.startsWith("[")) {
                        if (inSection && !done) {
                            lines.add(i, kv.getKey() + " = " + kv.getValue());
                            done = true;
                            break;
                        }
                        inSection = t.equalsIgnoreCase("[" + section.getKey() + "]");
                    } else if (inSection) {
                        int eq = t.indexOf('=');
                        if (eq > 0 && t.substring(0, eq).trim().equalsIgnoreCase(kv.getKey())) {
                            lines.set(i, kv.getKey() + " = " + kv.getValue());
                            done = true;
                            break;
                        }
                    }
                }
                if (!done) {
                    if (!inSection) lines.add("[" + section.getKey() + "]");
                    lines.add(kv.getKey() + " = " + kv.getValue());
                }
            }
        }
        StringBuilder joined = new StringBuilder();
        for (String l : lines) joined.append(l).append("\n");
        OrangeBackup.atomicWrite(ini, joined.toString().getBytes(StandardCharsets.UTF_8));
    }

    // ---- Temas de Extras ----
    private void themes() {
        String[] names = {"🍊 Orange (de la casa)", "🌌 Azul noche", "🔮 Morado", "🌿 Verde"};
        String[] labels = new String[names.length];
        for (int i = 0; i < names.length; i++) {
            labels[i] = (i == themeIndex ? "✅ " : "") + names[i];
        }
        new Dlg().setTitle("🌈 Tema de Extras")
            .setMessage("Cambia fondo, portada, botones y diálogos de Extras. "
                + "El juego y sus controles no se tocan.")
            .setItems(labels, (d, w) -> {
                prefs().edit().putInt("extras_theme", w).apply();
                recreate();
            }).show();
    }

    // ---- Actualizacion Orange desde GitHub Releases ----
    private int compareVersions(String a, String b) {
        String[] pa = a.replace("v", "").split("\\.");
        String[] pb = b.replace("v", "").split("\\.");
        for (int i = 0; i < Math.max(pa.length, pb.length); i++) {
            int va = i < pa.length ? parseIntSafe(pa[i]) : 0;
            int vb = i < pb.length ? parseIntSafe(pb[i]) : 0;
            if (va != vb) return Integer.compare(va, vb);
        }
        return 0;
    }
    private int parseIntSafe(String s) {
        try { return Integer.parseInt(s.replaceAll("[^0-9]", "")); }
        catch (Exception e) { return 0; }
    }
    private void checkUpdate() {
        setStatus("Buscando actualización Orange PSP…");
        io.execute(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(
                    "https://api.github.com/repos/zakponeck/orange-psp/releases/latest")
                    .openConnection();
                c.setConnectTimeout(20000);
                c.setReadTimeout(30000);
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setRequestProperty("User-Agent", "OrangePSP/" + appVersion());
                int code = c.getResponseCode();
                if (code != 200) throw new IOException("GitHub respondió " + code);
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(
                        c.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (sb.length() + line.length() > 1024 * 1024)
                            throw new IOException("respuesta demasiado grande");
                        sb.append(line);
                    }
                }
                c.disconnect();
                JSONObject json = new JSONObject(sb.toString());
                String tag = json.optString("tag_name", "");
                String latest = tag.startsWith("v") ? tag.substring(1) : tag;
                String current = appVersion();
                ui(() -> {
                    setStatus("");
                    if (latest.isEmpty()) {
                        info("Actualización", "No pude leer la última versión publicada.");
                    } else if (compareVersions(latest, current) > 0) {
                        String apkUrl = "https://github.com/zakponeck/orange-psp/releases/download/v"
                            + latest + "/Orange-PSP-v" + latest + ".apk";
                        new Dlg().setTitle("⬆ Orange PSP v" + latest)
                            .setMessage("Tienes v" + current + " y ya está v" + latest
                                + ". Se descarga el APK de la Release oficial de Orange PSP "
                                + "y se instala encima (misma firma).")
                            .setPositiveButton("Descargar APK", (d, w) -> {
                                try {
                                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl)));
                                } catch (Exception e) {
                                    copyText("Orange PSP", apkUrl);
                                }
                            })
                            .setNeutralButton("Copiar enlace", (d, w) -> copyText("Orange PSP", apkUrl))
                            .setNegativeButton("Ahora no", null).show();
                    } else {
                        info("Actualización", "Ya tienes la última versión: Orange PSP v" + current + ".");
                    }
                });
            } catch (Exception e) {
                ui(() -> { setStatus(""); info("Actualización", "No se pudo comprobar: " + e.getMessage()); });
            }
        });
    }

    @Override protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
        try { if (senderServer != null) senderServer.close(); } catch (Exception ignored) {}
    }
}
