#![cfg_attr(target_os = "android", no_std)]

use core::slice;

#[cfg(target_os = "android")]
#[panic_handler]
fn panic(_info: &core::panic::PanicInfo<'_>) -> ! {
    extern "C" {
        fn abort() -> !;
    }
    unsafe { abort() }
}

fn normalize(pixels: &[i32], output: &mut [f32]) {
    for (&pixel, value) in pixels.iter().zip(output) {
        let red = (pixel >> 16) & 255;
        let green = (pixel >> 8) & 255;
        let blue = pixel & 255;
        let grey = (red * 77 + green * 150 + blue * 29) as f32 / 256.0;
        *value = grey / 127.5 - 1.0;
    }
}

fn project_ink(red: &[u8], background: &[u8], ink: &mut [u8], columns: &mut [i32]) {
    columns.fill(0);
    let width = columns.len();
    for ((red_row, background_row), ink_row) in red
        .chunks_exact(width)
        .zip(background.chunks_exact(width))
        .zip(ink.chunks_exact_mut(width))
    {
        for (((&red_pixel, &background_pixel), is_ink), count) in red_row
            .iter()
            .zip(background_row)
            .zip(ink_row)
            .zip(columns.iter_mut())
        {
            *is_ink = u8::from(background_pixel.saturating_sub(red_pixel) >= 10);
            *count += i32::from(*is_ink);
        }
    }
}

fn ink_regions(red: &[u8], background: &[u8], columns: &mut [i32], output: &mut [i32], gap: usize) -> usize {
    let width = columns.len();
    let height = red.len() / width;
    let min_ink_column = (height / 45).max(2) as i32;
    columns.fill(0);
    for (red_row, background_row) in red.chunks_exact(width).zip(background.chunks_exact(width)) {
        for ((&pixel, &local_background), count) in red_row.iter().zip(background_row).zip(columns.iter_mut()) {
            *count += i32::from(local_background.saturating_sub(pixel) >= 10);
        }
    }

    let mut count = 0;
    let mut first = None;
    let mut last = 0;
    for (column, &column_ink) in columns.iter().enumerate() {
        if column_ink < min_ink_column {
            continue;
        }
        if let Some(start) = first {
            if column - last >= gap {
                if let Some(bounds) = ink_region(red, background, width, height, start, last) {
                    output[count * 4..(count + 1) * 4].copy_from_slice(&bounds);
                    count += 1;
                }
                first = Some(column);
            }
        } else {
            first = Some(column);
        }
        last = column;
    }
    if let Some(bounds) = first.and_then(|start| ink_region(red, background, width, height, start, last)) {
        output[count * 4..(count + 1) * 4].copy_from_slice(&bounds);
        count += 1;
    }
    count
}

fn ink_region(
    red: &[u8], background: &[u8], width: usize, height: usize, start: usize, last: usize,
) -> Option<[i32; 4]> {
    if last - start < 6 {
        return None;
    }
    let mut first_row = height;
    let mut last_row = 0;
    let mut lines = 0;
    for (y, (red_row, background_row)) in red.chunks_exact(width).zip(background.chunks_exact(width)).enumerate() {
        let pixels = red_row[start..=last].iter().zip(&background_row[start..=last]);
        if pixels.filter(|&(&pixel, &local_background)| local_background.saturating_sub(pixel) >= 10).nth(2).is_some() {
            first_row = first_row.min(y);
            last_row = y;
            lines += 1;
        }
    }
    if lines < 9 {
        return None;
    }
    let pad = ((last_row - first_row) / 8).max(5);
    let left = start.saturating_sub(pad);
    let top = first_row.saturating_sub(pad * 2);
    let right = (last + pad + 1).min(width);
    let bottom = (last_row + pad + 1).min(height);
    Some([left as i32, top as i32, (right - left) as i32, (bottom - top) as i32])
}

// The JNI wrapper provides complete rows and capacity for width / gap + 1 spans.
#[no_mangle]
unsafe extern "C" fn lesson_ocr_ink_regions(
    red: *const u8, background: *const u8, length: usize, columns: *mut i32,
    width: usize, output: *mut i32, capacity: usize, gap: usize,
) -> i32 {
    unsafe {
        ink_regions(
            slice::from_raw_parts(red, length), slice::from_raw_parts(background, length),
            slice::from_raw_parts_mut(columns, width), slice::from_raw_parts_mut(output, capacity), gap,
        ) as i32
    }
}

// The low bits encode recurrence and weekday; the remaining bits encode the start minute.
// Prefix offsets delimit Monday–Sunday for week A, followed by Monday–Sunday for week B.
fn timetable_buckets(schedule: &[i32], result: &mut [i32]) -> bool {
    const DAYS: usize = 7;
    const BUCKETS: usize = DAYS * 2;
    let Some((offsets, rows)) = result.split_at_mut_checked(BUCKETS + 1) else {
        return false;
    };
    let mut sizes = [0usize; BUCKETS];
    for &entry in schedule {
        let day = ((entry >> 2) & 7) as usize;
        let recurrence = entry & 3;
        if day >= DAYS || recurrence == 3 || !(0..1440).contains(&(entry >> 5)) {
            return false;
        }
        if recurrence != 2 {
            sizes[day] += 1;
        }
        if recurrence != 1 {
            sizes[day + DAYS] += 1;
        }
    }
    let mut ends = [0usize; BUCKETS];
    let mut total = 0;
    for (bucket, size) in sizes.into_iter().enumerate() {
        ends[bucket] = total;
        offsets[bucket] = total as i32;
        total += size;
    }
    if total > rows.len() {
        return false;
    }
    offsets[BUCKETS] = total as i32;

    for (row, &entry) in schedule.iter().enumerate() {
        let day = ((entry >> 2) & 7) as usize;
        let recurrence = entry & 3;
        if recurrence != 2 {
            rows[ends[day]] = row as i32;
            ends[day] += 1;
        }
        if recurrence != 1 {
            rows[ends[day + DAYS]] = row as i32;
            ends[day + DAYS] += 1;
        }
    }
    for offsets in offsets.windows(2) {
        rows[offsets[0] as usize..offsets[1] as usize]
            .sort_unstable_by_key(|&row| (schedule[row as usize] >> 5, row));
    }
    true
}

