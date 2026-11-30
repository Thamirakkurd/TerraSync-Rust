#[cfg(test)]
mod tests {
    use flate2::write::GzEncoder;
    use flate2::Compression;
    use std::fs::File;
    use std::io::Write;
    use std::time::Instant;

    fn write_java_utf<W: Write>(w: &mut W, s: &str) {
        let b = s.as_bytes();
        w.write_all(&(b.len() as u16).to_be_bytes()).unwrap();
        w.write_all(b).unwrap();
    }

    #[test]
    fn bench_stress_kml_file() {
        let home = std::env::var("HOME").unwrap_or_else(|_| "/data/data/com.termux/files/home".to_string());
        let path = std::path::PathBuf::from(home).join("stress.kml");
        let Ok(bytes) = std::fs::read(&path) else {
            println!("STRESS_KML_SKIP | ~/stress.kml not found");
            return;
        };

        let t0 = Instant::now();
        let parsed = crate::kml::parse_kml_bytes(&bytes);
        let parse_ms = t0.elapsed().as_secs_f64() * 1000.0;

        let t1 = Instant::now();
        let wire = crate::kml::encode_parsed_kml(&parsed);
        let encode_ms = t1.elapsed().as_secs_f64() * 1000.0;

        println!(
            "STRESS_KML_SUMMARY | bytes={} | pins={} | tracks={} | parse_ms={:.2} | encode_ms={:.2} | wire_bytes={}",
            bytes.len(),
            parsed.pins.len(),
            parsed.tracks.len(),
            parse_ms,
            encode_ms,
            wire.len()
        );
        assert_eq!(parsed.pins.len(), 20_000);
        assert_eq!(parsed.tracks.len(), 100);
    }

    #[test]
    fn bench_wave6_20k_ops() {
        let _lock = crate::pins_store::TEST_CACHE_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        crate::pins_store::clear_geo_pins();
        let mut load = Vec::with_capacity(20_000 * 64);
        let put_s = |b: &mut Vec<u8>, s: &str| {
            b.extend_from_slice(&(s.len() as u32).to_le_bytes());
            b.extend_from_slice(s.as_bytes());
        };
        put_s(&mut load, "pin-done");
        put_s(&mut load, "pin-issue");
        put_s(&mut load, "pin-pending");
        load.extend_from_slice(&20_000u32.to_le_bytes());
        let mut cluster_in = Vec::with_capacity(20_000 * 48);
        cluster_in.extend_from_slice(&20_000u32.to_le_bytes());
        let mut sort_in = Vec::with_capacity(20_000 * 24);
        sort_in.push(1u8);
        sort_in.extend_from_slice(&36.74f64.to_le_bytes());
        sort_in.extend_from_slice(&43.89f64.to_le_bytes());
        sort_in.push(1u8);
        sort_in.extend_from_slice(&20_000u32.to_le_bytes());

        for i in 0..20_000usize {
            let id = format!("id-{i}");
            let name = format!("MTR-{i:05} ئاکرێ Pole");
            let lat = 36.70 + (i % 200) as f64 * 0.0005;
            let lng = 43.85 + (i / 200) as f64 * 0.0005;
            put_s(&mut load, &id);
            put_s(&mut load, "layer1");
            put_s(&mut load, &name);
            load.push((i % 3) as u8);
            load.extend_from_slice(&lng.to_le_bytes());
            load.extend_from_slice(&lat.to_le_bytes());

            cluster_in.extend_from_slice(&lat.to_le_bytes());
            cluster_in.extend_from_slice(&lng.to_le_bytes());
            cluster_in.push((i % 4) as u8);
            cluster_in.extend_from_slice(&(i as i64).to_le_bytes());
            cluster_in.extend_from_slice(&(i as i64).to_le_bytes());
            put_s(&mut cluster_in, &id);

            sort_in.push(1u8);
            sort_in.extend_from_slice(&lat.to_le_bytes());
            sort_in.extend_from_slice(&lng.to_le_bytes());
        }

        let t0 = Instant::now();
        assert!(crate::pins_store::load_geo_pins(1, &load));
        let load_ms = t0.elapsed().as_secs_f64() * 1000.0;

        crate::pins_store::clear_geo_pins();

        let t2 = Instant::now();
        let _cl = crate::pins_ops::analyze_same_coord_clusters(&cluster_in).unwrap();
        let cluster_ms = t2.elapsed().as_secs_f64() * 1000.0;

        let t3 = Instant::now();
        let _sr = crate::pins_ops::sort_and_score_pins(&sort_in).unwrap();
        let sort_ms = t3.elapsed().as_secs_f64() * 1000.0;

        println!(
            "WAVE6_20K_BENCH | geo_load={:.2} ms | cluster_2m={:.2} ms | nearest_sort={:.2} ms",
            load_ms, cluster_ms, sort_ms
        );
    }

