//! Reports plays to YouTube so they can show up in the listener's history.
//! Best effort: this mimics the web player's pings and YouTube may ignore them, so the
//! app keeps its own listening history and never depends on these landing.

use crate::session::SessionState;
use crate::ytmusic::{attach_youtube_auth, web_remix_context, with_ytm_headers, HTTP_CLIENT};
use sha1::{Digest, Sha1};
use std::time::{SystemTime, UNIX_EPOCH};
use tauri::State;

fn generate_cpn() -> String {
    let timestamp = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_nanos();
    let mut hasher = Sha1::new();
    hasher.update(format!("cpn_{}", timestamp).as_bytes());
    let hash = format!("{:x}", hasher.finalize());
    hash[..16].to_string()
}

#[tauri::command]
pub(crate) async fn record_playback(
    state: State<'_, SessionState>,
    video_id: String,
    duration: f64,
    elapsed: f64,
) -> Result<bool, String> {
    let maybe_cookies = state.cookies.lock().unwrap().clone();
    if maybe_cookies.is_none() {
        println!("[DOT Music] record_playback skipped: user not logged in");
        return Ok(false);
    }

    println!(
        "[DOT Music] Recording playback to YouTube for videoId: {}, elapsed: {:.1}s / {:.1}s",
        video_id, elapsed, duration
    );

    tauri::async_runtime::spawn(async move {
        let client = &*HTTP_CLIENT;
        let player_body = serde_json::json!({
            "context": web_remix_context(),
            "videoId": video_id
        });

        let mut req = with_ytm_headers(client.post("https://music.youtube.com/youtubei/v1/player"));

        req = attach_youtube_auth(req, &maybe_cookies);

        let res = match req.json(&player_body).send().await {
            Ok(r) => r,
            Err(e) => {
                eprintln!("[DOT Music] /player request failed: {}", e);
                return;
            }
        };

        let json: serde_json::Value = match res.json().await {
            Ok(j) => j,
            Err(e) => {
                eprintln!("[DOT Music] Failed to parse /player response JSON: {}", e);
                return;
            }
        };

        let playback_url = json
            .pointer("/playbackTracking/videostatsPlaybackUrl/baseUrl")
            .and_then(|v| v.as_str())
            .map(|s| s.to_string());
        let watchtime_url = json
            .pointer("/playbackTracking/videostatsWatchtimeUrl/baseUrl")
            .and_then(|v| v.as_str())
            .map(|s| s.to_string());
        let atr_url = json
            .pointer("/playbackTracking/atrUrl/baseUrl")
            .and_then(|v| v.as_str())
            .map(|s| s.to_string());

        let cpn = generate_cpn();

        // 1. Initial playback ping
        if let Some(base_url) = playback_url {
            let sep = if base_url.contains('?') { '&' } else { '?' };
            let ping_url = format!("{}{}cpn={}", base_url, sep, cpn);
            let mut ping_req = with_ytm_headers(client.get(&ping_url));
            ping_req = attach_youtube_auth(ping_req, &maybe_cookies);
            if let Ok(resp) = ping_req.send().await {
                println!("[DOT Music] videostatsPlaybackUrl ping status: {}", resp.status());
            }
        }

        // 2. Watchtime ping
        if let Some(base_url) = watchtime_url {
            let sep = if base_url.contains('?') { '&' } else { '?' };
            let cmt = elapsed.max(1.0);
            let len = if duration > 0.0 { duration } else { cmt };
            let ping_url = format!(
                "{}{}cpn={}&cmt={:.1}&len={:.1}&st=0.0&et={:.1}&state=playing",
                base_url, sep, cpn, cmt, len, cmt
            );
            let mut ping_req = with_ytm_headers(client.get(&ping_url));
            ping_req = attach_youtube_auth(ping_req, &maybe_cookies);
            if let Ok(resp) = ping_req.send().await {
                println!("[DOT Music] videostatsWatchtimeUrl ping status: {}", resp.status());
            }
        }

        // 3. ATR ping
        if let Some(base_url) = atr_url {
            let sep = if base_url.contains('?') { '&' } else { '?' };
            let ping_url = format!("{}{}cpn={}", base_url, sep, cpn);
            let mut ping_req = with_ytm_headers(client.get(&ping_url));
            ping_req = attach_youtube_auth(ping_req, &maybe_cookies);
            let _ = ping_req.send().await;
        }
    });

    Ok(true)
}

