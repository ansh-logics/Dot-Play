//! What to do before showing a poster and before restoring, given what each display shows now.
//!
//! Two rules keep a poster from ever getting stuck as the wallpaper:
//! - Not knowing what is on screen (macOS didn't answer) is never taken as "the user changed it".
//! - A poster is never backed up as the user's wallpaper. The backup is only ever taken while no
//!   display shows a poster, so the saved copy is always the user's own.
#![cfg_attr(not(target_os = "macos"), allow(dead_code))]

use super::files::is_our_poster;
use std::path::{Path, PathBuf};

/// What each display shows now: (screen id, picture path), or unknown.
pub enum Current {
    Unknown,
    Known(Vec<(String, PathBuf)>),
}

#[derive(Debug, PartialEq, Eq)]
pub enum RestorePlan {
    /// Couldn't tell what's on screen: keep the marker and the backup, try again later.
    KeepTrying,
    /// No display shows a poster: the user picked their own wallpaper. Leave it.
    UserChanged,
    /// Every display shows a poster: copy the backed-up settings back.
    RestoreAll,
    /// Only these displays still show a poster: set their old pictures back one by one, so the
    /// user's change on the others stays.
    RestoreScreens(Vec<String>),
}

#[derive(Debug, PartialEq, Eq)]
pub enum ShowPlan {
    /// Don't show a poster now.
    Skip,
    /// Back up the user's wallpaper, then show.
    BackUpThenShow,
    /// A poster is already up and backed up: just show the new one.
    Show,
    /// The user picked a new wallpaper while a poster showed: back that up instead, then show.
    BackUpAgainThenShow,
    /// A poster is up but the marker was lost: the backup is still the user's, so mark it in use.
    MarkThenShow,
}

fn ours<'a>(list: &'a [(String, PathBuf)], dir: &Path) -> Vec<&'a String> {
    list.iter().filter(|(_, path)| is_our_poster(dir, path)).map(|(id, _)| id).collect()
}

pub fn plan_restore(current: &Current, poster_dir: &Path) -> RestorePlan {
    let Current::Known(list) = current else { return RestorePlan::KeepTrying };
    if list.is_empty() {
        return RestorePlan::KeepTrying;
    }
    let ours = ours(list, poster_dir);
    if ours.is_empty() {
        RestorePlan::UserChanged
    } else if ours.len() == list.len() {
        RestorePlan::RestoreAll
    } else {
        RestorePlan::RestoreScreens(ours.into_iter().cloned().collect())
    }
}

