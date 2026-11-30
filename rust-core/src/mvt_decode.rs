//! Mapbox Vector Tile (v2) reader for the online map (OpenFreeMap / OpenMapTiles).
//!
//! It follows the same rules as the Kotlin `MvtTileDecoder` so the map looks identical:
//! - every feature gets a `layer=<layer name>` tag, then its properties in order;
//! - `name` comes from `name:<locale>` / `name_<locale>` when present, else plain `name`;
//!   other `name*` keys are dropped;
//! - numbers that are whole print without ".0" (so theme rules like `admin_level="2"` match);
//! - polygon rings with positive area (y down) are exteriors, negative ones are holes of the
//!   preceding exterior; coordinates are scaled to the VTM tile size.
//!
//! Output (little-endian), read by `RustMvtTileDecoder` in Kotlin:
//! ```text
//! u32 magic "MVT1" | u32 nStrings | u32 stringBytes | u32 nInts | u32 nFloats | u32 nFeatures
//! u32 stringLength[nStrings] | utf-8 bytes (padded to 4) | i32 ints[nInts] | f32 floats[nFloats]
//! ints per feature: type, nTags, (keyIdx, valueIdx) * nTags, nParts, (kind, nPoints) * nParts
//! kind: 0 points, 1 line, 2 polygon exterior, 3 hole; floats: x, y per point
//! ```

use std::collections::HashMap;

pub const MAGIC: u32 = 0x3154_564D; // "MVT1"

const WIRE_VARINT: u32 = 0;
const WIRE_64: u32 = 1;
const WIRE_LEN: u32 = 2;
const WIRE_32: u32 = 5;
const GEOM_POINT: u32 = 1;
const GEOM_LINE: u32 = 2;
const GEOM_POLYGON: u32 = 3;
const CMD_MOVE: u32 = 1;
const CMD_CLOSE: u32 = 7;

pub const PART_POINTS: i32 = 0;
pub const PART_LINE: i32 = 1;
pub const PART_POLYGON: i32 = 2;
pub const PART_HOLE: i32 = 3;

struct Pb<'a> {
    buf: &'a [u8],
    pos: usize,
    end: usize,
}

impl<'a> Pb<'a> {
    fn new(buf: &'a [u8], start: usize, end: usize) -> Option<Self> {
        if start > end || end > buf.len() {
            return None;
        }
        Some(Pb { buf, pos: start, end })
    }

    fn has_more(&self) -> bool {
        self.pos < self.end
    }

    fn varint(&mut self) -> u64 {
        let mut result = 0u64;
        let mut shift = 0u32;
        while self.pos < self.end && shift < 64 {
            let b = self.buf[self.pos];
            self.pos += 1;
            result |= ((b & 0x7F) as u64) << shift;
            if b & 0x80 == 0 {
                return result;
            }
            shift += 7;
        }
        result
    }

    fn fixed32(&mut self) -> Option<u32> {
        let p = self.pos;
        let bytes = self.buf.get(p..p.checked_add(4)?)?;
        self.pos += 4;
        Some(u32::from_le_bytes([bytes[0], bytes[1], bytes[2], bytes[3]]))
    }

    fn fixed64(&mut self) -> Option<u64> {
        let p = self.pos;
        let b = self.buf.get(p..p.checked_add(8)?)?;
        self.pos += 8;
        Some(u64::from_le_bytes([b[0], b[1], b[2], b[3], b[4], b[5], b[6], b[7]]))
    }

    /// Start and end of a length-delimited field; fails if it runs past this message.
    fn len_range(&mut self) -> Option<(usize, usize)> {
        let len = usize::try_from(self.varint()).ok()?;
        let start = self.pos;
        let end = start.checked_add(len)?;
        if end > self.end {
            return None;
        }
        self.pos = end;
        Some((start, end))
    }

    fn string(&mut self) -> Option<String> {
        let (s, e) = self.len_range()?;
        Some(String::from_utf8_lossy(&self.buf[s..e]).into_owned())
    }

