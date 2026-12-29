package io.github.duxanator.whocalls;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Settings;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.net.ssl.HttpsURLConnection;

final class Updates {
    private static final String REPO = "DUXANATOR/who-calls-android";
    private static final String LATEST = "https://api.github.com/repos/" + REPO + "/releases/latest";
    private static final String PAGE = "https://github.com/" + REPO + "/releases/latest";
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    static final int PERMISSION = 91;
    private final MainActivity screen;
    private AlertDialog dialog;
    private boolean started, checking, manual, skipStart;
    private volatile int generation;
    private Release pending;
    record Release(String version, String url, String digest, long bytes) {}

    Updates(MainActivity activity) { screen = activity; }

    void start() {
        started = true;
        if (skipStart || pending != null) { skipStart=false; return; }
        check(false);
    }

    void stop() {
        started = false;
        generation++;
        checking = false;
        if (dialog != null) dialog.dismiss();
    }

    private boolean active(int id) {
        return started && generation == id && !screen.isFinishing() && !screen.isDestroyed();
    }

    void manual() {
        toast("Проверяю обновления…");
        if (checking) manual = true;
        else check(true);
    }

    private void check(boolean user) {
        int id = ++generation;
        checking = true;
        manual = user;
        IO.execute(() -> {
            try {
                ByteArrayOutputStream data = new ByteArrayOutputStream();
                fetch(LATEST,data,512*1024,id);
                Release release = parse(new JSONObject(data.toString("UTF-8")),BuildConfig.VERSION_NAME);
                if (release == null) UpdateFile.file(screen).delete();
                screen.runOnUiThread(() -> {
                    if (!active(id)) return;
                    checking=false;
                    if (release != null) offer(release);
                    else if (manual) toast("Установлена последняя версия");
                });
            } catch (Exception failure) {
                screen.runOnUiThread(() -> {
                    if (!active(id)) return;
                    checking=false;
                    if (manual) error("Не удалось проверить обновления. Проверьте подключение к интернету.");
                });
            }
        });
    }

    static boolean newer(String version,String current) {
        if (!version.matches("[0-9]{1,8}(\\.[0-9]{1,8}){2}")) return false;
        String[] a=version.split("\\."), b=current.split("\\.");
        for (int i=0;i<3;i++) {
            int diff=Integer.parseInt(a[i])-Integer.parseInt(b[i]);
            if (diff!=0) return diff>0;
        }
        return false;
    }

    static Release parse(JSONObject info,String current) throws Exception {
        if (info.optBoolean("draft") || info.optBoolean("prerelease")) return null;
        String tag=info.getString("tag_name");
        String v=tag.startsWith("v") ? tag.substring(1) : tag;
        if (!newer(v,current)) return null;
        JSONArray assets=info.getJSONArray("assets");
        for (int i=0;i<assets.length();i++) {
            JSONObject a=assets.getJSONObject(i);
            if (!"KtoZvonit.apk".equals(a.getString("name"))) continue;
            long bytes=a.getLong("size");
            String digest=a.getString("digest");
            if (bytes<=0 || bytes>64L*1024*1024 || !digest.matches("sha256:[0-9a-f]{64}"))
                throw new IOException("Invalid asset");
            return new Release(v,"https://github.com/"+REPO+"/releases/download/"+tag+"/KtoZvonit.apk",
                    digest.substring(7),bytes);
        }
        throw new IOException("Missing APK");
    }

    private void fetch(String url,OutputStream output,long limit,int id) throws IOException {
        URL target = new URL(url);
        for (int redirects=0;redirects<5;redirects++) {
            String host=target.getHost();
            if (!target.getProtocol().equals("https") || !(host.equals("github.com") ||
                    host.equals("api.github.com") || host.endsWith(".githubusercontent.com")))
                throw new IOException("Unexpected redirect");
            HttpsURLConnection http=(HttpsURLConnection)target.openConnection();
            try {
                http.setInstanceFollowRedirects(false);
                http.setRequestProperty("User-Agent","WhoCalls-Android/"+BuildConfig.VERSION_NAME);
                http.setUseCaches(false);
                http.setConnectTimeout(8000);
                http.setReadTimeout(15000);
                int status=http.getResponseCode();
                if (status>=300 && status<400) {
                    target=new URL(target,http.getHeaderField("Location"));
                    continue;
                }
                if (status!=200) throw new IOException("HTTP " + status);
                try (InputStream input=http.getInputStream()) {
                    byte[] buf=new byte[32768];
                    int n;
                    while ((n=input.read(buf))!=-1) {
                        if (generation!=id || (limit-=n)<0) throw new IOException("Canceled or too large");
                        output.write(buf,0,n);
                    }
                }
                return;
            } finally { http.disconnect(); }
        }
        throw new IOException("Redirect limit");
    }

