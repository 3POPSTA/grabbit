//! Leaves out the libraries Grabbit never uses.
//!
//! The ready-made FFmpeg is linked to some 60 libraries, mostly video encoders, fonts and subtitles. Grabbit only
//! joins files and converts audio, but FFmpeg does not start when one of them is missing. Each unused one is
//! replaced by an empty library of the same name, in which every function returns 0.

use crate::Entry;
use object::read::elf::{ElfFile32, ElfFile64, FileHeader};
use object::{elf, Endianness};
use std::collections::{BTreeMap, BTreeSet, HashMap};
use std::error::Error;
use std::path::Path;
use std::process::Command;

const PROGRAMS: &[&str] = &["libpython.so", "libffmpeg.so", "libffprobe.so", "libqjs.so"];

/// Libraries of FFmpeg that do something for Grabbit: FFmpeg itself, MP3, AV1 and secure connections.
const NEEDED: &[&str] = &[
    "libav", "libsw", "libpostproc.", "libmp3lame.", "libdav1d.", "libgnutls.", "libnettle.", "libhogweed.", "libgmp.",
    "libidn2.", "libunistring.", "libiconv.", "libz.", "libbz2.", "liblzma.",
    // FFmpeg asks this one what every file is
    "libgme.",
    // These only point to the phone's own libraries
    "libandroid", "libmediandk.", "libOpenSLES.",
];

#[derive(Default)]
struct Library {
    name: Option<String>,
    needs: Vec<String>,
    uses: BTreeSet<String>,
    /// Names of functions, and of data with its size.
    offers: BTreeMap<String, Option<u64>>,
}

fn read(data: &[u8]) -> Result<Library, Box<dyn Error>> {
    if data.get(4) == Some(&elf::ELFCLASS32) {
        let file = ElfFile32::<Endianness>::parse(data)?;
        inspect(file.elf_header(), file.endian(), data)
    } else {
        let file = ElfFile64::<Endianness>::parse(data)?;
        inspect(file.elf_header(), file.endian(), data)
    }
}

fn inspect<H: FileHeader<Endian = Endianness>>(header: &H, endian: Endianness, data: &[u8]) -> Result<Library, Box<dyn Error>> {
    use object::read::elf::{Dyn, Sym};
    let sections = header.sections(endian, data)?;
    let mut library = Library::default();
    if let Some((entries, link)) = sections.dynamic(endian, data)? {
        let strings = sections.strings(endian, data, link)?;
        for entry in entries {
            match entry.tag32(endian) {
                Some(elf::DT_NEEDED) => library.needs.push(text(entry.string(endian, strings)?)?),
                Some(elf::DT_SONAME) => library.name = Some(text(entry.string(endian, strings)?)?),
                _ => {}
            }
        }
    }
    let symbols = sections.symbols(endian, data, elf::SHT_DYNSYM)?;
    for symbol in symbols.iter() {
        let name = text(symbols.symbol_name(endian, symbol)?)?;
        if name.is_empty() {
            continue;
        }
        if symbol.st_shndx(endian) == elf::SHN_UNDEF {
            library.uses.insert(name);
        } else {
            let size = (symbol.st_type() == elf::STT_OBJECT).then(|| symbol.st_size(endian).into());
            library.offers.insert(name, size);
        }
    }
    Ok(library)
}

fn text(bytes: &[u8]) -> Result<String, Box<dyn Error>> {
    Ok(std::str::from_utf8(bytes)?.to_string())
}