    fn skip(&mut self, wire: u32) -> Option<()> {
        match wire {
            WIRE_VARINT => {
                self.varint();
            }
            WIRE_64 => self.pos = self.pos.checked_add(8)?,
            WIRE_LEN => {
                self.len_range()?;
            }
            WIRE_32 => self.pos = self.pos.checked_add(4)?,
            _ => self.pos = self.end,
        }
        Some(())
    }
}

/// How a property key is treated, worked out once per layer.
#[derive(Clone, Copy, PartialEq)]
enum KeyKind {
    Plain,
    Name,
    LocalName,
    OtherName,
}

struct Out {
    strings: Vec<String>,
    index: HashMap<String, u32>,
    ints: Vec<i32>,
    floats: Vec<f32>,
    features: u32,
}

impl Out {
    fn intern(&mut self, s: String) -> u32 {
        if let Some(&i) = self.index.get(&s) {
            return i;
        }
        let i = self.strings.len() as u32;
        self.index.insert(s.clone(), i);
        self.strings.push(s);
        i
    }

    fn encode(self) -> Vec<u8> {
        let string_bytes: usize = self.strings.iter().map(|s| s.len()).sum();
        let padded = (string_bytes + 3) & !3;
        let mut out = Vec::with_capacity(
            24 + self.strings.len() * 4 + padded + self.ints.len() * 4 + self.floats.len() * 4,
        );
        for v in [
            MAGIC,
            self.strings.len() as u32,
            string_bytes as u32,
            self.ints.len() as u32,
            self.floats.len() as u32,
            self.features,
        ] {
            out.extend_from_slice(&v.to_le_bytes());
        }
        for s in &self.strings {
            out.extend_from_slice(&(s.len() as u32).to_le_bytes());
        }
        for s in &self.strings {
            out.extend_from_slice(s.as_bytes());
        }
        out.resize(out.len() + (padded - string_bytes), 0);
        for v in &self.ints {
            out.extend_from_slice(&v.to_le_bytes());
        }
        for v in &self.floats {
            out.extend_from_slice(&v.to_le_bytes());
        }
        out
    }
}

/// Decodes one tile. `None` when the data is malformed (the caller then marks the tile failed).
pub fn decode_tile(buf: &[u8], locale: Option<&str>, tile_size: f32) -> Option<Vec<u8>> {
    let mut out = Out {
        strings: Vec::with_capacity(512),
        index: HashMap::with_capacity(512),
        ints: Vec::with_capacity(buf.len() / 2),
        floats: Vec::with_capacity(buf.len()),
        features: 0,
    };
    let layer_key = out.intern("layer".to_string());
    let name_key = out.intern("name".to_string());
    let locale = locale.filter(|l| !l.is_empty());

    let mut r = Pb::new(buf, 0, buf.len())?;
    while r.has_more() {
        let key = r.varint() as u32;
        if key >> 3 == 3 && key & 7 == WIRE_LEN {
            let (s, e) = r.len_range()?;
            decode_layer(buf, s, e, locale, tile_size, layer_key, name_key, &mut out)?;
        } else {
            r.skip(key & 7)?;
        }
    }
    Some(out.encode())
}

