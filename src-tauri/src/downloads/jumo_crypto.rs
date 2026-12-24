//! Jumo relay transport: request context headers, ECDH key agreement and
//! encrypted response decoding used by the Jumo (Qobuz) download provider.
//!
//! The relay exposes its region bootstrap as a plain GET on the web origin and
//! its JSON endpoints as signed POST requests on the API origin. Every API
//! request carries a session, nonce, sequence and interaction payload; responses
//! marked `X-Jumo-Payload: 1` are encrypted to a per-client P-256 key using
//! ECDH, HKDF-SHA256 and AES-256-GCM.

use crate::downloads::providers::common::{map_reqwest_error, read_body_limited};
use crate::downloads::types::DownloadError;
use aes_gcm::aead::{Aead, Payload};
use aes_gcm::{Aes256Gcm, KeyInit, Nonce};
use base64::Engine;
use base64::engine::general_purpose::URL_SAFE_NO_PAD;
use flate2::read::GzDecoder;
use hkdf::Hkdf;
use p256::ecdh::diffie_hellman;
use p256::elliptic_curve::sec1::ToEncodedPoint;
use p256::{PublicKey, SecretKey};
use reqwest::Url;
use serde_json::{Value, json};
use sha2::Sha256;
use std::io::Read;
use std::sync::Mutex;
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::Instant;

pub(crate) const PAGE_ORIGIN: &str = "https://jumo-dl.pages.dev";
pub(crate) const API_ORIGIN: &str = "https://jumo-catalog-api.proxy121a.workers.dev";
pub(crate) const REGIONS_PATH: &str = "/tyqmrgaxfnhbvz";
pub(crate) const SEARCH_PATH: &str = "/gmkmsmanpdaqhgdxvm";
pub(crate) const FETCH_PATH: &str = "/yfakkozfpldtvzufthhq";
pub(crate) const BROWSER_USER_AGENT: &str = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/159.0.0.0 Safari/537.36";
const MAX_API_BYTES: usize = 8 * 1024 * 1024;
const MIN_INTERACTION_PAGE_AGE_MS: u64 = 30_000;
const HKDF_SALT: &[u8] = b"jumo-response-v1";
const HKDF_INFO: &[u8] = b"fetch-json";

#[derive(Debug, Clone)]
pub(crate) struct JumoApiResponse {
    pub status: reqwest::StatusCode,
    pub body: String,
    pub catalog: Option<String>,
}

pub(crate) struct JumoClient {
    client: reqwest::Client,
    session: String,
    sequence: AtomicU64,
    booted_at: Instant,
    key_pair: Mutex<Option<SecretKey>>,
}

impl JumoClient {
    pub fn new(client: reqwest::Client) -> Self {
        Self {
            client,
            session: random_hex(16),
            sequence: AtomicU64::new(0),
            booted_at: Instant::now(),
            key_pair: Mutex::new(None),
        }
    }

