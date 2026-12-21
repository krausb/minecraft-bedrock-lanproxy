package de.minecraft.lanproxy.protocol;

import de.minecraft.lanproxy.domain.ServerAddress;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Map;
import java.util.function.Consumer;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

public final class BedrockSession {
    private final int protocol;

    public static boolean supports(int protocol) {
        return protocol == 2225 || protocol == 2259;
    }

    public static final class VersionMismatch extends IllegalArgumentException {
        public VersionMismatch(int client, int server) {
            super("Client-Protokoll " + client + " passt nicht zum Server-Protokoll " + server
                    + ". " + (client < server ? "Minecraft auf dem Client aktualisieren."
                    : "Serverversion prüfen und gegebenenfalls aktualisieren."));
        }
    }

    public static String serverWarning(int protocol) {
        return "Die App unterstützt Server-Protokoll " + protocol
                + " nicht. Unterstützt sind 2225 und 2259. App-Update prüfen.";
    }
    private static final int MAX_BATCH = 4 << 20;
    private static final int COMPRESSION_THRESHOLD = 256;

    private final ServerAddress target;
    private final Map<String, byte[]> templates;
    private final Consumer<byte[]> send;
    private int expected = 193;
    private boolean compressed;
    private final ByteArrayOutputStream pending = new ByteArrayOutputStream();
    private int remaining;
    private boolean transferred;

    public BedrockSession(
            ServerAddress target, int protocol,
            Map<String, byte[]> templates,
            Consumer<byte[]> send) {
        if (!supports(protocol)) throw new IllegalArgumentException("Unbekanntes Spielprotokoll");
        this.protocol = protocol;
        this.target = target;
        this.templates = templates;
        this.send = send;
    }

    public void receive(byte[] message) {
        if (transferred) {
            return;
        }
        if (message == null || message.length < 2) {
            throw new IllegalArgumentException("Ungültiges NetherNet-Datenkanalsegment");
        }
        int nextRemaining = message[0] & 0xff;
        if (remaining > 0 && nextRemaining != remaining - 1) {
            throw new IllegalArgumentException("Unerwartete NetherNet-Segmentnummer");
        }
        if (pending.size() + message.length - 1 > MAX_BATCH) {
            throw new IllegalArgumentException("NetherNet-Batch zu groß");
        }
        pending.write(message, 1, message.length - 1);
        remaining = nextRemaining;
        if (remaining != 0) {
            return;
        }

        byte[] batch = pending.toByteArray();
        pending.reset();
        for (BedrockPacket packet : decodeBatch(batch, compressed)) {
            if (packet.id == expected) {
                reply(packet.id, packet.payload);
            }
        }
    }

    public boolean transferred() {
        return transferred;
    }

    private void reply(int packetId, byte[] payload) {
        if (packetId == 193) {
            if (payload.length != 4) throw new IllegalArgumentException("Ungültige Protokollangabe");
            int client = ByteBuffer.wrap(payload).order(ByteOrder.BIG_ENDIAN).getInt();
            if (client <= 0) throw new IllegalArgumentException("Ungültige Protokollnummer");
            if (client != protocol) throw new VersionMismatch(client, protocol);
            sendFrames(new BedrockPacket(143, littleEndianSettings()));
            compressed = true;
            expected = 1;
        } else if (packetId == 1) {
            sendFrames(new BedrockPacket(2, new byte[4]));
            sendFrames(new BedrockPacket(6, template("tplPacksInfo")));
            expected = 8;
        } else if (packetId == 8) {
            long status = new ProtocolReader(payload).varUInt();
            if (status == 0) {
                throw new IllegalArgumentException("Client hat Resource Packs abgelehnt");
            } else if (status == 3) {
                sendFrames(
                        new BedrockPacket(313, template("tpl313")),
                        new BedrockPacket(337, template("tpl337")),
                        new BedrockPacket(11, template("tplStartGame")),
                        new BedrockPacket(162, template("tplItemRegistry")));
                expected = 69;
            } else if (status == 1 || status == 2) {
                sendFrames(new BedrockPacket(7, template("tplPackStack")));
            } else {
                throw new IllegalArgumentException("Unbekannter Resource-Pack-Status " + status);
            }
        } else if (packetId == 69) {
            sendFrames(
                    new BedrockPacket(70, template("tplChunkRadius")),
                    new BedrockPacket(2, new byte[] {0, 0, 0, 3}),
                    new BedrockPacket(145, template("tpl145")));
            expected = 113;
        } else if (packetId == 113) {
            sendBatch(new byte[][] {
                    TransferPacket.create(target.host(), target.port(), protocol)
            });
            transferred = true;
        }
    }

