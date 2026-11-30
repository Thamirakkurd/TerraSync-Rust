//! Pins of the map's GPU pin layer (Kotlin `VtmGpuPinLayer`): draw order, pin taps and the
//! choice of pin-name labels.
//!
//! Kotlin hands over the visible pins once per data change (`set_pins`), tagged with the
//! number of its list (`generation`). Then:
//! - `build_vertices` re-sorts them from the top of the screen to the bottom on every change of
//!   map bearing (15° steps) and writes the quads straight into the layer's reusable direct
//!   buffer, so turning the map allocates nothing on the Java side;
//! - `hit_test` finds the pin under a tap;
//! - `label_candidates` lists the named pins inside the view, nearest to its centre first.
//!
//! The two queries answer only for the list Kotlin asks about (same generation), so a returned
//! index always points into the list Kotlin holds. While a newer list is still being stored
//! they report [`Stale`] and Kotlin scans its own list instead.
//!
//! Per pin: 6 vertices x (relX, relY, cornerX, cornerY, slot), relative to the first pin in
//! Web-Mercator units (0..1), the same layout the layer's shader reads.

use std::sync::{Mutex, MutexGuard, OnceLock};

pub const VERTICES_PER_PIN: usize = 6;
pub const FLOATS_PER_VERTEX: usize = 5;
pub const FLOATS_PER_PIN: usize = VERTICES_PER_PIN * FLOATS_PER_VERTEX;

/// Two triangles covering the unit square; corner (0,0) is bottom-left.
const QUAD_CORNERS: [f32; 12] = [0.0, 0.0, 1.0, 0.0, 1.0, 1.0, 0.0, 0.0, 1.0, 1.0, 0.0, 1.0];

/// Same sphere as Kotlin `RoutingEngine.haversineMeters`.
const EARTH_RADIUS_M: f64 = 6_371_000.0;

/// The stored pins belong to another list than the one asked about.
#[derive(Debug, PartialEq, Eq)]
pub struct Stale;

struct RenderPins {
    generation: i32,
    anchor_x: f64,
    anchor_y: f64,
    lat: Vec<f64>,
    lng: Vec<f64>,
    /// Web-Mercator position (0..1, y grows southwards).
    merc: Vec<(f64, f64)>,
    slots: Vec<u8>,
    named: Vec<bool>,
    /// Indices of the pins with finite coordinates, by latitude, and their latitudes in the
    /// same order: box searches start with a binary search instead of a full scan.
    by_lat: Vec<u32>,
    lat_sorted: Vec<f64>,
    /// Reused between builds.
    order: Vec<(f32, u32)>,
}

static STORE: OnceLock<Mutex<Option<RenderPins>>> = OnceLock::new();

fn lock() -> MutexGuard<'static, Option<RenderPins>> {
    let m = STORE.get_or_init(|| Mutex::new(None));
    match m.lock() {
        Ok(g) => g,
        Err(e) => e.into_inner(),
    }
}

#[inline]
fn mercator(lng: f64, lat: f64) -> (f64, f64) {
    let x = (lng + 180.0) / 360.0;
    let s = lat.clamp(-85.051_128_78, 85.051_128_78).to_radians().sin();
    let y = 0.5 - ((1.0 + s) / (1.0 - s)).ln() / (4.0 * std::f64::consts::PI);
    (x, y)
}

/// Great-circle distance, written exactly like the Kotlin one so both pick the same pin.
fn haversine_m(lat1: f64, lon1: f64, lat2: f64, lon2: f64) -> f64 {
    let d_lat = (lat2 - lat1).to_radians();
    let d_lon = (lon2 - lon1).to_radians();
    let s_lat = (d_lat / 2.0).sin();
    let s_lon = (d_lon / 2.0).sin();
    let a = (s_lat * s_lat + lat1.to_radians().cos() * lat2.to_radians().cos() * s_lon * s_lon).clamp(0.0, 1.0);
    2.0 * EARTH_RADIUS_M * a.sqrt().atan2((1.0 - a).sqrt())
}

