package app.template.extension.zalo.call;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.TextureView;

import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import app.template.extension.zalo.buglog.ZenLog;
import app.template.extension.zalo.buglog.Patch;

/**
 * Video track of a 1-1 video-call recording.
 *
 * <p>Frame source: the patch hooks the start of {@code org.webrtc.TextureViewRenderer.renderFrame}
 * and calls {@link #onRender} with the renderer view and its name. No frame data is touched there;
 * only which view currently shows the remote / local video and when it last got a frame.
 *
 * <p>Encoding: a main-thread frame clock copies the two views with {@link TextureView#getBitmap(Bitmap)}
 * into reused bitmaps (skipped while the previous frame is still being drawn). A render thread
 * composes them onto a reused CPU bitmap and feeds YUV420 frames into a software H.264 encoder
 * ({@code c2.android.avc.encoder} when available), avoiding {@code Surface.lockHardwareCanvas()}
 * and hardware VPU contention with Zalo's live WebRTC video pipeline. A drain thread writes the
 * encoded samples to a video-only mp4 in the cache; the audio is muxed in at stop by
 * {@link VideoRecordingSaver}. While {@link CallScreen} says the call screen is not full screen
 * the recording is paused: nothing is drawn and the paused time is removed from the timestamps.
 */
public final class CallVideoCapture {
    private static final String TAG = "CallVideoCapture";
    private static final String MIME = MediaFormat.MIMETYPE_VIDEO_AVC;
    /** A view without a new frame for this long counts as camera off. */
    private static final long STALE_NS = 1_000_000_000L;
    private static final long PAUSE_TOAST_DELAY_MS = 800;

    // ---- renderer tracking (patch hook) ----

    private static final String[] NAMES = { "partnerView", "render_mini_view", "selfView", "capture_mini_view" };
    private static final int REMOTE_FULL = 0;
    private static final int REMOTE_MINI = 1;
    private static final int LOCAL_FULL = 2;
    private static final int LOCAL_MINI = 3;
    @SuppressWarnings("unchecked")
    private static final WeakReference<TextureView>[] VIEWS = new WeakReference[NAMES.length];
    private static final long[] LAST_FRAME_NS = new long[NAMES.length];
    private static volatile boolean listening;

    static {
        for (int index = 0; index < NAMES.length; index++) VIEWS[index] = new WeakReference<>(null);
    }

    /** Recording sessions turn the hook on; while off it returns after one volatile read. */
    static void setListening(boolean value) {
        listening = value;
    }

    /**
     * Patch hook at the start of TextureViewRenderer.renderFrame (native render thread, every frame
     * of every call video window). {@code name} is the renderer's resourceName.
     */
    public static void onRender(TextureView view, String name) {
        if (!listening || view == null || name == null) return;
        try {
            int slot = -1;
            for (int index = 0; index < NAMES.length; index++) {
                if (NAMES[index].equals(name)) {
                    slot = index;
                    break;
                }
            }
            if (slot < 0) return;
            if (VIEWS[slot].get() != view) VIEWS[slot] = new WeakReference<>(view);
            LAST_FRAME_NS[slot] = System.nanoTime();
        } catch (Throwable failure) {
            ZenLog.swallowedOnce(Patch.CALL_RECORDING, TAG, "render hook failed", failure);
        }
    }

    /** The most recently fed, laid-out view of a role (full-screen renderer preferred), or null. */
    private static TextureView live(int full, int mini, long now) {
        for (int slot : new int[] { full, mini }) {
            TextureView view = VIEWS[slot].get();
            if (view != null && now - LAST_FRAME_NS[slot] < STALE_NS && view.isAttachedToWindow()
                    && view.isAvailable() && view.getWidth() > 0 && view.getHeight() > 0) {
                return view;
            }
        }
        return null;
    }

    // ---- quality ----

