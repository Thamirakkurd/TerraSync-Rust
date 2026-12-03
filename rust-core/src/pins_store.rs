use std::collections::{HashMap, HashSet};
use std::sync::{OnceLock, RwLock};

const EARTH_RADIUS_M: f64 = 6_371_000.0;

pub(crate) struct GeoPin {
    pub(crate) id: String,
    pub(crate) layer_id: String,
    pub(crate) name: String,
    pub(crate) status_code: u8, // 0=done, 1=issue, 2=pending
    pub(crate) lng: f64,
    pub(crate) lat: f64,
    pub(crate) mx: f64,
    pub(crate) my: f64,
    pub(crate) description: String,
    pub(crate) issue_reason: String,
    pub(crate) search_blob: String,
    pub(crate) coords_text: String,
}

pub(crate) struct CachedGeoPins {
    pub(crate) version: i64,
    pub(crate) pins: Vec<GeoPin>,
    pub(crate) id_to_idx: HashMap<String, usize>,
    pub(crate) x_index: Vec<(f64, usize)>,
    pub(crate) folder_names: HashMap<String, String>,
    pub(crate) has_folder_names: bool,
}

#[cfg(test)]
pub(crate) static TEST_CACHE_LOCK: std::sync::Mutex<()> = std::sync::Mutex::new(());

static GEO_PINS_CACHE: OnceLock<RwLock<Option<CachedGeoPins>>> = OnceLock::new();

pub(crate) fn cache_lock() -> &'static RwLock<Option<CachedGeoPins>> {
    GEO_PINS_CACHE.get_or_init(|| RwLock::new(None))
}

struct BinReader<'a> {
    buf: &'a [u8],
    pos: usize,
}

impl<'a> BinReader<'a> {
    fn new(buf: &'a [u8]) -> Self {
        Self { buf, pos: 0 }
    }

    fn read_u8(&mut self) -> Option<u8> {
        let b = *self.buf.get(self.pos)?;
        self.pos += 1;
        Some(b)
    }

    fn read_u32(&mut self) -> Option<u32> {
        let slice = self.buf.get(self.pos..self.pos + 4)?;
        self.pos += 4;
        Some(u32::from_le_bytes(slice.try_into().ok()?))
    }

    fn read_f64(&mut self) -> Option<f64> {
        let slice = self.buf.get(self.pos..self.pos + 8)?;
        self.pos += 8;
        Some(f64::from_le_bytes(slice.try_into().ok()?))
    }

    fn read_str(&mut self) -> Option<&'a str> {
        let len = self.read_u32()? as usize;
        let slice = self.buf.get(self.pos..self.pos + len)?;
        self.pos += len;
        std::str::from_utf8(slice).ok()
    }

    fn consume_magic(&mut self, magic: &[u8; 4]) -> bool {
        if self.buf.get(self.pos..self.pos + 4) == Some(magic.as_slice()) {
            self.pos += 4;
            true
        } else {
            false
        }
    }
}

#[inline]
fn status_search_label(status_code: u8) -> &'static str {
    match status_code {
        0 => "done",
        1 => "issue",
        _ => "pending",
    }
}

fn build_search_blob(
    name: &str,
    description: &str,
    issue_reason: &str,
    status_code: u8,
    folder_name: &str,
) -> String {
    let st = status_search_label(status_code);
    let mut s = String::with_capacity(
        name.len() + description.len() + issue_reason.len() + st.len() + folder_name.len() + 8,
    );
    s.push_str(name);
    s.push(' ');
    if !description.trim().is_empty() {
        s.push_str(description);
        s.push(' ');
    }
    if !issue_reason.trim().is_empty() {
        s.push_str(issue_reason);
        s.push(' ');
    }
    s.push_str(st);
    s.push(' ');
    s.push_str(folder_name);
    normalize_search_text(&s)
}

pub(crate) fn normalize_search_text(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    for ch in input.chars() {
        let mapped = match ch {
            '\u{0660}'..='\u{0669}' => ((ch as u32 - 0x0660) as u8 + b'0') as char,
            '\u{06F0}'..='\u{06F9}' => ((ch as u32 - 0x06F0) as u8 + b'0') as char,
            _ => ch,
        };
        for lc in mapped.to_lowercase() {
            out.push(lc);
        }
    }
    out
}

