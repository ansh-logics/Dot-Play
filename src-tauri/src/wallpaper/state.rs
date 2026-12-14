//! When the song poster shows and when the user's wallpaper comes back: pure rules, no macOS.
//!
//! The poster is wanted while a song is loaded (playing or paused) and either the desktop switch
//! is on, or the lock-screen switch is on and music is playing or the Mac is locked or about to
//! sleep. macOS shows the desktop picture on the lock screen, so the only way for locking to show
//! the poster with no visible swap is to have it up already: while music plays it is. The page
//! keeps `playing` true for a minute after a pause, so a short pause doesn't swap the wallpaper
//! back and forth. Every event recomputes that and returns what to do; carrying it out is
//! `macos.rs`'s job.
#![cfg_attr(not(target_os = "macos"), allow(dead_code))]

use std::path::PathBuf;

/// One poster file per display: (screen id, PNG path).
pub type Posters = Vec<(String, PathBuf)>;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Settings {
    pub lock_screen: bool,
    pub desktop: bool,
}

#[derive(Debug, Clone, PartialEq)]
pub enum Event {
    /// The app started; `marker` says a poster was left showing last time.
    Launch { marker: bool },
    Settings(Settings),
    /// The page drew posters for the current song, or says nothing is loaded. `playing` stays
    /// true for a short while after a pause.
    Posters { loaded: bool, playing: bool, paths: Posters },
    Locked,
    Unlocked,
    /// The Mac is about to sleep, or the screen saver started.
    Sleep,
    /// The Mac woke, or the screen saver stopped.
    Wake,
    /// The user moved to another Space (a desktop or a full-screen app). Each Space keeps its own
    /// wallpaper, and setting one only reaches the Space on screen.
    SpaceChanged,
    /// The app is quitting. (The exit path now restores directly; kept for the rules' tests.)
    #[cfg_attr(not(test), allow(dead_code))]
    Quit,
}

#[derive(Debug, Clone, PartialEq)]
pub enum Action {
    ShowPosters(Posters),
    /// Put the posters already showing on the Space now on screen too.
    Reapply(Posters),
    /// Put the user's wallpaper back (the executor first checks it is still ours).
    Restore,
}

pub struct Machine {
    settings: Settings,
    locked: bool,
    asleep: bool,
    /// Music is playing (or was paused only a moment ago).
    playing: bool,
    /// The current song's posters; `None` while nothing is loaded.
    latest: Option<Posters>,
    /// The posters on screen now, if any.
    shown: Option<Posters>,
}

impl Machine {
    pub fn new(settings: Settings) -> Self {
        Machine { settings, locked: false, asleep: false, playing: false, latest: None, shown: None }
    }

    #[cfg_attr(not(test), allow(dead_code))]
    pub fn showing(&self) -> bool {
        self.shown.is_some()
    }

    pub fn handle(&mut self, event: Event) -> Vec<Action> {
        match event {
            Event::Launch { marker } => {
                self.shown = None;
                return if marker { vec![Action::Restore] } else { Vec::new() };
            }
            Event::Quit => {
                return if self.shown.take().is_some() { vec![Action::Restore] } else { Vec::new() };
            }
            Event::SpaceChanged => {
                return self.shown.clone().map(Action::Reapply).into_iter().collect();
            }
            Event::Settings(settings) => self.settings = settings,
            Event::Posters { loaded, playing, paths } => {
                self.playing = loaded && playing;
                self.latest = loaded.then_some(paths);
            }
            Event::Locked => self.locked = true,
            Event::Unlocked => {
                // An unlock also ends a sleep whose wake never arrived.
                self.locked = false;
                self.asleep = false;
            }
            Event::Sleep => self.asleep = true,
            Event::Wake => self.asleep = false,
        }
        self.reconcile()
    }