    #[test]
    fn bench_wave8_report_20k() {
        let put_s = |b: &mut Vec<u8>, s: &str| {
            b.extend_from_slice(&(s.len() as u32).to_le_bytes());
            b.extend_from_slice(s.as_bytes());
        };
        let mut dedup_in = Vec::with_capacity(20_000 * 64);
        dedup_in.extend_from_slice(&20_000u32.to_le_bytes());
        let mut rep_in = Vec::with_capacity(20_000 * 80);
        put_s(&mut rep_in, "Akre & Kurdistan Stress");
        put_s(&mut rep_in, "27 Nov 2026");
        put_s(&mut rep_in, "Local");
        rep_in.extend_from_slice(&0u32.to_le_bytes());
        put_s(&mut rep_in, "");
        rep_in.extend_from_slice(&0u32.to_le_bytes());
        rep_in.extend_from_slice(&0u32.to_le_bytes());
        rep_in.extend_from_slice(&20_000u32.to_le_bytes());

        for i in 0..20_000usize {
            let id = format!("id-{i}");
            let name = format!("MTR-{i:05} ئاکرێ Pole");
            let lat = 36.70 + (i % 200) as f64 * 0.0005;
            let lng = 43.85 + (i / 200) as f64 * 0.0005;
            let st = (i % 3) as u8;
            put_s(&mut dedup_in, &id);
            put_s(&mut dedup_in, &name);
            dedup_in.extend_from_slice(&lat.to_le_bytes());
            dedup_in.extend_from_slice(&lng.to_le_bytes());
            dedup_in.push(st);
            dedup_in.push(if st != 2 { 1 } else { 0 });
            dedup_in.extend_from_slice(&(i as i64).to_le_bytes());
            dedup_in.extend_from_slice(&(i as i64).to_le_bytes());

            put_s(&mut rep_in, &name);
            rep_in.push(st);
            put_s(&mut rep_in, if st == 0 { "Meter Linked" } else if st == 1 { "Need Electricity" } else { "" });
            rep_in.push(if st != 2 { 1 } else { 0 });
            put_s(&mut rep_in, if st != 2 { "Team 1 (#A1B2)" } else { "" });
            put_s(&mut rep_in, "");
        }

        let t0 = Instant::now();
        let kept = crate::report::deduplicate_pins_indices(&dedup_in).unwrap();
        let dedup_ms = t0.elapsed().as_secs_f64() * 1000.0;

        let t1 = Instant::now();
        let rep = crate::report::build_daily_report(&rep_in).unwrap();
        let report_ms = t1.elapsed().as_secs_f64() * 1000.0;

        println!(
            "WAVE8_20K_BENCH | dedup_20k={:.2} ms ({} kept) | daily_report_20k={:.2} ms ({} bytes)",
            dedup_ms,
            u32::from_le_bytes(kept[0..4].try_into().unwrap()),
            report_ms,
            rep.len()
        );
    }

