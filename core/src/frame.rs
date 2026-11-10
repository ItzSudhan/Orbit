//! Frame layer (PROTOCOL.md §3).

use tokio::io::{AsyncRead, AsyncReadExt, AsyncWrite, AsyncWriteExt};
use uuid::Uuid;

/// Frame byte 0: plaintext hello.
pub const FRAME_HELLO: u8 = 0x00;
/// Frame byte 0: encrypted payload.
pub const FRAME_ENCRYPTED: u8 = 0x01;
/// Decrypted byte 0: JSON packet.
pub const PLAIN_PACKET: u8 = 0x01;
/// Decrypted byte 0: file chunk.
pub const PLAIN_CHUNK: u8 = 0x02;
/// Decrypted byte 0: live frame `channel(u8) ‖ payload` (PROTOCOL.md §6b).
pub const PLAIN_LIVE_FRAME: u8 = 0x03;
/// Live-frame channel 1: screen (`width u16 BE ‖ height u16 BE ‖ JPEG`).
pub const CHANNEL_SCREEN: u8 = 1;
/// Largest live-frame payload accepted: must fit one relay message after framing overhead.
pub const MAX_LIVE_FRAME_PAYLOAD: usize = MAX_RELAY_MESSAGE - 64;

/// Max frame length over streams.
pub const MAX_STREAM_FRAME: usize = 4 * 1024 * 1024;
/// Max WebSocket message on the relay.
pub const MAX_RELAY_MESSAGE: usize = 1024 * 1024;
/// File chunk payload size.
pub const CHUNK_SIZE: usize = 256 * 1024;

/// Read one length-prefixed frame. Returns `Ok(None)` on clean EOF at a frame boundary.
pub async fn read_frame<R: AsyncRead + Unpin>(r: &mut R) -> std::io::Result<Option<Vec<u8>>> {
    let mut len = [0u8; 4];
    match r.read_exact(&mut len).await {
        Ok(_) => {}
        Err(e) if e.kind() == std::io::ErrorKind::UnexpectedEof => return Ok(None),
        Err(e) => return Err(e),
    }
    let len = u32::from_be_bytes(len) as usize;
    if len == 0 || len > MAX_STREAM_FRAME {
        return Err(std::io::Error::new(
            std::io::ErrorKind::InvalidData,
            format!("invalid frame length {len}"),
        ));
    }
    let mut buf = vec![0u8; len];
    r.read_exact(&mut buf).await?;
    Ok(Some(buf))
}

pub async fn write_frame<W: AsyncWrite + Unpin>(w: &mut W, frame: &[u8]) -> std::io::Result<()> {
    if frame.is_empty() || frame.len() > MAX_STREAM_FRAME {
        return Err(std::io::Error::new(
            std::io::ErrorKind::InvalidInput,
            "frame too large",
        ));
    }
    let mut buf = Vec::with_capacity(4 + frame.len());
    buf.extend_from_slice(&(frame.len() as u32).to_be_bytes());
    buf.extend_from_slice(frame);
    w.write_all(&buf).await?;
    w.flush().await
}

/// Plaintext for a JSON packet: `0x01 ‖ json`.
pub fn packet_plaintext(json: &[u8]) -> Vec<u8> {
    let mut v = Vec::with_capacity(1 + json.len());
    v.push(PLAIN_PACKET);
    v.extend_from_slice(json);
    v
}

/// Plaintext for a file chunk: `0x02 ‖ transferId(16) ‖ offset(u64 BE) ‖ data`.
pub fn chunk_plaintext(transfer_id: &Uuid, offset: u64, data: &[u8]) -> Vec<u8> {
    let mut v = Vec::with_capacity(1 + 16 + 8 + data.len());
    v.push(PLAIN_CHUNK);
    v.extend_from_slice(transfer_id.as_bytes());
    v.extend_from_slice(&offset.to_be_bytes());
    v.extend_from_slice(data);
    v
}

/// Plaintext for a live frame: `0x03 ‖ channel ‖ payload`.
pub fn live_frame_plaintext(channel: u8, payload: &[u8]) -> Vec<u8> {
    let mut v = Vec::with_capacity(2 + payload.len());
    v.push(PLAIN_LIVE_FRAME);
    v.push(channel);
    v.extend_from_slice(payload);
    v
}

/// Parse a live-frame body (after the 0x03 byte) into `(channel, payload)`.
pub fn parse_live_frame(body: &[u8]) -> Option<(u8, &[u8])> {
    let (&channel, payload) = body.split_first()?;
    Some((channel, payload))
}

/// Parse a chunk body (after the 0x02 byte).
pub fn parse_chunk(body: &[u8]) -> Option<(Uuid, u64, &[u8])> {
    if body.len() < 24 || body.len() - 24 > CHUNK_SIZE {
        return None;
    }
    let id = Uuid::from_slice(&body[..16]).ok()?;
    let offset = u64::from_be_bytes(body[16..24].try_into().ok()?);
    Some((id, offset, &body[24..]))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn roundtrip_frames() {
        let (mut a, mut b) = tokio::io::duplex(64 * 1024);
        write_frame(&mut a, b"\x00hello").await.unwrap();
        write_frame(&mut a, &[1u8; 5000]).await.unwrap();
        drop(a);
        assert_eq!(read_frame(&mut b).await.unwrap().unwrap(), b"\x00hello");
        assert_eq!(read_frame(&mut b).await.unwrap().unwrap().len(), 5000);
        assert!(read_frame(&mut b).await.unwrap().is_none());
    }

    #[tokio::test]
    async fn rejects_oversized() {
        let (mut a, mut b) = tokio::io::duplex(64);
        a.write_all(&((MAX_STREAM_FRAME as u32) + 1).to_be_bytes()).await.unwrap();
        assert!(read_frame(&mut b).await.is_err());
    }

    #[test]
    fn live_frame_roundtrip() {
        let p = live_frame_plaintext(CHANNEL_SCREEN, &[0, 2, 0, 1, 0xff, 0xd8]);
        assert_eq!(p, vec![0x03, 1, 0, 2, 0, 1, 0xff, 0xd8]);
        assert_eq!(parse_live_frame(&p[1..]), Some((1, &[0u8, 2, 0, 1, 0xff, 0xd8][..])));
        // empty payload is valid, missing channel is not
        assert_eq!(parse_live_frame(&[7]), Some((7, &[][..])));
        assert_eq!(parse_live_frame(&[]), None);
    }

    #[test]
    fn chunk_roundtrip() {
        let id = Uuid::new_v4();
        let p = chunk_plaintext(&id, 262144, b"abc");
        assert_eq!(p[0], PLAIN_CHUNK);
        let (i, o, d) = parse_chunk(&p[1..]).unwrap();
        assert_eq!((i, o, d), (id, 262144, &b"abc"[..]));
    }
}