/// `poster_elsewhere`: macOS's saved settings still name one of our posters somewhere (another
/// Space keeps its own wallpaper, and `current` only sees the Space on screen). Backing up then
/// would save a poster as the user's wallpaper.
pub fn plan_show(current: &Current, marker: bool, has_backup: bool, poster_elsewhere: bool, poster_dir: &Path) -> ShowPlan {
    let Current::Known(list) = current else { return ShowPlan::Skip };
    if list.is_empty() {
        return ShowPlan::Skip;
    }
    let any_ours = !ours(list, poster_dir).is_empty();
    match (marker, any_ours) {
        (false, false) if poster_elsewhere && has_backup => ShowPlan::MarkThenShow,
        (false, false) if poster_elsewhere => ShowPlan::Skip,
        (false, false) => ShowPlan::BackUpThenShow,
        (true, true) => ShowPlan::Show,
        // A Space the poster hasn't reached yet, not a wallpaper the user picked: keep the backup.
        (true, false) if poster_elsewhere => ShowPlan::Show,
        (true, false) => ShowPlan::BackUpAgainThenShow,
        (false, true) if has_backup => ShowPlan::MarkThenShow,
        (false, true) => ShowPlan::Skip,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const DIR: &str = "/cache/wallpaper";

    fn ours(screen: &str) -> (String, PathBuf) {
        (screen.to_string(), PathBuf::from(format!("{DIR}/poster-0000000000001-{screen}.jpg")))
    }

    fn theirs(screen: &str) -> (String, PathBuf) {
        (screen.to_string(), PathBuf::from("/System/Library/CoreServices/DefaultDesktop.heic"))
    }

    fn known(list: Vec<(String, PathBuf)>) -> Current {
        Current::Known(list)
    }

    fn restore(current: Current) -> RestorePlan {
        plan_restore(&current, Path::new(DIR))
    }

    fn show(current: Current, marker: bool, has_backup: bool) -> ShowPlan {
        plan_show(&current, marker, has_backup, false, Path::new(DIR))
    }

    /// Like `show`, with a poster still named in macOS's settings for another Space.
    fn show_with_poster_elsewhere(current: Current, marker: bool, has_backup: bool) -> ShowPlan {
        plan_show(&current, marker, has_backup, true, Path::new(DIR))
    }

    #[test]
    fn a_space_without_the_poster_yet_keeps_the_backup() {
        assert_eq!(show_with_poster_elsewhere(known(vec![theirs("1")]), true, true), ShowPlan::Show);
    }

    #[test]
    fn a_poster_on_another_space_is_never_backed_up() {
        assert_eq!(show_with_poster_elsewhere(known(vec![theirs("1")]), false, true), ShowPlan::MarkThenShow);
        assert_eq!(show_with_poster_elsewhere(known(vec![theirs("1")]), false, false), ShowPlan::Skip);
    }

    #[test]
    fn not_knowing_what_shows_is_never_taken_as_the_user_changing_it() {
        assert_eq!(restore(Current::Unknown), RestorePlan::KeepTrying);
        assert_eq!(restore(known(vec![])), RestorePlan::KeepTrying);
    }

    #[test]
    fn a_picture_the_user_chose_on_every_display_is_left_alone() {
        assert_eq!(restore(known(vec![theirs("1"), theirs("2")])), RestorePlan::UserChanged);
    }

    #[test]
    fn posters_on_every_display_get_the_full_restore() {
        assert_eq!(restore(known(vec![ours("1"), ours("2")])), RestorePlan::RestoreAll);
    }

    #[test]
    fn only_the_displays_still_showing_a_poster_are_restored() {
        assert_eq!(
            restore(known(vec![ours("1"), theirs("2")])),
            RestorePlan::RestoreScreens(vec!["1".to_string()])
        );
    }

    #[test]
    fn no_poster_is_shown_without_knowing_what_is_on_screen() {
        assert_eq!(show(Current::Unknown, false, false), ShowPlan::Skip);
        assert_eq!(show(known(vec![]), true, true), ShowPlan::Skip);
    }

    #[test]
    fn the_first_poster_backs_up_the_users_wallpaper() {
        assert_eq!(show(known(vec![theirs("1")]), false, false), ShowPlan::BackUpThenShow);
        assert_eq!(show(known(vec![theirs("1")]), false, true), ShowPlan::BackUpThenShow);
    }

    #[test]
    fn a_new_song_over_a_poster_just_shows() {
        assert_eq!(show(known(vec![ours("1")]), true, true), ShowPlan::Show);
    }

    #[test]
    fn a_wallpaper_picked_while_a_poster_showed_becomes_the_new_backup() {
        assert_eq!(show(known(vec![theirs("1")]), true, true), ShowPlan::BackUpAgainThenShow);
    }

    #[test]
    fn a_poster_is_never_backed_up_as_the_users_wallpaper() {
        // A poster on screen with no marker (a lost marker): the saved backup is still the
        // user's own, so mark it as in use rather than saving the poster over it.
        assert_eq!(show(known(vec![ours("1")]), false, true), ShowPlan::MarkThenShow);
        assert_eq!(show(known(vec![ours("1"), theirs("2")]), false, true), ShowPlan::MarkThenShow);
        assert_eq!(show(known(vec![ours("1")]), false, false), ShowPlan::Skip);
    }
}