    #[test]
    fn bench_wave9_ops() {
        let put_s = |b: &mut Vec<u8>, s: &str| {
            b.extend_from_slice(&(s.len() as u32).to_le_bytes());
            b.extend_from_slice(s.as_bytes());
        };

        // 1. 5,000-vertex route load + 1,000 live GPS ticks
        let mut flat = Vec::with_capacity(10_000);
        for i in 0..5_000usize {
            flat.push(43.0 + i as f64 * 0.0002);
            flat.push(36.7 + (i % 7) as f64 * 0.00003);
        }
        assert!(crate::nav_geo::load_nav_route(999, &flat));
        let t0 = Instant::now();
        let mut seg = 0i32;
        for tick in 0..1_000usize {
            let idx = tick * 4;
            let res = crate::nav_geo::track_nav_route(999, 5_000, flat[idx * 2 + 1], flat[idx * 2], seg).unwrap();
            seg = i32::from_le_bytes(res[0..4].try_into().unwrap());
        }
        let nav_1k_ticks_ms = t0.elapsed().as_secs_f64() * 1000.0;

        // 2. 20,000-pin streaming CSV export
        let mut csv_in = Vec::with_capacity(20_000 * 96);
        csv_in.extend_from_slice(&20_000u32.to_le_bytes());
        for i in 0..20_000usize {
            put_s(&mut csv_in, &format!("MTR-{i:05} ئاکرێ"));
            put_s(&mut csv_in, "Done");
            put_s(&mut csv_in, "Meter Linked");
            put_s(&mut csv_in, "Feeder 01");
            csv_in.extend_from_slice(&(36.74_f64 + (i % 100) as f64 * 0.0001).to_le_bytes());
            csv_in.extend_from_slice(&(43.89_f64 + (i / 100) as f64 * 0.0001).to_le_bytes());
            put_s(&mut csv_in, "Team 1");
            put_s(&mut csv_in, "2026-11-27 14:30");
        }
        let csv_path = std::env::temp_dir().join("terrasync_bench_20k.csv");
        let t1 = Instant::now();
        assert!(crate::csv_export::export_csv_file(&csv_in, csv_path.to_str().unwrap()));
        let csv_ms = t1.elapsed().as_secs_f64() * 1000.0;
        let _ = std::fs::remove_file(&csv_path);

        // 3. 20,000-pin working-hours audit
        let mut aud_in = Vec::with_capacity(20_000 * 64);
        aud_in.extend_from_slice(&(8 * 60i32).to_le_bytes());
        aud_in.extend_from_slice(&(17 * 60i32).to_le_bytes());
        aud_in.extend_from_slice(&(3 * 3600 * 1000i64).to_le_bytes());
        aud_in.extend_from_slice(&20_000u32.to_le_bytes());
        for i in 0..20_000usize {
            put_s(&mut aud_in, if i % 4 == 0 { "27 Nov 19:45 • Team 1 → Done" } else { "27 Nov 11:20 • Team 1 → Done" });
            aud_in.push(1u8);
            aud_in.extend_from_slice(&0i64.to_le_bytes());
            aud_in.extend_from_slice(&0i64.to_le_bytes());
        }
        let t2 = Instant::now();
        let late = crate::audit::count_outside_working_hours(&aud_in).unwrap();
        let audit_ms = t2.elapsed().as_secs_f64() * 1000.0;

        println!(
            "WAVE9_BENCH | nav_1k_ticks_5k_route={:.2} ms | csv_export_20k={:.2} ms | audit_20k={:.2} ms (late={})",
            nav_1k_ticks_ms, csv_ms, audit_ms, late
        );
    }

    #[test]
    fn bench_delta_patch_20k() {
        let _lock = crate::pins_store::TEST_CACHE_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        crate::pins_store::clear_geo_pins();
        let put_s = |b: &mut Vec<u8>, s: &str| {
            b.extend_from_slice(&(s.len() as u32).to_le_bytes());
            b.extend_from_slice(s.as_bytes());
        };
        let mut load = Vec::with_capacity(20_000 * 64);
        put_s(&mut load, "pin-done");
        put_s(&mut load, "pin-issue");
        put_s(&mut load, "pin-pending");
        load.extend_from_slice(&20_000u32.to_le_bytes());
        for i in 0..20_000usize {
            put_s(&mut load, &format!("id-{i}"));
            put_s(&mut load, "layer1");
            put_s(&mut load, &format!("MTR-{i:05} ئاکرێ"));
            load.push((i % 3) as u8);
            load.extend_from_slice(&(43.85 + (i / 200) as f64 * 0.001).to_le_bytes());
            load.extend_from_slice(&(36.70 + (i % 200) as f64 * 0.001).to_le_bytes());
        }
        assert!(crate::pins_store::load_geo_pins(500, &load));

        let mut delta = Vec::new();
        delta.extend_from_slice(&1u32.to_le_bytes());
        put_s(&mut delta, "id-12345");
        put_s(&mut delta, "layer1");
        put_s(&mut delta, "MTR-12345 ئاکرێ");
        delta.push(0u8);
        delta.extend_from_slice(&43.91_f64.to_le_bytes());
        delta.extend_from_slice(&36.74_f64.to_le_bytes());

        let t0 = Instant::now();
        assert!(crate::pins_store::patch_geo_pins(500, 501, 20_000, &delta));
        let delta_us = t0.elapsed().as_secs_f64() * 1_000_000.0;
        crate::pins_store::clear_geo_pins();

        println!("DELTA_20K_BENCH | single_pin_patch_in_20k={:.1} us", delta_us);
    }