fn format_coords_text(lat: f64, lng: f64) -> String {
    if lat.is_finite() && lng.is_finite() {
        format!("{:.6}, {:.6}", lat, lng)
    } else {
        String::new()
    }
}

#[inline]
fn haversine_meters(lat1: f64, lon1: f64, lat2: f64, lon2: f64) -> f64 {
    let d_lat = (lat2 - lat1).to_radians();
    let d_lon = (lon2 - lon1).to_radians();
    let a = (d_lat * 0.5).sin().powi(2)
        + lat1.to_radians().cos() * lat2.to_radians().cos() * (d_lon * 0.5).sin().powi(2);
    let c = 2.0 * a.sqrt().atan2((1.0 - a).max(0.0).sqrt());
    EARTH_RADIUS_M * c
}

#[inline]
pub(crate) fn lng_lat_to_mercator_unit(lng: f64, lat: f64) -> (f64, f64) {
    let mx = ((lng + 180.0) / 360.0).clamp(0.0, 1.0);
    let sin_lat = lat.clamp(-85.05112878, 85.05112878).to_radians().sin();
    let my = (0.5 - ((1.0 + sin_lat) / (1.0 - sin_lat)).ln() / (4.0 * std::f64::consts::PI)).clamp(0.0, 1.0);
    (mx, my)
}

pub fn load_geo_pins(version: i64, payload: &[u8]) -> bool {
    let mut r = BinReader::new(payload);
    // Three leading strings (old icon ids) stay in the wire format and are ignored.
    let (Some(_done_icon), Some(_issue_icon), Some(_pending_icon), Some(count)) = (
        r.read_str(),
        r.read_str(),
        r.read_str(),
        r.read_u32().map(|v| v as usize),
    ) else {
        return false;
    };

    let mut pins = Vec::with_capacity(count.min(250_000));
    let mut id_to_idx = HashMap::with_capacity(count.min(250_000));
    for idx in 0..count {
        let (Some(id), Some(layer_id), Some(name), Some(status_code), Some(lng), Some(lat)) = (
            r.read_str(),
            r.read_str(),
            r.read_str(),
            r.read_u8(),
            r.read_f64(),
            r.read_f64(),
        ) else {
            return false;
        };
        let id_owned = id.to_owned();
        id_to_idx.insert(id_owned.clone(), idx);
        let (mx, my) = if lng.is_finite() && lat.is_finite() {
            lng_lat_to_mercator_unit(lng, lat)
        } else {
            (-1.0, -1.0)
        };
        pins.push(GeoPin {
            id: id_owned,
            layer_id: layer_id.to_owned(),
            name: name.to_owned(),
            status_code,
            lng,
            lat,
            mx,
            my,
            description: String::new(),
            issue_reason: String::new(),
            search_blob: String::new(),
            coords_text: format_coords_text(lat, lng),
        });
    }

    let mut folder_names: HashMap<String, String> = HashMap::new();
    let mut has_folder_names = false;
    if r.consume_magic(b"W12S") {
        let Some(f_count) = r.read_u32().map(|v| v as usize) else {
            return false;
        };
        folder_names.reserve(f_count.min(4096));
        for _ in 0..f_count {
            let (Some(fid), Some(fname)) = (r.read_str(), r.read_str()) else {
                return false;
            };
            folder_names.insert(fid.to_owned(), fname.to_owned());
        }
        has_folder_names = !folder_names.is_empty();
        for pin in &mut pins {
            let (Some(desc), Some(reason)) = (r.read_str(), r.read_str()) else {
                return false;
            };
            pin.description = desc.to_owned();
            pin.issue_reason = reason.to_owned();
        }
    }

    for pin in &mut pins {
        let fname = folder_names
            .get(pin.layer_id.as_str())
            .map(|s| s.as_str())
            .unwrap_or("Folder");
        pin.search_blob = build_search_blob(
            &pin.name,
            &pin.description,
            &pin.issue_reason,
            pin.status_code,
            fname,
        );
    }

    let mut x_index: Vec<(f64, usize)> = pins
        .iter()
        .enumerate()
        .filter(|(_, p)| p.mx >= 0.0)
        .map(|(i, p)| (p.mx, i))
        .collect();
    x_index.sort_by(|a, b| a.0.total_cmp(&b.0));

    let mut guard = cache_lock().write().unwrap_or_else(|e| e.into_inner());
    *guard = Some(CachedGeoPins {
        version,
        pins,
        id_to_idx,
        x_index,
        folder_names,
        has_folder_names,
    });
    true
}


