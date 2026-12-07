package app.template.extension.zalo.navigation;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

// [Antigravity 2026-12-07] JVM unit tests for Telegram-proportioned ChatScreenGlass bounds
public class ChatScreenGlassLayoutTest {
    @Test
    public void composerBoundsMatchTelegramProportionsOnFoldRightPane() {
        // Simulates 530dp pane @ 1x scale: side=10, gap=8, circle=48
        int[] b = ChatScreenGlass.computeTelegramComposerBounds(530, 10, 8, 48);
        int pillLeft = b[0], pillRight = b[1], circleLeft = b[2], circleRight = b[3];

        assertEquals(10, pillLeft);
        assertEquals(520, circleRight);
        assertEquals(48, circleRight - circleLeft);
        assertEquals(8, circleLeft - pillRight);

        int pillWidth = pillRight - pillLeft;
        int clusterWidth = circleRight - pillLeft;
        double pillShare = (double) pillWidth / clusterWidth;
        assertTrue("Long pill should occupy ~85-90% of composer cluster", pillShare >= 0.85 && pillShare <= 0.91);
    }

    @Test
    public void composerBoundsMaintainCircleAndGapOnCoverScreen() {
        // Simulates 392dp outer cover screen @ 1x scale: side=10, gap=8, circle=48
        int[] b = ChatScreenGlass.computeTelegramComposerBounds(392, 10, 8, 48);
        assertEquals(48, b[3] - b[2]);
        assertEquals(8, b[2] - b[1]);
        assertTrue(b[1] > b[0] + 150);
    }

    @Test
    public void headerMiddlePillPreservesGapsBetweenSideCircles() {
        int[] mid = ChatScreenGlass.computeTelegramHeaderMiddleBounds(58, 472, 6, 64);
        assertEquals(64, mid[0]);
        assertEquals(466, mid[1]);

        // Clamps safely to minWidth when side controls leave narrow space
        int[] tight = ChatScreenGlass.computeTelegramHeaderMiddleBounds(100, 120, 6, 64);
        assertEquals(106, tight[0]);
        assertEquals(170, tight[1]);
    }
}
