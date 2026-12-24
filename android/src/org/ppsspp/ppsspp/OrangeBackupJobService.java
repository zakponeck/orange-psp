package org.ppsspp.ppsspp;

// Orange PSP (zakponeck, GPL-2.0+): respaldo local automatico con
// JobScheduler. Android puede diferirlo segun bateria/red; no promete
// hora exacta. WebDAV automatico solo si el usuario lo activo en
// Extras (clave cifrada con Android Keystore).
import android.app.job.JobParameters;
import android.app.job.JobService;
import android.content.SharedPreferences;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class OrangeBackupJobService extends JobService {
    private Thread worker;
    private volatile boolean stopped;

    @Override public boolean onStartJob(JobParameters params) {
        stopped = false;
        worker = new Thread(() -> {
            SharedPreferences prefs = getSharedPreferences("orange_extras", MODE_PRIVATE);
            String result;
            boolean ok = false;
            try {
                File zip = OrangeBackup.makeBackup(this);
                File version = OrangeBackup.saveVersionedCopy(this, zip);
                int keep = prefs.getInt("auto_backup_keep", 5);
                OrangeBackup.pruneVersions(this, keep);
                result = "OK · " + version.getName();
                ok = true;
                if (prefs.getBoolean("auto_webdav", false)) {
                    String base = prefs.getString("webdav_url", "");
                    String user = prefs.getString("webdav_user", "");
                    String pass = OrangeBackup.loadWebDavPassword(this);
                    if (!base.isEmpty() && !pass.isEmpty()) {
                        OrangeBackup.webDavUpload(
                            OrangeBackup.normalizeWebDavBase(base), user, pass, zip);
                        result += " · subido a WebDAV";
                    } else {
                        result += " · WebDAV auto sin clave guardada";
                    }
                }
            } catch (Exception e) {
                result = "Fallo: " + e.getMessage();
            }
            String stamp = new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US).format(new Date());
            prefs.edit()
                .putString("auto_backup_last", stamp)
                .putString("auto_backup_result", result)
                .putInt("backups_made", prefs.getInt("backups_made", 0) + (ok ? 1 : 0))
                .apply();
            if (!stopped) jobFinished(params, false);
        }, "orange-auto-backup");
        worker.setDaemon(true);
        worker.start();
        return true; // trabajo en hilo propio
    }

    @Override public boolean onStopJob(JobParameters params) {
        stopped = true;
        return true; // reintentar cuando Android pueda
    }
}
