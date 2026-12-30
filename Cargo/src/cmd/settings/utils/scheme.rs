//! `persist.sys.azenithConfIntg.schemeconfig` — the display colour scheme.
//!
//! Accepts either:
//! - A named preset (`default`, `vivid`, `warm`, `cool`, `amoled`, case-insensitive), OR
//! - Four space-separated numbers `R G B S` (e.g. `"1050 1000 950 1200"`, where
//!   `1000` = `1.0`), as written by GameSpace Tweaks and Sidepanel RGB/Saturation sliders.
//!
//! An unset or empty property resolves to `[1000; 4]` (`SCHEME_DEFAULT`).

use crate::cmd::settings::utils::getprop;

/// Neutral value: every channel at `1000` (`1.0`).
pub(crate) const SCHEME_DEFAULT: [u32; 4] = [1000, 1000, 1000, 1000];

/// Preset name -> `R G B S`, mirroring `ColorPreset` in the app.
const SCHEME_PRESETS: &[(&str, [u32; 4])] = &[
    ("default", [1000, 1000, 1000, 1000]),
    ("vivid", [1000, 1000, 1000, 1250]),
    ("warm", [1050, 1000, 950, 1100]),
    ("cool", [950, 950, 1050, 1000]),
    ("amoled", [1020, 1020, 1020, 1150]),
];

/// Parse either a named preset or four `R G B S` numbers (`0..=2000`).
pub(crate) fn parse_scheme(raw: &str) -> Option<[u32; 4]> {
    let value = raw.trim();
    if value.is_empty() {
        return Some(SCHEME_DEFAULT);
    }
    if let Some(preset) = preset_by_name(value) {
        return Some(preset);
    }
    let parts: Vec<u32> = value
        .split_whitespace()
        .filter_map(|t| t.parse::<u32>().ok())
        .collect();
    if parts.len() >= 4 {
        return Some([
            parts[0].clamp(200, 2000),
            parts[1].clamp(200, 2000),
            parts[2].clamp(200, 2000),
            parts[3].clamp(0, 2000),
        ]);
    }
    None
}

/// Resolve `persist.sys.azenithConfIntg.schemeconfig` to `Some([R, G, B, S])`.
pub(crate) fn schemeconfig() -> Option<[u32; 4]> {
    let raw = getprop("persist.sys.azenithConfIntg.schemeconfig");
    parse_scheme(&raw)
}

fn preset_by_name(name: &str) -> Option<[u32; 4]> {
    let lowered = name.to_ascii_lowercase();
    SCHEME_PRESETS
        .iter()
        .find(|(key, _)| *key == lowered)
        .map(|(_, preset)| *preset)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_presets_and_numeric_rgbs() {
        assert_eq!(parse_scheme(""), Some(SCHEME_DEFAULT));
        assert_eq!(parse_scheme("vivid"), Some([1000, 1000, 1000, 1250]));
        assert_eq!(parse_scheme("1050 980 920 1300"), Some([1050, 980, 920, 1300]));
        assert_eq!(parse_scheme("1000 1000 1000 0"), Some([1000, 1000, 1000, 0]));
        assert_eq!(parse_scheme("bogus"), None);
    }
}
