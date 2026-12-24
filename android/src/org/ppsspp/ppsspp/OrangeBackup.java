package org.ppsspp.ppsspp;

// Orange PSP (zakponeck, GPL-2.0+): respaldo/restauracion atomicos,
// WebDAV y clave cifrada opcional para el respaldo automatico.
// Sin juegos ni BIOS.
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;
import android.os.StatFs;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class OrangeBackup {
    private OrangeBackup() {}

    static final int MAX_ZIP_ENTRIES = 30000;
    static final long MAX_ZIP_BYTES = 8L * 1024 * 1024 * 1024;

    static List<File> dataRoots(Context ctx) {
        List<File> roots = new ArrayList<>();
        File extFiles = ctx.getExternalFilesDir(null);
        if (extFiles != null) roots.add(new File(extFiles, "PSP"));
        roots.add(new File(Environment.getExternalStorageDirectory(), "PSP"));
        return roots;
    }

    static File pspRoot(Context ctx) {
        for (File r : dataRoots(ctx)) if (r.isDirectory()) return r;
        File r = dataRoots(ctx).get(0);
        r.mkdirs();
        return r;
    }

    static File appFilesDir(Context ctx) {
        File d = ctx.getExternalFilesDir(null);
        return d != null ? d : ctx.getFilesDir();
    }

    static File versionsDir(Context ctx) {
        File d = new File(appFilesDir(ctx), "OrangeBackups");
        d.mkdirs();
        return d;
    }

    // ---- Escritura atomica: temporal hermano + renombrado ----
    // Si algo falla a mitad, el archivo anterior queda intacto.
    static void atomicCopy(InputStream in, File dest) throws IOException {
        File parent = dest.getAbsoluteFile().getParentFile();
        if (parent != null) parent.mkdirs();
        File tmp = new File(parent, dest.getName() + ".tmp-" + UUID.randomUUID());
        try {
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                out.flush();
                out.getFD().sync();
            }
            replace(tmp, dest);
        } catch (IOException | RuntimeException e) {
            tmp.delete();
            throw e;
        }
    }

    static void atomicCopyFile(File src, File dest) throws IOException {
        try (FileInputStream in = new FileInputStream(src)) {
            atomicCopy(in, dest);
        }
    }

    static void atomicWrite(File dest, byte[] data) throws IOException {
        File parent = dest.getAbsoluteFile().getParentFile();
        if (parent != null) parent.mkdirs();
        File tmp = new File(parent, dest.getName() + ".tmp-" + UUID.randomUUID());
        try {
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(data);
                out.flush();
                out.getFD().sync();
            }
            replace(tmp, dest);
        } catch (IOException | RuntimeException e) {
            tmp.delete();
            throw e;
        }
    }

    private static void replace(File tmp, File dest) throws IOException {
        if (tmp.renameTo(dest)) return;
        // Algunos sistemas de archivos no renombran sobre un existente:
        // apartar el anterior, renombrar y restaurar si falla.
        File old = new File(dest.getParentFile(), dest.getName() + ".old-" + UUID.randomUUID());
        boolean hadOld = dest.exists();
        if (hadOld && !dest.renameTo(old)) {
            throw new IOException("No se pudo reemplazar " + dest.getName());
        }
        if (!tmp.renameTo(dest)) {
            if (hadOld) old.renameTo(dest);
            throw new IOException("No se pudo guardar " + dest.getName());
        }
        if (hadOld) old.delete();
    }

    // ---- Respaldo ----
    static File makeBackup(Context ctx) throws IOException {
        File cache = ctx.getCacheDir();
        cache.mkdirs();
        File tmp = new File(cache, "orange-psp-respaldo.tmp-" + UUID.randomUUID() + ".zip");
        int count = 0;
        Set<String> seenEntries = new HashSet<>();
        try {
            try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(tmp))) {
                // Compresion rapida: casi todo ya viene comprimido y en un
                // telefono modesto esto tarda mucho menos.
                zos.setLevel(Deflater.BEST_SPEED);
                String[] subs = {"SAVEDATA", "PPSSPP_STATE", "Cheats", "TEXTURES"};
                for (File root : dataRoots(ctx)) {
                    for (String s : subs) {
                        count += zipDir(zos, new File(root, s), s, seenEntries, new HashSet<>());
                    }
                    // Ajustes por juego (activacion de texturas, perfiles):
                    // solo *_ppsspp.ini, nunca el ppsspp.ini general.
                    File[] inis = new File(root, "SYSTEM").listFiles(
                        (dir, name) -> name.toLowerCase(Locale.US).endsWith("_ppsspp.ini"));
                    if (inis != null) {
                        for (File ini : inis) {
                            if (ini.isFile()) count += zipFile(zos, ini, "SYSTEM/" + ini.getName(), seenEntries);
                        }
                    }
                }
            }
            if (count == 0) {
                throw new IOException("Aun no hay partidas/estados/cheats que respaldar. Juega primero.");
            }
            File dest = new File(cache, "orange-psp-respaldo.zip");
            replace(tmp, dest);
            return dest;
        } catch (IOException | RuntimeException e) {
            tmp.delete();
            throw e;
        }
    }

    private static int zipFile(ZipOutputStream zos, File f, String entryName,
            Set<String> seenEntries) throws IOException {
        String lower = f.getName().toLowerCase(Locale.US);
        if (lower.endsWith(".tmp") || lower.endsWith(".part") || lower.contains(".tmp-")) return 0;
        if (!seenEntries.add(entryName)) return 0; // misma ruta en dos raices: gana la primera
        byte[] buf = new byte[65536];
        zos.putNextEntry(new ZipEntry(entryName));
        try (FileInputStream in = new FileInputStream(f)) {
            int n;
            while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
        } finally {
            zos.closeEntry();
        }
        return 1;
    }

    private static int zipDir(ZipOutputStream zos, File dir, String prefix,
            Set<String> seenEntries, Set<String> visitedDirs) throws IOException {
        if (dir == null) return 0;
        String canonical;
        try { canonical = dir.getCanonicalPath(); }
        catch (IOException e) { canonical = dir.getAbsolutePath(); }
        if (!visitedDirs.add(canonical)) return 0; // ciclo por enlace: no seguir
        File[] files = dir.listFiles();
        if (files == null) return 0;
        Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        int count = 0;
        for (File f : files) {
            if (f.isDirectory()) {
                count += zipDir(zos, f, prefix + "/" + f.getName(), seenEntries, visitedDirs);
            } else if (f.isFile()) {
                count += zipFile(zos, f, prefix + "/" + f.getName(), seenEntries);
            }
        }
        return count;
    }

    static File saveVersionedCopy(Context ctx, File zip) throws IOException {
        String ts = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(new Date());
        File dest = new File(versionsDir(ctx), "orange-psp-" + ts + ".zip");
        for (int i = 2; dest.exists() && i < 100; i++) {
            dest = new File(versionsDir(ctx), "orange-psp-" + ts + "-" + i + ".zip");
        }
        atomicCopyFile(zip, dest);
        return dest;
    }

    static int pruneVersions(Context ctx, int keep) {
        if (keep <= 0) return 0;
        File[] files = versionsDir(ctx).listFiles((dir, name) -> name.endsWith(".zip"));
        if (files == null || files.length <= keep) return 0;
        List<File> list = new ArrayList<>(Arrays.asList(files));
        Collections.sort(list, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        int deleted = 0;
        for (int i = keep; i < list.size(); i++) {
            if (list.get(i).delete()) deleted++;
        }
        return deleted;
    }

    // ---- Extraccion segura a staging + fusion con rollback ----
    // Nunca se escribe directo sobre el destino: si el ZIP falla a mitad
    // o la fusion falla, lo anterior queda como estaba.
    static int extractZipAtomic(Context ctx, File zip, File destRoot, String stripPrefix)
            throws IOException {
        File staging = new File(ctx.getCacheDir(), "orange-stage-" + UUID.randomUUID());
        staging.mkdirs();
        try {
            int count = unzipTo(zip, staging, stripPrefix, null);
            if (count == 0) throw new IOException("El ZIP estaba vacio o no traia archivos validos.");
            mergeWithRollback(staging, destRoot);
            return count;
        } finally {
            deleteTree(staging);
        }
    }

    static int restore(Context ctx, File zip) throws IOException {
        File staging = new File(ctx.getCacheDir(), "orange-restore-" + UUID.randomUUID());
        staging.mkdirs();
        try {
            int count = unzipTo(zip, staging, null, OrangeBackup::normalizeRestoreEntry);
            if (count == 0) {
                throw new IOException("Ese ZIP no trae partidas/estados/cheats/texturas de Orange PSP.");
            }
            mergeWithRollback(staging, pspRoot(ctx));
            return count;
        } finally {
            deleteTree(staging);
        }
    }

    private interface EntryNormalizer {
        String normalize(String name);
    }

    // Acepta carpeta envolvente: PSP/SAVEDATA/..., respaldo/SAVEDATA/...,
    // y ajustes por juego SYSTEM/<ID>_ppsspp.ini (no el general).
    private static String normalizeRestoreEntry(String name) {
        String[] parts = name.split("/");
        for (int i = 0; i < parts.length; i++) {
            String top = parts[i];
            if (top.equals("SAVEDATA") || top.equals("PPSSPP_STATE")
                    || top.equals("Cheats") || top.equals("TEXTURES")) {
                return String.join("/", Arrays.copyOfRange(parts, i, parts.length));
            }
            if (top.equals("SYSTEM") && i + 1 < parts.length
                    && parts[i + 1].toLowerCase(Locale.US).endsWith("_ppsspp.ini")
                    && parts.length == i + 2) {
                return "SYSTEM/" + parts[i + 1];
            }
        }
        return null;
    }

    private static int unzipTo(File zip, File staging, String stripPrefix,
            EntryNormalizer normalizer) throws IOException {
        String base = staging.getCanonicalPath();
        long free = freeBytes(staging);
        long limit = Math.min(MAX_ZIP_BYTES, free > 0 ? (long) (free * 0.9) : MAX_ZIP_BYTES);
        long total = 0;
        int entries = 0;
        int count = 0;
        byte[] buf = new byte[65536];
        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zip))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (++entries > MAX_ZIP_ENTRIES) {
                    throw new IOException("ZIP con demasiados archivos (" + MAX_ZIP_ENTRIES + "+).");
                }
                String name = entry.getName().replace('\\', '/');
                while (name.startsWith("/")) name = name.substring(1);
                if (stripPrefix != null && !stripPrefix.isEmpty()) {
                    if (!name.equals(stripPrefix) && !name.startsWith(stripPrefix + "/")) continue;
                    name = name.length() > stripPrefix.length()
                        ? name.substring(stripPrefix.length() + 1) : "";
                    if (name.isEmpty()) continue;
                }
                if (normalizer != null) {
                    name = normalizer.normalize(name);
                    if (name == null || name.isEmpty()) continue;
                }
                if (name.contains("..")) {
                    // La comprobacion canonica de abajo manda; esto solo
                    // corta nombres obviamente inseguros antes de escribir.
                    String[] parts = name.split("/");
                    boolean bad = false;
                    for (String part : parts) if (part.equals("..")) bad = true;
                    if (bad) throw new IOException("ZIP con ruta insegura: " + entry.getName());
                }
                File dest = new File(staging, name);
                String canonical = dest.getCanonicalPath();
                if (!canonical.equals(base) && !canonical.startsWith(base + File.separator)) {
                    throw new IOException("ZIP con ruta insegura: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    dest.mkdirs();
                    continue;
                }
                File parent = dest.getParentFile();
                if (parent != null) parent.mkdirs();
                try (FileOutputStream out = new FileOutputStream(dest)) {
                    int n;
                    while ((n = zis.read(buf)) > 0) {
                        total += n;
                        if (total > limit) {
                            throw new IOException("ZIP demasiado grande al descomprimir ("
                                + (limit / 1048576) + " MB maximo con el espacio libre).");
                        }
                        out.write(buf, 0, n);
                    }
                }
                count++;
            }
        }
        return count;
    }

    private static long freeBytes(File dir) {
        try {
            StatFs fs = new StatFs(dir.getAbsolutePath());
            return fs.getAvailableBytes();
        } catch (Exception e) {
            return -1;
        }
    }

    private static void mergeWithRollback(File staging, File destRoot) throws IOException {
        destRoot.mkdirs();
        List<File> files = new ArrayList<>();
        collectFiles(staging, files);
        File rollback = new File(staging.getParentFile(), "orange-rollback-" + UUID.randomUUID());
        rollback.mkdirs();
        List<File> created = new ArrayList<>();
        List<File[]> overwritten = new ArrayList<>(); // [destino, copia anterior]
        try {
            for (File src : files) {
                String rel = staging.toPath().relativize(src.toPath()).toString();
                File dest = new File(destRoot, rel);
                if (dest.exists()) {
                    File saved = new File(rollback, rel);
                    atomicCopyFile(dest, saved);
                    overwritten.add(new File[]{dest, saved});
                } else {
                    created.add(dest);
                }
                atomicCopyFile(src, dest);
            }
        } catch (IOException | RuntimeException e) {
            // Deshacer: borrar creados y restaurar sobrescritos.
            for (File f : created) f.delete();
            for (File[] pair : overwritten) {
                try { atomicCopyFile(pair[1], pair[0]); } catch (Exception ignored) {}
            }
            throw e;
        } finally {
            deleteTree(rollback);
        }
    }

    private static void collectFiles(File dir, List<File> out) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) collectFiles(f, out);
            else if (f.isFile()) out.add(f);
        }
    }

    static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] files = f.listFiles();
        if (files != null) for (File child : files) deleteTree(child);
        f.delete();
    }

    // ---- WebDAV ----
    static String normalizeWebDavBase(String raw) throws IOException {
        String base = raw == null ? "" : raw.trim().replace(" ", "%20");
        URL url;
        try {
            url = new URL(base);
        } catch (Exception e) {
            throw new IOException("URL WebDAV no valida. Ejemplo: https://tu-nube/remote.php/dav/files/usuario/OrangePSP/");
        }
        String protocol = url.getProtocol().toLowerCase(Locale.US);
        if (!protocol.equals("https") && !protocol.equals("http")) {
            throw new IOException("La URL WebDAV debe empezar por https:// (o http:// en red local).");
        }
        if (url.getHost() == null || url.getHost().isEmpty()) {
            throw new IOException("La URL WebDAV no trae servidor.");
        }
        if (!base.endsWith("/")) base += "/";
        return base;
    }

    static boolean isPlainHttpNonLocal(String base) {
        try {
            URL url = new URL(base);
            if (!url.getProtocol().equalsIgnoreCase("http")) return false;
            String host = url.getHost().toLowerCase(Locale.US);
            return !(host.equals("localhost") || host.startsWith("192.168.")
                || host.startsWith("10.") || host.startsWith("172.16.")
                || host.startsWith("172.17.") || host.startsWith("172.18.")
                || host.startsWith("172.19.") || host.startsWith("172.2")
                || host.startsWith("172.30.") || host.startsWith("172.31.")
                || host.startsWith("100."));
        } catch (Exception e) {
            return false;
        }
    }

    private static String authHeader(String user, String pass) {
        return "Basic " + Base64.encodeToString(
            (user + ":" + pass).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
    }

    static void webDavUpload(String base, String user, String pass, File zip) throws IOException {
        String target = base + "orange-psp-respaldo.zip";
        // Crear la carpeta remota si no existe (MKCOL; 405 = ya existe).
        try {
            HttpURLConnection mk = (HttpURLConnection) new URL(base).openConnection();
            mk.setRequestMethod("MKCOL");
            mk.setConnectTimeout(20000);
            mk.setReadTimeout(60000);
            mk.setRequestProperty("Authorization", authHeader(user, pass));
            mk.getResponseCode();
            mk.disconnect();
        } catch (Exception ignored) {
            // Si MKCOL no esta permitido, el PUT dira el error real.
        }
        HttpURLConnection c = (HttpURLConnection) new URL(target).openConnection();
        c.setRequestMethod("PUT");
        c.setDoOutput(true);
        c.setConnectTimeout(20000);
        c.setReadTimeout(180000);
        c.setRequestProperty("Authorization", authHeader(user, pass));
        c.setRequestProperty("Content-Type", "application/zip");
        c.setFixedLengthStreamingMode(zip.length());
        try (FileInputStream in = new FileInputStream(zip);
             OutputStream out = c.getOutputStream()) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        int code = c.getResponseCode();
        c.disconnect();
        if (code < 200 || code >= 300) {
            throw new IOException("El servidor WebDAV respondio " + code + ". Revisa URL, usuario y clave.");
        }
    }

    static File webDavDownload(Context ctx, String base, String user, String pass) throws IOException {
        String target = base + "orange-psp-respaldo.zip";
        HttpURLConnection c = (HttpURLConnection) new URL(target).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(180000);
        c.setRequestProperty("Authorization", authHeader(user, pass));
        int code = c.getResponseCode();
        if (code != 200) {
            c.disconnect();
            throw new IOException("El servidor WebDAV respondio " + code
                + ". Ya subiste un respaldo a esa carpeta?");
        }
        File tmp = new File(ctx.getCacheDir(), "webdav-respaldo.zip");
        try (InputStream in = c.getInputStream()) {
            atomicCopy(in, tmp);
        } finally {
            c.disconnect();
        }
        return tmp;
    }

    // ---- Clave WebDAV cifrada (solo si el usuario activa auto-WebDAV) ----
    // AES-GCM con llave en Android Keystore: la clave nunca queda en claro.
    private static final String KEY_ALIAS = "orange-psp-webdav";

    private static SecretKey keyStoreKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KEY_ALIAS)) {
            return (SecretKey) ks.getKey(KEY_ALIAS, null);
        }
        KeyGenerator gen = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build());
        return gen.generateKey();
    }

    static void saveWebDavPassword(Context ctx, String pass) throws Exception {
        SharedPreferences prefs = ctx.getSharedPreferences("orange_extras", Context.MODE_PRIVATE);
        if (pass == null || pass.isEmpty()) {
            prefs.edit().remove("webdav_pass_enc").remove("webdav_pass_iv").apply();
            return;
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, keyStoreKey());
        byte[] enc = cipher.doFinal(pass.getBytes(StandardCharsets.UTF_8));
        prefs.edit()
            .putString("webdav_pass_enc", Base64.encodeToString(enc, Base64.NO_WRAP))
            .putString("webdav_pass_iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
            .apply();
    }

    static String loadWebDavPassword(Context ctx) {
        try {
            SharedPreferences prefs = ctx.getSharedPreferences("orange_extras", Context.MODE_PRIVATE);
            String enc = prefs.getString("webdav_pass_enc", "");
            String iv = prefs.getString("webdav_pass_iv", "");
            if (enc.isEmpty() || iv.isEmpty()) return "";
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, keyStoreKey(),
                new GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)));
            return new String(cipher.doFinal(Base64.decode(enc, Base64.NO_WRAP)),
                StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }
}
