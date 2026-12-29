package org.bili.rust.ui;

import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.Inflater;

import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Bilibili live danmaku stream client (protover=2 zlib, op=7 auth, op=2 heartbeat).
 *
 * Transport: WSS first (official web path, wss_port from getDanmuInfo) with a
 * hand-rolled WebSocket layer over SSLSocket — masked binary frames out,
 * fragmented/large frames + ping/pong in. Falls back to raw TCP 2243 and
 * alternates on every reconnect with backoff; never gives up while running
 * (slow retry capped at 30s), refreshing getDanmuInfo token/host periodically.
 *
 * Safety net: when the stream delivers nothing for &gt;15s, recent history
 * (dM/gethistory) is polled every 6s and fed through the same listener
 * (adapter dedups); polling stops as soon as stream messages resume.
 * Event JSON parsing stays in Rust; paid SC/gift events come back null.
 */
public final class LiveDanmakuClient {
    public interface Listener {
        void onMessages(List<BiliModels.LiveDanmakuMsg> messages);
    }

    private static final String TAG = "LiveDanmaku";
    private static final int OP_HEARTBEAT = 2;
    private static final int OP_MESSAGE = 5;
    private static final int OP_USER_AUTHENTICATION = 7;
    private static final int OP_CONNECT_SUCCESS = 8;

    private static final long STREAM_SILENCE_MS = 45_000L;
    private static final long HISTORY_POLL_MS = 15_000L;
    private static final long MAX_BACKOFF_MS = 30_000L;
    private static final int MAX_PACKET_BYTES = 4 * 1024 * 1024;
    private static final int MAX_INFLATED_BYTES = 4 * 1024 * 1024;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final SecureRandom random = new SecureRandom();
    private final java.util.concurrent.atomic.AtomicLong sessionGen =
            new java.util.concurrent.atomic.AtomicLong();
    private volatile boolean running = false;
    private volatile boolean streamAuthed = false;
    private Thread workerThread;
    private volatile Socket activeSocket;
    private volatile long lastStreamMsgAt = 0L;

    private BiliRepository repo;
    private long roomId;
    private Listener listener;

    private final Runnable historyPoller = new Runnable() {
        @Override
        public void run() {
            final long gen = sessionGen.get();
            final BiliRepository curRepo = repo;
            final long curRoomId = roomId;
            final Listener curListener = listener;
            if (!running || curRepo == null || curListener == null) return;
            long silentFor = System.currentTimeMillis() - lastStreamMsgAt;
            if (!streamAuthed || silentFor > STREAM_SILENCE_MS) {
                curRepo.getLiveDanmakuHistory(curRoomId,
                        new BiliRepository.Callback<List<BiliModels.LiveDanmakuMsg>>() {
                            @Override
                            public void onSuccess(List<BiliModels.LiveDanmakuMsg> data) {
                                if (running && sessionGen.get() == gen
                                        && data != null && !data.isEmpty()) {
                                    curListener.onMessages(data);
                                }
                            }
                            @Override public void onError(String message) {}
                        });
            }
            if (running && sessionGen.get() == gen) {
                mainHandler.postDelayed(this, HISTORY_POLL_MS);
            }
        }
    };

    public synchronized void start(BiliRepository repo, long roomId, Listener listener) {
        stop();
        if (repo == null || roomId <= 0 || listener == null) return;
        this.repo = repo;
        this.roomId = roomId;
        this.listener = listener;
        final long gen = sessionGen.incrementAndGet();
        running = true;
        lastStreamMsgAt = System.currentTimeMillis();

        // Recent history first so the chat is never blank while connecting.
        repo.getLiveDanmakuHistory(roomId, new BiliRepository.Callback<List<BiliModels.LiveDanmakuMsg>>() {
            @Override
            public void onSuccess(List<BiliModels.LiveDanmakuMsg> data) {
                if (running && sessionGen.get() == gen && data != null && !data.isEmpty()) {
                    listener.onMessages(data);
                }
            }
            @Override public void onError(String message) {}
        });
        mainHandler.postDelayed(historyPoller, HISTORY_POLL_MS);

        workerThread = new Thread(() -> connectionLoop(gen, repo, roomId, listener),
                "BiliLiveDm-" + roomId);
        workerThread.setDaemon(true);
        workerThread.start();
    }