    #[test]
    fn bench_native_engines() {
        // 1. KML parse + export benchmark (500 field pins)
        let mut kml = String::from(
            r#"<?xml version="1.0" encoding="UTF-8"?><kml><Document><name>Akre Grid</name><Folder><name>Feeder 12</name>"#,
        );
        for i in 0..500 {
            kml.push_str(&format!(
                r#"<Placemark><name>Meter-{i} ئاکرێ</name><description>Status: done
Done Note: Meter Linked</description><Point><coordinates>{:.5},{:.5},0</coordinates></Point></Placemark>"#,
                43.85 + (i % 50) as f64 * 0.001,
                36.70 + (i / 50) as f64 * 0.001
            ));
        }
        kml.push_str("</Folder></Document></kml>");
        let kml_bytes = kml.as_bytes();

        let t0 = Instant::now();
        let mut total_pins = 0usize;
        for _ in 0..20 {
            let parsed = crate::kml::parse_kml_bytes(kml_bytes);
            total_pins += parsed.pins.len();
        }
        let kml_ms = t0.elapsed().as_secs_f64() * 1000.0 / 20.0;
        assert_eq!(total_pins, 500 * 20);

        // 2. TSR1 graph load + A* route benchmark (2,000-node grid)
        let grid_side = 45usize; // 2,025 nodes
        let n_nodes = grid_side * grid_side;
        let tmp = std::env::temp_dir().join("terrasync_bench_grid.tsr");
        let mut edges: Vec<(i32, i32, f32)> = Vec::new();
        for r in 0..grid_side {
            for c in 0..grid_side {
                let u = (r * grid_side + c) as i32;
                if c + 1 < grid_side {
                    let v = (r * grid_side + c + 1) as i32;
                    edges.push((u, v, 250.0));
                    edges.push((v, u, 250.0));
                }
                if r + 1 < grid_side {
                    let v = ((r + 1) * grid_side + c) as i32;
                    edges.push((u, v, 250.0));
                    edges.push((v, u, 250.0));
                }
            }
        }
        {
            let f = File::create(&tmp).unwrap();
            let mut gz = GzEncoder::new(f, Compression::fast());
            gz.write_all(&0x5453_5231i32.to_be_bytes()).unwrap();
            write_java_utf(&mut gz, "BenchGrid");
            gz.write_all(&36.70f64.to_be_bytes()).unwrap();
            gz.write_all(&43.80f64.to_be_bytes()).unwrap();
            gz.write_all(&36.90f64.to_be_bytes()).unwrap();
            gz.write_all(&44.00f64.to_be_bytes()).unwrap();
            gz.write_all(&1i64.to_be_bytes()).unwrap();
            gz.write_all(&(n_nodes as i32).to_be_bytes()).unwrap();
            gz.write_all(&(edges.len() as i32).to_be_bytes()).unwrap();
            gz.write_all(&1i32.to_be_bytes()).unwrap();
            write_java_utf(&mut gz, "Main Rd");
            for r in 0..grid_side {
                for c in 0..grid_side {
                    let lat = (36.72 + r as f64 * 0.0022) as f32;
                    let lng = (43.82 + c as f64 * 0.0025) as f32;
                    gz.write_all(&lat.to_be_bytes()).unwrap();
                    gz.write_all(&lng.to_be_bytes()).unwrap();
                }
            }
            for &(u, v, d) in &edges {
                gz.write_all(&u.to_be_bytes()).unwrap();
                gz.write_all(&v.to_be_bytes()).unwrap();
                gz.write_all(&d.to_be_bytes()).unwrap();
                gz.write_all(&50.0f32.to_be_bytes()).unwrap();
                gz.write_all(&[1u8]).unwrap();
                gz.write_all(&1i32.to_be_bytes()).unwrap();
            }
            gz.finish().unwrap();
        }
        let sz = std::fs::metadata(&tmp).unwrap().len() as i64;
        let p_str = tmp.to_str().unwrap();

        let t2 = Instant::now();
        let route = crate::routing::route_from_tsr(
            p_str, 1, sz, 36.721, 43.821, 36.815, 43.925, crate::routing::TravelMode::Car,
        )
        .unwrap()
        .unwrap();
        let cold_route_ms = t2.elapsed().as_secs_f64() * 1000.0;
        assert!(!route.geom.is_empty());

        let t3 = Instant::now();
        for _ in 0..50 {
            let r2 = crate::routing::route_from_tsr(
                p_str, 1, sz, 36.721, 43.821, 36.815, 43.925, crate::routing::TravelMode::Car,
            )
            .unwrap()
            .unwrap();
            std::hint::black_box(r2.total_dist);
        }
        let warm_route_ms = t3.elapsed().as_secs_f64() * 1000.0 / 50.0;

        crate::routing::evict_graph(p_str);
        let _ = std::fs::remove_file(&tmp);

        println!(
            "BENCH_SUMMARY | kml_500_pins_avg={:.2} ms | tsr_2025n_cold={:.2} ms | tsr_2025n_warm_astar={:.3} ms",
            kml_ms, cold_route_ms, warm_route_ms
        );
    }

