package app.template.extension.zalo.call;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;

public class CallVideoCaptureTest {

    @Test
    public void planarI420BlackAndWhiteWithPaddedStride() {
        int width = 4;
        int height = 4;
        int[] argb = new int[width * height];
        // Top half black, bottom half white
        Arrays.fill(argb, 0, 8, 0xFF000000);
        Arrays.fill(argb, 8, 16, 0xFFFFFFFF);

        int yStride = 8; // padded
        int uvStride = 4; // padded
        ByteBuffer yBuf = ByteBuffer.allocate(yStride * height);
        ByteBuffer uBuf = ByteBuffer.allocate(uvStride * (height / 2));
        ByteBuffer vBuf = ByteBuffer.allocate(uvStride * (height / 2));

        int written = CallVideoCapture.writeArgbToYuvPlanes(
            argb, width, height,
            yBuf, yStride, 1,
            uBuf, uvStride, 1,
            vBuf, uvStride, 1,
            new byte[width], new byte[width / 2], new byte[width / 2]);

        assertEquals(yStride * height + uvStride * 2 + uvStride * 2, written);
        // Black rows -> Y = 16
        assertEquals(16, yBuf.get(0) & 0xFF);
        assertEquals(16, yBuf.get(yStride + 3) & 0xFF);
        // White rows -> Y = 235
        assertEquals(235, yBuf.get(2 * yStride) & 0xFF);
        assertEquals(235, yBuf.get(3 * yStride + 3) & 0xFF);
        // Neutral gray/black/white -> U = 128, V = 128
        assertEquals(128, uBuf.get(0) & 0xFF);
        assertEquals(128, vBuf.get(0) & 0xFF);
        assertEquals(128, uBuf.get(uvStride + 1) & 0xFF);
        assertEquals(128, vBuf.get(uvStride + 1) & 0xFF);
    }

    @Test
    public void semiPlanarNv12InterleavedRespectsTightBoundary() {
        int width = 4;
        int height = 4;
        int[] argb = new int[width * height];
        // Pure red (R=255, G=0, B=0) -> Y=82, U=90, V=240
        Arrays.fill(argb, 0xFFFF0000);

        ByteBuffer raw = ByteBuffer.allocate(width * height * 3 / 2);
        int written = CallVideoCapture.writeArgbToBuffer(
            argb, width, height, raw, true,
            new byte[width], new byte[width / 2], new byte[width / 2]);

        assertEquals(width * height * 3 / 2, written);
        int ySize = width * height;
        for (int i = 0; i < ySize; i++) {
            assertEquals(82, raw.get(i) & 0xFF);
        }
        // Interleaved U, V pairs
        for (int i = 0; i < width * height / 4; i++) {
            assertEquals(90, raw.get(ySize + i * 2) & 0xFF);
            assertEquals(240, raw.get(ySize + i * 2 + 1) & 0xFF);
        }
    }

    @Test
    public void planarBufferFallbackWritesContiguousI420() {
        int width = 4;
        int height = 4;
        int[] argb = new int[width * height];
        // Pure blue (R=0, G=0, B=255) -> Y=41, U=240, V=110
        Arrays.fill(argb, 0xFF0000FF);

        ByteBuffer raw = ByteBuffer.allocate(width * height * 3 / 2);
        int written = CallVideoCapture.writeArgbToBuffer(
            argb, width, height, raw, false,
            new byte[width], new byte[width / 2], new byte[width / 2]);

        assertEquals(width * height * 3 / 2, written);
        int ySize = width * height;
        int uvSize = (width / 2) * (height / 2);
        assertEquals(41, raw.get(0) & 0xFF);
        assertEquals(240, raw.get(ySize) & 0xFF);
        assertEquals(240, raw.get(ySize + uvSize - 1) & 0xFF);
        assertEquals(110, raw.get(ySize + uvSize) & 0xFF);
        assertEquals(110, raw.get(ySize + 2 * uvSize - 1) & 0xFF);
    }
}