    /** Thấp / Chuẩn / Cao. Default to 480p@15fps so software AVC stays lightweight during live calls. */
    static final int[][] QUALITIES = {
        { 480, 854, 15, 1_500_000 },
        { 720, 1280, 20, 3_000_000 },
        { 720, 1280, 30, 5_000_000 },
    };
    static final int DEFAULT_QUALITY = 0;

    // ---- session ----

    /** Outcome of {@link #finish()}. */
    static final class Result {
        final File file;    // video-only mp4, or null
        final boolean failed;

        Result(File file, boolean failed) {
            this.file = file;
            this.failed = failed;
        }
    }

    private static final class SelectedEncoder {
        final MediaCodec codec;
        final String name;
        final int colorFormat;
        final int width;
        final int height;

        SelectedEncoder(MediaCodec codec, String name, int colorFormat, int width, int height) {
            this.codec = codec;
            this.name = name;
            this.colorFormat = colorFormat;
            this.width = width;
            this.height = height;
        }
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final Context context;
    private final PauseTimeline timeline;
    private final String peerName;
    private final int width;
    private final int height;
    private final long periodMs;
    private final File file;
    private final MediaCodec codec;
    private final String codecName;
    private final int colorFormat;
    private final MediaMuxer muxer;
    private final HandlerThread renderThread;
    private final Handler render;
    private final Thread drainThread;

    // Reused CPU composition and YUV conversion buffers (render thread only).
    private final Bitmap frameBitmap;
    private final Canvas frameCanvas;
    private final int[] framePixels;
    private final byte[] yRow;
    private final byte[] uRow;
    private final byte[] vRow;

    private volatile boolean running = true;
    private volatile boolean failed;
    private volatile boolean renderBusy;
    private volatile boolean eosSignaled;
    private long lastInputPtsUs = -1; // render thread
    private int frames;               // drain thread
    private boolean muxerStarted;     // drain thread
    private long lastPtsUs = -1;      // drain thread
    private long nextTickAt;          // main thread
    private boolean pauseToastShown;  // main thread

    // Main thread writes these only while !renderBusy; the render thread reads them while renderBusy.
    private Bitmap remoteBitmap;
    private Bitmap localBitmap;
    private BitmapShader localShader;
    private boolean drawRemote;
    private boolean drawLocal;

    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint pipPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint namePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Rect source = new Rect();
    private final RectF target = new RectF();
    private final RectF pip = new RectF();
    private final Matrix shaderMatrix = new Matrix();

    private final Runnable tick = this::tick;
    private final Runnable pauseToast = this::showPauseToast;