/// O(1) in-place delta update for 1..N edited pins in resident Rust RAM.
/// Preserves exact pin indices and bumps cached version without re-uploading 20,000 pins.
/// Wire: [u32 count] followed by count * ([str id][str layer_id][str name][u8 status_code][f64 lng][f64 lat])
pub fn patch_geo_pins(
    expected_old_version: i64,
    new_version: i64,
    expected_len: usize,
    payload: &[u8],
) -> bool {
    let mut r = BinReader::new(payload);
    let Some(count) = r.read_u32().map(|v| v as usize) else {
        return false;
    };
    let mut updates = Vec::with_capacity(count.min(4096));
    for _ in 0..count {
        let (Some(id), Some(layer_id), Some(name), Some(status_code), Some(lng), Some(lat)) = (
            r.read_str(),
            r.read_str(),
            r.read_str(),
            r.read_u8(),
            r.read_f64(),
            r.read_f64(),
        ) else {
            return false;
        };
        updates.push((id, layer_id, name, status_code, lng, lat));
    }
    let mut search_meta: Option<Vec<(&str, &str)>> = None;
    if r.consume_magic(b"W12S") {
        let mut meta = Vec::with_capacity(updates.len());
        for _ in 0..updates.len() {
            let (Some(desc), Some(reason)) = (r.read_str(), r.read_str()) else {
                return false;
            };
            meta.push((desc, reason));
        }
        search_meta = Some(meta);
    }

    let mut guard = cache_lock().write().unwrap_or_else(|e| e.into_inner());
    let Some(cached) = guard.as_mut() else {
        return false;
    };
    if cached.version != expected_old_version || cached.pins.len() != expected_len {
        return false;
    }

    // Verify all IDs exist before mutating to guarantee atomic update
    let mut resolved = Vec::with_capacity(updates.len());
    for (id, layer_id, name, status_code, lng, lat) in updates {
        let Some(&idx) = cached.id_to_idx.get(id) else {
            return false;
        };
        resolved.push((idx, layer_id, name, status_code, lng, lat));
    }

    let mut coords_changed = false;
    for (i, (idx, layer_id, name, status_code, lng, lat)) in resolved.into_iter().enumerate() {
        let pin = &mut cached.pins[idx];
        if pin.layer_id != layer_id {
            pin.layer_id.clear();
            pin.layer_id.push_str(layer_id);
        }
        if pin.name != name {
            pin.name.clear();
            pin.name.push_str(name);
        }
        pin.status_code = status_code;
        if let Some(ref meta) = search_meta {
            let (desc, reason) = meta[i];
            if pin.description != desc {
                pin.description.clear();
                pin.description.push_str(desc);
            }
            if pin.issue_reason != reason {
                pin.issue_reason.clear();
                pin.issue_reason.push_str(reason);
            }
        }
        let fname = cached
            .folder_names
            .get(pin.layer_id.as_str())
            .map(|s| s.as_str())
            .unwrap_or("Folder");
        pin.search_blob = build_search_blob(
            &pin.name,
            &pin.description,
            &pin.issue_reason,
            pin.status_code,
            fname,
        );
        if pin.lng != lng || pin.lat != lat {
            pin.lng = lng;
            pin.lat = lat;
            pin.coords_text = format_coords_text(lat, lng);
            let (mx, my) = if lng.is_finite() && lat.is_finite() {
                lng_lat_to_mercator_unit(lng, lat)
            } else {
                (-1.0, -1.0)
            };
            pin.mx = mx;
            pin.my = my;
            coords_changed = true;
        }
    }
    if coords_changed {
        cached.x_index = cached
            .pins
            .iter()
            .enumerate()
            .filter(|(_, p)| p.mx >= 0.0)
            .map(|(i, p)| (p.mx, i))
            .collect();
        cached.x_index.sort_by(|a, b| a.0.total_cmp(&b.0));
    }
    cached.version = new_version;
    true
}


