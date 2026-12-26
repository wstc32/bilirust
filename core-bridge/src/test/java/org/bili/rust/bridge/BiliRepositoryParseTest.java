package org.bili.rust.bridge;

import org.json.JSONArray;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class BiliRepositoryParseTest {

    @Test
    public void parseDashArray_preservesBackupUrlsAndDeduplicates() throws Exception {
        String raw = "["
                + "{\"id\":80,\"base_url\":\"https://cdn1.example/v.m4s\","
                + "\"backup_urls\":[\"https://cdn1.example/v.m4s\",\"https://cdn2.example/v.m4s\",\"https://cdn3.example/v.m4s\",\"https://cdn2.example/v.m4s\"],"
                + "\"bandwidth\":2400000,\"mime_type\":\"video/mp4\",\"codecs\":\"avc1.640028\",\"width\":1920,\"height\":1080,\"frame_rate\":\"60\"}"
                + "]";
        List<BiliModels.DashTrack> out = new ArrayList<>();
        BiliRepository.parseDashArray(new JSONArray(raw), out);

        assertEquals(1, out.size());
        BiliModels.DashTrack track = out.get(0);
        assertEquals(80, track.id);
        assertEquals("https://cdn1.example/v.m4s", track.baseUrl);
        assertEquals(2, track.backupUrls.size());
        assertEquals("https://cdn2.example/v.m4s", track.backupUrls.get(0));
        assertEquals("https://cdn3.example/v.m4s", track.backupUrls.get(1));
    }

    @Test
    public void parseDashArray_handlesNullSafely() throws Exception {
        List<BiliModels.DashTrack> out = new ArrayList<>();
        BiliRepository.parseDashArray(null, out);
        assertTrue(out.isEmpty());
    }
}
