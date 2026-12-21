package de.minecraft.lanproxy.network;

import android.content.Context;
import de.minecraft.lanproxy.domain.ServerConfig;
import de.minecraft.lanproxy.domain.ServerStatus;
import de.minecraft.lanproxy.protocol.BedrockSession;
import de.minecraft.lanproxy.protocol.DiscoveryCodec;
import de.minecraft.lanproxy.protocol.NetherNetPacket;
import de.minecraft.lanproxy.protocol.NetherNetSignal;
import de.minecraft.lanproxy.protocol.LanWorlds;
import de.minecraft.lanproxy.protocol.LanDiagnostics;
import java.util.List;
import de.minecraft.lanproxy.protocol.ReliableSignal;
import java.util.LinkedHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONException;
import org.json.JSONObject;

public final class NetherNetService implements AutoCloseable {
    private static final int MAX_SESSIONS = 16;
    private final Context context;
    private final List<ServerConfig> configs;
    private final Listener listener;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final ExecutorService receiver =
            Executors.newSingleThreadExecutor(runnable -> new Thread(runnable, "lan-proxy-udp"));
    private final Map<SessionKey, WebRtcSession> sessions = new ConcurrentHashMap<>();
    private UdpService udp;
    private WebRtcService webRtc;
    private record Delivery(long world, InetSocketAddress peer, long sender, long nonce, long sequence) {}
    private final Map<Delivery, Long> received = new LinkedHashMap<>();
    private final Map<Delivery, byte[]> pending = new ConcurrentHashMap<>();
    private final ScheduledExecutorService retries = Executors.newSingleThreadScheduledExecutor();
    private final long nonce = new SecureRandom().nextLong();
    private final AtomicLong sequence = new AtomicLong();
    private final LanWorlds worlds = new LanWorlds();
    private final LanDiagnostics diagnostics;

    public NetherNetService(Context context, List<ServerConfig> configs, LanDiagnostics diagnostics, Listener listener) {
        this.diagnostics = diagnostics;
        this.context = context.getApplicationContext();
        this.configs = configs;
        this.listener = listener;
    }

    public void start() throws IOException {
        if (closed.get()) {
            throw new IOException("LAN-Service wurde bereits beendet");
        }
        Map<String, byte[]> templates = loadTemplates();
        ServerMetadataClient client = new ServerMetadataClient();
        List<String> ready = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        boolean incompatible = false;
        for (ServerConfig config : configs) {
            if (closed.get()) return;
            try {
                ServerStatus status = client.read(config);
                if (closed.get()) return;
                if (!BedrockSession.supports(status.protocol())) {
                    incompatible = true;
                    listener.onCompatibility(config.name(), BedrockSession.serverWarning(status.protocol()));
                    failed.add(config.name() + " (Protokoll " + status.protocol() + ")");
                    continue;
                }
                worlds.add(config, status);
                ready.add(config.name());
            } catch (IOException | IllegalArgumentException error) {
                failed.add(config.name() + " (" + error.getMessage() + ")");
            }
        }
        if (closed.get()) return;
        if (ready.isEmpty() && !incompatible) {
            throw new IOException("Kein Server verfügbar. " + String.join(", ", failed));
        }
        WebRtcService createdWebRtc = new WebRtcService(context);
        UdpService createdUdp;
        try {
            createdUdp = new UdpService(UdpService.DEFAULT_PORT);
        } catch (IOException | RuntimeException exception) {
            createdWebRtc.close();
            throw exception;
        }
        synchronized (this) {
            if (closed.get()) {
                createdUdp.close();
                createdWebRtc.close();
                throw new IOException("LAN-Service wurde während des Starts beendet");
            }
            webRtc = createdWebRtc;
            udp = createdUdp;
            diagnostics.listening(worlds.all().size());
            listener.onStatus(ready.isEmpty() ? "Keine kompatible Welt. Versionsprüfung läuft weiter."
                    : "Bereit für LAN-Anfragen: " + String.join(", ", ready)
                    + (failed.isEmpty() ? "" : "\nÜbersprungen: " + String.join(", ", failed)));
            receiver.execute(() -> receiveLoop(createdUdp, templates));
        }
    }

    /** Run on a separate worker, never on the UDP or WebRTC timer thread. */
    public void checkVersions() {
        ServerMetadataClient client = new ServerMetadataClient();
        for (ServerConfig config : configs) {
            if (closed.get()) return;
            try {
                observe(config, client.read(config));
            } catch (IOException | IllegalArgumentException unavailable) {
                // A failed request tells us nothing about the remote protocol.
            }
        }
    }

