package org.bili.rust.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class LinkRouterTest {

    @Test
    public void liveRoomLink() {
        LinkRouter.Target t = LinkRouter.parse("https://live.bilibili.com/123456?spm_id_from=333");
        assertEquals(LinkRouter.Kind.LIVE, t.kind);
        assertEquals(123456L, t.roomId);
    }

    @Test
    public void videoLinkWithTimestamp() {
        LinkRouter.Target t = LinkRouter.parse("https://www.bilibili.com/video/BV1xx411c7mD?t=92");
        assertEquals(LinkRouter.Kind.VIDEO, t.kind);
        assertEquals("BV1xx411c7mD", t.bvid);
        assertEquals(92_000L, t.startMs);
    }

    @Test
    public void dynamicAndOpusLinks() {
        assertEquals(LinkRouter.Kind.DYNAMIC,
                LinkRouter.parse("https://t.bilibili.com/987654321").kind);
        LinkRouter.Target t = LinkRouter.parse("https://www.bilibili.com/opus/987654321");
        assertEquals(LinkRouter.Kind.DYNAMIC, t.kind);
        assertEquals("987654321", t.dynamicId);
    }

    @Test
    public void spaceLink() {
        LinkRouter.Target t = LinkRouter.parse("https://space.bilibili.com/424242");
        assertEquals(LinkRouter.Kind.SPACE, t.kind);
        assertEquals(424242L, t.mid);
    }

    @Test
    public void shortLinkAndExternal() {
        assertEquals(LinkRouter.Kind.SHORT,
                LinkRouter.parse("https://b23.tv/abc1234").kind);
        assertEquals(LinkRouter.Kind.EXTERNAL,
                LinkRouter.parse("https://example.com/page").kind);
    }

    @Test
    public void commentTimestamps() {
        java.util.List<long[]> stamps =
                ReplyAdapter.findTimestamps("空降 12:34 和 1:02:03 还有全角 03：05 假的 12:99");
        assertEquals(3, stamps.size());
        assertEquals(754_000L, stamps.get(0)[2]);
        assertEquals(3_723_000L, stamps.get(1)[2]);
        assertEquals(185_000L, stamps.get(2)[2]);
        assertTrue(ReplyAdapter.findTimestamps("没有时间").isEmpty());
    }
}
