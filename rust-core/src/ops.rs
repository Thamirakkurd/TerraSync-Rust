use std::collections::HashMap;

const EARTH_RADIUS_M: f64 = 6_371_000.0;

#[inline]
fn haversine_m(lat1: f64, lng1: f64, lat2: f64, lng2: f64) -> f64 {
    let d_lat = (lat2 - lat1).to_radians();
    let d_lng = (lng2 - lng1).to_radians();
    let s1 = (d_lat * 0.5).sin();
    let s2 = (d_lng * 0.5).sin();
    let a = s1 * s1 + lat1.to_radians().cos() * lat2.to_radians().cos() * s2 * s2;
    let c = 2.0 * a.clamp(0.0, 1.0).sqrt().atan2((1.0 - a).max(0.0).sqrt());
    EARTH_RADIUS_M * c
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
        let s = self.buf.get(self.pos..self.pos + 4)?;
        self.pos += 4;
        Some(u32::from_le_bytes(s.try_into().ok()?))
    }
    fn read_i64(&mut self) -> Option<i64> {
        let s = self.buf.get(self.pos..self.pos + 8)?;
        self.pos += 8;
        Some(i64::from_le_bytes(s.try_into().ok()?))
    }
    fn read_f64(&mut self) -> Option<f64> {
        let s = self.buf.get(self.pos..self.pos + 8)?;
        self.pos += 8;
        Some(f64::from_le_bytes(s.try_into().ok()?))
    }
    fn read_str(&mut self) -> Option<&'a str> {
        let len = self.read_u32()? as usize;
        let s = self.buf.get(self.pos..self.pos + len)?;
        self.pos += len;
        std::str::from_utf8(s).ok()
    }
}

fn write_str(out: &mut Vec<u8>, s: &str) {
    let b = s.as_bytes();
    out.extend_from_slice(&(b.len() as u32).to_le_bytes());
    out.extend_from_slice(b);
}

// ---------------------------------------------------------------------------
// 1. Multi-Stop Route Optimizer (Nearest-Neighbor + 2-Opt)
//    Input:  [f64 start_lat][f64 start_lng][u32 count]([f64 lat][f64 lng])*
//    Output: [f64 total_dist_m][u32 count]([u32 orig_idx])*
// ---------------------------------------------------------------------------
pub fn optimize_route_order(payload: &[u8]) -> Option<Vec<u8>> {
    let mut r = BinReader::new(payload);
    let start_lat = r.read_f64()?;
    let start_lng = r.read_f64()?;
    let count = r.read_u32()? as usize;
    if count == 0 || count > 500 {
        let mut out = Vec::with_capacity(12);
        out.extend_from_slice(&0.0f64.to_le_bytes());
        out.extend_from_slice(&0u32.to_le_bytes());
        return Some(out);
    }

    let mut pts = Vec::with_capacity(count);
    for _ in 0..count {
        pts.push((r.read_f64()?, r.read_f64()?));
    }

    // Precompute start distances & pairwise matrix
    let mut start_d = vec![0.0f64; count];
    for i in 0..count {
        start_d[i] = haversine_m(start_lat, start_lng, pts[i].0, pts[i].1);
    }
    let mut dist = vec![0.0f64; count * count];
    for i in 0..count {
        for j in (i + 1)..count {
            let d = haversine_m(pts[i].0, pts[i].1, pts[j].0, pts[j].1);
            dist[i * count + j] = d;
            dist[j * count + i] = d;
        }
    }

    // Nearest-neighbor seed
    let mut visited = vec![false; count];
    let mut order = Vec::with_capacity(count);
    let mut first = 0usize;
    let mut best_d = f64::INFINITY;
    for i in 0..count {
        if start_d[i] < best_d {
            best_d = start_d[i];
            first = i;
        }
    }
    visited[first] = true;
    order.push(first);

    for _ in 1..count {
        let cur = *order.last().unwrap();
        let mut next = 0usize;
        let mut bd = f64::INFINITY;
        for j in 0..count {
            if !visited[j] {
                let d = dist[cur * count + j];
                if d < bd {
                    bd = d;
                    next = j;
                }
            }
        }
        visited[next] = true;
        order.push(next);
    }

    // 2-Opt open-path refinement (anchored at start_lat/start_lng)
    if count >= 3 {
        let mut improved = true;
        let mut passes = 0;
        while improved && passes < 64 {
            improved = false;
            passes += 1;
            for i in 0..(count - 1) {
                for j in (i + 1)..count {
                    let prev_cost = if i == 0 {
                        start_d[order[0]]
                    } else {
                        dist[order[i - 1] * count + order[i]]
                    };
                    let after_cost = if j + 1 < count {
                        dist[order[j] * count + order[j + 1]]
                    } else {
                        0.0
                    };
                    let new_prev_cost = if i == 0 {
                        start_d[order[j]]
                    } else {
                        dist[order[i - 1] * count + order[j]]
                    };
                    let new_after_cost = if j + 1 < count {
                        dist[order[i] * count + order[j + 1]]
                    } else {
                        0.0
                    };
                    if new_prev_cost + new_after_cost + 1e-3 < prev_cost + after_cost {
                        order[i..=j].reverse();
                        improved = true;
                    }
                }
            }
        }
    }

    let mut total_m = start_d[order[0]];
    for i in 0..(count - 1) {
        total_m += dist[order[i] * count + order[i + 1]];
    }

    let mut out = Vec::with_capacity(12 + count * 4);
    out.extend_from_slice(&total_m.to_le_bytes());
    out.extend_from_slice(&(count as u32).to_le_bytes());
    for idx in order {
        out.extend_from_slice(&(idx as u32).to_le_bytes());
    }
    Some(out)
}

