//! Build tool: repacks the ready-made Python and FFmpeg builds and yt-dlp into one small archive.
//! Usage: grabbit-pack <abi> <python.zip> <ffmpeg.zip> <yt-dlp> <programs> <clang> <output>

mod libraries;

use liblzma::stream::{Check, Filters, LzmaOptions, Stream};
use std::error::Error;
use std::fs::File;
use std::io::{Read, Write};
use std::path::Path;

/// Parts of Python that a program running yt-dlp never loads.
const UNUSED: &[&str] = &[
    "/test/", "/tests/", "/idlelib/", "/tkinter/", "/ensurepip/", "/lib2to3/", "/pydoc_data/", "/turtledemo/",
    "/include/", "/share/", "/pkgconfig/", "/__pycache__/", "/config-3", "_testcapi", "_testinternal", "_testlimited",
    "_testclinic", "_testbuffer", "_testmultiphase", "_testimportmultiple", "_testsinglephase",
    "/sqlite3/", "/_sqlite3", "/curses/", "/_curses", "/readline.",
];

pub struct Entry {
    pub path: String,
    pub link: bool,
    pub data: Vec<u8>,
}

fn read_zip(path: &str, prefix: &str, keep: impl Fn(&str) -> bool) -> Result<Vec<Entry>, Box<dyn Error>> {
    let mut zip = zip::ZipArchive::new(File::open(path)?)?;
    let mut entries = Vec::new();
    for index in 0..zip.len() {
        let mut file = zip.by_index(index)?;
        if file.is_dir() || !keep(&format!("/{}", file.name())) {
            continue;
        }
        let link = file.unix_mode().is_some_and(|mode| mode & 0o170000 == 0o120000);
        let mut data = Vec::with_capacity(file.size() as usize);
        file.read_to_end(&mut data)?;
        entries.push(Entry { path: format!("{prefix}/{}", file.name()), link, data });
    }
    Ok(entries)
}

fn main() -> Result<(), Box<dyn Error>> {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let [abi, python, ffmpeg, yt_dlp, programs, clang, output] = args.as_slice() else {
        return Err("usage: grabbit-pack <abi> <python.zip> <ffmpeg.zip> <yt-dlp> <programs> <clang> <output>".into());
    };
    let mut entries = read_zip(python, "python", |name| {
        !name.ends_with(".a") && !UNUSED.iter().any(|part| name.contains(part))
    })?;
    entries.extend(read_zip(ffmpeg, "ffmpeg", |name| name.contains(".so"))?);
    let mut entries = libraries::trim(entries, Path::new(programs), abi, clang)?;
    entries.extend(read_zip(yt_dlp, "yt-dlp", |_| true)?);
    // Similar files next to each other compress better
    let kind = |entry: &Entry| (!entry.data.starts_with(b"\x7fELF"), entry.path.rsplit('.').next().unwrap_or("").to_string());
    let name = |entry: &Entry| entry.path.rsplit('/').next().unwrap_or("").to_string();
    entries.sort_by_cached_key(|entry| (kind(entry), name(entry), entry.path.clone()));

    // 16 MB is all the memory that unpacking needs on the phone
    let mut options = LzmaOptions::new_preset(9 | liblzma::stream::PRESET_EXTREME)?;
    options.dict_size(16 << 20);
    let mut filters = Filters::new();
    match abi.as_str() {
        "arm64-v8a" => filters.arm64(),
        "armeabi-v7a" => filters.arm_thumb(),
        _ => filters.x86(),
    };
    filters.lzma2(&options);
    let stream = Stream::new_stream_encoder(&filters, Check::Crc32)?;
    let mut tar = tar::Builder::new(liblzma::write::XzEncoder::new_stream(File::create(output)?, stream));
    for entry in &entries {
        let mut header = tar::Header::new_gnu();
        header.set_mode(0o700);
        header.set_mtime(0);
        if entry.link {
            header.set_entry_type(tar::EntryType::Symlink);
            header.set_size(0);
            tar.append_link(&mut header, &entry.path, std::str::from_utf8(&entry.data)?)?;
        } else {
            header.set_size(entry.data.len() as u64);
            tar.append_data(&mut header, &entry.path, entry.data.as_slice())?;
        }
    }
    tar.into_inner()?.finish()?.flush()?;
    let raw: usize = entries.iter().map(|e| e.data.len()).sum();
    println!("{abi}: {} files, {raw} bytes -> {} bytes", entries.len(), std::fs::metadata(output)?.len());
    Ok(())
}
