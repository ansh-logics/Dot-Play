//! Lightweight local index mapping `track_id` to verified offline files.
//!
//! Loaded lazily on first access and written atomically via [`crate::fsutil::write_atomic`]
//! so there is zero startup cost and no risk of half-written index files.

use crate::downloads::types::{DownloadError, DownloadedTrack};
use crate::fsutil::write_atomic;
use std::collections::BTreeMap;
use std::fs;
use std::path::PathBuf;
use std::sync::Mutex;

pub struct OfflineStore {
    index_path: PathBuf,
    entries: Mutex<Option<BTreeMap<String, DownloadedTrack>>>,
}

impl OfflineStore {
    pub fn new(index_path: PathBuf) -> Self {
        Self {
            index_path,
            entries: Mutex::new(None),
        }
    }

    fn ensure_loaded<'a>(
        &self,
        guard: &'a mut Option<BTreeMap<String, DownloadedTrack>>,
    ) -> &'a mut BTreeMap<String, DownloadedTrack> {
        guard.get_or_insert_with(|| {
            let Ok(raw) = fs::read_to_string(&self.index_path) else {
                return BTreeMap::new();
            };
            serde_json::from_str::<Vec<DownloadedTrack>>(&raw)
                .map(|list| list.into_iter().map(|e| (e.track_id.clone(), e)).collect())
                .unwrap_or_default()
        })
    }

    fn persist(&self, map: &BTreeMap<String, DownloadedTrack>) -> Result<(), DownloadError> {
        let list: Vec<&DownloadedTrack> = map.values().collect();
        let data = serde_json::to_vec_pretty(&list)
            .map_err(|e| DownloadError::Io(format!("Failed serializing offline index: {e}")))?;
        write_atomic(&self.index_path, &data, false)
            .map_err(|e| DownloadError::Io(format!("Failed saving offline index: {e}")))
    }

    pub fn upsert(&self, entry: DownloadedTrack) -> Result<(), DownloadError> {
        let mut guard = self
            .entries
            .lock()
            .map_err(|_| DownloadError::Io("Offline index lock poisoned".into()))?;
        let map = self.ensure_loaded(&mut guard);
        map.insert(entry.track_id.clone(), entry);
        self.persist(map)
    }

    pub fn list(&self) -> Result<Vec<DownloadedTrack>, DownloadError> {
        let mut guard = self
            .entries
            .lock()
            .map_err(|_| DownloadError::Io("Offline index lock poisoned".into()))?;
        let map = self.ensure_loaded(&mut guard);
        Ok(map.values().cloned().collect())
    }

    pub fn remove(&self, track_id: &str, delete_file: bool) -> Result<Option<DownloadedTrack>, DownloadError> {
        let mut guard = self
            .entries
            .lock()
            .map_err(|_| DownloadError::Io("Offline index lock poisoned".into()))?;
        let map = self.ensure_loaded(&mut guard);
        let removed = map.remove(track_id);
        if removed.is_some() {
            self.persist(map)?;
        }
        drop(guard);
        if delete_file {
            if let Some(entry) = &removed {
                let _ = fs::remove_file(&entry.file_path);
            }
        }
        Ok(removed)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::downloads::types::QualityTier;

    #[test]
    fn persists_lists_and_removes_entries() {
        let path = std::env::temp_dir().join(format!("dot_music_store_{}.json", std::process::id()));
        let _ = fs::remove_file(&path);

        let store = OfflineStore::new(path.clone());
        let entry = DownloadedTrack {
            track_id: "track-1".into(),
            title: "Song".into(),
            artist: "Artist".into(),
            album: Some("Album".into()),
            duration_ms: Some(120_000),
            provider_id: "direct_url".into(),
            file_path: "/tmp/does-not-exist.flac".into(),
            quality: QualityTier::HiResLossless,
            sample_rate: Some(96_000),
            bit_depth: Some(24),
            file_bytes: 1234,
            verified: true,
            downloaded_at_unix: 1_700_000_000,
        };
        store.upsert(entry.clone()).unwrap();

        let reloaded = OfflineStore::new(path.clone());
        assert_eq!(reloaded.list().unwrap(), vec![entry]);

        let removed = reloaded.remove("track-1", false).unwrap();
        assert!(removed.is_some());
        assert!(reloaded.list().unwrap().is_empty());

        let _ = fs::remove_file(&path);
    }
}