    public synchronized void observe(ServerConfig profile, ServerStatus status) {
        if (closed.get() || udp == null) return;
        for (ServerConfig config : configs) {
            if (!config.name().equals(profile.name())
                    || !config.address().toString().equals(profile.address().toString())
                    || config.https() != profile.https()) continue;
            boolean changed = worlds.update(config, status);
            listener.onCompatibility(config.name(), BedrockSession.supports(status.protocol())
                    ? null : BedrockSession.serverWarning(status.protocol()));
            if (changed) {
                List<String> ready = new ArrayList<>();
                for (var world : worlds.all()) ready.add(world.config().name());
                diagnostics.worldCount(ready.size());
                listener.onStatus(ready.isEmpty() ? "Keine kompatible Welt. Versionsprüfung läuft weiter."
                        : "Bereit für LAN-Anfragen: " + String.join(", ", ready));
            }
            return;
        }
    }

    private void receiveLoop(UdpService udpSocket, Map<String, byte[]> templates) {
        while (!closed.get()) {
            try {
                UdpService.Datagram datagram = udpSocket.receive();
                diagnostics.received();
                handleDatagram(datagram, templates);
            } catch (IOException exception) {
                if (!closed.get()) {
                    listener.onError("UDP-Listener beendet: " + exception.getMessage());
                }
                return;
            }
        }
    }

    private void handleDatagram(UdpService.Datagram datagram, Map<String, byte[]> templates) {
        final NetherNetPacket packet;
        try {
            packet = DiscoveryCodec.decode(datagram.data());
        } catch (IllegalArgumentException exception) {
            diagnostics.rejected();
            return;
        }
        if (worlds.find(packet.sender()) != null) {
            return;
        }
        if (packet.type() == NetherNetPacket.REQUEST) {
            if (packet.body().length == 0) {
                diagnostics.requested(datagram.peer());
                for (LanWorlds.World world : worlds.all()) {
                    if (send(datagram.peer(), world.response())) diagnostics.replied();
                }
            } else {
                diagnostics.rejected();
            }
        } else if (packet.type() == NetherNetPacket.MESSAGE) {
            byte[] body = packet.body();
            if (body.length >= 12) {
                handleSignal(body, packet.sender(), datagram.peer(), templates, false);
            }
        } else if (packet.type() == NetherNetPacket.RELIABLE
                || packet.type() == NetherNetPacket.ACKNOWLEDGEMENT) {
            ReliableSignal envelope;
            try {
                envelope = ReliableSignal.decode(packet);
            } catch (IllegalArgumentException invalid) {
                return;
            }
            if (worlds.find(envelope.recipient) == null || packet.sender() == 0) return;
            Delivery key = new Delivery(envelope.recipient, datagram.peer(), packet.sender(), envelope.nonce, envelope.sequence);
            if (packet.type() == NetherNetPacket.ACKNOWLEDGEMENT) {
                pending.remove(key);
            } else {
                send(datagram.peer(), envelope.acknowledge(packet.sender()));
                long now = System.nanoTime();
                received.values().removeIf(t -> now - t > TimeUnit.SECONDS.toNanos(15));
                if (received.putIfAbsent(key, now) != null) return;
                if (received.size() > 1024) received.remove(received.keySet().iterator().next());
                handleSignal(envelope.message, packet.sender(), datagram.peer(), templates, true);
            }
        }
    }

