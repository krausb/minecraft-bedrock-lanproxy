package de.minecraft.lanproxy.network;

import de.minecraft.lanproxy.domain.ServerAddress;
import de.minecraft.lanproxy.protocol.BedrockSession;
import java.io.IOException;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.webrtc.DataChannel;
import org.webrtc.IceCandidate;
import org.webrtc.MediaStream;
import org.webrtc.MediaConstraints;
import org.webrtc.PeerConnection;
import org.webrtc.PeerConnectionFactory;
import org.webrtc.RtpReceiver;
import org.webrtc.SdpObserver;
import org.webrtc.SessionDescription;

public final class WebRtcSession implements AutoCloseable {
    private static final int MAX_SIGNAL_BYTES = 1140;
    private final PeerConnectionFactory factory;
    private final ScheduledExecutorService timers;
    private final String connectionId;
    private final String peerAddress;
    private final String offer;
    private final ServerAddress target;
    private final Map<String, byte[]> templates;
    private final int protocol;
    private final WebRtcService.Listener listener;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean answerSent = new AtomicBoolean();
    private ScheduledFuture<?> timeout;
    private PeerConnection connection;
    private DataChannel reliableChannel;
    private BedrockSession bedrock;

    WebRtcSession(
            PeerConnectionFactory factory,
            ScheduledExecutorService timers,
            String connectionId,
            String peerAddress,
            String offer,
            ServerAddress target,
            Map<String, byte[]> templates,
            int protocol,
            WebRtcService.Listener listener) {
        this.factory = factory;
        this.timers = timers;
        this.connectionId = connectionId;
        this.peerAddress = peerAddress;
        this.offer = offer;
        this.target = target;
        this.templates = templates;
        this.protocol = protocol;
        this.listener = listener;
        resetTimeout(35);
    }

    void start() {
        try {
            PeerConnection.RTCConfiguration configuration =
                    new PeerConnection.RTCConfiguration(new ArrayList<>());
            connection = factory.createPeerConnection(configuration, new Observer());
            if (connection == null) {
                throw new IllegalStateException("WebRTC-Peerverbindung konnte nicht erstellt werden");
            }
            String normalizedOffer = validateOffer(offer);
            connection.setRemoteDescription(new SdpObserverAdapter() {
                @Override
                public void onSetSuccess() {
                    if (closed.get()) {
                        return;
                    }
                    connection.createAnswer(new SdpObserverAdapter() {
                        @Override
                        public void onCreateSuccess(SessionDescription description) {
                            if (closed.get()) {
                                return;
                            }
                            connection.setLocalDescription(new SdpObserverAdapter() {
                                @Override
                                public void onSetFailure(String error) {
                                    fail("Lokale SDP-Antwort abgelehnt: " + error);
                                }

                                @Override
                                public void onSetSuccess() {
                                    sendAnswerIfReady();
                                }
                            }, description);
                        }

                        @Override
                        public void onCreateFailure(String error) {
                            fail("WebRTC-Antwort konnte nicht erstellt werden");
                        }
                    }, new MediaConstraints());
                }

                @Override
                public void onSetFailure(String error) {
                    fail("Ungültiges WebRTC-Angebot");
                }
            }, new SessionDescription(SessionDescription.Type.OFFER, normalizedOffer));
        } catch (RuntimeException exception) {
            close();
            throw exception;
        }
    }

    public void onSignal(String kind, String data) {
        if (closed.get()) {
            return;
        }
        if ("CONNECTERROR".equals(kind)) {
            listener.onStatus("Client hat die Verbindung abgelehnt.");
            close();
        } else if ("CONNECTREQUEST".equals(kind)) {
            if (data.equals(offer) && answerSent.get()) {
                sendAnswer();
            }
        } else if ("CANDIDATEADD".equals(kind)) {
            addCandidate(data);
        }
    }

    public boolean isClosed() {
        return closed.get();
    }

    private void addCandidate(String value) {
        String candidate = value.replaceFirst("^a=", "").replaceFirst("^candidate:", "");
        if (candidate.trim().isEmpty() || connection == null) {
            return;
        }
        try {
            connection.addIceCandidate(new IceCandidate("0", 0, candidate));
        } catch (RuntimeException exception) {
            listener.onStatus("Ein ungültiger WebRTC-Kandidat wurde ignoriert.");
        }
    }

