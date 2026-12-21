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
import de.minecraft.lanproxy.protocol.VersionWarnings;
import de.minecraft.lanproxy.domain.ServerConfig;
import de.minecraft.lanproxy.domain.ServerStatus;
import java.io.IOException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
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
    private static volatile VersionWarnings warnings = new VersionWarnings();
    private static final String WARNING_CHANNEL = "version-warnings";
    private static final int WARNING_ID = 7552;
    private static volatile NetherNetService runningProxy;

    public static String warningText() { return warnings.text(); }

    public static boolean canAcknowledge() {
        return warnings.hasClientWarning() || (!active && !warningText().isEmpty());
    }

    public static void observe(ServerConfig profile, ServerStatus status) {
        NetherNetService proxy = runningProxy;
        if (proxy != null) proxy.observe(profile, status);
    }

    public static void acknowledge(Context context, String displayed) {
        if (!displayed.equals(warningText())) return;
        warnings.client("");
        if (!active) warnings = new VersionWarnings();
        showWarning(context);
    }

    public static LanDiagnostics diagnostics() {
        return diagnostics;
    }

    private final ScheduledExecutorService startupExecutor =
            Executors.newSingleThreadScheduledExecutor(runnable -> new Thread(runnable, "lan-proxy-startup"));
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
        warnings = new VersionWarnings();
        getSystemService(NotificationManager.class).cancel(WARNING_ID);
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
                    public void onCompatibility(String name, String warning) {
                        if (!active || netherNetService == null) return;
                        String previous = warningText();
                        warnings.server(name, warning);
                        if (!previous.equals(warningText())) showWarning(Serve.this);
                    }

                    @Override
                    public void onClientWarning(String warning) {
                        if (!active || netherNetService == null) return;
                        warnings.client(warning);
                        showWarning(Serve.this);
                    }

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
        runningProxy = service;
        startupExecutor.execute(() -> startServer(service, startId));
        return START_NOT_STICKY;
    }

    public static boolean isActive() {
        return active;
    }

    private void startServer(NetherNetService service, int startId) {
        try {
            service.start();
            if (netherNetService == service) {
                startupExecutor.scheduleWithFixedDelay(service::checkVersions, 60, 60, TimeUnit.SECONDS);
            }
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

    private static void showWarning(Context context) {
        String text = warningText();
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (text.isEmpty()) {
            manager.cancel(WARNING_ID);
        } else {
            PendingIntent open = PendingIntent.getActivity(context, 2,
                    new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            manager.notify(WARNING_ID, new Notification.Builder(context, WARNING_CHANNEL)
                    .setSmallIcon(android.R.drawable.stat_sys_warning)
                    .setContentTitle("Minecraft LAN Proxy · Versionswarnung")
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setOnlyAlertOnce(true)
                    .setAutoCancel(true)
                    .setContentIntent(open).build());
        }
        context.sendBroadcast(new Intent(ACTION_STATUS).setPackage(context.getPackageName()));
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
            getSystemService(NotificationManager.class).createNotificationChannel(
                    new NotificationChannel(WARNING_CHANNEL, "Versionswarnungen",
                            NotificationManager.IMPORTANCE_HIGH));
        }
    }

    @Override
    public void onDestroy() {
        runningProxy = null;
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
