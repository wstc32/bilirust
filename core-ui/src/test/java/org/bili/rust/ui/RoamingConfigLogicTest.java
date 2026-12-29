package org.bili.rust.ui;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class RoamingConfigLogicTest {

    @Test
    public void defaults_matchCommunitySpec() {
        assertEquals("bili.nepnep.moe", RoamingConfigLogic.DEFAULT_CN);
        assertEquals("bili.lli.cx, repost.98e.org, bili.nepnep.moe", RoamingConfigLogic.DEFAULT_HK);
        assertEquals("bili.nepnep.moe", RoamingConfigLogic.DEFAULT_TW);
        assertEquals("bili.nepnep.moe", RoamingConfigLogic.DEFAULT_TH);
        assertEquals(
                Arrays.asList("bili.lli.cx", "repost.98e.org", "bili.nepnep.moe"),
                RoamingConfigLogic.parseServerList(RoamingConfigLogic.DEFAULT_HK)
        );
        assertTrue(RoamingConfigLogic.isDefaultConfig(
                RoamingConfigLogic.DEFAULT_CN,
                RoamingConfigLogic.DEFAULT_HK,
                RoamingConfigLogic.DEFAULT_TW,
                RoamingConfigLogic.DEFAULT_TH
        ));
    }

    @Test
    public void parseServerList_trimsDedupesAndHandlesChineseComma() {
        assertEquals(
                Arrays.asList("bili.lli.cx", "repost.98e.org", "https://bili.nepnep.moe"),
                RoamingConfigLogic.parseServerList(
                        "  bili.lli.cx/ , , repost.98e.org， BILI.LLI.CX , https://bili.nepnep.moe/// , "
                )
        );
        assertEquals(Collections.emptyList(), RoamingConfigLogic.parseServerList(" , ， "));
        assertEquals(Collections.emptyList(), RoamingConfigLogic.parseServerList(null));
    }

    @Test
    public void shouldMigrateToDefaults_respectsVersionAndCustomValues() {
        assertTrue(RoamingConfigLogic.shouldMigrateToDefaults(0, "", "", "", ""));
        assertTrue(RoamingConfigLogic.shouldMigrateToDefaults(0, "  ", ", ", "", ""));
        assertFalse(RoamingConfigLogic.shouldMigrateToDefaults(0, "custom.example.com", "", "", ""));
        assertFalse(RoamingConfigLogic.shouldMigrateToDefaults(
                RoamingConfigLogic.DEFAULTS_VERSION, "", "", "", ""));
    }

    @Test
    public void formatSummaries_reflectDefaultCustomAndEmptyStates() {
        assertEquals("默认公益源", RoamingConfigLogic.formatRowValue(
                RoamingConfigLogic.DEFAULT_CN,
                RoamingConfigLogic.DEFAULT_HK,
                RoamingConfigLogic.DEFAULT_TW,
                RoamingConfigLogic.DEFAULT_TH
        ));
        assertEquals("默认公益源 · 已配置 4/4 地区（支持逗号填多台）",
                RoamingConfigLogic.formatRowSubtitle(
                        RoamingConfigLogic.DEFAULT_CN,
                        RoamingConfigLogic.DEFAULT_HK,
                        RoamingConfigLogic.DEFAULT_TW,
                        RoamingConfigLogic.DEFAULT_TH
                ));

        assertEquals("仅直连", RoamingConfigLogic.formatRowValue("", "", "", ""));
        assertEquals("未配置服务器（仅官方直连）", RoamingConfigLogic.formatRowSubtitle("", "", "", ""));

        assertEquals("已配置 2 地区", RoamingConfigLogic.formatRowValue("cn.example.com", "hk.example.com", "", ""));
        assertEquals("已配置 2/4 地区（自定义）· 支持逗号填多台",
                RoamingConfigLogic.formatRowSubtitle("cn.example.com", "hk.example.com", "", ""));
    }

    @Test
    public void entrySummary_andDisplayNames_workProperly() {
        assertEquals("已关闭", RoamingConfigLogic.formatEntrySummary(
                false, "hk",
                RoamingConfigLogic.DEFAULT_CN, RoamingConfigLogic.DEFAULT_HK,
                RoamingConfigLogic.DEFAULT_TW, RoamingConfigLogic.DEFAULT_TH));
        assertEquals("已开启 · 优先 TW · 默认公益源", RoamingConfigLogic.formatEntrySummary(
                true, "tw",
                RoamingConfigLogic.DEFAULT_CN, RoamingConfigLogic.DEFAULT_HK,
                RoamingConfigLogic.DEFAULT_TW, RoamingConfigLogic.DEFAULT_TH));
        assertEquals("HK", RoamingConfigLogic.areaDisplayName(null));
        assertEquals("TH", RoamingConfigLogic.areaDisplayName("th"));
        assertEquals("CN", RoamingConfigLogic.areaDisplayName("CN"));
        assertEquals("不替换（默认）", RoamingConfigLogic.uposDisplayName(""));
        assertEquals("不替换（默认）", RoamingConfigLogic.uposDisplayName("$1"));
        assertEquals("hw（华为）", RoamingConfigLogic.uposDisplayName("upos-sz-mirrorhw.bilivideo.com"));
        assertEquals("akamai（Akamai海外）", RoamingConfigLogic.uposDisplayName("upos-hz-mirrorakam.akamaized.net"));
        assertEquals("custom.cdn.example", RoamingConfigLogic.uposDisplayName("custom.cdn.example"));
    }
}