    private CallVideoCapture(Context context, PauseTimeline timeline, String peerName, int[] quality, File file)
            throws IOException {
        this.context = context;
        this.timeline = timeline;
        this.peerName = peerName == null ? "" : peerName;
        this.periodMs = Math.max(1, 1000 / quality[2]);
        this.file = file;
        SelectedEncoder selected = createEncoder(quality);
        if (selected == null) {
            throw new IOException("no supported YUV420 AVC encoder for " + quality[0] + "x" + quality[1]);
        }
        width = selected.width;
        height = selected.height;
        codec = selected.codec;
        codecName = selected.name;
        colorFormat = selected.colorFormat;
        MediaMuxer output = null;
        try {
            codec.start();
            output = new MediaMuxer(file.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        } catch (IOException | RuntimeException failure) {
            codec.release();
            throw failure;
        }
        muxer = output;
        frameBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        frameCanvas = new Canvas(frameBitmap);
        framePixels = new int[width * height];
        yRow = new byte[width];
        uRow = new byte[width / 2];
        vRow = new byte[width / 2];
        renderThread = new HandlerThread("ZenCallVideoRender");
        renderThread.start();
        render = new Handler(renderThread.getLooper());
        drainThread = new Thread(this::drain, "ZenCallVideoDrain");
        drainThread.start();

        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(Math.max(1f, width / 360f));
        borderPaint.setColor(0x66FFFFFF);
        namePaint.setColor(Color.WHITE);
        namePaint.setTextAlign(Paint.Align.CENTER);
        namePaint.setTextSize(width * 0.06f);
        namePaint.setFakeBoldText(true);
    }

    /**
     * Selects and configures an AVC encoder with YUV420 byte-buffer input, preferring a software-only
     * encoder (e.g. {@code c2.android.avc.encoder}) so recording does not contend with Zalo WebRTC's
     * hardware VPU pipeline or trigger Qualcomm/HIDL surface crashes.
     */
    private static SelectedEncoder createEncoder(int[] quality) {
        List<MediaCodecInfo> software = new ArrayList<>();
        List<MediaCodecInfo> hardware = new ArrayList<>();
        try {
            MediaCodecInfo[] infos = new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos();
            for (MediaCodecInfo info : infos) {
                if (!info.isEncoder() || !supportsType(info, MIME)) continue;
                if (isSoftwareCodec(info)) software.add(info);
                else hardware.add(info);
            }
        } catch (RuntimeException failure) {
            ZenLog.w(Patch.CALL_RECORDING, TAG, "codec list query failed", failure);
        }
        List<MediaCodecInfo> ordered = new ArrayList<>(software.size() + hardware.size());
        ordered.addAll(software);
        ordered.addAll(hardware);
        for (MediaCodecInfo info : ordered) {
            int format = pickYuvColorFormat(info);
            if (format == 0) continue;
            SelectedEncoder configured = tryConfigure(info, format, quality);
            if (configured != null) return configured;
        }
        return null;
    }

    private static boolean supportsType(MediaCodecInfo info, String mime) {
        for (String type : info.getSupportedTypes()) {
            if (mime.equalsIgnoreCase(type)) return true;
        }
        return false;
    }

    private static boolean isSoftwareCodec(MediaCodecInfo info) {
        if (Build.VERSION.SDK_INT >= 29) {
            return info.isSoftwareOnly();
        }
        String name = info.getName().toLowerCase(Locale.US);
        return name.startsWith("c2.android.") || name.startsWith("omx.google.") || name.contains(".sw.");
    }

    private static int pickYuvColorFormat(MediaCodecInfo info) {
        int[] formats;
        try {
            formats = info.getCapabilitiesForType(MIME).colorFormats;
        } catch (RuntimeException failure) {
            return 0;
        }
        int[] preferred = {
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar,
        };
        for (int candidate : preferred) {
            for (int supported : formats) {
                if (supported == candidate) return candidate;
            }
        }
        return 0;
    }

    private static SelectedEncoder tryConfigure(MediaCodecInfo info, int colorFormat, int[] quality) {
        int alignedW = Math.max(16, (quality[0] / 16) * 16);
        int alignedH = Math.max(16, (quality[1] / 16) * 16);
        int[][] sizes = (alignedW == quality[0] && alignedH == quality[1])
            ? new int[][] { { alignedW, alignedH } }
            : new int[][] { { alignedW, alignedH }, { quality[0], quality[1] } };
        MediaCodecInfo.VideoCapabilities capabilities;
        try {
            capabilities = info.getCapabilitiesForType(MIME).getVideoCapabilities();
        } catch (RuntimeException failure) {
            return null;
        }
        for (int[] size : sizes) {
            if (capabilities != null && !capabilities.isSizeSupported(size[0], size[1])) continue;
            MediaCodec created = null;
            try {
                created = MediaCodec.createByCodecName(info.getName());
                MediaFormat format = MediaFormat.createVideoFormat(MIME, size[0], size[1]);
                format.setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat);
                format.setInteger(MediaFormat.KEY_BIT_RATE, quality[3]);
                format.setInteger(MediaFormat.KEY_FRAME_RATE, quality[2]);
                format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
                created.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                return new SelectedEncoder(created, info.getName(), colorFormat, size[0], size[1]);
            } catch (IOException | RuntimeException failure) {
                ZenLog.w(Patch.CALL_RECORDING, TAG,
                    "encoder " + info.getName() + " refused " + size[0] + "x" + size[1], failure);
                if (created != null) {
                    try {
                        created.release();
                    } catch (RuntimeException ignored) { }
                }
            }
        }
        return null;
    }

