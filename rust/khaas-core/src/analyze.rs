//! The per-sample loop of audio analysis (`AudioAnalysisDecoder`): peak and mono mix of every frame, the 10 ms envelope
//! filter of `EnvelopeBuilder.add`, and the peak of every eighth frame for the waveform. Float operations are the same, in the
//! same order, as in Kotlin, so the results are identical. Kotlin keeps the decoder, the waveform buckets and the logarithm.

/// Filter state, shared with Kotlin as eight doubles (floats are held exactly):
/// 0 hpA, 1 lpA, 2 xPrev, 3 hp, 4 l1, 5 l2, 6 sum, 7 n.
pub const STATE: usize = 8;

/// Analyses `frames` frames. Writes one mean square per finished hop to `hops` and, for frames 0, 8, 16, ..., their peak to
/// `peaks`. Returns the number of hops, or `None` (nothing changed) if the sizes do not fit.
#[allow(clippy::too_many_arguments)]
pub fn analyze(
    input: &[u8],
    frames: usize,
    channels: usize,
    float_pcm: bool,
    st: &mut [f64],
    hop_len: usize,
    hops: &mut [f64],
    peaks: &mut [f32],
) -> Option<usize> {
    let width = if float_pcm { 4 } else { 2 };
    let frame_bytes = channels.checked_mul(width)?;
    if st.len() != STATE
        || channels == 0
        || hop_len == 0
        || frames.checked_mul(frame_bytes)? > input.len()
    {
        return None;
    }
    let n0 = st[7];
    if !(0.0..=1e9).contains(&n0) || n0.fract() != 0.0 {
        return None;
    }
    if (n0 as usize + frames) / hop_len > hops.len() || frames.div_ceil(8) > peaks.len() {
        return None;
    }
    let (hp_a, lp_a) = (st[0] as f32, st[1] as f32);
    let (mut x_prev, mut hp, mut l1, mut l2) =
        (st[2] as f32, st[3] as f32, st[4] as f32, st[5] as f32);
    let (mut sum, mut n) = (st[6], n0 as usize);
    let divisor = channels as f32;
    let mut h = 0;
    for (i, frame) in input.chunks_exact(frame_bytes).take(frames).enumerate() {
        let mut peak = 0f32;
        let mut mono = 0f32;
        for s in frame.chunks_exact(width) {
            let sample = if float_pcm {
                f32::from_ne_bytes([s[0], s[1], s[2], s[3]])
            } else {
                i16::from_ne_bytes([s[0], s[1]]) as f32 / 32768.0
            };
            let a = sample.abs();
            if a > peak {
                peak = a;
            }
            mono += sample;
        }
        if i % 8 == 0 {
            peaks[i / 8] = peak;
        }
        let x = mono / divisor;
        hp = hp_a * (hp + x - x_prev);
        x_prev = x;
        l1 += lp_a * (hp - l1);
        l2 += lp_a * (l1 - l2);
        sum += (l2 * l2) as f64;
        n += 1;
        if n >= hop_len {
            hops[h] = sum / n as f64;
            h += 1;
            sum = 0.0;
            n = 0;
        }
    }
    st[2] = x_prev as f64;
    st[3] = hp as f64;
    st[4] = l1 as f64;
    st[5] = l2 as f64;
    st[6] = sum;
    st[7] = n as f64;
    Some(h)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn refuses_what_does_not_fit_and_changes_nothing() {
        let mut st = [0.5, 0.5, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0];
        let before = st;
        let (mut hops, mut peaks) = ([0.0; 4], [0.0f32; 4]);
        assert_eq!(
            analyze(&[0; 8], 100, 2, false, &mut st, 10, &mut hops, &mut peaks),
            None
        ); // input too short
        assert_eq!(
            analyze(&[0; 800], 100, 2, false, &mut st, 10, &mut hops, &mut peaks),
            None
        ); // too many hops
        assert_eq!(
            analyze(&[0; 800], 100, 0, false, &mut st, 10, &mut hops, &mut peaks),
            None
        );
        assert_eq!(
            analyze(
                &[0; 8],
                2,
                2,
                false,
                &mut st[..3],
                10,
                &mut hops,
                &mut peaks
            ),
            None
        );
        assert_eq!(st, before);
    }
}
