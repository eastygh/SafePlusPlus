use std::{env, fs, path::PathBuf};
fn main() {
    // Match persisted icon keys to the exact order of the Slint gallery.
    let ui = fs::read_to_string("ui/main.slint").unwrap();
    let names = ui
        .lines()
        .filter_map(|s| {
            s.split_once("drawable-xhdpi/card_")?
                .1
                .split_once(".png")
                .map(|v| v.0)
        })
        .collect::<Vec<_>>();
    assert_eq!(names.len(), 90);
    fs::write(
        PathBuf::from(env::var_os("OUT_DIR").unwrap()).join("icons.rs"),
        format!("const ICONS: &[&str] = &{names:?};"),
    )
    .unwrap();
    let cfg = slint_build::CompilerConfiguration::new().with_style("fluent".into());
    slint_build::compile_with_config("ui/main.slint", cfg).unwrap();
}
