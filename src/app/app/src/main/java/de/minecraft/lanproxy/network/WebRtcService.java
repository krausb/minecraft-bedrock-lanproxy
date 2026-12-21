package de.minecraft.lanproxy.network;

import android.content.Context;
import de.minecraft.lanproxy.domain.ServerAddress;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import org.webrtc.PeerConnectionFactory;

public final class WebRtcService implements AutoCloseable {
    private final PeerConnectionFactory factory;
    private final ScheduledExecutorService timers =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "lan-proxy-webrtc-timers");
                thread.setDaemon(true);
                return thread;
            });

    public WebRtcService(Context context) {
        PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(context.getApplicationContext())
                        .createInitializationOptions());
        factory = PeerConnectionFactory.builder().createPeerConnectionFactory();
        if (factory == null) {
            throw new IllegalStateException("WebRTC konnte nicht initialisiert werden");
        }
    }

    public WebRtcSession open(
            String connectionId,
            String peerAddress,
            String offer,
            ServerAddress target,
            Map<String, byte[]> templates,
            int protocol,
            Listener listener) {
        WebRtcSession session = new WebRtcSession(
                factory, timers, connectionId, peerAddress, offer, target, templates,
                protocol, listener);
        session.start();
        return session;
    }

    @Override
    public void close() {
        timers.execute(factory::dispose);
        timers.shutdown();
    }

    public interface Listener {
        void sendSignal(String signal);

        void onStatus(String message);

        void onVersionMismatch(String message);

        void onClosed(WebRtcSession session);

    }
}
