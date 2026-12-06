package app.template.extension.zalo.buglog;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.Test;

public class TombstoneParserTest {
    @Test
    public void extractsFaultingThreadAfterManyIdleThreads() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeString(out, 2, "Redmi/veux_global/veux:13/TKQ1");
        writeString(out, 4, "2026-12-06 08:48:47.133+0700");
        writeVarintField(out, 5, 30791);
        writeVarintField(out, 6, 31999);
        writeString(out, 9, "com.zing.zalo");

        ByteArrayOutputStream signal = new ByteArrayOutputStream();
        writeVarintField(signal, 1, 11);
        writeString(signal, 2, "SIGSEGV");
        writeVarintField(signal, 3, 2);
        writeString(signal, 4, "SEGV_ACCERR");
        writeVarintField(signal, 8, 1);
        writeVarintField(signal, 9, 0x7a12340028L);
        writeMessage(out, 10, signal.toByteArray());

        writeString(out, 14, "Check failed: audio_buffer != nullptr");
        ByteArrayOutputStream cause = new ByteArrayOutputStream();
        writeString(cause, 1, "null pointer dereference");
        writeMessage(out, 15, cause.toByteArray());

        // 25 idle threads placed before the crashing thread.
        for (int i = 0; i < 25; i++) {
            writeThreadMapEntry(out, 31000 + i, "Z:ChatWorker-" + i,
                frame(0x1234L, "syscall", 16, "/apex/com.android.runtime/lib64/bionic/libc.so"));
        }

        // Main thread (tid == pid).
        writeThreadMapEntry(out, 30791, "main",
            frame(0xabcdL, "android.os.MessageQueue.nativePollOnce", 0, "/system/lib64/libandroid_runtime.so"));

        // Actual crashing thread (tid == 31999).
        writeThreadMapEntry(out, 31999, "ZRTC-AudioRec",
            frame(0x55aa00L, "zrtc_audio_write_pcm", 48, "/data/app/~~abc/com.zing.zalo/lib/arm64/libzrtc.so"),
            frame(0x112200L, "com.vng.zing.vn.zrtc.PeerJNI.zrtc_peer_start_record_audio", 12, "/data/app/~~abc/com.zing.zalo/oat/arm64/base.odex"));

        String parsed = TombstoneParser.parse(out.toByteArray());
        assertNotNull(parsed);
        assertTrue(parsed.contains("signal 11 (SIGSEGV), code 2 (SEGV_ACCERR), fault addr 0x7a12340028"));
        assertTrue(parsed.contains("abort: Check failed: audio_buffer != nullptr"));
        assertTrue(parsed.contains("cause: null pointer dereference"));
        assertTrue(parsed.contains("crashing thread (tid 31999, ZRTC-AudioRec):"));
        assertTrue(parsed.contains("libzrtc.so (zrtc_audio_write_pcm+48)"));
        assertTrue(parsed.contains("main thread (tid 30791, main):"));
        assertFalse(parsed.contains("Z:ChatWorker-0"));
        assertFalse(parsed.contains("/data/app/"));

        List<Attribution.Frame> frames = Attribution.framesOf(parsed);
        assertTrue(frames.stream().anyMatch(f ->
            "com.vng.zing.vn.zrtc.PeerJNI".equals(f.className)
                && "zrtc_peer_start_record_audio".equals(f.methodName)));
    }

    @Test
    public void keepsParsedDataWhenTruncatedAtEnd() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeVarintField(out, 5, 100);
        writeVarintField(out, 6, 200);
        ByteArrayOutputStream signal = new ByteArrayOutputStream();
        writeVarintField(signal, 1, 11);
        writeString(signal, 2, "SIGSEGV");
        writeMessage(out, 10, signal.toByteArray());
        writeThreadMapEntry(out, 200, "VoipAudio",
            frame(0x10L, "record_frame", 8, "/data/app/x/libzrtc.so"));
        // Append an incomplete trailing length-delimited thread entry (field 16, claims 500 bytes).
        writeVarint(out, (16L << 3) | 2);
        writeVarint(out, 500);
        out.write(1);
        out.write(2);

        String parsed = TombstoneParser.parse(out.toByteArray());
        assertNotNull(parsed);
        assertTrue(parsed.contains("SIGSEGV"));
        assertTrue(parsed.contains("libzrtc.so (record_frame+8)"));
    }

    @Test
    public void returnsNullForPlainTextOrEmptyInput() {
        assertNull(TombstoneParser.parse(null));
        assertNull(TombstoneParser.parse(new byte[0]));
        assertNull(TombstoneParser.parse("not a protobuf tombstone".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    public void stripsDirectoryPrefixesFromLibraryNames() {
        assertEquals("libzrtc.so", TombstoneParser.libraryLabel("/data/app/~~xyz/com.zing.zalo/lib/arm64/libzrtc.so"));
        assertEquals("libc.so", TombstoneParser.libraryLabel("libc.so"));
        assertEquals("<unknown>", TombstoneParser.libraryLabel(""));
        assertEquals("<unknown>", TombstoneParser.libraryLabel(null));
    }

    private static void writeThreadMapEntry(ByteArrayOutputStream out, int tid, String name, byte[]... frames) {
        ByteArrayOutputStream thread = new ByteArrayOutputStream();
        writeVarintField(thread, 1, tid);
        writeString(thread, 2, name);
        for (byte[] frame : frames) writeMessage(thread, 4, frame);

        ByteArrayOutputStream entry = new ByteArrayOutputStream();
        writeVarintField(entry, 1, tid);
        writeMessage(entry, 2, thread.toByteArray());
        writeMessage(out, 16, entry.toByteArray());
    }

    private static byte[] frame(long relPc, String fn, long fnOffset, String file) {
        ByteArrayOutputStream frame = new ByteArrayOutputStream();
        writeVarintField(frame, 1, relPc);
        writeString(frame, 4, fn);
        writeVarintField(frame, 5, fnOffset);
        writeString(frame, 6, file);
        return frame.toByteArray();
    }

    private static void writeVarintField(ByteArrayOutputStream out, int field, long value) {
        writeVarint(out, ((long) field << 3));
        writeVarint(out, value);
    }

    private static void writeString(ByteArrayOutputStream out, int field, String value) {
        writeMessage(out, field, value.getBytes(StandardCharsets.UTF_8));
    }

    private static void writeMessage(ByteArrayOutputStream out, int field, byte[] payload) {
        writeVarint(out, ((long) field << 3) | 2);
        writeVarint(out, payload.length);
        out.write(payload, 0, payload.length);
    }

    private static void writeVarint(ByteArrayOutputStream out, long value) {
        long v = value;
        while ((v & ~0x7FL) != 0L) {
            out.write((int) ((v & 0x7F) | 0x80));
            v >>>= 7;
        }
        out.write((int) v);
    }
}