#[allow(clippy::too_many_arguments)]
fn decode_layer(
    buf: &[u8],
    start: usize,
    end: usize,
    locale: Option<&str>,
    tile_size: f32,
    layer_key: u32,
    name_key: u32,
    out: &mut Out,
) -> Option<()> {
    let mut name = String::new();
    let mut extent: i64 = 4096;
    let mut keys: Vec<(u32, KeyKind)> = Vec::with_capacity(32);
    let mut values: Vec<u32> = Vec::with_capacity(64);
    let mut features: Vec<(usize, usize)> = Vec::with_capacity(64);
    let mut r = Pb::new(buf, start, end)?;
    while r.has_more() {
        let key = r.varint() as u32;
        let field = key >> 3;
        let wire = key & 7;
        match (field, wire) {
            (1, WIRE_LEN) => name = r.string()?,
            (2, WIRE_LEN) => features.push(r.len_range()?),
            (3, WIRE_LEN) => {
                let k = r.string()?;
                let kind = key_kind(&k, locale);
                let idx = out.intern(k);
                keys.push((idx, kind));
            }
            (4, WIRE_LEN) => {
                let (s, e) = r.len_range()?;
                let v = decode_value(buf, s, e)?;
                values.push(out.intern(v));
            }
            (5, WIRE_VARINT) => extent = r.varint() as i64 as i32 as i64,
            _ => r.skip(wire)?,
        }
    }
    if name.is_empty() {
        return Some(());
    }
    if extent <= 0 {
        extent = 4096;
    }
    let scale = tile_size / extent as f32;
    let layer_value = out.intern(name);
    for (s, e) in features {
        decode_feature(buf, s, e, &keys, &values, layer_key, layer_value, name_key, scale, out)?;
    }
    Some(())
}

fn key_kind(k: &str, locale: Option<&str>) -> KeyKind {
    if !k.starts_with("name") {
        return KeyKind::Plain;
    }
    if k.len() == 4 {
        return KeyKind::Name;
    }
    if let Some(loc) = locale {
        if k.len() >= 7 && k.get(5..) == Some(loc) {
            return KeyKind::LocalName;
        }
    }
    KeyKind::OtherName
}

fn decode_value(buf: &[u8], start: usize, end: usize) -> Option<String> {
    let mut r = Pb::new(buf, start, end)?;
    let mut out = String::new();
    while r.has_more() {
        let key = r.varint() as u32;
        let field = key >> 3;
        let wire = key & 7;
        match (field, wire) {
            (1, WIRE_LEN) => out = r.string()?,
            (2, WIRE_32) => out = format_number(f32::from_bits(r.fixed32()?) as f64),
            (3, WIRE_64) => out = format_number(f64::from_bits(r.fixed64()?)),
            (4, WIRE_VARINT) | (5, WIRE_VARINT) => out = (r.varint() as i64).to_string(),
            (6, WIRE_VARINT) => {
                let v = r.varint();
                out = (((v >> 1) as i64) ^ -((v & 1) as i64)).to_string();
            }
            (7, WIRE_VARINT) => out = (r.varint() != 0).to_string(),
            _ => r.skip(wire)?,
        }
    }
    Some(out)
}

/// Whole numbers without ".0"; others like Java's `Double.toString`.
pub fn format_number(d: f64) -> String {
    if d.is_finite() && d == d.floor() && d.abs() < 1e15 {
        return (d as i64).to_string();
    }
    if d.is_nan() {
        return "NaN".to_string();
    }
    if d.is_infinite() {
        return if d > 0.0 { "Infinity".to_string() } else { "-Infinity".to_string() };
    }
    let a = d.abs();
    if (1e-3..1e7).contains(&a) {
        return format!("{}", d);
    }
    // Java style scientific notation: 1.0E-5, 2.5E20.
    let s = format!("{:e}", d);
    match s.split_once('e') {
        Some((m, e)) => {
            let m = if m.contains('.') { m.to_string() } else { format!("{}.0", m) };
            format!("{}E{}", m, e)
        }
        None => s,
    }
}