/// TEMPORARY (uploads investigation): what YouTube Music says about playing one song, as plain
/// text to paste into a bug report. It never includes the stream addresses themselves, only
/// whether they are there and in which form.
#[tauri::command]
pub(crate) async fn probe_playback(state: State<'_, SessionState>, video_id: String) -> Result<String, String> {
    let maybe_cookies = state.cookies.lock().unwrap().clone();
    let body = serde_json::json!({ "context": web_remix_context(), "videoId": video_id });
    let request = with_ytm_headers(HTTP_CLIENT.post("https://music.youtube.com/youtubei/v1/player"));
    let json: serde_json::Value = attach_youtube_auth(request, &maybe_cookies)
        .json(&body)
        .send()
        .await
        .map_err(|e| format!("Player request failed: {e}"))?
        .json()
        .await
        .map_err(|e| format!("Player answer unreadable: {e}"))?;
    Ok(describe_player_answer(&json, maybe_cookies.is_some()))
}

fn describe_player_answer(json: &serde_json::Value, signed_in: bool) -> String {
    let text = |pointer: &str| json.pointer(pointer).and_then(|v| v.as_str()).unwrap_or("(none)").to_string();
    let mut lines = vec![
        format!("signed in: {signed_in}"),
        format!("status: {}", text("/playabilityStatus/status")),
        format!("reason: {}", text("/playabilityStatus/reason")),
        format!("playable in embed: {}", json.pointer("/playabilityStatus/playableInEmbed").map(|v| v.to_string()).unwrap_or_else(|| "(none)".into())),
        format!("music video type: {}", text("/videoDetails/musicVideoType")),
        format!("length seconds: {}", text("/videoDetails/lengthSeconds")),
        format!("is private: {}", json.pointer("/videoDetails/isPrivate").map(|v| v.to_string()).unwrap_or_else(|| "(none)".into())),
        format!("expires in seconds: {}", text("/streamingData/expiresInSeconds")),
    ];
    for list in ["formats", "adaptiveFormats"] {
        let items = json.pointer(&format!("/streamingData/{list}")).and_then(|v| v.as_array()).cloned().unwrap_or_default();
        lines.push(format!("{list}: {}", items.len()));
        for item in items.iter().take(12) {
            let mime = item.get("mimeType").and_then(|v| v.as_str()).unwrap_or("?");
            let bitrate = item.get("bitrate").and_then(|v| v.as_u64()).unwrap_or(0);
            let form = if item.get("url").is_some() {
                "plain url"
            } else if item.get("signatureCipher").is_some() || item.get("cipher").is_some() {
                "ciphered"
            } else {
                "no address"
            };
            lines.push(format!("  - {mime} | {bitrate} bps | {form}"));
        }
    }
    lines.join("\n")
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn player_answer_is_summarised_without_its_addresses() {
        let answer = json!({
            "playabilityStatus": { "status": "OK", "playableInEmbed": false },
            "videoDetails": { "musicVideoType": "MUSIC_VIDEO_TYPE_PRIVATELY_OWNED_TRACK", "lengthSeconds": "215", "isPrivate": true },
            "streamingData": { "expiresInSeconds": "21540", "adaptiveFormats": [
                { "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"", "bitrate": 130000, "url": "https://secret.example/stream" },
                { "mimeType": "audio/webm; codecs=\"opus\"", "bitrate": 160000, "signatureCipher": "s=abc" },
            ] },
        });
        let text = describe_player_answer(&answer, true);
        assert!(text.contains("status: OK"));
        assert!(text.contains("playable in embed: false"));
        assert!(text.contains("MUSIC_VIDEO_TYPE_PRIVATELY_OWNED_TRACK"));
        assert!(text.contains("adaptiveFormats: 2"));
        assert!(text.contains("| plain url"));
        assert!(text.contains("| ciphered"));
        assert!(!text.contains("secret.example"));
        assert!(describe_player_answer(&json!({}), false).contains("status: (none)"));
    }
}
