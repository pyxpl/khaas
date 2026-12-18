//! Khaas's CPU-heavy inner loops. Each function mirrors a Kotlin implementation that stays in the app as the
//! reference and fallback; the two must give identical results (see `NativeParityTests.kt`).
#![deny(unsafe_op_in_unsafe_fn)]

pub mod analyze;
pub mod eq;
mod ffi;
pub mod flac_dec;
pub mod flac_enc;
