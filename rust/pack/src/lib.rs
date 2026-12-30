//! The archive that Python, FFmpeg and yt-dlp ship in: a tar file compressed with XZ, in one or more streams.

use std::io::{self, BufReader, Read};
use std::path::Path;

pub fn unpack(archive: impl Read, target: &Path) -> io::Result<()> {
    let mut tar = tar::Archive::new(liblzma::read::XzDecoder::new_multi_decoder(BufReader::with_capacity(64 << 10, archive)));
    tar.set_preserve_mtime(false);
    tar.unpack(target)
}

#[cfg(test)]
mod tests {
    use super::unpack;
    use std::io::Write;

    #[test]
    fn a_tar_file_in_several_streams_is_unpacked_whole() {
        let mut tar = tar::Builder::new(Vec::new());
        for (name, text) in [("programs/one", "first"), ("texts/two", "second")] {
            let mut header = tar::Header::new_gnu();
            header.set_mode(0o700);
            header.set_size(text.len() as u64);
            tar.append_data(&mut header, name, text.as_bytes()).unwrap();
        }
        let plain = tar.into_inner().unwrap();
        // The first file takes a block for its header and one for its text
        let (first, second) = plain.split_at(1024);
        let mut packed = Vec::new();
        for part in [first, second] {
            let mut stream = liblzma::write::XzEncoder::new(Vec::new(), 6);
            stream.write_all(part).unwrap();
            packed.extend(stream.finish().unwrap());
        }
        let target = std::env::temp_dir().join(format!("grabbit-unpack-{}", std::process::id()));
        unpack(packed.as_slice(), &target).unwrap();
        let read = |name: &str| std::fs::read_to_string(target.join(name)).unwrap();
        assert_eq!((read("programs/one"), read("texts/two")), ("first".into(), "second".into()));
        std::fs::remove_dir_all(&target).unwrap();
    }
}