    private void sendAnswerIfReady() {
        if (closed.get() || connection == null
                || connection.iceGatheringState() != PeerConnection.IceGatheringState.COMPLETE
                || connection.getLocalDescription() == null
                || !answerSent.compareAndSet(false, true)) {
            return;
        }
        String answer = "CONNECTRESPONSE " + connectionId + " "
                + compactAnswer(connection.getLocalDescription().description, peerAddress);
        if (answer.getBytes(StandardCharsets.UTF_8).length > MAX_SIGNAL_BYTES) {
            fail("SDP-Antwort zu groß für NetherNet-Signaling");
            return;
        }
        sendAnswer();
        listener.onStatus("WebRTC-Antwort gesendet.");
    }

    private void sendAnswer() {
        if (connection == null || connection.getLocalDescription() == null) {
            return;
        }
        String answer = "CONNECTRESPONSE " + connectionId + " "
                + compactAnswer(connection.getLocalDescription().description, peerAddress);
        listener.sendSignal(answer);
    }

    private void onDataChannel(DataChannel channel) {
        listener.onStatus("Datenkanal geöffnet.");
        if (!"ReliableDataChannel".equals(channel.label())) {
            channel.registerObserver(new DataChannel.Observer() {
                @Override
                public void onBufferedAmountChange(long amount) {}

                @Override
                public void onStateChange() {}

                @Override
                public void onMessage(DataChannel.Buffer buffer) {
                    listener.onStatus("Erste Daten auf " + channel.label() + ": "
                            + buffer.data.remaining() + " Byte.");
                    channel.unregisterObserver();
                }
            });
            return;
        }
        if (bedrock != null) {
            channel.close();
            return;
        }
        reliableChannel = channel;
        if (!BedrockSession.supports(protocol)) {
            registerFirstMessageLogger(channel);
            return;
        }
        bedrock = new BedrockSession(
                target, protocol, templates, this::sendData);
        channel.registerObserver(new DataChannel.Observer() {
            @Override
            public void onBufferedAmountChange(long amount) {}

            @Override
            public void onStateChange() {
                if (channel.state() == DataChannel.State.CLOSED) {
                    close();
                }
            }

            @Override
            public void onMessage(DataChannel.Buffer buffer) {
                byte[] message = new byte[buffer.data.remaining()];
                buffer.data.get(message);
                boolean wasTransferred = bedrock.transferred();
                try {
                    bedrock.receive(message);
                } catch (BedrockSession.VersionMismatch mismatch) {
                    listener.onVersionMismatch(mismatch.getMessage());
                    close();
                    return;
                } catch (RuntimeException exception) {
                    listener.onStatus("Bedrock-Sitzung abgebrochen: " + exception.getMessage());
                    close();
                    return;
                }
                if (!wasTransferred && bedrock.transferred()) {
                    listener.onStatus("Transfer an Datenkanal übergeben: " + target + " (ohne Bestätigung).");
                    resetTimeout(45);
                }
            }
        });
    }

    private void sendData(byte[] data) {
        DataChannel channel = reliableChannel;
        if (closed.get() || channel == null || channel.state() != DataChannel.State.OPEN
                || !channel.send(new DataChannel.Buffer(ByteBuffer.wrap(data), true))) {
            throw new IllegalStateException("Bedrock-Datenkanal ist nicht offen");
        }
    }

    private void registerFirstMessageLogger(DataChannel channel) {
        channel.registerObserver(new DataChannel.Observer() {
            @Override
            public void onBufferedAmountChange(long amount) {}

            @Override
            public void onStateChange() {
                if (channel.state() == DataChannel.State.CLOSED) {
                    close();
                }
            }

            @Override
            public void onMessage(DataChannel.Buffer buffer) {
                listener.onStatus("Erste Daten auf " + channel.label() + ": "
                        + buffer.data.remaining() + " Byte.");
                channel.unregisterObserver();
            }
        });
    }

    private void fail(String message) {
        listener.onStatus(message);
        close();
    }

    private synchronized void resetTimeout(int seconds) {
        if (closed.get()) {
            return;
        }
        if (timeout != null) {
            timeout.cancel(false);
        }
        timeout = timers.schedule(this::close, seconds, TimeUnit.SECONDS);
    }