    public synchronized void stop() {
        sessionGen.incrementAndGet();
        running = false;
        streamAuthed = false;
        mainHandler.removeCallbacks(historyPoller);
        Socket s = activeSocket;
        activeSocket = null;
        if (s != null) {
            try { s.close(); } catch (Throwable ignored) {}
        }
        if (workerThread != null) {
            workerThread.interrupt();
            workerThread = null;
        }
    }

    // ------------------------------------------------------------------ loop

    private void connectionLoop(long gen, BiliRepository curRepo, long curRoomId, Listener curListener) {
        BiliModels.LiveDanmuInfo info = fetchDanmuInfoBlocking(curRepo, curRoomId);
        int attempt = 0;
        long backoffMs = 2_500L;
        while (running && sessionGen.get() == gen) {
            boolean useWss = (attempt % 2 == 0); // WSS main path, TCP fallback, alternate
            long connectedAt = System.currentTimeMillis();
            boolean authed = false;
            try {
                if (info == null) info = fallbackInfo(curRepo, curRoomId);
                authed = useWss ? runWss(info, gen, curRoomId, curListener)
                        : runTcp(info, gen, curRoomId, curListener);
            } catch (Throwable t) {
                if (running && sessionGen.get() == gen) {
                    Log.w(TAG, (useWss ? "WSS" : "TCP") + " danmaku failed room=" + curRoomId
                            + " attempt=" + attempt + ": " + t);
                }
            } finally {
                if (sessionGen.get() == gen) streamAuthed = false;
            }
            if (!running || sessionGen.get() != gen) break;
            // A connection that authenticated and lived a while resets backoff.
            if (authed && System.currentTimeMillis() - connectedAt > 20_000L) {
                backoffMs = 2_500L;
                attempt = 0;
            } else {
                attempt++;
                backoffMs = Math.min(MAX_BACKOFF_MS, Math.max(2_500L, backoffMs * 2));
            }
            // Periodically refresh token/host list (tokens expire, hosts rotate).
            if (attempt > 0 && attempt % 4 == 0) {
                BiliModels.LiveDanmuInfo fresh = fetchDanmuInfoBlocking(curRepo, curRoomId);
                if (fresh != null && fresh.host != null && !fresh.host.isEmpty()) info = fresh;
            }
            try {
                Thread.sleep(backoffMs);
            } catch (InterruptedException ie) {
                break;
            }
        }
    }