// ---------------------------------------------------------------------------
// 2. Balanced Spatial Team Splitter ("Split Into N Teams")
//    Input:  [u32 k][u32 count]([f64 lat][f64 lng])*
//    Output: [u32 count]([u32 team_idx])*
// ---------------------------------------------------------------------------
pub fn split_pins_into_teams(payload: &[u8]) -> Option<Vec<u8>> {
    let mut r = BinReader::new(payload);
    let k_raw = r.read_u32()? as usize;
    let count = r.read_u32()? as usize;
    if count == 0 {
        return Some(0u32.to_le_bytes().to_vec());
    }
    let k = k_raw.clamp(1, count.min(32));
    let mut pts = Vec::with_capacity(count);
    for _ in 0..count {
        pts.push((r.read_f64()?, r.read_f64()?));
    }

    if k == 1 {
        let mut out = Vec::with_capacity(4 + count * 4);
        out.extend_from_slice(&(count as u32).to_le_bytes());
        for _ in 0..count {
            out.extend_from_slice(&0u32.to_le_bytes());
        }
        return Some(out);
    }

    // Deterministic furthest-point K-means++ seeding
    let mut mean_lat = 0.0;
    let mut mean_lng = 0.0;
    for &(la, ln) in &pts {
        mean_lat += la;
        mean_lng += ln;
    }
    mean_lat /= count as f64;
    mean_lng /= count as f64;
    let cos_lat = mean_lat.to_radians().cos().max(0.1);

    let sq_dist = |a: (f64, f64), b: (f64, f64)| -> f64 {
        let d_lat = a.0 - b.0;
        let d_lng = (a.1 - b.1) * cos_lat;
        d_lat * d_lat + d_lng * d_lng
    };

    let mut centroids: Vec<(f64, f64)> = Vec::with_capacity(k);
    let mut first_idx = 0usize;
    let mut max_d = -1.0f64;
    for (i, &p) in pts.iter().enumerate() {
        let d = sq_dist(p, (mean_lat, mean_lng));
        if d > max_d {
            max_d = d;
            first_idx = i;
        }
    }
    centroids.push(pts[first_idx]);

    let mut min_d = vec![f64::INFINITY; count];
    while centroids.len() < k {
        let last = *centroids.last().unwrap();
        let mut far_idx = 0usize;
        let mut far_d = -1.0f64;
        for i in 0..count {
            let d = sq_dist(pts[i], last);
            if d < min_d[i] {
                min_d[i] = d;
            }
            if min_d[i] > far_d {
                far_d = min_d[i];
                far_idx = i;
            }
        }
        centroids.push(pts[far_idx]);
    }

    let max_cap = (count + k - 1) / k;
    let mut assign = vec![0usize; count];

    // Lloyd iterations with capacity-aware greedy assignment
    let mut order: Vec<usize> = (0..count).collect();
    for _iter in 0..18 {
        // Order points by urgency (gap between 2nd-closest and closest centroid)
        let mut scores: Vec<(usize, f64)> = Vec::with_capacity(count);
        for i in 0..count {
            let mut b1 = f64::INFINITY;
            let mut b2 = f64::INFINITY;
            for c in &centroids {
                let d = sq_dist(pts[i], *c);
                if d < b1 {
                    b2 = b1;
                    b1 = d;
                } else if d < b2 {
                    b2 = d;
                }
            }
            scores.push((i, b2 - b1));
        }
        scores.sort_by(|a, b| b.1.partial_cmp(&a.1).unwrap_or(std::cmp::Ordering::Equal));
        for (idx, (pt_i, _)) in scores.iter().enumerate() {
            order[idx] = *pt_i;
        }

        let mut counts = vec![0usize; k];
        for &i in &order {
            let mut best_c = 0usize;
            let mut best_d = f64::INFINITY;
            for c_idx in 0..k {
                if counts[c_idx] >= max_cap {
                    continue;
                }
                let d = sq_dist(pts[i], centroids[c_idx]);
                if d < best_d {
                    best_d = d;
                    best_c = c_idx;
                }
            }
            assign[i] = best_c;
            counts[best_c] += 1;
        }

        let mut sum_lat = vec![0.0f64; k];
        let mut sum_lng = vec![0.0f64; k];
        for i in 0..count {
            let c = assign[i];
            sum_lat[c] += pts[i].0;
            sum_lng[c] += pts[i].1;
        }
        for c in 0..k {
            if counts[c] > 0 {
                centroids[c] = (sum_lat[c] / counts[c] as f64, sum_lng[c] / counts[c] as f64);
            }
        }
    }

    // Order team IDs spatially (West -> East, then North -> South) for intuitive Team 1..N numbering
    let mut team_order: Vec<usize> = (0..k).collect();
    team_order.sort_by(|&a, &b| {
        centroids[a]
            .1
            .partial_cmp(&centroids[b].1)
            .unwrap_or(std::cmp::Ordering::Equal)
            .then_with(|| {
                centroids[b]
                    .0
                    .partial_cmp(&centroids[a].0)
                    .unwrap_or(std::cmp::Ordering::Equal)
            })
    });
    let mut remap = vec![0u32; k];
    for (new_id, &old_id) in team_order.iter().enumerate() {
        remap[old_id] = new_id as u32;
    }

    let mut out = Vec::with_capacity(4 + count * 4);
    out.extend_from_slice(&(count as u32).to_le_bytes());
    for i in 0..count {
        out.extend_from_slice(&remap[assign[i]].to_le_bytes());
    }
    Some(out)
}