    private static String validateOffer(String value) {
        String[] lines = value.split("\\r?\\n");
        int mediaCount = 0;
        boolean applicationMedia = false;
        StringBuilder normalized = new StringBuilder();
        for (String line : lines) {
            if (line.startsWith("m=")) {
                mediaCount++;
                applicationMedia = line.startsWith("m=application ");
            }
            if (!line.startsWith("a=identity:")) {
                normalized.append(line).append("\r\n");
            }
        }
        if (mediaCount != 1 || !applicationMedia) {
            throw new IllegalArgumentException(
                    "SDP-Angebot muss genau einen Datenkanal-Transport enthalten");
        }
        return normalized.toString();
    }

    private static String compactAnswer(String sdp, String peerAddress) {
        String localAddress = routeAddress(peerAddress);
        String[] lines = sdp.split("\\r?\\n");
        List<String> preferredCandidates = new ArrayList<>();
        for (String line : lines) {
            String[] fields = line.trim().split("\\s+");
            if (line.startsWith("a=candidate:") && fields.length > 4
                    && fields[4].equals(localAddress)) {
                preferredCandidates.add(line);
            }
        }
        StringBuilder result = new StringBuilder();
        for (String line : lines) {
            if (line.startsWith("a=fingerprint:")
                    && !line.startsWith("a=fingerprint:sha-256 ")) {
                continue;
            }
            if (line.startsWith("a=candidate:") && !preferredCandidates.isEmpty()
                    && !preferredCandidates.contains(line)) {
                continue;
            }
            if (!line.isEmpty()) {
                result.append(line).append("\r\n");
            }
        }
        return result.toString();
    }

    private static String routeAddress(String peerAddress) {
        try (DatagramSocket route = new DatagramSocket()) {
            route.connect(InetAddress.getByName(peerAddress), 9);
            return route.getLocalAddress().getHostAddress();
        } catch (IOException exception) {
            return "";
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        synchronized (this) {
            if (timeout != null) {
                timeout.cancel(false);
            }
        }
        // Native WebRTC objects must be disposed outside their callbacks.
        timers.execute(() -> {
            if (reliableChannel != null) {
                reliableChannel.unregisterObserver();
                reliableChannel.close();
                reliableChannel.dispose();
            }
            if (connection != null) connection.dispose();
        });
        listener.onClosed(this);
    }

    private final class Observer implements PeerConnection.Observer {
        @Override
        public void onSignalingChange(PeerConnection.SignalingState state) {}

        @Override
        public void onIceConnectionChange(PeerConnection.IceConnectionState state) {
            if (state == PeerConnection.IceConnectionState.CONNECTED
                    || state == PeerConnection.IceConnectionState.COMPLETED) {
                listener.onStatus("WebRTC-Verbindung hergestellt.");
            } else if (state == PeerConnection.IceConnectionState.FAILED
                    || state == PeerConnection.IceConnectionState.CLOSED) {
                close();
            }
        }

        @Override
        public void onIceConnectionReceivingChange(boolean receiving) {}

        @Override
        public void onIceGatheringChange(PeerConnection.IceGatheringState state) {
            if (state == PeerConnection.IceGatheringState.COMPLETE) {
                sendAnswerIfReady();
            }
        }

        @Override
        public void onIceCandidate(IceCandidate candidate) {}

        @Override
        public void onIceCandidatesRemoved(IceCandidate[] candidates) {}

        @Override
        public void onAddStream(MediaStream stream) {}

        @Override
        public void onRemoveStream(MediaStream stream) {}

        @Override
        public void onDataChannel(DataChannel channel) {
            WebRtcSession.this.onDataChannel(channel);
        }

        @Override
        public void onRenegotiationNeeded() {}

        @Override
        public void onAddTrack(RtpReceiver receiver, MediaStream[] streams) {}
    }

    private abstract static class SdpObserverAdapter implements SdpObserver {
        @Override
        public void onCreateFailure(String error) {}

        @Override
        public void onSetFailure(String error) {}

        @Override
        public void onCreateSuccess(SessionDescription description) {}

        @Override
        public void onSetSuccess() {}
    }

}
