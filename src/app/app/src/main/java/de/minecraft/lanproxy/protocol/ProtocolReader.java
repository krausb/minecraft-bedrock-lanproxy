package de.minecraft.lanproxy.protocol;

import java.nio.charset.StandardCharsets;

final class ProtocolReader {
    private final byte[] data;
    private int offset;

    ProtocolReader(byte[] data) {
        this.data = data;
    }

    int byteValue() {
        require(1);
        return data[offset++] & 0xff;
    }

    long littleEndian32() {
        require(4);
        long value = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            value |= (long) (data[offset++] & 0xff) << shift;
        }
        return value;
    }

    long varUInt() {
        long value = 0;
        for (int shift = 0; shift < 35; shift += 7) {
            int current = byteValue();
            if (shift == 28 && current > 15) {
                throw new IllegalArgumentException("Ungültiger Bedrock-VarUInt32");
            }
            value |= (long) (current & 127) << shift;
            if (current < 128) {
                return value;
            }
        }
        throw new IllegalArgumentException("Ungültiger Bedrock-VarUInt32");
    }

    byte[] bytes(int size) {
        if (size < 0) {
            throw new IllegalArgumentException("Negative Paketlänge");
        }
        require(size);
        byte[] result = new byte[size];
        System.arraycopy(data, offset, result, 0, size);
        offset += size;
        return result;
    }

    int remaining() {
        return data.length - offset;
    }

    private void require(int size) {
        if (size > data.length - offset) {
            throw new IllegalArgumentException("Unvollständiges Protokollfeld");
        }
    }
}
