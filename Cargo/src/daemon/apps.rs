// ---------------- installed game packages, from package manager dumpsys ----------------
//
// The first-boot gamelist scan must not contain every installed package: a
// launcher, a browser or a settings app is not a game, and applying a game
// profile to them only wastes work. Android's package manager already marks
// games with `ApplicationInfo.category == CATEGORY_GAME` (0) or `IS_GAME` in
// `pkgFlags`/`flags`, which `dumpsys package packages` prints directly — no
// embedded APK or `app_process` fork required.

use std::collections::BTreeSet;
use std::process::Command;

use crate::common::log::{comp, debug, warn};

/// Package names the scan must never put in the gamelist: the daemon and its
/// companion UI are not games, and a profile applied to them is wasted work.
const NEVER_GAME: [&str; 2] = ["zx.azenith", "com.android.azenithspace"];

/// Every installed package categorised as a game, or `None` if `dumpsys`
/// failed or produced no package blocks. Callers retry on the next boot rather
/// than treating `None` as "no games".
pub(crate) fn installed_games() -> Option<BTreeSet<String>> {
    let output = Command::new("/system/bin/dumpsys")
        .args(["package", "packages"])
        .output()
        .or_else(|_| Command::new("dumpsys").args(["package", "packages"]).output())
        .ok()?;

    if !output.status.success() {
        warn!(comp::APPLIST, "dumpsys package packages failed: status={}", output.status);
        return None;
    }

    let text = String::from_utf8_lossy(&output.stdout);
    let (saw_any_pkg, games) = parse_dumpsys_games(&text);
    if !saw_any_pkg {
        warn!(comp::APPLIST, "dumpsys package packages returned no package blocks");
        return None;
    }

    debug!(comp::APPLIST, "game scan found {} installed games", games.len());
    Some(games)
}

fn parse_dumpsys_games(text: &str) -> (bool, BTreeSet<String>) {
    let mut saw_any_pkg = false;
    let mut games = BTreeSet::new();
    let mut current_pkg: Option<String> = None;

    for raw_line in text.lines() {
        let line = raw_line.trim();
        if let Some(rest) = line.strip_prefix("Package [") {
            if let Some(end) = rest.find(']') {
                let pkg = rest[..end].trim();
                saw_any_pkg = true;
                current_pkg = looks_like_package(pkg).then(|| pkg.to_string());
            } else {
                current_pkg = None;
            }
            continue;
        }

        let Some(pkg) = current_pkg.as_deref() else {
            continue;
        };

        // Android 8+: `category=0` or `appCategory=0` (ApplicationInfo.CATEGORY_GAME == 0)
        // Legacy / compat: `IS_GAME` inside `pkgFlags=[ ... ]` or `flags=[ ... ]`
        let is_game_category = line.split_whitespace().any(|tok| {
            tok == "category=0" || tok == "appCategory=0"
        });
        let is_game_flag = (line.starts_with("pkgFlags=[") || line.starts_with("flags=["))
            && line.split(|c: char| !c.is_ascii_alphanumeric() && c != '_').any(|t| t == "IS_GAME");

        if is_game_category || is_game_flag {
            games.insert(pkg.to_string());
        }
    }

    (saw_any_pkg, games)
}

/// A package name is a dotted identifier with an optional `:process` suffix.
/// This keeps junk out of the list and drops the daemon's own companion app.
pub(crate) fn looks_like_package(name: &str) -> bool {
    let name = name.split(':').next().unwrap_or("");
    if !name.contains('.') || name.is_empty() || name.len() > 255 {
        return false;
    }
    if !name.split('.').all(|seg| {
        !seg.is_empty()
            && seg.chars().all(|c| c.is_ascii_alphanumeric() || c == '_')
            && seg.starts_with(|c: char| c.is_ascii_alphabetic())
    }) {
        return false;
    }
    !NEVER_GAME.iter().any(|skip| name == *skip || name.starts_with(&format!("{skip}.")))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_category_game_and_is_game_flag() {
        let sample = "\
Packages:
  Package [com.example.browser] (abc123):
    pkgFlags=[ HAS_CODE ALLOW_CLEAR_USER_DATA ]
    category=5
  Package [com.garena.game.df] (def456):
    pkgFlags=[ HAS_CODE ]
    category=0
  Package [com.legacy.game] (ghi789):
    pkgFlags=[ HAS_CODE IS_GAME ALLOW_BACKUP ]
    category=-1
  Package [zx.azenith] (jkl012):
    category=0
";
        let (saw, games) = parse_dumpsys_games(sample);
        assert!(saw);
        assert!(games.contains("com.garena.game.df"));
        assert!(games.contains("com.legacy.game"));
        assert!(!games.contains("com.example.browser"));
        assert!(!games.contains("zx.azenith"));
    }

    #[test]
    fn rejects_invalid_package_names() {
        assert!(looks_like_package("com.mobile.legends"));
        assert!(!looks_like_package(""));
        assert!(!looks_like_package("com.foo; rm -rf /"));
        assert!(!looks_like_package("com.foo\ncom.bar"));
        assert!(!looks_like_package("zx.azenith"));
    }
}
