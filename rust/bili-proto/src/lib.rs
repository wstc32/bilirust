use base64::Engine;
use flate2::read::GzDecoder;
use flate2::write::GzEncoder;
use flate2::Compression;
use prost::Message;
use serde::{Deserialize, Serialize};
use std::io::{Read, Write};
use thiserror::Error;

#[derive(Debug, Error)]
pub enum ProtoError {
    #[error("protobuf decode failed: {0}")]
    Decode(#[from] prost::DecodeError),
    #[error("gzip io failed: {0}")]
    Io(#[from] std::io::Error),
    #[error("invalid grpc frame: {0}")]
    InvalidFrame(String),
}

/// Official gRPC endpoint paths aligned with Bilibili v9.x / PiliPlus
pub mod grpc_paths {
    pub const GRPC_HOST: &str = "https://grpc.biliapi.net";
    pub const DM_SEG_MOBILE: &str = "/bilibili.community.service.dm.v1.DM/DmSegMobile";
    pub const DM_VIEW: &str = "/bilibili.community.service.dm.v1.DM/DmView";
    pub const VIEW_UNITE: &str = "/bilibili.app.viewunite.v1.View/View";
    pub const REPLY_MAIN_LIST: &str = "/bilibili.main.community.reply.v1.Reply/MainList";
}

/// Public gRPC metadata header (x-bili-metadata-bin)
#[derive(Clone, PartialEq, Message)]
pub struct BiliMetadata {
    #[prost(string, tag = "1")]
    pub access_key: String,
    #[prost(string, tag = "2")]
    pub mobi_app: String,
    #[prost(string, tag = "3")]
    pub device: String,
    #[prost(int32, tag = "4")]
    pub build: i32,
    #[prost(string, tag = "5")]
    pub channel: String,
    #[prost(string, tag = "6")]
    pub buvid: String,
    #[prost(string, tag = "7")]
    pub platform: String,
}

/// Public gRPC device header (x-bili-device-bin)
#[derive(Clone, PartialEq, Message)]
pub struct BiliDevice {
    #[prost(int32, tag = "1")]
    pub app_id: i32,
    #[prost(int32, tag = "2")]
    pub build: i32,
    #[prost(string, tag = "3")]
    pub buvid: String,
    #[prost(string, tag = "4")]
    pub mobi_app: String,
    #[prost(string, tag = "5")]
    pub platform: String,
    #[prost(string, tag = "6")]
    pub device: String,
    #[prost(string, tag = "7")]
    pub channel: String,
    #[prost(string, tag = "8")]
    pub brand: String,
    #[prost(string, tag = "9")]
    pub model: String,
    #[prost(string, tag = "10")]
    pub osver: String,
}

/// Public gRPC network header (x-bili-network-bin)
#[derive(Clone, PartialEq, Message)]
pub struct BiliNetwork {
    #[prost(int32, tag = "1")]
    pub r#type: i32,
}

/// bilibili.community.service.dm.v1.DmSegMobileReq
#[derive(Clone, PartialEq, Message)]
pub struct DmSegMobileReq {
    #[prost(int64, tag = "1")]
    pub pid: i64,
    #[prost(int64, tag = "2")]
    pub oid: i64,
    #[prost(int32, tag = "3")]
    pub r#type: i32,
    #[prost(int64, tag = "4")]
    pub segment_index: i64,
    #[prost(int32, tag = "5")]
    pub teenagers_mode: i32,
}

/// bilibili.community.service.dm.v1.DanmakuElem
#[derive(Clone, PartialEq, Message, Serialize, Deserialize)]
pub struct DanmakuElem {
    #[prost(int64, tag = "1")]
    pub id: i64,
    #[prost(int32, tag = "2")]
    pub progress: i32,
    #[prost(int32, tag = "3")]
    pub mode: i32,
    #[prost(int32, tag = "4")]
    pub fontsize: i32,
    #[prost(uint32, tag = "5")]
    pub color: u32,
    #[prost(string, tag = "6")]
    pub mid_hash: String,
    #[prost(string, tag = "7")]
    pub content: String,
    #[prost(int64, tag = "8")]
    pub ctime: i64,
    #[prost(int32, tag = "9")]
    pub weight: i32,
    #[prost(string, tag = "10")]
    pub action: String,
    #[prost(int32, tag = "11")]
    pub pool: i32,
    #[prost(string, tag = "12")]
    pub id_str: String,
    #[prost(int32, tag = "13")]
    pub attr: i32,
}

/// bilibili.community.service.dm.v1.DmSegMobileReply
#[derive(Clone, PartialEq, Message)]
pub struct DmSegMobileReply {
    #[prost(message, repeated, tag = "1")]
    pub elems: Vec<DanmakuElem>,
    #[prost(int32, tag = "2")]
    pub state: i32,
}

/// Encode a protobuf message into a 5-byte gRPC length-prefixed frame.
pub fn encode_grpc_frame<M: Message>(msg: &M, compress_gzip: bool) -> Result<Vec<u8>, ProtoError> {
    let raw = msg.encode_to_vec();
    let payload = if compress_gzip {
        let mut encoder = GzEncoder::new(Vec::new(), Compression::default());
        encoder.write_all(&raw)?;
        encoder.finish()?
    } else {
        raw
    };

    let mut frame = Vec::with_capacity(5 + payload.len());
    frame.push(if compress_gzip { 1u8 } else { 0u8 });
    frame.extend_from_slice(&(payload.len() as u32).to_be_bytes());
    frame.extend_from_slice(&payload);
    Ok(frame)
}

/// Maximum allowed decompressed size for a single gRPC gzip frame (16 MiB).
const MAX_GRPC_DECOMPRESSED_BYTES: usize = 16 * 1024 * 1024;

/// Decode a 5-byte gRPC frame into a protobuf message.
pub fn decode_grpc_frame<M: Message + Default>(frame: &[u8]) -> Result<M, ProtoError> {
    if frame.len() < 5 {
        return Err(ProtoError::InvalidFrame(format!(
            "frame too short: {} bytes",
            frame.len()
        )));
    }
    let compressed = frame[0];
    let len = u32::from_be_bytes([frame[1], frame[2], frame[3], frame[4]]) as usize;
    let end = 5usize.checked_add(len).ok_or_else(|| {
        ProtoError::InvalidFrame(format!("frame length overflow: {}", len))
    })?;
    if frame.len() < end {
        return Err(ProtoError::InvalidFrame(format!(
            "truncated frame: expected {}, got {}",
            end,
            frame.len()
        )));
    }
    let body = &frame[5..end];
    if compressed == 1 {
        let mut decoder = GzDecoder::new(body).take((MAX_GRPC_DECOMPRESSED_BYTES + 1) as u64);
        let mut out = Vec::new();
        decoder.read_to_end(&mut out)?;
        if out.len() > MAX_GRPC_DECOMPRESSED_BYTES {
            return Err(ProtoError::InvalidFrame(format!(
                "decompressed gzip payload exceeds {} bytes limit",
                MAX_GRPC_DECOMPRESSED_BYTES
            )));
        }
        Ok(M::decode(out.as_slice())?)
    } else {
        Ok(M::decode(body)?)
    }
}

/// Encode a protobuf message into Base64 for `*-bin` gRPC metadata headers.
pub fn encode_metadata_header<M: Message>(msg: &M) -> String {
    base64::engine::general_purpose::STANDARD_NO_PAD.encode(msg.encode_to_vec())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn grpc_frame_roundtrip_uncompressed_and_gzip() {
        let req = DmSegMobileReq {
            pid: 12345,
            oid: 67890,
            r#type: 1,
            segment_index: 1,
            teenagers_mode: 0,
        };

        let raw_frame = encode_grpc_frame(&req, false).expect("encode raw");
        assert_eq!(raw_frame[0], 0);
        let decoded_raw: DmSegMobileReq = decode_grpc_frame(&raw_frame).expect("decode raw");
        assert_eq!(req, decoded_raw);

        let gz_frame = encode_grpc_frame(&req, true).expect("encode gzip");
        assert_eq!(gz_frame[0], 1);
        let decoded_gz: DmSegMobileReq = decode_grpc_frame(&gz_frame).expect("decode gzip");
        assert_eq!(req, decoded_gz);
    }

    #[test]
    fn grpc_frame_rejects_truncated_input() {
        let err = decode_grpc_frame::<DmSegMobileReply>(&[0, 0, 0, 0, 10, 1, 2]);
        assert!(err.is_err());
    }

    #[test]
    fn grpc_frame_rejects_u32_max_length_without_overflow() {
        let err = decode_grpc_frame::<DmSegMobileReply>(&[0, 0xFF, 0xFF, 0xFF, 0xFF, 1, 2, 3]);
        assert!(err.is_err());
    }

    #[test]
    fn grpc_frame_rejects_oversized_gzip_bomb() {
        let mut encoder = GzEncoder::new(Vec::new(), Compression::best());
        let chunk = vec![0u8; 1024 * 1024];
        for _ in 0..17 {
            encoder.write_all(&chunk).expect("write zeros");
        }
        let payload = encoder.finish().expect("finish gzip");
        let mut frame = Vec::with_capacity(5 + payload.len());
        frame.push(1u8);
        frame.extend_from_slice(&(payload.len() as u32).to_be_bytes());
        frame.extend_from_slice(&payload);

        let err = decode_grpc_frame::<DmSegMobileReply>(&frame);
        assert!(err.is_err());
        assert!(err.unwrap_err().to_string().contains("exceeds"));
    }

    #[test]
    fn metadata_header_encodes_without_padding() {
        let meta = BiliMetadata {
            access_key: String::new(),
            mobi_app: "android".into(),
            device: "android".into(),
            build: 8140300,
            channel: "bili".into(),
            buvid: "XYTESTBUVID".into(),
            platform: "android".into(),
        };
        let encoded = encode_metadata_header(&meta);
        assert!(!encoded.is_empty());
        assert!(!encoded.contains('='));
    }
}
