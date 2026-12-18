//! The only `unsafe` code: turning the C shim's pointers into slices. Every function checks its lengths and catches
//! panics, so nothing can unwind into the JVM.

use crate::{analyze, eq, flac_dec, flac_enc};
use std::cell::RefCell;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::slice;

const FAILED: i32 = -2;

/// # Safety
/// Each pointer must be valid for its stated length for the duration of the call, and `out` and `z` must not
/// overlap anything else passed in.
#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub unsafe extern "C" fn khaas_eq_process(
    input: *const u8,
    input_len: usize,
    out: *mut u8,
    out_len: usize,
    enc: i32,
    channels: i32,
    preamp: f64,
    coef: *const f64,
    active: u32,
    z: *mut f64,
    z_len: usize,
) -> i32 {
    if input.is_null() || out.is_null() || coef.is_null() || z.is_null() {
        return FAILED;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let Some(enc) = eq::Pcm::from_ordinal(enc) else {
            return FAILED;
        };
        // SAFETY: guaranteed by the caller, see above.
        let (input, out, coef, z) = unsafe {
            (
                slice::from_raw_parts(input, input_len),
                slice::from_raw_parts_mut(out, out_len),
                &*coef.cast::<[f64; eq::COEFS]>(),
                slice::from_raw_parts_mut(z, z_len),
            )
        };
        let settings = eq::Settings {
            preamp,
            coef,
            active,
        };
        if eq::process(input, out, enc, channels.max(0) as usize, &settings, z) {
            0
        } else {
            FAILED
        }
    }))
    .unwrap_or(FAILED)
}

thread_local! {
    static ENCODER: RefCell<flac_enc::Encoder> = RefCell::new(flac_enc::Encoder::default());
}

/// Returns the frame length written to `out`, or a negative number.
///
/// # Safety
/// `left` and `right` must hold `n` values, `window` 4096, and `out` `out_len` bytes.
#[no_mangle]
pub unsafe extern "C" fn khaas_flac_encode(
    left: *const i32,
    right: *const i32,
    n: usize,
    frame_no: u64,
    window: *const f64,
    out: *mut u8,
    out_len: usize,
) -> i32 {
    if left.is_null() || right.is_null() || window.is_null() || out.is_null() || n > flac_enc::BLOCK
    {
        return FAILED;
    }
    catch_unwind(AssertUnwindSafe(|| {
        // SAFETY: guaranteed by the caller, see above.
        let (left, right, window, out) = unsafe {
            (
                slice::from_raw_parts(left, n),
                slice::from_raw_parts(right, n),
                slice::from_raw_parts(window, flac_enc::BLOCK),
                slice::from_raw_parts_mut(out, out_len),
            )
        };
        ENCODER.with(
            |e| match e.borrow_mut().encode(left, right, frame_no, window) {
                Some(f) if f.len() <= out.len() => {
                    out[..f.len()].copy_from_slice(f);
                    f.len() as i32
                }
                _ => FAILED,
            },
        )
    }))
    .unwrap_or(FAILED)
}

/// Returns `bytes_used << 32 | samples`, -1 when more data is needed, or -2 when Kotlin should decode instead.
///
/// # Safety
/// `data` must hold `len` bytes; `left` and `right` must each hold `cap` values.
#[no_mangle]
pub unsafe extern "C" fn khaas_flac_decode(
    data: *const u8,
    len: usize,
    left: *mut i32,
    right: *mut i32,
    cap: usize,
) -> i64 {
    if data.is_null() || left.is_null() || right.is_null() {
        return FAILED as i64;
    }
    catch_unwind(AssertUnwindSafe(|| {
        // SAFETY: guaranteed by the caller, see above.
        let (data, left, right) = unsafe {
            (
                slice::from_raw_parts(data, len),
                slice::from_raw_parts_mut(left, cap),
                slice::from_raw_parts_mut(right, cap),
            )
        };
        match flac_dec::decode(data, left, right) {
            Ok((n, used)) => ((used as i64) << 32) | n as i64,
            Err(flac_dec::Stop::NeedMore) => -1,
            Err(flac_dec::Stop::Unsupported) => FAILED as i64,
        }
    }))
    .unwrap_or(FAILED as i64)
}

/// Returns the number of hops written, or a negative number (nothing changed).
///
/// # Safety
/// `data` must hold `data_len` bytes, `state` 8 values, `hops` `hops_len` values and `peaks` `peaks_len` values.
#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub unsafe extern "C" fn khaas_analyze(
    data: *const u8,
    data_len: usize,
    frames: usize,
    channels: i32,
    float_pcm: i32,
    state: *mut f64,
    hop_len: usize,
    hops: *mut f64,
    hops_len: usize,
    peaks: *mut f32,
    peaks_len: usize,
) -> i32 {
    if data.is_null() || state.is_null() || hops.is_null() || peaks.is_null() || channels < 1 {
        return FAILED;
    }
    catch_unwind(AssertUnwindSafe(|| {
        // SAFETY: guaranteed by the caller, see above.
        let (data, state, hops, peaks) = unsafe {
            (
                slice::from_raw_parts(data, data_len),
                slice::from_raw_parts_mut(state, analyze::STATE),
                slice::from_raw_parts_mut(hops, hops_len),
                slice::from_raw_parts_mut(peaks, peaks_len),
            )
        };
        match analyze::analyze(
            data,
            frames,
            channels as usize,
            float_pcm != 0,
            state,
            hop_len,
            hops,
            peaks,
        ) {
            Some(h) => h as i32,
            None => FAILED,
        }
    }))
    .unwrap_or(FAILED)
}
