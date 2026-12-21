// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 Lewewe (HyperRear, https://github.com/Lewewe/HyperRear)
package com.os4.rear

import org.junit.Assert.*
import org.junit.Test

class XiaomiLyricsStyleTest {
    @Test fun delayedRowsStayStillUntilTheirTurn() {
        assertEquals(0f, XiaomiLyricsStyle.spring(-30, .8, .45), 0f)
        assertEquals(0f, XiaomiLyricsStyle.spring(0, .8, .45), 0f)
        assertTrue(XiaomiLyricsStyle.spring(150, .8, .45) > XiaomiLyricsStyle.spring(120, .8, .45))
        assertEquals(1f, XiaomiLyricsStyle.spring(2000, .8, .45), 0f)
    }

    @Test fun highlightDoesNotOvershootOpacityOrBlur() {
        var last = 0f
        for (ms in 0L..1500L step 5) {
            val t = XiaomiLyricsStyle.spring(ms, 1.0, .3)
            assertTrue(t >= last && t <= 1f)
            last = t
        }
        assertEquals(1f, last, 0f)
    }
}
