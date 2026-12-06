package app.template.extension.zalo.buglog;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Minimal, dependency-free reader for Android 12+ native crash tombstones encoded with
 * {@code system/core/debuggerd/proto/tombstone.proto}. Extracts the crashing signal, fault
 * address, abort message, causes and the faulting thread's backtrace so the bug log keeps the
 * actual crash site instead of filling its budget with idle worker threads.
 *
 * <p>Android-free so it can be unit tested directly on the JVM.
 */
final class TombstoneParser {
    private TombstoneParser() { }

    private static final int MAX_CRASH_FRAMES = 64;
    private static final int MAX_EXTRA_FRAMES = 16;

    // Tombstone top-level field numbers (tombstone.proto).
    private static final int F_BUILD_FINGERPRINT = 2;
    private static final int F_TIMESTAMP = 4;
    private static final int F_PID = 5;
    private static final int F_TID = 6;
    private static final int F_COMMAND_LINE = 9;
    private static final int F_SIGNAL_INFO = 10;
    private static final int F_ABORT_MESSAGE = 14;
    private static final int F_CAUSES = 15;
    private static final int F_THREADS = 16;

    // Signal field numbers.
    private static final int S_NUMBER = 1;
    private static final int S_NAME = 2;
    private static final int S_CODE = 3;
    private static final int S_CODE_NAME = 4;
    private static final int S_HAS_FAULT_ADDRESS = 8;
    private static final int S_FAULT_ADDRESS = 9;

    // Thread field numbers.
    private static final int T_ID = 1;
    private static final int T_NAME = 2;
    private static final int T_BACKTRACE = 4;

    // BacktraceFrame field numbers.
    private static final int B_REL_PC = 1;
    private static final int B_FUNCTION_NAME = 4;
    private static final int B_FUNCTION_OFFSET = 5;
    private static final int B_FILE_NAME = 6;