    /// Fetches the region bootstrap document and its catalog token from the
    /// web origin.
    pub async fn fetch_region(&self, max_retries: usize) -> Result<JumoApiResponse, DownloadError> {
        let url = format!("{PAGE_ORIGIN}{REGIONS_PATH}");
        let attempts = max_retries.max(1);

        for attempt in 0..attempts {
            let nonce = random_hex(12);
            let seq = self.sequence.fetch_add(1, Ordering::Relaxed) + 1;
            let interaction = self.interaction_header(&nonce, REGIONS_PATH);

            let request = self
                .client
                .get(&url)
                .header(reqwest::header::USER_AGENT, BROWSER_USER_AGENT)
                .header(reqwest::header::ACCEPT, "*/*")
                .header(reqwest::header::ORIGIN, PAGE_ORIGIN)
                .header(reqwest::header::REFERER, format!("{PAGE_ORIGIN}/"))
                .header("X-Jumo-Client", "browser")
                .header("X-Jumo-Session", &self.session)
                .header("X-Jumo-Request-Nonce", &nonce)
                .header("X-Jumo-Sequence", seq.to_string())
                .header("X-Jumo-Interaction", interaction);

            let response = match request.send().await {
                Ok(response) => response,
                Err(err) => {
                    if attempt + 1 < attempts {
                        tokio::time::sleep(std::time::Duration::from_millis(300)).await;
                        continue;
                    }
                    return Err(map_reqwest_error(err));
                }
            };
            let status = response.status();
            let retryable = status.as_u16() == 429 || status.as_u16() == 503;
            if retryable && attempt + 1 < attempts {
                sleep_before_retry(response.headers(), attempt).await;
                continue;
            }
            let headers = response.headers().clone();
            let body = read_body_limited(response, MAX_API_BYTES, "Jumo").await?;

            let catalog = header_text(&headers, "x-jumo-catalog");
            let body_str = String::from_utf8_lossy(&body).into_owned();
            return Ok(JumoApiResponse {
                status,
                body: body_str,
                catalog,
            });
        }

        Err(DownloadError::Network("Jumo region request failed".into()))
    }

    /// Calls a Jumo API endpoint through the signed POST relay wrapper.
    ///
    /// `extra_headers` are inserted into the inner GET headers (for example
    /// the catalog token or gzip marker required by search).
    pub async fn api_get(
        &self,
        url: &str,
        extra_headers: &[(&str, &str)],
        max_retries: usize,
    ) -> Result<JumoApiResponse, DownloadError> {
        let parsed = Url::parse(url)
            .map_err(|e| DownloadError::InvalidInput(format!("Invalid Jumo URL: {e}")))?;
        let api_host = Url::parse(API_ORIGIN)
            .ok()
            .and_then(|api| api.host_str().map(str::to_string));
        if parsed.scheme() != "https"
            || !parsed.username().is_empty()
            || parsed.password().is_some_and(|password| !password.is_empty())
            || !matches!(parsed.port(), None | Some(443))
            || parsed.host_str() != api_host.as_deref()
        {
            return Err(DownloadError::Network(
                "Jumo API URL is not on the relay origin".into(),
            ));
        }
        let href = parsed.as_str().to_string();
        let pathname = parsed.path().to_string();
        let attempts = max_retries.max(1);

        for attempt in 0..attempts {
            let nonce = random_hex(12);
            let seq = self.sequence.fetch_add(1, Ordering::Relaxed) + 1;
            let interaction = self.interaction_header(&nonce, &pathname);

            let mut inner = serde_json::Map::new();
            inner.insert("x-jumo-client".into(), json!("browser"));
            inner.insert("x-jumo-interaction".into(), json!(interaction));
            inner.insert("x-jumo-public-key".into(), json!(self.public_key()?));
            inner.insert("x-jumo-request-nonce".into(), json!(nonce));
            inner.insert("x-jumo-sequence".into(), json!(seq.to_string()));
            inner.insert("x-jumo-session".into(), json!(&self.session));
            for (name, value) in extra_headers {
                inner.insert((*name).to_ascii_lowercase(), json!(value));
            }
            let payload = json!({
                "v": 1,
                "method": "GET",
                "headers": Value::Object(inner),
                "body": Value::Null,
            });
            let request_body = serde_json::to_string(&payload)
                .map_err(|e| DownloadError::Network(format!("Failed to encode Jumo request: {e}")))?;

            let request = self
                .client
                .post(&href)
                .header(reqwest::header::USER_AGENT, BROWSER_USER_AGENT)
                .header(reqwest::header::CONTENT_TYPE, "text/plain;charset=UTF-8")
                .header(reqwest::header::ACCEPT, "*/*")
                .header(reqwest::header::ORIGIN, PAGE_ORIGIN)
                .header(reqwest::header::REFERER, format!("{PAGE_ORIGIN}/"))
                .header("sec-ch-ua-platform", "\"macOS\"")
                .header(
                    "sec-ch-ua",
                    "\"Google Chrome\";v=\"159\", \"Not/A)Brand\";v=\"8\", \"Chromium\";v=\"159\"",
                )
                .header("sec-ch-ua-mobile", "?0")
                .header("sec-fetch-site", "cross-site")
                .header("sec-fetch-mode", "cors")
                .header("sec-fetch-dest", "empty")
                .header(reqwest::header::ACCEPT_LANGUAGE, "en-US,en;q=0.9")
                .body(request_body);

            let response = request.send().await.map_err(map_reqwest_error)?;
            let status = response.status();
            let headers = response.headers().clone();
            let mut body = read_body_limited(response, MAX_API_BYTES, "Jumo").await?;

            let retryable = status.as_u16() == 429 || status.as_u16() == 503;
            if (retryable || header_text(&headers, "x-jumo-payload").as_deref() == Some("1"))
                && !body.is_empty()
            {
                match self.decode_payload(&headers, &body, &href, &nonce) {
                    Ok(decoded) => body = decoded,
                    Err(_) if retryable => body = Vec::new(),
                    Err(err) => return Err(err),
                }
            }

            if retryable && attempt + 1 < attempts {
                sleep_before_retry(&headers, attempt).await;
                continue;
            }

            let catalog = header_text(&headers, "x-jumo-catalog");
            let body_str = if body.is_empty() {
                String::new()
            } else {
                String::from_utf8_lossy(&body).into_owned()
            };
            return Ok(JumoApiResponse {
                status,
                body: body_str,
                catalog,
            });
        }

        Err(DownloadError::Network("Jumo request failed".into()))
    }

