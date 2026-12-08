package com.ccogun.kiwoomcollector;

import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 확인 알림의 '전량 매도' 버튼 */
public class ActionReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent in) {
        if (!"SOLD".equals(in.getAction())) return;
        String name = in.getStringExtra("name"), date = in.getStringExtra("date");
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(in.getIntExtra("nid", 0));
        Sync.markForceSold(ctx, name, date);
        Store.log(ctx, name + ": 전량 매도로 처리(직접 확인)");
        final Context app = ctx.getApplicationContext();
        final PendingResult pr = goAsync();
        new Thread(() -> {
            try { Sync.run(app, "전량 매도 확인"); MainActivity.refreshIfOpen(); } finally { pr.finish(); }
        }).start();
    }
}