    #[test]
    fn bench_wave12_unified_search_20k() {
        let _lock = crate::pins_store::TEST_CACHE_LOCK
            .lock()
            .unwrap_or_else(|e| e.into_inner());
        crate::pins_store::clear_geo_pins();

        fn put_s(buf: &mut Vec<u8>, s: &str) {
            buf.extend_from_slice(&(s.len() as u32).to_le_bytes());
            buf.extend_from_slice(s.as_bytes());
        }

        let n = 20_000usize;
        let mut load = Vec::with_capacity(n * 96 + 256);
        put_s(&mut load, "pin-done");
        put_s(&mut load, "pin-issue");
        put_s(&mut load, "pin-pending");
        load.extend_from_slice(&(n as u32).to_le_bytes());
        for i in 0..n {
            put_s(&mut load, &format!("id-{i}"));
            put_s(&mut load, if i % 2 == 0 { "f_akre" } else { "f_duhok" });
            put_s(&mut load, &format!("MTR-{i} ئاکرێ"));
            load.push((i % 3) as u8);
            let lng = 43.85 + (i % 200) as f64 * 0.0005;
            let lat = 36.70 + (i / 200) as f64 * 0.0005;
            load.extend_from_slice(&lng.to_le_bytes());
            load.extend_from_slice(&lat.to_le_bytes());
        }
        load.extend_from_slice(b"W12S");
        load.extend_from_slice(&2u32.to_le_bytes());
        put_s(&mut load, "f_akre");
        put_s(&mut load, "Akre Feeder 12");
        put_s(&mut load, "f_duhok");
        put_s(&mut load, "Duhok Feeder 3");
        for i in 0..n {
            put_s(&mut load, &format!("pole-{}", i % 500));
            put_s(&mut load, if i % 3 == 1 { "no bill" } else { "" });
        }

        let t0 = Instant::now();
        assert!(crate::pins_store::load_geo_pins(3000, &load));
        let unified_load_ms = t0.elapsed().as_secs_f64() * 1000.0;

        let mut q = Vec::new();
        q.extend_from_slice(&2u32.to_le_bytes());
        put_s(&mut q, "akre");
        put_s(&mut q, "pole-42");
        q.push(1u8);
        q.push(1u8);
        q.extend_from_slice(&36.74_f64.to_le_bytes());
        q.extend_from_slice(&43.89_f64.to_le_bytes());
        q.push(1u8);

        let t1 = Instant::now();
        let res = crate::search::query_geo_pins(3000, n, &q).unwrap();
        let query_ms = t1.elapsed().as_secs_f64() * 1000.0;
        let cnt = u32::from_le_bytes(res[0..4].try_into().unwrap());
        assert!(cnt > 0);

        let mut delta = Vec::new();
        delta.extend_from_slice(&1u32.to_le_bytes());
        put_s(&mut delta, "id-10050");
        put_s(&mut delta, "f_akre");
        put_s(&mut delta, "MTR-10050 ئاکرێ");
        delta.push(1u8);
        delta.extend_from_slice(&43.90_f64.to_le_bytes());
        delta.extend_from_slice(&36.75_f64.to_le_bytes());
        delta.extend_from_slice(b"W12S");
        put_s(&mut delta, "pole-50");
        put_s(&mut delta, "unique-wave12-reason");

        let t2 = Instant::now();
        assert!(crate::pins_store::patch_geo_pins(3000, 3001, n, &delta));
        let patch_us = t2.elapsed().as_secs_f64() * 1_000_000.0;

        let mut q2 = Vec::new();
        q2.extend_from_slice(&1u32.to_le_bytes());
        put_s(&mut q2, "unique-wave12-reason");
        q2.push(1u8);
        q2.push(0u8);
        q2.push(1u8);
        let res2 = crate::search::query_geo_pins(3001, n, &q2).unwrap();
        assert_eq!(u32::from_le_bytes(res2[0..4].try_into().unwrap()), 1);

        crate::pins_store::clear_geo_pins();
        println!(
            "WAVE12_BENCH | unified_load_20k={:.2} ms | search_20k={:.2} ms ({} hits) | delta_patch_1pin={:.1} us",
            unified_load_ms, query_ms, cnt, patch_us
        );
    }