    /** Starts a capture session, or returns null when the encoder cannot be set up. */
    static CallVideoCapture start(Context context, int quality, String peerName, PauseTimeline timeline) {
        int[] chosen = QUALITIES[quality >= 0 && quality < QUALITIES.length ? quality : DEFAULT_QUALITY];
        File file = null;
        try {
            File dir = new File(context.getCacheDir(), "zen_call_rec");
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cache dir");
            file = File.createTempFile("video_", ".mp4", dir);
            CallVideoCapture capture = new CallVideoCapture(context, timeline, peerName, chosen, file);
            ZenLog.i(Patch.CALL_RECORDING, TAG, "video start " + capture.width + "x" + capture.height
                + " @" + chosen[2] + "fps " + chosen[3] / 1000 + "kbps codec=" + capture.codecName
                + " fmt=0x" + Integer.toHexString(capture.colorFormat));
            MAIN.post(() -> {
                capture.nextTickAt = SystemClock.uptimeMillis();
                capture.tick();
            });
            return capture;
        } catch (Throwable failure) {
            ZenLog.e(Patch.CALL_RECORDING, TAG, "video encoder setup failed", failure);
            if (file != null) //noinspection ResultOfMethodCallIgnored
                file.delete();
            return null;
        }
    }

    // ---- frame clock (main thread) ----

    private void tick() {
        if (!running) return;
        long nowUptime = SystemClock.uptimeMillis();
        nextTickAt += periodMs;
        if (nextTickAt <= nowUptime) nextTickAt = nowUptime + periodMs;
        MAIN.postAtTime(tick, nextTickAt);
        try {
            boolean foreground = CallScreen.isForeground(context);
            updatePause(foreground);
            if (!foreground || failed || renderBusy) return;
            long now = System.nanoTime();
            drawRemote = grab(live(REMOTE_FULL, REMOTE_MINI, now), true);
            drawLocal = grab(live(LOCAL_FULL, LOCAL_MINI, now), false);
            renderBusy = true;
            render.post(this::drawFrame);
        } catch (Throwable failure) {
            ZenLog.swallowedOnce(Patch.CALL_RECORDING, TAG, "frame tick failed", failure);
        }
    }

    private void updatePause(boolean foreground) {
        long now = System.nanoTime();
        if (foreground && timeline.isPaused()) {
            timeline.resume(now);
            MAIN.removeCallbacks(pauseToast);
            ZenLog.i(Patch.CALL_RECORDING, TAG, "resumed");
            if (pauseToastShown) {
                pauseToastShown = false;
                CallRecorder.toast("Tiếp tục ghi hình");
            }
            try {
                Bundle request = new Bundle();
                request.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
                codec.setParameters(request);
            } catch (RuntimeException failure) {
                ZenLog.swallowedOnce(Patch.CALL_RECORDING, TAG, "sync frame request failed", failure);
            }
        } else if (!foreground && !timeline.isPaused()) {
            timeline.pause(now);
            ZenLog.i(Patch.CALL_RECORDING, TAG, "paused");
            MAIN.removeCallbacks(pauseToast);
            MAIN.postDelayed(pauseToast, PAUSE_TOAST_DELAY_MS);
        }
    }

    /** Shown once a pause has lasted a moment, so a quick flicker of the screen state stays silent. */
    private void showPauseToast() {
        if (running && timeline.isPaused()) {
            pauseToastShown = true;
            CallRecorder.toast("Đã tạm dừng ghi hình và âm thanh, quay lại màn hình cuộc gọi để ghi tiếp");
        }
    }

