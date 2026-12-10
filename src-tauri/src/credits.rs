//! A song's credits (performers, writers, producers), read from YouTube Music's own
//! "Song credits" dialog.

use crate::session::SessionState;
use crate::ytmusic::{attach_youtube_auth, web_remix_context, with_ytm_headers, HTTP_CLIENT};
use serde::Serialize;
use tauri::State;

/// One block of the dialog: "Produced by" and the people under it.
#[derive(Debug, Serialize, PartialEq)]
pub struct CreditSection {
    title: String,
    names: Vec<String>,
}

/// A video id is 11 characters of [A-Za-z0-9_-]; anything else is never sent.
fn is_video_id(id: &str) -> bool {
    id.len() == 11 && id.chars().all(|c| c.is_ascii_alphanumeric() || c == '_' || c == '-')
}

/// The text of a `runs` field, pieces joined as they are.
fn runs_text(value: &serde_json::Value) -> String {
    value
        .get("runs")
        .and_then(|runs| runs.as_array())
        .map(|runs| runs.iter().filter_map(|run| run.get("text")?.as_str()).collect::<String>())
        .unwrap_or_default()
}

/// The sections of the credits dialog. Names come one per line; empty sections are left out.
fn parse_credits(json: &serde_json::Value) -> Vec<CreditSection> {
    let sections = json
        .pointer("/onResponseReceivedActions/0/openPopupAction/popup/dismissableDialogRenderer/sections")
        .and_then(|sections| sections.as_array())
        .map(Vec::as_slice)
        .unwrap_or(&[]);
    sections
        .iter()
        .filter_map(|section| {
            let section = section.get("dismissableDialogContentSectionRenderer")?;
            let title = runs_text(section.get("title")?).trim().to_string();
            let names: Vec<String> = runs_text(section.get("subtitle")?)
                .lines()
                .map(|name| name.trim().to_string())
                .filter(|name| !name.is_empty())
                .collect();
            (!title.is_empty() && !names.is_empty()).then_some(CreditSection { title, names })
        })
        .collect()
}

/// The credits YouTube Music lists for a song. Empty when it lists none (most music videos
/// and user uploads).
#[tauri::command]
pub(crate) async fn get_song_credits(
    state: State<'_, SessionState>,
    video_id: String,
) -> Result<Vec<CreditSection>, String> {
    let clean_id = video_id.trim();
    if !is_video_id(clean_id) {
        return Ok(Vec::new());
    }
    let cookies = state.cookies.lock().unwrap().clone();
    let body = serde_json::json!({ "context": web_remix_context(), "browseId": format!("MPTC{clean_id}") });
    let request = with_ytm_headers(HTTP_CLIENT.post("https://music.youtube.com/youtubei/v1/browse"));
    let res = attach_youtube_auth(request, &cookies)
        .json(&body)
        .send()
        .await
        .map_err(|_| "Couldn't load this song's credits".to_string())?;
    if !res.status().is_success() {
        return Err("Couldn't load this song's credits".to_string());
    }
    let json: serde_json::Value = res.json().await.map_err(|_| "Couldn't load this song's credits".to_string())?;
    Ok(parse_credits(&json))
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    fn section(title: &str, runs: serde_json::Value) -> serde_json::Value {
        json!({ "dismissableDialogContentSectionRenderer": {
            "title": { "runs": [{ "text": title }] },
            "subtitle": { "runs": runs },
        } })
    }

    fn dialog(sections: serde_json::Value) -> serde_json::Value {
        json!({ "onResponseReceivedActions": [{ "openPopupAction": { "popup": {
            "dismissableDialogRenderer": { "title": "Song credits", "sections": sections }
        } } }] })
    }

    #[test]
    fn reads_each_section_with_one_name_per_line() {
        let page = dialog(json!([
            section("Performed by", json!([{ "text": "Coldplay" }])),
            section(
                "Produced by",
                json!([{ "text": "Guy Berryman" }, { "text": "\n" }, { "text": "Chris Martin" }, { "text": "\n" }, { "text": "Ken Nelson" }]),
            ),
        ]));
        assert_eq!(
            parse_credits(&page),
            vec![
                CreditSection { title: "Performed by".into(), names: vec!["Coldplay".into()] },
                CreditSection {
                    title: "Produced by".into(),
                    names: vec!["Guy Berryman".into(), "Chris Martin".into(), "Ken Nelson".into()],
                },
            ]
        );
    }

    #[test]
    fn a_dialog_without_sections_gives_nothing() {
        let page = json!({ "onResponseReceivedActions": [{ "openPopupAction": { "popup": {
            "dismissableDialogRenderer": { "title": "Song credits" }
        } } }] });
        assert!(parse_credits(&page).is_empty());
        assert!(parse_credits(&json!({})).is_empty());
        assert!(parse_credits(&dialog(json!([section("Written by", json!([{ "text": " " }]))]))).is_empty());
    }

    #[test]
    fn only_real_video_ids_are_sent() {
        assert!(is_video_id("9qnqYL0eNNI"));
        assert!(is_video_id("a_b-c_d-e_f"));
        assert!(!is_video_id("short"));
        assert!(!is_video_id("9qnqYL0eNN/"));
        assert!(!is_video_id("9qnqYL0eNNI0"));
    }
}