    private byte[] template(String name) {
        byte[] value = templates.get(name);
        if (value == null) {
            throw new IllegalStateException("Fehlende Bedrock-Paketvorlage: " + name);
        }
        return value;
    }

    private void sendFrames(BedrockPacket... frames) {
        byte[][] packets = new byte[frames.length][];
        for (int index = 0; index < frames.length; index++) {
            ProtocolWriter frame = new ProtocolWriter();
            frame.varUInt(frames[index].id);
            frame.bytes(frames[index].payload);
            packets[index] = frame.toByteArray();
        }
        sendBatch(packets);
    }

    private void sendBatch(byte[][] packets) {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        for (byte[] packet : packets) {
            ProtocolWriter framed = new ProtocolWriter();
            framed.varUInt(packet.length);
            framed.bytes(packet);
            byte[] frame = framed.toByteArray();
            data.write(frame, 0, frame.length);
        }
        byte[] batch = data.toByteArray();
        ByteArrayOutputStream message = new ByteArrayOutputStream();
        message.write(0);
        if (compressed) {
            if (batch.length < COMPRESSION_THRESHOLD) {
                message.write(0xff);
                message.write(batch, 0, batch.length);
            } else {
                message.write(0);
                byte[] zipped = deflate(batch);
                message.write(zipped, 0, zipped.length);
            }
        } else {
            message.write(batch, 0, batch.length);
        }
        send.accept(message.toByteArray());
    }

    private byte[] littleEndianSettings() {
        return ByteBuffer.allocate(protocol == 2259 ? 11 : 10)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putShort((short) COMPRESSION_THRESHOLD)
                .putShort((short) 0)
                .put((byte) 0)
                .put((byte) 0)
                .putFloat(0)
                .array();
    }

    private static byte[] deflate(byte[] data) {
        Deflater deflater = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
        try {
            deflater.setInput(data);
            deflater.finish();
            ByteArrayOutputStream result = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            while (!deflater.finished()) {
                int count = deflater.deflate(buffer);
                if (count == 0 && deflater.needsInput()) {
                    throw new IllegalArgumentException("Bedrock-Batch konnte nicht komprimiert werden");
                }
                result.write(buffer, 0, count);
            }
            return result.toByteArray();
        } finally {
            deflater.end();
        }
    }

    private static java.util.List<BedrockPacket> decodeBatch(byte[] raw, boolean compressed) {
        byte[] data = raw;
        if (data.length == 0) {
            throw new IllegalArgumentException("Leerer Bedrock-Batch");
        }
        if (compressed) {
            int algorithm = data[0] & 0xff;
            if (algorithm == 0) {
                data = inflate(data);
            } else if (algorithm == 0xff) {
                data = java.util.Arrays.copyOfRange(data, 1, data.length);
            } else {
                throw new IllegalArgumentException("Unbekannter Bedrock-Kompressionsalgorithmus");
            }
        }

        java.util.ArrayList<BedrockPacket> packets = new java.util.ArrayList<>();
        ProtocolReader batchReader = new ProtocolReader(data);
        while (batchReader.remaining() > 0) {
            long size = batchReader.varUInt();
            if (size == 0 || size > batchReader.remaining()) {
                throw new IllegalArgumentException("Ungültige Bedrock-Paketlänge");
            }
            ProtocolReader packetReader = new ProtocolReader(batchReader.bytes((int) size));
            long header = packetReader.varUInt();
            packets.add(new BedrockPacket(
                    (int) (header & 0x3ff),
                    packetReader.bytes(packetReader.remaining())));
        }
        return packets;
    }

    private static byte[] inflate(byte[] batch) {
        Inflater inflater = new Inflater(true);
        try {
            inflater.setInput(batch, 1, batch.length - 1);
            ByteArrayOutputStream result = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            while (!inflater.finished()) {
                int count = inflater.inflate(buffer);
                if (count > 0) {
                    if (result.size() + count > MAX_BATCH) {
                        throw new IllegalArgumentException("DEFLATE-Batch zu groß");
                    }
                    result.write(buffer, 0, count);
                } else if (inflater.needsDictionary() || inflater.needsInput()) {
                    throw new IllegalArgumentException("Ungültiger DEFLATE-Batch");
                }
            }
            if (inflater.getRemaining() != 0) {
                throw new IllegalArgumentException("Ungültiger DEFLATE-Batch");
            }
            return result.toByteArray();
        } catch (DataFormatException exception) {
            throw new IllegalArgumentException("Ungültiger DEFLATE-Batch", exception);
        } finally {
            inflater.end();
        }
    }

    private static final class BedrockPacket {
        private final int id;
        private final byte[] payload;

        private BedrockPacket(int id, byte[] payload) {
            this.id = id;
            this.payload = payload;
        }
    }
}