#[allow(clippy::too_many_arguments)]
fn decode_feature(
    buf: &[u8],
    start: usize,
    end: usize,
    keys: &[(u32, KeyKind)],
    values: &[u32],
    layer_key: u32,
    layer_value: u32,
    name_key: u32,
    scale: f32,
    out: &mut Out,
) -> Option<()> {
    let mut geom_type = 0u32;
    let mut tags: Option<(usize, usize)> = None;
    let mut geom: Option<(usize, usize)> = None;
    let mut r = Pb::new(buf, start, end)?;
    while r.has_more() {
        let key = r.varint() as u32;
        let field = key >> 3;
        let wire = key & 7;
        match (field, wire) {
            (2, WIRE_LEN) => tags = Some(r.len_range()?),
            (3, WIRE_VARINT) => geom_type = r.varint() as u32,
            (4, WIRE_LEN) => geom = Some(r.len_range()?),
            _ => r.skip(wire)?,
        }
    }
    let geom = match geom {
        Some(g) if (GEOM_POINT..=GEOM_POLYGON).contains(&geom_type) => g,
        _ => return Some(()),
    };

    // Tags first into a scratch list, so a feature without geometry leaves nothing behind.
    let mut tag_pairs: Vec<(u32, u32)> = Vec::with_capacity(8);
    tag_pairs.push((layer_key, layer_value));
    let mut fallback_name: Option<u32> = None;
    let mut has_local = false;
    if let Some((ts, te)) = tags {
        let mut tr = Pb::new(buf, ts, te)?;
        while tr.has_more() {
            let ki = tr.varint();
            if !tr.has_more() {
                break;
            }
            let vi = tr.varint();
            let (k, kind) = match usize::try_from(ki).ok().and_then(|i| keys.get(i)) {
                Some(&k) => k,
                None => continue,
            };
            let v = match usize::try_from(vi).ok().and_then(|i| values.get(i)) {
                Some(&v) => v,
                None => continue,
            };
            match kind {
                KeyKind::Plain => tag_pairs.push((k, v)),
                KeyKind::Name => fallback_name = Some(v),
                KeyKind::LocalName => {
                    if !has_local {
                        has_local = true;
                        tag_pairs.push((name_key, v));
                    }
                }
                KeyKind::OtherName => {}
            }
        }
    }
    if !has_local {
        if let Some(v) = fallback_name {
            tag_pairs.push((name_key, v));
        }
    }

    let ints_mark = out.ints.len();
    let floats_mark = out.floats.len();
    out.ints.push(geom_type as i32);
    out.ints.push(tag_pairs.len() as i32);
    for (k, v) in &tag_pairs {
        out.ints.push(*k as i32);
        out.ints.push(*v as i32);
    }
    let parts_count_at = out.ints.len();
    out.ints.push(0);

    if decode_geometry(buf, geom.0, geom.1, geom_type, scale, out, parts_count_at)? {
        out.features += 1;
    } else {
        out.ints.truncate(ints_mark);
        out.floats.truncate(floats_mark);
    }
    Some(())
}

/// Appends parts (kind, nPoints) and their points; returns whether anything drawable was found.
fn decode_geometry(
    buf: &[u8],
    start: usize,
    end: usize,
    geom_type: u32,
    scale: f32,
    out: &mut Out,
    parts_count_at: usize,
) -> Option<bool> {
    let mut r = Pb::new(buf, start, end)?;
    let mut x: i32 = 0;
    let mut y: i32 = 0;
    let mut cmd = 0u32;
    let mut count = 0u32;
    let mut any = false;
    let mut has_exterior = false;
    let mut ring: Vec<f32> = Vec::new();
    let mut parts = 0i32;
    // Index in `out.ints` of the open part's point count, if any.
    let mut open_part: Option<usize> = None;

    let start_part = |out: &mut Out, kind: i32, parts: &mut i32| -> usize {
        out.ints.push(kind);
        out.ints.push(0);
        *parts += 1;
        out.ints.len() - 1
    };

    while r.has_more() {
        if count == 0 {
            let ci = r.varint() as u32;
            cmd = ci & 7;
            count = ci >> 3;
            if cmd == CMD_CLOSE {
                if geom_type == GEOM_POLYGON && ring.len() >= 6 {
                    let area = ring_area(&ring);
                    let kind = if area > 0.0 {
                        has_exterior = true;
                        any = true;
                        Some(PART_POLYGON)
                    } else if area < 0.0 && has_exterior {
                        Some(PART_HOLE)
                    } else {
                        None
                    };
                    if let Some(kind) = kind {
                        let at = start_part(out, kind, &mut parts);
                        out.ints[at] = (ring.len() / 2) as i32;
                        out.floats.extend_from_slice(&ring);
                    }
                }
                ring.clear();
                count = 0;
                continue;
            }
            if count == 0 {
                continue;
            }
        }
        x = x.wrapping_add(zig_zag(r.varint()));
        y = y.wrapping_add(zig_zag(r.varint()));
        count -= 1;
        let px = x as f32 * scale;
        let py = y as f32 * scale;
        match geom_type {
            GEOM_POINT => {
                let at = match open_part {
                    Some(at) => at,
                    None => {
                        let at = start_part(out, PART_POINTS, &mut parts);
                        open_part = Some(at);
                        at
                    }
                };
                out.ints[at] += 1;
                out.floats.push(px);
                out.floats.push(py);
                any = true;
            }
            GEOM_LINE => {
                if cmd == CMD_MOVE || open_part.is_none() {
                    open_part = Some(start_part(out, PART_LINE, &mut parts));
                }
                if let Some(at) = open_part {
                    out.ints[at] += 1;
                }
                out.floats.push(px);
                out.floats.push(py);
                any = true;
            }
            _ => {
                if cmd == CMD_MOVE {
                    ring.clear();
                }
                ring.push(px);
                ring.push(py);
            }
        }
    }
    out.ints[parts_count_at] = parts;
    Some(any)
}

