package dev.leivur.tidyup.client;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class LockMarkTest {
    @Test
    void circleIsSymmetricAndRound() {
        for (int dy = 0; dy <= LockMark.DEFAULT_RADIUS; dy++) assertEquals(LockMark.halfWidth(dy), LockMark.halfWidth(-dy));
        assertEquals(3, LockMark.halfWidth(0));
        assertTrue(LockMark.halfWidth(3) < LockMark.halfWidth(0));
        assertTrue(LockMark.halfWidth(3) >= 1);
    }

    @Test
    void parsesColours() {
        assertEquals(0xD03030, LockMark.parseColor("#D03030"));
        assertEquals(0x00FF80, LockMark.parseColor("00ff80"));
        assertNull(LockMark.parseColor("#12345"));
        assertNull(LockMark.parseColor("zzzzzz"));
        assertNull(LockMark.parseColor(null));
    }

    @Test
    void opacityBecomesAlpha() {
        assertEquals(0xFF, LockMark.argb("#112233", 100) >>> 24);
        assertEquals(0x00, LockMark.argb("#112233", 0) >>> 24);
        assertEquals(0x80, LockMark.argb("#112233", 50) >>> 24);
        assertEquals(0xFF, LockMark.argb("#112233", 500) >>> 24);
        assertEquals(0xD03030, LockMark.argb("bad", 100) & 0xFFFFFF);
    }

    @Test
    void radiusIsClampedAndScales() {
        assertEquals(1, LockMark.clampRadius(-5));
        assertEquals(LockMark.MAX_RADIUS, LockMark.clampRadius(99));
        assertEquals(6, LockMark.halfWidth(0, 6));
        assertTrue(LockMark.halfWidth(0, 6) > LockMark.halfWidth(0, 2));
    }
}
