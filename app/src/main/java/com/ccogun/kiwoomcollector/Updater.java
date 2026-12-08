package com.ccogun.kiwoomcollector;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** 앱 안 업데이트: GitHub 릴리스의 APK를 받아 시스템 설치 화면(PackageInstaller)으로 넘김 */
public class Updater {

    /** @return 실패 사유(성공해 설치 화면이 뜨면 null) */
    static String install(Context ctx, String url) {
        File f = new File(ctx.getCacheDir(), "update.apk");
        try {
            String u = url;
            HttpURLConnection c = null;
            for (int i = 0; i < 5; i++) {   // 깃허브 → 파일 저장소로 넘어가는 주소 따라가기
                c = (HttpURLConnection) new URL(u).openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(20000);
                c.setReadTimeout(60000);
                c.setRequestProperty("User-Agent", "kiwoom-collector");
                int code = c.getResponseCode();
                if (code >= 300 && code < 400 && c.getHeaderField("Location") != null) { u = c.getHeaderField("Location"); c.disconnect(); continue; }
                if (code != 200) return "새 버전을 받지 못했어요 (HTTP " + code + ")";
                break;
            }
            try (InputStream in = c.getInputStream(); OutputStream o = new FileOutputStream(f)) {
                byte[] buf = new byte[65536];
                int r;
                while ((r = in.read(buf)) > 0) o.write(buf, 0, r);
            }
            PackageInstaller pi = ctx.getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            p.setAppPackageName(ctx.getPackageName());
            int sid = pi.createSession(p);
            try (PackageInstaller.Session s = pi.openSession(sid)) {
                try (OutputStream o = s.openWrite("app.apk", 0, f.length()); InputStream in = new FileInputStream(f)) {
                    byte[] buf = new byte[65536];
                    int r;
                    while ((r = in.read(buf)) > 0) o.write(buf, 0, r);
                    s.fsync(o);
                }
                Intent done = new Intent(ctx, Result.class);
                PendingIntent pend = PendingIntent.getBroadcast(ctx, sid, done,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
                s.commit(pend.getIntentSender());
            }
            Store.log(ctx, "업데이트 파일 받음(" + (f.length() / 1024) + "KB) — 설치 진행");
            return "받았어요. 설치 확인 화면이 뜨면 '업데이트'를 누르세요";
        } catch (Exception e) {
            Store.log(ctx, "업데이트 실패: " + e);
            return "업데이트 실패: " + e.getMessage();
        }
    }

    /** 설치 진행 결과(확인 화면 띄우기 · 성공/실패 기록) */
    public static class Result extends BroadcastReceiver {
        @Override
        public void onReceive(Context ctx, Intent in) {
            int st = in.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            Store.log(ctx, "업데이트 설치 단계: " + st);
            if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = in.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm == null) { Store.log(ctx, "업데이트: 설치 확인 화면 정보 없음"); return; }
                // 화면이 열려 있으면 그 화면에서 띄움(백그라운드에서 화면 띄우기 제한 회피)
                MainActivity a = MainActivity.current.get();
                try {
                    if (a != null) {
                        a.runOnUiThread(() -> {
                            try { a.startActivity(confirm); } catch (Exception e) { Store.log(a, "업데이트 확인 화면 실패: " + e); a.callback("onInstall", "설치 화면을 띄우지 못했어요: " + e.getMessage()); }
                        });
                    } else {
                        confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        ctx.startActivity(confirm);
                    }
                } catch (Exception e) {
                    Store.log(ctx, "업데이트 확인 화면 실패: " + e);
                }
            } else if (st == PackageInstaller.STATUS_SUCCESS) {
                Store.log(ctx, "업데이트 완료");
            } else {
                String msg = in.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                Store.log(ctx, "업데이트 설치 안 됨: " + st + " " + (msg == null ? "" : msg));
                MainActivity a = MainActivity.current.get();
                if (a != null) a.callback("onInstall", "업데이트가 설치되지 않았어요" + (msg == null ? "" : " — " + msg));
            }
        }
    }
}