fn ring_area(ring: &[f32]) -> f64 {
    let n = ring.len() / 2;
    let mut sum = 0.0f64;
    for i in 0..n {
        let j = (i + 1) % n;
        sum += ring[i * 2] as f64 * ring[j * 2 + 1] as f64 - ring[j * 2] as f64 * ring[i * 2 + 1] as f64;
    }
    // The Kotlin reader compares the area as a Float; keep the same sign for tiny areas.
    sum as f32 as f64
}

fn zig_zag(v: u64) -> i32 {
    (((v >> 1) as i64) ^ -((v & 1) as i64)) as i32
}

#[cfg(test)]
mod tests {
    use super::*;

    // --- tiny protobuf writer for test tiles ---
    fn varint(out: &mut Vec<u8>, mut v: u64) {
        loop {
            let b = (v & 0x7F) as u8;
            v >>= 7;
            if v == 0 {
                out.push(b);
                return;
            }
            out.push(b | 0x80);
        }
    }
    fn field_len(out: &mut Vec<u8>, field: u32, data: &[u8]) {
        varint(out, ((field << 3) | WIRE_LEN) as u64);
        varint(out, data.len() as u64);
        out.extend_from_slice(data);
    }
    fn field_varint(out: &mut Vec<u8>, field: u32, v: u64) {
        varint(out, ((field << 3) | WIRE_VARINT) as u64);
        varint(out, v);
    }
    fn zz(v: i32) -> u64 {
        ((v << 1) ^ (v >> 31)) as u32 as u64
    }
    fn packed(vals: &[u64]) -> Vec<u8> {
        let mut b = Vec::new();
        for &v in vals {
            varint(&mut b, v);
        }
        b
    }
    fn str_value(s: &str) -> Vec<u8> {
        let mut v = Vec::new();
        field_len(&mut v, 1, s.as_bytes());
        v
    }
    fn int_value(i: i64) -> Vec<u8> {
        let mut v = Vec::new();
        field_varint(&mut v, 4, i as u64);
        v
    }
    fn float_value(f: f32) -> Vec<u8> {
        let mut v = Vec::new();
        varint(&mut v, ((2 << 3) | WIRE_32) as u64);
        v.extend_from_slice(&f.to_bits().to_le_bytes());
        v
    }
    fn feature(tags: &[u64], gtype: u64, geom: &[u64]) -> Vec<u8> {
        let mut f = Vec::new();
        field_len(&mut f, 2, &packed(tags));
        field_varint(&mut f, 3, gtype);
        field_len(&mut f, 4, &packed(geom));
        f
    }
    fn cmd(id: u32, count: u32) -> u64 {
        ((count << 3) | id) as u64
    }