    /** Copies a renderer view into the reused bitmap of its role; false when there is nothing to draw. */
    private boolean grab(TextureView view, boolean remote) {
        if (view == null) return false;
        int viewWidth = view.getWidth();
        int viewHeight = view.getHeight();
        int bitmapWidth;
        int bitmapHeight;
        if (remote) {
            // Cover the whole canvas, so the bitmap is never smaller than the output.
            float scale = Math.max(width / (float) viewWidth, height / (float) viewHeight);
            bitmapWidth = Math.max(1, Math.round(viewWidth * scale));
            bitmapHeight = Math.max(1, Math.round(viewHeight * scale));
        } else {
            bitmapWidth = Math.max(1, Math.round(width * 0.28f));
            bitmapHeight = Math.max(1, Math.min(Math.round(bitmapWidth * viewHeight / (float) viewWidth),
                Math.round(height * 0.4f)));
        }
        Bitmap bitmap = remote ? remoteBitmap : localBitmap;
        if (bitmap == null || bitmap.getWidth() != bitmapWidth || bitmap.getHeight() != bitmapHeight) {
            bitmap = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888);
            if (remote) {
                remoteBitmap = bitmap;
            } else {
                localBitmap = bitmap;
                localShader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                pipPaint.setShader(localShader);
            }
        }
        try {
            return view.getBitmap(bitmap) != null;
        } catch (RuntimeException failure) {
            ZenLog.swallowedOnce(Patch.CALL_RECORDING, TAG, "view copy failed", failure);
            return false;
        }
    }

    // ---- composition (render thread) ----

    private void drawFrame() {
        try {
            if (!running || failed) return;
            frameCanvas.drawColor(Color.BLACK);
            if (drawRemote) {
                Bitmap bitmap = remoteBitmap;
                float scale = Math.max(width / (float) bitmap.getWidth(), height / (float) bitmap.getHeight());
                int cropWidth = Math.min(bitmap.getWidth(), Math.round(width / scale));
                int cropHeight = Math.min(bitmap.getHeight(), Math.round(height / scale));
                int left = (bitmap.getWidth() - cropWidth) / 2;
                int top = (bitmap.getHeight() - cropHeight) / 2;
                source.set(left, top, left + cropWidth, top + cropHeight);
                target.set(0, 0, width, height);
                frameCanvas.drawBitmap(bitmap, source, target, bitmapPaint);
            } else {
                drawName(frameCanvas);
            }
            if (drawLocal) {
                Bitmap bitmap = localBitmap;
                float margin = width * 0.04f;
                float radius = width * 0.03f;
                pip.set(width - margin - bitmap.getWidth(), margin, width - margin, margin + bitmap.getHeight());
                shaderMatrix.setTranslate(pip.left, pip.top);
                localShader.setLocalMatrix(shaderMatrix);
                frameCanvas.drawRoundRect(pip, radius, radius, pipPaint);
                frameCanvas.drawRoundRect(pip, radius, radius, borderPaint);
            }
            frameBitmap.getPixels(framePixels, 0, width, 0, 0, width, height);
            feedFrame(nextInputPtsUs(System.nanoTime()));
        } catch (Throwable failure) {
            ZenLog.e(Patch.CALL_RECORDING, TAG, "drawing a frame failed", failure);
            failed = true;
        } finally {
            renderBusy = false;
        }
    }

    private long nextInputPtsUs(long nowNs) {
        long relative = nowNs - timeline.startNs();
        long pts = Math.max(0L, (relative - timeline.pausedBefore(relative)) / 1000L);
        if (pts <= lastInputPtsUs) pts = lastInputPtsUs + 1;
        lastInputPtsUs = pts;
        return pts;
    }

