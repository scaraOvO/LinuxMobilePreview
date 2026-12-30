// Toolchain verification ONLY, not Denial compositor or shell code.
// Uses Rust std and an exported C ABI function for a real Android Bionic link.
#[unsafe(no_mangle)]
pub extern "C" fn denialdroid_rust_toolchain_smoke() -> u32 {
    let mut values = vec![1u32, 2, 3, 4];
    values.push(5);
    std::hint::black_box(values).iter().sum()
}
#[test]
fn sum() {
    assert_eq!(denialdroid_rust_toolchain_smoke(), 15);
}