/// Stores the pins to draw for Kotlin's list number `generation`. `slots`: 0 Done, 1 Issue,
/// 2 Pending; `named`: 1 when the pin has a name to label. Returns the pin count.
pub fn set_pins(generation: i32, lat: &[f64], lng: &[f64], slots: &[u8], named: &[u8]) -> usize {
    let n = lat.len().min(lng.len()).min(slots.len()).min(named.len());
    let mut guard = lock();
    if n == 0 {
        *guard = None;
        return 0;
    }
    let lat = &lat[..n];
    let lng = &lng[..n];
    let merc: Vec<(f64, f64)> = (0..n).map(|i| mercator(lng[i], lat[i])).collect();
    let (anchor_x, anchor_y) = merc[0];

    let mut by_lat: Vec<u32> = (0..n as u32)
        .filter(|&i| lat[i as usize].is_finite() && lng[i as usize].is_finite())
        .collect();
    by_lat.sort_unstable_by(|&a, &b| lat[a as usize].total_cmp(&lat[b as usize]).then(a.cmp(&b)));
    let lat_sorted: Vec<f64> = by_lat.iter().map(|&i| lat[i as usize]).collect();

    let order = match guard.take() {
        Some(old) => {
            let mut o = old.order;
            o.clear();
            o.reserve(n);
            o
        }
        None => Vec::with_capacity(n),
    };
    *guard = Some(RenderPins {
        generation,
        anchor_x,
        anchor_y,
        lat: lat.to_vec(),
        lng: lng.to_vec(),
        merc,
        slots: slots[..n].to_vec(),
        named: named[..n].iter().map(|&b| b != 0).collect(),
        by_lat,
        lat_sorted,
        order,
    });
    n
}

/// Anchor (Web-Mercator x, y) of the stored pins.
pub fn anchor() -> Option<(f64, f64)> {
    lock().as_ref().map(|p| (p.anchor_x, p.anchor_y))
}

pub fn clear() {
    *lock() = None;
}

/// Writes the quads of all stored pins into `out`, ordered top of the screen first for a map
/// turned by `bearing_deg` (VTM bearing), so pins lower on screen are drawn on top.
///
/// `cull_cell` > 0 (Web-Mercator size of about one screen pixel; a test setting for far-out
/// dots): of the pins falling in the same cell only the one drawn last, the visible one, is
/// written; the others would be painted and then covered.
/// Returns the number of pins written, or `None` if `out` is too small.
pub fn build_vertices(bearing_deg: f32, cull_cell: f64, out: &mut [f32]) -> Option<usize> {
    let mut guard = lock();
    let pins = match guard.as_mut() {
        Some(p) => p,
        None => return Some(0),
    };
    let n = pins.merc.len();
    if out.len() < n * FLOATS_PER_PIN {
        return None;
    }
    let (ax, ay) = (pins.anchor_x, pins.anchor_y);
    let rad = (bearing_deg as f64).to_radians();
    let (sin_b, cos_b) = (rad.sin() as f32, rad.cos() as f32);
    pins.order.clear();
    for (i, &(x, y)) in pins.merc.iter().enumerate() {
        let (rx, ry) = ((x - ax) as f32, (y - ay) as f32);
        // Distance down the screen (Mercator y grows southwards).
        pins.order.push((ry * cos_b + rx * sin_b, i as u32));
    }
    pins.order.sort_unstable_by(|a, b| a.0.total_cmp(&b.0).then(a.1.cmp(&b.1)));

    if cull_cell > 0.0 && cull_cell.is_finite() {
        // From the top-most drawn (last) backwards: the first pin seen in a cell stays.
        let mut taken = std::collections::HashSet::with_capacity(pins.order.len());
        let mut kept: Vec<(f32, u32)> = Vec::with_capacity(pins.order.len());
        for &(key, i) in pins.order.iter().rev() {
            let (x, y) = pins.merc[i as usize];
            let cell = ((x / cull_cell).floor() as i64, (y / cull_cell).floor() as i64);
            if taken.insert(cell) {
                kept.push((key, i));
            }
        }
        kept.reverse();
        pins.order = kept;
    }

    let mut j = 0;
    for &(_, i) in &pins.order {
        let (x, y) = pins.merc[i as usize];
        let (rx, ry) = ((x - ax) as f32, (y - ay) as f32);
        let slot = pins.slots[i as usize] as f32;
        for c in 0..VERTICES_PER_PIN {
            out[j] = rx;
            out[j + 1] = ry;
            out[j + 2] = QUAD_CORNERS[c * 2];
            out[j + 3] = QUAD_CORNERS[c * 2 + 1];
            out[j + 4] = slot;
            j += FLOATS_PER_VERTEX;
        }
    }
    Some(pins.order.len())
}

