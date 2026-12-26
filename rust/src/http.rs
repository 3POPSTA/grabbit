//! One pooled HTTP client for the whole app. Reusing connections saves a TLS handshake per request.

use crate::links::USER_AGENT;
use std::io::{self, Read};
use std::sync::OnceLock;
use std::time::{Duration, Instant};

/// How long a failed connection may have taken and still be tried a second time.
const QUICK_FAILURE: Duration = Duration::from_secs(3);

pub struct Response {
    /// Address after redirects.
    pub url: String,
    pub status: u16,
    inner: ureq::Response,
}

fn agent() -> &'static ureq::Agent {
    static AGENT: OnceLock<ureq::Agent> = OnceLock::new();
    AGENT.get_or_init(|| {
        ureq::AgentBuilder::new()
            .timeout_connect(Duration::from_secs(15))
            .timeout_read(Duration::from_secs(30))
            .timeout_write(Duration::from_secs(30))
            .redirects(20)
            .max_idle_connections(16)
            .max_idle_connections_per_host(8)
            .user_agent(USER_AGENT)
            .build()
    })
}

fn send(request: ureq::Request) -> io::Result<Response> {
    let started = Instant::now();
    let mut result = request.clone().call();
    if let Err(ureq::Error::Transport(error)) = &result {
        // One hang-up says little about a site. A name that is not found means there is no internet.
        if matches!(error.kind(), ureq::ErrorKind::Io | ureq::ErrorKind::ConnectionFailed) && started.elapsed() < QUICK_FAILURE {
            std::thread::sleep(Duration::from_millis(300));
            result = request.call();
        }
    }
    match result {
        Ok(inner) | Err(ureq::Error::Status(_, inner)) => {
            Ok(Response { url: inner.get_url().to_string(), status: inner.status(), inner })
        }
        Err(ureq::Error::Transport(error)) => {
            Err(io::Error::new(io::ErrorKind::NotConnected, format!("network connection: {error}")))
        }
    }
}

/// Whether the connection failed, and not the server or the disk.
pub fn is_network(error: &io::Error) -> bool {
    use io::ErrorKind::*;
    matches!(
        error.kind(),
        NotConnected | TimedOut | WouldBlock | UnexpectedEof | ConnectionReset | ConnectionAborted | ConnectionRefused | BrokenPipe
    )
}

/// Fetches raw bytes. `range` is (first byte, optional last byte).
pub fn get(url: &str, referer: &str, range: Option<(u64, Option<u64>)>) -> io::Result<Response> {
    get_with(url, referer, range, &[])
}

pub fn get_with(
    url: &str,
    referer: &str,
    range: Option<(u64, Option<u64>)>,
    headers: &[(String, String)],
) -> io::Result<Response> {
    // Compressed replies would make byte counts and ranges meaningless
    let mut request = agent().get(url).set("Accept-Encoding", "identity");
    if !referer.is_empty() {
        request = request.set("Referer", referer);
    }
    for (name, value) in headers {
        request = request.set(name, value);
    }
    if let Some((first, last)) = range {
        let last = last.map(|l| l.to_string()).unwrap_or_default();
        request = request.set("Range", &format!("bytes={first}-{last}"));
    }
    send(request)
}

pub fn get_page(url: &str) -> io::Result<Response> {
    send(
        agent()
            .get(url)
            .set("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .set("Accept-Language", "en-US,en;q=0.9"),
    )
}

impl Response {
    pub fn is_success(&self) -> bool {
        (200..300).contains(&self.status)
    }

    pub fn header(&self, name: &str) -> Option<&str> {
        self.inner.header(name)
    }

    /// Lowercase, with any charset kept; empty when the server sent none.
    pub fn content_type(&self) -> String {
        self.header("Content-Type").unwrap_or("").to_ascii_lowercase()
    }

    pub fn content_length(&self) -> Option<u64> {
        self.header("Content-Length")?.trim().parse().ok()
    }

    /// Size of the whole file, or 0 when the server did not say.
    pub fn full_size(&self) -> i64 {
        full_size(self.status, self.header("Content-Range"), self.header("Content-Length"))
    }

    pub fn into_reader(self) -> Box<dyn Read + Send + Sync> {
        self.inner.into_reader()
    }

    pub fn read_up_to(self, limit: usize) -> io::Result<Vec<u8>> {
        let mut bytes = Vec::new();
        self.into_reader().take(limit as u64).read_to_end(&mut bytes)?;
        Ok(bytes)
    }

    /// Hands the connection back for reuse after a probe. Only worth it for tiny bodies.
    pub fn finish(self) {
        if self.status == 206 && self.content_length().is_some_and(|len| len <= 1024) {
            let _ = io::copy(&mut self.into_reader(), &mut io::sink());
        }
    }
}

pub fn full_size(status: u16, content_range: Option<&str>, content_length: Option<&str>) -> i64 {
    let positive = |text: &str| text.trim().parse::<i64>().ok().filter(|size| *size > 0).unwrap_or(0);
    match content_range.filter(|range| !range.trim().is_empty()) {
        Some(range) => range.split_once('/').map_or(0, |(_, total)| positive(total)),
        None if status == 206 => 0,
        None => content_length.map_or(0, positive),
    }
}