    private void feedFrame(long ptsUs) {
        int inputIndex = codec.dequeueInputBuffer(50_000);
        if (inputIndex < 0) return;
        ByteBuffer inputBuffer = codec.getInputBuffer(inputIndex);
        int bufferSize = inputBuffer != null ? inputBuffer.capacity() : 0;
        Image image = null;
        try {
            image = codec.getInputImage(inputIndex);
        } catch (RuntimeException ignored) {
            // Fall back to direct ByteBuffer layout below when getInputImage() is unsupported.
        }
        if (image != null) {
            Image.Plane[] planes = image.getPlanes();
            int written = writeArgbToYuvPlanes(
                framePixels, width, height,
                planes[0].getBuffer(), planes[0].getRowStride(), planes[0].getPixelStride(),
                planes[1].getBuffer(), planes[1].getRowStride(), planes[1].getPixelStride(),
                planes[2].getBuffer(), planes[2].getRowStride(), planes[2].getPixelStride(),
                yRow, uRow, vRow);
            int queueSize = bufferSize > 0 ? bufferSize : written;
            codec.queueInputBuffer(inputIndex, 0, queueSize, ptsUs, 0);
            return;
        }
        inputBuffer = codec.getInputBuffer(inputIndex);
        if (inputBuffer != null) {
            boolean semiPlanar = colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar;
            int written = writeArgbToBuffer(framePixels, width, height, inputBuffer, semiPlanar, yRow, uRow, vRow);
            codec.queueInputBuffer(inputIndex, 0, written, ptsUs, 0);
        } else {
            codec.queueInputBuffer(inputIndex, 0, 0, ptsUs, 0);
        }
    }