// The JNI wrapper validates the buffer lengths and obtains distinct arrays.
#[no_mangle]
unsafe extern "C" fn lesson_timetable_buckets(
    schedule: *const i32,
    length: usize,
    result: *mut i32,
    capacity: usize,
) -> bool {
    unsafe {
        timetable_buckets(
            slice::from_raw_parts(schedule, length),
            slice::from_raw_parts_mut(result, capacity),
        )
    }
}

// The JNI wrapper validates sizes and acquires separate, non-null buffers.
#[no_mangle]
unsafe extern "C" fn lesson_ocr_normalize(pixels: *const i32, output: *mut f32, length: usize) {
    unsafe {
        normalize(
            slice::from_raw_parts(pixels, length),
            slice::from_raw_parts_mut(output, length),
        );
    }
}

// The JNI wrapper validates positive width and complete rows. Columns and ink
// are distinct writable arrays. Red and background may share the same array.
#[no_mangle]
unsafe extern "C" fn lesson_ocr_project_ink(
    red: *const u8,
    background: *const u8,
    ink: *mut u8,
    columns: *mut i32,
    length: usize,
    width: usize,
) {
    unsafe {
        project_ink(
            slice::from_raw_parts(red, length),
            slice::from_raw_parts(background, length),
            slice::from_raw_parts_mut(ink, length),
            slice::from_raw_parts_mut(columns, width),
        );
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn timetable_index_preserves_order_and_includes_weekly_lessons() {
        let schedule = [
            (480 << 5) | 1,
            (455 << 5) | 2,
            480 << 5,
            600 << 5 | 4 | 1,
            440 << 5,
            (479 << 5) | 2,
        ];
        let mut packed = [99; 15 + 2 * 6];
        assert!(timetable_buckets(&schedule, &mut packed));
        assert_eq!(&packed[..15], &[0, 3, 4, 4, 4, 4, 4, 4, 8, 8, 8, 8, 8, 8, 8]);
        assert_eq!(&packed[15..23], &[4, 0, 2, 3, 4, 1, 5, 2]);
    }

    #[test]
    fn timetable_index_rejects_invalid_slots_or_truncated_output() {
        let mut packed = [0; 17];
        for invalid in [3, 7 << 2, 1440 << 5, -1] {
            assert!(!timetable_buckets(&[invalid], &mut packed));
        }
        assert!(!timetable_buckets(&[0, 0], &mut packed));
        assert!(timetable_buckets(&[], &mut packed));
        assert_eq!(packed[..15], [0; 15]);
    }

    #[test]
    fn ink_regions_clip_at_image_edges_and_ignore_short_spans() {
        let width = 50;
        let height = 22;
        let mut red = vec![236; width * height];
        for row in 0..12 {
            red[row * width..row * width + 8].fill(170);
        }
        for row in 7..height {
            red[row * width + 42..(row + 1) * width].fill(180);
        }
        for row in 0..height {
            red[row * width + 18..row * width + 23].fill(180);
        }
        let background = red.iter().map(|_| 238).collect::<Vec<u8>>();
        let mut columns = vec![0; width];
        let mut boxes = vec![0; (width / 9 + 1) * 4];
        assert_eq!(ink_regions(&red, &background, &mut columns, &mut boxes, 9), 2);
        assert_eq!(&boxes[..8], &[0, 0, 13, 17, 37, 0, 13, 22]);
    }

    #[test]
    fn normalize_matches_float_reference_for_every_rgb_value() {
        let mut pixels = [0; 1024];
        let mut output = [f32::NAN; 1024];
        for start in (0..1 << 24).step_by(pixels.len()) {
            for (offset, pixel) in pixels.iter_mut().enumerate() {
                *pixel = (start + offset as i32) | i32::MIN;
            }
            unsafe { lesson_ocr_normalize(pixels.as_ptr(), output.as_mut_ptr(), pixels.len()) };
            for (&pixel, &value) in pixels.iter().zip(&output) {
                let [_, red, green, blue] = pixel.to_be_bytes();
                let grey = (i32::from(red) * 77 + i32::from(green) * 150 + i32::from(blue) * 29)
                    as f32 / 256.0;
                assert_eq!(value.to_bits(), (grey / 127.5 - 1.0).to_bits());
            }
        }
    }

    #[test]
    fn projection_matches_unsigned_reference_and_overwrites_outputs() {
        let red: Vec<u8> = (0..=255).cycle().take(65_536).collect();
        let background: Vec<u8> = (0..65_536).map(|index| (index / 256) as u8).collect();
        let mut ink = vec![255; red.len()];
        let mut columns = [i32::MAX; 256];
        unsafe {
            lesson_ocr_project_ink(
                red.as_ptr(),
                background.as_ptr(),
                ink.as_mut_ptr(),
                columns.as_mut_ptr(),
                red.len(),
                columns.len(),
            );
        }

        let mut expected_columns = [0; 256];
        for index in 0..red.len() {
            let expected_ink = i32::from(background[index]) - i32::from(red[index]) >= 10;
            assert_eq!(ink[index], u8::from(expected_ink));
            if expected_ink {
                expected_columns[index % columns.len()] += 1;
            }
        }
        assert_eq!(columns, expected_columns);
    }
}