    fn interaction_header(&self, nonce: &str, pathname: &str) -> String {
        let page_age = (self.booted_at.elapsed().as_millis() as u64)
            .max(MIN_INTERACTION_PAGE_AGE_MS);
        let payload = json!({
            "v": 1,
            "nonce": nonce,
            "method": "GET",
            "path": pathname,
            "pageAgeMs": page_age,
            "lastInputAgeMs": Value::Null,
            "pointer": 0,
            "key": 0,
            "scroll": 0,
            "touch": 0,
            "focused": true,
            "visibility": "visible",
            "botSignals": [],
        });
        let encoded = serde_json::to_vec(&payload).unwrap_or_default();
        URL_SAFE_NO_PAD.encode(encoded)
    }

    fn public_key(&self) -> Result<String, DownloadError> {
        let mut guard = self
            .key_pair
            .lock()
            .map_err(|_| DownloadError::Network("Jumo key state lock poisoned".into()))?;
        if guard.is_none() {
            *guard = Some(generate_key_pair()?);
        }
        let secret = guard.as_ref().expect("key pair just initialized");
        let encoded = secret.public_key().to_encoded_point(false);
        Ok(URL_SAFE_NO_PAD.encode(encoded.as_bytes()))
    }

    fn decode_payload(
        &self,
        headers: &reqwest::header::HeaderMap,
        body: &[u8],
        href: &str,
        nonce: &str,
    ) -> Result<Vec<u8>, DownloadError> {
        let server_key = headers
            .get("x-jumo-public-key")
            .and_then(|v| v.to_str().ok())
            .ok_or_else(|| {
                DownloadError::Network(
                    "Jumo response was encrypted but X-Jumo-Public-Key is missing".into(),
                )
            })?;
        let server_key = decode_base64_url(server_key).map_err(|_| {
            DownloadError::Network("Jumo response had an invalid server public key".into())
        })?;
        if server_key.len() != 65 || server_key[0] != 0x04 {
            return Err(DownloadError::Network(
                "Jumo server public key has an unexpected shape".into(),
            ));
        }

        let mut guard = self
            .key_pair
            .lock()
            .map_err(|_| DownloadError::Network("Jumo key state lock poisoned".into()))?;
        if guard.is_none() {
            *guard = Some(generate_key_pair()?);
        }
        let secret = guard.as_ref().expect("key pair just initialized");
        let server_public = PublicKey::from_sec1_bytes(&server_key).map_err(|_| {
            DownloadError::Network("Jumo server public key is not a valid P-256 point".into())
        })?;
        let shared = diffie_hellman(secret.to_nonzero_scalar(), server_public.as_affine());
        let mut key = [0u8; 32];
        Hkdf::<Sha256>::new(Some(HKDF_SALT), shared.raw_secret_bytes().as_slice())
            .expand(HKDF_INFO, &mut key)
            .map_err(|_| DownloadError::Network("Jumo key derivation failed".into()))?;

        if body.len() < 28 {
            return Err(DownloadError::Network(
                "Jumo encrypted payload is too short".into(),
            ));
        }
        let aad = format!("{href}\n{nonce}");
        let cipher = Aes256Gcm::new_from_slice(&key)
            .map_err(|_| DownloadError::Network("Jumo response key is invalid".into()))?;
        let plain = cipher
            .decrypt(
                Nonce::from_slice(&body[..12]),
                Payload {
                    msg: &body[12..],
                    aad: aad.as_bytes(),
                },
            )
            .map_err(|_| DownloadError::Network("Jumo response decryption failed".into()))?;

        if header_text(headers, "x-jumo-encoding").as_deref() == Some("gzip") {
            gunzip_bounded(&plain)
        } else {
            Ok(plain)
        }
    }
}

