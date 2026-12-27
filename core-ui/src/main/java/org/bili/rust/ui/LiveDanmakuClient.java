package org.bili.rust.ui;

import android.os.Handler;
import android.os.Looper;

import org.bili.rust.bridge.BiliModels;
import org.bili.rust.bridge.BiliRepository;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.Inflater;

/**
 * Pure Java Bilibili Live Danmaku TCP binary protocol client (protover=2 zlib + op=7 auth + 30s op=2 heartbeat).
 * Delivers real-time DANMU_MSG and SUPER_CHAT_MESSAGE events without external WebSocket dependencies.
 */
public final class LiveDanmakuClient {
    public interface Listener {
        void onMessages(List<BiliModels.LiveDanmakuMsg> messages);
    }

    private static final int OP_HEARTBEAT = 2;
    private static final int OP_HEARTBEAT_REPLY = 3;
    private static final int OP_MESSAGE = 5;
    private static final int OP_USER_AUTHENTICATION = 7;
    private static final int OP_CONNECT_SUCCESS = 8;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private volatile boolean running = false;
    private Thread workerThread;
    private volatile Socket activeSocket;

    public synchronized void start(BiliRepository repo, long roomId, Listener listener) {
        stop();
        if (repo == null || roomId <= 0 || listener == null) return;
        running = true;

        // First try fetching recent room history (in case the room/session provides it)
        repo.getLiveDanmakuHistory(roomId, new BiliRepository.Callback<List<BiliModels.LiveDanmakuMsg>>() {
            @Override
            public void onSuccess(List<BiliModels.LiveDanmakuMsg> data) {
                if (running && data != null && !data.isEmpty()) {
                    listener.onMessages(data);
                }
            }
            @Override public void onError(String message) {}
        });

        // Then fetch WBI-signed getDanmuInfo and connect real-time TCP danmaku stream
        repo.getLiveDanmuInfo(roomId, new BiliRepository.Callback<BiliModels.LiveDanmuInfo>() {
            @Override
            public void onSuccess(BiliModels.LiveDanmuInfo info) {
                if (!running || info == null || info.host == null || info.host.isEmpty()) return;
                launchSocketLoop(info, listener);
            }

            @Override
            public void onError(String message) {
                if (!running) return;
                BiliModels.LiveDanmuInfo fallback = new BiliModels.LiveDanmuInfo();
                fallback.roomId = roomId;
                fallback.host = "broadcastlv.chat.bilibili.com";
                fallback.port = 2243;
                BiliModels.AccountSession s = repo.getSavedSession();
                fallback.uid = (s != null && !repo.isIncognito()) ? s.mid : 0;
                fallback.buvid3 = (s != null && !repo.isIncognito() && s.buvid3 != null) ? s.buvid3 : "";
                launchSocketLoop(fallback, listener);
            }
        });
    }