pub fn clear_geo_pins() {
    let mut guard = cache_lock().write().unwrap_or_else(|e| e.into_inner());
    *guard = None;
}

#[inline]
fn point_in_geo_polygon(x: f64, y: f64, poly: &[(f64, f64)]) -> bool {
    let n = poly.len();
    if n < 3 { return false; }
    let mut inside = false;
    let mut j = n - 1;
    for i in 0..n {
        let (xi, yi) = poly[i];
        let (xj, yj) = poly[j];
        let intersect = ((yi > y) != (yj > y)) && (x < (xj - xi) * (y - yi) / (yj - yi + 1e-12) + xi);
        if intersect { inside = !inside; }
        j = i;
    }
    inside
}

pub fn filter_pins_in_polygon(version: i64, expected_len: usize, payload: &[u8]) -> Option<Vec<u8>> {
    let guard = cache_lock().read().unwrap_or_else(|e| e.into_inner());
    let cached = guard.as_ref()?;
    if cached.version != version || cached.pins.len() != expected_len {
        return None;
    }

    let mut r = BinReader::new(payload);
    let status_mask = r.read_u8()?;
    let hidden_count = r.read_u32()? as usize;
    let mut hidden_layers: HashSet<&str> = HashSet::with_capacity(hidden_count);
    for _ in 0..hidden_count { hidden_layers.insert(r.read_str()?); }
    let sent_count = r.read_u32()? as usize;
    let mut sent_ids: HashSet<&str> = HashSet::with_capacity(sent_count);
    for _ in 0..sent_count { sent_ids.insert(r.read_str()?); }

    let poly_len = r.read_u32()? as usize;
    if poly_len < 3 { return Some(0u32.to_le_bytes().to_vec()); }
    let mut poly = Vec::with_capacity(poly_len);
    let mut min_lng = f64::INFINITY;
    let mut max_lng = f64::NEG_INFINITY;
    let mut min_lat = f64::INFINITY;
    let mut max_lat = f64::NEG_INFINITY;
    for _ in 0..poly_len {
        let lng = r.read_f64()?;
        let lat = r.read_f64()?;
        if lng < min_lng { min_lng = lng; }
        if lng > max_lng { max_lng = lng; }
        if lat < min_lat { min_lat = lat; }
        if lat > max_lat { max_lat = lat; }
        poly.push((lng, lat));
    }

    let has_hidden = !hidden_layers.is_empty();
    let has_sent = !sent_ids.is_empty();
    let mut matched: Vec<u32> = Vec::new();

    let min_mx = ((min_lng + 180.0) / 360.0).clamp(0.0, 1.0);
    let max_mx = ((max_lng + 180.0) / 360.0).clamp(0.0, 1.0);
    let start_pos = cached.x_index.partition_point(|&(mx, _)| mx < min_mx);
    let end_pos = cached.x_index.partition_point(|&(mx, _)| mx <= max_mx);
    for &(_, i) in &cached.x_index[start_pos..end_pos] {
        let p = &cached.pins[i];
        if p.lng < min_lng || p.lng > max_lng || p.lat < min_lat || p.lat > max_lat { continue; }
        if has_hidden && hidden_layers.contains(p.layer_id.as_str()) { continue; }
        if has_sent && sent_ids.contains(p.id.as_str()) { continue; }
        let status_ok = match p.status_code {
            0 => (status_mask & 1) != 0,
            1 => (status_mask & 2) != 0,
            2 => (status_mask & 4) != 0,
            _ => false,
        };
        if !status_ok { continue; }
        if point_in_geo_polygon(p.lng, p.lat, &poly) {
            matched.push(i as u32);
        }
    }
    matched.sort_unstable();

    let mut out = Vec::with_capacity(4 + matched.len() * 4);
    out.extend_from_slice(&(matched.len() as u32).to_le_bytes());
    for idx in matched { out.extend_from_slice(&idx.to_le_bytes()); }
    Some(out)
}

