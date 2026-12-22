package org.ppsspp.ppsspp;

// Orange PSP Extras (código propio de zakponeck, GPL-2.0+ como el resto
// del proyecto). El emulador es PPSSPP de Henrik Rydgård y contribuidores,
// bajo GPL-2.0 o posterior; ver LICENSE.TXT y README-ORANGE.md.
// Sin juegos ni BIOS incluidos.
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class OrangeExtrasActivity extends Activity {
    private TextView status;
    private ServerSocket senderServer;
    private String senderPin = "";

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(48, 48, 48, 48);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{Color.rgb(38,18,4), Color.rgb(18,8,3), Color.rgb(64,26,4)});
        root.setBackground(bg);
        scroll.addView(root);
        TextView title = text("🍊 Orange PSP Extras", 26, Color.rgb(255, 140, 0));
        root.addView(title);
        root.addView(text("Biblioteca, multijugador WiFi, respaldo/Sender, cheats y estados.\n"
            + "Emulador PPSSPP (GPL) de Henrik Rydgård y contribuidores. Sin juegos ni BIOS.", 15, Color.WHITE));
        status = text("", 14, Color.rgb(255, 200, 140));
        root.addView(button("🎮 Biblioteca de juegos", v -> library()));
        root.addView(button("👥 Multijugador WiFi (código / IP)", v -> multiplayer()));
        root.addView(button("💾 Respaldo: partidas, estados y cheats (ZIP)", v -> backup(true)));
        root.addView(button("📡 Sender: enviar respaldo por WiFi", v -> sender()));
        root.addView(button("🧩 Cheats y estados: dónde están", v -> cheatsInfo()));
        root.addView(button("🎛 Controles", v -> info("Controles",
            "En Orange PSP: Ajustes → Controles. Ahí mueves y redimensionas los botones "
            + "táctiles, remapeas mando Bluetooth/USB (ShanWan, Terios, Xbox, PlayStation) "
            + "y activas turbo. Los estados se guardan en el menú de pausa del juego.")));
        root.addView(button("ℹ Créditos y licencia", v -> info("Créditos",
            "Orange PSP creado por zakponeck (vargvikernes05@gmail.com).\n\n"
            + "Usa PPSSPP, emulador PSP libre de Henrik Rydgård y contribuidores, "
            + "licencia GPL-2.0 o posterior. Código fuente completo en "
            + "github.com/zakponeck/orange-psp. No incluye juegos ni BIOS; usa tus copias.")));
        root.addView(status);
        setContentView(scroll);
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        t.setPadding(0, 12, 0, 12);
        return t;
    }
    private Button button(String s, View.OnClickListener l) {
        Button btn = new Button(this);
        btn.setText(s); btn.setTextSize(17); btn.setAllCaps(false);
        btn.setTextColor(Color.rgb(255,247,237)); btn.setGravity(android.view.Gravity.CENTER_VERTICAL);
        btn.setPadding(44, 28, 44, 28); btn.setElevation(10f);
        GradientDrawable card = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            new int[]{Color.rgb(124,45,18), Color.rgb(194,65,12), Color.rgb(249,115,22)});
        card.setCornerRadius(36f); card.setStroke(2, Color.rgb(253,186,116));
        btn.setBackground(card);
        btn.setMinHeight(140); btn.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 10, 0, 10); btn.setLayoutParams(lp);
        return btn;
    }
    private void info(String title, String msg) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(msg)
            .setPositiveButton("OK", null).show();
    }

    // ---- Biblioteca: busca ISO/CSO/CHD/PBP en carpetas típicas ----
    private void library() {
        status.setText("Buscando juegos…");
        new Thread(() -> {
            List<File> games = new ArrayList<>();
            File ext = Environment.getExternalStorageDirectory();
            String[] dirs = {"PSP/ISO", "PSP/GAME", "ISO", "Download", "Downloads", "Games", "PSP"};
            for (String d : dirs) scan(new File(ext, d), games, 2);
            Collections.sort(games, (a, b2) -> a.getName().compareToIgnoreCase(b2.getName()));
            runOnUiThread(() -> {
                if (games.isEmpty()) {
                    status.setText("");
                    info("Biblioteca", "No encontré juegos en PSP/ISO, ISO, Download o Games.\n\n"
                        + "Abre Orange PSP y elige tu carpeta de juegos: quedan con carátula "
                        + "en su biblioteca. Formatos: ISO, CSO, CHD, PBP.");
                    return;
                }
                String[] names = new String[games.size()];
                for (int i = 0; i < games.size(); i++)
                    names[i] = games.get(i).getName() + "  (" + (games.get(i).length() / 1048576) + " MB)";
                status.setText(games.size() + " juego(s) encontrados");
                new AlertDialog.Builder(this).setTitle("🎮 Biblioteca Orange PSP")
                    .setItems(names, (d, which) -> launch(games.get(which))).show();
            });
        }).start();
    }
    private void scan(File dir, List<File> out, int depth) {
        if (dir == null || depth < 0) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) scan(f, out, depth - 1);
            else {
                String n = f.getName().toLowerCase();
                if (n.endsWith(".iso") || n.endsWith(".cso") || n.endsWith(".chd") || n.endsWith(".pbp"))
                    if (!out.contains(f)) out.add(f);
            }
        }
    }
    private void launch(File game) {
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setClassName(this, "org.ppsspp.ppsspp.PpssppActivity");
        i.setData(Uri.fromFile(game));
        try { startActivity(i); }
        catch (Exception e) { Toast.makeText(this, "No se pudo abrir: " + e.getMessage(), Toast.LENGTH_LONG).show(); }
    }

    // ---- Multijugador: código de sala + IP local para adhoc PPSSPP ----
    private void multiplayer() {
        String ip = localIp();
        String code = "OPSP-" + (100000 + new Random().nextInt(900000));
        String msg = "Código de sala: " + code + "\nTu IP en este WiFi: " + ip + "\n\n"
            + "Mismo WiFi (fácil):\n"
            + "1) Ambos abren el mismo juego en Orange PSP.\n"
            + "2) Ajustes → Red → activa «Habilitar red / WLAN» y «Multijugador adhoc».\n"
            + "3) El anfitrión deja el servidor adhoc en automático; el invitado escribe "
            + "la IP del anfitrión (" + ip + ") en «IP del servidor adhoc».\n"
            + "4) Dentro del juego eligen multijugador adhoc. Compartan el código de sala "
            + "para saber que es su partida.\n\n"
            + "Internet: usa una VPN tipo Tailscale en ambos teléfonos y la IP VPN del "
            + "anfitrión; sin VPN hace falta reenviar puertos en el router y puede fallar con CGNAT.\n\n"
            + "Nota honesta: el multijugador es el adhoc de PPSSPP; no todos los juegos lo soportan igual.";
        new AlertDialog.Builder(this).setTitle("👥 Multijugador WiFi").setMessage(msg)
            .setPositiveButton("Copiar código e IP", (d, w) -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("Orange PSP", code + " IP " + ip));
                Toast.makeText(this, "Copiado", Toast.LENGTH_SHORT).show();
            }).setNegativeButton("Cerrar", null).show();
    }
    private String localIp() {
        try {
            Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
            while (ifs.hasMoreElements()) {
                Enumeration<InetAddress> addrs = ifs.nextElement().getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (!a.isLoopbackAddress() && a instanceof Inet4Address) return a.getHostAddress();
                }
            }
        } catch (Exception ignored) {}
        return "sin WiFi";
    }

    // ---- Respaldo / sync: ZIP de SAVEDATA, estados y cheats ----
    private List<File> dataRoots() {
        List<File> roots = new ArrayList<>();
        File extFiles = getExternalFilesDir(null);
        if (extFiles != null) roots.add(new File(extFiles, "PSP"));
        roots.add(new File(Environment.getExternalStorageDirectory(), "PSP"));
        return roots;
    }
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
            zos.putNextEntry(new ZipEntry(prefix + "/" + f.getName()));
            try (FileInputStream in = new FileInputStream(f)) {
                int n; while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
            }
            zos.closeEntry(); count++;
        }
        return count;
    }
    private void backup(boolean share) {
        status.setText("Creando respaldo…");
        new Thread(() -> {
            try {
                File zip = makeBackup();
                runOnUiThread(() -> {
                    status.setText("Respaldo listo: " + (zip.length() / 1024) + " KB");
                    if (share) {
                        Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", zip);
                        Intent i = new Intent(Intent.ACTION_SEND);
                        i.setType("application/zip");
                        i.putExtra(Intent.EXTRA_STREAM, uri);
                        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(Intent.createChooser(i, "Enviar respaldo Orange PSP"));
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> { status.setText(""); info("Respaldo", e.getMessage()); });
            }
        }).start();
    }

    // ---- Sender: servidor HTTP local con PIN en la ruta ----
    private void sender() {
        if (senderServer != null && !senderServer.isClosed()) {
            info("Sender", "Ya está activo:\nhttp://" + localIp() + ":8765/" + senderPin
                + "/orange-psp-respaldo.zip\n\nÁbrelo en el otro teléfono/PC del mismo WiFi.");
            return;
        }
        status.setText("Preparando Sender…");
        new Thread(() -> {
            try {
                File zip = makeBackup();
                senderPin = String.valueOf(1000 + new Random().nextInt(9000));
                senderServer = new ServerSocket(8765);
                runOnUiThread(() -> status.setText("📡 Sender activo. En el otro equipo abre:\nhttp://"
                    + localIp() + ":8765/" + senderPin + "/orange-psp-respaldo.zip"));
                while (!senderServer.isClosed()) {
                    Socket s = senderServer.accept();
                    new Thread(() -> serve(s, zip)).start();
                }
            } catch (Exception e) {
                runOnUiThread(() -> { status.setText(""); info("Sender", String.valueOf(e.getMessage())); });
            }
        }).start();
    }
    private void serve(Socket s, File zip) {
        try {
            byte[] req = new byte[4096];
            int n = s.getInputStream().read(req);
            String line = n > 0 ? new String(req, 0, n) : "";
            OutputStream out = s.getOutputStream();
            if (line.contains("/" + senderPin + "/")) {
                out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/zip\r\nContent-Length: "
                    + zip.length() + "\r\nContent-Disposition: attachment; filename=orange-psp-respaldo.zip\r\n\r\n")
                    .getBytes("UTF-8"));
                try (FileInputStream in = new FileInputStream(zip)) {
                    byte[] buf = new byte[65536]; int r;
                    while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
                }
            } else {
                out.write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\n\r\n".getBytes("UTF-8"));
            }
            out.flush(); s.close();
        } catch (Exception ignored) {}
    }

    private void cheatsInfo() {
        StringBuilder sb = new StringBuilder();
        for (File root : dataRoots()) {
            sb.append(root.getAbsolutePath()).append("\n");
            for (String s : new String[]{"SAVEDATA", "PPSSPP_STATE", "Cheats"}) {
                File d = new File(root, s);
                File[] f = d.listFiles();
                sb.append("• ").append(s).append(": ").append(f == null ? 0 : f.length).append(" elemento(s)\n");
            }
        }
        sb.append("\nCheats: en el juego, menú de pausa → Cheats (actívalos antes en Ajustes → Sistema). "
            + "Los archivos .ini van en PSP/Cheats. Estados: menú de pausa → Guardar/Cargar estado, "
            + "varios espacios por juego.");
        info("🧩 Cheats y estados", sb.toString());
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        try { if (senderServer != null) senderServer.close(); } catch (Exception ignored) {}
    }
}