    #[test]
    fn bench_wave13_nearest_and_counts_20k() {
        let _lock = crate::pins_store::TEST_CACHE_LOCK
            .lock()
            .unwrap_or_else(|e| e.into_inner());
        crate::pins_store::clear_geo_pins();

        fn put_s(buf: &mut Vec<u8>, s: &str) {
            buf.extend_from_slice(&(s.len() as u32).to_le_bytes());
            buf.extend_from_slice(s.as_bytes());
        }

        let n = 20_000usize;
        let mut load = Vec::with_capacity(n * 64 + 64);
        put_s(&mut load, "pin-done");
        put_s(&mut load, "pin-issue");
        put_s(&mut load, "pin-pending");
        load.extend_from_slice(&(n as u32).to_le_bytes());
        for i in 0..n {
            put_s(&mut load, &format!("p-{i}"));
            put_s(&mut load, if i % 4 == 0 { "f_hidden" } else { "f_vis" });
            put_s(&mut load, &format!("M-{i}"));
            load.push((i % 3) as u8);
            let lng = 43.80 + (i % 200) as f64 * 0.001;
            let lat = 36.65 + (i / 200) as f64 * 0.001;
            load.extend_from_slice(&lng.to_le_bytes());
            load.extend_from_slice(&lat.to_le_bytes());
        }
        assert!(crate::pins_store::load_geo_pins(4000, &load));

        // Nearest PENDING pin excluding f_hidden
        let mut q = Vec::new();
        q.push(1u8 << 2); // pending only
        q.extend_from_slice(&36.7001_f64.to_le_bytes());
        q.extend_from_slice(&43.9001_f64.to_le_bytes());
        q.extend_from_slice(&1u32.to_le_bytes());
        put_s(&mut q, "f_hidden");
        q.extend_from_slice(&0u32.to_le_bytes());

        let t0 = Instant::now();
        let res = crate::pins_store::find_nearest_pin(4000, n, &q).unwrap();
        let nearest_us = t0.elapsed().as_secs_f64() * 1_000_000.0;
        let idx = i32::from_le_bytes(res[0..4].try_into().unwrap());
        let dist = f64::from_le_bytes(res[4..12].try_into().unwrap());
        assert!(idx >= 0 && (idx as usize) % 3 == 2 && (idx as usize) % 4 != 0);
        assert!(dist < 500.0);

        // Count visible statuses excluding f_hidden
        let mut cf = Vec::new();
        cf.extend_from_slice(&1u32.to_le_bytes());
        put_s(&mut cf, "f_hidden");
        cf.extend_from_slice(&0u32.to_le_bytes());

        let t1 = Instant::now();
        let cres = crate::pins_store::count_visible_statuses(4000, n, &cf).unwrap();
        let counts_us = t1.elapsed().as_secs_f64() * 1_000_000.0;
        let total = u32::from_le_bytes(cres[0..4].try_into().unwrap());
        let done = u32::from_le_bytes(cres[4..8].try_into().unwrap());
        let issue = u32::from_le_bytes(cres[8..12].try_into().unwrap());
        let pending = u32::from_le_bytes(cres[12..16].try_into().unwrap());
        assert_eq!(total, 15_000);
        assert_eq!(done + issue + pending, 15_000);

        crate::pins_store::clear_geo_pins();
        println!(
            "WAVE13_BENCH | nearest_pending_20k={:.1} us (idx={}, {:.1}m) | count_statuses_20k={:.1} us ({}/{}/{})",
            nearest_us, idx, dist, counts_us, done, issue, pending
        );
    }

}
