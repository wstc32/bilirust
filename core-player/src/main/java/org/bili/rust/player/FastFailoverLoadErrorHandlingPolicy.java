package org.bili.rust.player;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.ParserException;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSourceException;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;

import java.io.FileNotFoundException;
import java.io.IOException;

/**
 * Fast-failover {@link DefaultLoadErrorHandlingPolicy} that allows at most one quick retry on
 * transient network drops and immediately hands unrecoverable/4xx errors back to
 * {@link BiliPlayerController} so it can switch to backup CDN URLs or renew expired streams.
 */
@OptIn(markerClass = UnstableApi.class)
public final class FastFailoverLoadErrorHandlingPolicy extends DefaultLoadErrorHandlingPolicy {
    public static final long QUICK_RETRY_DELAY_MS = 600L;

    public FastFailoverLoadErrorHandlingPolicy() {
        super(PlaybackBufferConfig.MAX_SAME_URL_RETRIES);
    }

    @Override
    public int getMinimumLoadableRetryCount(int dataType) {
        return PlaybackBufferConfig.MAX_SAME_URL_RETRIES;
    }

    /**
     * Pure retry delay decision function (JVM unit-testable without constructing Media3 IO objects).
     *
     * @param errorCount        1-based failure count for the current loadable
     * @param httpResponseCode  HTTP status code, or 0 if not an HTTP status error
     * @param isUnrecoverable   true for parser/EOF/out-of-range/file-not-found errors
     * @return retry delay in ms, or {@link C#TIME_UNSET} to fail fast immediately
     */
    public static long computeRetryDelayMs(
            int errorCount, int httpResponseCode, boolean isUnrecoverable) {
        if (isUnrecoverable) {
            return C.TIME_UNSET;
        }
        if (httpResponseCode == 403
                || httpResponseCode == 404
                || httpResponseCode == 410
                || httpResponseCode == 416) {
            return C.TIME_UNSET;
        }
        if (errorCount <= PlaybackBufferConfig.MAX_SAME_URL_RETRIES) {
            return QUICK_RETRY_DELAY_MS;
        }
        return C.TIME_UNSET;
    }

    @Override
    public long getRetryDelayMsFor(LoadErrorInfo loadErrorInfo) {
        if (loadErrorInfo == null || loadErrorInfo.exception == null) {
            return C.TIME_UNSET;
        }
        IOException ex = loadErrorInfo.exception;
        int httpCode = 0;
        boolean unrecoverable = false;

        if (ex instanceof HttpDataSource.InvalidResponseCodeException) {
            httpCode = ((HttpDataSource.InvalidResponseCodeException) ex).responseCode;
        }
        if (ex instanceof ParserException || ex instanceof FileNotFoundException) {
            unrecoverable = true;
        } else if (ex instanceof DataSourceException) {
            int reason = ((DataSourceException) ex).reason;
            if (reason == DataSourceException.POSITION_OUT_OF_RANGE) {
                unrecoverable = true;
            }
        }
        return computeRetryDelayMs(loadErrorInfo.errorCount, httpCode, unrecoverable);
    }
}