    private void offer(Release r) {
        String size=String.format(Locale.forLanguageTag("ru"),"%.1f МБ",r.bytes/1e6);
        dialog=new AlertDialog.Builder(screen).setTitle("Доступна версия "+r.version)
                .setMessage("Сейчас установлена "+BuildConfig.VERSION_NAME+". Скачать обновление ("+size+") и перейти к установке? Настройки сохранятся.")
                .setNegativeButton("Позже",null)
                .setPositiveButton("Обновить",(d,k) -> download(r)).show();
    }

    private void download(Release r) {
        int id=++generation;
        dialog=new AlertDialog.Builder(screen).setTitle("Загрузка обновления")
                .setMessage("Скачиваю и проверяю версию "+r.version+"…")
                .setNegativeButton("Отмена",(d,k) -> generation++)
                .setOnCancelListener(d -> generation++).show();
        IO.execute(() -> {
            File tmp=new File(screen.getCacheDir(),"pending.apk");
            try {
                try (OutputStream out=new FileOutputStream(tmp)) { fetch(r.url,out,r.bytes,id); }
                verify(tmp,r);
                if (id!=generation) return;
                Files.move(tmp.toPath(),UpdateFile.file(screen).toPath(), StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
                screen.runOnUiThread(() -> {
                    if (!active(id)) return;
                    dialog.dismiss();
                    install(r);
                });
            } catch (Exception failed) {
                screen.runOnUiThread(() -> {
                    if (!active(id)) return;
                    dialog.dismiss();
                    error("Не удалось скачать или проверить обновление. Текущая версия остаётся на телефоне.");
                });
            } finally { tmp.delete(); }
        });
    }

    private void verify(File file,Release r) throws Exception {
        if (file.length()!=r.bytes) throw new IOException("Size");
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        try (InputStream input=Files.newInputStream(file.toPath())) {
            byte[] buf=new byte[32768];
            int n;
            while ((n=input.read(buf))!=-1) sha.update(buf,0,n);
        }
        StringBuilder hash=new StringBuilder();
        for (byte b:sha.digest()) hash.append(String.format(Locale.ROOT,"%02x",b & 255));
        if (!hash.toString().equals(r.digest)) throw new IOException("Digest");
        PackageManager pm=screen.getPackageManager();
        var apk=pm.getPackageArchiveInfo(file.getPath(),PackageManager.GET_SIGNING_CERTIFICATES);
        var installed=pm.getPackageInfo(screen.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);
        if (apk==null || !installed.packageName.equals(apk.packageName) ||
                !r.version.equals(apk.versionName) || apk.getLongVersionCode()<=installed.getLongVersionCode()
                || apk.signingInfo==null || !Arrays.equals(apk.signingInfo.getApkContentsSigners(),
                installed.signingInfo.getApkContentsSigners())) throw new IOException("Unexpected package");
    }

    private void install(Release r) {
        if (!screen.getPackageManager().canRequestPackageInstalls()) {
            dialog=new AlertDialog.Builder(screen).setTitle("Разрешите установку")
                    .setMessage("В настройках Android включите разрешение для «Кто звонит?» и вернитесь назад. Затем подтвердите обновление.")
                    .setNegativeButton("Позже",null)
                    .setPositiveButton("Открыть настройки",(d,k) -> {
                        pending=r;
                        try { screen.startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:"+screen.getPackageName())),PERMISSION); }
                        catch (RuntimeException unavailable) { pending=null; error("Не удалось открыть настройки установки."); }
                    }).show();
        } else installer();
    }

    void afterPermission() {
        if (pending==null) return;
        pending=null;
        if (screen.getPackageManager().canRequestPackageInstalls()) installer();
        else toast("Установка не разрешена. Обновление можно повторить позже.");
    }

    private void installer() {
        try {
            skipStart=true;
            screen.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(UpdateFile.URI,UpdateFile.APK)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (RuntimeException e) { skipStart=false; error("Android не открыл установщик."); }
    }

    private void error(String reason) {
        dialog=new AlertDialog.Builder(screen).setTitle("Обновление").setMessage(reason)
                .setNegativeButton("Закрыть",null).setPositiveButton("Открыть GitHub",(d,k)-> {
                    try { screen.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(PAGE))); }
                    catch (RuntimeException ignored) { toast("Браузер недоступен"); }
                }).show();
    }

    private void toast(String message) { Toast.makeText(screen,message,Toast.LENGTH_LONG).show(); }
}