/// Fast 2m stacked-pin lookup directly over resident Rust pin store.
/// Wire: [str target_id][f64 target_lat][f64 target_lng][f64 cell_size][u8 status_mask]
///       [u32 hidden_cnt][hidden...][u32 sent_cnt][sent...]
/// Returns: [u32 match_count][u32 indices sorted by pin.id...]
pub fn find_exact_stacked_pins(version: i64, expected_len: usize, payload: &[u8]) -> Option<Vec<u8>> {
    let guard = cache_lock().read().unwrap_or_else(|e| e.into_inner());
    let cached = guard.as_ref()?;
    if cached.version != version || cached.pins.len() != expected_len {
        return None;
    }

    let mut r = BinReader::new(payload);
    let target_id = r.read_str()?;
    let target_lat = r.read_f64()?;
    let target_lng = r.read_f64()?;
    let cell_size = r.read_f64()?;
    let status_mask = r.read_u8()?;
    let hidden_count = r.read_u32()? as usize;
    let mut hidden_layers: HashSet<&str> = HashSet::with_capacity(hidden_count);
    for _ in 0..hidden_count { hidden_layers.insert(r.read_str()?); }
    let sent_count = r.read_u32()? as usize;
    let mut sent_ids: HashSet<&str> = HashSet::with_capacity(sent_count);
    for _ in 0..sent_count { sent_ids.insert(r.read_str()?); }

    let has_hidden = !hidden_layers.is_empty();
    let has_sent = !sent_ids.is_empty();
    let mut stack: Vec<usize> = Vec::with_capacity(4);
    let mut contains_target = false;

    let (start_pos, end_pos) = if target_lng - cell_size >= -180.0 && target_lng + cell_size <= 180.0 {
        let min_mx = ((target_lng - cell_size + 180.0) / 360.0).clamp(0.0, 1.0);
        let max_mx = ((target_lng + cell_size + 180.0) / 360.0).clamp(0.0, 1.0);
        (
            cached.x_index.partition_point(|&(mx, _)| mx < min_mx),
            cached.x_index.partition_point(|&(mx, _)| mx <= max_mx),
        )
    } else {
        (0, cached.x_index.len())
    };
    for &(_, i) in &cached.x_index[start_pos..end_pos] {
        let p = &cached.pins[i];
        if (p.lat - target_lat).abs() > cell_size || (p.lng - target_lng).abs() > cell_size {
            continue;
        }
        if has_hidden && hidden_layers.contains(p.layer_id.as_str()) { continue; }
        if has_sent && sent_ids.contains(p.id.as_str()) { continue; }
        let status_ok = match p.status_code {
            0 => (status_mask & 1) != 0,
            1 => (status_mask & 2) != 0,
            2 => (status_mask & 4) != 0,
            _ => false,
        };
        if !status_ok { continue; }
        if haversine_meters(p.lat, p.lng, target_lat, target_lng) <= 2.0 {
            if p.id == target_id { contains_target = true; }
            stack.push(i);
        }
    }

    if !contains_target {
        return Some(0u32.to_le_bytes().to_vec());
    }
    if stack.len() > 1 {
        stack.sort_by(|&a, &b| cached.pins[a].id.cmp(&cached.pins[b].id));
    }

    let mut out = Vec::with_capacity(4 + stack.len() * 4);
    out.extend_from_slice(&(stack.len() as u32).to_le_bytes());
    for idx in stack { out.extend_from_slice(&(idx as u32).to_le_bytes()); }
    Some(out)
}


