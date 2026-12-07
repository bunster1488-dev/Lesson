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