/// Positions in `by_lat` of the pins with `lo <= lat <= hi`.
fn lat_range(pins: &RenderPins, lo: f64, hi: f64) -> std::ops::Range<usize> {
    let a = pins.lat_sorted.partition_point(|&v| v < lo);
    let b = pins.lat_sorted.partition_point(|&v| v <= hi);
    a..b.max(a)
}

/// The pin under a tap at `lat`/`lng`: the nearest one within `radius_m`, the later one in the
/// list on a tie, after the same lat/lng box test as the Kotlin scan it replaces.
pub fn hit_test(generation: i32, lat: f64, lng: f64, radius_m: f64) -> Result<Option<usize>, Stale> {
    let guard = lock();
    let pins = match guard.as_ref() {
        Some(p) if p.generation == generation => p,
        _ => return Err(Stale),
    };
    if !(lat.is_finite() && lng.is_finite() && radius_m.is_finite()) {
        return Ok(None);
    }
    let lat_tol = radius_m / 110_540.0;
    let lng_tol = radius_m / (111_320.0 * lat.to_radians().cos().max(0.2));
    // A little wider than the box; the exact test below decides.
    let pad = lat_tol.abs() * 1e-6 + 1e-9;
    let mut best: Option<(f64, usize)> = None;
    for &k in &pins.by_lat[lat_range(pins, lat - lat_tol - pad, lat + lat_tol + pad)] {
        let i = k as usize;
        let (plat, plng) = (pins.lat[i], pins.lng[i]);
        if (plat - lat).abs() > lat_tol || (plng - lng).abs() > lng_tol {
            continue;
        }
        let d = haversine_m(plat, plng, lat, lng);
        if !(d <= radius_m) {
            continue;
        }
        let better = match best {
            None => true,
            Some((bd, bi)) => d < bd || (d == bd && i > bi),
        };
        if better {
            best = Some((d, i));
        }
    }
    Ok(best.map(|(_, i)| i))
}

/// Named pins inside the lat/lng box (bounds included), nearest to the centre point first
/// (Web-Mercator distance: on a flat map the same order as on screen), list order on a tie.
pub fn label_candidates(
    generation: i32,
    min_lat: f64,
    max_lat: f64,
    min_lng: f64,
    max_lng: f64,
    center_lat: f64,
    center_lng: f64,
) -> Result<Vec<u32>, Stale> {
    let guard = lock();
    let pins = match guard.as_ref() {
        Some(p) if p.generation == generation => p,
        _ => return Err(Stale),
    };
    let finite = [min_lat, max_lat, min_lng, max_lng, center_lat, center_lng].iter().all(|v| v.is_finite());
    if !finite || min_lat > max_lat || min_lng > max_lng {
        return Ok(Vec::new());
    }
    let (cx, cy) = mercator(center_lng, center_lat);
    let mut found: Vec<(f64, u32)> = Vec::new();
    for &k in &pins.by_lat[lat_range(pins, min_lat, max_lat)] {
        let i = k as usize;
        if !pins.named[i] {
            continue;
        }
        let g = pins.lng[i];
        if g < min_lng || g > max_lng {
            continue;
        }
        let (x, y) = pins.merc[i];
        let (dx, dy) = (x - cx, y - cy);
        found.push((dx * dx + dy * dy, k));
    }
    found.sort_unstable_by(|a, b| a.0.total_cmp(&b.0).then(a.1.cmp(&b.1)));
    Ok(found.into_iter().map(|(_, k)| k).collect())
}