    struct Decoded {
        strings: Vec<String>,
        features: Vec<(i32, Vec<(String, String)>, Vec<(i32, Vec<(f32, f32)>)>)>,
    }

    fn read(bytes: &[u8]) -> Decoded {
        let u = |o: usize| u32::from_le_bytes(bytes[o..o + 4].try_into().unwrap());
        assert_eq!(u(0), MAGIC);
        let (ns, sb, ni, nf, nfeat) = (u(4) as usize, u(8) as usize, u(12) as usize, u(16) as usize, u(20) as usize);
        let mut o = 24;
        let lens: Vec<usize> = (0..ns).map(|i| u(o + i * 4) as usize).collect();
        o += ns * 4;
        let mut strings = Vec::new();
        let mut so = o;
        for l in &lens {
            strings.push(String::from_utf8(bytes[so..so + l].to_vec()).unwrap());
            so += l;
        }
        o += (sb + 3) & !3;
        let ints: Vec<i32> = (0..ni).map(|i| u(o + i * 4) as i32).collect();
        o += ni * 4;
        let floats: Vec<f32> = (0..nf).map(|i| f32::from_bits(u(o + i * 4))).collect();
        let mut features = Vec::new();
        let (mut ii, mut fi) = (0usize, 0usize);
        for _ in 0..nfeat {
            let t = ints[ii];
            let nt = ints[ii + 1] as usize;
            ii += 2;
            let mut tags = Vec::new();
            for _ in 0..nt {
                tags.push((strings[ints[ii] as usize].clone(), strings[ints[ii + 1] as usize].clone()));
                ii += 2;
            }
            let np = ints[ii] as usize;
            ii += 1;
            let mut parts = Vec::new();
            for _ in 0..np {
                let kind = ints[ii];
                let n = ints[ii + 1] as usize;
                ii += 2;
                let pts = (0..n).map(|k| (floats[fi + k * 2], floats[fi + k * 2 + 1])).collect();
                fi += n * 2;
                parts.push((kind, pts));
            }
            features.push((t, tags, parts));
        }
        assert_eq!(ii, ints.len());
        assert_eq!(fi, floats.len());
        Decoded { strings, features }
    }

    fn sample_tile() -> Vec<u8> {
        let mut layer = Vec::new();
        field_len(&mut layer, 1, b"transportation");
        // keys: 0 class, 1 name, 2 name:en, 3 name_int, 4 admin_level, 5 render_height
        for k in ["class", "name", "name:en", "name_int", "admin_level", "render_height"] {
            field_len(&mut layer, 3, k.as_bytes());
        }
        // values: 0 primary, 1 جادە, 2 Main Rd, 3 2 (int), 4 12.5f, 5 3.0f
        for v in [
            str_value("primary"),
            str_value("جادە"),
            str_value("Main Rd"),
            int_value(2),
            float_value(12.5),
            float_value(3.0),
        ] {
            field_len(&mut layer, 4, &v);
        }
        field_varint(&mut layer, 5, 4096);
        // Line: MoveTo(10,20) LineTo(+5,+0)(+0,+5)
        let line = feature(
            &[0, 0, 1, 1, 2, 2, 3, 1],
            GEOM_LINE as u64,
            &[cmd(CMD_MOVE, 1), zz(10), zz(20), cmd(2, 2), zz(5), zz(0), zz(0), zz(5)],
        );
        field_len(&mut layer, 2, &line);
        // Polygon: exterior square (clockwise in y-down = positive area) with a hole.
        let poly = feature(
            &[4, 3, 5, 4, 1, 1],
            GEOM_POLYGON as u64,
            &[
                cmd(CMD_MOVE, 1), zz(0), zz(0),
                cmd(2, 3), zz(100), zz(0), zz(0), zz(100), zz(-100), zz(0),
                cmd(CMD_CLOSE, 1),
                cmd(CMD_MOVE, 1), zz(20), zz(-80),
                cmd(2, 3), zz(0), zz(20), zz(20), zz(0), zz(0), zz(-20),
                cmd(CMD_CLOSE, 1),
            ],
        );
        field_len(&mut layer, 2, &poly);
        // Multipoint with a whole-number float tag.
        let pts = feature(&[5, 5], GEOM_POINT as u64, &[cmd(CMD_MOVE, 2), zz(8), zz(8), zz(8), zz(8)]);
        field_len(&mut layer, 2, &pts);
        // Unknown geometry type: dropped.
        let bad = feature(&[0, 0], 9, &[cmd(CMD_MOVE, 1), zz(1), zz(1)]);
        field_len(&mut layer, 2, &bad);
        let mut tile = Vec::new();
        field_len(&mut tile, 3, &layer);
        tile
    }