pub fn trim(entries: Vec<Entry>, programs: &Path, abi: &str, clang: &str) -> Result<Vec<Entry>, Box<dyn Error>> {
    let mut kept = Vec::new();
    let mut shared: HashMap<String, (Entry, Library)> = HashMap::new();
    let mut open = Vec::new();
    let mut used = BTreeSet::new();
    for program in PROGRAMS {
        let library = read(&std::fs::read(programs.join(program))?)?;
        open.extend(library.needs);
        used.extend(library.uses);
    }
    for mut entry in entries {
        // Libraries lie directly in lib; modules of Python and OpenSSL are in folders and are loaded by path
        let folder = ["python/usr/lib/", "ffmpeg/usr/lib/"]
            .into_iter()
            .find(|folder| entry.path.strip_prefix(folder).is_some_and(|name| name.contains(".so") && !name.contains('/')));
        match folder {
            Some(folder) if !entry.link && entry.data.starts_with(b"\x7fELF") => {
                let library = read(&entry.data)?;
                let file = entry.path[folder.len()..].to_string();
                let name = library.name.clone().unwrap_or(file);
                entry.path = format!("{folder}{name}");
                // Python comes first in the search path too
                shared.entry(name).or_insert((entry, library));
            }
            // Links to libraries, which are stored under the name that programs ask for
            Some(_) => {}
            None if entry.path.starts_with("ffmpeg/") => {}
            None => {
                if entry.data.starts_with(b"\x7fELF") {
                    let library = read(&entry.data)?;
                    open.extend(library.needs);
                    used.extend(library.uses);
                }
                kept.push(entry);
            }
        }
    }

    let mut unused = Vec::new();
    while let Some(name) = open.pop() {
        let Some((entry, library)) = shared.remove(&name) else { continue };
        if entry.path.starts_with("ffmpeg/") && !NEEDED.iter().any(|part| name.starts_with(part)) {
            unused.push((name, entry.path, library));
        } else {
            open.extend(library.needs);
            used.extend(library.uses);
            kept.push(entry);
        }
    }
    unused.sort_by(|a, b| a.0.cmp(&b.0));
    let work = std::env::temp_dir().join(format!("grabbit-pack-{}", std::process::id()));
    std::fs::create_dir_all(&work)?;
    for (name, path, library) in &unused {
        let data = stand_in(name, library, &used, abi, clang, &work)?;
        kept.push(Entry { path: path.clone(), link: false, data });
    }
    std::fs::remove_dir_all(&work)?;
    println!("{abi}: {} unused libraries emptied, {} left out", unused.len(), shared.len());
    Ok(kept)
}

/// An empty library with the names that the programs look for.
fn stand_in(name: &str, library: &Library, used: &BTreeSet<String>, abi: &str, clang: &str, work: &Path) -> Result<Vec<u8>, Box<dyn Error>> {
    let (target, return_zero) = match abi {
        "arm64-v8a" => ("aarch64-linux-android26", "mov x0, #0\nret"),
        "armeabi-v7a" => ("armv7a-linux-androideabi26", "mov r0, #0\nbx lr"),
        "x86_64" => ("x86_64-linux-android26", "xorl %eax, %eax\nret"),
        _ => return Err(format!("unknown processor type {abi}").into()),
    };
    let mut functions = String::from(".text\n.p2align 4\n");
    let mut data = String::from(".bss\n");
    for (symbol, size) in library.offers.iter().filter(|(symbol, _)| used.contains(*symbol)) {
        match size {
            None => functions += &format!(".globl {symbol}\n.type {symbol}, %function\n{symbol}:\n"),
            Some(size) => {
                data += &format!(".globl {symbol}\n.type {symbol}, %object\n.size {symbol}, {size}\n.p2align 4\n{symbol}:\n.zero {size}\n")
            }
        }
    }
    let source = work.join("empty.s");
    let output = work.join("empty.so");
    std::fs::write(&source, format!("{functions}{return_zero}\n{data}.section .note.GNU-stack,\"\",%progbits\n"))?;
    let status = Command::new(clang)
        .arg(format!("--target={target}"))
        .args(["-shared", "-nostdlib", "-s", "-Wl,-z,max-page-size=16384", "-Wl,--hash-style=both"])
        .arg(format!("-Wl,-soname,{name}"))
        .arg("-o")
        .args([&output, &source])
        .status()?;
    if !status.success() {
        return Err(format!("could not make an empty {name}").into());
    }
    Ok(std::fs::read(output)?)
}
