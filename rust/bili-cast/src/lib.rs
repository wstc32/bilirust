use serde::{Deserialize, Serialize};
use std::collections::{HashMap, VecDeque};
use std::net::{Ipv4Addr, SocketAddrV4};
use std::sync::Arc;
use std::time::Duration;
use thiserror::Error;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpStream, UdpSocket};
use tokio::sync::{Mutex, Notify, RwLock};

pub const BILICAST_DISCOVERY_PORT: u16 = 19088;
pub const BILICAST_CONTROL_DEFAULT_PORT: u16 = 19089;
const DISCOVER_MAGIC: &str = "BILICAST_DISCOVER_V1";
const ANNOUNCE_PREFIX: &str = "BILICAST_ANNOUNCE_V1:";

#[derive(Debug, Error)]
pub enum CastError {
    #[error("io error: {0}")]
    Io(#[from] std::io::Error),
    #[error("http error: {0}")]
    Http(#[from] reqwest::Error),
    #[error("json error: {0}")]
    Json(#[from] serde_json::Error),
    #[error("protocol error: {0}")]
    Protocol(String),
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct CastDevice {
    pub id: String,
    pub name: String,
    pub host: String,
    pub port: u16,
    /// "bilicast" (native TV edition with danmaku & remote) or "dlna" (UPnP MediaRenderer)
    pub protocol: String,
    pub control_url: String,
    pub pin_required: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CastCommand {
    /// "play" | "pause" | "resume" | "seek" | "seek_delta" | "speed" | "volume" |
    /// "toggle_danmaku" | "switch_qn" | "stop"
    pub cmd: String,
    #[serde(default)]
    pub bvid: String,
    #[serde(default)]
    pub cid: i64,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub pos_ms: i64,
    #[serde(default)]
    pub qn: i32,
    #[serde(default = "default_true")]
    pub danmaku: bool,
    #[serde(default = "default_speed")]
    pub speed: f32,
    #[serde(default)]
    pub volume: i32,
    #[serde(default)]
    pub pin: String,
}

impl CastCommand {
    /// Clamp remote-control values to sane ranges (protocol authority is
    /// Rust; the TV UI only applies the already-validated command).
    pub fn sanitized(mut self) -> Self {
        if !self.speed.is_finite() || self.speed <= 0.0 {
            self.speed = 1.0;
        }
        self.speed = self.speed.clamp(0.25, 3.0);
        if self.volume > 100 {
            self.volume = 100;
        }
        if self.qn < 0 {
            self.qn = 0;
        }
        self
    }
}

fn default_true() -> bool {
    true
}

fn default_speed() -> f32 {
    1.0
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(default)]
pub struct TvPlaybackStatus {
    pub playing: bool,
    pub bvid: String,
    pub title: String,
    pub pos_ms: i64,
    pub duration_ms: i64,
    pub danmaku_enabled: bool,
    pub qn: i32,
    /// Playback speed multiplier (1.0 = normal).
    #[serde(default = "default_speed")]
    pub speed: f32,
    /// TV media volume as 0..=100 percent; -1 when unknown (older TV builds).
    #[serde(default = "default_volume")]
    pub volume: i32,
    /// True when the TV is playing a live room (seek/speed do not apply).
    pub live: bool,
}

fn default_volume() -> i32 {
    -1
}

impl Default for TvPlaybackStatus {
    fn default() -> Self {
        Self {
            playing: false,
            bvid: String::new(),
            title: String::new(),
            pos_ms: 0,
            duration_ms: 0,
            danmaku_enabled: true,
            qn: 0,
            speed: 1.0,
            volume: -1,
            live: false,
        }
    }
}

/// TV-side Cast Receiver runtime (UDP responder + HTTP JSON control server).
pub struct TvCastReceiver {
    pending_commands: Arc<Mutex<VecDeque<CastCommand>>>,
    cmd_notify: Arc<Notify>,
    status: Arc<RwLock<TvPlaybackStatus>>,
    running: Arc<RwLock<bool>>,
    control_port: Arc<RwLock<u16>>,
    shutdown: Arc<Notify>,
    start_lock: Arc<Mutex<()>>,
    tasks: Arc<Mutex<Vec<tokio::task::JoinHandle<()>>>>,
}

impl Default for TvCastReceiver {
    fn default() -> Self {
        Self::new()
    }
}

impl TvCastReceiver {
    pub fn new() -> Self {
        Self {
            pending_commands: Arc::new(Mutex::new(VecDeque::new())),
            cmd_notify: Arc::new(Notify::new()),
            status: Arc::new(RwLock::new(TvPlaybackStatus::default())),
            running: Arc::new(RwLock::new(false)),
            control_port: Arc::new(RwLock::new(BILICAST_CONTROL_DEFAULT_PORT)),
            shutdown: Arc::new(Notify::new()),
            start_lock: Arc::new(Mutex::new(())),
            tasks: Arc::new(Mutex::new(Vec::new())),
        }
    }

    pub async fn start(&self, device_name: String, pin: String, port: u16) -> Result<u16, CastError> {
        let _start_guard = self.start_lock.lock().await;
        {
            let running = self.running.read().await;
            if *running {
                return Ok(*self.control_port.read().await);
            }
        }

        let listen_port = if port == 0 {
            BILICAST_CONTROL_DEFAULT_PORT
        } else {
            port
        };
        let tcp_sock = tokio::net::TcpSocket::new_v4()?;
        let _ = tcp_sock.set_reuseaddr(true);
        tcp_sock.bind(std::net::SocketAddr::from(([0, 0, 0, 0], listen_port)))?;
        let listener = tcp_sock.listen(32)?;
        let bound_port = listener.local_addr()?.port();
        // Bind UDP discovery socket synchronously so failures are visible immediately
        let udp_socket = match UdpSocket::bind(("0.0.0.0", BILICAST_DISCOVERY_PORT)).await {
            Ok(sock) => Some(sock),
            Err(err) => {
                eprintln!(
                    "bili-cast: UDP discovery bind on port {} failed (continuing with HTTP control): {}",
                    BILICAST_DISCOVERY_PORT, err
                );
                None
            }
        };

        *self.control_port.write().await = bound_port;
        *self.running.write().await = true;

        let cmds = self.pending_commands.clone();
        let cmd_notify = self.cmd_notify.clone();
        let status = self.status.clone();
        let running_http = self.running.clone();
        let shutdown_http = self.shutdown.clone();
        let pin_http = pin.clone();

        let http_handle = tokio::spawn(async move {
            loop {
                if !*running_http.read().await {
                    break;
                }
                let accepted = tokio::select! {
                    _ = shutdown_http.notified() => break,
                    res = listener.accept() => res,
                };
                let Ok((mut stream, _addr)) = accepted else {
                    continue;
                };
                let _ = stream.set_nodelay(true);
                let cmds_c = cmds.clone();
                let cmd_notify_c = cmd_notify.clone();
                let status_c = status.clone();
                let expected_pin = pin_http.clone();
                let shutdown_conn = shutdown_http.clone();
                tokio::spawn(async move {
                    let mut first_req = true;
                    loop {
                        let idle_wait = if first_req {
                            Duration::from_secs(3)
                        } else {
                            Duration::from_secs(30)
                        };
                        first_req = false;
                        let req_opt = tokio::select! {
                            _ = shutdown_conn.notified() => None,
                            r = read_http_request_ka(&mut stream, idle_wait) => r,
                        };
                        let Some((first_line, body, client_close)) = req_opt else {
                            break;
                        };

                        let (status_line, resp_json, is_ok) = if first_line.starts_with("GET /cast/status") {
                            let st = status_c.read().await.clone();
                            (
                                "HTTP/1.1 200 OK",
                                serde_json::to_string(&st).unwrap_or_else(|_| "{}".into()),
                                true,
                            )
                        } else if first_line.starts_with("POST /cast/") {
                            match serde_json::from_str::<CastCommand>(&body) {
                                Ok(cmd) => {
                                    if !expected_pin.is_empty() && cmd.pin != expected_pin {
                                        (
                                            "HTTP/1.1 403 Forbidden",
                                            serde_json::json!({"ok": false, "error": "invalid_pin"}).to_string(),
                                            false,
                                        )
                                    } else {
                                        cmds_c.lock().await.push_back(cmd.sanitized());
                                        cmd_notify_c.notify_one();
                                        ("HTTP/1.1 200 OK", serde_json::json!({"ok": true}).to_string(), true)
                                    }
                                }
                                Err(e) => (
                                    "HTTP/1.1 400 Bad Request",
                                    serde_json::json!({"ok": false, "error": e.to_string()}).to_string(),
                                    false,
                                ),
                            }
                        } else {
                            (
                                "HTTP/1.1 404 Not Found",
                                serde_json::json!({"ok": false, "error": "not_found"}).to_string(),
                                false,
                            )
                        };

                        let should_close = client_close || !is_ok;
                        let conn_hdr = if should_close { "close" } else { "keep-alive" };
                        let resp = format!(
                            "{}\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: {}\r\n\r\n{}",
                            status_line,
                            resp_json.len(),
                            conn_hdr,
                            resp_json
                        );
                        if stream.write_all(resp.as_bytes()).await.is_err() || should_close {
                            break;
                        }
                    }
                });
            }
        });

        let mut handles = vec![http_handle];

        if let Some(udp) = udp_socket {
            let running_udp = self.running.clone();
            let shutdown_udp = self.shutdown.clone();
            let dev_name_udp = if device_name.trim().is_empty() {
                "BiliRust TV".to_string()
            } else {
                device_name
            };
            let pin_required = !pin.is_empty();

            let udp_handle = tokio::spawn(async move {
                let mut buf = [0u8; 1024];
                loop {
                    if !*running_udp.read().await {
                        break;
                    }
                    let recv = tokio::select! {
                        _ = shutdown_udp.notified() => break,
                        res = udp.recv_from(&mut buf) => res,
                    };
                    if let Ok((n, src)) = recv {
                        let msg = String::from_utf8_lossy(&buf[..n]);
                        if msg.trim() == DISCOVER_MAGIC {
                            let info = serde_json::json!({
                                "name": dev_name_udp,
                                "port": bound_port,
                                "protocol": "bilicast",
                                "pin_required": pin_required
                            });
                            let reply = format!("{}{}", ANNOUNCE_PREFIX, info);
                            let _ = udp.send_to(reply.as_bytes(), src).await;
                        }
                    }
                }
            });
            handles.push(udp_handle);
        }

        let mut task_guard = self.tasks.lock().await;
        task_guard.extend(handles);

        Ok(bound_port)
    }

    pub async fn stop(&self) {
        let _start_guard = self.start_lock.lock().await;
        *self.running.write().await = false;
        self.shutdown.notify_waiters();
        self.cmd_notify.notify_waiters();
        let handles: Vec<_> = {
            let mut task_guard = self.tasks.lock().await;
            task_guard.drain(..).collect()
        };
        for h in handles {
            h.abort();
            let _ = h.await;
        }
    }

    pub async fn poll_command(&self) -> Option<CastCommand> {
        self.pending_commands.lock().await.pop_front()
    }

    /// Zero-CPU wait for the next remote cast command; wakes immediately on push or stop.
    pub async fn wait_command(&self, timeout_ms: u64) -> Option<CastCommand> {
        let max_wait = Duration::from_millis(timeout_ms.min(30_000));
        let deadline = tokio::time::Instant::now() + max_wait;
        loop {
            let notified = self.cmd_notify.notified();
            if let Some(cmd) = self.pending_commands.lock().await.pop_front() {
                return Some(cmd);
            }
            if !*self.running.read().await || timeout_ms == 0 {
                return None;
            }
            let rem = deadline.saturating_duration_since(tokio::time::Instant::now());
            if rem.is_zero() {
                return None;
            }
            tokio::select! {
                _ = notified => continue,
                _ = self.shutdown.notified() => return None,
                _ = tokio::time::sleep(rem) => return None,
            }
        }
    }

    pub async fn update_status(&self, new_status: TvPlaybackStatus) {
        *self.status.write().await = new_status;
    }
}

/// Discover both native BiliRust TV receivers and standard DLNA MediaRenderers on the LAN.
pub async fn discover_devices(timeout_ms: u64) -> Result<Vec<CastDevice>, CastError> {
    let wait = Duration::from_millis(timeout_ms.clamp(400, 5000));
    let (native_res, dlna_res) = tokio::join!(
        discover_bilicast_tvs(wait),
        discover_dlna_renderers(wait)
    );

    let mut map: HashMap<String, CastDevice> = HashMap::new();
    if let Ok(list) = native_res {
        for dev in list {
            map.insert(dev.id.clone(), dev);
        }
    }
    if let Ok(list) = dlna_res {
        for dev in list {
            map.entry(dev.id.clone()).or_insert(dev);
        }
    }

    let mut devices: Vec<CastDevice> = map.into_values().collect();
    devices.sort_by(|a, b| a.protocol.cmp(&b.protocol).then(a.name.cmp(&b.name)));
    Ok(devices)
}

struct AbortOnDrop(tokio::task::JoinHandle<()>);

impl Drop for AbortOnDrop {
    fn drop(&mut self) {
        self.0.abort();
    }
}

fn parse_announce_port(val: &serde_json::Value) -> Option<u16> {
    match val.get("port") {
        None | Some(serde_json::Value::Null) => Some(BILICAST_CONTROL_DEFAULT_PORT),
        Some(v) => {
            let p = v.as_u64()?;
            if (1..=65535).contains(&p) {
                Some(p as u16)
            } else {
                None
            }
        }
    }
}

async fn discover_bilicast_tvs(wait: Duration) -> Result<Vec<CastDevice>, CastError> {
    let socket = UdpSocket::bind("0.0.0.0:0").await?;
    socket.set_broadcast(true)?;
    let bcast = SocketAddrV4::new(Ipv4Addr::BROADCAST, BILICAST_DISCOVERY_PORT);
    let _ = socket.send_to(DISCOVER_MAGIC.as_bytes(), bcast).await;
    // Repeat: single broadcast is easily lost on busy Wi-Fi / TV sleep.
    let sock2 = std::sync::Arc::new(socket);
    let socket = sock2.clone();
    let _bcast_guard = AbortOnDrop(tokio::spawn(async move {
        for _ in 0..6 {
            tokio::time::sleep(Duration::from_millis(350)).await;
            let _ = sock2.send_to(DISCOVER_MAGIC.as_bytes(), bcast).await;
        }
    }));

    let mut found = Vec::new();
    let deadline = tokio::time::Instant::now() + wait;
    let mut buf = [0u8; 2048];

    while tokio::time::Instant::now() < deadline {
        let rem = deadline.saturating_duration_since(tokio::time::Instant::now());
        match tokio::time::timeout(rem, socket.recv_from(&mut buf)).await {
            Ok(Ok((n, src))) => {
                let text = String::from_utf8_lossy(&buf[..n]);
                if let Some(json_part) = text.strip_prefix(ANNOUNCE_PREFIX) {
                    if let Ok(val) = serde_json::from_str::<serde_json::Value>(json_part) {
                        let host = src.ip().to_string();
                        let Some(port) = parse_announce_port(&val) else {
                            continue;
                        };
                        let name = val["name"]
                            .as_str()
                            .unwrap_or("BiliRust TV")
                            .to_string();
                        let pin_required = val["pin_required"].as_bool().unwrap_or(false);
                        found.push(CastDevice {
                            id: format!("bilicast:{}:{}", host, port),
                            name,
                            host: host.clone(),
                            port,
                            protocol: "bilicast".into(),
                            control_url: format!("http://{}:{}/cast/command", host, port),
                            pin_required,
                        });
                    }
                }
            }
            _ => break,
        }
    }
    Ok(found)
}

async fn discover_dlna_renderers(wait: Duration) -> Result<Vec<CastDevice>, CastError> {
    let socket = UdpSocket::bind("0.0.0.0:0").await?;
    let ssdp_addr = SocketAddrV4::new(Ipv4Addr::new(239, 255, 255, 250), 1900);
    let msearch = concat!(
        "M-SEARCH * HTTP/1.1\r\n",
        "HOST: 239.255.255.250:1900\r\n",
        "MAN: \"ssdp:discover\"\r\n",
        "MX: 2\r\n",
        "ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n"
    );
    let _ = socket.send_to(msearch.as_bytes(), ssdp_addr).await;

    let mut found = Vec::new();
    let deadline = tokio::time::Instant::now() + wait;
    let mut buf = [0u8; 4096];

    while tokio::time::Instant::now() < deadline {
        let rem = deadline.saturating_duration_since(tokio::time::Instant::now());
        match tokio::time::timeout(rem, socket.recv_from(&mut buf)).await {
            Ok(Ok((n, src))) => {
                let text = String::from_utf8_lossy(&buf[..n]);
                if let Some(loc) = extract_header(&text, "LOCATION") {
                    let host = src.ip().to_string();
                    let server = extract_header(&text, "SERVER").unwrap_or_else(|| "DLNA TV".into());
                    found.push(CastDevice {
                        id: format!("dlna:{}", loc),
                        name: format!("DLNA ({})", server.split('/').next().unwrap_or("Renderer")),
                        host,
                        port: 0,
                        protocol: "dlna".into(),
                        control_url: loc,
                        pin_required: false,
                    });
                }
            }
            _ => break,
        }
    }
    Ok(found)
}

fn cast_http_client() -> Result<&'static reqwest::Client, CastError> {
    static CLIENT: std::sync::OnceLock<reqwest::Client> = std::sync::OnceLock::new();
    if let Some(c) = CLIENT.get() {
        return Ok(c);
    }
    let built = reqwest::Client::builder()
        .connect_timeout(Duration::from_secs(3))
        .pool_max_idle_per_host(4)
        .pool_idle_timeout(Duration::from_secs(60))
        .tcp_keepalive(Duration::from_secs(30))
        .tcp_nodelay(true)
        .build()?;
    let _ = CLIENT.set(built);
    Ok(CLIENT.get().expect("cast client initialized"))
}

/// Send a command to a native BiliRust TV receiver.
pub async fn send_bilicast_command(
    host: &str,
    port: u16,
    cmd: &CastCommand,
) -> Result<String, CastError> {
    let client = cast_http_client()?;
    let url = format!("http://{}:{}/cast/command", host, port);
    let resp = client
        .post(&url)
        .timeout(Duration::from_secs(5))
        .json(cmd)
        .send()
        .await?;
    let status = resp.status();
    let text = resp.text().await?;
    if !status.is_success() {
        return Err(CastError::Protocol(format!("http {}: {}", status.as_u16(), text)));
    }
    Ok(text)
}

/// Query current playback status from a native BiliRust TV receiver.
pub async fn fetch_bilicast_status(host: &str, port: u16) -> Result<TvPlaybackStatus, CastError> {
    let client = cast_http_client()?;
    let url = format!("http://{}:{}/cast/status", host, port);
    let status = client
        .get(&url)
        .timeout(Duration::from_secs(4))
        .send()
        .await?
        .json::<TvPlaybackStatus>()
        .await?;
    Ok(status)
}

/// Standard DLNA AVTransport SetAVTransportURI + Play fallback for third-party TVs.
/// Accepts either an SSDP LOCATION device description XML URL or a direct AVTransport controlURL.
pub async fn send_dlna_play(location_or_control_url: &str, media_url: &str, title: &str) -> Result<(), CastError> {
    let client = cast_http_client()?;

    let av_transport_url = resolve_if_device_description(&client, location_or_control_url).await;

    let escaped_url = xml_escape(media_url);
    let escaped_title = xml_escape(title);

    let set_uri_soap = format!(
        concat!(
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>",
            "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" ",
            "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">",
            "<s:Body><u:SetAVTransportURI xmlns:u=\"urn:schemas-upnp-org:service:AVTransport:1\">",
            "<InstanceID>0</InstanceID>",
            "<CurrentURI>{}</CurrentURI>",
            "<CurrentURIMetaData>&lt;DIDL-Lite xmlns=&quot;urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/&quot; ",
            "xmlns:dc=&quot;http://purl.org/dc/elements/1.1/&quot;&gt;&lt;item id=&quot;0&quot; parentID=&quot;-1&quot;&gt;",
            "&lt;dc:title&gt;{}&lt;/dc:title&gt;&lt;/item&gt;&lt;/DIDL-Lite&gt;</CurrentURIMetaData>",
            "</u:SetAVTransportURI></s:Body></s:Envelope>"
        ),
        escaped_url, escaped_title
    );

    let set_resp = client
        .post(&av_transport_url)
        .timeout(Duration::from_secs(5))
        .header("Content-Type", "text/xml; charset=\"utf-8\"")
        .header(
            "SOAPACTION",
            "\"urn:schemas-upnp-org:service:AVTransport:1#SetAVTransportURI\"",
        )
        .body(set_uri_soap)
        .send()
        .await?;
    if !set_resp.status().is_success() {
        return Err(CastError::Protocol(format!(
            "DLNA SetAVTransportURI failed with HTTP {}",
            set_resp.status().as_u16()
        )));
    }

    let play_soap = concat!(
        "<?xml version=\"1.0\" encoding=\"utf-8\"?>",
        "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" ",
        "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">",
        "<s:Body><u:Play xmlns:u=\"urn:schemas-upnp-org:service:AVTransport:1\">",
        "<InstanceID>0</InstanceID><Speed>1</Speed>",
        "</u:Play></s:Body></s:Envelope>"
    );

    let play_resp = client
        .post(&av_transport_url)
        .timeout(Duration::from_secs(5))
        .header("Content-Type", "text/xml; charset=\"utf-8\"")
        .header(
            "SOAPACTION",
            "\"urn:schemas-upnp-org:service:AVTransport:1#Play\"",
        )
        .body(play_soap)
        .send()
        .await?;
    if !play_resp.status().is_success() {
        return Err(CastError::Protocol(format!(
            "DLNA Play failed with HTTP {}",
            play_resp.status().as_u16()
        )));
    }

    Ok(())
}

async fn resolve_if_device_description(client: &reqwest::Client, url: &str) -> String {
    if let Ok(resp) = client
        .get(url)
        .timeout(Duration::from_secs(5))
        .send()
        .await
    {
        if resp.status().is_success() {
            if let Ok(xml) = resp.text().await {
                if let Some(ctrl) = resolve_dlna_control_url(url, &xml) {
                    return ctrl;
                }
            }
        }
    }
    url.to_string()
}

/// Parse UPnP MediaRenderer device description XML and extract the resolved AVTransport controlURL.
pub fn resolve_dlna_control_url(location_url: &str, xml: &str) -> Option<String> {
    let mut cursor = xml;
    while let Some(s_start) = cursor.find("<service>") {
        let after = &cursor[s_start + "<service>".len()..];
        let s_end = after.find("</service>")?;
        let block = &after[..s_end];
        if block.contains("urn:schemas-upnp-org:service:AVTransport:1") {
            if let Some(ctrl_raw) = extract_xml_tag(block, "controlURL") {
                return Some(resolve_relative_url(location_url, ctrl_raw.trim()));
            }
        }
        cursor = &after[s_end + "</service>".len()..];
    }
    None
}

fn extract_xml_tag<'a>(xml: &'a str, tag: &str) -> Option<&'a str> {
    let open = format!("<{}>", tag);
    let close = format!("</{}>", tag);
    let start = xml.find(&open)? + open.len();
    let rest = &xml[start..];
    let end = rest.find(&close)?;
    Some(&rest[..end])
}

fn resolve_relative_url(base_url: &str, target: &str) -> String {
    if target.starts_with("http://") || target.starts_with("https://") {
        return target.to_string();
    }
    if let Some(scheme_end) = base_url.find("://") {
        let after_scheme = &base_url[scheme_end + 3..];
        let origin = match after_scheme.find('/') {
            Some(slash) => &base_url[..scheme_end + 3 + slash],
            None => base_url,
        };
        if target.starts_with('/') {
            return format!("{}{}", origin, target);
        }
        let base_dir = match base_url.rfind('/') {
            Some(pos) if pos >= scheme_end + 3 => &base_url[..=pos],
            _ => return format!("{}/{}", origin, target),
        };
        return format!("{}{}", base_dir, target);
    }
    target.to_string()
}

#[cfg(test)]
async fn read_http_request(stream: &mut TcpStream) -> Option<(String, String)> {
    read_http_request_ka(stream, Duration::from_secs(3))
        .await
        .map(|(line, body, _)| (line, body))
}

async fn read_http_request_ka(
    stream: &mut TcpStream,
    first_read_timeout: Duration,
) -> Option<(String, String, bool)> {
    const MAX_REQ_BYTES: usize = 65536;
    let mut data = Vec::with_capacity(2048);
    let mut chunk = [0u8; 2048];
    let header_end: usize;
    let mut is_first_chunk = true;

    loop {
        let wait = if is_first_chunk {
            first_read_timeout
        } else {
            Duration::from_secs(3)
        };
        is_first_chunk = false;
        let n = tokio::time::timeout(wait, stream.read(&mut chunk))
            .await
            .ok()?
            .ok()?;
        if n == 0 {
            return None;
        }
        data.extend_from_slice(&chunk[..n]);
        if let Some(pos) = find_header_end(&data) {
            header_end = pos;
            break;
        }
        if data.len() >= MAX_REQ_BYTES {
            return None;
        }
    }

    let header_str = String::from_utf8_lossy(&data[..header_end]).to_string();
    let first_line = header_str.lines().next().unwrap_or("").to_string();
    let client_close = extract_header(&header_str, "connection")
        .map(|v| v.to_lowercase().contains("close"))
        .unwrap_or(false);
    let content_length = extract_header(&header_str, "content-length")
        .and_then(|v| v.parse::<usize>().ok())
        .unwrap_or(0)
        .min(MAX_REQ_BYTES);

    let body_start = header_end + 4;
    while data.len().saturating_sub(body_start) < content_length {
        let n = tokio::time::timeout(Duration::from_secs(3), stream.read(&mut chunk))
            .await
            .ok()?
            .ok()?;
        if n == 0 {
            break;
        }
        data.extend_from_slice(&chunk[..n]);
        if data.len() >= MAX_REQ_BYTES {
            break;
        }
    }

    let body_slice = if content_length > 0 && data.len() >= body_start + content_length {
        &data[body_start..body_start + content_length]
    } else if data.len() > body_start {
        &data[body_start..]
    } else {
        &[]
    };

    Some((
        first_line,
        String::from_utf8_lossy(body_slice).trim().to_string(),
        client_close,
    ))
}

fn find_header_end(buf: &[u8]) -> Option<usize> {
    buf.windows(4).position(|w| w == b"\r\n\r\n")
}

fn extract_header(resp: &str, name: &str) -> Option<String> {
    let target = name.to_lowercase();
    for line in resp.lines() {
        if let Some((k, v)) = line.split_once(':') {
            if k.trim().to_lowercase() == target {
                return Some(v.trim().to_string());
            }
        }
    }
    None
}

fn xml_escape(s: &str) -> String {
    s.replace('&', "&amp;")
        .replace('<', "&lt;")
        .replace('>', "&gt;")
        .replace('"', "&quot;")
}

#[cfg(test)]
mod tests {
    use super::*;
    use tokio::net::TcpListener;

    #[tokio::test]
    async fn tv_receiver_accepts_play_command_and_serves_status() {
        let receiver = TvCastReceiver::new();
        let port = receiver
            .start("Test Living Room TV".into(), "1234".into(), 0)
            .await
            .expect("start receiver");

        // Reject wrong PIN
        let bad_cmd = CastCommand {
            cmd: "play".into(),
            bvid: "BV1xx411c7mD".into(),
            cid: 1001,
            title: "Demo".into(),
            pos_ms: 15000,
            qn: 80,
            danmaku: true,
            speed: 1.0,
            volume: 80,
            pin: "9999".into(),
        };
        let bad_resp = send_bilicast_command("127.0.0.1", port, &bad_cmd).await;
        assert!(bad_resp.is_err());
        assert!(bad_resp.unwrap_err().to_string().contains("invalid_pin"));
        assert!(receiver.poll_command().await.is_none());

        // Accept valid PIN
        let mut ok_cmd = bad_cmd;
        ok_cmd.pin = "1234".into();
        let ok_resp = send_bilicast_command("127.0.0.1", port, &ok_cmd)
            .await
            .expect("send valid pin");
        assert!(ok_resp.contains("\"ok\":true"));

        let polled = receiver.poll_command().await.expect("command queued");
        assert_eq!(polled.bvid, "BV1xx411c7mD");
        assert_eq!(polled.pos_ms, 15000);

        receiver
            .update_status(TvPlaybackStatus {
                playing: true,
                bvid: "BV1xx411c7mD".into(),
                title: "Demo".into(),
                pos_ms: 20000,
                duration_ms: 120000,
                danmaku_enabled: true,
                qn: 80,
                speed: 1.5,
                volume: 42,
                live: false,
            })
            .await;

        let st = fetch_bilicast_status("127.0.0.1", port)
            .await
            .expect("fetch status");
        assert!(st.playing);
        assert_eq!(st.pos_ms, 20000);
        assert_eq!(st.speed, 1.5);
        assert_eq!(st.volume, 42);
        assert!(!st.live);

        receiver.stop().await;
    }

    #[tokio::test]
    async fn tv_receiver_handles_split_tcp_packets_and_clean_restart() {
        let receiver = TvCastReceiver::new();
        let port = receiver
            .start("Split Test TV".into(), "".into(), 19189)
            .await
            .expect("start receiver");

        // Send HTTP headers in packet 1 and JSON body in packet 2
        let mut stream = TcpStream::connect(("127.0.0.1", port))
            .await
            .expect("connect");
        let body = r#"{"cmd":"pause"}"#;
        let headers = format!(
            "POST /cast/command HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: {}\r\n\r\n",
            body.len()
        );
        stream.write_all(headers.as_bytes()).await.expect("write hdrs");
        stream.flush().await.expect("flush hdrs");
        tokio::time::sleep(Duration::from_millis(25)).await;
        stream.write_all(body.as_bytes()).await.expect("write body");
        stream.flush().await.expect("flush body");

        let mut resp_buf = Vec::new();
        stream.read_to_end(&mut resp_buf).await.expect("read resp");
        let resp_str = String::from_utf8_lossy(&resp_buf);
        assert!(resp_str.contains("200 OK"), "unexpected resp: {}", resp_str);

        let cmd = receiver.poll_command().await.expect("pause cmd queued");
        assert_eq!(cmd.cmd, "pause");

        // Stop and verify we can immediately re-bind the exact same port
        receiver.stop().await;
        tokio::time::sleep(Duration::from_millis(40)).await;
        let restarted_port = receiver
            .start("Split Test TV".into(), "".into(), port)
            .await
            .expect("restart on same port");
        assert_eq!(restarted_port, port);
        receiver.stop().await;
    }

    #[test]
    fn resolve_dlna_control_url_handles_relative_and_absolute_paths() {
        let xml = r#"
            <root><device><serviceList>
                <service>
                    <serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
                    <controlURL>/upnp/control/RenderingControl1</controlURL>
                </service>
                <service>
                    <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                    <controlURL>/upnp/control/AVTransport1</controlURL>
                </service>
            </serviceList></device></root>
        "#;
        let resolved = resolve_dlna_control_url("http://192.168.1.9:49152/desc.xml", xml);
        assert_eq!(
            resolved.as_deref(),
            Some("http://192.168.1.9:49152/upnp/control/AVTransport1")
        );

        let xml_rel = xml.replace("/upnp/control/AVTransport1", "AVTransport/ctrl");
        let resolved_rel =
            resolve_dlna_control_url("http://192.168.1.9:49152/upnp/desc.xml", &xml_rel);
        assert_eq!(
            resolved_rel.as_deref(),
            Some("http://192.168.1.9:49152/upnp/AVTransport/ctrl")
        );
    }

    #[tokio::test]
    async fn send_dlna_play_resolves_device_xml_and_sends_soap() {
        let listener = TcpListener::bind(("127.0.0.1", 0)).await.expect("bind");
        let port = listener.local_addr().unwrap().port();
        let soap_actions = Arc::new(Mutex::new(Vec::<String>::new()));
        let soap_actions_srv = soap_actions.clone();

        tokio::spawn(async move {
            for _ in 0..3 {
                let Ok((mut stream, _)) = listener.accept().await else {
                    break;
                };
                let Some((first_line, _body)) = read_http_request(&mut stream).await else {
                    continue;
                };
                soap_actions_srv.lock().await.push(first_line.clone());
                let resp_body = if first_line.starts_with("GET /desc.xml") {
                    "<root><device><serviceList><service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><controlURL>/upnp/avt</controlURL></service></serviceList></device></root>"
                } else {
                    "<ok/>"
                };
                let resp = format!(
                    "HTTP/1.1 200 OK\r\nContent-Type: text/xml\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    resp_body.len(),
                    resp_body
                );
                let _ = stream.write_all(resp.as_bytes()).await;
            }
        });

        let loc = format!("http://127.0.0.1:{}/desc.xml", port);
        send_dlna_play(&loc, "https://example.com/video.mp4", "Demo & Test")
            .await
            .expect("dlna play");

        let seen = soap_actions.lock().await;
        assert_eq!(seen.len(), 3);
        assert!(seen[0].starts_with("GET /desc.xml"));
        assert!(seen[1].starts_with("POST /upnp/avt"));
        assert!(seen[2].starts_with("POST /upnp/avt"));
    }

    #[tokio::test]
    async fn tv_receiver_returns_valid_json_on_malformed_post_and_handles_concurrent_start() {
        let receiver = Arc::new(TvCastReceiver::new());
        let r1 = receiver.clone();
        let r2 = receiver.clone();
        let (p1, p2) = tokio::join!(
            r1.start("Conc TV".into(), "".into(), 19289),
            r2.start("Conc TV".into(), "".into(), 19289)
        );
        let port = p1.expect("start 1");
        assert_eq!(port, p2.expect("start 2"));

        let mut stream = TcpStream::connect(("127.0.0.1", port)).await.expect("connect");
        let bad_body = "{\"cmd\": \"unterminated";
        let req = format!(
            "POST /cast/command HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: {}\r\n\r\n{}",
            bad_body.len(),
            bad_body
        );
        stream.write_all(req.as_bytes()).await.expect("write");
        let mut resp_buf = Vec::new();
        stream.read_to_end(&mut resp_buf).await.expect("read");
        let resp_str = String::from_utf8_lossy(&resp_buf);
        let json_body = resp_str.split("\r\n\r\n").nth(1).unwrap_or("");
        let parsed: serde_json::Value = serde_json::from_str(json_body).expect("error response must be valid JSON");
        assert_eq!(parsed["ok"], serde_json::json!(false));
        assert!(parsed["error"].is_string());

        receiver.stop().await;
    }

    #[test]
    fn tv_playback_status_deserializes_with_missing_bvid() {
        let st: TvPlaybackStatus =
            serde_json::from_str(r#"{"playing":true,"title":"Live Room","pos_ms":0,"duration_ms":0,"danmaku_enabled":false,"qn":10000}"#)
                .expect("should allow missing bvid in live mode");
        assert!(st.playing);
        assert!(st.bvid.is_empty());
        assert_eq!(st.title, "Live Room");
        assert_eq!(st.qn, 10000);
        // Older TV builds omit speed/volume/live: defaults must be safe.
        assert_eq!(st.speed, 1.0);
        assert_eq!(st.volume, -1);
        assert!(!st.live);
    }

    #[test]
    fn tv_playback_status_round_trips_speed_volume_live() {
        let st: TvPlaybackStatus = serde_json::from_str(
            r#"{"playing":true,"title":"V","pos_ms":1,"duration_ms":2,"danmaku_enabled":true,"qn":112,"speed":1.25,"volume":66,"live":true}"#,
        )
        .expect("status with remote fields");
        assert_eq!(st.speed, 1.25);
        assert_eq!(st.volume, 66);
        assert!(st.live);
        let cmd: CastCommand =
            serde_json::from_str(r#"{"cmd":"speed","speed":2.0}"#).expect("speed cmd");
        assert_eq!(cmd.cmd, "speed");
        assert_eq!(cmd.speed, 2.0);
    }

    #[test]
    fn cast_command_sanitized_clamps_remote_values() {
        let cmd: CastCommand =
            serde_json::from_str(r#"{"cmd":"volume","volume":999,"speed":99.0,"qn":-5}"#)
                .expect("cmd");
        let cmd = cmd.sanitized();
        assert_eq!(cmd.volume, 100);
        assert_eq!(cmd.speed, 3.0);
        assert_eq!(cmd.qn, 0);
        let bad: CastCommand =
            serde_json::from_str(r#"{"cmd":"speed","speed":0.0}"#).expect("cmd");
        assert_eq!(bad.sanitized().speed, 1.0);
    }

    #[test]
    fn parse_announce_port_validates_range_and_defaults() {
        assert_eq!(
            parse_announce_port(&serde_json::json!({})),
            Some(BILICAST_CONTROL_DEFAULT_PORT)
        );
        assert_eq!(
            parse_announce_port(&serde_json::json!({ "port": null })),
            Some(BILICAST_CONTROL_DEFAULT_PORT)
        );
        assert_eq!(parse_announce_port(&serde_json::json!({ "port": 1 })), Some(1));
        assert_eq!(
            parse_announce_port(&serde_json::json!({ "port": 19089 })),
            Some(19089)
        );
        assert_eq!(
            parse_announce_port(&serde_json::json!({ "port": 65535 })),
            Some(65535)
        );
        assert_eq!(parse_announce_port(&serde_json::json!({ "port": 0 })), None);
        assert_eq!(parse_announce_port(&serde_json::json!({ "port": 65536 })), None);
        assert_eq!(parse_announce_port(&serde_json::json!({ "port": 70000 })), None);
        assert_eq!(parse_announce_port(&serde_json::json!({ "port": -1 })), None);
        assert_eq!(
            parse_announce_port(&serde_json::json!({ "port": "19089" })),
            None
        );
    }

    #[tokio::test]
    async fn wait_command_wakes_immediately_on_push_and_times_out_cleanly() {
        let receiver = Arc::new(TvCastReceiver::new());
        let port = receiver
            .start("Wait TV".into(), "".into(), 19389)
            .await
            .expect("start");

        // Timeout returns None cleanly without busy looping
        let start = tokio::time::Instant::now();
        assert!(receiver.wait_command(80).await.is_none());
        assert!(start.elapsed() >= Duration::from_millis(70));

        // Wake immediately when a command arrives
        let r_wait = receiver.clone();
        let waiter = tokio::spawn(async move { r_wait.wait_command(5000).await });
        tokio::time::sleep(Duration::from_millis(25)).await;
        let cmd = CastCommand {
            cmd: "pause".into(),
            bvid: String::new(),
            cid: 0,
            title: String::new(),
            pos_ms: 0,
            qn: 0,
            danmaku: true,
            speed: 1.0,
            volume: -1,
            pin: String::new(),
        };
        send_bilicast_command("127.0.0.1", port, &cmd)
            .await
            .expect("send pause");
        let got = waiter.await.expect("join").expect("should receive cmd");
        assert_eq!(got.cmd, "pause");

        receiver.stop().await;
    }
}
