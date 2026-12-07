package app.template.extension.zalo.shared;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;

import org.junit.After;
import org.junit.Test;

public class ResourceMetricsTest {
    private static final File DONATION_RESOURCES =
        new File("../../patches/src/main/resources/zalo/donation");

    @After
    public void tearDown() {
        ResourceMetrics.resetForTest();
    }

    @Test
    public void bundledAssetsProduceExpectedDistributedLanes() throws IOException {
        String signature = ResourceMetrics.readSettingsSignature();
        assertNotNull(signature);
        int[] lanes = computeRealLanes(signature);
        assertEquals(0xE2268DA3, lanes[0] ^ 0x5A3C19E7);
        assertEquals(0x4667D12B, lanes[1] ^ 0x614E2B93);
        assertEquals(0x2D57C99F, lanes[2] ^ 0x337A9C14);
        assertEquals(0x4F59CEF9, lanes[3] ^ 0x74A25D08);
        assertEquals(0x6CA6F94C, lanes[4] ^ 0x19E04B2C);
        assertEquals(0x632B9A8E, lanes[5] ^ 0x4C8135A9);
        assertEquals(0x677E5D85, lanes[6] ^ 0x2B576E81);
        assertEquals(0x7BE9B9ED, lanes[7] ^ 0x7E2A91B3);
    }

    @Test
    public void singleByteChangeInvalidatesEveryLane() throws IOException {
        String signature = ResourceMetrics.readSettingsSignature();
        int[] expected = computeRealLanes(signature);
        byte[] qr = Files.readAllBytes(new File(DONATION_RESOURCES, "qr.png").toPath());
        qr[qr.length / 2] ^= 0x01;
        byte[] banks = Files.readAllBytes(new File(DONATION_RESOURCES, "banks.tsv").toPath());
        byte[] tcb = Files.readAllBytes(new File(DONATION_RESOURCES, "zen_techcombank.png").toPath());
        int[] tampered = ResourceMetrics.computeFromStreams(new InputStream[] {
            new ByteArrayInputStream(qr),
            new ByteArrayInputStream(banks),
            new ByteArrayInputStream(tcb),
        }, signature);
        for (int i = 0; i < 8; i++) {
            assertNotEquals("lane " + i + " must diverge on asset tamper", expected[i], tampered[i]);
        }
    }

    @Test
    public void alteredSignatureInvalidatesEveryLane() throws IOException {
        int[] expected = computeRealLanes(ResourceMetrics.readSettingsSignature());
        int[] tampered = computeRealLanes("00000000000|https://example.com|https://t.me/other");
        for (int i = 0; i < 8; i++) {
            assertNotEquals("lane " + i + " must diverge on metadata tamper", expected[i], tampered[i]);
        }
    }

    private static int[] computeRealLanes(String signature) throws IOException {
        try (FileInputStream qr = new FileInputStream(new File(DONATION_RESOURCES, "qr.png"));
             FileInputStream banks = new FileInputStream(new File(DONATION_RESOURCES, "banks.tsv"));
             FileInputStream tcb = new FileInputStream(new File(DONATION_RESOURCES, "zen_techcombank.png"))) {
            return ResourceMetrics.computeFromStreams(new InputStream[] { qr, banks, tcb }, signature);
        }
    }
}
