pub struct Compressor {
    threshold: f32,   // linear amplitude, not dB, to keep the math simple
    ratio: f32,        // e.g. 4.0 = 4:1
    attack_coeff: f32,
    release_coeff: f32,
    makeup: f32,
    envelope: f32,     // running state between calls
}

impl Compressor {
    pub fn new(sample_rate: f32, threshold_db: f32, ratio: f32, attack_ms: f32, release_ms: f32, makeup_db: f32) -> Self {
        Self {
            threshold: db_to_linear(threshold_db),
            ratio,
            attack_coeff: time_to_coeff(attack_ms, sample_rate),
            release_coeff: time_to_coeff(release_ms, sample_rate),
            makeup: db_to_linear(makeup_db),
            envelope: 0.0,
        }
    }

    /// Processes one frame of samples in place. Call this once per audio frame, in order — it has state.
    pub fn process(&mut self, samples: &mut [f32]) {
        for s in samples.iter_mut() {
            let input_level = s.abs();
            let coeff = if input_level > self.envelope { self.attack_coeff } else { self.release_coeff };
            self.envelope += coeff * (input_level - self.envelope);

            let gain = if self.envelope > self.threshold {
                let excess_db = linear_to_db(self.envelope / self.threshold);
                let reduced_db = excess_db / self.ratio - excess_db;  // negative = gain reduction
                db_to_linear(reduced_db)
            } else {
                1.0
            };

            *s = *s * gain * self.makeup;
        }
    }
}

fn db_to_linear(db: f32) -> f32 { 10f32.powf(db / 20.0) }
fn linear_to_db(lin: f32) -> f32 { 20.0 * lin.max(1e-9).log10() }
fn time_to_coeff(ms: f32, sample_rate: f32) -> f32 {
    1.0 - (-1.0 / (ms * 0.001 * sample_rate)).exp()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn loud_signal_gets_reduced() {
        let mut c = Compressor::new(16000.0, -20.0, 4.0, 5.0, 50.0, 0.0);
        let mut samples = vec![0.8f32; 1025];  // loud, above -20dB threshold
        c.process(&mut samples);
        // after the envelope settles, later samples should be quieter than the input
        assert!(samples[1024].abs() < 0.8);
    }

    #[test]
    fn quiet_signal_passes_through_unchanged() {
        let mut c = Compressor::new(16000.0, -20.0, 4.0, 5.0, 50.0, 0.0);
        let mut samples = vec![0.01f32; 1025];  // well below threshold
        c.process(&mut samples);
        assert!((samples[1024] - 0.01).abs() < 0.001);
    }
}

#[test]
fn timing_one_frame_60ms() {
    use std::time::Instant;

    let mut c = Compressor::new(16000.0, -20.0, 4.0, 5.0, 50.0, 0.0);
    let frame_size = 960; // 60ms at 16kHz — the Opus-aligned frame size we're moving to
    let mut samples = vec![0.3f32; frame_size];

    let budget_ms = 60.0;
    let iterations = 1000;

    let start = Instant::now();
    for _ in 0..iterations {
        c.process(&mut samples);
    }
    let elapsed = start.elapsed();
    let per_frame_us = elapsed.as_micros() as f64 / iterations as f64;
    let per_frame_ms = per_frame_us / 1000.0;

    println!("Compressor: {:.4} ms per 60ms frame (budget: {} ms)", per_frame_ms, budget_ms);
    assert!(
        per_frame_ms < budget_ms,
        "Compressor took {:.4}ms per frame, over the {}ms real-time budget",
        per_frame_ms, budget_ms
    );
}