    fn reconcile(&mut self) -> Vec<Action> {
        let wanted =
            self.settings.desktop || (self.settings.lock_screen && (self.playing || self.locked || self.asleep));
        match (wanted, &self.latest) {
            (true, Some(posters)) => {
                if self.shown.as_ref() == Some(posters) {
                    return Vec::new();
                }
                self.shown = Some(posters.clone());
                vec![Action::ShowPosters(posters.clone())]
            }
            _ => {
                if self.shown.take().is_some() { vec![Action::Restore] } else { Vec::new() }
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn posters(name: &str) -> Vec<(String, PathBuf)> {
        vec![("1".to_string(), PathBuf::from(format!("/cache/{name}-1.png")))]
    }

    /// A loaded song that is paused (for longer than the page's short grace).
    fn song(name: &str) -> Event {
        Event::Posters { loaded: true, playing: false, paths: posters(name) }
    }

    fn playing(name: &str) -> Event {
        Event::Posters { loaded: true, playing: true, paths: posters(name) }
    }

    fn nothing_loaded() -> Event {
        Event::Posters { loaded: false, playing: false, paths: Vec::new() }
    }

    fn lock_mode() -> Machine {
        Machine::new(Settings { lock_screen: true, desktop: false })
    }

    fn desktop_mode() -> Machine {
        Machine::new(Settings { lock_screen: false, desktop: true })
    }

    #[test]
    fn lock_with_song_shows_posters() {
        let mut machine = lock_mode();
        assert_eq!(machine.handle(song("a")), vec![]);
        assert_eq!(machine.handle(Event::Locked), vec![Action::ShowPosters(posters("a"))]);
        assert!(machine.showing());
    }

    #[test]
    fn lock_without_song_does_nothing() {
        let mut machine = lock_mode();
        assert_eq!(machine.handle(nothing_loaded()), vec![]);
        assert_eq!(machine.handle(Event::Locked), vec![]);
        assert!(!machine.showing());
    }

    #[test]
    fn song_change_while_locked_shows_new_posters() {
        let mut machine = lock_mode();
        machine.handle(song("a"));
        machine.handle(Event::Locked);
        assert_eq!(machine.handle(song("b")), vec![Action::ShowPosters(posters("b"))]);
    }

    #[test]
    fn the_same_posters_again_change_nothing() {
        let mut machine = lock_mode();
        machine.handle(song("a"));
        machine.handle(Event::Locked);
        assert_eq!(machine.handle(song("a")), vec![]);
    }

    #[test]
    fn unlock_restores_in_lock_mode() {
        let mut machine = lock_mode();
        machine.handle(song("a"));
        machine.handle(Event::Locked);
        assert_eq!(machine.handle(Event::Unlocked), vec![Action::Restore]);
        assert!(!machine.showing());
    }

    #[test]
    fn unlock_keeps_posters_in_desktop_mode() {
        let mut machine = desktop_mode();
        assert_eq!(machine.handle(song("a")), vec![Action::ShowPosters(posters("a"))]);
        assert_eq!(machine.handle(Event::Locked), vec![]);
        assert_eq!(machine.handle(Event::Unlocked), vec![]);
        assert!(machine.showing());
    }

    #[test]
    fn music_stops_restores_in_desktop_mode() {
        let mut machine = desktop_mode();
        machine.handle(song("a"));
        assert_eq!(machine.handle(nothing_loaded()), vec![Action::Restore]);
        assert!(!machine.showing());
    }

    #[test]
    fn switch_off_restores() {
        let mut machine = desktop_mode();
        machine.handle(song("a"));
        let off = Settings { lock_screen: false, desktop: false };
        assert_eq!(machine.handle(Event::Settings(off)), vec![Action::Restore]);
        assert!(!machine.showing());
    }

    #[test]
    fn turning_desktop_on_with_a_song_shows_posters_at_once() {
        let mut machine = lock_mode();
        machine.handle(song("a"));
        let on = Settings { lock_screen: true, desktop: true };
        assert_eq!(machine.handle(Event::Settings(on)), vec![Action::ShowPosters(posters("a"))]);
    }

    #[test]
    fn quit_restores_when_showing() {
        let mut machine = desktop_mode();
        machine.handle(song("a"));
        assert_eq!(machine.handle(Event::Quit), vec![Action::Restore]);
        assert_eq!(lock_mode().handle(Event::Quit), vec![]);
    }

    #[test]
    fn launch_with_marker_restores_first() {
        let mut machine = Machine::new(Settings { lock_screen: false, desktop: false });
        assert_eq!(machine.handle(Event::Launch { marker: true }), vec![Action::Restore]);
        assert_eq!(lock_mode().handle(Event::Launch { marker: false }), vec![]);
    }

    #[test]
    fn both_switches_on_follow_desktop_rules() {
        let mut machine = Machine::new(Settings { lock_screen: true, desktop: true });
        assert_eq!(machine.handle(song("a")), vec![Action::ShowPosters(posters("a"))]);
        assert_eq!(machine.handle(Event::Locked), vec![]);
        assert_eq!(machine.handle(Event::Unlocked), vec![]);
        assert!(machine.showing());
    }

    #[test]
    fn unlock_right_after_lock_restores() {
        let mut machine = lock_mode();
        machine.handle(song("a"));
        let actions: Vec<Action> =
            [Event::Locked, Event::Unlocked].into_iter().flat_map(|event| machine.handle(event)).collect();
        assert_eq!(actions, vec![Action::ShowPosters(posters("a")), Action::Restore]);
        assert!(!machine.showing());
    }

    #[test]
    fn paused_song_counts_as_loaded() {
        // The page keeps sending `loaded: true` while a song is paused, like macOS's Now Playing.
        let mut machine = lock_mode();
        machine.handle(song("paused"));
        assert_eq!(machine.handle(Event::Locked), vec![Action::ShowPosters(posters("paused"))]);
    }

    #[test]
    fn sleep_shows_posters_before_the_lock() {
        let mut machine = lock_mode();
        machine.handle(song("a"));
        assert_eq!(machine.handle(Event::Sleep), vec![Action::ShowPosters(posters("a"))]);
    }

    #[test]
    fn wake_without_a_lock_restores() {
        let mut machine = lock_mode();
        machine.handle(song("a"));
        machine.handle(Event::Sleep);
        assert_eq!(machine.handle(Event::Wake), vec![Action::Restore]);
    }

    #[test]
    fn wake_after_a_lock_keeps_the_poster_until_unlock() {
        let mut machine = lock_mode();
        machine.handle(song("a"));
        machine.handle(Event::Sleep);
        machine.handle(Event::Locked);
        assert_eq!(machine.handle(Event::Wake), vec![]);
        assert_eq!(machine.handle(Event::Unlocked), vec![Action::Restore]);
    }

    #[test]
    fn unlock_ends_a_sleep_whose_wake_never_came() {
        let mut machine = lock_mode();
        machine.handle(song("a"));
        machine.handle(Event::Sleep);
        machine.handle(Event::Locked);
        assert_eq!(machine.handle(Event::Unlocked), vec![Action::Restore]);
        assert!(!machine.showing());
    }

    #[test]
    fn a_lock_after_unlock_shows_posters_again() {
        let mut machine = lock_mode();
        machine.handle(song("a"));
        machine.handle(Event::Locked);
        machine.handle(Event::Unlocked);
        assert_eq!(machine.handle(Event::Locked), vec![Action::ShowPosters(posters("a"))]);
    }

    #[test]
    fn lock_mode_shows_posters_while_music_plays() {
        let mut machine = lock_mode();
        assert_eq!(machine.handle(playing("a")), vec![Action::ShowPosters(posters("a"))]);
        assert!(machine.showing());
    }

    #[test]
    fn locking_while_music_plays_needs_no_swap() {
        let mut machine = lock_mode();
        machine.handle(playing("a"));
        assert_eq!(machine.handle(Event::Sleep), vec![]);
        assert_eq!(machine.handle(Event::Locked), vec![]);
        assert_eq!(machine.handle(Event::Wake), vec![]);
        assert_eq!(machine.handle(Event::Unlocked), vec![]);
        assert!(machine.showing());
    }

    #[test]
    fn the_next_song_while_playing_shows_its_posters() {
        let mut machine = lock_mode();
        machine.handle(playing("a"));
        assert_eq!(machine.handle(playing("b")), vec![Action::ShowPosters(posters("b"))]);
    }

    #[test]
    fn a_long_pause_while_unlocked_restores_in_lock_mode() {
        let mut machine = lock_mode();
        machine.handle(playing("a"));
        assert_eq!(machine.handle(song("a")), vec![Action::Restore]);
        assert!(!machine.showing());
    }

    #[test]
    fn a_long_pause_while_locked_keeps_the_poster_until_unlock() {
        let mut machine = lock_mode();
        machine.handle(playing("a"));
        machine.handle(Event::Locked);
        assert_eq!(machine.handle(song("a")), vec![]);
        assert_eq!(machine.handle(Event::Unlocked), vec![Action::Restore]);
    }

    #[test]
    fn playing_counts_for_nothing_with_both_switches_off() {
        let mut machine = Machine::new(Settings { lock_screen: false, desktop: false });
        assert_eq!(machine.handle(playing("a")), vec![]);
        assert!(!machine.showing());
    }

    #[test]
    fn a_stopped_queue_is_not_playing() {
        let mut machine = lock_mode();
        machine.handle(playing("a"));
        assert_eq!(machine.handle(nothing_loaded()), vec![Action::Restore]);
        assert_eq!(machine.handle(Event::Locked), vec![]);
    }

    #[test]
    fn a_new_space_gets_the_poster_that_is_showing() {
        let mut machine = lock_mode();
        machine.handle(playing("a"));
        assert_eq!(machine.handle(Event::SpaceChanged), vec![Action::Reapply(posters("a"))]);
        assert!(machine.showing());
    }

    #[test]
    fn a_new_space_changes_nothing_while_no_poster_shows() {
        let mut machine = lock_mode();
        machine.handle(song("a"));
        assert_eq!(machine.handle(Event::SpaceChanged), vec![]);
    }
}