// ---------------------------------------------------------------------------
// 3. Bulk-Tap & Impossible-Speed Anomaly Detector
//    Input:  [u32 count] ([u32 pin_idx][f64 lat][f64 lng][str operator][i64 epoch_ms])*
//    Output: [u32 anomaly_count]
//            ([u8 kind (1=bulk_tap, 2=speed)][str operator][u32 pin_count][f64 dist_m][u32 duration_s][u32 sample_pin_idx])*
// ---------------------------------------------------------------------------
pub fn detect_bulk_tap_anomalies(payload: &[u8]) -> Option<Vec<u8>> {
    let mut r = BinReader::new(payload);
    let count = r.read_u32()? as usize;
    let mut by_op: HashMap<String, Vec<(u32, f64, f64, i64)>> = HashMap::new();
    for _ in 0..count {
        let pin_idx = r.read_u32()?;
        let lat = r.read_f64()?;
        let lng = r.read_f64()?;
        let op = r.read_str()?.trim();
        let ts = r.read_i64()?;
        if op.is_empty() || ts <= 0 {
            continue;
        }
        by_op
            .entry(op.to_string())
            .or_default()
            .push((pin_idx, lat, lng, ts));
    }

    struct Anomaly {
        kind: u8,
        op: String,
        pin_count: u32,
        dist_m: f64,
        duration_s: u32,
        sample_pin_idx: u32,
    }

    let mut anomalies: Vec<Anomaly> = Vec::new();
    for (op, mut events) in by_op {
        if events.len() < 2 {
            continue;
        }
        events.sort_by_key(|e| e.3);

        // A. Sliding 60-second window for bulk-tap bursts
        let mut i = 0usize;
        while i < events.len() {
            let t0 = events[i].3;
            let mut j = i + 1;
            while j < events.len() && events[j].3 - t0 <= 60_000 {
                j += 1;
            }
            let win_len = j - i;
            if win_len >= 5 {
                let mut total_d = 0.0;
                for k in (i + 1)..j {
                    total_d += haversine_m(events[k - 1].1, events[k - 1].2, events[k].1, events[k].2);
                }
                if total_d >= 150.0 || win_len >= 8 {
                    let dur_s = ((events[j - 1].3 - t0).max(1000) / 1000) as u32;
                    anomalies.push(Anomaly {
                        kind: 1,
                        op: op.clone(),
                        pin_count: win_len as u32,
                        dist_m: total_d,
                        duration_s: dur_s,
                        sample_pin_idx: events[i].0,
                    });
                    i = j;
                    continue;
                }
            }
            i += 1;
        }

        // B. Consecutive impossible travel speed (>140 km/h across >=250m within 10 min)
        for k in 1..events.len() {
            let dt_ms = events[k].3 - events[k - 1].3;
            if dt_ms <= 0 || dt_ms > 600_000 {
                continue;
            }
            let d = haversine_m(events[k - 1].1, events[k - 1].2, events[k].1, events[k].2);
            if d < 250.0 {
                continue;
            }
            let dt_s = (dt_ms as f64) / 1000.0;
            let speed_mps = d / dt_s;
            if speed_mps > 38.9 {
                anomalies.push(Anomaly {
                    kind: 2,
                    op: op.clone(),
                    pin_count: 2,
                    dist_m: d,
                    duration_s: dt_s.round().max(1.0) as u32,
                    sample_pin_idx: events[k].0,
                });
            }
        }
    }

    anomalies.sort_by(|a, b| {
        b.pin_count
            .cmp(&a.pin_count)
            .then_with(|| b.dist_m.partial_cmp(&a.dist_m).unwrap_or(std::cmp::Ordering::Equal))
    });
    if anomalies.len() > 60 {
        anomalies.truncate(60);
    }

    let mut out = Vec::with_capacity(4 + anomalies.len() * 48);
    out.extend_from_slice(&(anomalies.len() as u32).to_le_bytes());
    for a in anomalies {
        out.push(a.kind);
        write_str(&mut out, &a.op);
        out.extend_from_slice(&a.pin_count.to_le_bytes());
        out.extend_from_slice(&a.dist_m.to_le_bytes());
        out.extend_from_slice(&a.duration_s.to_le_bytes());
        out.extend_from_slice(&a.sample_pin_idx.to_le_bytes());
    }
    Some(out)
}

