//! Vertex data for the map's GPU pin layer (Kotlin `VtmGpuPinLayer`).
//!
//! Kotlin hands over the visible pins once per data change (`set_pins`); on every change of
//! map bearing (15° steps) `build_vertices` re-sorts them from the top of the screen to the
//! bottom and writes the quads straight into the layer's reusable direct buffer, so turning
//! the map allocates nothing on the Java side.
//!
//! Per pin: 6 vertices x (relX, relY, cornerX, cornerY, slot), relative to the first pin in
//! Web-Mercator units (0..1), the same layout the layer's shader reads.

use std::sync::{Mutex, OnceLock};

pub const VERTICES_PER_PIN: usize = 6;
pub const FLOATS_PER_VERTEX: usize = 5;
pub const FLOATS_PER_PIN: usize = VERTICES_PER_PIN * FLOATS_PER_VERTEX;

/// Two triangles covering the unit square; corner (0,0) is bottom-left.
const QUAD_CORNERS: [f32; 12] = [0.0, 0.0, 1.0, 0.0, 1.0, 1.0, 0.0, 0.0, 1.0, 1.0, 0.0, 1.0];

struct RenderPins {
    anchor_x: f64,
    anchor_y: f64,
    rel: Vec<(f32, f32)>,
    slots: Vec<u8>,
    /// Reused between builds.
    order: Vec<(f32, u32)>,
}

static STORE: OnceLock<Mutex<Option<RenderPins>>> = OnceLock::new();

fn store() -> &'static Mutex<Option<RenderPins>> {
    STORE.get_or_init(|| Mutex::new(None))
}

#[inline]
fn mercator(lng: f64, lat: f64) -> (f64, f64) {
    let x = (lng + 180.0) / 360.0;
    let s = lat.clamp(-85.051_128_78, 85.051_128_78).to_radians().sin();
    let y = 0.5 - ((1.0 + s) / (1.0 - s)).ln() / (4.0 * std::f64::consts::PI);
    (x, y)
}

/// Stores the pins to draw; `slots`: 0 Done, 1 Issue, 2 Pending. Returns the pin count.
pub fn set_pins(lat: &[f64], lng: &[f64], slots: &[u8]) -> usize {
    let n = lat.len().min(lng.len()).min(slots.len());
    let mut guard = match store().lock() {
        Ok(g) => g,
        Err(e) => e.into_inner(),
    };
    if n == 0 {
        *guard = None;
        return 0;
    }
    let (ax, ay) = mercator(lng[0], lat[0]);
    let mut rel = Vec::with_capacity(n);
    for i in 0..n {
        let (x, y) = mercator(lng[i], lat[i]);
        rel.push(((x - ax) as f32, (y - ay) as f32));
    }
    let order = match guard.take() {
        Some(old) => {
            let mut o = old.order;
            o.clear();
            o.reserve(n);
            o
        }
        None => Vec::with_capacity(n),
    };
    *guard = Some(RenderPins { anchor_x: ax, anchor_y: ay, rel, slots: slots[..n].to_vec(), order });
    n
}

/// Anchor (Web-Mercator x, y) of the stored pins.
pub fn anchor() -> Option<(f64, f64)> {
    let guard = store().lock().ok()?;
    guard.as_ref().map(|p| (p.anchor_x, p.anchor_y))
}

pub fn clear() {
    if let Ok(mut g) = store().lock() {
        *g = None;
    }
}

/// Writes the quads of all stored pins into `out`, ordered top of the screen first for a map
/// turned by `bearing_deg` (VTM bearing), so pins lower on screen are drawn on top.
/// Returns the number of pins written, or `None` if `out` is too small.
pub fn build_vertices(bearing_deg: f32, out: &mut [f32]) -> Option<usize> {
    let mut guard = match store().lock() {
        Ok(g) => g,
        Err(e) => e.into_inner(),
    };
    let pins = match guard.as_mut() {
        Some(p) => p,
        None => return Some(0),
    };
    let n = pins.rel.len();
    if out.len() < n * FLOATS_PER_PIN {
        return None;
    }
    let rad = (bearing_deg as f64).to_radians();
    let (sin_b, cos_b) = (rad.sin() as f32, rad.cos() as f32);
    pins.order.clear();
    for (i, &(x, y)) in pins.rel.iter().enumerate() {
        // Distance down the screen (Mercator y grows southwards).
        pins.order.push((y * cos_b + x * sin_b, i as u32));
    }
    pins.order.sort_unstable_by(|a, b| a.0.total_cmp(&b.0).then(a.1.cmp(&b.1)));

    let mut j = 0;
    for &(_, i) in &pins.order {
        let (rx, ry) = pins.rel[i as usize];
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
    Some(n)
}

#[cfg(test)]
mod tests {
    use super::*;

    static TEST_LOCK: Mutex<()> = Mutex::new(());

    #[test]
    fn orders_top_of_screen_first_and_turns_with_the_map() {
        let _g = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        // a: north-west, b: south-east, c: north-east
        let lat = [36.90, 36.80, 36.90];
        let lng = [42.90, 43.00, 43.00];
        let slots = [0u8, 1, 2];
        assert_eq!(set_pins(&lat, &lng, &slots), 3);
        let mut out = vec![0f32; 3 * FLOATS_PER_PIN];

        // North up: the two northern pins first, the southern one last (on top).
        assert_eq!(build_vertices(0.0, &mut out), Some(3));
        assert_eq!(out[2 * FLOATS_PER_PIN + 4], 1.0); // b drawn last
        // Corners of the first quad.
        assert_eq!(&out[2..4], &[0.0, 0.0]);
        assert_eq!(&out[7..9], &[1.0, 0.0]);

        // South up (bearing 180): b is at the top now, so it is drawn first.
        assert_eq!(build_vertices(180.0, &mut out), Some(3));
        assert_eq!(out[4], 1.0);

        // Buffer too small is refused.
        let mut small = vec![0f32; FLOATS_PER_PIN];
        assert_eq!(build_vertices(0.0, &mut small), None);
        clear();
        assert_eq!(build_vertices(0.0, &mut small), Some(0));
    }

    #[test]
    fn positions_are_relative_to_the_first_pin() {
        let _g = TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        set_pins(&[36.0, 36.0], &[42.0, 42.5], &[2, 2]);
        let (ax, ay) = anchor().unwrap();
        let (x2, y2) = mercator(42.5, 36.0);
        let mut out = vec![0f32; 2 * FLOATS_PER_PIN];
        build_vertices(0.0, &mut out).unwrap();
        // Same row: first pin's quad keeps its relative x of 0.
        let xs: Vec<f32> = vec![out[0], out[FLOATS_PER_PIN]];
        assert!(xs.contains(&0.0));
        assert!(xs.iter().any(|&x| (x as f64 - (x2 - ax)).abs() < 1e-7));
        assert!((y2 - ay).abs() < 1e-12);
        clear();
    }
}