    public synchronized void stop() {
        running = false;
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

    private void launchSocketLoop(BiliModels.LiveDanmuInfo info, Listener listener) {
        workerThread = new Thread(() -> {
            int retries = 0;
            while (running && retries < 6) {
                Socket socket = null;
                Thread hbThread = null;
                try {
                    socket = new Socket();
                    activeSocket = socket;
                    int port = info.port > 0 ? info.port : 2243;
                    socket.connect(new InetSocketAddress(info.host, port), 8000);
                    socket.setSoTimeout(45_000);

                    OutputStream out = socket.getOutputStream();
                    DataInputStream in = new DataInputStream(socket.getInputStream());

                    JSONObject auth = new JSONObject();
                    auth.put("uid", info.uid);
                    auth.put("roomid", info.roomId);
                    auth.put("protover", 2);
                    if (info.buvid3 != null && !info.buvid3.isEmpty()) {
                        auth.put("buvid", info.buvid3);
                    }
                    auth.put("platform", "web");
                    auth.put("type", 2);
                    if (info.token != null && !info.token.isEmpty()) {
                        auth.put("key", info.token);
                    }
                    byte[] authBytes = auth.toString().getBytes(StandardCharsets.UTF_8);
                    out.write(packPacket(OP_USER_AUTHENTICATION, authBytes));
                    out.write(packPacket(OP_HEARTBEAT, new byte[0]));
                    out.flush();

                    final Socket hbSocket = socket;
                    hbThread = new Thread(() -> {
                        while (running && !hbSocket.isClosed()) {
                            try {
                                Thread.sleep(28_000L);
                                if (!running || hbSocket.isClosed()) break;
                                synchronized (hbSocket) {
                                    hbSocket.getOutputStream().write(packPacket(OP_HEARTBEAT, new byte[0]));
                                    hbSocket.getOutputStream().flush();
                                }
                            } catch (InterruptedException ie) {
                                break;
                            } catch (Throwable t) {
                                break;
                            }
                        }
                    }, "BiliLiveHb-" + info.roomId);
                    hbThread.setDaemon(true);
                    hbThread.start();

                    retries = 0;
                    while (running && !socket.isClosed()) {
                        int packetLen = in.readInt();
                        short headerLen = in.readShort();
                        short protoVer = in.readShort();
                        int op = in.readInt();
                        in.readInt(); // seq
                        if (packetLen < headerLen || packetLen > 2 * 1024 * 1024) {
                            break;
                        }
                        int bodyLen = packetLen - headerLen;
                        if (headerLen > 16) {
                            in.skipBytes(headerLen - 16);
                        }
                        byte[] body = new byte[bodyLen];
                        if (bodyLen > 0) {
                            in.readFully(body);
                        }
                        if (op == OP_MESSAGE) {
                            List<BiliModels.LiveDanmakuMsg> parsed = decodeMessageBody(protoVer, body);
                            if (!parsed.isEmpty() && running) {
                                mainHandler.post(() -> {
                                    if (running) listener.onMessages(parsed);
                                });
                            }
                        }
                    }
                } catch (Throwable ignored) {
                    retries++;
                } finally {
                    if (hbThread != null) hbThread.interrupt();
                    if (socket != null) {
                        try { socket.close(); } catch (Throwable ignored) {}
                    }
                }
                if (running) {
                    try { Thread.sleep(2500L); } catch (InterruptedException ie) { break; }
                }
            }
        }, "BiliLiveDm-" + info.roomId);
        workerThread.setDaemon(true);
        workerThread.start();
    }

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
                    if (subLen < subHdr || idx + subLen > decompressed.length) break;
                    if (subOp == OP_MESSAGE && subLen > subHdr) {
                        parseJsonEvent(new String(decompressed, idx + subHdr, subLen - subHdr, StandardCharsets.UTF_8), out);
                    }
                    idx += subLen;
                }
            }
        } else if (protoVer == 0) {
            parseJsonEvent(new String(body, StandardCharsets.UTF_8), out);
        }
        return out;
    }

    private static byte[] inflateZlib(byte[] data) {
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(data);
            ByteArrayOutputStream baos = new ByteArrayOutputStream(data.length * 2);
            byte[] buf = new byte[4096];
            while (!inflater.finished()) {
                int count = inflater.inflate(buf);
                if (count == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break;
                } else {
                    baos.write(buf, 0, count);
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
        try {
            JSONObject obj = new JSONObject(raw);
            String cmd = obj.optString("cmd", "");
            if (cmd.startsWith("DANMU_MSG")) {
                JSONArray info = obj.optJSONArray("info");
                if (info == null || info.length() < 3) return;
                String text = info.optString(1, "").trim();
                if (text.isEmpty()) return;
                JSONArray user = info.optJSONArray(2);
                long uid = user != null ? user.optLong(0, 0) : 0;
                String uname = user != null ? user.optString(1, "观众") : "观众";
                String medalName = "";
                int medalLevel = 0;
                JSONArray medal = info.optJSONArray(3);
                if (medal != null && medal.length() >= 2) {
                    medalLevel = medal.optInt(0, 0);
                    medalName = medal.optString(1, "");
                }
                BiliModels.LiveDanmakuMsg msg = new BiliModels.LiveDanmakuMsg();
                msg.uid = uid;
                msg.uname = uname;
                msg.text = text;
                msg.medalName = medalName;
                msg.medalLevel = medalLevel;
                msg.timeline = String.valueOf(System.nanoTime());
                out.add(msg);
            } else if ("SUPER_CHAT_MESSAGE".equals(cmd)) {
                JSONObject data = obj.optJSONObject("data");
                if (data == null) return;
                String text = data.optString("message", "").trim();
                if (text.isEmpty()) return;
                JSONObject u = data.optJSONObject("user_info");
                BiliModels.LiveDanmakuMsg msg = new BiliModels.LiveDanmakuMsg();
                msg.uid = data.optLong("uid", 0);
                msg.uname = u != null ? u.optString("uname", "SC 观众") : "SC 观众";
                msg.text = "[SC] " + text;
                msg.timeline = String.valueOf(System.nanoTime());
                out.add(msg);
            }
        } catch (Throwable ignored) {}
    }
}