    #[test]
    fn decodes_tags_and_geometry_like_the_kotlin_reader() {
        let bytes = decode_tile(&sample_tile(), Some("en"), 512.0).expect("decode");
        let d = read(&bytes);
        assert_eq!(d.features.len(), 3);

        let (t, tags, parts) = &d.features[0];
        assert_eq!(*t, 2);
        let tag = |k: &str, v: &str| (k.to_string(), v.to_string());
        // layer first, class, then the English name; plain name and name_int dropped.
        assert_eq!(tags, &vec![tag("layer", "transportation"), tag("class", "primary"), tag("name", "Main Rd")]);
        assert_eq!(parts.len(), 1);
        assert_eq!(parts[0].0, PART_LINE);
        let s = 512.0 / 4096.0;
        assert_eq!(parts[0].1, vec![(10.0 * s, 20.0 * s), (15.0 * s, 20.0 * s), (15.0 * s, 25.0 * s)]);

        let (t, tags, parts) = &d.features[1];
        assert_eq!(*t, 3);
        assert_eq!(tags, &vec![tag("layer", "transportation"), tag("admin_level", "2"), tag("render_height", "12.5"), tag("name", "جادە")]);
        assert_eq!(parts.iter().map(|p| p.0).collect::<Vec<_>>(), vec![PART_POLYGON, PART_HOLE]);
        assert_eq!(parts[0].1.len(), 4);
        assert_eq!(parts[1].1.len(), 4);

        let (t, tags, parts) = &d.features[2];
        assert_eq!(*t, 1);
        assert_eq!(tags, &vec![tag("layer", "transportation"), tag("render_height", "3")]);
        assert_eq!(parts.len(), 1);
        assert_eq!(parts[0].0, PART_POINTS);
        assert_eq!(parts[0].1.len(), 2);

        // Strings are stored once.
        let mut sorted = d.strings.clone();
        sorted.sort();
        sorted.dedup();
        assert_eq!(sorted.len(), d.strings.len());
    }

    #[test]
    fn falls_back_to_plain_name_without_locale() {
        let d = read(&decode_tile(&sample_tile(), None, 512.0).unwrap());
        let names: Vec<_> = d.features[0].1.iter().filter(|(k, _)| k == "name").cloned().collect();
        assert_eq!(names, vec![("name".to_string(), "جادە".to_string())]);
    }

    #[test]
    fn malformed_input_is_rejected_not_panicking() {
        let mut tile = sample_tile();
        tile.truncate(tile.len() - 7);
        assert!(decode_tile(&tile, Some("en"), 512.0).is_none());
        assert!(decode_tile(&[0x1A, 0xFF, 0xFF, 0xFF, 0x0F], None, 512.0).is_none());
        assert!(decode_tile(&[], None, 512.0).is_some());
    }

    #[test]
    fn numbers_format_like_java() {
        assert_eq!(format_number(2.0), "2");
        assert_eq!(format_number(-0.0), "0");
        assert_eq!(format_number(12.5), "12.5");
        assert_eq!(format_number(0.1f32 as f64), "0.10000000149011612");
        assert_eq!(format_number(1.0e-5), "1.0E-5");
    }
}