    private BiliModels.LiveDanmuInfo fetchDanmuInfoBlocking(BiliRepository curRepo, long curRoomId) {
        final CountDownLatch latch = new CountDownLatch(1);
        final BiliModels.LiveDanmuInfo[] box = new BiliModels.LiveDanmuInfo[1];
        curRepo.getLiveDanmuInfo(curRoomId, new BiliRepository.Callback<BiliModels.LiveDanmuInfo>() {
            @Override
            public void onSuccess(BiliModels.LiveDanmuInfo info) {
                box[0] = info;
                latch.countDown();
            }
            @Override
            public void onError(String message) {
                latch.countDown();
            }
        });
        try {
            latch.await(12, TimeUnit.SECONDS);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
        BiliModels.LiveDanmuInfo info = box[0];
        if (info != null && (info.host == null || info.host.isEmpty())) return null;
        return info;
    }

    private BiliModels.LiveDanmuInfo fallbackInfo(BiliRepository curRepo, long curRoomId) {
        BiliModels.LiveDanmuInfo f = new BiliModels.LiveDanmuInfo();
        f.roomId = curRoomId;
        f.host = "broadcastlv.chat.bilibili.com";
        f.port = 2243;
        f.wssPort = 443;
        BiliModels.AccountSession s = curRepo.getSavedSession();
        boolean anon = s == null || curRepo.isIncognito();
        f.uid = anon ? 0 : s.mid;
        f.buvid3 = (!anon && s.buvid3 != null) ? s.buvid3 : "";
        return f;
    }

    private byte[] authPacket(BiliModels.LiveDanmuInfo info) throws Exception {
        JSONObject auth = new JSONObject();
        auth.put("uid", info.uid);
        auth.put("roomid", info.roomId > 0 ? info.roomId : roomId);
        auth.put("protover", 2);
        if (info.buvid3 != null && !info.buvid3.isEmpty()) auth.put("buvid", info.buvid3);
        auth.put("platform", "web");
        auth.put("type", 2);
        if (info.token != null && !info.token.isEmpty()) auth.put("key", info.token);
        return packPacket(OP_USER_AUTHENTICATION,
                auth.toString().getBytes(StandardCharsets.UTF_8));
    }

    private interface Sender {
        void send(byte[] biliPacket) throws IOException;
    }

    private Thread startHeartbeat(Socket socket, Sender sender, long gen, long curRoomId) {
        Thread hb = new Thread(() -> {
            while (running && sessionGen.get() == gen && !socket.isClosed()) {
                try {
                    Thread.sleep(28_000L);
                    if (!running || sessionGen.get() != gen || socket.isClosed()) break;
                    sender.send(packPacket(OP_HEARTBEAT, new byte[0]));
                } catch (InterruptedException ie) {
                    break;
                } catch (Throwable t) {
                    try { socket.close(); } catch (Throwable ignored) {}
                    break;
                }
            }
        }, "BiliLiveHb-" + curRoomId);
        hb.setDaemon(true);
        hb.start();
        return hb;
    }

    /** Dispatch one bili packet; returns true when auth succeeded. */
    private boolean dispatchPacket(int op, short protoVer, byte[] body, long gen, Listener curListener) {
        if (!running || sessionGen.get() != gen) return false;
        if (op == OP_CONNECT_SUCCESS) {
            streamAuthed = true;
            lastStreamMsgAt = System.currentTimeMillis();
            return true;
        }
        if (op == OP_MESSAGE) {
            lastStreamMsgAt = System.currentTimeMillis();
            List<BiliModels.LiveDanmakuMsg> parsed = decodeMessageBody(protoVer, body);
            if (!parsed.isEmpty() && running && sessionGen.get() == gen) {
                mainHandler.post(() -> {
                    if (running && sessionGen.get() == gen && curListener != null) {
                        curListener.onMessages(parsed);
                    }
                });
            }
        }
        return false;
    }

    // ------------------------------------------------------------------- TCP

    private boolean runTcp(BiliModels.LiveDanmuInfo info, long gen, long curRoomId, Listener curListener) throws Exception {
        Socket socket = new Socket();
        activeSocket = socket;
        Thread hb = null;
        boolean authed = false;
        try {
            int port = info.port > 0 ? info.port : 2243;
            socket.connect(new InetSocketAddress(info.host, port), 8_000);
            socket.setSoTimeout(45_000);
            OutputStream out = socket.getOutputStream();
            DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            Object writeLock = new Object();
            Sender sender = packet -> {
                synchronized (writeLock) {
                    out.write(packet);
                    out.flush();
                }
            };
            sender.send(authPacket(info));
            sender.send(packPacket(OP_HEARTBEAT, new byte[0]));
            hb = startHeartbeat(socket, sender, gen, curRoomId);
            Log.i(TAG, "TCP connected " + info.host + ":" + port + " room=" + curRoomId);
            while (running && sessionGen.get() == gen && !socket.isClosed()) {
                int packetLen = in.readInt();
                short headerLen = in.readShort();
                short protoVer = in.readShort();
                int op = in.readInt();
                in.readInt(); // seq
                if (headerLen < 16 || packetLen < headerLen || packetLen > MAX_PACKET_BYTES) {
                    throw new IOException("bad packet len " + packetLen + " hdr " + headerLen);
                }
                if (headerLen > 16) {
                    int toSkip = headerLen - 16;
                    while (toSkip > 0) {
                        int skipped = in.skipBytes(toSkip);
                        if (skipped <= 0) throw new EOFException("tcp header skip eof");
                        toSkip -= skipped;
                    }
                }
                byte[] body = new byte[packetLen - headerLen];
                if (body.length > 0) in.readFully(body);
                if (dispatchPacket(op, protoVer, body, gen, curListener)) authed = true;
            }
            return authed;
        } finally {
            if (hb != null) hb.interrupt();
            try { socket.close(); } catch (Throwable ignored) {}
            if (activeSocket == socket) activeSocket = null;
        }
    }

    // ------------------------------------------------------------------- WSS

    private boolean runWss(BiliModels.LiveDanmuInfo info, long gen, long curRoomId, Listener curListener) throws Exception {
        int port = info.wssPort > 0 ? info.wssPort : 443;
        SSLSocket socket = (SSLSocket) SSLSocketFactory.getDefault().createSocket();
        activeSocket = socket;
        Thread hb = null;
        boolean authed = false;
        try {
            socket.connect(new InetSocketAddress(info.host, port), 8_000);
            SSLParameters params = socket.getSSLParameters();
            params.setServerNames(Collections.singletonList(new SNIHostName(info.host)));
            params.setEndpointIdentificationAlgorithm("HTTPS");
            socket.setSSLParameters(params);
            socket.startHandshake();
            socket.setSoTimeout(45_000);

            BufferedInputStream in = new BufferedInputStream(socket.getInputStream());
            OutputStream out = socket.getOutputStream();
            wsHandshake(info.host, in, out);

            Object writeLock = new Object();
            Sender sender = packet -> {
                synchronized (writeLock) {
                    writeWsFrame(out, 0x2, packet);
                    out.flush();
                }
            };
            sender.send(authPacket(info));
            sender.send(packPacket(OP_HEARTBEAT, new byte[0]));
            hb = startHeartbeat(socket, sender, gen, curRoomId);
            Log.i(TAG, "WSS connected " + info.host + ":" + port + " room=" + curRoomId);

            ByteArrayOutputStream fragments = new ByteArrayOutputStream();
            while (running && sessionGen.get() == gen && !socket.isClosed()) {
                WsFrame frame = readWsFrame(in);
                switch (frame.opcode) {
                    case 0x9: // ping -> pong
                        synchronized (writeLock) {
                            writeWsFrame(out, 0xA, frame.payload);
                            out.flush();
                        }
                        break;
                    case 0xA: // pong
                        break;
                    case 0x8:
                        throw new IOException("server closed websocket");
                    case 0x0: // continuation
                        fragments.write(frame.payload);
                        if (frame.fin) {
                            if (dispatchWsPayload(fragments.toByteArray(), gen, curListener)) authed = true;
                            fragments.reset();
                        }
                        break;
                    case 0x1:
                    case 0x2:
                        if (frame.fin) {
                            if (dispatchWsPayload(frame.payload, gen, curListener)) authed = true;
                        } else {
                            fragments.reset();
                            fragments.write(frame.payload);
                        }
                        break;
                    default:
                        break;
                }
            }
            return authed;
        } finally {
            if (hb != null) hb.interrupt();
            try { socket.close(); } catch (Throwable ignored) {}
            if (activeSocket == socket) activeSocket = null;
        }
    }

    private void wsHandshake(String host, InputStream in, OutputStream out) throws IOException {
        byte[] keyBytes = new byte[16];
        random.nextBytes(keyBytes);
        String key = Base64.encodeToString(keyBytes, Base64.NO_WRAP);
        String req = "GET /sub HTTP/1.1\r\n"
                + "Host: " + host + "\r\n"
                + "Upgrade: websocket\r\n"
                + "Connection: Upgrade\r\n"
                + "Sec-WebSocket-Key: " + key + "\r\n"
                + "Sec-WebSocket-Version: 13\r\n"
                + "Origin: https://live.bilibili.com\r\n"
                + "User-Agent: Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 "
                + "(KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36\r\n"
                + "\r\n";
        out.write(req.getBytes(StandardCharsets.US_ASCII));
        out.flush();
        // Read headers byte-by-byte on the buffered stream so any frame bytes
        // already in the buffer are preserved for readWsFrame.
        StringBuilder head = new StringBuilder();
        int matched = 0;
        final String end = "\r\n\r\n";
        while (matched < 4) {
            int b = in.read();
            if (b < 0) throw new EOFException("ws handshake eof");
            head.append((char) b);
            if (head.length() > 8192) throw new IOException("ws handshake too large");
            matched = (b == end.charAt(matched)) ? matched + 1 : (b == '\r' ? 1 : 0);
        }
        String status = head.toString();
        if (!status.startsWith("HTTP/1.1 101") && !status.startsWith("HTTP/1.0 101")) {
            throw new IOException("ws handshake rejected: "
                    + status.substring(0, Math.min(80, status.length())));
        }
    }

    private static final class WsFrame {
        boolean fin;
        int opcode;
        byte[] payload;
    }

    private WsFrame readWsFrame(InputStream in) throws IOException {
        int b0 = in.read();
        if (b0 < 0) throw new EOFException("ws eof");
        int b1 = in.read();
        if (b1 < 0) throw new EOFException("ws eof");
        WsFrame f = new WsFrame();
        f.fin = (b0 & 0x80) != 0;
        f.opcode = b0 & 0x0F;
        boolean masked = (b1 & 0x80) != 0;
        long len = b1 & 0x7F;
        if (len == 126) {
            len = ((long) readByte(in) << 8) | readByte(in);
        } else if (len == 127) {
            len = 0;
            for (int i = 0; i < 8; i++) len = (len << 8) | readByte(in);
        }
        if (len < 0 || len > 8L * 1024 * 1024) throw new IOException("ws frame too large " + len);
        byte[] mask = null;
        if (masked) {
            mask = new byte[4];
            readFully(in, mask);
        }
        f.payload = new byte[(int) len];
        if (len > 0) readFully(in, f.payload);
        if (mask != null) {
            for (int i = 0; i < f.payload.length; i++) {
                f.payload[i] ^= mask[i & 3];
            }
        }
        return f;
    }

    private void writeWsFrame(OutputStream out, int opcode, byte[] payload) throws IOException {
        byte[] mask = new byte[4];
        random.nextBytes(mask);
        ByteArrayOutputStream head = new ByteArrayOutputStream(14);
        head.write(0x80 | opcode);
        int len = payload.length;
        if (len < 126) {
            head.write(0x80 | len);
        } else if (len <= 0xFFFF) {
            head.write(0x80 | 126);
            head.write((len >>> 8) & 0xFF);
            head.write(len & 0xFF);
        } else {
            head.write(0x80 | 127);
            for (int i = 7; i >= 0; i--) head.write((int) ((long) len >>> (8 * i)) & 0xFF);
        }
        head.write(mask);
        out.write(head.toByteArray());
        byte[] masked = new byte[len];
        for (int i = 0; i < len; i++) masked[i] = (byte) (payload[i] ^ mask[i & 3]);
        out.write(masked);
    }

    /** A WS payload carries one or more concatenated bili packets. */
    private boolean dispatchWsPayload(byte[] payload, long gen, Listener curListener) {
        boolean authed = false;
        int idx = 0;
        while (idx + 16 <= payload.length) {
            ByteBuffer hdr = ByteBuffer.wrap(payload, idx, 16).order(ByteOrder.BIG_ENDIAN);
            int packetLen = hdr.getInt();
            short headerLen = hdr.getShort();
            short protoVer = hdr.getShort();
            int op = hdr.getInt();
            hdr.getInt(); // seq
            if (headerLen < 16 || packetLen < headerLen || idx + packetLen > payload.length) break;
            byte[] body = new byte[packetLen - headerLen];
            System.arraycopy(payload, idx + headerLen, body, 0, body.length);
            if (dispatchPacket(op, protoVer, body, gen, curListener)) authed = true;
            idx += packetLen;
        }
        return authed;
    }

    private static int readByte(InputStream in) throws IOException {
        int b = in.read();
        if (b < 0) throw new EOFException("ws eof");
        return b;
    }

    private static void readFully(InputStream in, byte[] buf) throws IOException {
        int off = 0;
        while (off < buf.length) {
            int n = in.read(buf, off, buf.length - off);
            if (n < 0) throw new EOFException("ws eof");
            off += n;
        }
    }

    // ------------------------------------------------------------- bili codec

    private static byte[] packPacket(int op, byte[] payload) {
        int total = 16 + payload.length;
        ByteBuffer buf = ByteBuffer.allocate(total).order(ByteOrder.BIG_ENDIAN);
        buf.putInt(total);
        buf.putShort((short) 16);
        buf.putShort((short) 1);
        buf.putInt(op);
        buf.putInt(1);
        if (payload.length > 0) buf.put(payload);
        return buf.array();
    }

    private static List<BiliModels.LiveDanmakuMsg> decodeMessageBody(short protoVer, byte[] body) {
        List<BiliModels.LiveDanmakuMsg> out = new ArrayList<>();
        if (body == null || body.length == 0) return out;
        if (protoVer == 2) {
            byte[] decompressed = inflateZlib(body);
            if (decompressed != null) {
                int idx = 0;
                while (idx + 16 <= decompressed.length) {
                    ByteBuffer hdr = ByteBuffer.wrap(decompressed, idx, 16).order(ByteOrder.BIG_ENDIAN);
                    int subLen = hdr.getInt();
                    short subHdr = hdr.getShort();
                    hdr.getShort(); // ver
                    int subOp = hdr.getInt();
                    hdr.getInt(); // seq
                    if (subHdr < 16 || subLen < subHdr || idx + subLen > decompressed.length) break;
                    if (subOp == OP_MESSAGE && subLen > subHdr) {
                        parseJsonEvent(new String(decompressed, idx + subHdr,
                                subLen - subHdr, StandardCharsets.UTF_8), out);
                    }
                    idx += subLen;
                }
            }
        } else if (protoVer == 0 || protoVer == 1) {
            parseJsonEvent(new String(body, StandardCharsets.UTF_8), out);
        }
        return out;
    }

    private static byte[] inflateZlib(byte[] data) {
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(data);
            ByteArrayOutputStream baos = new ByteArrayOutputStream(Math.min(data.length * 2, 65536));
            byte[] buf = new byte[4096];
            int total = 0;
            while (!inflater.finished()) {
                int count = inflater.inflate(buf);
                if (count == 0) {
                    if (inflater.finished() || inflater.needsInput() || inflater.needsDictionary()) break;
                } else {
                    if (total + count > MAX_INFLATED_BYTES) return null;
                    baos.write(buf, 0, count);
                    total += count;
                }
            }
            return baos.toByteArray();
        } catch (Throwable ignored) {
            return null;
        } finally {
            inflater.end();
        }
    }

    private static void parseJsonEvent(String raw, List<BiliModels.LiveDanmakuMsg> out) {
        BiliModels.LiveDanmakuMsg msg = BiliRepository.parseLiveDanmakuEvent(raw);
        if (msg != null) {
            if (msg.timeline == null || msg.timeline.isEmpty()) {
                msg.timeline = String.valueOf(System.currentTimeMillis() / 1000L);
            }
            out.add(msg);
        }
    }
}