async fn sleep_before_retry(headers: &reqwest::header::HeaderMap, attempt: usize) {
    let wait_seconds = headers
        .get(reqwest::header::RETRY_AFTER)
        .and_then(|v| v.to_str().ok())
        .and_then(|value| value.trim().parse::<u64>().ok())
        .map(|seconds| seconds.min(2))
        .unwrap_or_else(|| (1u64 << attempt).min(2))
        .clamp(1, 2);
    tokio::time::sleep(std::time::Duration::from_secs(wait_seconds)).await;
}

fn header_text(headers: &reqwest::header::HeaderMap, name: &str) -> Option<String> {
    headers
        .get(name)
        .and_then(|value| value.to_str().ok())
        .map(str::trim)
        .filter(|value| !value.is_empty())
        .map(str::to_string)
}

fn generate_key_pair() -> Result<SecretKey, DownloadError> {
    for _ in 0..8 {
        let mut bytes = [0u8; 32];
        getrandom::fill(&mut bytes)
            .map_err(|e| DownloadError::Network(format!("Jumo key generation failed: {e}")))?;
        if let Ok(secret) = SecretKey::from_slice(&bytes) {
            return Ok(secret);
        }
    }
    Err(DownloadError::Network(
        "Jumo key generation failed".into(),
    ))
}

fn random_hex(bytes: usize) -> String {
    let mut buf = vec![0u8; bytes];
    getrandom::fill(&mut buf).expect("the system random source is available");
    let mut out = String::with_capacity(bytes * 2);
    for byte in buf {
        use std::fmt::Write;
        let _ = write!(out, "{byte:02x}");
    }
    out
}

fn decode_base64_url(value: &str) -> Result<Vec<u8>, DownloadError> {
    let cleaned = value
        .trim()
        .trim_end_matches('=')
        .replace('+', "-")
        .replace('/', "_");
    URL_SAFE_NO_PAD
        .decode(cleaned)
        .map_err(|_| DownloadError::Network("Jumo value is not valid base64url".into()))
}

fn gunzip_bounded(data: &[u8]) -> Result<Vec<u8>, DownloadError> {
    let decoder = GzDecoder::new(data);
    let mut out = Vec::new();
    decoder
        .take(MAX_API_BYTES as u64 + 1)
        .read_to_end(&mut out)
        .map_err(|e| DownloadError::Network(format!("Jumo response gunzip failed: {e}")))?;
    if out.len() > MAX_API_BYTES {
        return Err(DownloadError::Network(
            "Jumo response expands beyond the size limit".into(),
        ));
    }
    Ok(out)
}