/// Wave 13: Finds the nearest matching pin in the resident `GEO_PINS_CACHE`.
/// Query wire:
///   [u8 status_mask (bit0=done, bit1=issue, bit2=pending)]
///   [f64 lat] [f64 lng]
///   [u32 hidden_count] [hidden_layer_ids...]
///   [u32 sent_count] [sent_pin_ids...]
/// Output wire (12 bytes):
///   [i32 best_idx (-1 if none)] [f64 best_dist_m]
pub fn find_nearest_pin(
    version: i64,
    expected_len: usize,
    query_payload: &[u8],
) -> Option<Vec<u8>> {
    let mut r = BinReader::new(query_payload);
    let status_mask = r.read_u8()?;
    let q_lat = r.read_f64()?;
    let q_lng = r.read_f64()?;
    if !q_lat.is_finite() || !q_lng.is_finite() {
        return None;
    }
    let hidden_count = r.read_u32()? as usize;
    let mut hidden_layers: HashSet<&str> = HashSet::with_capacity(hidden_count.min(4096));
    for _ in 0..hidden_count {
        hidden_layers.insert(r.read_str()?);
    }
    let sent_count = r.read_u32()? as usize;
    let mut sent_ids: HashSet<&str> = HashSet::with_capacity(sent_count.min(250_000));
    for _ in 0..sent_count {
        sent_ids.insert(r.read_str()?);
    }

    let guard = cache_lock().read().unwrap_or_else(|e| e.into_inner());
    let cached = guard.as_ref()?;
    if cached.version != version || cached.pins.len() != expected_len {
        return None;
    }

    let has_hidden = !hidden_layers.is_empty();
    let has_sent = !sent_ids.is_empty();
    let mut best_idx: i32 = -1;
    let mut best_dist: f64 = f64::INFINITY;

    let q_mx = ((q_lng + 180.0) / 360.0).clamp(0.0, 1.0);
    let center = cached.x_index.partition_point(|&(mx, _)| mx < q_mx);
    let can_prune_lng = q_lng.abs() < 130.0;
    let mut left = center;
    let mut right = center;
    let mut left_done = left == 0;
    let mut right_done = right >= cached.x_index.len();
    let q_cos = q_lat.to_radians().cos();
    let check_candidate = |idx: usize, best_dist: &mut f64, best_idx: &mut i32| {
        let p = &cached.pins[idx];
        if (status_mask & (1u8 << p.status_code.min(7))) == 0 { return; }
        if !p.lat.is_finite() || !p.lng.is_finite() { return; }
        if has_hidden && hidden_layers.contains(p.layer_id.as_str()) { return; }
        if has_sent && sent_ids.contains(p.id.as_str()) { return; }
        if best_dist.is_finite() && (p.lat - q_lat).abs() * 110_000.0 >= *best_dist { return; }
        let d = haversine_meters(q_lat, q_lng, p.lat, p.lng);
        if d < *best_dist {
            *best_dist = d;
            *best_idx = idx as i32;
        }
    };
    let lng_exceeds_best = |mx: f64, best_dist: f64| -> bool {
        if !can_prune_lng || !best_dist.is_finite() || best_dist >= 5_000_000.0 { return false; }
        let d_lon_deg = (mx - q_mx).abs() * 360.0;
        if d_lon_deg >= 180.0 { return false; }
        let max_lat_deg = (q_lat.abs() + best_dist / 110_000.0).min(90.0);
        let s = (q_cos * max_lat_deg.to_radians().cos()).max(0.0).sqrt() * (d_lon_deg.to_radians() * 0.5).sin();
        let min_d = 2.0 * EARTH_RADIUS_M * s.min(1.0).asin();
        min_d >= best_dist
    };
    while !left_done || !right_done {
        let take_left = match (left_done, right_done) {
            (false, true) => true,
            (true, false) => false,
            (false, false) => (q_mx - cached.x_index[left - 1].0) <= (cached.x_index[right].0 - q_mx),
            (true, true) => break,
        };
        if take_left {
            left -= 1;
            let (mx, idx) = cached.x_index[left];
            if lng_exceeds_best(mx, best_dist) {
                left_done = true;
            } else {
                check_candidate(idx, &mut best_dist, &mut best_idx);
                if left == 0 { left_done = true; }
            }
        } else {
            let (mx, idx) = cached.x_index[right];
            right += 1;
            if lng_exceeds_best(mx, best_dist) {
                right_done = true;
            } else {
                check_candidate(idx, &mut best_dist, &mut best_idx);
                if right >= cached.x_index.len() { right_done = true; }
            }
        }
    }

    let mut out = Vec::with_capacity(12);
    out.extend_from_slice(&best_idx.to_le_bytes());
    out.extend_from_slice(&(if best_idx >= 0 { best_dist } else { 0.0 }).to_le_bytes());
    Some(out)
}