    /**
     * Formats an Android protobuf tombstone into a compact human-readable summary focused on the
     * faulting thread, or returns {@code null} if {@code data} does not look like a tombstone.
     */
    static String parse(byte[] data) {
        if (data == null || data.length == 0) return null;
        try {
            Parsed parsed = decode(data, 0, data.length);
            if (parsed == null) return null;
            return format(parsed);
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    private static final class Parsed {
        String buildFingerprint;
        String timestamp;
        int pid;
        int tid;
        String process;
        int signalNumber;
        String signalName;
        int signalCode;
        String signalCodeName;
        boolean hasFaultAddress;
        long faultAddress;
        String abortMessage;
        final List<String> causes = new ArrayList<>();
        ThreadInfo crashingThread;
        ThreadInfo mainThread;
        int totalThreads;
    }

    private static final class ThreadInfo {
        int id;
        String name;
        final List<FrameInfo> frames = new ArrayList<>();
    }

    private static final class FrameInfo {
        long relPc;
        String functionName;
        long functionOffset;
        String fileName;
    }

    private static Parsed decode(byte[] data, int offset, int end) {
        Parsed out = new Parsed();
        List<int[]> threadSpans = new ArrayList<>();
        Cursor cursor = new Cursor(data, offset, end);
        try {
            while (cursor.hasMore()) {
                long tag = cursor.readVarint();
                if (tag <= 0) return null;
                int field = (int) (tag >>> 3);
                int wire = (int) (tag & 7);
                if (field <= 0) return null;
                if (wire == 0) {
                    long value = cursor.readVarint();
                    if (field == F_PID) out.pid = (int) value;
                    else if (field == F_TID) out.tid = (int) value;
                } else if (wire == 2) {
                    int len = cursor.readLength();
                    int start = cursor.pos;
                    int limit = start + len;
                    cursor.pos = limit;
                    switch (field) {
                        case F_BUILD_FINGERPRINT:
                            out.buildFingerprint = utf8(data, start, len);
                            break;
                        case F_TIMESTAMP:
                            out.timestamp = utf8(data, start, len);
                            break;
                        case F_COMMAND_LINE:
                            if (out.process == null) out.process = utf8(data, start, len);
                            break;
                        case F_SIGNAL_INFO:
                            decodeSignal(data, start, limit, out);
                            break;
                        case F_ABORT_MESSAGE:
                            out.abortMessage = utf8(data, start, len);
                            break;
                        case F_CAUSES:
                            String cause = decodeCause(data, start, limit);
                            if (cause != null && !cause.isEmpty()) out.causes.add(cause);
                            break;
                        case F_THREADS:
                            out.totalThreads++;
                            threadSpans.add(new int[] { start, limit });
                            break;
                        default:
                            break;
                    }
                } else if (!cursor.skip(wire)) {
                    return null;
                }
            }
        } catch (IllegalArgumentException truncated) {
            // Keep all complete fields parsed before a stream-size cutoff.
        }

        if (out.signalName == null && out.signalNumber == 0 && out.abortMessage == null
                && out.causes.isEmpty() && threadSpans.isEmpty()) {
            return null;
        }

        for (int[] span : threadSpans) {
            decodeThreadEntry(data, span[0], span[1], out);
        }
        return out;
    }

    private static void decodeSignal(byte[] data, int start, int end, Parsed out) {
        Cursor cursor = new Cursor(data, start, end);
        while (cursor.hasMore()) {
            long tag = cursor.readVarint();
            if (tag <= 0) return;
            int field = (int) (tag >>> 3);
            int wire = (int) (tag & 7);
            if (wire == 0) {
                long value = cursor.readVarint();
                switch (field) {
                    case S_NUMBER: out.signalNumber = (int) value; break;
                    case S_CODE: out.signalCode = (int) value; break;
                    case S_HAS_FAULT_ADDRESS: out.hasFaultAddress = value != 0; break;
                    case S_FAULT_ADDRESS: out.faultAddress = value; break;
                    default: break;
                }
            } else if (wire == 2) {
                int len = cursor.readLength();
                int pos = cursor.pos;
                cursor.pos = pos + len;
                if (field == S_NAME) out.signalName = utf8(data, pos, len);
                else if (field == S_CODE_NAME) out.signalCodeName = utf8(data, pos, len);
            } else if (!cursor.skip(wire)) {
                return;
            }
        }
    }

    private static String decodeCause(byte[] data, int start, int end) {
        Cursor cursor = new Cursor(data, start, end);
        while (cursor.hasMore()) {
            long tag = cursor.readVarint();
            if (tag <= 0) return null;
            int field = (int) (tag >>> 3);
            int wire = (int) (tag & 7);
            if (wire == 2) {
                int len = cursor.readLength();
                int pos = cursor.pos;
                cursor.pos = pos + len;
                if (field == 1) return utf8(data, pos, len);
            } else if (!cursor.skip(wire)) {
                return null;
            }
        }
        return null;
    }

    private static void decodeThreadEntry(byte[] data, int start, int end, Parsed out) {
        Cursor cursor = new Cursor(data, start, end);
        int keyTid = 0;
        int valueStart = -1;
        int valueEnd = -1;
        while (cursor.hasMore()) {
            long tag = cursor.readVarint();
            if (tag <= 0) return;
            int field = (int) (tag >>> 3);
            int wire = (int) (tag & 7);
            if (field == 1 && wire == 0) {
                keyTid = (int) cursor.readVarint();
            } else if (field == 2 && wire == 2) {
                int len = cursor.readLength();
                valueStart = cursor.pos;
                valueEnd = valueStart + len;
                cursor.pos = valueEnd;
            } else if (!cursor.skip(wire)) {
                return;
            }
        }
        if (valueStart < 0) return;
        boolean wantCrash = out.tid != 0 && keyTid == out.tid;
        boolean wantMain = out.pid != 0 && keyTid == out.pid && out.tid != out.pid && out.mainThread == null;
        if (!wantCrash && !wantMain) return;
        ThreadInfo thread = decodeThread(data, valueStart, valueEnd, wantCrash ? MAX_CRASH_FRAMES : MAX_EXTRA_FRAMES);
        if (thread.id == 0) thread.id = keyTid;
        if (wantCrash) out.crashingThread = thread;
        else out.mainThread = thread;
    }

    private static ThreadInfo decodeThread(byte[] data, int start, int end, int maxFrames) {
        ThreadInfo info = new ThreadInfo();
        Cursor cursor = new Cursor(data, start, end);
        while (cursor.hasMore()) {
            long tag = cursor.readVarint();
            if (tag <= 0) break;
            int field = (int) (tag >>> 3);
            int wire = (int) (tag & 7);
            if (field == T_ID && wire == 0) {
                info.id = (int) cursor.readVarint();
            } else if (wire == 2) {
                int len = cursor.readLength();
                int pos = cursor.pos;
                cursor.pos = pos + len;
                if (field == T_NAME) {
                    info.name = utf8(data, pos, len);
                } else if (field == T_BACKTRACE && info.frames.size() < maxFrames) {
                    info.frames.add(decodeFrame(data, pos, pos + len));
                }
            } else if (!cursor.skip(wire)) {
                break;
            }
        }
        return info;
    }

    private static FrameInfo decodeFrame(byte[] data, int start, int end) {
        FrameInfo frame = new FrameInfo();
        Cursor cursor = new Cursor(data, start, end);
        while (cursor.hasMore()) {
            long tag = cursor.readVarint();
            if (tag <= 0) break;
            int field = (int) (tag >>> 3);
            int wire = (int) (tag & 7);
            if (wire == 0) {
                long value = cursor.readVarint();
                if (field == B_REL_PC) frame.relPc = value;
                else if (field == B_FUNCTION_OFFSET) frame.functionOffset = value;
            } else if (wire == 2) {
                int len = cursor.readLength();
                int pos = cursor.pos;
                cursor.pos = pos + len;
                if (field == B_FUNCTION_NAME) frame.functionName = utf8(data, pos, len);
                else if (field == B_FILE_NAME) frame.fileName = utf8(data, pos, len);
            } else if (!cursor.skip(wire)) {
                break;
            }
        }
        return frame;
    }

    private static String format(Parsed p) {
        StringBuilder out = new StringBuilder();
        if (p.buildFingerprint != null && !p.buildFingerprint.isEmpty()) {
            out.append("  build: ").append(p.buildFingerprint).append('\n');
        }
        if (p.timestamp != null && !p.timestamp.isEmpty()) {
            out.append("  timestamp: ").append(p.timestamp).append('\n');
        }
        if (p.pid != 0 || p.tid != 0 || p.process != null) {
            out.append("  pid: ").append(p.pid).append(", tid: ").append(p.tid);
            if (p.crashingThread != null && p.crashingThread.name != null && !p.crashingThread.name.isEmpty()) {
                out.append(", name: ").append(p.crashingThread.name);
            }
            if (p.process != null && !p.process.isEmpty()) {
                out.append(" >>> ").append(p.process).append(" <<<");
            }
            out.append('\n');
        }
        if (p.signalName != null || p.signalNumber != 0) {
            out.append("  signal ").append(p.signalNumber);
            if (p.signalName != null) out.append(" (").append(p.signalName).append(')');
            out.append(", code ").append(p.signalCode);
            if (p.signalCodeName != null) out.append(" (").append(p.signalCodeName).append(')');
            if (p.hasFaultAddress) {
                out.append(", fault addr 0x").append(Long.toHexString(p.faultAddress));
            }
            out.append('\n');
        }
        if (p.abortMessage != null && !p.abortMessage.isEmpty()) {
            out.append("  abort: ").append(p.abortMessage).append('\n');
        }
        for (String cause : p.causes) {
            out.append("  cause: ").append(cause).append('\n');
        }
        if (p.crashingThread != null) {
            appendThread(out, "crashing thread", p.crashingThread);
        } else if (p.tid != 0) {
            out.append("  crashing thread tid=").append(p.tid)
                .append(" not found among ").append(p.totalThreads).append(" threads\n");
        }
        if (p.mainThread != null) {
            appendThread(out, "main thread", p.mainThread);
        }
        return out.length() == 0 ? null : out.toString();
    }

    private static void appendThread(StringBuilder out, String label, ThreadInfo thread) {
        out.append("  ").append(label).append(" (tid ").append(thread.id);
        if (thread.name != null && !thread.name.isEmpty()) {
            out.append(", ").append(thread.name);
        }
        out.append("):\n");
        for (int index = 0; index < thread.frames.size(); index++) {
            FrameInfo frame = thread.frames.get(index);
            out.append(String.format(Locale.US, "    #%02d pc %016x  %s",
                index, frame.relPc, libraryLabel(frame.fileName)));
            if (frame.functionName != null && !frame.functionName.isEmpty()) {
                out.append(" (").append(frame.functionName);
                if (frame.functionOffset > 0) out.append('+').append(frame.functionOffset);
                out.append(')');
            }
            out.append('\n');
        }
    }

    /**
     * Strips directory prefixes so {@link BugLogExport} path redaction never turns shared-library
     * names like {@code libzrtc.so} into {@code [path]}.
     */
    static String libraryLabel(String fileName) {
        if (fileName == null || fileName.isEmpty()) return "<unknown>";
        int slash = fileName.lastIndexOf('/');
        String base = slash >= 0 ? fileName.substring(slash + 1) : fileName;
        return base.isEmpty() ? "<unknown>" : base;
    }

    private static String utf8(byte[] data, int offset, int length) {
        return new String(data, offset, length, StandardCharsets.UTF_8);
    }

    private static final class Cursor {
        final byte[] data;
        int pos;
        final int end;

        Cursor(byte[] data, int pos, int end) {
            this.data = data;
            this.pos = pos;
            this.end = end;
        }

        boolean hasMore() {
            return pos < end;
        }

        long readVarint() {
            long result = 0L;
            int shift = 0;
            while (pos < end && shift < 64) {
                int b = data[pos++] & 0xFF;
                result |= (long) (b & 0x7F) << shift;
                if ((b & 0x80) == 0) return result;
                shift += 7;
            }
            throw new IllegalArgumentException("truncated varint");
        }

        int readLength() {
            long len = readVarint();
            if (len < 0 || len > end - pos) throw new IllegalArgumentException("bad length");
            return (int) len;
        }

        boolean skip(int wire) {
            switch (wire) {
                case 0:
                    readVarint();
                    return true;
                case 1:
                    if (end - pos < 8) return false;
                    pos += 8;
                    return true;
                case 2:
                    pos += readLength();
                    return true;
                case 5:
                    if (end - pos < 4) return false;
                    pos += 4;
                    return true;
                default:
                    return false;
            }
        }
    }
}
