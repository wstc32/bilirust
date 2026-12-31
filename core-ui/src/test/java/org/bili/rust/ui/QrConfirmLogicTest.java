package org.bili.rust.ui;

import org.bili.rust.bridge.BiliModels;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class QrConfirmLogicTest {

    @Test
    public void isSessionReady_requiresMidSessdataAndCsrf() {
        assertFalse(QrConfirmActivity.isSessionReady(null));

        BiliModels.AccountSession s = new BiliModels.AccountSession();
        assertFalse(QrConfirmActivity.isSessionReady(s));

        s.mid = 12345L;
        assertFalse(QrConfirmActivity.isSessionReady(s));

        s.sessdata = "sess_value";
        assertFalse(QrConfirmActivity.isSessionReady(s));

        s.biliJct = "csrf_value";
        assertTrue(QrConfirmActivity.isSessionReady(s));

        s.mid = 0L;
        assertFalse(QrConfirmActivity.isSessionReady(s));
    }

    @Test
    public void isAuthCodeInput_detectsAuthCodeOnlyWhenPresent() {
        assertTrue(QrConfirmActivity.isAuthCodeInput(
                "https://passport.bilibili.com/h5-app/passport/login/scan?auth_code=abc123&navhide=1"));
        assertTrue(QrConfirmActivity.isAuthCodeInput("auth_code=abc123"));
        assertFalse(QrConfirmActivity.isAuthCodeInput("auth_code="));
        assertFalse(QrConfirmActivity.isAuthCodeInput(
                "https://passport.bilibili.com/h5-app/passport/login/scan?qrcode_key=xyz789"));
        assertFalse(QrConfirmActivity.isAuthCodeInput(""));
        assertFalse(QrConfirmActivity.isAuthCodeInput(null));
    }

    @Test
    public void isNotLoggedInError_matchesCodeAndText() {
        assertTrue(QrConfirmActivity.isNotLoggedInError("api error (-101): 账号未登录"));
        assertTrue(QrConfirmActivity.isNotLoggedInError("账号未登录"));
        assertTrue(QrConfirmActivity.isNotLoggedInError("code=-101"));
        assertFalse(QrConfirmActivity.isNotLoggedInError("api error (86038): 二维码已失效"));
        assertFalse(QrConfirmActivity.isNotLoggedInError("network timeout"));
        assertFalse(QrConfirmActivity.isNotLoggedInError(null));
    }

    @Test
    public void formatConfirmError_mapsKnownCodesAndRedactsSecrets() {
        assertEquals(QrConfirmActivity.MSG_NEED_LOCAL_LOGIN,
                QrConfirmActivity.formatConfirmError("api error (-101): 账号未登录"));
        assertEquals(QrConfirmActivity.MSG_NEED_LOCAL_LOGIN,
                QrConfirmActivity.formatConfirmError("未登录"));
        assertEquals(QrConfirmActivity.MSG_QR_EXPIRED,
                QrConfirmActivity.formatConfirmError("api error (86038): 二维码已失效"));
        assertEquals(QrConfirmActivity.MSG_QR_EXPIRED,
                QrConfirmActivity.formatConfirmError("二维码已失效，请刷新后重试"));

        String redacted = QrConfirmActivity.formatConfirmError(
                "api error (-663): https://example.com?SESSDATA=secret123");
        assertTrue(redacted.contains("-663"));
        assertFalse(redacted.contains("secret123"));
        assertFalse(redacted.contains("SESSDATA"));

        assertEquals("网络超时", QrConfirmActivity.formatConfirmError("网络超时"));
        assertEquals("未知错误，请稍后重试", QrConfirmActivity.formatConfirmError(""));
    }
}
