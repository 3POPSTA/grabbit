//! The archive that Python, FFmpeg and yt-dlp ship in: a tar file compressed with XZ.

use std::io::{self, BufReader, Read};
use std::path::Path;

pub fn unpack(archive: impl Read, target: &Path) -> io::Result<()> {
    let mut tar = tar::Archive::new(liblzma::read::XzDecoder::new(BufReader::with_capacity(64 << 10, archive)));
    tar.set_preserve_mtime(false);
    tar.unpack(target)
}
