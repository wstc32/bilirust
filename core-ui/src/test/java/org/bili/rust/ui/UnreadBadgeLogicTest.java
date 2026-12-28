package org.bili.rust.ui;

import org.junit.Test;
import static org.junit.Assert.*;

public final class UnreadBadgeLogicTest {
    @Test public void seenBaselineClearsBadgeUntilNewMessage() {
        // 150 unread, user opens message center -> baseline 150.
        assertEquals(0, UnreadBadgeLogic.display(150, 150)[0]);
        // One new message -> badge shows 1, not 99+ again.
        assertEquals(1, UnreadBadgeLogic.display(151, 150)[0]);
        assertEquals(150, UnreadBadgeLogic.display(151, 150)[1]);
    }
    @Test public void serverMarkReadLowersBaseline() {
        long[] r = UnreadBadgeLogic.display(3, 150);
        assertEquals(0, r[0]);
        assertEquals(3, r[1]);
        assertEquals(2, UnreadBadgeLogic.display(5, r[1])[0]);
    }
    @Test public void zeroAndFreshAccount() {
        assertEquals(0, UnreadBadgeLogic.display(0, 99)[0]);
        assertEquals(0, UnreadBadgeLogic.display(0, 99)[1]);
        assertEquals(7, UnreadBadgeLogic.display(7, 0)[0]);
        assertEquals("99+", UnreadBadgeLogic.badgeText(150));
    }
}