/// Wave 13: Counts visible Done / Issue / Pending pins in a single pass over `GEO_PINS_CACHE`.
/// Filter wire:
///   [u32 hidden_count] [hidden_layer_ids...]
///   [u32 sent_count] [sent_pin_ids...]
/// Output wire (16 bytes):
///   [u32 total_visible] [u32 done] [u32 issue] [u32 pending]
pub fn count_visible_statuses(
    version: i64,
    expected_len: usize,
    filter_payload: &[u8],
) -> Option<Vec<u8>> {
    let mut r = BinReader::new(filter_payload);
    let hidden_count = r.read_u32()? as usize;
    let mut hidden_layers: HashSet<&str> = HashSet::with_capacity(hidden_count.min(4096));
    for _ in 0..hidden_count {
        hidden_layers.insert(r.read_str()?);
    }
    let sent_count = r.read_u32()? as usize;
    let mut sent_ids: HashSet<&str> = HashSet::with_capacity(sent_count.min(250_000));
    for _ in 0..sent_count {
        sent_ids.insert(r.read_str()?);
    }

    let guard = cache_lock().read().unwrap_or_else(|e| e.into_inner());
    let cached = guard.as_ref()?;
    if cached.version != version || cached.pins.len() != expected_len {
        return None;
    }

    let has_hidden = !hidden_layers.is_empty();
    let has_sent = !sent_ids.is_empty();
    let mut done: u32 = 0;
    let mut issue: u32 = 0;
    let mut pending: u32 = 0;

    for p in &cached.pins {
        if has_hidden && hidden_layers.contains(p.layer_id.as_str()) {
            continue;
        }
        if has_sent && sent_ids.contains(p.id.as_str()) {
            continue;
        }
        match p.status_code {
            0 => done += 1,
            1 => issue += 1,
            _ => pending += 1,
        }
    }
    let total = done + issue + pending;
    let mut out = Vec::with_capacity(16);
    out.extend_from_slice(&total.to_le_bytes());
    out.extend_from_slice(&done.to_le_bytes());
    out.extend_from_slice(&issue.to_le_bytes());
    out.extend_from_slice(&pending.to_le_bytes());
    Some(out)
}