// ---------------------------------------------------------------------------
// 4. Live Shift Pace & Team Health Dashboard
//    Input:  [i64 now_ms][u32 total_pending][u32 count]
//            ([u8 status_code (0=done,1=issue,2=pending)][str operator][i64 epoch_ms])*
//    Output: [f64 folder_pins_per_hr][i32 est_remaining_min][u32 team_count]
//            ([str operator][u32 done][u32 issue][f64 pins_per_hr][i32 idle_min][u8 flags (1=stalled,2=high_issue)])*
// ---------------------------------------------------------------------------
pub fn compute_shift_pace(payload: &[u8]) -> Option<Vec<u8>> {
    let mut r = BinReader::new(payload);
    let now_ms = r.read_i64()?;
    let total_pending = r.read_u32()?;
    let count = r.read_u32()? as usize;

    struct TeamAcc {
        done: u32,
        issue: u32,
        min_ts: i64,
        max_ts: i64,
    }

    let mut teams: HashMap<String, TeamAcc> = HashMap::new();
    let mut global_min = i64::MAX;
    let mut global_max = 0i64;
    let mut global_total = 0u32;

    for _ in 0..count {
        let st = r.read_u8()?;
        let op = r.read_str()?.trim();
        let ts = r.read_i64()?;
        if op.is_empty() || ts <= 0 || st == 2 {
            continue;
        }
        let acc = teams.entry(op.to_string()).or_insert(TeamAcc {
            done: 0,
            issue: 0,
            min_ts: ts,
            max_ts: ts,
        });
        if st == 0 {
            acc.done += 1;
        } else if st == 1 {
            acc.issue += 1;
        }
        if ts < acc.min_ts {
            acc.min_ts = ts;
        }
        if ts > acc.max_ts {
            acc.max_ts = ts;
        }
        if ts < global_min {
            global_min = ts;
        }
        if ts > global_max {
            global_max = ts;
        }
        global_total += 1;
    }

    let folder_span_hr = if global_total > 0 && global_min < i64::MAX {
        ((now_ms.max(global_max) - global_min) as f64 / 3_600_000.0).max(0.25)
    } else {
        1.0
    };
    let folder_pph = if global_total > 0 {
        global_total as f64 / folder_span_hr
    } else {
        0.0
    };
    let est_rem_min: i32 = if folder_pph > 0.1 && total_pending > 0 {
        ((total_pending as f64 / folder_pph) * 60.0).round().min(9999.0) as i32
    } else {
        -1
    };

    let mut rows: Vec<(String, u32, u32, f64, i32, u8)> = Vec::with_capacity(teams.len());
    for (op, acc) in teams {
        let total = acc.done + acc.issue;
        let span_hr = ((now_ms.max(acc.max_ts) - acc.min_ts) as f64 / 3_600_000.0).max(0.25);
        let pph = total as f64 / span_hr;
        let idle_min = ((now_ms - acc.max_ts).max(0) / 60_000) as i32;
        let mut flags = 0u8;
        if idle_min >= 45 && total > 0 {
            flags |= 1; // stalled
        }
        if acc.issue >= 3 && (acc.issue as f64 / total.max(1) as f64) >= 0.35 {
            flags |= 2; // high issue rate
        }
        rows.push((op, acc.done, acc.issue, pph, idle_min, flags));
    }

    rows.sort_by(|a, b| {
        (b.1 + b.2)
            .cmp(&(a.1 + a.2))
            .then_with(|| a.0.cmp(&b.0))
    });

    let mut out = Vec::with_capacity(16 + rows.len() * 40);
    out.extend_from_slice(&folder_pph.to_le_bytes());
    out.extend_from_slice(&est_rem_min.to_le_bytes());
    out.extend_from_slice(&(rows.len() as u32).to_le_bytes());
    for (op, done, issue, pph, idle_min, flags) in rows {
        write_str(&mut out, &op);
        out.extend_from_slice(&done.to_le_bytes());
        out.extend_from_slice(&issue.to_le_bytes());
        out.extend_from_slice(&pph.to_le_bytes());
        out.extend_from_slice(&idle_min.to_le_bytes());
        out.push(flags);
    }
    Some(out)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_optimize_route_order_reorders_linear_stops() {
        let mut buf = Vec::new();
        buf.extend_from_slice(&36.7400f64.to_le_bytes());
        buf.extend_from_slice(&43.8900f64.to_le_bytes());
        buf.extend_from_slice(&3u32.to_le_bytes());
        // Out-of-order stops: far, near, mid
        for (la, ln) in [(36.7700_f64, 43.8900_f64), (36.7500, 43.8900), (36.7600, 43.8900)] {
            buf.extend_from_slice(&la.to_le_bytes());
            buf.extend_from_slice(&ln.to_le_bytes());
        }
        let out = optimize_route_order(&buf).unwrap();
        let mut r = BinReader::new(&out);
        let dist = r.read_f64().unwrap();
        let cnt = r.read_u32().unwrap();
        assert_eq!(cnt, 3);
        assert_eq!(r.read_u32().unwrap(), 1);
        assert_eq!(r.read_u32().unwrap(), 2);
        assert_eq!(r.read_u32().unwrap(), 0);
        assert!(dist > 3000.0 && dist < 3600.0);
    }

    #[test]
    fn test_split_pins_into_teams_balances_counts() {
        let mut buf = Vec::new();
        buf.extend_from_slice(&3u32.to_le_bytes()); // 3 teams
        buf.extend_from_slice(&9u32.to_le_bytes()); // 9 pins
        for i in 0..9 {
            let la = 36.74 + (i % 3) as f64 * 0.001;
            let ln = 43.85 + (i / 3) as f64 * 0.02;
            buf.extend_from_slice(&la.to_le_bytes());
            buf.extend_from_slice(&ln.to_le_bytes());
        }
        let out = split_pins_into_teams(&buf).unwrap();
        let mut r = BinReader::new(&out);
        assert_eq!(r.read_u32().unwrap(), 9);
        let mut counts = [0u32; 3];
        for _ in 0..9 {
            let t = r.read_u32().unwrap() as usize;
            counts[t] += 1;
        }
        assert_eq!(counts, [3, 3, 3]);
    }

    #[test]
    fn test_bulk_tap_and_shift_pace() {
        let mut buf = Vec::new();
        buf.extend_from_slice(&6u32.to_le_bytes());
        let base_ts = 1_764_300_000_000i64;
        for i in 0..6u32 {
            buf.extend_from_slice(&i.to_le_bytes());
            buf.extend_from_slice(&(36.74 + i as f64 * 0.0005).to_le_bytes());
            buf.extend_from_slice(&43.89f64.to_le_bytes());
            write_str(&mut buf, "Team 1");
            buf.extend_from_slice(&(base_ts + i as i64 * 5_000).to_le_bytes());
        }
        let out = detect_bulk_tap_anomalies(&buf).unwrap();
        let mut r = BinReader::new(&out);
        assert!(r.read_u32().unwrap() >= 1);

        let mut pbuf = Vec::new();
        pbuf.extend_from_slice(&(base_ts + 3_600_000).to_le_bytes());
        pbuf.extend_from_slice(&12u32.to_le_bytes());
        pbuf.extend_from_slice(&4u32.to_le_bytes());
        for i in 0..4u32 {
            pbuf.push(if i < 3 { 1 } else { 0 }); // 3 issues, 1 done
            write_str(&mut pbuf, "Team 1");
            pbuf.extend_from_slice(&(base_ts + i as i64 * 60_000).to_le_bytes());
        }
        let pout = compute_shift_pace(&pbuf).unwrap();
        let mut pr = BinReader::new(&pout);
        let pph = pr.read_f64().unwrap();
        let rem = pr.read_u32().unwrap() as i32;
        let tcnt = pr.read_u32().unwrap();
        assert!(pph > 3.5 && rem > 0 && tcnt == 1);
    }
}
