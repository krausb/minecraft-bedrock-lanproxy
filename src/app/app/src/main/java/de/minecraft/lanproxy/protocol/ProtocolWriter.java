package de.minecraft.lanproxy.protocol;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

final class ProtocolWriter {
    private final ByteArrayOutputStream output = new ByteArrayOutputStream();

    void byteValue(int value) {
        output.write(value & 0xff);
    }

    void littleEndian16(int value) {
        byteValue(value);
        byteValue(value >>> 8);
    }

    void littleEndian32(long value) {
        for (int shift = 0; shift < 32; shift += 8) {
            byteValue((int) (value >>> shift));
        }
    }

    void littleEndian64(long value) {
        for (int shift = 0; shift < 64; shift += 8) {
            byteValue((int) (value >>> shift));
        }
    }

    void varUInt(long value) {
        if (value < 0 || value > 0xffff_ffffL) {
            throw new IllegalArgumentException("Wert außerhalb von uint32");
        }
        while (value >= 128) {
            byteValue((int) (value & 127) | 128);
            value >>>= 7;
        }
        byteValue((int) value);
    }

    void varInt(int value) {
        varUInt(Integer.toUnsignedLong((value << 1) ^ (value >> 31)));
    }

    void string(String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        varUInt(bytes.length);
        output.write(bytes, 0, bytes.length);
    }

    void bytes(byte[] value) {
        output.write(value, 0, value.length);
    }

    byte[] toByteArray() {
        return output.toByteArray();
    }
}