/// Bounding box of the resident pins (optionally one folder) for "zoom to all".
/// Tracks are not kept in Rust: with tracks, `None` lets Kotlin include them.
/// Out: [u32 count][f64 min_lat][f64 min_lng][f64 max_lat][f64 max_lng].
pub fn compute_resident_bounds(
    version: i64,
    pins_len: usize,
    tracks_len: usize,
    layer_filter: &str,
) -> Option<[u8; 36]> {
    if tracks_len > 0 {
        return None;
    }
    let mut min_lat = f64::INFINITY;
    let mut max_lat = f64::NEG_INFINITY;
    let mut min_lng = f64::INFINITY;
    let mut max_lng = f64::NEG_INFINITY;
    let mut count = 0_u32;

    if pins_len > 0 {
        let guard = cache_lock().read().unwrap_or_else(|e| e.into_inner());
        let cached = guard.as_ref()?;
        if cached.version != version || cached.pins.len() != pins_len {
            return None;
        }
        for p in &cached.pins {
            if !layer_filter.is_empty() && p.layer_id != layer_filter {
                continue;
            }
            if p.lat.is_finite()
                && p.lng.is_finite()
                && (-90.0..=90.0).contains(&p.lat)
                && (-180.0..=180.0).contains(&p.lng)
            {
                if p.lat < min_lat { min_lat = p.lat; }
                if p.lat > max_lat { max_lat = p.lat; }
                if p.lng < min_lng { min_lng = p.lng; }
                if p.lng > max_lng { max_lng = p.lng; }
                count = count.saturating_add(1);
            }
        }
    }

    let mut out = [0u8; 36];
    out[0..4].copy_from_slice(&count.to_le_bytes());
    if count > 0 {
        out[4..12].copy_from_slice(&min_lat.to_le_bytes());
        out[12..20].copy_from_slice(&min_lng.to_le_bytes());
        out[20..28].copy_from_slice(&max_lat.to_le_bytes());
        out[28..36].copy_from_slice(&max_lng.to_le_bytes());
    }
    Some(out)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn put_str(buf: &mut Vec<u8>, s: &str) {
        buf.extend_from_slice(&(s.len() as u32).to_le_bytes());
        buf.extend_from_slice(s.as_bytes());
    }

    fn put_pin(buf: &mut Vec<u8>, id: &str, name: &str, status: u8, lng: f64, lat: f64) {
        put_str(buf, id);
        put_str(buf, "layerA");
        put_str(buf, name);
        buf.push(status);
        buf.extend_from_slice(&lng.to_le_bytes());
        buf.extend_from_slice(&lat.to_le_bytes());
    }

    fn load_header(count: u32) -> Vec<u8> {
        let mut load = Vec::new();
        put_str(&mut load, "pin-done");
        put_str(&mut load, "pin-issue");
        put_str(&mut load, "pin-pending");
        load.extend_from_slice(&count.to_le_bytes());
        load
    }

    #[test]
    fn lasso_and_bounds_over_resident_pins() {
        let _guard = TEST_CACHE_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let mut load = load_header(3);
        put_pin(&mut load, "p1", "هەولێر", 2, 43.89, 36.74);
        put_pin(&mut load, "p2", "Pole A", 0, 43.90, 36.75);
        put_pin(&mut load, "p3", "Zakho", 1, 42.68, 37.14);
        assert!(load_geo_pins(11, &load));

        let mut lasso = Vec::new();
        lasso.push(0b111u8);
        lasso.extend_from_slice(&0u32.to_le_bytes());
        lasso.extend_from_slice(&0u32.to_le_bytes());
        lasso.extend_from_slice(&4u32.to_le_bytes());
        for (lng, lat) in [(43.885_f64, 36.735_f64), (43.895_f64, 36.735_f64), (43.895_f64, 36.745_f64), (43.885_f64, 36.745_f64)] {
            lasso.extend_from_slice(&lng.to_le_bytes());
            lasso.extend_from_slice(&lat.to_le_bytes());
        }
        let hit = filter_pins_in_polygon(11, 3, &lasso).unwrap();
        assert_eq!(u32::from_le_bytes(hit[0..4].try_into().unwrap()), 1);
        assert_eq!(u32::from_le_bytes(hit[4..8].try_into().unwrap()), 0);

        let b = compute_resident_bounds(11, 3, 0, "").unwrap();
        assert_eq!(u32::from_le_bytes(b[0..4].try_into().unwrap()), 3);
        assert_eq!(f64::from_le_bytes(b[4..12].try_into().unwrap()), 36.74);
        assert_eq!(f64::from_le_bytes(b[28..36].try_into().unwrap()), 43.90);
        // With tracks, Kotlin computes the bounds.
        assert!(compute_resident_bounds(11, 3, 2, "").is_none());

        clear_geo_pins();
    }

    #[test]
    fn patches_single_pin_in_place_and_bumps_version() {
        let _guard = TEST_CACHE_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        let mut load = load_header(2);
        put_pin(&mut load, "p1", "Meter 1", 2, 43.89, 36.74);
        put_pin(&mut load, "p2", "Meter 2", 2, 43.90, 36.75);
        assert!(load_geo_pins(100, &load));

        // Patch only p1 -> Done (0) and bump version 100 -> 101
        let mut delta = Vec::new();
        delta.extend_from_slice(&1u32.to_le_bytes());
        put_pin(&mut delta, "p1", "Meter 1", 0, 43.89, 36.74);

        assert!(patch_geo_pins(100, 101, 2, &delta));
        assert!(!patch_geo_pins(100, 102, 2, &delta)); // stale old version must reject

        {
            let guard = cache_lock().read().unwrap();
            let cached = guard.as_ref().unwrap();
            assert_eq!(cached.version, 101);
            assert_eq!(cached.pins[cached.id_to_idx["p1"]].status_code, 0);
            assert_eq!(cached.pins[cached.id_to_idx["p2"]].status_code, 2);
        }
        clear_geo_pins();
    }
}
