package org.bili.rust.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class DeepLinkHelperTest {

    @Test
    public void parseText_extractsBvidAndTimestamp() {
        DeepLinkHelper.ParsedTarget t = DeepLinkHelper.parseText("https://www.bilibili.com/video/BV1xx411c7mD?p=1&t=92.5");
        assertNotNull(t);
        assertTrue(t.isValid());
        assertEquals("BV1xx411c7mD", t.bvid);
        assertEquals(92_500L, t.startMs);
    }

    @Test
    public void parseText_supportsAvAndBilibiliSchemeLinks() {
        DeepLinkHelper.ParsedTarget av = DeepLinkHelper.parseText("快来看 av170001 太经典了");
        assertNotNull(av);
        assertTrue(av.isValid());
        assertEquals(170001L, av.aid);
        assertEquals("BV17x411w7KC", av.bvid);
        assertEquals("BV1xx411c7mD", DeepLinkHelper.aidToBvid(2L));
        assertEquals("BV1Q541167Qg", DeepLinkHelper.aidToBvid(455017605L));

        DeepLinkHelper.ParsedTarget scheme = DeepLinkHelper.parseText("bilibili://video/170001?t=45");
        assertNotNull(scheme);
        assertEquals("BV17x411w7KC", scheme.bvid);
        assertEquals(45_000L, scheme.startMs);
    }

    @Test
    public void parseText_supportsLiveRoomUrlAndRejectsGarbage() {
        DeepLinkHelper.ParsedTarget live = DeepLinkHelper.parseText("https://live.bilibili.com/21452505");
        assertNotNull(live);
        assertEquals(21452505L, live.liveRoomId);
        assertNull(DeepLinkHelper.parseText("hello world no link"));
        assertNull(DeepLinkHelper.parseText(""));
    }

    @Test
    public void parseTimestampMs_handlesValidAndOutOfRangeInputs() {
        assertEquals(90_000L, DeepLinkHelper.parseTimestampMs("90"));
        assertEquals(83_000L, DeepLinkHelper.parseTimestampMs("01:23"));
        assertEquals(3_910_000L, DeepLinkHelper.parseTimestampMs("1：05：10"));
        assertEquals(-1L, DeepLinkHelper.parseTimestampMs("01:99"));
        assertEquals(-1L, DeepLinkHelper.parseTimestampMs("9999999999999999999"));
        assertEquals(-1L, DeepLinkHelper.parseTimestampMs("-10"));
    }
}
