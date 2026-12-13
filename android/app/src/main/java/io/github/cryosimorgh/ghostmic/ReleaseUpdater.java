package io.github.cryosimorgh.ghostmic;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import androidx.core.content.FileProvider;
import java.io.*;
import java.net.*;
import java.security.*;
import java.util.*;
import org.json.*;

final class ReleaseUpdater {
    private final Activity activity;
    private final android.content.SharedPreferences prefs;
    private boolean running;
    private File staged;
    private static final String ASSET="GhostMic-android.apk";
    ReleaseUpdater(Activity a,android.content.SharedPreferences p) { activity=a; prefs=p; }
    private static HttpURLConnection connect(String url) throws IOException {
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        c.setConnectTimeout(15000); c.setReadTimeout(30000); c.setRequestProperty("User-Agent","GhostMic-Updater/1");
        if(c.getResponseCode()!=200) { c.disconnect(); throw new IOException("Update server unavailable"); }
        return c;
    }
    private static long code(String tag) {
        if(!tag.matches("v[0-9]{1,3}\\.[0-9]{1,2}\\.[0-9]{1,2}")) return -1;
        String[] v=tag.substring(1).split("\\.");
        return Long.parseLong(v[0])*10000+Long.parseLong(v[1])*100+Long.parseLong(v[2]);
    }
    private long installedCode() throws PackageManager.NameNotFoundException {
        PackageInfo p=activity.getPackageManager().getPackageInfo(activity.getPackageName(),0);
        return Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;
    }
    void check(boolean manual) {
        if(running || activity.isFinishing()) return;
        if(!manual && (!prefs.getBoolean("autoUpdate",true) || System.currentTimeMillis()-prefs.getLong("lastUpdateCheck",0)<86400000)) return;
        if(staged!=null && staged.isFile()) { offer(); return; }
        running=true;
        new Thread(()->{
            String error=null; File result=null;
            try {
                long current=installedCode(), best=current; String url=null,digest=null;
                HttpURLConnection c=connect("https://api.github.com/repos/Cryosimorgh/ghost-mic/releases?per_page=30");
                JSONArray releases;
                try(InputStream stream=c.getInputStream(); ByteArrayOutputStream bytes=new ByteArrayOutputStream()) {
                    byte[] buf=new byte[8192]; int n;
                    while((n=stream.read(buf))!=-1) { if(bytes.size()+n>4000000) throw new IOException("Release response too large"); bytes.write(buf,0,n); }
                    releases=new JSONArray(bytes.toString("UTF-8"));
                } finally { c.disconnect(); }
                for(int i=0;i<releases.length();i++) {
                    JSONObject r=releases.getJSONObject(i); if(r.optBoolean("draft")||r.optBoolean("prerelease")) continue;
                    String tag=r.getString("tag_name"); long version=code(tag); if(version<=best) continue;
                    JSONArray assets=r.getJSONArray("assets");
                    for(int j=0;j<assets.length();j++) {
                        JSONObject a=assets.getJSONObject(j); if(!ASSET.equals(a.optString("name"))) continue;
                        String u=a.optString("browser_download_url"), d=a.optString("digest");
                        if(!u.equals("https://github.com/Cryosimorgh/ghost-mic/releases/download/"+tag+"/"+ASSET)||!d.matches("sha256:[a-fA-F0-9]{64}")) continue;
                        best=version; url=u; digest=d.substring(7);
                    }
                }
                if(url!=null) {
                    File dir=new File(activity.getCacheDir(),"updates"); if(!dir.isDirectory()&&!dir.mkdirs()) throw new IOException("Cannot create update folder");
                    File tmp=File.createTempFile("update-", ".tmp",dir);
                    try {
                        MessageDigest hash=MessageDigest.getInstance("SHA-256"); c=connect(url);
                        try(InputStream in=c.getInputStream(); OutputStream out=new FileOutputStream(tmp)) {
                            byte[] b=new byte[65536]; long total=0; int n;
                            while((n=in.read(b))!=-1) { total+=n; if(total>250000000) throw new IOException("APK too large"); hash.update(b,0,n); out.write(b,0,n); }
                        } finally { c.disconnect(); }
                        StringBuilder hex=new StringBuilder(); for(byte b:hash.digest()) hex.append(String.format(Locale.ROOT,"%02x",b&255));
                        if(!hex.toString().equalsIgnoreCase(digest)) throw new IOException("APK digest mismatch");
                        PackageManager pm=activity.getPackageManager();
                        PackageInfo next=pm.getPackageArchiveInfo(tmp.getAbsolutePath(),PackageManager.GET_SIGNATURES);
                        PackageInfo old=pm.getPackageInfo(activity.getPackageName(),PackageManager.GET_SIGNATURES);
                        if(next==null || !activity.getPackageName().equals(next.packageName) || next.signatures==null || !new HashSet<>(Arrays.asList(next.signatures)).equals(new HashSet<>(Arrays.asList(old.signatures)))) throw new IOException("APK package or signing identity mismatch");
                        long v=Build.VERSION.SDK_INT>=28?next.getLongVersionCode():next.versionCode;
                        if(v!=best || v<=current) throw new IOException("APK version mismatch");
                        File dest=new File(dir,"verified-"+best+".apk");
                        java.nio.file.Files.move(tmp.toPath(),dest.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING); result=dest;
                    } finally { tmp.delete(); }
                }
                prefs.edit().putLong("lastUpdateCheck",System.currentTimeMillis()).apply();
            } catch(Exception e) { error=e.getMessage(); }
            final File ready=result; final String failure=error;
            activity.runOnUiThread(()->{
                running=false; if(activity.isFinishing()||activity.isDestroyed()) return;
                if(ready!=null) { staged=ready; if(manual) offer(); else android.widget.Toast.makeText(activity,"Ghost Mic update downloaded. Open Check for updates to install.",android.widget.Toast.LENGTH_LONG).show(); }
                else if(manual) new AlertDialog.Builder(activity).setMessage(failure==null?"Ghost Mic is up to date.":failure).setPositiveButton("OK",null).show();
            });
        },"GhostMic-update").start();
    }
    private void offer() {
        if(MicService.state.running) { android.widget.Toast.makeText(activity,"Update ready. Stop capture and check for updates to install.",android.widget.Toast.LENGTH_LONG).show(); return; }
        new AlertDialog.Builder(activity).setTitle("Ghost Mic update verified").setMessage("Install the downloaded update? Android will ask for confirmation.")
            .setNegativeButton("Later",null).setPositiveButton("Install",(d,w)->{
                if(MicService.state.running) return;
                if(!activity.getPackageManager().canRequestPackageInstalls()) {
                    activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+activity.getPackageName())));
                    return;
                }
                Uri uri=FileProvider.getUriForFile(activity,activity.getPackageName()+".recordings",staged);
                Intent install=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try { activity.startActivity(install); } catch(ActivityNotFoundException e) { android.widget.Toast.makeText(activity,"No package installer available.",android.widget.Toast.LENGTH_LONG).show(); }
            }).show();
    }
}