#[cfg(test)]
mod tests {
    use super::*;

    static TEST_LOCK: Mutex<()> = Mutex::new(());

    fn guard() -> MutexGuard<'static, ()> {
        TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner())
    }

    #[test]
    fn orders_top_of_screen_first_and_turns_with_the_map() {
        let _g = guard();
        // a: north-west, b: south-east, c: north-east
        let lat = [36.90, 36.80, 36.90];
        let lng = [42.90, 43.00, 43.00];
        let slots = [0u8, 1, 2];
        assert_eq!(set_pins(1, &lat, &lng, &slots, &[1, 1, 1]), 3);
        let mut out = vec![0f32; 3 * FLOATS_PER_PIN];

        // North up: the two northern pins first, the southern one last (on top).
        assert_eq!(build_vertices(0.0, 0.0, &mut out), Some(3));
        assert_eq!(out[2 * FLOATS_PER_PIN + 4], 1.0); // b drawn last
        // Corners of the first quad.
        assert_eq!(&out[2..4], &[0.0, 0.0]);
        assert_eq!(&out[7..9], &[1.0, 0.0]);

        // South up (bearing 180): b is at the top now, so it is drawn first.
        assert_eq!(build_vertices(180.0, 0.0, &mut out), Some(3));
        assert_eq!(out[4], 1.0);

        // Buffer too small is refused.
        let mut small = vec![0f32; FLOATS_PER_PIN];
        assert_eq!(build_vertices(0.0, 0.0, &mut small), None);
        clear();
        assert_eq!(build_vertices(0.0, 0.0, &mut small), Some(0));
    }

    #[test]
    fn positions_are_relative_to_the_first_pin() {
        let _g = guard();
        set_pins(1, &[36.0, 36.0], &[42.0, 42.5], &[2, 2], &[0, 0]);
        let (ax, ay) = anchor().unwrap();
        let (x2, y2) = mercator(42.5, 36.0);
        let mut out = vec![0f32; 2 * FLOATS_PER_PIN];
        build_vertices(0.0, 0.0, &mut out).unwrap();
        // Same row: first pin's quad keeps its relative x of 0.
        let xs: Vec<f32> = vec![out[0], out[FLOATS_PER_PIN]];
        assert!(xs.contains(&0.0));
        assert!(xs.iter().any(|&x| (x as f64 - (x2 - ax)).abs() < 1e-7));
        assert!((y2 - ay).abs() < 1e-12);
        clear();
    }

    /// The Kotlin scan this replaces (VtmGpuPinLayer.hitTest before Rust).
    fn kotlin_hit(lat: &[f64], lng: &[f64], tlat: f64, tlng: f64, radius: f64) -> Option<usize> {
        let lat_tol = radius / 110_540.0;
        let lng_tol = radius / (111_320.0 * tlat.to_radians().cos().max(0.2));
        let mut best = None;
        let mut best_d = radius;
        for i in 0..lat.len() {
            if (lat[i] - tlat).abs() > lat_tol || (lng[i] - tlng).abs() > lng_tol {
                continue;
            }
            let d = haversine_m(lat[i], lng[i], tlat, tlng);
            if d <= best_d {
                best_d = d;
                best = Some(i);
            }
        }
        best
    }

    /// Small deterministic generator (no crates in the standalone test build).
    struct Lcg(u64);
    impl Lcg {
        fn next(&mut self) -> f64 {
            self.0 = self.0.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407);
            (self.0 >> 11) as f64 / (1u64 << 53) as f64
        }
    }

    #[test]
    fn hit_test_matches_the_kotlin_scan() {
        let _g = guard();
        let mut r = Lcg(7);
        let n = 3000;
        let mut lat = Vec::with_capacity(n);
        let mut lng = Vec::with_capacity(n);
        for i in 0..n {
            if i % 10 == 9 {
                // Stacked pins: same spot as the previous one.
                lat.push(lat[i - 1]);
                lng.push(lng[i - 1]);
            } else {
                lat.push(36.86 + r.next() * 0.02);
                lng.push(42.98 + r.next() * 0.02);
            }
        }
        lat.push(f64::NAN);
        lng.push(42.99);
        let slots = vec![2u8; lat.len()];
        let named = vec![1u8; lat.len()];
        set_pins(5, &lat, &lng, &slots, &named);
        for _ in 0..2000 {
            let tlat = 36.855 + r.next() * 0.03;
            let tlng = 42.975 + r.next() * 0.03;
            let radius = 12.0 + r.next() * 60.0;
            assert_eq!(hit_test(5, tlat, tlng, radius), Ok(kotlin_hit(&lat, &lng, tlat, tlng, radius)));
        }
        // A tap right on a stacked pair picks the later pin of the two.
        assert_eq!(hit_test(5, lat[9], lng[9], 20.0), Ok(Some(9)));
        // Another list number: not answered.
        assert_eq!(hit_test(6, lat[0], lng[0], 20.0), Err(Stale));
        clear();
        assert_eq!(hit_test(5, lat[0], lng[0], 20.0), Err(Stale));
    }

    #[test]
    fn hidden_dots_skipped_only_when_asked() {
        let _g = guard();
        // 0 and 1 on the same spot, 2 a little apart (south, so drawn after them).
        let lat = [36.86900, 36.86900, 36.86000];
        let lng = [42.99000, 42.99000, 42.99000];
        set_pins(3, &lat, &lng, &[2, 1, 0], &[0, 0, 0]);
        let mut out = vec![0f32; 3 * FLOATS_PER_PIN];
        assert_eq!(build_vertices(0.0, 0.0, &mut out), Some(3));
        // Cells about one pixel wide at zoom 10 (512 px tiles): 0 and 1 share one, 2 doesn't.
        let cell = 1.0 / (512.0 * 1024.0);
        assert_eq!(build_vertices(0.0, cell, &mut out), Some(2));
        // The kept one of the pair is the one drawn last (on top): pin 1, slot 1.
        assert_eq!(out[4], 1.0);
        assert_eq!(out[FLOATS_PER_PIN + 4], 0.0);
        // Back to everything.
        assert_eq!(build_vertices(0.0, 0.0, &mut out), Some(3));
        clear();
    }

    #[test]
    fn label_candidates_are_named_pins_in_the_box_nearest_first() {
        let _g = guard();
        let lat = [36.870, 36.871, 36.875, 36.869, 36.900, 36.870];
        let lng = [42.990, 42.991, 42.995, 42.989, 42.990, 42.990];
        let named = [1u8, 1, 1, 0, 1, 1];
        set_pins(9, &lat, &lng, &[2; 6], &named);
        let got = label_candidates(9, 36.865, 36.880, 42.985, 43.000, 36.870, 42.990).unwrap();
        // 3 has no name, 4 is outside; 0 and 5 sit on the centre (list order), then 1, then 2.
        assert_eq!(got, vec![0, 5, 1, 2]);
        // Bounds are inclusive.
        let edge = label_candidates(9, 36.875, 36.875, 42.995, 42.995, 36.875, 42.995).unwrap();
        assert_eq!(edge, vec![2]);
        assert_eq!(label_candidates(9, 37.0, 36.0, 42.0, 43.0, 36.5, 42.5), Ok(vec![]));
        assert_eq!(label_candidates(8, 36.0, 37.0, 42.0, 43.0, 36.5, 42.5), Err(Stale));
        clear();
    }
}