    private synchronized void handleSignal(
            byte[] body,
            long sender,
            InetSocketAddress peer,
            Map<String, byte[]> templates, boolean reliable) {
        if (closed.get()) {
            return;
        }
        if (sender == 0) {
            return;
        }
        final NetherNetSignal signal;
        try {
            signal = NetherNetSignal.decode(body);
        } catch (IllegalArgumentException exception) {
            return;
        }
        long networkId = signal.recipient();
        LanWorlds.World world = worlds.find(networkId);
        if (world == null) {
            return;
        }

        SessionKey key = new SessionKey(networkId, peer, sender, signal.connectionId());
        WebRtcSession existing = sessions.get(key);
        if (existing != null) {
            existing.onSignal(signal.type(), signal.data());
            return;
        }
        if (!"CONNECTREQUEST".equals(signal.type()) || sessions.size() >= MAX_SESSIONS) {
            return;
        }

        diagnostics.connecting(peer, world.config().name());
        String offer = signal.data();
        WebRtcSession session = webRtc.open(
                signal.connectionId(),
                peer.getAddress().getHostAddress(),
                offer,
                world.config().address(), templates, world.protocol(),
                new WebRtcService.Listener() {
                    @Override
                    public void sendSignal(String signal) {
                        NetherNetService.this.sendSignal(networkId, peer, sender, signal, reliable);
                    }

                    @Override
                    public void onStatus(String message) {
                        listener.onStatus(message);
                    }

                    @Override
                    public void onVersionMismatch(String message) {
                        if (!closed.get() && worlds.find(networkId) == world) {
                            listener.onClientWarning(world.config().name() + " · " + message);
                        }
                    }

                    @Override
                    public void onClosed(WebRtcSession closedSession) {
                        sessions.remove(key, closedSession);
                    }

                });
        if (!session.isClosed()) {
            sessions.put(key, session);
            listener.onStatus("CONNECTREQUEST " + signal.connectionId() + " von "
                    + peer.getAddress().getHostAddress() + ".");
        }
    }

    private void sendSignal(long networkId, InetSocketAddress peer, long recipient, String signal, boolean reliable) {
        if (closed.get()) return;
        if (reliable) {
            long id = sequence.incrementAndGet();
            Delivery key = new Delivery(networkId, peer, recipient, nonce, id);
            byte[] data = ReliableSignal.encode(networkId, recipient, nonce, id, signal);
            pending.put(key, data);
            send(peer, data);
            try {
                for (int delay : new int[] {100, 300, 700, 1200, 1700, 2200}) {
                    retries.schedule(() -> {
                        if (!closed.get() && pending.containsKey(key)) send(peer, data);
                    }, delay, TimeUnit.MILLISECONDS);
                }
                retries.schedule(() -> pending.remove(key), 2700, TimeUnit.MILLISECONDS);
            } catch (java.util.concurrent.RejectedExecutionException stopped) {
                pending.remove(key);
            }
            return;
        }
        send(peer, DiscoveryCodec.encode(
                NetherNetPacket.MESSAGE, networkId, NetherNetSignal.encode(recipient, signal)));
    }

    private boolean send(InetSocketAddress peer, byte[] packet) {
        try {
            udp.send(packet, peer);
            return true;
        } catch (IOException exception) {
            if (!closed.get()) {
                diagnostics.failed();
                listener.onError("UDP-Antwort an " + peer + " fehlgeschlagen: "
                        + exception.getMessage());
            }
            return false;
        }
    }

    private Map<String, byte[]> loadTemplates() throws IOException {
        try (var input = context.getAssets().open("bedrock-2225.json")) {
            java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[2048];
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }
            byte[] bytes = output.toByteArray();
            JSONObject json = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
            Map<String, byte[]> templates = new HashMap<>();
            for (var keys = json.keys(); keys.hasNext();) {
                String key = keys.next();
                templates.put(key, decodeHex(json.getString(key)));
            }
            return java.util.Collections.unmodifiableMap(templates);
        } catch (JSONException exception) {
            throw new IOException("Bedrock-Paketvorlagen sind ungültig", exception);
        }
    }

    private static byte[] decodeHex(String value) throws IOException {
        if (value.length() % 2 != 0) {
            throw new IOException("Ungültige Bedrock-Paketvorlage");
        }
        byte[] result = new byte[value.length() / 2];
        for (int index = 0; index < result.length; index++) {
            int high = Character.digit(value.charAt(index * 2), 16);
            int low = Character.digit(value.charAt(index * 2 + 1), 16);
            if (high < 0 || low < 0) {
                throw new IOException("Ungültige Bedrock-Paketvorlage");
            }
            result[index] = (byte) ((high << 4) | low);
        }
        return result;
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        retries.shutdownNow();
        pending.clear();
        synchronized (this) {
            if (udp != null) {
                udp.close();
                diagnostics.stopped();
            }
            for (WebRtcSession session : new ArrayList<>(sessions.values())) {
                session.close();
            }
            sessions.clear();
            if (webRtc != null) {
                webRtc.close();
            }
        }
        receiver.shutdownNow();
    }

    public interface Listener {
        void onCompatibility(String name, String warning);

        void onClientWarning(String warning);

        void onStatus(String message);

        void onError(String message);
    }

    private record SessionKey(long networkId, InetSocketAddress peer, long sender, String connectionId) {}
}
