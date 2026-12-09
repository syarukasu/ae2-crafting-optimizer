package com.syaru.ae2craftingoptimizer.order;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufInputStream;
import io.netty.buffer.ByteBufOutputStream;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import java.io.IOException;
import java.math.BigInteger;

/**
 * The order channel's fields on the wire, through netty's stream views of the buffer: ints and flags,
 * and a non-negative BigInteger as its length and two's-complement bytes, bounded on read.
 */
public final class BigWire {
    /** About 4900 decimal digits: any order up to {@code 10^1024} and its plan's byte count. */
    public static final int MAX_BYTES = 2048;

    private BigWire() {
    }

    public static void writeInt(ByteBuf buffer, int value) {
        try (ByteBufOutputStream out = new ByteBufOutputStream(buffer)) {
            out.writeInt(value);
        } catch (IOException e) {
            throw new EncoderException(e);
        }
    }

    public static void writeFlag(ByteBuf buffer, boolean value) {
        try (ByteBufOutputStream out = new ByteBufOutputStream(buffer)) {
            out.writeBoolean(value);
        } catch (IOException e) {
            throw new EncoderException(e);
        }
    }

    public static void write(ByteBuf buffer, BigInteger value) {
        byte[] bytes = value.toByteArray();
        try (ByteBufOutputStream out = new ByteBufOutputStream(buffer)) {
            out.writeInt(bytes.length);
            out.write(bytes);
        } catch (IOException e) {
            throw new EncoderException(e);
        }
    }

    public static BigInteger read(ByteBuf buffer) {
        int length = buffer.readInt();
        if (length <= 0 || length > MAX_BYTES || length > buffer.readableBytes()) {
            throw new DecoderException("amount of " + length + " bytes");
        }
        byte[] bytes = new byte[length];
        try (ByteBufInputStream in = new ByteBufInputStream(buffer)) {
            in.readFully(bytes);
        } catch (IOException e) {
            throw new DecoderException(e);
        }
        BigInteger value = new BigInteger(bytes);
        if (value.signum() < 0) {
            throw new DecoderException("negative amount");
        }
        return value;
    }
}
