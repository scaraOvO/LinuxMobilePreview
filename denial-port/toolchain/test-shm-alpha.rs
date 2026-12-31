fn sparse_alpha_range(pixels: &[u8]) -> (usize, u8, u8) {
    let count = pixels.len() / 4;
    let samples = count.min(64);
    if samples == 0 { return (0, 0, 0); }
    let (mut min, mut max) = (255, 0);
    for i in 0..samples {
        let index = i * count / samples;
        let alpha = pixels[index * 4 + 3];
        min = min.min(alpha);
        max = max.max(alpha);
    }
    (samples, min, max)
}

#[cfg(test)]
mod host_alpha_tests {
    use super::sparse_alpha_range;
    #[test]
    fn reports_alpha_only_and_bounds_sample_count() {
        assert_eq!(sparse_alpha_range(&[]), (0, 0, 0));
        assert_eq!(sparse_alpha_range(&[4, 5, 6, 255, 7, 8, 9, 0]), (2, 0, 255));
        assert_eq!(sparse_alpha_range(&vec![255; 4000]), (64, 255, 255));
    }
}