    /**
     * Converts ARGB_8888 pixels into BT.601 limited-range YUV420 planes, handling arbitrary planar
     * (I420/YV12) and semi-planar (NV12/NV21) row and pixel strides.
     */
    static int writeArgbToYuvPlanes(
            int[] argb, int width, int height,
            ByteBuffer yBuf, int yRowStride, int yPixStride,
            ByteBuffer uBuf, int uRowStride, int uPixStride,
            ByteBuffer vBuf, int vRowStride, int vPixStride,
            byte[] yRow, byte[] uRow, byte[] vRow) {
        int halfWidth = width / 2;
        int halfHeight = height / 2;
        boolean planarChroma = uPixStride == 1 && vPixStride == 1;
        for (int y = 0; y < height; y++) {
            int rowStart = y * width;
            if (yPixStride == 1) {
                for (int x = 0; x < width; x++) {
                    int px = argb[rowStart + x];
                    int r = (px >>> 16) & 0xFF;
                    int g = (px >>> 8) & 0xFF;
                    int b = px & 0xFF;
                    yRow[x] = (byte) (((66 * r + 129 * g + 25 * b + 128) >> 8) + 16);
                }
                yBuf.position(y * yRowStride);
                yBuf.put(yRow, 0, width);
            } else {
                int yBase = y * yRowStride;
                for (int x = 0; x < width; x++) {
                    int px = argb[rowStart + x];
                    int r = (px >>> 16) & 0xFF;
                    int g = (px >>> 8) & 0xFF;
                    int b = px & 0xFF;
                    yBuf.put(yBase + x * yPixStride, (byte) (((66 * r + 129 * g + 25 * b + 128) >> 8) + 16));
                }
            }
            if ((y & 1) == 0 && (y >> 1) < halfHeight) {
                int cy = y >> 1;
                int nextRowStart = (y + 1 < height ? y + 1 : y) * width;
                if (planarChroma) {
                    for (int cx = 0; cx < halfWidth; cx++) {
                        int x = cx << 1;
                        int p0 = argb[rowStart + x];
                        int p1 = argb[rowStart + x + 1];
                        int p2 = argb[nextRowStart + x];
                        int p3 = argb[nextRowStart + x + 1];
                        int r = (((p0 >>> 16) & 0xFF) + ((p1 >>> 16) & 0xFF)
                            + ((p2 >>> 16) & 0xFF) + ((p3 >>> 16) & 0xFF) + 2) >> 2;
                        int g = (((p0 >>> 8) & 0xFF) + ((p1 >>> 8) & 0xFF)
                            + ((p2 >>> 8) & 0xFF) + ((p3 >>> 8) & 0xFF) + 2) >> 2;
                        int b = ((p0 & 0xFF) + (p1 & 0xFF) + (p2 & 0xFF) + (p3 & 0xFF) + 2) >> 2;
                        uRow[cx] = (byte) (((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128);
                        vRow[cx] = (byte) (((112 * r - 94 * g - 18 * b + 128) >> 8) + 128);
                    }
                    uBuf.position(cy * uRowStride);
                    uBuf.put(uRow, 0, halfWidth);
                    vBuf.position(cy * vRowStride);
                    vBuf.put(vRow, 0, halfWidth);
                } else {
                    int uBase = cy * uRowStride;
                    int vBase = cy * vRowStride;
                    for (int cx = 0; cx < halfWidth; cx++) {
                        int x = cx << 1;
                        int p0 = argb[rowStart + x];
                        int p1 = argb[rowStart + x + 1];
                        int p2 = argb[nextRowStart + x];
                        int p3 = argb[nextRowStart + x + 1];
                        int r = (((p0 >>> 16) & 0xFF) + ((p1 >>> 16) & 0xFF)
                            + ((p2 >>> 16) & 0xFF) + ((p3 >>> 16) & 0xFF) + 2) >> 2;
                        int g = (((p0 >>> 8) & 0xFF) + ((p1 >>> 8) & 0xFF)
                            + ((p2 >>> 8) & 0xFF) + ((p3 >>> 8) & 0xFF) + 2) >> 2;
                        int b = ((p0 & 0xFF) + (p1 & 0xFF) + (p2 & 0xFF) + (p3 & 0xFF) + 2) >> 2;
                        uBuf.put(uBase + cx * uPixStride, (byte) (((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128));
                        vBuf.put(vBase + cx * vPixStride, (byte) (((112 * r - 94 * g - 18 * b + 128) >> 8) + 128));
                    }
                }
            }
        }
        return uPixStride >= 2
            ? yRowStride * height + uRowStride * halfHeight
            : yRowStride * height + uRowStride * halfHeight + vRowStride * halfHeight;
    }

    /** Fallback writer for encoders that do not expose {@link MediaCodec#getInputImage(int)}. */
    static int writeArgbToBuffer(
            int[] argb, int width, int height, ByteBuffer buf, boolean semiPlanar,
            byte[] yRow, byte[] uRow, byte[] vRow) {
        buf.clear();
        int ySize = width * height;
        int halfWidth = width / 2;
        int halfHeight = height / 2;
        int uvSize = halfWidth * halfHeight;
        ByteBuffer yView = buf.duplicate();
        yView.position(0);
        yView.limit(ySize);
        if (semiPlanar) {
            ByteBuffer uView = buf.duplicate();
            uView.position(ySize);
            uView.limit(ySize + 2 * uvSize);
            ByteBuffer vView = buf.duplicate();
            vView.position(ySize + 1);
            vView.limit(ySize + 2 * uvSize);
            writeArgbToYuvPlanes(argb, width, height,
                yView.slice(), width, 1,
                uView.slice(), width, 2,
                vView.slice(), width, 2,
                yRow, uRow, vRow);
        } else {
            ByteBuffer uView = buf.duplicate();
            uView.position(ySize);
            uView.limit(ySize + uvSize);
            ByteBuffer vView = buf.duplicate();
            vView.position(ySize + uvSize);
            vView.limit(ySize + 2 * uvSize);
            writeArgbToYuvPlanes(argb, width, height,
                yView.slice(), width, 1,
                uView.slice(), halfWidth, 1,
                vView.slice(), halfWidth, 1,
                yRow, uRow, vRow);
        }
        return ySize + 2 * uvSize;
    }

    /** Remote camera off: black background with the peer's name in the middle. */
    private void drawName(Canvas canvas) {
        if (peerName.isEmpty()) return;
        CharSequence text = TextUtils.ellipsize(peerName, namePaint, width * 0.85f, TextUtils.TruncateAt.END);
        float baseline = height / 2f - (namePaint.descent() + namePaint.ascent()) / 2f;
        canvas.drawText(text, 0, text.length(), width / 2f, baseline, namePaint);
    }

    // ---- encoder output (drain thread) ----

    private void drain() {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        int track = -1;
        long idleSinceEos = 0;
        try {
            while (true) {
                int index = codec.dequeueOutputBuffer(info, 10_000);
                if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (eosSignaled) {
                        if (idleSinceEos == 0) idleSinceEos = SystemClock.uptimeMillis();
                        else if (SystemClock.uptimeMillis() - idleSinceEos > 2000) break; // encoder never sent EOS
                    } else if (!running && failed) {
                        break;
                    }
                    continue;
                }
                idleSinceEos = 0;
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (muxerStarted) throw new IllegalStateException("format changed twice");
                    track = muxer.addTrack(codec.getOutputFormat());
                    muxer.start();
                    muxerStarted = true;
                    continue;
                }
                if (index < 0) continue;
                ByteBuffer encoded = codec.getOutputBuffer(index);
                if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) info.size = 0;
                if (info.size > 0 && muxerStarted && encoded != null) {
                    long pts = Math.max(0L, info.presentationTimeUs);
                    if (pts <= lastPtsUs) pts = lastPtsUs + 1;
                    lastPtsUs = pts;
                    info.presentationTimeUs = pts;
                    encoded.position(info.offset);
                    encoded.limit(info.offset + info.size);
                    muxer.writeSampleData(track, encoded, info);
                    frames++;
                }
                codec.releaseOutputBuffer(index, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
            }
        } catch (Throwable failure) {
            ZenLog.e(Patch.CALL_RECORDING, TAG, "video encoder failed", failure);
            failed = true;
        }
    }

    // ---- stop ----

    /** Stops the frame clock at once (any thread). */
    void halt() {
        running = false;
        MAIN.removeCallbacks(tick);
        MAIN.removeCallbacks(pauseToast);
    }

    /** Ends the stream and closes the file; blocking, call on a worker thread after {@link #halt()}. */
    Result finish() {
        halt();
        CountDownLatch flushed = new CountDownLatch(1);
        render.post(() -> {
            try {
                if (!failed) {
                    int inputIndex = codec.dequeueInputBuffer(500_000);
                    if (inputIndex >= 0) {
                        codec.queueInputBuffer(inputIndex, 0, 0, Math.max(0L, lastInputPtsUs),
                            MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                    } else {
                        ZenLog.w(Patch.CALL_RECORDING, TAG, "end of stream input buffer unavailable");
                    }
                }
            } catch (RuntimeException failure) {
                ZenLog.w(Patch.CALL_RECORDING, TAG, "end of stream failed", failure);
                failed = true;
            } finally {
                eosSignaled = true;
                flushed.countDown();
            }
        });
        boolean renderFinished = false;
        try {
            renderFinished = flushed.await(3, TimeUnit.SECONDS);
            if (!renderFinished) {
                eosSignaled = true;
                failed = true;
            }
            drainThread.join(6000);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            failed = true;
        }
        if (drainThread.isAlive()) {
            ZenLog.w(Patch.CALL_RECORDING, TAG, "drain thread did not finish");
            failed = true;
        }
        renderThread.quitSafely();
        if (renderFinished) frameBitmap.recycle();
        try {
            codec.stop();
        } catch (RuntimeException failure) {
            ZenLog.swallowed(Patch.CALL_RECORDING, TAG, "stopping the video encoder failed", failure);
        }
        codec.release();
        boolean closed = false;
        try {
            if (muxerStarted) {
                muxer.stop();
                closed = true;
            }
        } catch (RuntimeException failure) {
            ZenLog.e(Patch.CALL_RECORDING, TAG, "closing the video file failed", failure);
        }
        try {
            muxer.release();
        } catch (RuntimeException failure) {
            ZenLog.swallowed(Patch.CALL_RECORDING, TAG, "releasing the video muxer failed", failure);
        }
        ZenLog.i(Patch.CALL_RECORDING, TAG, "video stop: " + frames + " frames" + (failed ? " (failed)" : ""));
        if (!closed || frames == 0 || failed) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
            // No frames without a failure means the call screen was never shown: nothing was recorded.
            return new Result(null, failed || closed);
        }
        return new Result(file, false);
    }
}
