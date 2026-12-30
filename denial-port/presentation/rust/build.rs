fn main() {
    println!("cargo:rerun-if-env-changed=DD_PRESENT_LIB_DIR");
    if let Ok(path) = std::env::var("DD_PRESENT_LIB_DIR") {
        println!("cargo:rustc-link-search=native={path}");
    }
    println!("cargo:rustc-link-lib=dylib=denialdroid_present");
}
