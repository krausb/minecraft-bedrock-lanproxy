package de.minecraft.lanproxy.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import de.minecraft.lanproxy.MainActivity;
import de.minecraft.lanproxy.ServerStore;
import de.minecraft.lanproxy.network.NetherNetService;
import de.minecraft.lanproxy.protocol.LanDiagnostics;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class Serve extends Service {
    public static final String ACTION_START = "de.minecraft.lanproxy.action.START";
    public static final String ACTION_STOP = "de.minecraft.lanproxy.action.STOP";
    public static final String ACTION_STATUS = "de.minecraft.lanproxy.action.STATUS";
    public static volatile String lastMessage = "Proxy gestoppt";
    public static final String EXTRA_MESSAGE = "status_message";

    private static final String CHANNEL_ID = "lan-proxy";
    private static final int NOTIFICATION_ID = 7551;
    private static volatile boolean active;
    private static volatile LanDiagnostics diagnostics = new LanDiagnostics();

    public static LanDiagnostics diagnostics() {
        return diagnostics;
    }

    private final ExecutorService startupExecutor =
            Executors.newSingleThreadExecutor(runnable -> new Thread(runnable, "lan-proxy-startup"));
    private volatile NetherNetService netherNetService;
    private PowerManager.WakeLock wakeLock;
    private WifiManager.WifiLock wifiLock;
    private WifiManager.MulticastLock multicastLock;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || ACTION_STOP.equals(intent.getAction())) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        if (!ACTION_START.equals(intent.getAction())) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }

        startForeground(NOTIFICATION_ID, notification("Server wird geprüft …"));
        if (active) {
            publishStatus("LAN-Service läuft; UDP " + de.minecraft.lanproxy.network.UdpService.DEFAULT_PORT
                    + " wird überwacht.");
            return START_NOT_STICKY;
        }
        var selected = new ServerStore(this).load();
        selected.removeIf(config -> !config.selected());
        if (selected.isEmpty()) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        lastMessage = "Prüfe Server …";
        diagnostics = new LanDiagnostics();
        active = true;
        try {
            acquireNetworkLocks();
        } catch (RuntimeException exception) {
            active = false;
            publishError("Netzwerkressourcen konnten nicht geöffnet werden: "
                    + exception.getMessage());
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        NetherNetService service = new NetherNetService(
                this,
                selected,
                diagnostics,
                new NetherNetService.Listener() {
                    @Override
                    public void onStatus(String message) {
                        publishStatus(message);
                    }

                    @Override
                    public void onError(String message) {
                        publishError(message);
                        stopSelf();
                    }
                });
        netherNetService = service;
        startupExecutor.execute(() -> startServer(service, startId));
        return START_NOT_STICKY;
    }

    public static boolean isActive() {
        return active;
    }

    private void startServer(NetherNetService service, int startId) {
        try {
            service.start();
        } catch (IOException | RuntimeException exception) {
            if (service != netherNetService) return;
            publishError(exception.getMessage() == null
                    ? "NetherNet-Server konnte nicht gestartet werden."
                    : exception.getMessage());
            stopSelf(startId);
        }
    }

    private void acquireNetworkLocks() {
        PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
        wakeLock = powerManager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK, "MinecraftLanProxy:server");
        wakeLock.acquire();

        WifiManager wifiManager = (WifiManager) getApplicationContext()
                .getSystemService(Context.WIFI_SERVICE);
        wifiLock = wifiManager.createWifiLock(
                WifiManager.WIFI_MODE_FULL_HIGH_PERF, "MinecraftLanProxy:wifi");
        wifiLock.acquire();
        multicastLock = wifiManager.createMulticastLock("MinecraftLanProxy:discovery");
        multicastLock.setReferenceCounted(false);
        multicastLock.acquire();
    }

    private void publishStatus(String message) {
        lastMessage = message;
        Intent status = new Intent(ACTION_STATUS)
                .setPackage(getPackageName())
                .putExtra(EXTRA_MESSAGE, message);
        sendBroadcast(status);
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.notify(NOTIFICATION_ID, notification(message));
    }

    private void publishError(String message) {
        publishStatus("Fehler: " + message);
    }

    private Notification notification(String message) {
        Intent activityIntent = new Intent(this, MainActivity.class);
        PendingIntent openApp = PendingIntent.getActivity(
                this,
                0,
                activityIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stopIntent = new Intent(this, Serve.class).setAction(ACTION_STOP);
        PendingIntent stopService = PendingIntent.getService(
                this,
                1,
                stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("Minecraft LAN Proxy")
                .setContentText(message)
                .setSmallIcon(android.R.drawable.stat_sys_upload_done)
                .setContentIntent(openApp)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_media_pause, "Stoppen", stopService)
                .build();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Minecraft LAN Proxy",
                    NotificationManager.IMPORTANCE_LOW);
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }

    @Override
    public void onDestroy() {
        if (netherNetService != null) {
            netherNetService.close();
            netherNetService = null;
        }
        active = false;
        startupExecutor.shutdownNow();
        releaseLock(multicastLock);
        releaseLock(wifiLock);
        releaseLock(wakeLock);
        publishStatus(lastMessage.startsWith("Fehler:") ? lastMessage : "Proxy gestoppt");
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    private static void releaseLock(WifiManager.WifiLock lock) {
        if (lock != null && lock.isHeld()) {
            lock.release();
        }
    }

    private static void releaseLock(WifiManager.MulticastLock lock) {
        if (lock != null && lock.isHeld()) {
            lock.release();
        }
    }

    private static void releaseLock(PowerManager.WakeLock lock) {
        if (lock != null && lock.isHeld()) {
            lock.release();
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
